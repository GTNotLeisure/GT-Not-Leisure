package com.science.gtnl.common.machine.multiblock.steam;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.recipe.RecipeMaps.compressorRecipes;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.api.BoundedMachineRenderer;
import com.science.gtnl.client.blackhole.BlackHoleRenderer;
import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.enums.BlockIcons;
import com.science.gtnl.utils.recipes.GTNLOverclockCalculator;
import com.science.gtnl.utils.recipes.GTNLProcessingLogic;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.tileentities.render.RenderingTileEntityBlackhole;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class MegaSteamCompressor extends SteamMultiMachineBase<MegaSteamCompressor>
    implements ISurvivalConstructable, BoundedMachineRenderer {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String SMC_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/steam_mega_compressor";
    private static final String[][] shape = StructureUtils.readStructureFromFile(SMC_STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 17;
    private static final int VERTICAL_OFF_SET = 27;
    private static final int DEPTH_OFF_SET = 10;

    private static final int CORE_DEPTH = 7;
    private static final int CORE_HEIGHT = 11;
    private static final int RENDER_RADIUS = 9;
    private static final double RENDER_DISTANCE = 128 + Math.hypot(CORE_DEPTH, CORE_HEIGHT);
    private static final int SCALE_TICKS = 20;
    private static final String LEGACY_RENDER_CHECKED = "legacyBlackHoleChecked";

    private boolean checkLegacyRender;

    @SideOnly(Side.CLIENT)
    private int scaleTicks, previousScaleTicks;

    public MegaSteamCompressor(String aName) {
        super(aName);
    }

    public MegaSteamCompressor(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.mega_steam_compressor.name";
    }

    @Override
    public IStructureDefinition<MegaSteamCompressor> getStructureDefinition() {
        return StructureDefinition.<MegaSteamCompressor>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', GTStructureUtility.chainAllGlasses())
            .addElement(
                'B',
                StructureUtility.ofChain(
                    buildSteamWirelessInput(MegaSteamCompressor.class)
                        .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                        .hint(1)
                        .build(),
                    buildSteamInput(MegaSteamCompressor.class)
                        .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                        .hint(1)
                        .build(),
                    GTStructureUtility.buildHatchAdder(MegaSteamCompressor.class)
                        .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                        .hint(1)
                        .atLeast(
                            STEAM_INPUT_BUS,
                            STEAM_OUTPUT_BUS,
                            HatchElement.InputHatch,
                            HatchElement.OutputHatch,
                            HatchElement.Maintenance)
                        .buildAndChain(
                            StructureUtility
                                .onElementPass(x -> ++x.mCountCasing, Casings.SolidSteelMachineCasing.asElement()))))
            .addElement('C', Casings.BronzePlatedBricks.asElement())
            .addElement('D', GTStructureUtility.ofFrame(Materials.Steel))
            .build();
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MegaSteamCompressor(this.mName);
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        int realBudget = elementBudget >= 200 ? elementBudget : Math.min(200, elementBudget * 5);
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            realBudget,
            env,
            false,
            true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        checkHatch(errors);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return compressorRecipes;
    }

    @Override
    public ProcessingLogic createProcessingLogic() {
        return new GTNLProcessingLogic() {

            @NotNull
            @Override
            public GTNLOverclockCalculator createOverclockCalculator(@NotNull GTRecipe recipe) {
                return super.createOverclockCalculator(recipe).setExtraDurationModifier(configSpeedBoost)
                    .setEUtDiscount(getEUtDiscount())
                    .setDurationModifier(getDurationModifier());
            }
        }.setMaxParallelSupplier(this::getTrueParallel);
    }

    @Override
    public double getEUtDiscount() {
        return 1 << (2 * Math.min(4, recipeOcCount));
    }

    @Override
    public int getMaxParallelRecipes() {
        return 256;
    }

    @Override
    public IAlignmentLimits getInitialAlignmentLimits() {
        return (d, r, f) -> d != ForgeDirection.UP && d != ForgeDirection.DOWN;
    }

    @Override
    public boolean isRotationChangeAllowed() {
        return false;
    }

    @Override
    public String getMachineType() {
        return StatCollector.translateToLocal("gtnl.machine.mega_steam_compressor.recipe_type");
    }

    @Override
    public int getTierRecipes() {
        return 4;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int aColorIndex, boolean aActive, boolean aRedstone) {
        if (side == facing) {
            if (aActive) {
                return new ITexture[] {
                    Textures.BlockIcons.getCasingTextureForId(Casings.SolidSteelMachineCasing.getTextureId()),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_MEGA_STEAM_COMPRESSOR_ACTIVE)
                        .extFacing()
                        .build(),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_MEGA_STEAM_COMPRESSOR_ACTIVE_GLOW)
                        .extFacing()
                        .glow()
                        .build() };
            } else {
                return new ITexture[] {
                    Textures.BlockIcons.getCasingTextureForId(Casings.SolidSteelMachineCasing.getTextureId()),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_MEGA_STEAM_COMPRESSOR)
                        .extFacing()
                        .build(),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_MEGA_STEAM_COMPRESSOR_GLOW)
                        .extFacing()
                        .glow()
                        .build() };
            }
        }
        return new ITexture[] {
            Textures.BlockIcons.getCasingTextureForId(Casings.SolidSteelMachineCasing.getTextureId()) };

    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public void loadNBTData(NBTTagCompound nbt) {
        super.loadNBTData(nbt);
        checkLegacyRender = nbt.hasKey("mTotalRunTime") && !nbt.getBoolean(LEGACY_RENDER_CHECKED);
    }

    @Override
    public void saveNBTData(NBTTagCompound nbt) {
        super.saveNBTData(nbt);
        nbt.setBoolean(LEGACY_RENDER_CHECKED, !checkLegacyRender);
    }

    @Override
    protected void onStructureCheckFinished(IGregTechTileEntity base) {
        super.onStructureCheckFinished(base);
        if (!checkLegacyRender || !mMachine || !base.isServerSide()) return;
        World world = base.getWorld();
        ForgeDirection back = getDirection().getOpposite();
        int x = base.getXCoord() + CORE_DEPTH * back.offsetX;
        int y = base.getYCoord() + CORE_HEIGHT;
        int z = base.getZCoord() + CORE_DEPTH * back.offsetZ;
        if (!world.blockExists(x, y, z)) return;

        // Legacy tiles have no owner. Match all settings written by this compressor before removal.
        if (world.getBlock(x, y, z) == GregTechAPI.sBlackholeRender
            && world.getTileEntity(x, y, z) instanceof RenderingTileEntityBlackhole legacy
            && legacy.getScaling()
            && legacy.getLaserRender()
            && legacy.getLaserR() == 6
            && legacy.getLaserG() == 6
            && legacy.getLaserB() == 6
            && legacy.getStability() == 0) {
            if (!world.setBlockToAir(x, y, z)) return;
        }
        checkLegacyRender = false;
        markDirty();
    }

    @Override
    public boolean needsClientTick() {
        return true;
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (base.isClientSide()) updateScale(base);
    }

    @SideOnly(Side.CLIENT)
    private void updateScale(IGregTechTileEntity base) {
        previousScaleTicks = scaleTicks;
        if (base.isActive()) {
            // A running save may reach the client before its first server structure check.
            if (scaleTicks == 0) {
                ForgeDirection back = getDirection().getOpposite();
                int x = base.getXCoord() + CORE_DEPTH * back.offsetX;
                int y = base.getYCoord() + CORE_HEIGHT;
                int z = base.getZCoord() + CORE_DEPTH * back.offsetZ;
                World world = base.getWorld();
                if (!world.blockExists(x, y, z) || world.getBlock(x, y, z) == GregTechAPI.sBlackholeRender) return;
            }
            scaleTicks = Math.min(SCALE_TICKS, scaleTicks + 1);
        } else {
            scaleTicks = Math.max(0, scaleTicks - 1);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderTESR(double x, double y, double z, float partialTicks) {
        if (ClientConfig.blackHoleQuality == 0 || (scaleTicks == 0 && previousScaleTicks == 0)) return;
        ForgeDirection back = getDirection().getOpposite();
        float t = (previousScaleTicks + (scaleTicks - previousScaleTicks) * partialTicks) / SCALE_TICKS;
        ForgeDirection up = getExtendedFacing().getRelativeUpInWorld();
        BlackHoleRenderer.renderSteam(
            x + 0.5 + CORE_DEPTH * back.offsetX + CORE_HEIGHT * up.offsetX,
            y + 0.5 + CORE_HEIGHT * up.offsetY,
            z + 0.5 + CORE_DEPTH * back.offsetZ + CORE_HEIGHT * up.offsetZ,
            partialTicks,
            getExtendedFacing(),
            t * t * (3 - 2 * t));
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox(int x, int y, int z) {
        ForgeDirection back = getDirection().getOpposite();
        ForgeDirection up = getExtendedFacing().getRelativeUpInWorld();
        double cx = x + 0.5 + CORE_DEPTH * back.offsetX + CORE_HEIGHT * up.offsetX;
        double cy = y + 0.5 + CORE_HEIGHT * up.offsetY;
        double cz = z + 0.5 + CORE_DEPTH * back.offsetZ + CORE_HEIGHT * up.offsetZ;
        return AxisAlignedBB.getBoundingBox(
            cx - RENDER_RADIUS,
            cy - RENDER_RADIUS,
            cz - RENDER_RADIUS,
            cx + RENDER_RADIUS,
            cy + RENDER_RADIUS,
            cz + RENDER_RADIUS);
    }

    @Override
    public double getMaxRenderDistanceSquared() {
        return RENDER_DISTANCE * RENDER_DISTANCE;
    }
}
