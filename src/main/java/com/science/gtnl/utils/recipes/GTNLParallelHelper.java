package com.science.gtnl.utils.recipes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.science.gtnl.compat.overpowered.RecipeOutputChance;
import com.science.gtnl.utils.machine.MachineOutput;
import com.science.gtnl.utils.recipes.RecipeItemTransformer.Binding;

import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.tileentity.IRecipeLockable;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.objects.XSTR;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ParallelHelper;
import gregtech.api.util.VoidProtectionHelper;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@SuppressWarnings({ "unused", "UnusedReturnValue" })
public class GTNLParallelHelper extends ParallelHelper {

    @NotNull
    public static final CheckRecipeResult PARALLEL_OVERFLOW = SimpleCheckRecipeResult.ofFailure("parallel_overflow");
    @NotNull
    public static final CheckRecipeResult PARALLEL_ZERO = SimpleCheckRecipeResult.ofFailure("parallel_zero");

    public static final double MAX_BATCH_MODE_TICK_TIME = 128;
    private static final int MIN_PARALLEL_FOR_GEOMETRIC_SAMPLING = 256;

    /**
     * Machine used for calculation
     */
    public IVoidable machine;
    /**
     * Machine used for single recipe locking calculation
     */
    public IRecipeLockable singleRecipeMachine;
    /**
     * Is locked to a single recipe?
     */
    public boolean isRecipeLocked;
    /**
     * Recipe used when trying to calculate parallels
     */
    public GTRecipe recipe;
    /**
     * EUt available to the multiblock (This should be the total eut available)
     */
    public long availableEUt;
    /**
     * The current parallel possible for the multiblock
     */
    public int currentParallel = 0;
    /**
     * The maximum possible parallel possible for the multiblock
     */
    public int maxParallel = 1;
    /** Total recipe runs allowed, including sub-tick overclocking and batch mode. */
    private int maxTotalParallel = Integer.MAX_VALUE;
    private int maxParallelPerTick = Integer.MAX_VALUE;
    private int itemOutputMultiplier = 1;
    private boolean aggregateOutputs;
    private MachineOutput.Batch outputBatch;
    private int[] adjustedItemChances;
    private int[] adjustedFluidChances;
    /**
     * The Batch Modifier applied when batch mode is enabled. 1 does nothing. 2 doubles max possible
     * parallel, but also duration
     */
    public int batchModifier = 1;
    /**
     * The inputs of the multiblock for the current recipe check
     */
    public ItemStack[] itemInputs;
    /**
     * The outputs of the recipe with the applied parallel
     */
    public ItemStack[] itemOutputs;
    /**
     * The inputs of the multiblock for the current recipe check
     */
    public FluidStack[] fluidInputs;
    /**
     * The outputs of the recipe with the applied parallel
     */
    public FluidStack[] fluidOutputs;
    /**
     * Does the multi have void protection enabled for items
     */
    public boolean protectExcessItem;
    /**
     * Does the multi have void protection enabled for fluids
     */
    public boolean protectExcessFluid;
    /**
     * Should the Parallel Helper automatically consume for the multi
     */
    public boolean consume;
    /**
     * Is batch mode turned on?
     */
    public boolean batchMode;
    /**
     * Should the Parallel Helper automatically calculate the outputs of the recipe with current parallel?
     */
    public boolean calculateOutputs;
    /**
     * Has the Parallel Helper been built?
     */
    public boolean built;
    /**
     * What is the duration multiplier with batch mode enabled
     */
    public double durationMultiplier;
    /**
     * Modifier which is applied on the recipe eut. Useful for GT++ machines
     */
    public double eutModifier = 1;
    /**
     * Multiplier that is applied on the output chances
     */
    public double chanceMultiplier = 1;
    /**
     * Method for calculating max parallel from given inputs.
     */
    public ParallelHelper.MaxParallelCalculator maxParallelCalculator = GTRecipe::maxParallelCalculatedByInputs;
    /**
     * Method for consuming inputs after determining how many parallels it can execute.
     */
    public ParallelHelper.InputConsumer inputConsumer = GTRecipe::consumeInput;

    /**
     * Calculator to use for overclocking
     */
    public GTNLOverclockCalculator calculator;
    @NotNull
    public CheckRecipeResult result = CheckRecipeResultRegistry.NONE;

    public Function<Integer, ItemStack[]> customItemOutputCalculation;

    public Function<Integer, FluidStack[]> customFluidOutputCalculation;

    public GTNLParallelHelper() {}

    /**
     * Sets machine, with current configuration for void protection mode.
     */
    @NotNull
    @Override
    public GTNLParallelHelper setMachine(IVoidable machine) {
        return setMachine(machine, machine.protectsExcessItem(), machine.protectsExcessFluid());
    }

    /**
     * Sets machine, with void protection mode forcibly.
     */
    @NotNull
    @Override
    public GTNLParallelHelper setMachine(IVoidable machine, boolean protectExcessItem, boolean protectExcessFluid) {
        this.protectExcessItem = protectExcessItem;
        this.protectExcessFluid = protectExcessFluid;
        this.machine = machine;
        return this;
    }

    /**
     * Sets the recipe, which will be used for the parallel calculation
     */
    @NotNull
    @Override
    public GTNLParallelHelper setRecipe(@NotNull GTRecipe aRecipe) {
        recipe = Objects.requireNonNull(aRecipe);
        return this;
    }

    @NotNull
    @Override
    public GTNLParallelHelper setRecipeLocked(IRecipeLockable singleRecipeMachine, boolean isRecipeLocked) {
        this.singleRecipeMachine = singleRecipeMachine;
        this.isRecipeLocked = isRecipeLocked;
        return this;
    }

    /**
     * Sets the items available for the recipe check
     */
    @NotNull
    @Override
    public GTNLParallelHelper setItemInputs(ItemStack... aItemInputs) {
        this.itemInputs = aItemInputs;
        return this;
    }

    /**
     * Sets the fluid inputs available for the recipe check
     */
    @NotNull
    @Override
    public GTNLParallelHelper setFluidInputs(FluidStack... aFluidInputs) {
        this.fluidInputs = aFluidInputs;
        return this;
    }

    /**
     * Sets the available eut when trying for more parallels
     */
    @NotNull
    @Override
    public GTNLParallelHelper setAvailableEUt(long aAvailableEUt) {
        this.availableEUt = aAvailableEUt;
        return this;
    }

    /**
     * Sets the modifier for recipe eut. 1 does nothing 0.9 is 10% less. 1.1 is 10% more
     */
    @NotNull
    @Override
    public GTNLParallelHelper setEUtModifier(double aEUtModifier) {
        this.eutModifier = aEUtModifier;
        return this;
    }

    /**
     * Sets the multiplier that is applied on output chances. 1 does nothing. 0.9 is 10% less. 1.1 is 10% more.
     * Only useful for item outputs for sure.
     */
    @NotNull
    @Override
    public GTNLParallelHelper setChanceMultiplier(double chanceMultiplier) {
        this.chanceMultiplier = chanceMultiplier;
        return this;
    }

    @NotNull
    public GTNLParallelHelper setCalculator(GTNLOverclockCalculator calculator) {
        this.calculator = calculator;
        return this;
    }

    /**
     * Set if we should consume inputs or not when trying for parallels
     *
     * @param consume Should we consume inputs
     */
    @NotNull
    @Override
    public GTNLParallelHelper setConsumption(boolean consume) {
        this.consume = consume;
        return this;
    }

    /**
     * Sets the MaxParallel a multi can handle
     */
    @NotNull
    @Override
    public GTNLParallelHelper setMaxParallel(int maxParallel) {
        this.maxParallel = maxParallel;
        return this;
    }

    /** The strictest limit across machine settings, output space and consumables applies to the whole batch. */
    public GTNLParallelHelper setMaxTotalParallel(int maxTotalParallel) {
        this.maxTotalParallel = Math.min(this.maxTotalParallel, Math.max(0, maxTotalParallel));
        return this;
    }

    /** Limits sub-tick overclocking without restricting sequential batches. */
    public GTNLParallelHelper setMaxParallelPerTick(int limit) {
        maxParallelPerTick = limit;
        return this;
    }

    /** Repeats the result of each item roll without changing fluid outputs or the chance of success. */
    public GTNLParallelHelper setItemOutputMultiplier(int multiplier) {
        itemOutputMultiplier = multiplier;
        return this;
    }

    /**
     * Enables Batch mode. Can do up to an additional processed recipes of mCurrentParallel * mBatchModifier A batch
     * modifier of 1 does nothing
     */
    @NotNull
    @Override
    public GTNLParallelHelper enableBatchMode(int batchModifier) {
        this.batchMode = batchModifier > 1;
        this.batchModifier = batchModifier;
        return this;
    }

    /**
     * Sets if we should calculate outputs with the parallels we found or not
     *
     * @param calculateOutputs Should we calculate outputs with the helper or not
     */
    @NotNull
    @Override
    public GTNLParallelHelper setOutputCalculation(boolean calculateOutputs) {
        this.calculateOutputs = calculateOutputs;
        return this;
    }

    /**
     * Set a custom way to calculate item outputs. You are given the amount of parallels and must return an ItemStack
     * array
     */
    @NotNull
    @Override
    public GTNLParallelHelper setCustomItemOutputCalculation(Function<Integer, ItemStack[]> custom) {
        customItemOutputCalculation = custom;
        return this;
    }

    /**
     * Set a custom way to calculate item outputs. You are given the amount of parallels and must return a FluidStack
     * array
     */
    @NotNull
    @Override
    public GTNLParallelHelper setCustomFluidOutputCalculation(Function<Integer, FluidStack[]> custom) {
        customFluidOutputCalculation = custom;
        return this;
    }

    /**
     * Sets method for calculating max parallel from given inputs.
     */
    public GTNLParallelHelper setMaxParallelCalculator(ParallelHelper.MaxParallelCalculator maxParallelCalculator) {
        this.maxParallelCalculator = maxParallelCalculator;
        return this;
    }

    /**
     * Sets method for consuming inputs after determining how many parallels it can execute.
     */
    public GTNLParallelHelper setInputConsumer(ParallelHelper.InputConsumer inputConsumer) {
        this.inputConsumer = inputConsumer;
        return this;
    }

    /**
     * Finishes the GT_ParallelHelper. Anything changed after this will not effect anything
     */
    @NotNull
    @Override
    public GTNLParallelHelper build() {
        if (built) {
            throw new IllegalStateException("Tried to build twice");
        }
        if (recipe == null) {
            throw new IllegalStateException("Recipe is not set");
        }
        built = true;
        determineParallel();
        return this;
    }

    /**
     * @return The current parallels possible by the multiblock
     */
    @Override
    public int getCurrentParallel() {
        if (!built) {
            throw new IllegalStateException("Tried to get parallels before building");
        }
        return currentParallel;
    }

    /**
     * @return The duration multiplier if batch mode was enabled for the multiblock
     */
    @Override
    public double getDurationMultiplierDouble() {
        if (!built) {
            throw new IllegalStateException("Tried to get duration multiplier before building");
        }
        if (batchMode && durationMultiplier > 0) {
            return durationMultiplier;
        }
        return 1;
    }

    /**
     * @return The ItemOutputs from the recipe
     */
    @NotNull
    @Override
    public ItemStack[] getItemOutputs() {
        if (!built || !calculateOutputs) {
            throw new IllegalStateException(
                "Tried to get item outputs before building or without enabling calculation of outputs");
        }
        return itemOutputs;
    }

    /**
     * @return The FluidOutputs from the recipe
     */
    @NotNull
    @Override
    public FluidStack[] getFluidOutputs() {
        if (!built || !calculateOutputs) {
            throw new IllegalStateException(
                "Tried to get fluid outputs before building or without enabling calculation of outputs");
        }
        return fluidOutputs;
    }

    /**
     * @return The result of why a recipe could've failed or succeeded
     */
    @NotNull
    @Override
    public CheckRecipeResult getResult() {
        if (!built) {
            throw new IllegalStateException("Tried to get recipe result before building");
        }
        return result;
    }

    /**
     * Called by build(). Determines the parallels and everything else that needs to be done at build time
     */
    @Override
    public void determineParallel() {
        GTRecipe recipeToLock = recipe;
        if (RecipeOutputChance.enabled()) applyOutputChanceBonus();

        if (maxParallel <= 0) {
            return;
        }
        if (itemInputs == null) {
            itemInputs = GTValues.emptyItemStackArray;
        }
        if (fluidInputs == null) {
            fluidInputs = GTValues.emptyFluidStackArray;
        }

        if (!consume) {
            copyInputs();
        }

        if (calculator == null) {
            calculator = new GTNLOverclockCalculator().setEUt(availableEUt)
                .setRecipeEUt(recipe.mEUt)
                .setDuration(recipe.mDuration)
                .setEUtDiscount(eutModifier);
        }

        double heatDiscountMultiplier = calculator.calculateHeatDiscountMultiplier();

        final int tRecipeEUt = (int) Math.ceil(recipe.mEUt * eutModifier * heatDiscountMultiplier);
        if (availableEUt < tRecipeEUt) {
            result = CheckRecipeResultRegistry.insufficientPower(tRecipeEUt);
            return;
        }
        if (recipe.mEUt > calculator.getMaxAllowedRecipeEUt()) {
            result = CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt);
            return;
        }

        SingleRecipeCheck recipeCheck = isRecipeLocked && singleRecipeMachine != null
            ? singleRecipeMachine.getSingleRecipeCheck()
            : null;
        RecipeItemTransformer transformer = recipe.getMetadata(RecipeItemTransformer.METADATA_KEY);
        if (transformer != null) {
            Binding binding = transformer.bind(
                recipe,
                itemInputs,
                inputs -> recipeCheck == null ? recipeToLock.maxParallelCalculatedByInputs(1, fluidInputs, inputs) >= 1
                    : recipeCheck.checkRecipeInputs(false, 1, inputs, fluidInputs) > 0);
            if (binding == null) {
                result = CheckRecipeResultRegistry.NO_RECIPE;
                return;
            }
            // Bind before output protection and consumption; the shared recipe remains a display template.
            recipe = binding.recipe();
            itemInputs = binding.inputs();
        }

        // Save the original max parallel before calculating our overclocking under 1 tick
        int originalMaxParallel = maxParallel;
        calculator.setParallel(originalMaxParallel);

        // Extra batches run sequentially and must not increase sub-tick throughput.
        int parallelLimit = Math.min(maxParallelPerTick, maxTotalParallel);
        if (maxParallel < parallelLimit) {
            if (calculator.hasDurationUnderOneTickSupplier()) {
                double ticks = calculator.getDurationUnderOneTickSupplier();
                if (ticks < 1) maxParallel = GTUtility.safeInt((long) (maxParallel / ticks), 0);
            } else {
                maxParallel = GTUtility.safeInt((long) (maxParallel * calculator.calculateMultiplierUnderOneTick()), 0);
            }
        }
        maxParallel = Math.min(maxParallel, parallelLimit);
        int maxParallelBeforeBatchMode = maxParallel;
        if (batchMode && maxParallel < maxTotalParallel) {
            maxParallel = GTUtility.safeInt((long) maxParallel * batchModifier, 0);
        }
        maxParallel = Math.min(maxParallel, maxTotalParallel);

        final ItemStack[] truncatedItemOutputs = limitOutputs(
            recipe.mOutputs,
            machine.getItemOutputLimit(),
            GTValues.emptyItemStackArray);
        final FluidStack[] truncatedFluidOutputs = limitOutputs(
            recipe.mFluidOutputs,
            machine.getFluidOutputLimit(),
            GTValues.emptyFluidStackArray);

        maxParallel = Math
            .min(maxParallel, getOutputParallelLimit(maxParallel, truncatedItemOutputs, truncatedFluidOutputs));
        if (maxParallel <= 0) {
            result = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
            return;
        }

        SingleRecipeCheck.Builder tSingleRecipeCheckBuilder = null;
        if (isRecipeLocked && singleRecipeMachine != null && recipeCheck == null) {
            // Machine is configured to lock to a single recipe, but has not built the recipe checker yet.
            // Build the checker on the next successful recipe.
            RecipeMap<?> recipeMap = singleRecipeMachine.getRecipeMap();
            if (recipeMap != null) {
                tSingleRecipeCheckBuilder = SingleRecipeCheck.builder(recipeMap)
                    .setBefore(itemInputs, fluidInputs);
            }
        }

        // Let's look at how many parallels we can get with void protection
        if (protectExcessItem || protectExcessFluid) {
            if (machine == null) {
                throw new IllegalStateException("Tried to calculate void protection, but machine is not set");
            }
            ItemStack[] voidProtectionItemOutputs = truncatedItemOutputs;
            FluidStack[] voidProtectionFluidOutputs = truncatedFluidOutputs;
            int[] itemOutputIndexes = null;
            int[] fluidOutputIndexes = null;

            if (truncatedItemOutputs.length > 0) {
                int firstNullIndex = -1;
                for (int i = 0; i < truncatedItemOutputs.length; i++) {
                    if (truncatedItemOutputs[i] == null) {
                        firstNullIndex = i;
                        break;
                    }
                }
                if (firstNullIndex >= 0) {
                    int compactedCount = firstNullIndex;
                    for (int i = firstNullIndex + 1; i < truncatedItemOutputs.length; i++) {
                        if (truncatedItemOutputs[i] != null) {
                            compactedCount++;
                        }
                    }
                    if (compactedCount == 0) {
                        voidProtectionItemOutputs = GTValues.emptyItemStackArray;
                        itemOutputIndexes = new int[0];
                    } else {
                        ItemStack[] compactedOutputs = new ItemStack[compactedCount];
                        int[] compactedIndexes = new int[compactedCount];
                        for (int i = 0; i < firstNullIndex; i++) {
                            compactedOutputs[i] = truncatedItemOutputs[i];
                            compactedIndexes[i] = i;
                        }
                        int compactedIndex = firstNullIndex;
                        for (int i = firstNullIndex + 1; i < truncatedItemOutputs.length; i++) {
                            ItemStack output = truncatedItemOutputs[i];
                            if (output == null) {
                                continue;
                            }
                            compactedOutputs[compactedIndex] = output;
                            compactedIndexes[compactedIndex] = i;
                            compactedIndex++;
                        }
                        voidProtectionItemOutputs = compactedOutputs;
                        itemOutputIndexes = compactedIndexes;
                    }
                }
            }

            if (truncatedFluidOutputs.length > 0) {
                int firstNullIndex = -1;
                for (int i = 0; i < truncatedFluidOutputs.length; i++) {
                    if (truncatedFluidOutputs[i] == null) {
                        firstNullIndex = i;
                        break;
                    }
                }
                if (firstNullIndex >= 0) {
                    int compactedCount = firstNullIndex;
                    for (int i = firstNullIndex + 1; i < truncatedFluidOutputs.length; i++) {
                        if (truncatedFluidOutputs[i] != null) {
                            compactedCount++;
                        }
                    }
                    if (compactedCount == 0) {
                        voidProtectionFluidOutputs = GTValues.emptyFluidStackArray;
                        fluidOutputIndexes = new int[0];
                    } else {
                        FluidStack[] compactedOutputs = new FluidStack[compactedCount];
                        int[] compactedIndexes = new int[compactedCount];
                        for (int i = 0; i < firstNullIndex; i++) {
                            compactedOutputs[i] = truncatedFluidOutputs[i];
                            compactedIndexes[i] = i;
                        }
                        int compactedIndex = firstNullIndex;
                        for (int i = firstNullIndex + 1; i < truncatedFluidOutputs.length; i++) {
                            FluidStack output = truncatedFluidOutputs[i];
                            if (output == null) {
                                continue;
                            }
                            compactedOutputs[compactedIndex] = output;
                            compactedIndexes[compactedIndex] = i;
                            compactedIndex++;
                        }
                        voidProtectionFluidOutputs = compactedOutputs;
                        fluidOutputIndexes = compactedIndexes;
                    }
                }
            }

            if (protectExcessItem && itemOutputMultiplier > 1 && voidProtectionItemOutputs.length > 0) {
                // GT caps each protection template at 64 items. Repeat the templates instead of increasing stack sizes.
                int count = voidProtectionItemOutputs.length;
                ItemStack[] copies = new ItemStack[count * itemOutputMultiplier];
                int[] indexes = new int[copies.length];
                for (int i = 0; i < copies.length; i++) {
                    int source = i % count;
                    copies[i] = voidProtectionItemOutputs[source];
                    indexes[i] = itemOutputIndexes == null ? source : itemOutputIndexes[source];
                }
                voidProtectionItemOutputs = copies;
                itemOutputIndexes = indexes;
            }

            final int[] finalItemOutputIndexes = itemOutputIndexes;
            final int[] finalFluidOutputIndexes = fluidOutputIndexes;
            VoidProtectionHelper voidProtectionHelper = new VoidProtectionHelper().setMachine(machine)
                .setItemOutputs(voidProtectionItemOutputs)
                .setFluidOutputs(voidProtectionFluidOutputs)
                .setOutputChanceGetter(
                    finalItemOutputIndexes == null ? this::itemChance
                        : index -> itemChance(finalItemOutputIndexes[index]))
                .setFluidOutputChanceGetter(
                    finalFluidOutputIndexes == null ? this::fluidChance
                        : index -> fluidChance(finalFluidOutputIndexes[index]))
                .setOutputChanceMultiplier(chanceMultiplier)
                .setMaxParallel(maxParallel)
                .build();

            maxParallel = Math.min(voidProtectionHelper.getMaxParallel(), maxParallel);

            if (voidProtectionHelper.isItemFull()) {
                result = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
                return;
            }
            if (voidProtectionHelper.isFluidFull()) {
                result = CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
                return;
            }
        }

        maxParallelBeforeBatchMode = Math.min(maxParallel, maxParallelBeforeBatchMode);

        // determine normal parallel
        int actualMaxParallel = tRecipeEUt > 0 ? (int) Math.min(maxParallelBeforeBatchMode, availableEUt / tRecipeEUt)
            : maxParallelBeforeBatchMode;

        if (recipeCheck != null) {
            currentParallel = recipeCheck.checkRecipeInputs(true, actualMaxParallel, itemInputs, fluidInputs);
        } else {
            currentParallel = (int) maxParallelCalculator.calculate(recipe, actualMaxParallel, fluidInputs, itemInputs);

            if (currentParallel > 0) {
                if (tSingleRecipeCheckBuilder != null) {
                    // If recipe checker is not built yet, build and set it
                    inputConsumer.consume(recipe, 1, fluidInputs, itemInputs);
                    SingleRecipeCheck builtCheck = tSingleRecipeCheckBuilder.setAfter(itemInputs, fluidInputs)
                        .setRecipe(transformer == null ? recipe : recipeToLock)
                        .build();
                    singleRecipeMachine.setSingleRecipeCheck(builtCheck);
                    inputConsumer.consume(recipe, currentParallel - 1, fluidInputs, itemInputs);
                } else {
                    inputConsumer.consume(recipe, currentParallel, fluidInputs, itemInputs);
                }
            }
        }

        if (currentParallel <= 0) {
            result = currentParallel == 0 ? PARALLEL_ZERO : PARALLEL_OVERFLOW;
            return;
        }

        calculator.setCurrentParallel(currentParallel)
            .calculate();

        // A deterministic input shortage cannot yield more runs from the same inventory.
        if (batchMode && currentParallel < maxParallel
            && calculator.getDuration() < MAX_BATCH_MODE_TICK_TIME
            && (currentParallel == actualMaxParallel || recipe.mInputChances != null
                || recipe.mFluidInputChances != null
                || recipe.mAltFluidInputs != null)) {
            long timeLimit = (long) MAX_BATCH_MODE_TICK_TIME * currentParallel / Math.max(1, calculator.getDuration());
            long batchLimit = (long) currentParallel * batchModifier;
            int extraLimit = (int) Math.min(maxParallel, Math.min(timeLimit, batchLimit)) - currentParallel;
            if (extraLimit > 0) {
                int extra;
                if (recipeCheck != null) {
                    extra = recipeCheck.checkRecipeInputs(true, extraLimit, itemInputs, fluidInputs);
                } else {
                    extra = (int) maxParallelCalculator.calculate(recipe, extraLimit, fluidInputs, itemInputs);
                    inputConsumer.consume(recipe, extra, fluidInputs, itemInputs);
                }
                durationMultiplier = 1.0D + (double) extra / currentParallel;
                currentParallel += extra;
            }
        }

        // If we want to calculate outputs we do it here
        if (calculateOutputs && currentParallel > 0) {
            calculateItemOutputs(truncatedItemOutputs);
            calculateFluidOutputs(truncatedFluidOutputs);
        }
        result = CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public void copyInputs() {
        ItemStack[] itemInputsToUse;
        FluidStack[] fluidInputsToUse;
        itemInputsToUse = new ItemStack[itemInputs.length];
        for (int i = 0; i < itemInputs.length; i++) {
            itemInputsToUse[i] = itemInputs[i].copy();
        }
        fluidInputsToUse = new FluidStack[fluidInputs.length];
        for (int i = 0; i < fluidInputs.length; i++) {
            fluidInputsToUse[i] = fluidInputs[i].copy();
        }
        itemInputs = itemInputsToUse;
        fluidInputs = fluidInputsToUse;
    }

    private void applyOutputChanceBonus() {
        OptionalDouble bonus = ChanceBonusManager
            .getChanceBonusOptional(machine, GTUtility.getTier(recipe.mEUt), chanceMultiplier, recipe);
        if (!bonus.isPresent()) return;

        // Keep the copy semantics of locked recipes, custom recipes and input-dependent outputs.
        if (!aggregateOutputs || isRecipeLocked
            || recipe.getClass() != GTRecipe.class
            || recipe.mAltFluidInputs != null
            || recipe.getMetadata(RecipeItemTransformer.METADATA_KEY) != null) {
            recipe = ChanceBonusManager.copyAndBonusChance(recipe, bonus.getAsDouble());
            return;
        }
        if (ChanceBonusManager.isBlacklisted(recipe)) return;
        adjustedItemChances = ChanceBonusManager.applyBonusChance(recipe.mOutputChances, bonus.getAsDouble());
        adjustedFluidChances = ChanceBonusManager.applyBonusChance(recipe.mFluidOutputChances, bonus.getAsDouble());
    }

    private int itemChance(int index) {
        return adjustedItemChances != null && index < adjustedItemChances.length ? adjustedItemChances[index]
            : recipe.getOutputChance(index);
    }

    private int fluidChance(int index) {
        return adjustedFluidChances != null && index < adjustedFluidChances.length ? adjustedFluidChances[index]
            : recipe.getFluidOutputChance(index);
    }

    public GTNLParallelHelper aggregateOutputs() {
        aggregateOutputs = true;
        return this;
    }

    public MachineOutput.Batch getOutputBatch() {
        return outputBatch;
    }

    private MachineOutput.Batch outputBatch() {
        if (outputBatch == null) outputBatch = new MachineOutput.Batch();
        return outputBatch;
    }

    private static <T> T[] limitOutputs(T[] outputs, int limit, T[] empty) {
        if (outputs == null || outputs.length == 0) return empty;
        return outputs.length <= limit ? outputs : Arrays.copyOf(outputs, limit);
    }

    protected int getOutputParallelLimit(int candidate, ItemStack[] items, FluidStack[] fluids) {
        return candidate;
    }

    @Override
    public void calculateItemOutputs(ItemStack[] truncatedItemOutputs) {
        if (customItemOutputCalculation != null) {
            itemOutputs = customItemOutputCalculation.apply(currentParallel);
            return;
        }
        if (truncatedItemOutputs.length == 0) return;
        List<ItemStack> itemOutputsList = aggregateOutputs ? null : new ObjectArrayList<>(truncatedItemOutputs.length);
        for (int i = 0; i < truncatedItemOutputs.length; i++) {
            ItemStack origin = recipe.getClass() == GTRecipe.class ? truncatedItemOutputs[i] : recipe.getOutput(i);
            if (origin == null) continue;
            long amount = (long) origin.stackSize * itemOutputMultiplier
                * calculateIntegralChancedOutputMultiplier((int) (itemChance(i) * chanceMultiplier), currentParallel);
            if (amount <= 0) continue;
            if (!aggregateOutputs) addItemsLong(itemOutputsList, origin, amount);
            else if (truncatedItemOutputs.length == 1 && amount <= Integer.MAX_VALUE)
                itemOutputs = new ItemStack[] { GTUtility.copyAmountUnsafe((int) amount, origin) };
            else outputBatch().addItem(origin, amount);
        }
        if (!aggregateOutputs) itemOutputs = itemOutputsList.toArray(new ItemStack[0]);
    }

    @Override
    public void calculateFluidOutputs(FluidStack[] truncatedFluidOutputs) {
        if (customFluidOutputCalculation != null) {
            fluidOutputs = customFluidOutputCalculation.apply(currentParallel);
            return;
        }
        if (truncatedFluidOutputs.length == 0) return;
        List<FluidStack> fluidOutputsList = aggregateOutputs ? null
            : new ObjectArrayList<>(truncatedFluidOutputs.length);
        for (int i = 0; i < truncatedFluidOutputs.length; i++) {
            FluidStack origin = recipe.getClass() == GTRecipe.class ? truncatedFluidOutputs[i]
                : recipe.getFluidOutput(i);
            if (origin == null) continue;
            long amount = (long) origin.amount
                * calculateIntegralChancedOutputMultiplier((int) (fluidChance(i) * chanceMultiplier), currentParallel);
            if (amount <= 0) continue;
            if (!aggregateOutputs) addFluidsLong(fluidOutputsList, origin, amount);
            else if (truncatedFluidOutputs.length == 1 && amount <= Integer.MAX_VALUE)
                fluidOutputs = new FluidStack[] { GTUtility.copyAmount((int) amount, origin) };
            else outputBatch().addFluid(origin, amount);
        }
        if (!aggregateOutputs) fluidOutputs = fluidOutputsList.toArray(new FluidStack[0]);
    }

    public static double calculateChancedOutputMultiplier(int chanceInt, int parallel) {
        if (chanceInt <= 0 || parallel <= 0) return 0;
        long guaranteed = (long) (chanceInt / 10000) * parallel;
        int fractionalChance = chanceInt % 10000;
        if (fractionalChance == 0) return guaranteed;

        double chance = fractionalChance / 10000.0;
        double mean = parallel * chance;
        double stdDev = Math.sqrt(mean * (1 - chance));
        if (mean - 3 * stdDev >= 0 && mean + 3 * stdDev <= parallel) {
            double fitted = stdDev * XSTR.XSTR_INSTANCE.nextGaussian() + mean;
            return guaranteed + Math.max(Math.min(fitted, parallel), 0);
        }

        if (parallel >= MIN_PARALLEL_FOR_GEOMETRIC_SAMPLING) {
            int rare = Math.min(fractionalChance, 10000 - fractionalChance);
            int hits = countRareEvents(rare / 10000.0, parallel);
            return guaranteed + (fractionalChance == rare ? hits : parallel - hits);
        }

        int successes = 0;
        for (int roll = 0; roll < parallel; roll++) {
            if (fractionalChance > XSTR.XSTR_INSTANCE.nextInt(10000)) successes++;
        }
        return guaranteed + successes;
    }

    // Outside the normal fit, fewer than nine hits (or misses) are expected. Sample the gaps between them.
    private static int countRareEvents(double probability, int remaining) {
        double logMiss = Math.log1p(-probability);
        int hits = 0;
        while (remaining > 0) {
            int gap = (int) (Math.log1p(-XSTR.XSTR_INSTANCE.nextDouble()) / logMiss);
            if (gap >= remaining) break;
            remaining -= gap + 1;
            hits++;
        }
        return hits;
    }

    public static long calculateIntegralChancedOutputMultiplier(int chanceInt, int parallel) {
        double multiplier = calculateChancedOutputMultiplier(chanceInt, parallel);
        if (multiplier != Math.floor(multiplier)
            && multiplier - Math.floor(multiplier) > XSTR.XSTR_INSTANCE.nextDouble()) {
            return (long) multiplier + 1;
        }
        return (long) multiplier;
    }

    public static void addItemsLong(ArrayList<ItemStack> itemList, ItemStack origin, long amount) {
        addItemsLong((List<ItemStack>) itemList, origin, amount);
    }

    public static void addItemsLong(List<ItemStack> itemList, ItemStack origin, long amount) {
        if (amount > 0) {
            while (amount > Integer.MAX_VALUE) {
                itemList.add(GTUtility.copyAmountUnsafe(Integer.MAX_VALUE, origin));
                amount -= Integer.MAX_VALUE;
            }
            itemList.add(GTUtility.copyAmountUnsafe((int) amount, origin));
        }
    }

    public static void addFluidsLong(ArrayList<FluidStack> fluidList, FluidStack origin, long amount) {
        addFluidsLong((List<FluidStack>) fluidList, origin, amount);
    }

    public static void addFluidsLong(List<FluidStack> fluidList, FluidStack origin, long amount) {
        if (amount > 0) {
            while (amount > Integer.MAX_VALUE) {
                fluidList.add(GTUtility.copyAmount(Integer.MAX_VALUE, origin));
                amount -= Integer.MAX_VALUE;
            }
            fluidList.add(GTUtility.copyAmount((int) amount, origin));
        }
    }

}
