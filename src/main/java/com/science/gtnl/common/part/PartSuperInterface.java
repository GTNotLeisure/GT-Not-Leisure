package com.science.gtnl.common.part;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Vec3;

import com.science.gtnl.common.gui.GTNLGuiHandler;
import com.science.gtnl.common.me.ISuperInterfaceHost;
import com.science.gtnl.utils.enums.GTNLItemList;

import appeng.parts.misc.PartInterface;

public class PartSuperInterface extends PartInterface implements ISuperInterfaceHost {

    public int configSlots = CONFIG_SLOTS;
    public int storageSlots = STORAGE_SLOTS;
    public int patternSlots = PATTERN_SLOTS;
    public int upgradeSlots = UPGRADE_SLOTS;

    public PartSuperInterface(ItemStack is) {
        super(is);
        initializeSuperInventory(configSlots, storageSlots, patternSlots, upgradeSlots);
    }

    @Override
    public boolean onPartActivate(final EntityPlayer p, final Vec3 pos) {
        if (p.isSneaking()) {
            return false;
        }
        GTNLGuiHandler.openGui(
            p,
            getInterfaceGui(),
            this.getSide(),
            this.getHost()
                .getTile());
        return true;
    }

    @Override
    public int rows() {
        return patternSlots / rowSize();
    }

    @Override
    public ItemStack getOriginGuiIcon() {
        return GTNLItemList.PartSuperInterface.get(1);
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
