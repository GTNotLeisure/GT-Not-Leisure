package com.science.gtnl.common.projector;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.compat.baubles.BaublesInventory;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.ILocatable;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.data.IAEItemStack;
import appeng.helpers.WirelessTerminalGuiObject;
import appeng.util.Platform;

// The ME network behind a bound projector or the first linked wireless terminal the player carries, reached the way
// AE's own terminal screen reaches it, so its security and power rules apply.
public class ProjectorNetwork {

    public record Link(IGrid grid, PlayerSource source) {}

    public record Bound(IGrid grid, IGridNode node, IActionHost host, PlayerSource source, long key) {}

    public record ConnectResult(Bound bound, String errorKey) {

        public static ConnectResult ok(Bound bound) {
            return new ConnectResult(bound, null);
        }

        public static ConnectResult fail(String errorKey) {
            return new ConnectResult(null, errorKey);
        }
    }

    public static final double MIN_POWER = 0.5;

    private ProjectorNetwork() {}

    public static ConnectResult connectBound(EntityPlayerMP player, ItemStack projector,
        SecurityPermissions... permissions) {
        Long key = MultiblockProjector.parseEncryptionKey(projector);
        if (key == null) return ConnectResult.fail("ae_not_linked");
        ILocatable locatable = AEApi.instance()
            .registries()
            .locatable()
            .getLocatableBy(key);
        if (!(locatable instanceof IGridHost gridHost) || !(locatable instanceof IActionHost actionHost))
            return ConnectResult.fail("ae_offline");
        IGridNode node = gridHost.getGridNode(ForgeDirection.UNKNOWN);
        IGrid grid = node == null ? null : node.getGrid();
        if (grid == null || !node.isActive()) return ConnectResult.fail("ae_offline");
        IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
        if (energy == null || !energy.isNetworkPowered()) return ConnectResult.fail("ae_no_power");
        ISecurityGrid security = grid.getCache(ISecurityGrid.class);
        for (SecurityPermissions permission : permissions) {
            if (security != null && !security.hasPermission(player, permission))
                return ConnectResult.fail("ae_no_permission");
        }
        return ConnectResult.ok(new Bound(grid, node, actionHost, new PlayerSource(player, actionHost), key));
    }

    public static Bound linkBound(EntityPlayerMP player, ItemStack projector, SecurityPermissions... permissions) {
        return connectBound(player, projector, permissions).bound();
    }

    public static long storedCount(IGrid grid, ItemStack stack) {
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

    // Every carried terminal is tried in turn, so an unlinked, empty or out-of-range one does not hide a working one.
    public static Link link(EntityPlayerMP player, SecurityPermissions... permissions) {
        ItemStack[] inventory = player.inventory.mainInventory;
        for (int slot = 0; slot < inventory.length; slot++) {
            ItemStack terminal = inventory[slot];
            if (terminal == null) continue;
            Link link = tryTerminal(player, terminal, slot, permissions);
            if (link != null) return link;
        }
        IInventory worn = Platform.isBaublesLoaded ? BaublesInventory.of(player) : null;
        if (worn == null) return null;
        for (int slot = 0; slot < worn.getSizeInventory(); slot++) {
            ItemStack terminal = worn.getStackInSlot(slot);
            if (terminal == null) continue;
            Link link = tryTerminal(player, terminal, Platform.baublesSlotsOffset + slot, permissions);
            if (link != null) return link;
        }
        return null;
    }

    private static Link tryTerminal(EntityPlayerMP player, ItemStack terminal, int slot,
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
        return new Link(grid, new PlayerSource(player, host));
    }

    // Puts a stack into the network and gives back what did not fit, or null when all of it went in.
    public static ItemStack inject(Link link, ItemStack stack) {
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
