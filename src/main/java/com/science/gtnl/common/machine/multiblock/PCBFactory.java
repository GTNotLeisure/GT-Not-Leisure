package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase.CustomHatchElement.ParallelCon;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.google.common.collect.ImmutableMap;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.api.IControllerUpgrade;
import com.science.gtnl.common.gui.modularui.multiblock.PCBFactoryGui;
import com.science.gtnl.common.machine.multiMachineBase.WirelessEnergyMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.machine.MachineOutput;
import com.science.gtnl.utils.recipes.GTNLOverclockCalculator;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;
import com.science.gtnl.utils.recipes.GTNLProcessingLogic;

import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.Textures;
import gregtech.api.enums.TickTime;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.recipe.metadata.PCBFactoryTierKey;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipeConstants;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.GTUtility;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.api.util.tooltip.TooltipHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.IRecipeProcessingAwareHatch;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gtPlusPlus.core.material.MaterialsAlloy;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import lombok.Getter;
import lombok.Setter;
import tectech.thing.CustomItemList;

@IMetaTileEntity.SkipGenerateDescription
public class PCBFactory extends WirelessEnergyMultiMachineBase<PCBFactory>
    implements ISurvivalConstructable, IControllerUpgrade {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String STRUCTURE_PIECE_MAIN_T2 = "main_t2";
    private static final String STRUCTURE_PIECE_MAIN_T3 = "main_t3";
    private static final String PCBF_T1_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/pcb_factory_t1";
    private static final String PCBF_T2_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/pcb_factory_t2";
    private static final String PCBF_T3_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/pcb_factory_t3";
    private static final int HORIZONTAL_OFF_SET = 6;
    private static final int VERTICAL_OFF_SET = 12;
    private static final int DEPTH_OFF_SET = 1;
    private static final int HORIZONTAL_OFF_SET_T2 = 9;
    private static final int VERTICAL_OFF_SET_T2 = 26;
    private static final int DEPTH_OFF_SET_T2 = -14;
    private static final int HORIZONTAL_OFF_SET_T3 = 23;
    private static final int VERTICAL_OFF_SET_T3 = 16;
    private static final int DEPTH_OFF_SET_T3 = -17;
    private static final String[][] shape = StructureUtils.readStructureFromFile(PCBF_T1_STRUCTURE_FILE_PATH);
    private static final String[][] shape_t2 = StructureUtils.readStructureFromFile(PCBF_T2_STRUCTURE_FILE_PATH);
    private static final String[][] shape_t3 = StructureUtils.readStructureFromFile(PCBF_T3_STRUCTURE_FILE_PATH);

    public static final ItemStack[] REQUIRED_ITEMS = new ItemStack[] {
        GTUtility.copyAmountUnsafe(256, ItemList.InfinityCooledCasing.get(1)),
        GTUtility.copyAmountUnsafe(256, ItemList.ReinforcedPhotolithographicFrameworkCasing.get(1)),
        GTUtility.copyAmountUnsafe(128, CustomItemList.Godforge_HarmonicPhononTransmissionConduit.get(1)),
        GTUtility.copyAmountUnsafe(128, CustomItemList.EOH_Reinforced_Spatial_Casing.get(1)),
        GTUtility.copyAmountUnsafe(128, GregtechItemList.SpaceTimeContinuumRipper.get(1)),
        GTOreDictUnificator.get(OrePrefixes.wireGt16, Materials.SuperconductorUMV, 64),
        GTOreDictUnificator.get(OrePrefixes.plateSuperdense, Materials.Netherite, 16),
        GTOreDictUnificator.get(OrePrefixes.plateSuperdense, Materials.TranscendentMetal, 16),
        GTOreDictUnificator.get(OrePrefixes.plateSuperdense, Materials.ProtoHalkonite, 16),
        GTOreDictUnificator.get(OrePrefixes.plateSuperdense, Materials.SixPhasedCopper, 16),
        GTOreDictUnificator.get(OrePrefixes.plateSuperdense, Materials.SpaceTime, 16), ItemList.ZPM6.get(8),
        ItemList.Robot_Arm_UIV.get(64), ItemList.Conveyor_Module_UIV.get(64), ItemList.Field_Generator_UEV.get(64) };

    private static final int DISTILLED_WATER_INTERVAL = TickTime.SECOND * 5;
    private static final int LOW_GRADE_WATER_PER_PARALLEL = 100;
    private static final int HIGH_GRADE_WATER_PER_PARALLEL = 50;
    private static final double MACHINE_TIER_BONUS = 0.1;
    private static final int PERFECT_OVERCLOCK_TIER = 3;
    public static FluidStack DISTILLED_WATER = GTModHandler.getDistilledWater(7500);
    public static ItemStack T1NANITE = GTOreDictUnificator.get(OrePrefixes.nanite, Materials.Neutronium, 1);
    public static ItemStack T2NANITE = GTOreDictUnificator.get(OrePrefixes.nanite, Materials.Silver, 1);
    public static ItemStack T3NANITE = GTOreDictUnificator.get(OrePrefixes.nanite, Materials.Gold, 1);
    public static FluidStack[] PURIFIED_WATER = new FluidStack[] { Materials.Grade1PurifiedWater.getFluid(1),
        Materials.Grade3PurifiedWater.getFluid(1), Materials.Grade5PurifiedWater.getFluid(1),
        Materials.Grade7PurifiedWater.getFluid(1), Materials.Grade2PurifiedWater.getFluid(1),
        Materials.Grade4PurifiedWater.getFluid(1), Materials.Grade6PurifiedWater.getFluid(1),
        Materials.Grade8PurifiedWater.getFluid(1) };

    @Getter
    public ItemStack[] storedUpgradeWindowItems = new ItemStack[16];
    @Getter
    public ItemStackHandler upgradeInputSlotHandler = new ItemStackHandler(16);
    @Getter
    public int[] upgradePaidCosts = new int[REQUIRED_ITEMS.length];

    @Getter
    @Setter
    public boolean upgradeConsumed = false;

    public ObjectArrayList<MTEHatchInput> mWaterInputHatches = new ObjectArrayList<>();
    public int machineTier;

    private final Map<Materials, ItemStack> nanites = new Reference2ObjectOpenHashMap<>(2);
    private WaterSupply waterSupply;

    public PCBFactory(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public PCBFactory(String aName) {
        super(aName);
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new PCBFactoryGui(this);
    }

    public int getMachineTierForGui() {
        return machineTier;
    }

    public void setMachineTierFromGui(int machineTier) {
        this.machineTier = machineTier;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new PCBFactory(this.mName);
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        if (side == facing) {
            if (aActive) return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public void updateHatchTexture() {
        super.updateHatchTexture();
        for (MTEHatch h : mWaterInputHatches) h.updateTexture(Casings.PressureContainmentCasing.getTextureId());
    }

    @Override
    public int getCasingTextureID() {
        return Casings.AdvancedIridiumPlatedMachineCasing.getTextureId();
    }

    @Override
    public void startRecipeProcessing() {
        for (MTEHatchInput hatch : GTUtility.validMTEList(mWaterInputHatches)) {
            if (hatch instanceof IRecipeProcessingAwareHatch aware) {
                aware.startRecipeProcessing();
            }
        }
        super.startRecipeProcessing();
    }

    @Override
    public void endRecipeProcessing() {
        for (MTEHatchInput hatch : GTUtility.validMTEList(mWaterInputHatches)) {
            if (hatch instanceof IRecipeProcessingAwareHatch aware) {
                setResultIfFailure(aware.endRecipeProcessing(this));
            }
        }
        super.endRecipeProcessing();
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        try {
            CheckRecipeResult result = super.checkProcessing();
            if (result.wasSuccessful() && !wirelessMode) {
                depletePurifiedWater();
                // Wireless processing already merges identical board stacks.
                if (mOutputItems != null && mOutputItems.length > 1) {
                    mOutputItems = new MachineOutput.Batch().add(mOutputItems, null)
                        .itemStacks(1, 1);
                }
            }
            return result;
        } finally {
            waterSupply = null;
            nanites.clear();
        }
    }

    @Override
    protected void collectWirelessOutputs() {
        depletePurifiedWater();
        super.collectWirelessOutputs();
    }

    private boolean hasNanite(Materials material) {
        // A recipe check can visit hundreds of patterns. Nanites are reusable across this batch only.
        ItemStack cached = nanites.get(material);
        if (cached != null && cached.stackSize > 0) return true;
        if (cached == null && nanites.containsKey(material)) return false;

        ItemStack nanite = GTOreDictUnificator.get(OrePrefixes.nanite, material, 1);
        for (ItemStack stored : getAllStoredInputs()) {
            if (stored != null && stored.stackSize > 0 && GTUtility.areStacksEqual(stored, nanite)) {
                nanites.put(material, stored);
                return true;
            }
        }
        nanites.put(material, null);
        return false;
    }

    @Override
    public ProcessingLogic createProcessingLogic() {
        return new WirelessProcessingLogic() {

            private int waterLimit;

            @Override
            public @NotNull CheckRecipeResult validateRecipe(@NotNull GTRecipe recipe) {
                Materials naniteMaterial = recipe.getMetadata(GTRecipeConstants.PCB_NANITE_MATERIAL);
                if (naniteMaterial != null && !hasNanite(naniteMaterial)) {
                    return SimpleCheckRecipeResult.ofFailure("gtnl.nanites_missing");
                }

                int requiredPCBTier = recipe.getMetadataOrDefault(PCBFactoryTierKey.INSTANCE, 1);
                if (requiredPCBTier > machineTier)
                    return CheckRecipeResultRegistry.insufficientMachineTier(requiredPCBTier);

                if (waterSupply == null) waterSupply = new WaterSupply();
                waterLimit = waterSupply.availableRuns(requiredPCBTier);
                if (waterLimit == 0) return CheckRecipeResultRegistry.NO_RECIPE;

                return super.validateRecipe(recipe);
            }

            @Override
            public @NotNull GTNLParallelHelper createParallelHelper(@NotNull GTRecipe recipe) {
                return super.createParallelHelper(recipe).setMaxTotalParallel(waterLimit)
                    .setItemOutputMultiplier(2);
            }

            @Override
            public @NotNull GTNLOverclockCalculator createOverclockCalculator(@NotNull GTRecipe recipe) {
                return super.createOverclockCalculator(recipe).setHeatOC(getHeatOC())
                    .setMachineHeat(getMachineHeat())
                    .setHeatDiscount(getHeatDiscount())
                    .setAmperageOC(getAmperageOC())
                    .setPerfectOC(getPerfectOC())
                    .setMaxTierSkips(getMaxTierSkip())
                    .setMaxOverclocks(getMaxOverclocks());
            }
        };
    }

    @Override
    public boolean getPerfectOC() {
        return machineTier >= PERFECT_OVERCLOCK_TIER;
    }

    @Override
    protected boolean overclocksPerfectlyInWirelessMode() {
        return false;
    }

    @Override
    protected TooltipStats readTooltipStats() {
        int tier = machineTier;
        machineTier = 1;
        try {
            return super.readTooltipStats();
        } finally {
            machineTier = tier;
        }
    }

    @Override
    public Map<String, Object> getTooltipVars() {
        return ImmutableMap.<String, Object>builder()
            .put("distilled_water", DISTILLED_WATER.amount)
            .put("distilled_water_seconds", DISTILLED_WATER_INTERVAL / TickTime.SECOND)
            .put("low_grade_water", LOW_GRADE_WATER_PER_PARALLEL)
            .put("high_grade_water", HIGH_GRADE_WATER_PER_PARALLEL)
            .put("tier_bonus", TooltipHelper.percentageFormat.format(MACHINE_TIER_BONUS))
            .put("perfect_overclock_tier", PERFECT_OVERCLOCK_TIER)
            .build();
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.pcbFactoryRecipes;
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public IStructureDefinition<PCBFactory> getStructureDefinition() {
        return StructureDefinition.<PCBFactory>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addShape(STRUCTURE_PIECE_MAIN_T2, StructureUtility.transpose(shape_t2))
            .addShape(STRUCTURE_PIECE_MAIN_T3, StructureUtility.transpose(shape_t3))
            .addElement('A', Casings.PressureContainmentCasing.asElement())
            .addElement(
                'B',
                GTStructureUtility.buildHatchAdder(PCBFactory.class)
                    .casingIndex(getCasingTextureID())
                    .hint(1)
                    .atLeast(
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.Maintenance,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .buildAndChain(Casings.AdvancedIridiumPlatedMachineCasing.asElement()))
            .addElement('C', Casings.HermeticCasing7.asElement())
            .addElement('D', Casings.MagTechCasing.asElement())
            .addElement('E', Casings.RadiantNaquadahAlloyCasing.asElement())
            .addElement('F', GTStructureUtility.chainAllGlasses())
            .addElement('G', GTStructureUtility.ofFrame(Materials.Neutronium))
            .addElement(
                'H',
                StructureUtility.ofBlockAnyMeta(
                    Block.getBlockFromItem(
                        MaterialsAlloy.MARAGING300.getFrameBox(1)
                            .getItem())))
            .addElement(
                'I',
                GTStructureUtility.buildHatchAdder(PCBFactory.class)
                    .casingIndex(Casings.PressureContainmentCasing.getTextureId())
                    .hint(1)
                    .atLeast(CustomHatchElement.WaterInputHatch)
                    .buildAndChain(GregTechAPI.sBlockCasings10, 3))
            .addElement('J', Casings.HollowCasing.asElement())
            .addElement('K', Casings.IVMachineCasing.asElement())
            .addElement('L', Casings.BulkProductionFrame.asElement())
            .addElement('M', Casings.AssemblyLineCasing.asElement())
            .addElement('N', Casings.HighPowerCasing.asElement())
            .addElement('O', Casings.BackgroundRadiationAbsorbentCasing.asElement())
            .addElement('P', Casings.MolecularCoil.asElement())
            .addElement('Q', Casings.HighEnergyUltravioletEmitterCasing.asElement())
            .addElement('R', Casings.ActiveNeutroniumCasing.asElement())
            .addElement('S', Casings.HeatResistantTriniumPlatedCasing.asElement())
            .addElement('T', Casings.ContainmentFieldGenerator.asElement())
            .addElement('U', Casings.AdvancedIridiumPlatedMachineCasing.asElement())
            .build();
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        machineTier = getMachineTier();
        if (machineTier == 0) {
            errors.add(StructureErrorRegistry.UNKNOWN_TIER);
            return;
        }
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        if (machineTier >= 2 && !checkPiece(
            STRUCTURE_PIECE_MAIN_T2,
            HORIZONTAL_OFF_SET_T2,
            VERTICAL_OFF_SET_T2,
            DEPTH_OFF_SET_T2,
            null)) {
            machineTier = 1;
        }
        if (machineTier >= 3 && !checkPiece(
            STRUCTURE_PIECE_MAIN_T3,
            HORIZONTAL_OFF_SET_T3,
            VERTICAL_OFF_SET_T3,
            DEPTH_OFF_SET_T3,
            null)) {
            machineTier = 2;
        }
        setupParameters();
        checkHatch(errors);
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        mWaterInputHatches.clear();
    }

    @Override
    public void onBlockDestroyed() {
        super.onBlockDestroyed();
        dropStoredUpgradeItems(getBaseMetaTileEntity());
    }

    public int getMachineTier() {
        ItemStack stack = getControllerSlot();
        if (GTUtility.areStacksEqual(stack, T1NANITE)) return 1;
        if (GTUtility.areStacksEqual(stack, T2NANITE)) return 2;
        if (GTUtility.areStacksEqual(stack, T3NANITE)) {
            if (upgradeConsumed) {
                return 4;
            } else {
                return 3;
            }
        }
        return 0;
    }

    @Override
    public double getEUtDiscount() {
        return (wirelessUpgrade ? 0.6 : 0.8) - MACHINE_TIER_BONUS * (machineTier - 1);
    }

    @Override
    public double getDurationModifier() {
        double modifier = 1.0 / (wirelessUpgrade ? 8.0 : 3.0 + (machineTier - 1) * MACHINE_TIER_BONUS)
            - (Math.max(0, mParallelTier - 1) / 50.0);
        return Math.max(0.00001, modifier);
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPostTick(aBaseMetaTileEntity, aTick);
        if (mStartUpCheck > 0 || !getBaseMetaTileEntity().isServerSide()) return;
        if (isAllowedToWork() && aTick % DISTILLED_WATER_INTERVAL == 0) {
            startRecipeProcessing();
            if (!depleteWaterInput(DISTILLED_WATER)) {
                stopMachine(ShutDownReasonRegistry.outOfFluid(DISTILLED_WATER));
            }
            endRecipeProcessing();
        }
    }

    public ArrayList<FluidStack> getStoredWater() {
        ArrayList<FluidStack> rList = new ArrayList<>(mWaterInputHatches.size());
        Map<Fluid, FluidStack> inputsFromME = null;
        for (MTEHatchInput tHatch : GTUtility.validMTEList(mWaterInputHatches)) {
            if (tHatch instanceof MTEHatchMultiInput multiInputHatch) {
                for (FluidStack tFluid : multiInputHatch.getStoredFluid()) {
                    if (tFluid != null) {
                        rList.add(tFluid);
                    }
                }
            } else if (tHatch instanceof MTEHatchInputME meHatch) {
                if (inputsFromME == null) inputsFromME = new Object2ObjectOpenHashMap<>();
                for (FluidStack fluidStack : meHatch.getStoredFluids()) {
                    if (fluidStack != null) {
                        // Prevent the same fluid from different ME hatches from being recognized
                        inputsFromME.put(fluidStack.getFluid(), fluidStack);
                    }
                }
            } else {
                FluidStack fillableStack = tHatch.getFillableStack();
                if (fillableStack != null) {
                    rList.add(fillableStack);
                }
            }
        }

        if (inputsFromME != null) rList.addAll(inputsFromME.values());
        return rList;
    }

    /** Live hatch references are valid for one recipe check. Each PCB tier uses a distinct pair of water grades. */
    private class WaterSupply {

        private final ArrayList<FluidStack> inputs = getStoredWater();
        private final long[] remaining = { -1, -1, -1, -1 };
        private final int[] nextTank = new int[remaining.length];

        private int waterPerRun(FluidStack stack, int tier) {
            int base;
            if (GTUtility.areFluidsEqual(stack, PURIFIED_WATER[tier + 3])) base = HIGH_GRADE_WATER_PER_PARALLEL;
            else if (GTUtility.areFluidsEqual(stack, PURIFIED_WATER[tier - 1])) base = LOW_GRADE_WATER_PER_PARALLEL;
            else return 0;
            return base >> (machineTier - tier);
        }

        private int availableRuns(int tier) {
            int index = tier - 1;
            if (remaining[index] < 0) {
                long runs = 0;
                for (FluidStack stack : inputs) {
                    int cost = waterPerRun(stack, tier);
                    if (cost > 0) runs += stack.amount / cost;
                }
                remaining[index] = runs;
            }
            return GTUtility.safeInt(remaining[index], 0);
        }

        private void drain(int tier, int runs) {
            int index = tier - 1;
            for (int i = nextTank[index]; i < inputs.size() && runs > 0; i++) {
                FluidStack stack = inputs.get(i);
                int cost = waterPerRun(stack, tier);
                if (cost == 0) continue;
                int taken = Math.min(runs, stack.amount / cost);
                stack.amount -= taken * cost;
                remaining[index] -= taken;
                runs -= taken;
                nextTank[index] = stack.amount < cost ? i + 1 : i;
            }
        }
    }

    public void depletePurifiedWater() {
        int tier = ((GTNLProcessingLogic) processingLogic).getAppliedRecipe()
            .getMetadataOrDefault(PCBFactoryTierKey.INSTANCE, 1);
        waterSupply.drain(tier, processingLogic.getCurrentParallels());
        for (MTEHatchInput tHatch : GTUtility.validMTEList(mWaterInputHatches)) tHatch.updateSlots();
    }

    public boolean depleteWaterInput(FluidStack fluidStack) {
        for (MTEHatchInput tHatch : GTUtility.validMTEList(mWaterInputHatches)) {
            FluidStack tLiquid = tHatch.drain(ForgeDirection.UNKNOWN, fluidStack, false);
            if (tLiquid != null && tLiquid.amount >= fluidStack.amount) {
                tLiquid = tHatch.drain(ForgeDirection.UNKNOWN, fluidStack, true);
                return tLiquid != null && tLiquid.amount >= fluidStack.amount;
            }
        }
        return false;
    }

    @Override
    public void setItemNBT(NBTTagCompound aNBT) {
        super.setItemNBT(aNBT);
        saveUpgradeNBTData(aNBT);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        saveUpgradeNBTData(aNBT);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        loadUpgradeNBTData(aNBT);
    }

    @Override
    public boolean isUpgradeButtonEnabled() {
        return machineTier >= 3;
    }

    @Override
    public ItemStack[] getUpgradeRequiredItems() {
        return REQUIRED_ITEMS;
    }

    @Override
    public boolean tryConsumeItems() {
        boolean result = IControllerUpgrade.super.tryConsumeItems();
        if (result) onMachineBlockUpdate();
        return result;
    }

    @Override
    public String getUpgradeButtonTooltip() {
        return StatCollector.translateToLocal("gtnl.gui.pcb_factory.upgrade.t4_machine_tier");
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
        if (stackSize.stackSize >= 2) buildPiece(
            STRUCTURE_PIECE_MAIN_T2,
            stackSize,
            hintsOnly,
            HORIZONTAL_OFF_SET_T2,
            VERTICAL_OFF_SET_T2,
            DEPTH_OFF_SET_T2);
        if (stackSize.stackSize >= 3) buildPiece(
            STRUCTURE_PIECE_MAIN_T3,
            stackSize,
            hintsOnly,
            HORIZONTAL_OFF_SET_T3,
            VERTICAL_OFF_SET_T3,
            DEPTH_OFF_SET_T3);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        int built;

        built = survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            elementBudget,
            env,
            false,
            true);

        if (built >= 0) return built;

        if (stackSize.stackSize >= 2) {
            built = survivalBuildPiece(
                STRUCTURE_PIECE_MAIN_T2,
                stackSize,
                HORIZONTAL_OFF_SET_T2,
                VERTICAL_OFF_SET_T2,
                DEPTH_OFF_SET_T2,
                elementBudget,
                env,
                false,
                true);
        }

        if (built >= 0) return built;

        if (stackSize.stackSize >= 3) {
            built = survivalBuildPiece(
                STRUCTURE_PIECE_MAIN_T3,
                stackSize,
                HORIZONTAL_OFF_SET_T3,
                VERTICAL_OFF_SET_T3,
                DEPTH_OFF_SET_T3,
                elementBudget,
                env,
                false,
                true);
        }

        return built;
    }

    public boolean addWaterInputHatchToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity == null) return false;
        IMetaTileEntity aMetaTileEntity = aTileEntity.getMetaTileEntity();
        if (aMetaTileEntity == null) return false;
        if (aMetaTileEntity instanceof MTEHatchInput hatch) {
            hatch.updateTexture(aBaseCasingIndex);
            hatch.updateCraftingIcon(this.getMachineCraftingIcon());
            return mWaterInputHatches.add(hatch);
        }
        return false;
    }

    public enum CustomHatchElement implements IHatchElement<PCBFactory> {

        WaterInputHatch("GT5U.MBTT.InputHatch", PCBFactory::addWaterInputHatchToMachineList, MTEHatchInput.class) {

            @Override
            public long count(PCBFactory t) {
                return t.mWaterInputHatches.size();
            }
        };

        private final String name;
        private final List<Class<? extends IMetaTileEntity>> mteClasses;
        private final IGTHatchAdder<PCBFactory> adder;

        @SafeVarargs
        CustomHatchElement(String name, IGTHatchAdder<PCBFactory> adder,
            Class<? extends IMetaTileEntity>... mteClasses) {
            this.name = name;
            this.mteClasses = Collections.unmodifiableList(Arrays.asList(mteClasses));
            this.adder = adder;
        }

        @Override
        public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
            return mteClasses;
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal(name);
        }

        @Override
        public String getDescriptionLangKey() {
            return "gtnl.structure.hatch.water_input";
        }

        public IGTHatchAdder<? super PCBFactory> adder() {
            return adder;
        }
    }

}
