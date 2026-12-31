package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableList;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.compat.extrautilities.ExtraUtilitiesContent;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.enums.GTNLStructureChannels;
import com.science.gtnl.utils.structure.TieredCasing;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.INEIPreviewModifier;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.misc.GTStructureChannels;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class LapotronChip extends MultiMachineBase<LapotronChip>
    implements ISurvivalConstructable, INEIPreviewModifier {

    private static final TieredCasing<Integer> LAPIS_CAELESTIS_CASING = new TieredCasing<>(
        LapotronChip::getLapisCaelestisTier,
        () -> getGreenScreenVariants(),
        -1);
    private static final TieredCasing<Integer> FIRST_GLASS_CASING = new TieredCasing<>(
        LapotronChip::getGlassTier,
        () -> getGlass(),
        -1);
    private static final TieredCasing<Integer> SECOND_GLASS_CASING = new TieredCasing<>(
        LapotronChip::getGlassTier,
        () -> getGlass(),
        -1);

    private static final int HORIZONTAL_OFF_SET = 88;
    private static final int VERTICAL_OFF_SET = 97;
    private static final int DEPTH_OFF_SET = 11;
    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String LC_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/lapotron_chip";
    private static final String[][] shape = StructureUtils.readStructureFromFile(LC_STRUCTURE_FILE_PATH);
    private static final Supplier<IStructureDefinition<LapotronChip>> STRUCTURE = Suppliers
        .memoize(LapotronChip::buildStructure);

    public int tierLapisCaelestis = -1;
    public int tierGlass1 = -1;
    public int tierGlass2 = -1;

    public LapotronChip(String aName) {
        super(aName);
    }

    public LapotronChip(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.lapotron_chip.name";
    }

    @Override
    public void onPreviewConstruct(@NotNull ItemStack trigger) {
        if (!GTNLStructureChannels.STRUCTURE_RENDER.hasValue(trigger)) return;
        buildPiece(STRUCTURE_PIECE_MAIN, trigger, false, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        tierLapisCaelestis = -1;
        tierGlass1 = -1;
        tierGlass2 = -1;
    }

    @Override
    public IStructureDefinition<LapotronChip> getStructureDefinition() {
        return STRUCTURE.get();
    }

    private static IStructureDefinition<LapotronChip> buildStructure() {
        Block beacon = GameRegistry.findBlock("etfuturum", "beacon");
        return StructureDefinition.<LapotronChip>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', StructureUtility.ofBlockAnyMeta(Blocks.iron_block))
            .addElement(
                'B',
                GTStructureChannels.TIER_MACHINE_CASING
                    .use(LAPIS_CAELESTIS_CASING.create((t, m) -> t.tierLapisCaelestis = m, t -> t.tierLapisCaelestis)))
            .addElement('C', Casings.StabilizedNaquadahWaterPlantCasing.asElement())
            .addElement('D', Casings.HeatProofMachineCasing.asElement())
            .addElement(
                'E',
                buildHatchAdder(LapotronChip.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.Energy,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy))
                    .casingIndex(Casings.RadiantNaquadahAlloyCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, Casings.RadiantNaquadahAlloyCasing.asElement())))
            .addElement('F', GTNLCasings.FortifyGlowstone.asElement())
            .addElement(
                'G',
                GTStructureChannels.STRUCTURE_HEIGHT
                    .use(FIRST_GLASS_CASING.create((t, m) -> t.tierGlass1 = m, t -> t.tierGlass1)))
            .addElement(
                'H',
                GTStructureChannels.STRUCTURE_LENGTH
                    .use(SECOND_GLASS_CASING.create((t, m) -> t.tierGlass2 = m, t -> t.tierGlass2)))
            .addElement('I', Casings.SuperconductingCoilBlock.asElement())
            .addElement(
                'K',
                beacon == null ? StructureUtility.ofBlockAnyMeta(Blocks.beacon)
                    : StructureUtility.ofChain(
                        StructureUtility.ofBlockAnyMeta(Blocks.beacon),
                        StructureUtility.ofBlockAnyMeta(beacon)))
            .build();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        if (!GTNLStructureChannels.STRUCTURE_RENDER.hasValue(stackSize)) return;
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (!GTNLStructureChannels.STRUCTURE_RENDER.hasValue(stackSize)) return -1;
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
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        setupParameters();
        checkHatch(errors);
        checkCasingMin(errors, mCountCasing, 10000);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return GTNLRecipeMaps.LapotronChipRecipes;
    }

    @Override
    public int getMaxParallelRecipes() {
        return Integer.MAX_VALUE;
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
        return Casings.HeatProofMachineCasing.getTextureId();
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new LapotronChip(mName);
    }

    public static ImmutableList<Pair<Block, Integer>> getGreenScreenVariants() {
        ImmutableList.Builder<Pair<Block, Integer>> builder = ImmutableList.builder();
        Block greenScreen = ExtraUtilitiesContent.greenScreen();
        if (greenScreen == null) return getGlass();
        for (int i = 0; i < 16; i++) {
            builder.add(Pair.of(greenScreen, i));
        }
        return builder.build();
    }

    public static ImmutableList<Pair<Block, Integer>> getGlass() {
        ImmutableList.Builder<Pair<Block, Integer>> builder = ImmutableList.builder();
        Block greenScreen = Blocks.stained_glass;
        for (int i = 0; i < 16; i++) {
            builder.add(Pair.of(greenScreen, i));
        }
        return builder.build();
    }

    @Nullable
    public static Integer getLapisCaelestisTier(Block block, int meta) {
        Block greenScreen = ExtraUtilitiesContent.greenScreen();
        return block == (greenScreen == null ? Blocks.stained_glass : greenScreen) ? meta + 1 : null;
    }

    @Nullable
    public static Integer getGlassTier(Block block, int meta) {
        return block == Blocks.stained_glass ? meta + 1 : null;
    }
}
