package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase.CustomHatchElement.ParallelCon;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.gtnhlib.util.ItemUtil;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.gtnllib.utils.MathUtils;
import com.science.gtnl.common.gui.modularui.multiblock.GrandAssemblyLineGui;
import com.science.gtnl.common.machine.multiMachineBase.GTMMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.enums.BlockIcons;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;
import com.science.gtnl.utils.structure.GTNLStructureErrors;

import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Textures;
import gregtech.api.enums.VoidingMode;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchDataAccess;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.AssemblyLineUtils;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.api.util.GTRecipeBuilder;
import gregtech.api.util.GTUtility;
import gregtech.api.util.GTUtility.FluidId;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.tooltip.TooltipHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.misc.WirelessNetworkManager;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IDualInputInventory;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class GrandAssemblyLine extends GTMMultiMachineBase<GrandAssemblyLine> implements ISurvivalConstructable {

    public static final Int2IntOpenHashMap specialRecipe = new Int2IntOpenHashMap();

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String GAL_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/grand_assembly_line";
    private static final String[][] shape = StructureUtils.readStructureFromFile(GAL_STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 46;
    private static final int VERTICAL_OFF_SET = 2;
    private static final int DEPTH_OFF_SET = 0;
    private static final int UNLIMITED_ENERGY_HATCH_TIER = VoltageIndex.UHV, WIRELESS_TIER = VoltageIndex.UMV;
    private static final String PARALLEL_CONTROLLER_KEY = "gtnl.machine.grand_assembly_line.parallel_controller.";
    public List<MTEHatchDataAccess> mDataAccessHatches = new ObjectArrayList<>();
    public String costingEUText = MathUtils.ZERO_STRING;
    public UUID ownerUUID;
    public boolean wirelessMode = false;
    public int minRecipeTime = 50;

    public GrandAssemblyLine(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public GrandAssemblyLine(String aName) {
        super(aName);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.grand_assembly_line.name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new GrandAssemblyLine(this.mName);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        ownerUUID = aBaseMetaTileEntity.getOwnerUuid();
    }

    @Override
    public boolean onRunningTick(ItemStack aStack) {
        for (MTEHatchDataAccess hatchDataAccess : GTUtility.validMTEList(mDataAccessHatches)) {
            hatchDataAccess.setActive(true);
        }
        return super.onRunningTick(aStack);
    }

    @Override
    public IStructureDefinition<GrandAssemblyLine> getStructureDefinition() {
        return StructureDefinition.<GrandAssemblyLine>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', Casings.AssemblyLineCasing.asElement())
            .addElement(
                'B',
                buildHatchAdder(GrandAssemblyLine.class).casingIndex(getCasingTextureID())
                    .hint(1)
                    .atLeast(HatchElement.InputBus)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, Casings.AdvancedComputerCasing.asElement())))
            .addElement('C', Casings.ComputerHeatVent.asElement())
            .addElement(
                'D',
                buildHatchAdder(GrandAssemblyLine.class).casingIndex(getCasingTextureID())
                    .hint(1)
                    .atLeast(HatchElement.OutputBus)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, Casings.AdvancedComputerCasing.asElement())))
            .addElement(
                'E',
                buildHatchAdder(GrandAssemblyLine.class).casingIndex(getCasingTextureID())
                    .hint(1)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputHatch,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon,
                        DataHatchElement.DataAccess)
                    .buildAndChain(
                        StructureUtility.onElementPass(x -> ++x.mCountCasing, Casings.ReinforcedGlass.asElement())))
            .addElement(
                'F',
                buildHatchAdder(GrandAssemblyLine.class).casingIndex(getCasingTextureID())
                    .hint(1)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputHatch,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon,
                        DataHatchElement.DataAccess)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, Casings.AdvancedComputerCasing.asElement())))
            .addElement('G', Casings.AssemblerMachineCasing.asElement())
            .build();
    }

    @Override
    public List<String> getStructureTooltipCasingRequirements(int minimum) {
        return List.of(
            StatCollector.translateToLocalFormatted(
                "gtnl.machine.grand_assembly_line.tooltip.casing_total",
                Casings.AdvancedComputerCasing.getLocalizedName(),
                Casings.ReinforcedGlass.getLocalizedName(),
                minimum));
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        setupParameters();
        checkHatch(errors);
        checkCasingMin(errors, mCountCasing, 590);
    }

    @Override
    public void checkHatch(List<StructureError> errors) {
        if (mParallelTier < UNLIMITED_ENERGY_HATCH_TIER) {
            checkEnergyHatch(errors);
        }
        if (mParallelTier >= WIRELESS_TIER && mEnergyHatches.isEmpty() && mExoticEnergyHatches.isEmpty()) {
            wirelessMode = true;
            mEnergyHatchTier = 14;
            checkHatchMax(errors, HatchElement.Maintenance, 1);
            return;
        }
        if (mEnergyHatches.isEmpty() && mExoticEnergyHatches.isEmpty()) {
            errors.add(GTNLStructureErrors.invalidEnergyHatchConfiguration());
        }
        checkHatchMax(errors, HatchElement.Maintenance, 1);
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        mDataAccessHatches.clear();
        wirelessMode = false;
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.assemblylineVisualRecipes;
    }

    @NotNull
    @Override
    public Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        return Arrays.asList(RecipeMaps.assemblylineVisualRecipes, GTNLRecipeMaps.GrandAssemblyLineSpecialRecipes);
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing() {
        resetParallelTier();
        int maxParallel = getTrueParallel();
        long energyEU;

        if (wirelessMode) {
            energyEU = MathUtils.toLongSafe(WirelessNetworkManager.getUserEU(ownerUUID));
        } else {
            energyEU = getMaxInputEu();
        }

        if (energyEU <= 0) return CheckRecipeResultRegistry.NO_RECIPE;

        List<IDualInputInventory> inputInventories = new ObjectArrayList<>();

        for (IDualInputHatch dualInputHatch : mDualInputHatches) {
            ItemStack[] sharedItems = dualInputHatch.getSharedItems();
            Iterator<? extends IDualInputInventory> inventoryIterator = dualInputHatch.inventories();
            while (inventoryIterator.hasNext()) {
                IDualInputInventory inventory = inventoryIterator.next();
                if (inventory.isEmpty()) continue;
                IDualInputInventory wrappedInventory = new WrappedInventory(
                    mergeItemInputs(sharedItems, inventory.getItemInputs()),
                    inventory.getFluidInputs());
                inputInventories.add(wrappedInventory);
            }
        }

        // Wrap regular hatches and buses into one inventory view.
        short hatchColors = getHatchColors();
        boolean doColorChecking = hatchColors != 0;
        if (!doColorChecking) hatchColors = 0b1;

        for (byte color = 0; color < (doColorChecking ? 16 : 1); color++) {
            if (isColorAbsent(hatchColors, color)) continue;

            List<ItemStack> inputItems = getStoredInputsForColor(HATCH_COLOR_OPTIONS[color]);
            ItemStack controller = getControllerSlot();
            if (controller != null && !inputItems.contains(controller)) inputItems.add(controller);
            if (inputItems.isEmpty()) continue;

            List<FluidStack> inputFluids = getStoredFluidsForColor(HATCH_COLOR_OPTIONS[color]);
            IDualInputInventory wrappedInventory = new WrappedInventory(inputItems, inputFluids);
            if (!wrappedInventory.isEmpty()) inputInventories.add(wrappedInventory);
        }

        return processRecipeLogic(inputInventories, energyEU, maxParallel, minRecipeTime);
    }

    public CheckRecipeResult processRecipeLogic(List<IDualInputInventory> inputInventories, long energyEU,
        int maxParallel, int minDuration) {
        List<RecipeAssemblyLine> recipes = new ObjectArrayList<>();
        if (AssemblyLineUtils.isItemDataStick(mInventory[1])) {
            recipes.addAll(AssemblyLineUtils.findALRecipeFromDataStick(mInventory[1]));
        }
        for (MTEHatchDataAccess dataAccess : GTUtility.validMTEList(mDataAccessHatches)) {
            recipes.addAll(dataAccess.getAssemblyLineRecipes());
        }
        if (recipes.isEmpty()) return CheckRecipeResultRegistry.NO_DATA_STICKS;

        long minFilteredPower = Long.MAX_VALUE;
        List<RecipeAssemblyLine> eligible = new ObjectArrayList<>(recipes.size());
        for (RecipeAssemblyLine recipe : recipes) {
            if (recipe.mInputs == null || recipe.mFluidInputs == null || recipe.mOutput == null) continue;
            if (!wirelessMode && recipe.mEUt > energyEU) {
                minFilteredPower = Math.min(minFilteredPower, recipe.mEUt);
                continue;
            }
            eligible.add(recipe);
        }
        if (eligible.isEmpty()) {
            return minFilteredPower == Long.MAX_VALUE ? CheckRecipeResultRegistry.NO_RECIPE
                : CheckRecipeResultRegistry.insufficientPower(minFilteredPower);
        }
        if (inputInventories.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;
        eligible.sort(Comparator.comparingInt(recipe -> recipe.mEUt));
        var index = new RecipeIndex(eligible, inputInventories.size());

        ProcessingCycle cycle = new ProcessingCycle(energyEU, maxParallel);
        for (IDualInputInventory inventory : inputInventories) {
            if (cycle.remainingParallel <= 0) break;
            cycle.schedule(inventory, index);
        }
        if (cycle.tasks.isEmpty()) return cycle.failure;

        cycle.overclock(minDuration);
        List<ItemStack> totalOutputs = new ObjectArrayList<>(cycle.tasks.size());
        GrandAssemblyLineOverclockTool.EnergyTotals totals = new GrandAssemblyLineOverclockTool.EnergyTotals();
        for (RecipeTask task : cycle.tasks) {
            int extra = batchMode ? cycle.extendBatch(task) : 0;
            ItemStack out = task.recipe.mOutput;
            GTNLParallelHelper.addItemsLong(totalOutputs, out, (long) out.stackSize * (task.parallel + extra));
            totals.add(task.adjustedPower, task.adjustedTime, task.parallel);
        }

        return settleProcessing(totals, totalOutputs, energyEU);
    }

    private CheckRecipeResult settleProcessing(GrandAssemblyLineOverclockTool.EnergyTotals totals,
        List<ItemStack> totalOutputs, long energyEU) {
        if (wirelessMode) {
            if (!WirelessNetworkManager.addEUToGlobalEnergyMap(
                ownerUUID,
                totals.energy()
                    .negate())) {
                return CheckRecipeResultRegistry.insufficientPower(MathUtils.toLongSafe(totals.energy()));
            }

            costingEUText = NumberFormatUtil.formatNumber(totals.energy());

            this.lEUt = 0;
            this.mMaxProgresstime = totals.weightedDuration();

        } else {
            GrandAssemblyLineOverclockTool.Settlement settlement = totals.settleWired(energyEU);
            this.lEUt = -settlement.power();
            this.mMaxProgresstime = settlement.duration();
        }

        mOutputItems = totalOutputs.toArray(new ItemStack[0]);
        updateSlots();

        this.mEfficiency = 10000;
        this.mEfficiencyIncrease = 10000;

        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private static class RecipeIndex {

        private final List<RecipeAssemblyLine> recipes;
        private final Object2ObjectOpenHashMap<ItemId, IntArrayList> byIngredient = new Object2ObjectOpenHashMap<>();
        private final BitSet fallback = new BitSet();
        private final BitSet matches = new BitSet();

        private RecipeIndex(List<RecipeAssemblyLine> recipes, int inventoryCount) {
            this.recipes = recipes;
            if (inventoryCount <= 1 || recipes.size() <= 8) {
                fallback.set(0, recipes.size());
                return;
            }
            for (int i = 0; i < recipes.size(); i++) {
                var key = selectIngredient(recipes.get(i));
                if (key == null) fallback.set(i);
                else byIngredient.computeIfAbsent(key, ignored -> new IntArrayList(1))
                    .add(i);
            }
        }

        // Prefer the shortest bucket so a common first ingredient does not select the entire catalog.
        private ItemId selectIngredient(RecipeAssemblyLine recipe) {
            ItemId best = null;
            int shortest = Integer.MAX_VALUE;
            for (int i = 0; i < recipe.mInputs.length; i++) {
                ItemStack input = recipe.mInputs[i];
                if (input == null) continue;
                var alternatives = getOreDictAlternatives(recipe, i);
                if (alternatives != null && alternatives.length > 0) continue;
                var key = getIngredientKey(input);
                var bucket = byIngredient.get(key);
                if (bucket == null) return key;
                if (bucket.size() < shortest) {
                    best = key;
                    shortest = bucket.size();
                }
            }
            return best;
        }

        private BitSet candidates(Object2LongOpenHashMap<ItemId> available) {
            if (byIngredient.isEmpty()) return fallback;
            // Bit positions preserve the stable power order across ingredients and unindexed recipes.
            matches.clear();
            matches.or(fallback);
            for (var key : available.keySet()) {
                var bucket = byIngredient.get(key);
                if (bucket == null) continue;
                for (int i = 0; i < bucket.size(); i++) matches.set(bucket.getInt(i));
            }
            return matches;
        }
    }

    private class ProcessingCycle {

        private final List<RecipeTask> tasks = new ObjectArrayList<>();
        private final double durationModifier = getDurationModifier();
        private final double powerModifier = getEUtDiscount();
        private final Object2LongOpenHashMap<ItemId> available = new Object2LongOpenHashMap<>();
        private final ReferenceOpenHashSet<ItemStack> seenItems = new ReferenceOpenHashSet<>();
        private final FluidStock fluidStock = new FluidStock();
        private final Object2LongOpenHashMap<ItemId> required = new Object2LongOpenHashMap<>();
        private final List<ItemStack> requirements = new ObjectArrayList<>();
        private ItemEjectionHelper outputCapacity;
        private CheckRecipeResult failure = CheckRecipeResultRegistry.NO_RECIPE;
        private int remainingParallel;
        private long remainingPower;
        private BigInteger remainingEnergy;

        private ProcessingCycle(long power, int maxParallel) {
            remainingParallel = maxParallel;
            remainingPower = power;
            remainingEnergy = wirelessMode ? WirelessNetworkManager.getUserEU(ownerUUID) : BigInteger.ZERO;
        }

        private void schedule(IDualInputInventory inventory, RecipeIndex index) {
            ItemStack[] items = inventory.getItemInputs();
            if (items == null || items.length == 0) return;
            FluidStack[] fluids = inventory.getFluidInputs();
            indexItems(items, available, seenItems);
            fluidStock.reset(fluids);

            var candidates = index.candidates(available);
            for (int i = candidates.nextSetBit(0); i >= 0; i = candidates.nextSetBit(i + 1)) {
                RecipeAssemblyLine recipe = index.recipes.get(i);
                int parallel = matchInputs(recipe, remainingParallel);
                if (parallel <= 0) continue;

                int duration = Math.max(1, (int) (recipe.mDuration * durationModifier * mConfigSpeedBoost));
                int power = Math.max(1, (int) (recipe.mEUt * powerModifier));
                parallel = wirelessMode ? affordableUnits(BigInteger.valueOf((long) power * duration), parallel)
                    : (int) Math.min(parallel, remainingPower / power);
                if (parallel <= 0) {
                    if (failure == CheckRecipeResultRegistry.NO_RECIPE) {
                        failure = CheckRecipeResultRegistry.insufficientPower(power);
                    }
                    continue;
                }

                parallel = reserveOutput(recipe.mOutput, parallel);
                if (parallel <= 0) {
                    failure = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
                    continue;
                }

                consumeInputs(recipe, parallel, items, fluids);
                tasks.add(new RecipeTask(recipe, parallel, inventory, duration, power));
                remainingParallel -= parallel;
                if (wirelessMode) {
                    remainingEnergy = remainingEnergy
                        .subtract(GrandAssemblyLineOverclockTool.getTotalEnergy(power, duration, parallel));
                } else {
                    remainingPower -= (long) power * parallel;
                }
                return;
            }
        }

        private int matchInputs(RecipeAssemblyLine recipe, int limit) {
            int runs = matchItems(available, limit, recipe, required, requirements);
            if (runs <= 0) return 0;
            int circuit = specialRecipe.get(recipe.getPersistentHash());
            if (circuit > 0 && !available.containsKey(getIngredientKey(GTUtility.getIntegratedCircuit(circuit))))
                return 0;
            return fluidStock.limitByFluids(recipe.mFluidInputs, runs);
        }

        private int reserveOutput(ItemStack output, int runs) {
            if (!protectsExcessItem()) return runs;
            // Keep a single uncommitted simulation for all base tasks and their extra runs.
            if (outputCapacity == null) outputCapacity = new ItemEjectionHelper(getOutputBusses(), true, true);
            return outputCapacity.ejectItems(List.of(output), runs);
        }

        private void consumeInputs(RecipeAssemblyLine recipe, int runs, ItemStack[] items, FluidStack[] fluids) {
            consumeItemsUnordered(new ItemConsumptionPlan(requirements, runs), runs, items);
            consumeFluidsUnordered(recipe, runs, fluids);
        }

        private int affordableUnits(BigInteger unitCost, int limit) {
            return remainingEnergy.divide(unitCost)
                .min(BigInteger.valueOf(limit))
                .intValueExact();
        }

        private void overclock(int minDuration) {
            int factor = getPerfectOC() ? GrandAssemblyLineOverclockTool.PERFECT_OVERCLOCK_FACTOR
                : GrandAssemblyLineOverclockTool.STANDARD_OVERCLOCK_FACTOR;
            for (RecipeTask task : tasks) {
                if (task.adjustedTime / factor < minDuration) continue;
                GrandAssemblyLineOverclockTool.Result result;
                if (wirelessMode) {
                    BigInteger budget = remainingEnergy.add(task.energy());
                    result = GrandAssemblyLineOverclockTool.applyWirelessOverclock(
                        task.adjustedPower,
                        task.adjustedTime,
                        budget,
                        task.parallel,
                        minDuration,
                        factor);
                    remainingEnergy = budget.subtract(
                        GrandAssemblyLineOverclockTool
                            .getTotalEnergy(result.power(), result.duration(), task.parallel));
                } else {
                    long budget = remainingPower + task.adjustedPower * task.parallel;
                    result = GrandAssemblyLineOverclockTool.applyWiredOverclock(
                        task.adjustedPower,
                        task.adjustedTime,
                        budget,
                        task.parallel,
                        minDuration,
                        factor);
                    remainingPower -= result.addedInstantPower();
                }
                task.adjustedPower = result.power();
                task.adjustedTime = result.duration();
            }
        }

        private int extendBatch(RecipeTask task) {
            int ticks = (int) GTNLParallelHelper.MAX_BATCH_MODE_TICK_TIME - task.adjustedTime;
            if (ticks <= 0) return 0;
            if (wirelessMode) {
                ticks = affordableUnits(
                    GrandAssemblyLineOverclockTool.getTotalEnergy(task.adjustedPower, 1, task.parallel),
                    ticks);
            }
            int limit = (int) Math
                .min((long) task.parallel * ticks / task.adjustedTime, Integer.MAX_VALUE - task.parallel);
            if (limit <= 0) return 0;

            // Other tasks may have consumed shared stacks since the base run was scheduled.
            ItemStack[] items = task.inventory.getItemInputs();
            FluidStack[] fluids = task.inventory.getFluidInputs();
            indexItems(items, available, seenItems);
            fluidStock.reset(fluids);
            int extra = matchInputs(task.recipe, limit);
            if (extra <= 0) return 0;
            extra = reserveOutput(task.recipe.mOutput, extra);
            if (extra <= 0) return 0;
            consumeInputs(task.recipe, extra, items, fluids);

            // Extra crafts run at the original EU/t. Round up to charge every partial tick.
            int extraTicks = (int) (((long) task.adjustedTime * extra + task.parallel - 1) / task.parallel);
            task.adjustedTime += extraTicks;
            if (wirelessMode) {
                remainingEnergy = remainingEnergy.subtract(
                    GrandAssemblyLineOverclockTool.getTotalEnergy(task.adjustedPower, extraTicks, task.parallel));
            }
            return extra;
        }
    }

    public static Object2LongOpenHashMap<ItemId> getInventoryItemMap(ItemStack[] inputs) {
        Object2LongOpenHashMap<ItemId> itemMap = new Object2LongOpenHashMap<>();
        indexItems(inputs, itemMap, new ReferenceOpenHashSet<>());
        return itemMap;
    }

    private static void indexItems(ItemStack[] inputs, Object2LongOpenHashMap<ItemId> itemMap,
        ReferenceOpenHashSet<ItemStack> seen) {
        itemMap.clear();
        if (inputs == null) return;
        // A shared slot can appear again in the inventory view. Consumption mutates that same stack.
        seen.clear();
        for (ItemStack stack : inputs) {
            if (stack == null || stack.stackSize < 0 || !seen.add(stack)) continue;
            ItemId key = getIngredientKey(stack);
            itemMap.addTo(key, stack.stackSize);
            if (key.getItemMeta() != GTRecipeBuilder.WILDCARD) itemMap.addTo(wildcardKey(stack), stack.stackSize);
        }
    }

    public static Object2LongOpenHashMap<Fluid> getInventoryFluidMap(FluidStack[] inputs) {
        Object2LongOpenHashMap<Fluid> fluidMap = new Object2LongOpenHashMap<>();
        if (inputs == null) return fluidMap;
        var seen = new ReferenceOpenHashSet<FluidStack>();
        for (FluidStack fs : inputs) {
            if (fs == null || fs.amount <= 0 || !seen.add(fs)) continue;
            fluidMap.addTo(fs.getFluid(), fs.amount);
        }
        return fluidMap;
    }

    public static ItemConsumptionPlan createItemConsumptionPlan(Object2LongOpenHashMap<ItemId> availableMap,
        int maxParallel, RecipeAssemblyLine recipe) {
        List<ItemStack> requirements = new ObjectArrayList<>();
        int runs = matchItems(availableMap, maxParallel, recipe, new Object2LongOpenHashMap<>(), requirements);
        return runs > 0 ? new ItemConsumptionPlan(requirements, runs) : ItemConsumptionPlan.empty();
    }

    private static int matchItems(Object2LongOpenHashMap<ItemId> available, int limit, RecipeAssemblyLine recipe,
        Object2LongOpenHashMap<ItemId> required, List<ItemStack> requirements) {
        if (recipe.mInputs == null || recipe.mInputs.length == 0) return 0;
        required.clear();
        requirements.clear();
        boolean hasWildcard = false;
        for (int i = 0; i < recipe.mInputs.length; i++) {
            ItemStack input = recipe.mInputs[i];
            if (input == null) continue;
            ItemStack chosen = findAvailableIngredient(input, getOreDictAlternatives(recipe, i), available, required);
            if (chosen == null) return 0;
            if (chosen.stackSize <= 0) continue;

            ItemId key = getIngredientKey(chosen);
            long amount = required.addTo(key, chosen.stackSize) + chosen.stackSize;
            limit = (int) Math.min(limit, available.getLong(key) / amount);
            hasWildcard |= key.getItemMeta() == GTRecipeBuilder.WILDCARD;
            requirements.add(chosen);
        }
        if (requirements.isEmpty()) return 0;
        if (hasWildcard) {
            // Reserve specific metadata first. Wildcard slots share that same pool of items.
            requirements.sort(
                Comparator.comparingInt(stack -> ItemUtil.getStackMeta(stack) == GTRecipeBuilder.WILDCARD ? 1 : 0));
            for (ItemStack stack : requirements) {
                if (ItemUtil.getStackMeta(stack) == GTRecipeBuilder.WILDCARD) break;
                ItemId key = wildcardKey(stack);
                if (!required.containsKey(key)) continue;
                long amount = required.addTo(key, stack.stackSize) + stack.stackSize;
                limit = (int) Math.min(limit, available.getLong(key) / amount);
            }
        }
        return limit;
    }

    private static ItemId wildcardKey(ItemStack stack) {
        return ItemId.createNoCopy(stack.getItem(), GTRecipeBuilder.WILDCARD, getIngredientTag(stack));
    }

    public static ItemStack[] getOreDictAlternatives(RecipeAssemblyLine recipe, int index) {
        if (recipe.mOreDictAlt == null || index >= recipe.mOreDictAlt.length) return null;
        return recipe.mOreDictAlt[index];
    }

    public static ItemStack findAvailableIngredient(ItemStack mainReq, ItemStack[] alternatives,
        Object2LongOpenHashMap<ItemId> availableMap, Object2LongOpenHashMap<ItemId> requiredMap) {
        long bestParallel = getAvailableParallelAfterAdding(mainReq, availableMap, requiredMap);
        ItemStack bestStack = bestParallel > 0 ? mainReq : null;
        if (alternatives == null) return bestStack;
        for (ItemStack alternative : alternatives) {
            long parallel = getAvailableParallelAfterAdding(alternative, availableMap, requiredMap);
            if (parallel > bestParallel) {
                bestStack = alternative;
                bestParallel = parallel;
            }
        }
        return bestStack;
    }

    public static ItemStack findBetterIngredient(ItemStack candidate, Object2LongOpenHashMap<ItemId> availableMap,
        Object2LongOpenHashMap<ItemId> requiredMap, ItemStack currentBest, long currentBestParallel) {
        if (candidate == null) return currentBest;
        long candidateParallel = getAvailableParallelAfterAdding(candidate, availableMap, requiredMap);
        if (candidateParallel <= 0) return currentBest;
        if (currentBest == null || candidateParallel > currentBestParallel) {
            return candidate;
        }
        return currentBest;
    }

    public static long getAvailableParallelAfterAdding(ItemStack ingredient,
        Object2LongOpenHashMap<ItemId> availableMap, Object2LongOpenHashMap<ItemId> requiredMap) {
        if (ingredient == null) return 0;
        ItemId ingredientKey = getIngredientKey(ingredient);
        if (ingredient.stackSize <= 0) {
            return availableMap.containsKey(ingredientKey) ? Integer.MAX_VALUE : 0;
        }
        long available = availableMap.getLong(ingredientKey);
        if (available < ingredient.stackSize) return 0;
        long requiredAfterAdding = requiredMap.getLong(ingredientKey) + ingredient.stackSize;
        return requiredAfterAdding <= 0 ? 0 : available / requiredAfterAdding;
    }

    public static ItemId getIngredientKey(ItemStack ingredient) {
        return ItemId
            .createNoCopy(ingredient.getItem(), ItemUtil.getStackMeta(ingredient), getIngredientTag(ingredient));
    }

    private static NBTTagCompound getIngredientTag(ItemStack ingredient) {
        NBTTagCompound tag = ingredient.getTagCompound();
        // Empty compounds carry no ingredient data and must match stacks without NBT.
        return tag == null || tag.hasNoTags() ? null : tag;
    }

    /** Shared by candidate checks until a recipe consumes inputs or a different inventory is selected. */
    private static class FluidStock {

        private final Object2LongOpenHashMap<FluidId> amounts = new Object2LongOpenHashMap<>();
        private final ReferenceOpenHashSet<FluidStack> seen = new ReferenceOpenHashSet<>();
        private FluidStack[] inputs;
        private boolean indexed;

        private void reset(FluidStack[] inputs) {
            this.inputs = inputs;
            indexed = false;
        }

        private long available(FluidStack fluid) {
            if (inputs == null || inputs.length == 0) return 0;
            if (inputs.length == 1) {
                return GTUtility.areFluidsEqual(fluid, inputs[0]) ? Math.max(0, inputs[0].amount) : 0;
            }
            if (!indexed) {
                amounts.clear();
                seen.clear();
                for (FluidStack stack : inputs) {
                    if (stack == null || stack.amount <= 0 || !seen.add(stack)) continue;
                    amounts.addTo(FluidId.createNoCopy(stack.getFluid(), null, stack.tag), stack.amount);
                }
                indexed = true;
            }
            return amounts.getLong(FluidId.createNoCopy(fluid.getFluid(), null, fluid.tag));
        }

        private int limitByFluids(FluidStack[] requirements, int limit) {
            for (int i = 0; i < requirements.length; i++) {
                FluidStack fluid = requirements[i];
                if (fluid == null) continue;
                long available = available(fluid);
                if (available == 0) return 0;
                // Recipes have few fluid slots. Repeated slots share the same tagged supply.
                long amount = Math.max(0, fluid.amount);
                for (int j = 0; j < i; j++) {
                    if (GTUtility.areFluidsEqual(fluid, requirements[j])) amount += Math.max(0, requirements[j].amount);
                }
                if (amount > 0) limit = (int) Math.min(limit, available / amount);
                if (limit == 0) return 0;
            }
            return limit;
        }
    }

    public static double calculateParallelByFluidsUnordered(Object2LongOpenHashMap<Fluid> availableMap,
        double currentParallel, FluidStack[] recipeFluids) {
        if (recipeFluids == null) return currentParallel;

        for (int i = 0; i < recipeFluids.length; i++) {
            FluidStack req = recipeFluids[i];
            if (req == null) continue;
            long available = availableMap.getLong(req.getFluid());
            if (available <= 0) return 0;
            long amount = Math.max(0, req.amount);
            for (int j = 0; j < i; j++) {
                FluidStack previous = recipeFluids[j];
                if (previous != null && previous.getFluid() == req.getFluid()) amount += Math.max(0, previous.amount);
            }
            if (amount > 0) currentParallel = Math.min(currentParallel, available / amount);
        }
        return currentParallel;
    }

    public void consumeItemsUnordered(ItemConsumptionPlan itemConsumptionPlan, int parallel, ItemStack[] invItems) {
        for (ItemStack requirement : itemConsumptionPlan.requirements()) {
            if (requirement == null || requirement.stackSize <= 0) continue;
            depleteFromRequirement(requirement, (long) requirement.stackSize * parallel, invItems);
        }
    }

    public void depleteFromRequirement(ItemStack requirement, long amountToConsume, ItemStack[] invItems) {
        long remaining = amountToConsume;

        for (int i = 0; i < invItems.length && remaining > 0; i++) {
            ItemStack invStack = invItems[i];
            if (invStack == null || invStack.stackSize <= 0) continue;
            if (areStacksEqual(requirement, invStack)) {
                long toSubtract = Math.min(remaining, invStack.stackSize);
                invStack.stackSize -= (int) toSubtract;
                remaining -= toSubtract;
                if (invStack.stackSize <= 0) {
                    invItems[i] = null;
                }
            }
        }
    }

    public static boolean areStacksEqual(ItemStack stack1, ItemStack stack2) {
        if (stack1 == null || stack2 == null) return false;
        if (stack1.getItem() != stack2.getItem()) return false;

        int meta = ItemUtil.getStackMeta(stack1);
        return (meta == GTRecipeBuilder.WILDCARD || meta == ItemUtil.getStackMeta(stack2))
            && Objects.equals(getIngredientTag(stack1), getIngredientTag(stack2));
    }

    public void consumeFluidsUnordered(RecipeAssemblyLine recipe, int parallel, FluidStack[] invFluids) {
        if (recipe.mFluidInputs == null || invFluids == null) return;

        for (FluidStack recipeFluid : recipe.mFluidInputs) {
            if (recipeFluid == null || recipeFluid.amount <= 0) continue;
            long totalToConsume = (long) recipeFluid.amount * parallel;

            for (FluidStack slotFluid : invFluids) {
                if (slotFluid == null || slotFluid.amount <= 0) continue;

                if (GTUtility.areFluidsEqual(recipeFluid, slotFluid)) {
                    int canTake = (int) Math.min(slotFluid.amount, totalToConsume);
                    slotFluid.amount -= canTake;
                    totalToConsume -= canTake;
                }
                if (totalToConsume <= 0) break;
            }
        }
    }

    public static RecipeAssemblyLine copyRecipe(RecipeAssemblyLine original) {
        if (original == null) return null;

        ItemStack[][] alternatives = null;
        if (original.mOreDictAlt != null) {
            alternatives = new ItemStack[original.mOreDictAlt.length][];
            for (int i = 0; i < alternatives.length; i++) {
                alternatives[i] = GTUtility.copyItemArray(original.mOreDictAlt[i]);
            }
        }

        RecipeAssemblyLine copy = new RecipeAssemblyLine(
            original.mResearchItem != null ? original.mResearchItem.copy() : null,
            original.mResearchTime,
            original.mResearchVoltage,
            GTUtility.copyItemArray(original.mInputs),
            GTUtility.copyFluidArray(original.mFluidInputs),
            original.mOutput != null ? original.mOutput.copy() : null,
            original.mDuration,
            original.mEUt,
            alternatives);

        copy.setPersistentHash(original.getPersistentHash());

        return copy;
    }

    public static ItemStack[] mergeItemInputs(ItemStack[] firstInputs, ItemStack[] secondInputs) {
        int mergedSize = countNonNullItemStacks(firstInputs) + countNonNullItemStacks(secondInputs);
        if (mergedSize == 0) {
            return new ItemStack[0];
        }
        ItemStack[] mergedInputs = new ItemStack[mergedSize];
        int insertIndex = appendItemInputs(firstInputs, mergedInputs, 0);
        appendItemInputs(secondInputs, mergedInputs, insertIndex);
        return mergedInputs;
    }

    public static int countNonNullItemStacks(ItemStack[] itemStacks) {
        if (itemStacks == null || itemStacks.length == 0) {
            return 0;
        }
        int count = 0;
        for (ItemStack itemStack : itemStacks) {
            if (itemStack != null) {
                count++;
            }
        }
        return count;
    }

    public static int appendItemInputs(ItemStack[] sourceStacks, ItemStack[] targetStacks, int startIndex) {
        if (sourceStacks == null || sourceStacks.length == 0) {
            return startIndex;
        }
        int targetIndex = startIndex;
        for (ItemStack sourceStack : sourceStacks) {
            if (sourceStack != null) {
                targetStacks[targetIndex++] = sourceStack;
            }
        }
        return targetIndex;
    }

    @Override
    public List<String> getTooltipParallelControllerLines(String hatch) {
        String unlimited = TooltipHelper.voltageTierText(UNLIMITED_ENERGY_HATCH_TIER, false);
        String wireless = TooltipHelper.voltageTierText(WIRELESS_TIER, false);
        double discountPerTier = 1 / GrandAssemblyLineOverclockTool.TIER_DIVISOR;
        return Arrays.asList(
            StatCollector.translateToLocalFormatted(PARALLEL_CONTROLLER_KEY + "energy", unlimited, hatch),
            StatCollector.translateToLocalFormatted(
                PARALLEL_CONTROLLER_KEY + "boost",
                TooltipHelper.voltageTierText(GrandAssemblyLineOverclockTool.BOOST_TIER, false),
                hatch,
                TooltipHelper.percentageFormat.format(GrandAssemblyLineOverclockTool.BOOST_SPEED_MULTIPLIER - 1),
                TooltipHelper.percentageFormat.format(discountPerTier),
                TooltipHelper.percentageFormat
                    .format(discountPerTier * GrandAssemblyLineOverclockTool.BOOST_EU_DISCOUNT_SCALE)),
            StatCollector.translateToLocalFormatted(PARALLEL_CONTROLLER_KEY + "wireless", wireless, hatch));
    }

    @Override
    public boolean getPerfectOC() {
        return mParallelTier >= VoltageIndex.UIV;
    }

    @Override
    public double getEUtDiscount() {
        return GrandAssemblyLineOverclockTool.getEUtDiscount(mParallelTier);
    }

    @Override
    public double getDurationModifier() {
        return GrandAssemblyLineOverclockTool.getDurationModifier(mParallelTier);
    }

    @Override
    public int getCasingTextureID() {
        return Casings.AdvancedComputerCasing.getTextureId();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity baseMetaTileEntity, ForgeDirection sideDirection,
        ForgeDirection facingDirection, int colorIndex, boolean active, boolean redstoneLevel) {
        if (sideDirection == facingDirection) {
            if (active) return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_TECTECH_MULTIBLOCK_ACTIVE)
                    .extFacing()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_TECTECH_MULTIBLOCK)
                    .extFacing()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public String[] getInfoData() {
        List<String> ret = new ObjectArrayList<>(Arrays.asList(super.getInfoData()));
        if (wirelessMode) {
            ret.add(
                IGregTechDeviceInformation.encode("gtnl.waila.wireless.mode.format", EnumChatFormatting.LIGHT_PURPLE));
            ret.add(
                IGregTechDeviceInformation.encode(
                    "gtnl.waila.wireless.current_eu_cost.format",
                    EnumChatFormatting.AQUA,
                    EnumChatFormatting.RESET,
                    EnumChatFormatting.GOLD,
                    costingEUText,
                    EnumChatFormatting.RESET));
        }
        return ret.toArray(new String[0]);
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currentTip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(itemStack, currentTip, accessor, config);
        final NBTTagCompound tag = accessor.getNBTData();
        if (tag.getBoolean("wirelessMode")) {
            currentTip
                .add(EnumChatFormatting.LIGHT_PURPLE + StatCollector.translateToLocal("gtnl.waila.wireless.mode"));
            currentTip.add(
                EnumChatFormatting.AQUA + StatCollector.translateToLocal("gtnl.waila.wireless.current_eu_cost")
                    + EnumChatFormatting.RESET
                    + ": "
                    + EnumChatFormatting.GOLD
                    + tag.getString("costingEUText")
                    + EnumChatFormatting.RESET
                    + " EU");
        }
    }

    public int getMinRecipeTimeForGui() {
        return minRecipeTime;
    }

    public void setMinRecipeTimeFromGui(int minRecipeTime) {
        this.minRecipeTime = Math.max(50, minRecipeTime);
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new GrandAssemblyLineGui(this);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setBoolean("wirelessMode", wirelessMode);
        aNBT.setInteger("parallelTier", mParallelTier);
        aNBT.setInteger("minRecipeTime", minRecipeTime);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        wirelessMode = aNBT.getBoolean("wirelessMode");
        mParallelTier = aNBT.getInteger("parallelTier");
        minRecipeTime = aNBT.getInteger("minRecipeTime");
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        final IGregTechTileEntity tileEntity = getBaseMetaTileEntity();
        if (tileEntity != null) {
            tag.setBoolean("wirelessMode", wirelessMode);
            if (wirelessMode) tag.setString("costingEUText", costingEUText);
        }
    }

    @Override
    public Set<VoidingMode> getAllowedVoidingModes() {
        return VoidingMode.ITEM_ONLY_MODES;
    }

    @Override
    public boolean supportsSingleRecipeLocking() {
        return false;
    }

    public boolean addDataAccessToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity == null) return false;
        IMetaTileEntity aMetaTileEntity = aTileEntity.getMetaTileEntity();
        if (aMetaTileEntity == null) return false;
        if (aMetaTileEntity instanceof MTEHatchDataAccess) {
            ((MTEHatch) aMetaTileEntity).updateTexture(aBaseCasingIndex);
            return mDataAccessHatches.add((MTEHatchDataAccess) aMetaTileEntity);
        }
        return false;
    }

    public enum DataHatchElement implements IHatchElement<GrandAssemblyLine> {

        DataAccess;

        public static final String NAME_KEY = "gt.blockmachines.hatch.dataaccess.name";

        @Override
        public String getDescriptionLangKey() {
            return NAME_KEY;
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal(NAME_KEY);
        }

        @Override
        public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
            return Collections.singletonList(MTEHatchDataAccess.class);
        }

        @Override
        public IGTHatchAdder<GrandAssemblyLine> adder() {
            return GrandAssemblyLine::addDataAccessToMachineList;
        }

        @Override
        public long count(GrandAssemblyLine t) {
            return t.mDataAccessHatches.size();
        }
    }

    @Desugar
    public record WrappedInventory(ItemStack[] itemInputs, FluidStack[] fluidInputs) implements IDualInputInventory {

        public WrappedInventory(List<ItemStack> itemInputs, List<FluidStack> fluidInputs) {
            this(itemInputs.toArray(new ItemStack[0]), fluidInputs.toArray(new FluidStack[0]));
        }

        @Override
        public boolean isEmpty() {
            return itemInputs == null || fluidInputs == null || itemInputs.length == 0 || fluidInputs.length == 0;
        }

        @Override
        public ItemStack[] getItemInputs() {
            return itemInputs;
        }

        @Override
        public FluidStack[] getFluidInputs() {
            return fluidInputs;
        }
    }

    @Desugar
    public record ItemConsumptionPlan(List<ItemStack> requirements, double maxParallel) {

        public static ItemConsumptionPlan empty() {
            return new ItemConsumptionPlan(Collections.emptyList(), 0);
        }
    }

    public static class RecipeTask {

        private final IDualInputInventory inventory;
        public RecipeAssemblyLine recipe;
        public int parallel;
        public int adjustedTime;
        public long adjustedPower;

        private RecipeTask(RecipeAssemblyLine recipe, int parallel, IDualInputInventory inventory, int duration,
            int power) {
            this.inventory = inventory;
            this.recipe = recipe;
            this.parallel = parallel;
            this.adjustedTime = duration;
            this.adjustedPower = power;
        }

        private BigInteger energy() {
            return GrandAssemblyLineOverclockTool.getTotalEnergy(adjustedPower, adjustedTime, parallel);
        }
    }

}
