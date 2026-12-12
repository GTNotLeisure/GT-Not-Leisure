package com.science.gtnl.common.machine.multiblock.module.eternalGregTechWorkshop;

import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.science.gtnl.utils.machine.MachineOutput;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;

import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.Materials;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.BaseTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.misc.WirelessNetworkManager;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;
import gregtech.common.tileentities.machines.outputme.base.MTEHatchOutputMEBase;
import gtneioreplugin.plugin.block.ModBlocks;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import kekztech.util.Util;
import tectech.TecTech;
import tectech.recipe.EyeOfHarmonyRecipe;
import tectech.recipe.TecTechRecipeMaps;
import tectech.util.CommonValues;
import tectech.util.FluidStackLong;
import tectech.util.ItemStackLong;

@IMetaTileEntity.SkipGenerateDescription
public class ETGWEyeOfHarmonyModule extends EternalGregTechWorkshopModule implements MachineOutput.Source {

    private static final String EYE_OF_HARMONY = "eyeOfHarmonyOutput";
    private static final String NUMBER_OF_ITEMS_NBT_TAG = EYE_OF_HARMONY + "numberOfItems";
    private static final String NUMBER_OF_FLUIDS_NBT_TAG = EYE_OF_HARMONY + "numberOfFluids";
    private static final String ITEM_OUTPUT_NBT_TAG = EYE_OF_HARMONY + "itemOutput";
    private static final String FLUID_OUTPUT_NBT_TAG = EYE_OF_HARMONY + "fluidOutput";
    private static final String RECIPE_RUNNING_NBT_TAG = EYE_OF_HARMONY + "recipeRunning";
    private static final String CURRENT_RECIPE_STAR_MATTER_TAG = EYE_OF_HARMONY + "recipeStarMatter";
    private static final String CURRENT_RECIPE_STELLAR_PLASMA_TAG = EYE_OF_HARMONY + "recipeStellarPlasma";
    private static final String CURRENT_RECIPE_FIXED_OUTPUTS_TAG = EYE_OF_HARMONY + "recipeFixedOutputs";
    private static final String RECIPE_SUCCESS_CHANCE_NBT_TAG = EYE_OF_HARMONY + "recipeSuccessChance";
    private static final String ROCKET_TIER_NBT_TAG = EYE_OF_HARMONY + "rocketTier";
    private static final String CURRENT_CIRCUIT_MULTIPLIER_TAG = EYE_OF_HARMONY + "currentCircuitMultiplier";
    private static final String CALCULATED_EU_OUTPUT_NBT_TAG = EYE_OF_HARMONY + "outputEU_BigInt";
    private static final String PARALLEL_AMOUNT_NBT_TAG = EYE_OF_HARMONY + "parallelAmount";
    private static final String YIELD_NBT_TAG = EYE_OF_HARMONY + "yield";
    private static final String SUCCESSFUL_PARALLEL_AMOUNT_NBT_TAG = EYE_OF_HARMONY + "successfulParallelAmount";
    private static final String ASTRAL_ARRAY_AMOUNT_NBT_TAG = EYE_OF_HARMONY + "astralArrayAmount";
    private static final String CALCULATED_EU_INPUT_NBT_TAG = EYE_OF_HARMONY + "usedEU";
    private static final String EXTRA_PITY_CHANCE_BOOST_NBT_TAG = EYE_OF_HARMONY + "pityChance";
    private static final String PREVIOUS_RECIPE_CHANCE_NBT_TAG = EYE_OF_HARMONY + "previousChance";

    // Sub tags, less specific names required.
    private static final String STACK_SIZE = "stackSize";
    private static final String ITEM_STACK_NBT_TAG = "itemStack";
    private static final String FLUID_AMOUNT = "fluidAmount";
    private static final String FLUID_STACK_NBT_TAG = "fluidStack";

    public static final String PLANET_BLOCK = "planetBlock";

    public BigInteger outputEU_BigInt = BigInteger.ZERO;
    public long startEU = 0;
    public long currentCircuitMultiplier = 0;
    private static final int PARALLELS = 2_097_152;
    private static final String RAW_STAR_MODE = EYE_OF_HARMONY + "rawStarMode";
    private boolean outputsPending;
    private List<MachineOutput<ItemStack>> itemTotals = List.of();
    private List<MachineOutput<FluidStack>> fluidTotals = List.of();
    public boolean enableRawStarMatter = true;

    public List<ItemStackLong> outputItems = new ObjectArrayList<>();
    public List<FluidStackLong> outputFluids = new ObjectArrayList<>();

    public Object2LongMap<Fluid> validFluidMap = new Object2LongOpenHashMap<>() {

        private static final long serialVersionUID = -8452610443191188130L;

        {
            put(Materials.Hydrogen.mGas, 0L);
            put(Materials.Helium.mGas, 0L);
            put(Materials.RawStarMatter.mFluid, 0L);
        }
    };

    public EyeOfHarmonyRecipe currentRecipe;
    public boolean recipeRunning = false;
    public long astralArrayAmount = 50000;
    public long parallelAmount = PARALLELS;
    public long successfulParallelAmount = 0;
    public double hydrogenOverflowProbabilityAdjustment;
    public double heliumOverflowProbabilityAdjustment;
    public double stellarPlasmaOverflowProbabilityAdjustment;
    public double yield = 0;
    public BigInteger usedEU = BigInteger.ZERO;
    public double pityChance;
    public double successChance;
    public double previousRecipeChance;
    public long currentRecipeRocketTier;
    public FluidStackLong stellarPlasma;
    public FluidStackLong starMatter;

    public ETGWEyeOfHarmonyModule(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public ETGWEyeOfHarmonyModule(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new ETGWEyeOfHarmonyModule(this.mName);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        // Only for visual
        return TecTechRecipeMaps.eyeOfHarmonyRecipes;
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal("gtnl.machine.etgw_eye_of_harmony_module.recipe_type"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.0"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.1"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.2"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.3"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.4"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.5"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.6"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.7"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.8"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.9"))
            .addInfo(StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.info.10"))
            .beginStructureBlock(9, 5, 7, true)
            .addInputBus("0+", StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.casing"), 1)
            .addOutputBus("0+", StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.casing"), 1)
            .addInputHatch("0+", StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.casing"), 1)
            .addOutputHatch("0+", StatCollector.translateToLocal("gtnl.machine.egtw_eye_of_harmony_module.casing"), 1)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public void onModeChangeByScrewdriver(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        enableRawStarMatter = !enableRawStarMatter;
        scheduleRecipeCheckImmediate();
        getBaseMetaTileEntity().markDirty();
        aPlayer.addChatMessage(
            new ChatComponentText(
                "Use Raw Star Matter are now " + (enableRawStarMatter ? "enabled" : "disabled") + "."));
    }

    @Override
    public ProcessingLogic createProcessingLogic() {
        return null;
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing() {
        if (getPrimaryOutputBusME() == null || outputsPending && !outputItems.isEmpty())
            return CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
        if (getPrimaryOutputHatchME() == null || outputsPending) return CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
        ItemStack controllerStack = getControllerSlot();
        if (controllerStack == null) return SimpleCheckRecipeResult.ofFailure("gtnl.no_planet_block");

        currentRecipe = TecTech.eyeOfHarmonyRecipeStorage.recipeLookUp(controllerStack);
        if (currentRecipe == null) return CheckRecipeResultRegistry.NO_RECIPE;
        CheckRecipeResult result = processRecipe(currentRecipe);
        if (!result.wasSuccessful()) currentRecipe = null;
        return result;
    }

    public CheckRecipeResult processRecipe(EyeOfHarmonyRecipe recipeObject) {
        parallelAmount = PARALLELS;
        currentCircuitMultiplier = 0;
        MTEHatchInputBus inputBus = getPrimaryInputBus();
        if (inputBus == null) {
            return CheckRecipeResultRegistry.NO_RECIPE;
        }
        for (ItemStack itemStack : inputBus.getRealInventory()) {
            if (GTUtility.isAnyIntegratedCircuit(itemStack)) {
                currentCircuitMultiplier = MathHelper.clamp_int(itemStack.getItemDamage(), 0, 24);
                break;
            }
        }

        if (enableRawStarMatter) {
            if (getStellarPlasmaStored() < requiredStarMatter(recipeObject.getHeliumRequirement())) {
                return SimpleCheckRecipeResult.ofFailure("gtnl.no_stellar_plasma");
            }
        } else {
            if (getHydrogenStored() < recipeObject.getHydrogenRequirement()) {
                return SimpleCheckRecipeResult.ofFailure("gtnl.no_hydrogen");
            }

            if (getHeliumStored() < recipeObject.getHeliumRequirement()) {
                return SimpleCheckRecipeResult.ofFailure("gtnl.no_helium");
            }
        }

        int circuit = (int) currentCircuitMultiplier;
        long ticks = recipeObject.getRecipeTimeInTicks() / (10L << circuit);
        if (ticks > Integer.MAX_VALUE) return CheckRecipeResultRegistry.DURATION_OVERFLOW;
        startEU = recipeObject.getEUStartCost();
        usedEU = BigInteger.valueOf(startEU)
            .shiftLeft(3 * circuit)
            .negate();
        if (!WirelessNetworkManager.addEUToGlobalEnergyMap(ownerUUID, usedEU)) {
            return CheckRecipeResultRegistry.insufficientStartupPower(usedEU.abs());
        }
        outputEU_BigInt = BigInteger.valueOf(recipeObject.getEUOutput())
            .multiply(BigInteger.valueOf(100));
        mMaxProgresstime = (int) Math.max(1, ticks);
        calculateInputFluidExcessValues(recipeObject.getHydrogenRequirement(), recipeObject.getHeliumRequirement());
        successChance = Math.min(1.0, recipeChanceCalculator() + pityChance);
        currentRecipeRocketTier = recipeObject.getRocketTier();
        previousRecipeChance = successChance;

        // Excess fuel is consumed along with the batch and affects its success chance.
        if (enableRawStarMatter) {
            validFluidMap.put(Materials.RawStarMatter.mFluid, 0L);
        } else {
            validFluidMap.put(Materials.Hydrogen.mGas, 0L);
            validFluidMap.put(Materials.Helium.mGas, 0L);
        }

        outputFluids = recipeObject.getOutputFluids();
        outputItems = recipeObject.getOutputItems();

        starMatter = null;
        stellarPlasma = null;
        for (FluidStackLong fluid : outputFluids) {
            if (fluid.fluidStack.getFluid() == Materials.RawStarMatter.mFluid) {
                stellarPlasma = new FluidStackLong(fluid);
            } else if (fluid.fluidStack.isFluidEqual(Materials.WhiteDwarfMatter.getMolten(1))
                || fluid.fluidStack.isFluidEqual(Materials.BlackDwarfMatter.getMolten(1))
                || fluid.fluidStack.isFluidEqual(Materials.Universium.getMolten(1))) {
                    starMatter = new FluidStackLong(fluid);
                }
        }
        successfulParallelAmount = GTNLParallelHelper
            .calculateIntegralChancedOutputMultiplier((int) Math.round(successChance * 10_000), PARALLELS);
        yield = (double) successfulParallelAmount / PARALLELS;
        for (ItemStackLong itemStackLong : outputItems) {
            itemStackLong.stackSize *= successfulParallelAmount;
        }

        for (FluidStackLong fluidStackLong : outputFluids) {
            fluidStackLong.amount *= successfulParallelAmount;
        }

        updateSlots();

        recipeRunning = true;
        refreshOutputTotals();
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public List<MachineOutput<ItemStack>> itemTotals() {
        return itemTotals;
    }

    @Override
    public List<MachineOutput<FluidStack>> fluidTotals() {
        return fluidTotals;
    }

    private void refreshOutputTotals() {
        MachineOutput.Batch batch = new MachineOutput.Batch();
        for (ItemStackLong item : outputItems) batch.addItem(item.itemStack, item.stackSize);
        for (FluidStackLong fluid : outputFluids) batch.addFluid(fluid.fluidStack, fluid.amount);
        itemTotals = batch.itemTotals();
        fluidTotals = batch.fluidTotals();
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        super.stopMachine(reason);
        if (!recipeRunning) return;
        recipeRunning = false;
        outputItems.clear();
        outputFluids.clear();
        itemTotals = List.of();
        fluidTotals = List.of();
        outputEU_BigInt = BigInteger.ZERO;
    }

    private static long requiredStarMatter(long helium) {
        return helium - helium / 5;
    }

    private void calculateInputFluidExcessValues(final long hydrogenRecipeRequirement,
        final long heliumRecipeRequirement) {

        double hydrogenStored = getHydrogenStored();
        double heliumStored = getHeliumStored();
        double stellarPlasmaStored = getStellarPlasmaStored();

        double hydrogenExcessPercentage = hydrogenStored / hydrogenRecipeRequirement - 1;
        double heliumExcessPercentage = heliumStored / heliumRecipeRequirement - 1;
        double stellarPlasmaExcessPercentage = stellarPlasmaStored / requiredStarMatter(heliumRecipeRequirement) - 1;

        hydrogenOverflowProbabilityAdjustment = 1 - Math.exp(-Math.pow(30 * hydrogenExcessPercentage, 2));
        heliumOverflowProbabilityAdjustment = 1 - Math.exp(-Math.pow(30 * heliumExcessPercentage, 2));
        stellarPlasmaOverflowProbabilityAdjustment = 1 - Math.exp(-Math.pow(30 * stellarPlasmaExcessPercentage, 2));
    }

    private double recipeChanceCalculator() {
        double chance = 0.8;

        if (enableRawStarMatter) {
            chance -= stellarPlasmaOverflowProbabilityAdjustment;
        } else {
            chance -= (hydrogenOverflowProbabilityAdjustment + heliumOverflowProbabilityAdjustment);
        }

        return MathHelper.clamp_double(chance, 0.0, 1.0);
    }

    private long getHydrogenStored() {
        return validFluidMap.getLong(Materials.Hydrogen.mGas);
    }

    private long getHeliumStored() {
        return validFluidMap.getLong(Materials.Helium.mGas);
    }

    private long getStellarPlasmaStored() {
        return validFluidMap.getLong(Materials.RawStarMatter.mFluid);
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (aBaseMetaTileEntity.isServerSide() && isConnected) {
            mTotalRunTime++;
            if (mEfficiency < 0) {
                mEfficiency = 0;
            }

            if (--mUpdate == 0 || --mStartUpCheck == 0
                || cyclicUpdate()
                || aBaseMetaTileEntity.hasWorkJustBeenEnabled()) {
                clearHatches();

                if (aBaseMetaTileEntity instanceof BaseTileEntity) {
                    ((BaseTileEntity) aBaseMetaTileEntity).ignoreUnloadedChunks = mMachine;
                }
                mMachine = checkStructure(true, aBaseMetaTileEntity);
            }

            if (mStartUpCheck < 0) {
                if (mMachine) {
                    byte Tick = (byte) (aTick % 20);
                    if (CommonValues.MULTI_CHECK_AT == Tick) {
                        checkMaintenance();
                    }

                    if (mMaxProgresstime > 0 && doRandomMaintenanceDamage()) {
                        if (onRunningTick(mInventory[1])) {
                            if (!polluteEnvironment(getPollutionPerTick(mInventory[1]))) {
                                stopMachine(ShutDownReasonRegistry.POLLUTION_FAIL);
                            }

                            if (mMaxProgresstime > 0 && ++mProgresstime >= mMaxProgresstime) {
                                outputAfterRecipe();
                                addClassicOutputs();
                                updateSlots();
                                mProgresstime = 0;
                                mMaxProgresstime = 0;
                                mEfficiencyIncrease = 0;
                                mLastWorkingTick = mTotalRunTime;

                                if (aBaseMetaTileEntity.isAllowedToWork()) {
                                    if (checkRecipe()) {
                                        mEfficiency = 10000;
                                    } else {
                                        afterRecipeCheckFailed();
                                    }
                                    updateSlots();
                                } else {
                                    stopMachine(ShutDownReasonRegistry.NONE);
                                }
                            }
                        }
                    } else if (shouldCheckRecipeThisTick(aTick, aBaseMetaTileEntity)) {
                        if (aBaseMetaTileEntity.isAllowedToWork()) {
                            if (checkRecipe()) {
                                mEfficiency = 10000;
                            } else {
                                afterRecipeCheckFailed();
                            }
                            updateSlots();
                        }
                    }

                } else if (aBaseMetaTileEntity.isAllowedToWork()) {
                    stopMachine(ShutDownReasonRegistry.STRUCTURE_INCOMPLETE);
                }
            }

            aBaseMetaTileEntity.setActive(mMaxProgresstime > 0);
            boolean active = aBaseMetaTileEntity.isActive() && mPollution > 0;
            setMufflers(active);
        } else if (aBaseMetaTileEntity.isClientSide()) {
            doActivitySound(getActivitySoundLoop());
        }
    }

    private boolean cyclicUpdate() {
        if (mUpdate <= -1000) {
            mUpdate = 0;
            return true;
        }
        return false;
    }

    public void afterRecipeCheckFailed() {
        mOutputItems = null;
        mOutputFluids = null;
        mEfficiency = 0;
        mEfficiencyIncrease = 0;
        mProgresstime = 0;
        mMaxProgresstime = 0;
    }

    public void addClassicOutputs() {
        if (mOutputItems != null) {
            for (ItemStack tStack : mOutputItems) {
                if (tStack != null) {
                    addOutputPartial(tStack);
                }
            }
        }
        mOutputItems = null;

        if (mOutputFluids != null) {
            if (mOutputFluids.length == 1) {
                for (FluidStack tStack : mOutputFluids) {
                    if (tStack != null) {
                        addOutput(tStack);
                    }
                }
            } else if (mOutputFluids.length > 1) {
                addFluidOutputs(mOutputFluids);
            }
        }
        mOutputFluids = null;
    }

    public void outputAfterRecipe() {
        if (!recipeRunning) return;
        recipeRunning = false;
        itemTotals = List.of();
        fluidTotals = List.of();
        WirelessNetworkManager.addEUToGlobalEnergyMap(ownerUUID, outputEU_BigInt);
        startEU = 0;
        outputEU_BigInt = BigInteger.ZERO;

        long failures = parallelAmount - successfulParallelAmount;
        if (failures > 0) {
            long compensation = (7_200L << (currentRecipeRocketTier + 1)) * failures;
            outputFluids.add(new FluidStackLong(Materials.SpaceTime.getMolten(1), compensation));
        }
        pityChance = failures > 0 ? Math.min(1.0, pityChance + 0.1) : 0;
        flushPendingOutputs();
    }

    private void flushPendingOutputs() {
        MTEHatchOutputBusME bus = getPrimaryOutputBusME();
        MTEHatchOutputME hatch = getPrimaryOutputHatchME();
        if (bus != null) {
            outputItems.removeIf(item -> {
                if (item.stackSize <= 0) return true;
                item.stackSize = deliver(bus.getProvider(), AEItemStack.create(item.itemStack), item.stackSize);
                return item.stackSize == 0;
            });
        }
        if (hatch != null) {
            outputFluids.removeIf(fluid -> {
                if (fluid.amount <= 0) return true;
                fluid.amount = deliver(hatch.getProvider(), AEFluidStack.create(fluid.fluidStack), fluid.amount);
                return fluid.amount == 0;
            });
        }
        outputsPending = !outputItems.isEmpty() || !outputFluids.isEmpty();
        getBaseMetaTileEntity().markDirty();
    }

    private static <T extends IAEStack<T>> long deliver(MTEHatchOutputMEBase<T> provider, T stack, long amount) {
        long offered = provider.getCheckMode() ? Math.min(amount, provider.getPhysicalSpace()) : amount;
        if (offered <= 0) return amount;
        stack.setStackSize(offered);
        provider.storePartial(stack, false);
        return amount - offered + stack.getStackSize();
    }

    @Override
    public void onPreTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPreTick(aBaseMetaTileEntity, aTick);

        if (!aBaseMetaTileEntity.isServerSide()) return;
        if (aTick == 1) {
            ownerUUID = getBaseMetaTileEntity().getOwnerUuid();
            WirelessNetworkManager.strongCheckOrAddUser(ownerUUID);
        }

        if (!mMachine || aTick % 20 != 0) return;
        if (outputsPending && isConnected) {
            flushPendingOutputs();
            if (!outputsPending) scheduleRecipeCheckImmediate();
        }
        if (isConnected && !recipeRunning && !outputsPending && aBaseMetaTileEntity.isAllowedToWork())
            drainFluidFromHatchesAndStoreInternally();
    }

    private void drainFluidFromHatchesAndStoreInternally() {
        boolean drained = false;
        for (MTEHatchInput hatch : GTUtility.validMTEList(mInputHatches)) {
            setHatchRecipeMap(hatch);
            if (hatch instanceof MTEHatchInputME) {
                // Outside a recipe transaction the ME hatch exposes configuration stacks only.
                ItemStack controller = getControllerSlot();
                if (controller == null) continue;
                EyeOfHarmonyRecipe recipe = TecTech.eyeOfHarmonyRecipeStorage.recipeLookUp(controller);
                if (recipe == null) continue;
                if (enableRawStarMatter) {
                    drained |= drainFuel(
                        hatch,
                        Materials.RawStarMatter.mFluid,
                        requiredStarMatter(recipe.getHeliumRequirement()) - getStellarPlasmaStored());
                } else {
                    drained |= drainFuel(
                        hatch,
                        Materials.Hydrogen.mGas,
                        recipe.getHydrogenRequirement() - getHydrogenStored());
                    drained |= drainFuel(
                        hatch,
                        Materials.Helium.mGas,
                        recipe.getHeliumRequirement() - getHeliumStored());
                }
            } else {
                for (Fluid fuel : validFluidMap.keySet()) drained |= drainFuel(hatch, fuel, Integer.MAX_VALUE);
            }
        }
        if (drained) {
            updateSlots();
            scheduleRecipeCheckImmediate();
            getBaseMetaTileEntity().markDirty();
        }
    }

    private boolean drainFuel(MTEHatchInput hatch, Fluid fuel, long requested) {
        if (requested <= 0) return false;
        FluidStack drained = hatch
            .drain(ForgeDirection.UNKNOWN, new FluidStack(fuel, (int) Math.min(requested, Integer.MAX_VALUE)), true);
        if (drained == null || drained.amount <= 0) return false;
        validFluidMap.merge(fuel, drained.amount, Long::sum);
        return true;
    }

    @Override
    public void initDefaultModes(NBTTagCompound aNBT) {
        super.initDefaultModes(aNBT);
        if (aNBT != null && aNBT.hasKey(PLANET_BLOCK) && getControllerSlot() == null) {
            mInventory[getControllerSlotIndex()] = new ItemStack(ModBlocks.getBlock(aNBT.getString(PLANET_BLOCK)));
            aNBT.removeTag(PLANET_BLOCK);
        }
    }

    @Override
    public void setItemNBT(NBTTagCompound NBT) {
        NBT.setBoolean(RAW_STAR_MODE, enableRawStarMatter);
        if (astralArrayAmount > 0) NBT.setLong(ASTRAL_ARRAY_AMOUNT_NBT_TAG, astralArrayAmount);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        // Save the quantity of fluid stored inside the controller.
        validFluidMap.forEach((key, value) -> aNBT.setLong("stored." + key.getUnlocalizedName(), value));

        aNBT.setBoolean(RECIPE_RUNNING_NBT_TAG, recipeRunning);
        aNBT.setBoolean(RAW_STAR_MODE, enableRawStarMatter);
        aNBT.setBoolean("outputsPending", outputsPending);
        aNBT.setDouble(RECIPE_SUCCESS_CHANCE_NBT_TAG, successChance);
        aNBT.setLong(ROCKET_TIER_NBT_TAG, currentRecipeRocketTier);
        aNBT.setLong(PARALLEL_AMOUNT_NBT_TAG, parallelAmount);
        aNBT.setLong(CURRENT_CIRCUIT_MULTIPLIER_TAG, currentCircuitMultiplier);
        aNBT.setLong(SUCCESSFUL_PARALLEL_AMOUNT_NBT_TAG, successfulParallelAmount);
        aNBT.setDouble(YIELD_NBT_TAG, yield);
        aNBT.setLong(ASTRAL_ARRAY_AMOUNT_NBT_TAG, astralArrayAmount);
        aNBT.setByteArray(CALCULATED_EU_OUTPUT_NBT_TAG, outputEU_BigInt.toByteArray());
        aNBT.setByteArray(CALCULATED_EU_INPUT_NBT_TAG, usedEU.toByteArray());
        aNBT.setDouble(EXTRA_PITY_CHANCE_BOOST_NBT_TAG, pityChance);
        aNBT.setDouble(PREVIOUS_RECIPE_CHANCE_NBT_TAG, previousRecipeChance);

        // Store damage values/stack sizes of GT items being outputted.
        NBTTagCompound itemStackListNBTTag = new NBTTagCompound();
        itemStackListNBTTag.setLong(NUMBER_OF_ITEMS_NBT_TAG, outputItems.size());

        int index = 0;
        for (ItemStackLong itemStackLong : outputItems) {
            // Save stack size to NBT.
            itemStackListNBTTag.setLong(index + STACK_SIZE, itemStackLong.stackSize);

            // Save ItemStack to NBT.
            aNBT.setTag(index + ITEM_STACK_NBT_TAG, itemStackLong.itemStack.writeToNBT(new NBTTagCompound()));

            index++;
        }

        aNBT.setTag(ITEM_OUTPUT_NBT_TAG, itemStackListNBTTag);

        // Store damage values/stack sizes of GT fluids being outputted.
        NBTTagCompound fluidStackListNBTTag = new NBTTagCompound();
        fluidStackListNBTTag.setLong(NUMBER_OF_FLUIDS_NBT_TAG, outputFluids.size());

        int indexFluids = 0;
        for (FluidStackLong fluidStackLong : outputFluids) {
            // Save fluid amount to NBT.
            fluidStackListNBTTag.setLong(indexFluids + FLUID_AMOUNT, fluidStackLong.amount);

            // Save FluidStack to NBT.
            aNBT.setTag(indexFluids + FLUID_STACK_NBT_TAG, fluidStackLong.fluidStack.writeToNBT(new NBTTagCompound()));

            indexFluids++;
        }

        aNBT.setTag(FLUID_OUTPUT_NBT_TAG, fluidStackListNBTTag);

        if (starMatter != null && stellarPlasma != null) {

            NBTTagCompound fixedRecipeOutputs = new NBTTagCompound();

            fixedRecipeOutputs.setLong(0 + FLUID_AMOUNT, starMatter.amount);
            aNBT.setTag(CURRENT_RECIPE_STAR_MATTER_TAG, starMatter.fluidStack.writeToNBT(new NBTTagCompound()));

            fixedRecipeOutputs.setLong(1 + FLUID_AMOUNT, stellarPlasma.amount);
            aNBT.setTag(CURRENT_RECIPE_STELLAR_PLASMA_TAG, stellarPlasma.fluidStack.writeToNBT(new NBTTagCompound()));

            aNBT.setTag(CURRENT_RECIPE_FIXED_OUTPUTS_TAG, fixedRecipeOutputs);
        }

        super.saveNBTData(aNBT);
    }

    @Override
    public void loadNBTData(final NBTTagCompound aNBT) {

        // Load the quantity of fluid stored inside the controller.
        validFluidMap
            .forEach((key, value) -> validFluidMap.put(key, aNBT.getLong("stored." + key.getUnlocalizedName())));

        // Load other stuff from NBT.
        recipeRunning = aNBT.getBoolean(RECIPE_RUNNING_NBT_TAG);
        successChance = aNBT.getDouble(RECIPE_SUCCESS_CHANCE_NBT_TAG);
        currentRecipeRocketTier = aNBT.getLong(ROCKET_TIER_NBT_TAG);
        currentCircuitMultiplier = aNBT.getLong(CURRENT_CIRCUIT_MULTIPLIER_TAG);
        enableRawStarMatter = !aNBT.hasKey(RAW_STAR_MODE) || aNBT.getBoolean(RAW_STAR_MODE);
        outputsPending = aNBT.getBoolean("outputsPending");
        parallelAmount = PARALLELS;
        outputItems.clear();
        outputFluids.clear();
        itemTotals = List.of();
        fluidTotals = List.of();
        yield = aNBT.getDouble(YIELD_NBT_TAG);
        successfulParallelAmount = aNBT.getLong(SUCCESSFUL_PARALLEL_AMOUNT_NBT_TAG);
        astralArrayAmount = aNBT.getLong(ASTRAL_ARRAY_AMOUNT_NBT_TAG);
        byte[] output = aNBT.getByteArray(CALCULATED_EU_OUTPUT_NBT_TAG);
        byte[] input = aNBT.getByteArray(CALCULATED_EU_INPUT_NBT_TAG);
        outputEU_BigInt = output.length == 0 ? BigInteger.ZERO : new BigInteger(output);
        usedEU = input.length == 0 ? BigInteger.ZERO : new BigInteger(input);
        pityChance = aNBT.getDouble(EXTRA_PITY_CHANCE_BOOST_NBT_TAG);
        previousRecipeChance = aNBT.getDouble(PREVIOUS_RECIPE_CHANCE_NBT_TAG);

        // Load damage values/stack sizes of GT items being outputted and convert back to items.
        NBTTagCompound tempItemTag = aNBT.getCompoundTag(ITEM_OUTPUT_NBT_TAG);

        // Iterate over all stored items.
        for (int index = 0; index < tempItemTag.getInteger(NUMBER_OF_ITEMS_NBT_TAG); index++) {

            // Load stack size from NBT.
            long stackSize = tempItemTag.getLong(index + STACK_SIZE);

            // Load ItemStack from NBT.
            ItemStack itemStack = ItemStack.loadItemStackFromNBT(aNBT.getCompoundTag(index + ITEM_STACK_NBT_TAG));

            if (itemStack != null) outputItems.add(new ItemStackLong(itemStack, stackSize));
        }

        // Load damage values/fluid amounts of GT fluids being outputted and convert back to fluids.
        NBTTagCompound tempFluidTag = aNBT.getCompoundTag(FLUID_OUTPUT_NBT_TAG);

        // Iterate over all stored fluids.
        for (int indexFluids = 0; indexFluids < tempFluidTag.getInteger(NUMBER_OF_FLUIDS_NBT_TAG); indexFluids++) {

            // Load fluid amount from NBT.
            long fluidAmount = tempFluidTag.getLong(indexFluids + FLUID_AMOUNT);

            // Load FluidStack from NBT.
            FluidStack fluidStack = FluidStack
                .loadFluidStackFromNBT(aNBT.getCompoundTag(indexFluids + FLUID_STACK_NBT_TAG));

            if (fluidStack != null) outputFluids.add(new FluidStackLong(fluidStack, fluidAmount));
        }

        tempFluidTag = aNBT.getCompoundTag(CURRENT_RECIPE_FIXED_OUTPUTS_TAG);
        FluidStack star = FluidStack.loadFluidStackFromNBT(aNBT.getCompoundTag(CURRENT_RECIPE_STAR_MATTER_TAG));
        FluidStack plasma = FluidStack.loadFluidStackFromNBT(aNBT.getCompoundTag(CURRENT_RECIPE_STELLAR_PLASMA_TAG));
        starMatter = star == null ? null : new FluidStackLong(star, tempFluidTag.getLong(0 + FLUID_AMOUNT));
        stellarPlasma = plasma == null ? null : new FluidStackLong(plasma, tempFluidTag.getLong(1 + FLUID_AMOUNT));

        super.loadNBTData(aNBT);
        if (recipeRunning) {
            mMaxProgresstime = Math.max(1, mMaxProgresstime);
            yield = (double) successfulParallelAmount / parallelAmount;
            refreshOutputTotals();
        }
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        int existingErrors = errors.size();
        super.checkMachine(aBaseMetaTileEntity, aStack, errors);
        if (errors.size() > existingErrors) return;
        if (!mDualInputHatches.isEmpty()) {
            errors.add(StructureErrors.of("GT5U.gui.text.structure_error.crib_not_allowed"));
        }

        // Check if there are output buses
        checkHasOutputBus(errors);

        // Check if there is 1 output hatch
        checkOneOutputHatch(errors);

        if (mInputBusses.size() != 1) {
            errors.add(StructureErrors.hatchCount(ErrorType.NOT_MATCH, InputBus, mInputBusses.size(), 1));
        } else if (mInputBusses.get(0) instanceof MTEHatchInputBusME) {
            errors.add(StructureErrors.of("GT5U.gui.text.structure_error.stocking_input_bus_not_allowed"));
        }

        // Make sure there are no energy hatches.
        if (!mEnergyHatches.isEmpty() || !mExoticEnergyHatches.isEmpty()) {
            errors.add(StructureErrorRegistry.NO_ENERGY_HATCH_NEEDED);
        }

        // Make sure there are 2 input hatches.
        checkHatchExact(errors, InputHatch, 2);
    }

    public MTEHatchInputBus getPrimaryInputBus() {
        if (mInputBusses.size() != 1) {
            return null;
        }
        MTEHatchInputBus inputBus = mInputBusses.get(0);
        if (inputBus == null || !inputBus.isValid()) {
            return null;
        }
        return inputBus;
    }

    public MTEHatchOutputBusME getPrimaryOutputBusME() {
        if (mOutputBusses.size() != 1) {
            return null;
        }
        if (!(mOutputBusses.get(0) instanceof MTEHatchOutputBusME outputBus) || !outputBus.isValid()) {
            return null;
        }
        return outputBus;
    }

    public MTEHatchOutputME getPrimaryOutputHatchME() {
        if (mOutputHatches.size() != 1) {
            return null;
        }
        if (!(mOutputHatches.get(0) instanceof MTEHatchOutputME outputHatch) || !outputHatch.isValid()) {
            return null;
        }
        return outputHatch;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public SoundResource getActivitySoundLoop() {
        return SoundResource.GT_MACHINES_EYE_OF_HARMONY_LOOP;
    }

    @Override
    public String[] getInfoData() {
        ObjectArrayList<String> str = new ObjectArrayList<>(Arrays.asList(super.getInfoData()));
        str.add(
            EnumChatFormatting.GOLD.toString() + EnumChatFormatting.STRIKETHROUGH
                + "-------------"
                + EnumChatFormatting.RESET
                + EnumChatFormatting.GOLD
                + " Control Block Statistics "
                + EnumChatFormatting.STRIKETHROUGH
                + "-------------");
        str.add(
            EnumChatFormatting.GOLD.toString() + EnumChatFormatting.STRIKETHROUGH
                + "-----------------"
                + EnumChatFormatting.RESET
                + EnumChatFormatting.GOLD
                + " Internal Storage "
                + EnumChatFormatting.STRIKETHROUGH
                + "----------------");
        validFluidMap.forEach(
            (key, value) -> str.add(
                EnumChatFormatting.BLUE + key.getLocalizedName()
                    + EnumChatFormatting.RESET
                    + " : "
                    + EnumChatFormatting.RED
                    + NumberFormatUtil.formatNumber(value)));
        str.add(
            EnumChatFormatting.BLUE + "Astral Array Fabricators"
                + EnumChatFormatting.RESET
                + " : "
                + EnumChatFormatting.RED
                + NumberFormatUtil.formatNumber(astralArrayAmount));
        if (recipeRunning) {
            str.add(
                EnumChatFormatting.GOLD.toString() + EnumChatFormatting.STRIKETHROUGH
                    + "-----------------"
                    + EnumChatFormatting.RESET
                    + EnumChatFormatting.GOLD
                    + " Other Stats "
                    + EnumChatFormatting.STRIKETHROUGH
                    + "-----------------");
            str.add(
                "Recipe Success Chance: " + EnumChatFormatting.RED
                    + NumberFormatUtil.formatNumber(successChance * 100)
                    + EnumChatFormatting.RESET
                    + "%");
            str.add(
                "Recipe Yield: " + EnumChatFormatting.RED
                    + NumberFormatUtil.formatNumber(100 * yield)
                    + EnumChatFormatting.RESET
                    + "%");
            str.add(
                "Effective Astral Array Fabricators: " + EnumChatFormatting.RED
                    + NumberFormatUtil.formatNumber(astralArrayAmount));
            str.add("Total Parallel: " + EnumChatFormatting.RED + NumberFormatUtil.formatNumber(parallelAmount));
            str.add(
                "EU Output: " + EnumChatFormatting.RED
                    + Util.toStandardForm(outputEU_BigInt)
                    + EnumChatFormatting.RESET
                    + " EU");
            str.add(
                "EU Input:  " + EnumChatFormatting.RED
                    + Util.toStandardForm(usedEU.abs())
                    + EnumChatFormatting.RESET
                    + " EU");
            int currentMaxProgresstime = Math.max(maxProgresstime(), 1);
            for (MachineOutput<FluidStack> fluid : fluidTotals) {
                str.add(
                    "Batch " + fluid.stack()
                        .getLocalizedName()
                        + " Output: "
                        + EnumChatFormatting.RED
                        + NumberFormatUtil.formatNumber(fluid.amount())
                        + EnumChatFormatting.RESET
                        + " L, "
                        + EnumChatFormatting.YELLOW
                        + NumberFormatUtil.formatNumber(fluid.amount() * 20.0 / currentMaxProgresstime)
                        + EnumChatFormatting.RESET
                        + " L/s");
            }
            BigInteger euPerTick = (outputEU_BigInt.subtract(usedEU.abs()))
                .divide(BigInteger.valueOf(currentMaxProgresstime));

            str.add(
                "Estimated EU/t: " + EnumChatFormatting.RED
                    + Util.toStandardForm(euPerTick)
                    + EnumChatFormatting.RESET
                    + " EU/t");
        }
        str.add(
            EnumChatFormatting.GOLD.toString() + EnumChatFormatting.STRIKETHROUGH
                + "-----------------------------------------------------");
        return str.toArray(new String[0]);
    }
}
