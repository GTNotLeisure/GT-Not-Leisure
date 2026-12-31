package com.science.gtnl.common.projector;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.compat.baubles.BaublesInventory;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.ISecurityProvider;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.data.IAEItemStack;
import appeng.core.AEConfig;
import appeng.core.features.AEFeature;
import appeng.helpers.WirelessTerminalGuiObject;
import appeng.me.cache.SecurityCache;
import appeng.util.Platform;

public class ProjectorNetwork {

    public static final double MIN_POWER = 0.5;
    public static final String NOT_LINKED = "ae_not_linked", UNAVAILABLE = "ae_unavailable", NO_POWER = "ae_no_power",
        NO_PERMISSION = "ae_no_permission";

    // The AE key locates one device. The network groups orders across access points on the same grid.
    public record Link(IGrid grid, PlayerSource source, IEnergySource power, long key, long network) {}

    public record Connection(Link link, String errorKey) {

        public static Connection of(Link link) {
            return new Connection(link, null);
        }

        public static Connection failed(String errorKey) {
            return new Connection(null, errorKey);
        }
    }

    private ProjectorNetwork() {}

    static IGridNode uniqueNode(IGrid grid) {
        var nodes = grid.getMachines(TileEntityProjectorStation.class);
        return nodes.size() == 1 ? nodes.iterator()
            .next() : null;
    }

    record Permissions(SecurityCache security) {

        private static final Permissions OPEN = new Permissions(null);

        boolean allows(EntityPlayerMP player, int playerId, SecurityPermissions permission) {
            if (security == null) return true;
            return player != null ? security.hasPermission(player, permission)
                : playerId >= 0 && security.hasPermission(playerId, permission);
        }

        long network(IGrid grid, long endpoint) {
            if (security != null) return security.getSecurityKey();
            IGridNode node = uniqueNode(grid);
            return node == null ? endpoint : ((TileEntityProjectorStation) node.getMachine()).stationId();
        }
    }

    static Permissions permissions(IGrid grid) {
        if (!AEConfig.instance.isFeatureEnabled(AEFeature.Security)) return Permissions.OPEN;
        if (!(grid.getCache(ISecurityGrid.class) instanceof SecurityCache cache)) return null;
        if (cache.isAvailable()) return new Permissions(cache);
        // AE also reports unavailable while a provider is booting, unpowered or in conflict.
        if (cache.getSecurityKey() != -1) return null;
        for (Class<? extends IGridHost> type : grid.getMachinesClasses()) {
            if (ISecurityProvider.class.isAssignableFrom(type) && grid.getMachines(type)
                .size() > 0) return null;
        }
        return Permissions.OPEN;
    }

    public static Link of(EntityPlayerMP player, ItemStack projector, SecurityPermissions... permissions) {
        return connect(player, projector, permissions).link();
    }

    public static Connection connect(EntityPlayerMP player, ItemStack projector, SecurityPermissions... permissions) {
        Long key = MultiblockProjector.parseEncryptionKey(projector);
        return key == null ? carried(player, permissions) : bound(player, key, permissions);
    }

    public static IActionHost host(long key) {
        return AEApi.instance()
            .registries()
            .locatable()
            .getLocatableBy(key) instanceof IActionHost host ? host : null;
    }

    private static Connection bound(EntityPlayerMP player, long key, SecurityPermissions[] permissions) {
        IActionHost host = host(key);
        IGridNode node = host == null ? null : host.getGridNode(ForgeDirection.UNKNOWN);
        IGrid grid = node == null ? null : node.getGrid();
        if (grid == null || !node.isActive()) return Connection.failed(UNAVAILABLE);
        IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
        if (!energy.isNetworkPowered()) return Connection.failed(NO_POWER);
        return connect(player, host, grid, energy, key, permissions);
    }

    private static Connection carried(EntityPlayerMP player, SecurityPermissions[] permissions) {
        Connection best = Connection.failed(NOT_LINKED);
        ItemStack[] inventory = player.inventory.mainInventory;
        for (int slot = 0; slot < inventory.length; slot++) {
            Connection next = terminal(player, inventory[slot], slot, permissions);
            if (next == null) continue;
            if (next.link() != null) return next;
            best = next;
        }
        IInventory worn = Platform.isBaublesLoaded ? BaublesInventory.of(player) : null;
        if (worn == null) return best;
        for (int slot = 0; slot < worn.getSizeInventory(); slot++) {
            Connection next = terminal(
                player,
                worn.getStackInSlot(slot),
                Platform.baublesSlotsOffset + slot,
                permissions);
            if (next == null) continue;
            if (next.link() != null) return next;
            best = next;
        }
        return best;
    }

    private static Connection terminal(EntityPlayerMP player, ItemStack terminal, int slot,
        SecurityPermissions[] permissions) {
        if (!isTerminal(terminal)) return null;
        IWirelessTermHandler handler = AEApi.instance()
            .registries()
            .wireless()
            .getWirelessTerminalHandler(terminal);
        if (handler == null) return null;
        WirelessTerminalGuiObject host = new WirelessTerminalGuiObject(
            handler,
            terminal,
            player,
            player.worldObj,
            slot,
            0,
            0);
        IGrid grid = host.getGrid();
        if (grid == null) return null;
        if (host.extractAEPower(MIN_POWER, Actionable.SIMULATE, PowerMultiplier.CONFIG) < MIN_POWER)
            return Connection.failed(NO_POWER);
        IGridNode node = host.getActionableNode();
        if (node == null || !node.isActive()) return Connection.failed(UNAVAILABLE);
        return connect(player, host, grid, host, Long.parseLong(handler.getEncryptionKey(terminal)), permissions);
    }

    public static String terminalKey(ItemStack stack) {
        if (!isTerminal(stack)) return null;
        IWirelessTermHandler handler = AEApi.instance()
            .registries()
            .wireless()
            .getWirelessTerminalHandler(stack);
        return handler == null ? null : handler.getEncryptionKey(stack);
    }

    public static boolean isTerminal(ItemStack stack) {
        return stack != null && AEApi.instance()
            .registries()
            .wireless()
            .isWirelessTerminal(stack);
    }

    private static Connection connect(EntityPlayerMP player, IActionHost host, IGrid grid, IEnergySource power,
        long key, SecurityPermissions[] permissions) {
        Permissions access = permissions(grid);
        if (access == null) return Connection.failed(UNAVAILABLE);
        for (SecurityPermissions permission : permissions) {
            if (!access.allows(player, -1, permission)) return Connection.failed(NO_PERMISSION);
        }
        return Connection.of(new Link(grid, new PlayerSource(player, host), power, key, access.network(grid, key)));
    }

    public static long stored(IGrid grid, BaseActionSource source, ItemStack stack) {
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IAEItemStack found = storage.getItemInventory()
            .extractItems(
                AEApi.instance()
                    .storage()
                    .createItemStack(stack),
                Actionable.SIMULATE,
                source);
        return found == null ? 0 : found.getStackSize();
    }

    public static ItemStack inject(Link link, ItemStack stack) {
        return link == null ? stack : inject(link.grid(), link.source(), stack);
    }

    public static ItemStack inject(IGrid grid, BaseActionSource source, ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return stack;
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IAEItemStack left = storage.getItemInventory()
            .injectItems(
                AEApi.instance()
                    .storage()
                    .createItemStack(stack),
                Actionable.MODULATE,
                source);
        return left == null || left.getStackSize() <= 0 ? null : left.getItemStack();
    }
}
