package com.science.gtnl.common.machine.multiblock.wireless;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase.CustomHatchElement.ParallelCon;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.api.BoundedMachineRenderer;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.machine.multiMachineBase.WirelessEnergyMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.render.tile.KerrNewmanHomogenizerRenderer;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.utils.StructureUtils;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import goodgenerator.loader.Loaders;
import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.GregTechTileClientEvents;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gtPlusPlus.core.material.MaterialsAlloy;

@IMetaTileEntity.SkipGenerateDescription
public class KerrNewmanHomogenizer extends WirelessEnergyMultiMachineBase<KerrNewmanHomogenizer>
    implements BoundedMachineRenderer {

    private static final int HORIZONTAL_OFF_SET = 41;
    private static final int VERTICAL_OFF_SET = 12;
    private static final int DEPTH_OFF_SET = 7;
    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String KNH_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/kerr_newman_homogenizer";
    private static final String[][] shape = StructureUtils.readStructureFromFile(KNH_STRUCTURE_FILE_PATH);

    public static final int CORE_DEPTH = 34;
    private static final int RENDER_RADIUS = 32;
    private static final int RENDER_DISTANCE = 128;
    private static final int PULL_RANGE = 32;
    public static double ROTATION_SPEED = 1.2;

    public double rotation = 0;
    public double prevRotation = 0;
    public boolean enableRender = true;

    @SideOnly(Side.CLIENT)
    private int lastPullTick;

    public KerrNewmanHomogenizer(String aName) {
        super(aName);
    }

    public KerrNewmanHomogenizer(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        if (aBaseMetaTileEntity.isServerSide()) {
            aBaseMetaTileEntity.sendBlockEvent(GregTechTileClientEvents.CHANGE_CUSTOM_DATA, getUpdateData());
        }
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void renderTESR(double x, double y, double z, float timeSinceLastTick) {
        if (!mMachine || !enableRender || ClientConfig.blackHoleQuality == 0) return;
        KerrNewmanHomogenizerRenderer.renderTileEntityAt(this, x, y, z, timeSinceLastTick);
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox(int x, int y, int z) {
        ForgeDirection back = getExtendedFacing().getRelativeBackInWorld();
        double cx = x + 0.5 + CORE_DEPTH * back.offsetX;
        double cy = y + 0.5 + CORE_DEPTH * back.offsetY;
        double cz = z + 0.5 + CORE_DEPTH * back.offsetZ;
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
        return (RENDER_DISTANCE + CORE_DEPTH) * (RENDER_DISTANCE + CORE_DEPTH);
    }

    @Override
    public void onValueUpdate(byte aValue) {
        enableRender = (aValue & 0x01) != 0;
        mMachine = (aValue & 0x02) != 0;
    }

    @Override
    public byte getUpdateData() {
        byte data = 0;
        if (enableRender) data |= 0x01;
        if (mMachine) data |= 0x02;
        return data;
    }

    @Override
    public boolean needsClientTick() {
        return true;
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (base.isClientSide()) tickClientEffects(base);
    }

    @SideOnly(Side.CLIENT)
    private void tickClientEffects(IGregTechTileEntity base) {
        Minecraft client = Minecraft.getMinecraft();
        EntityPlayer player = client.thePlayer;
        if (!mMachine || !enableRender
            || player == null
            || player.worldObj != base.getWorld()
            || client.theWorld != player.worldObj) {
            return;
        }

        ExtendedFacing facing = getExtendedFacing();
        ForgeDirection back = facing.getRelativeBackInWorld();
        double x = base.getXCoord() + 0.5 + CORE_DEPTH * back.offsetX;
        double y = base.getYCoord() + 0.5 + CORE_DEPTH * back.offsetY;
        double z = base.getZCoord() + 0.5 + CORE_DEPTH * back.offsetZ;
        pullPlayer(player, x, y, z);

        if (ClientConfig.blackHoleQuality == 0) return;
        prevRotation = rotation;
        // Independent orbit rates need a continuous angle across revolutions.
        rotation += ROTATION_SPEED;
    }

    @SideOnly(Side.CLIENT)
    private void pullPlayer(EntityPlayer player, double x, double y, double z) {
        if (player.isDead || lastPullTick == player.ticksExisted) return;
        lastPullTick = player.ticksExisted;
        double dx = x - player.posX;
        double dy = y - player.posY;
        double dz = z - player.posZ;
        double distanceSq = dx * dx + dy * dy + dz * dz;
        if (distanceSq >= PULL_RANGE * PULL_RANGE || distanceSq <= 1.0e-6) return;

        double distance = Math.sqrt(distanceSq);
        double intensity = 1 - distance / PULL_RANGE;
        double pull = intensity / distance;
        // Different frequencies keep the shake irregular without accumulating random camera drift.
        double shakeX = Math.sin(lastPullTick * 0.79) * intensity;
        double shakeZ = Math.cos(lastPullTick * 1.03) * intensity;
        // Vanilla resolves the forced movement on its next step, preserving collision and ground state.
        player.motionX += dx * pull * 0.018 + shakeX * 0.026;
        player.motionY += dy * pull * 0.009;
        player.motionZ += dz * pull * 0.018 + shakeZ * 0.026;
        player.rotationYaw -= (float) shakeX;
        player.rotationPitch = MathHelper.clamp_float(player.rotationPitch - (float) shakeZ, -90, 90);
    }

    public IStructureDefinition<KerrNewmanHomogenizer> getStructureDefinition() {
        return StructureDefinition.<KerrNewmanHomogenizer>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', Casings.AdvancedFusionCoil.asElement())
            .addElement(
                'B',
                GTStructureUtility.buildHatchAdder(KerrNewmanHomogenizer.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .casingIndex(Casings.PressureContainmentCasing.getTextureId())
                    .hint(3)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, Casings.PressureContainmentCasing.asElement())))
            .addElement('C', Casings.ExtremeDensitySpaceBendingCasing.asElement())
            .addElement('D', GTStructureUtility.ofFrame(Materials.TungstenCarbide))
            .addElement(
                'E',
                GTStructureUtility.buildHatchAdder(KerrNewmanHomogenizer.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .casingIndex(getCasingTextureID())
                    .hint(7)
                    .buildAndChain(
                        StructureUtility.onElementPass(
                            x -> ++x.mCountCasing,
                            Casings.AdvancedIridiumPlatedMachineCasing.asElement())))
            .addElement(
                'F',
                GTStructureUtility.buildHatchAdder(KerrNewmanHomogenizer.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .casingIndex(GTNLCasings.DraconicFusionCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, GTNLCasings.DraconicFusionCasing.asElement())))
            .addElement('G', Casings.HastelloyXStructuralBlock.asElement())
            .addElement('H', GTNLCasings.NeutroniumGearbox.asElement())
            .addElement('I', Casings.BackgroundRadiationAbsorbentCasing.asElement())
            .addElement('J', Casings.RadiationProofMachineCasing.asElement())
            .addElement('K', Casings.OsmiumItemPipeCasing.asElement())
            .addElement('L', Casings.PBIPipeCasing.asElement())
            .addElement('M', Casings.StabilizedNaquadahWaterPlantCasing.asElement())
            .addElement('N', StructureUtility.ofBlock(GregTechAPI.sBlockTintedGlass, 1))
            .addElement('O', Casings.ActiveNeutroniumCasing.asElement())
            .addElement('P', GTNLCasings.NeutroniumPipeCasing.asElement())
            .addElement('Q', GTStructureUtility.ofFrame(Materials.Trinium))
            .addElement('R', StructureUtility.ofBlock(Loaders.gravityStabilizationCasing, 0))
            .addElement('S', Casings.FusionMachineCasingMKIV.asElement())
            .addElement('T', Casings.ContainmentFieldGenerator.asElement())
            .addElement('U', Casings.ShieldedAcceleratorCasing.asElement())
            .addElement('V', StructureUtility.ofBlock(GregTechAPI.sBlockCasingsDyson, 1))
            .addElement('W', Casings.HeatResistantTriniumPlatedCasing.asElement())
            .addElement(
                'X',
                GTStructureUtility.buildHatchAdder(KerrNewmanHomogenizer.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy),
                        ParallelCon)
                    .casingIndex(GTNLCasings.BulkProductionFrame.getTextureId())
                    .hint(1)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, GTNLCasings.BulkProductionFrame.asElement())))
            .addElement('Y', Casings.DimensionalBridge.asElement())
            .addElement(
                'Z',
                StructureUtility.ofBlockAnyMeta(
                    Block.getBlockFromItem(
                        MaterialsAlloy.HASTELLOY_N.getFrameBox(1)
                            .getItem())))
            .addElement('0', Casings.ReinforcedSCTurbineCasing.asElement())
            .addElement('1', Casings.DimensionalBridge.asElement())
            .addElement(
                '2',
                StructureUtility.ofBlockAnyMeta(
                    Block.getBlockFromItem(
                        MaterialsAlloy.HASTELLOY_C276.getFrameBox(1)
                            .getItem())))
            .addElement('3', GTStructureUtility.ofFrame(Materials.NaquadahAlloy))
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
        checkHatch(errors);
    }

    @Override
    protected void onStructureCheckFinished(IGregTechTileEntity base) {
        super.onStructureCheckFinished(base);
        base.sendBlockEvent(GregTechTileClientEvents.CHANGE_CUSTOM_DATA, getUpdateData());
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new KerrNewmanHomogenizer(this.mName);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.mixerNonCellRecipes;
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
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer aPlayer,
        float aX, float aY, float aZ, ItemStack aTool) {
        if (getBaseMetaTileEntity().isServerSide()) {
            this.enableRender = !enableRender;
            GTUtility.sendChatTrans(aPlayer, "gtnl.chat.render." + (this.enableRender ? "enabled" : "disabled"));
        }
        return true;
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setBoolean("enableRender", enableRender);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        if (aNBT.hasKey("enableRender")) enableRender = aNBT.getBoolean("enableRender");
    }

    public double getInterpolatedRotation(float partialTicks) {
        return prevRotation + (rotation - prevRotation) * partialTicks;
    }
}
