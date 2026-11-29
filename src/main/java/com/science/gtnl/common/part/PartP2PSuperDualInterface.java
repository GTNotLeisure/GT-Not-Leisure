package com.science.gtnl.common.part;

import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import com.glodblock.github.common.parts.PartFluidP2PInterface;
import com.glodblock.github.util.DualHostSettings;
import com.science.gtnl.common.me.dual.IDualInterfaceHost;
import com.science.gtnl.loader.BlockLoader;

import appeng.parts.p2p.PartP2PTunnel;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class PartP2PSuperDualInterface extends PartFluidP2PInterface implements IDualInterfaceHost {

    public PartP2PSuperDualInterface(ItemStack stack) {
        super(stack);
        initializeSuperInventory(CONFIG_SLOTS, STORAGE_SLOTS, PATTERN_SLOTS, UPGRADE_SLOTS);
    }

    @Override
    public int rows() {
        return isOutput() ? super.rows() : PATTERN_SLOTS / rowSize();
    }

    @Override
    public ItemStack getOriginGuiIcon() {
        return getItemStack();
    }

    @Override
    public ItemStack getPrimaryGuiIcon() {
        return getOriginGuiIcon();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getTypeTexture() {
        return BlockLoader.superDualInterface.getBlockTextureFromSide(0);
    }

    @Override
    public void gridChanged() {
        super.gridChanged();
        getDualityFluid().gridChanged();
    }

    @Override
    protected void copyContents(PartP2PTunnel<?> from) {
        super.copyContents(from);
        if (from instanceof PartP2PSuperDualInterface previous) {
            if (!isOutput()) {
                DualHostSettings.copySettings(this, previous);
            }
            var tanks = previous.getInternalFluid();
            for (int slot = 0; slot < tanks.getSlots(); slot++) {
                var fluid = tanks.getFluidInSlot(slot);
                if (fluid != null) setFluidInv(slot, fluid);
            }
        }
    }
}
