package com.science.gtnl.common.projector;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.common.item.items.MultiblockProjector;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.ILocatable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;

// The ME network behind a bound projector or the first linked wireless terminal the player carries, reached the way
// AE's own terminal screen reaches it, so its security and power rules apply.
public class ProjectorNetwork {

    public record Bound(IGrid grid, IGridNode node, IActionHost host, PlayerSource source, long key) {}

    public record ConnectResult(Bound bound, String errorKey) {

        public static ConnectResult ok(Bound bound) {
            return new ConnectResult(bound, null);
        }

        public static ConnectResult fail(String errorKey) {
            return new ConnectResult(null, errorKey);
        }
    }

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
}
