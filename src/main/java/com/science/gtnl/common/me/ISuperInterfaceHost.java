package com.science.gtnl.common.me;

import java.util.stream.IntStream;

import com.science.gtnl.api.ICustomGui;
import com.science.gtnl.api.mixinHelper.IDualityInterface;
import com.science.gtnl.utils.enums.GuiType;

import appeng.api.storage.data.IAEItemStack;
import appeng.helpers.IInterfaceHost;
import appeng.helpers.IPriorityHost;
import appeng.helpers.MultiCraftingTracker;
import appeng.parts.automation.StackUpgradeInventory;
import appeng.tile.inventory.AppEngInternalAEInventory;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.tile.inventory.IAEAppEngInventory;
import appeng.util.inv.WrapperInvSlot;

public interface ISuperInterfaceHost extends IInterfaceHost, IPriorityHost, IAEAppEngInventory, ICustomGui {

    int CONFIG_SLOTS = 27;
    int STORAGE_SLOTS = 27;
    int PATTERN_SLOTS = 108;
    int UPGRADE_SLOTS = 4;

    @Override
    int getPriority();

    default GuiType getInterfaceGui() {
        return GuiType.SuperInterfaceGUI;
    }

    default void initializeSuperInventory(int configSlots, int storageSlots, int patternSlots, int upgradeSlots) {
        var duality = (IDualityInterface) getInterfaceDuality();
        duality.setConfigSlots(configSlots);
        duality.setStorageSlots(storageSlots);
        duality.setPatternSlots(patternSlots);
        duality.setUpgradeSlots(upgradeSlots);
        duality.setConfig(new AppEngInternalAEInventory(this, configSlots));
        duality.setStorage(new AppEngInternalInventory(this, storageSlots));
        duality.setPatterns(new AppEngInternalInventory(this, patternSlots));
        duality.setSlotInv(new WrapperInvSlot(duality.getStorage()));
        var upgradeHost = duality.getGridProxy()
            .getMachineRepresentation();
        duality.setUpgrades(new StackUpgradeInventory(upgradeHost, this, upgradeSlots));
        duality.setRequireWork(new IAEItemStack[storageSlots]);
        duality.setHasFuzzyConfig(new boolean[configSlots]);
        duality.setSides(
            IntStream.range(0, storageSlots)
                .toArray());
        duality.setCraftingTracker(new MultiCraftingTracker(this, configSlots));
    }
}
