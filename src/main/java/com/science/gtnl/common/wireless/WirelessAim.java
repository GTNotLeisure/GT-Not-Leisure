package com.science.gtnl.common.wireless;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import com.science.gtnl.common.item.items.ItemMERoutingTerminal;
import com.science.gtnl.common.projector.ProjectorServer.Cooldown;
import com.science.gtnl.common.wireless.WirelessChannelManager.Address;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;

public class WirelessAim {

    public static final int COOLDOWN_TICKS = 2;
    private static final double RANGE_SQUARED = 32 * 32;
    private static final Cooldown COOLDOWN = new Cooldown(COOLDOWN_TICKS);

    public enum Link {
        NONE,
        FREE,
        LINKED,
        OTHER,
        CONTROLLED,
        UNSUPPORTED,
        UNAVAILABLE
    }

    public record Report(Link link, String state, String name) {

        public static final Report NONE = new Report(Link.NONE, "", "");
    }

    private WirelessAim() {}

    public static Report report(EntityPlayerMP player, Address target) {
        if (!COOLDOWN.pass(player.getUniqueID()) || target.dimension() != player.dimension
            || player.getDistanceSq(target.x() + 0.5, target.y() + 0.5, target.z() + 0.5) > RANGE_SQUARED
            || !player.worldObj.blockExists(target.x(), target.y(), target.z())) return null;
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null || !(held.getItem() instanceof ItemMERoutingTerminal)) return null;
        WirelessCardBinding binding = WirelessCardBinding.read(held.getTagCompound());
        if (binding == null || !binding.belongsTo(player.getUniqueID())) return null;
        IGridNode node = target.node();
        if (!WirelessChannelManager.canBuild(node, player)) return Report.NONE;
        return report(binding.frequency(), node);
    }

    private static Report report(WirelessFrequency frequency, IGridNode node) {
        String name = WirelessLinkPersistence.name(node);
        var cluster = WirelessClusterManager.clusterOf(node);
        if (WirelessClusterManager.isLinked(frequency, node)) {
            String state = WirelessClusterManager.viewState(cluster, frequency);
            if (state.equals("active")) state = WirelessClusterManager.statistics(cluster)
                .stable() ? WirelessCardViewBuilder.deviceState(node, WirelessChannelManager.channelsEnabled())
                    : "waiting";
            return new Report(Link.LINKED, state, name);
        }
        return new Report(
            unlinked(
                frequency,
                node,
                cluster != null && !cluster.frequencies()
                    .isEmpty()),
            "",
            name);
    }

    private static Link unlinked(WirelessFrequency frequency, IGridNode node, boolean claimed) {
        if (claimed) return Link.OTHER;
        if (node.hasFlag(GridFlags.CANNOT_CARRY)) return Link.UNSUPPORTED;
        IPathingGrid path = node.getGrid()
            .getCache(IPathingGrid.class);
        if (path.getControllerState() != ControllerState.NO_CONTROLLER) return Link.CONTROLLED;
        return WirelessFrequencies.controllerNode(frequency) == null ? Link.UNAVAILABLE : Link.FREE;
    }

    static void clear() {
        COOLDOWN.clear();
    }
}
