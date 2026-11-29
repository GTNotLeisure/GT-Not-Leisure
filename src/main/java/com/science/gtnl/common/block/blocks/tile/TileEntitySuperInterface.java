package com.science.gtnl.common.block.blocks.tile;

import net.minecraft.item.ItemStack;

import com.science.gtnl.common.me.ISuperInterfaceHost;
import com.science.gtnl.utils.enums.GTNLItemList;

import appeng.tile.misc.TileInterface;

public class TileEntitySuperInterface extends TileInterface implements ISuperInterfaceHost {

    public int configSlots = CONFIG_SLOTS;
    public int storageSlots = STORAGE_SLOTS;
    public int patternSlots = PATTERN_SLOTS;
    public int upgradeSlots = UPGRADE_SLOTS;

    public TileEntitySuperInterface() {
        super();
        ItemStack upgradeHost = getOriginGuiIcon();
        getProxy().setVisualRepresentation(upgradeHost);
        initializeSuperInventory(configSlots, storageSlots, patternSlots, upgradeSlots);
    }

    @Override
    public int rows() {
        return patternSlots / rowSize();
    }

    @Override
    public ItemStack getOriginGuiIcon() {
        return GTNLItemList.SuperInterface.get(1);
    }

    @Override
    public ItemStack getSelfRep() {
        return getOriginGuiIcon();
    }

    @Override
    public ItemStack getPrimaryGuiIcon() {
        return getOriginGuiIcon();
    }
}
