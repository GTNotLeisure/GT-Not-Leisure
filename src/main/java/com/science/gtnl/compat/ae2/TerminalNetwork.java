package com.science.gtnl.compat.ae2;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import com.science.gtnl.compat.baubles.BaublesInventory;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.data.IAEItemStack;
import appeng.helpers.WirelessTerminalGuiObject;
import appeng.util.Platform;

public record TerminalNetwork(IGrid grid, PlayerSource source) {

    private static final double MIN_POWER = 0.5;

    public long storedCount(ItemStack stack) {
        if (grid == null || stack == null) return 0;
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        if (storage == null) return 0;
        IAEItemStack probe = AEApi.instance()
            .storage()
            .createItemStack(stack);
        if (probe == null) return 0;
        IAEItemStack stored = storage.getItemInventory()
            .getAvailableItem(probe);
        return stored == null ? 0 : Math.max(0, stored.getStackSize());
    }

    public long extract(ItemStack item, long count, Actionable mode) {
        IEnergyGrid power = grid.getCache(IEnergyGrid.class);
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        if (power == null || storage == null) return 0;
        var request = AEApi.instance()
            .storage()
            .createItemStack(item);
        request.setStackSize(count);
        var result = Platform.poweredExtraction(power, storage.getItemInventory(), request, source, mode);
        return result == null ? 0 : result.getStackSize();
    }

    // Every carried terminal is tried in turn, so an unlinked, empty or out-of-range one does not hide a working one.
    public static TerminalNetwork link(EntityPlayerMP player, SecurityPermissions... permissions) {
        ItemStack[] inventory = player.inventory.mainInventory;
        for (int slot = 0; slot < inventory.length; slot++) {
            ItemStack terminal = inventory[slot];
            if (terminal == null) continue;
            TerminalNetwork link = tryTerminal(player, terminal, slot, permissions);
            if (link != null) return link;
        }
        IInventory worn = Platform.isBaublesLoaded ? BaublesInventory.of(player) : null;
        if (worn == null) return null;
        for (int slot = 0; slot < worn.getSizeInventory(); slot++) {
            ItemStack terminal = worn.getStackInSlot(slot);
            if (terminal == null) continue;
            TerminalNetwork link = tryTerminal(player, terminal, Platform.baublesSlotsOffset + slot, permissions);
            if (link != null) return link;
        }
        return null;
    }

    private static TerminalNetwork tryTerminal(EntityPlayerMP player, ItemStack terminal, int slot,
        SecurityPermissions[] permissions) {
        if (!AEApi.instance()
            .registries()
            .wireless()
            .isWirelessTerminal(terminal)) return null;
        IWirelessTermHandler handler = AEApi.instance()
            .registries()
            .wireless()
            .getWirelessTerminalHandler(terminal);
        if (handler == null || !handler.hasPower(player, MIN_POWER, terminal)) return null;
        WirelessTerminalGuiObject host = new WirelessTerminalGuiObject(
            handler,
            terminal,
            player,
            player.worldObj,
            slot,
            0,
            0);
        IGridNode node = host.getActionableNode();
        IGrid grid = host.getGrid();
        if (grid == null || node == null || !node.isActive()) return null;
        ISecurityGrid security = grid.getCache(ISecurityGrid.class);
        for (SecurityPermissions permission : permissions)
            if (security != null && !security.hasPermission(player, permission)) return null;
        return new TerminalNetwork(grid, new PlayerSource(player, host));
    }

    // Puts a stack into the network and gives back what did not fit, or null when all of it went in.
    public static ItemStack inject(TerminalNetwork link, ItemStack stack) {
        if (link == null || stack == null || stack.stackSize <= 0) return stack;
        IStorageGrid storage = link.grid()
            .getCache(IStorageGrid.class);
        IAEItemStack wanted = AEApi.instance()
            .storage()
            .createItemStack(stack);
        if (storage == null || wanted == null) return stack;
        IAEItemStack left = storage.getItemInventory()
            .injectItems(wanted, Actionable.MODULATE, link.source());
        return left == null || left.getStackSize() <= 0 ? null : left.getItemStack();
    }

}
