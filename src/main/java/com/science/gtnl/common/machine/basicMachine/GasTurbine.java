package com.science.gtnl.common.machine.basicMachine;

import java.util.Map;

import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.science.gtnl.common.gui.modularui.singleblock.GTNLBasicGeneratorGui;
import com.science.gtnl.common.machine.tooltip.MachineTooltip;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicGenerator;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.render.TextureFactory;

public class GasTurbine extends MTEBasicGenerator {

    public GasTurbine(int aID, String aName, String aNameRegional, int aTier) {
        super(
            aID,
            aName,
            aNameRegional,
            aTier,
            MachineTooltip.description(
                "gas-turbine",
                Map.of("efficiency", efficiency(aTier), "capacity", NumberFormatUtil.formatNumber(capacity(aTier)))));
    }

    public GasTurbine(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, aDescription, aTextures);
    }

    @Override
    public boolean isOutputFacing(ForgeDirection side) {
        return side == getBaseMetaTileEntity().getFrontFacing();
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new GasTurbine(this.mName, this.mTier, this.mDescriptionArray, this.mTextures);
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings uiSettings) {
        return new GTNLBasicGeneratorGui<>(this).build(data, syncManager, uiSettings);
    }

    @Override
    public ITexture[] getFront(byte aColor) {
        return new ITexture[] { super.getFront(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_FRONT),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_FRONT_GLOW)
                    .glow()
                    .build()),
            Textures.BlockIcons.OVERLAYS_ENERGY_OUT[this.mTier + 1] };
    }

    @Override
    public ITexture[] getBack(byte aColor) {
        return new ITexture[] { super.getBack(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_BACK),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_BACK_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getBottom(byte aColor) {
        return new ITexture[] { super.getBottom(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_BOTTOM),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_BOTTOM_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getTop(byte aColor) {
        return new ITexture[] { super.getTop(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_TOP),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_TOP_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getSides(byte aColor) {
        return new ITexture[] { super.getSides(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_SIDE),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_SIDE_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getFrontActive(byte aColor) {
        return new ITexture[] { super.getFrontActive(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_FRONT_ACTIVE),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_FRONT_ACTIVE_GLOW)
                    .glow()
                    .build()),
            Textures.BlockIcons.OVERLAYS_ENERGY_OUT[this.mTier + 1] };
    }

    @Override
    public ITexture[] getBackActive(byte aColor) {
        return new ITexture[] { super.getBackActive(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_BACK_ACTIVE),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_BACK_ACTIVE_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getBottomActive(byte aColor) {
        return new ITexture[] { super.getBottomActive(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_BOTTOM_ACTIVE),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_BOTTOM_ACTIVE_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getTopActive(byte aColor) {
        return new ITexture[] { super.getTopActive(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_TOP_ACTIVE),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_TOP_ACTIVE_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public ITexture[] getSidesActive(byte aColor) {
        return new ITexture[] { super.getSidesActive(aColor)[0],
            TextureFactory.of(
                TextureFactory.of(Textures.BlockIcons.GAS_TURBINE_SIDE_ACTIVE),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.GAS_TURBINE_SIDE_ACTIVE_GLOW)
                    .glow()
                    .build()) };
    }

    @Override
    public String[] getDescription() {
        return mDescriptionArray;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.gasTurbineFuels;
    }

    private static int capacity(int tier) {
        return 640000 * tier;
    }

    @Override
    public int getCapacity() {
        return capacity(mTier);
    }

    private static int efficiency(int tier) {
        return 115 - 15 * tier;
    }

    @Override
    public int getEfficiency() {
        return efficiency(mTier);
    }

    @Override
    public int getPollution() {
        return 0;
    }

    @Override
    public long maxAmperesOut() {
        return 8;
    }

    @Override
    public long maxEUStore() {
        return Math.max(getEUVar(), GTValues.V[mTier] * 128L + getMinimumStoredEU());
    }
}
