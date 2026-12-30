package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase.CustomHatchElement.ParallelCon;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.math.BigInteger;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.gtnllib.utils.MathUtils;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.machine.hatch.ParallelControllerHatch;
import com.science.gtnl.common.machine.monitor.EnergyMonitorCustomWirelessEutProvider;
import com.science.gtnl.common.machine.multiMachineBase.WirelessEnergyMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.recipes.GTNLOverclockCalculator;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;

import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.misc.WirelessNetworkManager;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class ReactionFurnace extends WirelessEnergyMultiMachineBase<ReactionFurnace>
    implements ISurvivalConstructable, EnergyMonitorCustomWirelessEutProvider {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String RF_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/reaction_furnace";
    private static final int HORIZONTAL_OFF_SET = 15;
    private static final int VERTICAL_OFF_SET = 18;
    private static final int DEPTH_OFF_SET = 3;
    private static final String[][] shape = StructureUtils.readStructureFromFile(RF_STRUCTURE_FILE_PATH);

    public ReactionFurnace(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public ReactionFurnace(String aName) {
        super(aName);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.reaction_furnace.name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new ReactionFurnace(this.mName);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.furnaceRecipes;
    }

    @Override
    protected TooltipStats readTooltipStats() {
        return new TooltipStats(super.readTooltipStats().parallels(), Double.NaN, Double.NaN, false, true);
    }

    @Override
    protected boolean overclocksPerfectlyInWirelessMode() {
        return false;
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public IStructureDefinition<ReactionFurnace> getStructureDefinition() {
        return StructureDefinition.<ReactionFurnace>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', Casings.HeatResistantTriniumPlatedCasing.asElement())
            .addElement('B', GTNLCasings.PressureBalancedCasing.asElement())
            .addElement('C', Casings.StabilizedNaquadahWaterPlantCasing.asElement())
            .addElement('D', Casings.PressureContainmentCasing.asElement())
            .addElement('E', Casings.RadiantNaquadahAlloyCasing.asElement())
            .addElement(
                'F',
                buildHatchAdder(ReactionFurnace.class).casingIndex(getCasingTextureID())
                    .hint(1)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .buildAndChain(
                        StructureUtility.onElementPass(
                            x -> ++x.mCountCasing,
                            Casings.AdvancedIridiumPlatedMachineCasing.asElement())))
            .build();
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        setupParameters();
        checkHatch(errors);
        checkCasingMin(errors, mCountCasing, 115);
    }

    @Override
    public void checkEnergyHatch(List<StructureError> errors) {}

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing() {
        costingEU = BigInteger.ZERO;
        costingEUText = MathUtils.ZERO_STRING;
        List<ItemStack> tInput = getAllStoredInputs();

        if (tInput.isEmpty()) {
            return CheckRecipeResultRegistry.NO_RECIPE;
        }

        long maxParallel = wirelessMode ? getMaxParallelRecipesLong() : getTrueParallel();

        long availableEUt;

        if (wirelessMode) {
            availableEUt = MathUtils.toLongSafe(WirelessNetworkManager.getUserEU(ownerUUID));

            if (availableEUt < 4) {
                return CheckRecipeResultRegistry.insufficientPower(4);
            }

            long maxByEnergy = availableEUt / 4L;

            maxParallel = Math.min(maxParallel, maxByEnergy);

        } else {
            availableEUt = GTUtility.roundUpVoltage(getMaxInputEu());

            if (availableEUt < 4) {
                return CheckRecipeResultRegistry.insufficientPower(4);
            }
        }

        if (maxParallel <= 0) {
            return CheckRecipeResultRegistry.NO_RECIPE;
        }

        long maxParallelBeforeBatchMode = maxParallel;

        if (!wirelessMode && isBatchModeEnabled()) {
            maxParallel *= getMaxBatchSize();
        }

        List<Smelt> plan = new ObjectArrayList<>();
        long currentParallel = planSmelting(tInput, maxParallel, plan);
        if (currentParallel == 0) return CheckRecipeResultRegistry.NO_RECIPE;

        int progressTime = 128;

        if (!wirelessMode) {
            GTNLOverclockCalculator calculator = new GTNLOverclockCalculator().setEUt(availableEUt)
                .setRecipeEUt(4)
                .setDuration(64)
                .setParallel(GTUtility.safeInt(maxParallelBeforeBatchMode, 0))
                .setExtraDurationModifier(mConfigSpeedBoost)
                .enablePerfectOC();

            calculator.setCurrentParallel(GTUtility.safeInt(currentParallel, 0))
                .calculate();

            progressTime = calculator.getDuration();
            this.lEUt = -GTValues.VP[GTUtility.getTier(calculator.getConsumption())];

        } else {
            BigInteger cost = BigInteger.valueOf(currentParallel)
                .multiply(BigInteger.valueOf(4L));
            if (!WirelessNetworkManager.addEUToGlobalEnergyMap(ownerUUID, cost.negate())) {
                return CheckRecipeResultRegistry.insufficientStartupPower(cost);
            }
            costingEU = cost;
            this.lEUt = 0;
        }

        List<ItemStack> smeltedOutputs = new ObjectArrayList<>(plan.size());
        for (Smelt smelt : plan) {
            GTNLParallelHelper.addItemsLong(smeltedOutputs, smelt.result, (long) smelt.result.stackSize * smelt.count);
            smelt.input.stackSize -= smelt.count;
        }

        this.mOutputItems = smeltedOutputs.toArray(new ItemStack[0]);
        this.mEfficiency = 10000;
        this.mEfficiencyIncrease = 10000;
        this.mMaxProgresstime = progressTime;

        this.updateSlots();

        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private record Smelt(ItemStack input, ItemStack result, int count) {}

    private static long planSmelting(List<ItemStack> inputs, long limit, List<Smelt> plan) {
        // Shared and local slots can expose the same stack. Reserve each reference only once.
        var seen = new ReferenceOpenHashSet<ItemStack>();
        var results = new Object2ObjectOpenCustomHashMap<ItemStack, ItemStack>(ItemId.STACK_ITEM_META_NBT_STRATEGY);
        long remaining = limit;
        for (ItemStack input : inputs) {
            if (input == null || input.stackSize <= 0 || !seen.add(input)) continue;
            ItemStack result = results.get(input);
            if (result == null && !results.containsKey(input)) {
                result = GTModHandler.getSmeltingOutput(input, false, null);
                results.put(input, result);
            }
            if (result == null || result.stackSize <= 0) continue;
            int count = (int) Math.min(remaining, input.stackSize);
            plan.add(new Smelt(input, result, count));
            remaining -= count;
            if (remaining == 0) break;
        }
        return limit - remaining;
    }

    @Override
    public BigInteger getEnergyMonitorWirelessEut() {
        IGregTechTileEntity baseMetaTileEntity = getBaseMetaTileEntity();
        if (!wirelessMode || baseMetaTileEntity == null || !baseMetaTileEntity.isActive()) {
            return BigInteger.ZERO;
        }
        return costingEU;
    }

    @Override
    public int getMaxParallelRecipes() {
        return GTUtility.safeInt(getMaxParallelRecipesLong(), 0);
    }

    public long getMaxParallelRecipesLong() {
        resetParallelTier();

        long baseParallel;
        ParallelControllerHatch module = getSingleParallelControllerHatch();
        if (module != null) {
            mParallelTier = module.mTier;
            baseParallel = module.getParallel();
        } else if (mParallelTier <= 2) {
            baseParallel = 8;
        } else {
            baseParallel = 1L << (2 * (mParallelTier - 3));
        }

        return baseParallel * 8192L - 1L;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        if (side == aFacing) {
            if (aActive) return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_DTPF_ON)
                    .extFacing()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_DTPF_OFF)
                    .extFacing()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public int getCasingTextureID() {
        return Casings.AdvancedIridiumPlatedMachineCasing.getTextureId();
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
}
