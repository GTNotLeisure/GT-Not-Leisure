package com.science.gtnl.common.machine.multiblock.wireless;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase.CustomHatchElement.ParallelCon;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.cleanroommc.modularui.utils.item.LimitingItemStackHandler;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.reavaritia.utils.item.ToolHelper;
import com.science.gtnl.api.IMultiblockTooltipRules.TieredPart;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.gui.modularui.multiblock.HighwayToHellGui;
import com.science.gtnl.common.machine.multiMachineBase.WirelessEnergyMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;
import com.science.gtnl.utils.structure.GTNLStructureErrors;

import bartworks.common.loaders.FluidLoader;
import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.items.MetaGeneratedTool;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.GTUtility;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.tooltip.TooltipHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchTurbine;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.turbines.MTELargerTurbineBaseLegacy;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@IMetaTileEntity.SkipGenerateDescription
public class HighwayToHell extends WirelessEnergyMultiMachineBase<HighwayToHell> {

    private static final int HORIZONTAL_OFF_SET = 9;
    private static final int VERTICAL_OFF_SET = 15;
    private static final int DEPTH_OFF_SET = 5;
    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String HTH_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/highway_to_hell";
    private static final String WIRELESS_GLASS_LIMIT_TOOLTIP_KEY = "gtnl.machine.highway_to_hell.wireless_glass_limit";
    private static final String[][] shape = StructureUtils.readStructureFromFile(HTH_STRUCTURE_FILE_PATH);

    public ObjectArrayList<MTEHatchTurbine> mTurbineHatches = new ObjectArrayList<>();
    public LimitingItemStackHandler turbineHolder = new LimitingItemStackHandler(4, 1) {

        @Override
        protected void onContentsChanged(int slot) {
            super.onContentsChanged(slot);
            syncTurbineHolderSlot(slot);
        }
    };
    public boolean staticAnimations = false;
    public int turbineTier;

    public HighwayToHell(String aName) {
        super(aName);
    }

    public HighwayToHell(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new HighwayToHell(this.mName);
    }

    @Override
    public IStructureDefinition<HighwayToHell> getStructureDefinition() {
        return StructureDefinition.<HighwayToHell>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', GTStructureUtility.chainAllGlasses(-1, (te, t) -> te.mGlassTier = t, te -> te.mGlassTier))
            .addElement('B', Casings.TungstensteelPipeCasing.asElement())
            .addElement('C', Casings.CleanStainlessSteelMachineCasing.asElement())
            .addElement('D', Casings.ChemicallyInertMachineCasing.asElement())
            .addElement('E', Casings.MiningNeutroniumCasing.asElement())
            .addElement('F', Casings.ExtremeEngineIntakeCasing.asElement())
            .addElement('G', Casings.RadiantNaquadahAlloyCasing.asElement())
            .addElement('H', GTStructureUtility.ofFrame(Materials.Neutronium))
            .addElement('I', Casings.LargeSieveGrate.asElement())
            .addElement('J', Casings.ReinforcedSCTurbineCasing.asElement())
            .addElement('K', Casings.BlastSmelterHeatContainmentCoil.asElement())
            .addElement('L', StructureUtility.ofBlock(GregTechAPI.sBlockCasingsDyson, 9))
            .addElement(
                'M',
                StructureUtility
                    .ofChain(StructureUtility.isAir(), StructureUtility.ofBlockAnyMeta(FluidLoader.bioFluidBlock)))
            .addElement('N', HatchElement.Muffler.newAny(getCasingTextureID(), 1))
            .addElement(
                'O',
                GTStructureUtility.buildHatchAdder(HighwayToHell.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .casingIndex(getCasingTextureID())
                    .hint(1)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, Casings.RadiantNaquadahAlloyCasing.asElement())))
            .addElement('P', GTNLCasings.ReboltedNeutroniumCasing.asElement())
            .addElement('Q', CustomHatchElement.ROTOR_ASSEMBLY.newAny(getCasingTextureID(), 2))
            .build();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        this.buildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            hintsOnly,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (this.mMachine) return -1;
        return this.survivalBuildPiece(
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
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        setupParameters();
        syncTurbineHolderWithHatches();
        boolean isFlipped = this.getFlip()
            .isHorizontallyFlipped();
        StructureUtils.setStringBlockXZ(
            aBaseMetaTileEntity,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            shape,
            isFlipped,
            "M",
            FluidLoader.bioFluidBlock);
        checkHatch(errors);
        checkHatchExact(errors, HatchElement.Muffler, 1);
        checkHatchExact(errors, CustomHatchElement.ROTOR_ASSEMBLY, 4);
        rotateTurbines();
    }

    @Override
    public void checkHatch(List<StructureError> errors) {
        int validTurbines = validTurbineCount();
        if (validTurbines < mTurbineHatches.size()) {
            errors.add(GTNLStructureErrors.missingTurbineRotors(validTurbines, mTurbineHatches.size()));
        }
        super.checkHatch(errors);
    }

    public boolean hasAllTurbines() {
        return mTurbineHatches.size() == 4 && validTurbineCount() == 4;
    }

    private int validTurbineCount() {
        int count = 0;
        for (MTEHatchTurbine hatch : GTUtility.validMTEList(mTurbineHatches)) {
            if (MTELargerTurbineBaseLegacy.isValidTurbine(hatch.getTurbine())) count++;
        }
        return count;
    }

    @Override
    public int getGlassEnergyTierLimit() {
        return VoltageIndex.UMV;
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        mTurbineHatches.clear();
    }

    @Override
    public int getMaxParallelRecipes() {
        int base = super.getMaxParallelRecipes();
        base >>= 4;
        if (base < 1) base = 1;
        return base;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return GTNLRecipeMaps.ExtremeExtremeEntityCrusherRecipes;
    }

    @NotNull
    @Override
    public CheckRecipeResult checkProcessing() {
        turbineTier = getLowestTurbineTier();
        return super.checkProcessing();
    }

    private int getLowestTurbineTier() {
        int lowest = Integer.MAX_VALUE;
        int count = 0;
        for (MTEHatchTurbine hatch : GTUtility.validMTEList(mTurbineHatches)) {
            ItemStack turbine = hatch.getTurbine();
            if (!MTELargerTurbineBaseLegacy.isValidTurbine(turbine)) return 0;
            lowest = Math.min(lowest, MetaGeneratedTool.getPrimaryMaterial(turbine).mToolQuality);
            count++;
        }
        return count == 4 ? Math.max(0, lowest) : 0;
    }

    @Override
    protected CheckRecipeResult processWirelessRecipes() {
        return processWirelessSamples();
    }

    @Override
    public ProcessingLogic createProcessingLogic() {
        return new WirelessProcessingLogic() {

            @NotNull
            @Override
            public CheckRecipeResult validateRecipe(@NotNull GTRecipe recipe) {
                if (wirelessMode) {
                    int voltageTier;
                    if (mGlassTier < getGlassEnergyTierLimit()) {
                        voltageTier = GTUtility.min(mGlassTier, GTUtility.min(mParallelTier + 1, 14));
                    } else {
                        voltageTier = GTUtility.min(mParallelTier + 1, 14);
                    }

                    if (recipe.mEUt > GTValues.V[voltageTier] * WIRELESS_RECIPE_AMPERAGE) {
                        return CheckRecipeResultRegistry.insufficientPower(recipe.mEUt);
                    }
                }

                return super.validateRecipe(recipe);
            }

            @Override
            public @NotNull CheckRecipeResult onRecipeStart(@NotNull GTRecipe recipe) {
                CheckRecipeResult result = super.onRecipeStart(recipe);
                if (result.wasSuccessful()) setTurbineActive();
                return result;
            }

            @NotNull
            @Override
            public GTNLParallelHelper createParallelHelper(@NotNull GTRecipe recipe) {
                return super.createParallelHelper(recipeWithTurbine(recipe, turbineTier));
            }
        };
    }

    public static GTRecipe recipeWithTurbine(GTRecipe recipe, int turbineTier) {
        if (recipe == null || turbineTier <= 0 || recipe.mOutputs == null) return recipe;
        int outputs = recipe.mOutputs.length;
        int first = 0;
        while (first < outputs && recipe.getOutputChance(first) == 10000) first++;
        if (first == outputs) return recipe;

        int[] chances = new int[outputs];
        int bonus = turbineTier * 100;
        for (int i = 0; i < outputs; i++) {
            chances[i] = Math.min(10000, recipe.getOutputChance(i) + bonus);
        }
        // Only the chance array changes. The parallel helper reads the shared stack templates.
        return recipe.copyShallow()
            .setOutputChances(chances);
    }

    @Override
    public int getCasingTextureID() {
        return Casings.RadiantNaquadahAlloyCasing.getTextureId();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        if (side == aFacing) {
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
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public List<String> getTooltipWirelessModeLines() {
        List<String> lines = new ObjectArrayList<>(super.getTooltipWirelessModeLines());
        lines.add(
            StatCollector.translateToLocalFormatted(
                WIRELESS_GLASS_LIMIT_TOOLTIP_KEY,
                GTNLMultiblockTooltipBuilder.mechanicName(WIRELESS_MODE_NAME_KEY),
                GTNLMultiblockTooltipBuilder.partTierText(TieredPart.GLASS),
                TooltipHelper.voltageTierText(getGlassEnergyTierLimit(), false),
                WIRELESS_RECIPE_AMPERAGE));
        return lines;
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPostTick(aBaseMetaTileEntity, aTick);
        if (aTick % 100 == 0) {
            if (!getBaseMetaTileEntity().isActive() && !mTurbineHatches.isEmpty()) {
                setTurbineInactive();
            }
        }
    }

    @Override
    public void onRemoval() {
        boolean isFlipped = getFlip().isHorizontallyFlipped();
        StructureUtils.setStringBlockXZ(
            getBaseMetaTileEntity(),
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            shape,
            isFlipped,
            "M",
            Blocks.air);
        super.onRemoval();
    }

    @Override
    public void onBlockDestroyed() {
        IGregTechTileEntity baseMetaTileEntity = getBaseMetaTileEntity();
        if (baseMetaTileEntity != null && baseMetaTileEntity.isServerSide()) {
            for (int slot = 0; slot < turbineHolder.getSlots(); slot++) {
                MTEHatchTurbine hatch = slot < mTurbineHatches.size() ? mTurbineHatches.get(slot) : null;
                ItemStack turbine = hatch == null ? null : hatch.getTurbine();
                if (!MTELargerTurbineBaseLegacy.isValidTurbine(turbine)) {
                    turbine = turbineHolder.getStackInSlot(slot);
                }
                if (turbine == null || turbine.stackSize <= 0) continue;
                ToolHelper.dropItem(
                    turbine.copy(),
                    baseMetaTileEntity.getWorld(),
                    baseMetaTileEntity.getXCoord() + 0.5,
                    baseMetaTileEntity.getYCoord() + 0.5,
                    baseMetaTileEntity.getZCoord() + 0.5);
                turbineHolder.setStackInSlot(slot, null);
                if (hatch != null) hatch.setInventorySlotContents(0, null);
            }
        }
        setTurbineInactive();
        mTurbineHatches.clear();
        super.onBlockDestroyed();
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        staticAnimations = aNBT.getBoolean("turbineAnimationsStatic");
        if (aNBT.hasKey("inventory")) {
            turbineHolder.deserializeNBT(aNBT.getCompoundTag("inventory"));
        }
        if (aNBT.hasKey("turbineHolder")) {
            turbineHolder.deserializeNBT(aNBT.getCompoundTag("turbineHolder"));
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setBoolean("turbineAnimationsStatic", staticAnimations);
        aNBT.setTag("inventory", turbineHolder.serializeNBT());
    }

    private void syncTurbineHolderSlot(int slot) {
        if (slot < 0 || slot >= mTurbineHatches.size()) return;
        IGregTechTileEntity baseMetaTileEntity = getBaseMetaTileEntity();
        MTEHatchTurbine hatch = mTurbineHatches.get(slot);
        if (hatch == null || baseMetaTileEntity == null || baseMetaTileEntity.isClientSide()) return;

        ItemStack turbine = turbineHolder.getStackInSlot(slot);
        if (MTELargerTurbineBaseLegacy.isValidTurbine(turbine)) {
            hatch.insertTurbine(turbine.copy());
        } else {
            hatch.setInventorySlotContents(0, null);
        }
    }

    private void syncTurbineHolderWithHatches() {
        for (int slot = 0; slot < turbineHolder.getSlots() && slot < mTurbineHatches.size(); slot++) {
            MTEHatchTurbine hatch = mTurbineHatches.get(slot);
            if (hatch == null) continue;

            ItemStack holderTurbine = turbineHolder.getStackInSlot(slot);
            ItemStack hatchTurbine = hatch.getTurbine();
            if (MTELargerTurbineBaseLegacy.isValidTurbine(hatchTurbine)) {
                if (!GTUtility.areStacksEqual(holderTurbine, hatchTurbine)) {
                    turbineHolder.setStackInSlot(slot, hatchTurbine.copy());
                }
            } else if (MTELargerTurbineBaseLegacy.isValidTurbine(holderTurbine)) {
                hatch.insertTurbine(holderTurbine.copy());
            }
        }
    }

    @Override
    public void onModeChangeByScrewdriver(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        staticAnimations = !staticAnimations;
        GTUtility.sendChatTrans(
            aPlayer,
            staticAnimations ? "gtnl.chat.highway_to_hell.static_turbine_texture"
                : "gtnl.chat.highway_to_hell.animated_turbine_texture");
        for (MTEHatchTurbine h : GTUtility.validMTEList(mTurbineHatches)) {
            h.mUsingAnimation = staticAnimations;
        }
    }

    public void rotateTurbines() {
        for (int i = 0; i < mTurbineHatches.size(); i++) {
            if (mTurbineHatches.get(i) == null) continue;
            MTEHatchTurbine turbine = mTurbineHatches.get(i);
            ForgeDirection direction = getDirection();
            IGregTechTileEntity te = turbine.getBaseMetaTileEntity();
            switch (i) {
                case 0 -> te.setFrontFacing(direction);
                case 1 -> te.setFrontFacing(direction.getRotation(ForgeDirection.UP));
                case 2 -> te.setFrontFacing(direction.getRotation(ForgeDirection.DOWN));
                case 3 -> te.setFrontFacing(direction.getOpposite());
            }
        }
    }

    public void setTurbineActive() {
        if (staticAnimations) return;
        for (MTEHatchTurbine h : GTUtility.validMTEList(mTurbineHatches)) {
            h.setActive(true);
            h.onTextureUpdate();
        }
    }

    public void setTurbineInactive() {
        for (MTEHatchTurbine h : GTUtility.validMTEList(mTurbineHatches)) {
            h.setActive(false);
            h.onTextureUpdate();
        }
    }

    public boolean addTurbineHatch(final IGregTechTileEntity aTileEntity, final int aBaseCasingIndex) {
        if (aTileEntity == null) {
            return false;
        }
        final IMetaTileEntity aMetaTileEntity = aTileEntity.getMetaTileEntity();
        if (aMetaTileEntity instanceof MTEHatchTurbine turbine) {
            turbine.updateTexture(aBaseCasingIndex);
            mTurbineHatches.add(turbine);
            return true;
        }
        return false;
    }

    @Override
    public @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new HighwayToHellGui(this);
    }

    public enum CustomHatchElement implements IHatchElement<HighwayToHell> {

        ROTOR_ASSEMBLY(HighwayToHell::addTurbineHatch, MTEHatchTurbine.class) {

            @Override
            public long count(HighwayToHell HighwayToHell) {
                return HighwayToHell.mTurbineHatches.size();
            }
        };

        public static final String ROTOR_ASSEMBLY_NAME_KEY = "gt.blockmachines.hatch.turbine.name";

        private final List<Class<? extends IMetaTileEntity>> mteClasses;
        private final IGTHatchAdder<HighwayToHell> adder;

        @SafeVarargs
        CustomHatchElement(IGTHatchAdder<HighwayToHell> adder, Class<? extends IMetaTileEntity>... mteClasses) {
            this.mteClasses = Collections.unmodifiableList(Arrays.asList(mteClasses));
            this.adder = adder;
        }

        @Override
        public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
            return mteClasses;
        }

        @Override
        public String getDescriptionLangKey() {
            return ROTOR_ASSEMBLY_NAME_KEY;
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal(ROTOR_ASSEMBLY_NAME_KEY);
        }

        public IGTHatchAdder<? super HighwayToHell> adder() {
            return adder;
        }
    }
}
