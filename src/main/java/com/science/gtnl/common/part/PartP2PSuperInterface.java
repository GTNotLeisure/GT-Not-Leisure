package com.science.gtnl.common.part;

import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import com.science.gtnl.common.me.ISuperInterfaceHost;
import com.science.gtnl.loader.BlockLoader;

import appeng.parts.p2p.PartP2PInterface;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class PartP2PSuperInterface extends PartP2PInterface implements ISuperInterfaceHost {

    public PartP2PSuperInterface(ItemStack stack) {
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
        return BlockLoader.superInterface.getBlockTextureFromSide(0);
    }
}
