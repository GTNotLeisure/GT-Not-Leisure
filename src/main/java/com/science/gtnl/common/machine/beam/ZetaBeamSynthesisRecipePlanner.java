package com.science.gtnl.common.machine.beam;

import static com.science.gtnl.utils.recipes.GTNLParallelHelper.PARALLEL_ZERO;
import static gregtech.api.recipe.RecipeMaps.BEAMCRAFTER_METADATA;
import static gregtech.api.recipe.RecipeMaps.beamcrafterRecipes;

import java.util.OptionalDouble;
import java.util.stream.Stream;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.compat.overpowered.RecipeOutputChance;
import com.science.gtnl.compat.overpowered.RecipeOutputChance.Bonus;
import com.science.gtnl.utils.recipes.ChanceBonusManager;

import gregtech.api.interfaces.tileentity.IRecipeLockable;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.loaders.postload.recipes.beamcrafter.BeamCrafterMetadata;
import gtnhlanth.common.beamline.Particle;

public class ZetaBeamSynthesisRecipePlanner {

    private static final Admission NO_RECIPE = new Admission(CheckRecipeResultRegistry.NO_RECIPE, null);

    private GTRecipe lastRecipe;

    public record Budget(int parallel, long voltage, long energy, long computation) {}

    public record Admission(CheckRecipeResult result, @Nullable ZetaBeamSynthesisTask task) {}

    public Admission admit(IVoidable machine, ItemStack[] items, FluidStack[] fluids, Budget budget) {
        if (budget.parallel() <= 0) return new Admission(PARALLEL_ZERO, null);
        if (budget.computation() <= 0) return failure("zeta_beam_synthesis_computation");
        IRecipeLockable lockable = machine instanceof IRecipeLockable controller && controller.isRecipeLockingEnabled()
            ? controller
            : null;
        SingleRecipeCheck lock = lockable == null ? null : lockable.getSingleRecipeCheck();
        if (lock != null && lock.checkRecipeInputs(false, 1, items, fluids) == 0) {
            return NO_RECIPE;
        }
        if (lock != null) return planRecipe(lock.getRecipe(), machine, lockable, items, fluids, budget);
        // A short-circuiting terminal operation stops GT's nested candidate streams at the first runnable recipe.
        Admission[] lastFailure = { NO_RECIPE };
        try (Stream<GTRecipe> matches = beamcrafterRecipes.findRecipeQuery()
            .items(items)
            .fluids(fluids)
            .cachedRecipe(lastRecipe)
            .findAll()) {
            return matches.map(recipe -> planRecipe(recipe, machine, lockable, items, fluids, budget))
                .filter(admission -> {
                    if (admission.task() != null) return true;
                    if (admission != NO_RECIPE) lastFailure[0] = admission;
                    return false;
                })
                .findFirst()
                .orElseGet(() -> lastFailure[0]);
        }
    }

    private Admission planRecipe(GTRecipe recipe, IVoidable machine, @Nullable IRecipeLockable lockable,
        ItemStack[] items, FluidStack[] fluids, Budget budget) {
        BeamCrafterMetadata metadata = recipe.getMetadata(BEAMCRAFTER_METADATA);
        if (!valid(metadata) || recipe.mEUt <= 0) return NO_RECIPE;
        if (recipe.mEUt > budget.voltage()) {
            return new Admission(CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt), null);
        }
        if (recipe.mEUt > budget.energy()) {
            return new Admission(CheckRecipeResultRegistry.insufficientPower(recipe.mEUt), null);
        }
        OverclockCalculator overclock = new OverclockCalculator().setRecipeEUt(recipe.mEUt)
            .setDuration(Math.max(1, recipe.mDuration))
            .setEUt(Math.min(budget.voltage(), budget.energy()))
            .setAmperage(1)
            .setUnlimitedTierSkips()
            .calculate();
        long unitEnergy = overclock.getConsumption();
        int duration = overclock.getDuration();
        if (unitEnergy <= 0 || unitEnergy == Long.MAX_VALUE || duration == Integer.MAX_VALUE) {
            return new Admission(CheckRecipeResultRegistry.POWER_OVERFLOW, null);
        }
        int tier = GTUtility.getTier(unitEnergy);
        long unitComputation = 1L << (tier + 1);
        long allowed = Math.min(budget.parallel(), budget.energy() / unitEnergy);
        allowed = Math.min(allowed, budget.computation() / unitComputation);
        if (allowed <= 0) {
            return new Admission(SimpleCheckRecipeResult.ofFailure("zeta_beam_synthesis_computation"), null);
        }
        Bonus chanceBonus = outputChanceBonus(machine, recipe, budget.voltage());
        ParallelHelper helper = new ParallelHelper() {

            @Override
            protected void determineParallel() {
                try {
                    super.determineParallel();
                } finally {
                    // Every worker owns its chance snapshot instead of a global last-recipe tooltip.
                    if (RecipeOutputChance.enabled()) ChanceBonusManager.customProvider.recipeMap.remove(machine);
                }
            }
        }.setRecipe(recipe)
            .setItemInputs(items)
            .setFluidInputs(fluids)
            .setMachine(machine)
            .setRecipeLocked(lockable, lockable != null)
            .setAvailableEUt(budget.energy())
            .setEUtModifier((double) unitEnergy / recipe.mEUt)
            .setCalculator(OverclockCalculator.ofNoOverclock(unitEnergy, Math.max(1, duration)))
            .setMaxParallel((int) allowed)
            .setConsumption(true)
            .setOutputCalculation(true)
            .build();
        if (!helper.getResult()
            .wasSuccessful()) {
            return new Admission(helper.getResult(), null);
        }
        int parallel = helper.getCurrentParallel();
        lastRecipe = recipe.mCanBeBuffered ? recipe : null;
        return new Admission(
            CheckRecipeResultRegistry.SUCCESSFUL,
            new ZetaBeamSynthesisTask(
                parallel,
                Math.max(1, duration),
                tier,
                unitEnergy * parallel,
                unitComputation * parallel,
                metadata.particleID_A,
                metadata.particleID_B,
                (long) metadata.amount_A * parallel,
                (long) metadata.amount_B * parallel,
                helper.getItemOutputs(),
                helper.getFluidOutputs(),
                chanceBonus));
    }

    private static @Nullable Bonus outputChanceBonus(IVoidable machine, GTRecipe recipe, long voltage) {
        if (!RecipeOutputChance.enabled() || ChanceBonusManager.isBlacklisted(recipe)) return null;
        int baseTier = GTUtility.getTier(recipe.mEUt);
        OptionalDouble bonus = ChanceBonusManager.getChanceBonusOptional(machine, baseTier, 1.0, recipe);
        return bonus.isPresent() ? new Bonus(GTUtility.getTier(voltage), baseTier, bonus.getAsDouble() * 100) : null;
    }

    private static boolean valid(@Nullable BeamCrafterMetadata metadata) {
        return metadata != null && metadata.particleID_A >= 0
            && metadata.particleID_A < Particle.VALUES.length
            && metadata.particleID_B >= 0
            && metadata.particleID_B < Particle.VALUES.length
            && metadata.amount_A >= 0
            && metadata.amount_B >= 0;
    }

    private static Admission failure(String key) {
        return new Admission(SimpleCheckRecipeResult.ofFailure(key), null);
    }
}
