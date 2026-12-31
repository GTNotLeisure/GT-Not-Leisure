package com.science.gtnl.common.projector;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorQuoteResultPacket;
import com.science.gtnl.common.projector.ProjectorNetwork.Link;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import appeng.api.config.SecurityPermissions;

public class ProjectorQuote {

    public static final int MAX_KINDS = 256;

    private static final Map<UUID, ProjectorQuote> PENDING = new LinkedHashMap<>();

    private final int request, location, dimension;
    private final int[] items, damages, counts, available;
    private final ItemStack projector;
    private final ProjectorSupply.Estimate estimate;
    private Long network;
    private int cursor;

    private ProjectorQuote(int request, int location, int dimension, ItemStack projector, int[] items, int[] damages,
        int[] counts, long reserved) {
        this.projector = projector;
        estimate = new ProjectorSupply.Estimate(reserved);
        this.request = request;
        this.location = location;
        this.dimension = dimension;
        this.items = items;
        this.damages = damages;
        this.counts = counts;
        available = new int[items.length];
    }

    public static void answer(EntityPlayerMP player, int request, int location, int[] items, int[] damages,
        int[] counts, long reserved) {
        UUID owner = player.getUniqueID();
        ProjectorQuote pending = PENDING.get(owner);
        if (pending != null && pending.request == request) return;
        if (reserved < 0 || reserved > Integer.MAX_VALUE || !ProjectorServer.QUOTES.pass(owner)) return;
        ItemStack projector = ProjectorServer.projectorAt(player, location);
        if (projector != null) PENDING.put(
            owner,
            new ProjectorQuote(request, location, player.dimension, projector, items, damages, counts, reserved));
    }

    public static void cancel(UUID owner) {
        PENDING.remove(owner);
    }

    public static int running() {
        return PENDING.size();
    }

    public static void clear() {
        PENDING.clear();
    }

    public static void tick(Budget budget) {
        if (PENDING.isEmpty()) return;
        Iterator<Map.Entry<UUID, ProjectorQuote>> iterator = PENDING.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            long share = budget.share();
            Map.Entry<UUID, ProjectorQuote> entry = iterator.next();
            ProjectorQuote quote = entry.getValue();
            EntityPlayerMP player = ProjectorServer.playerOf(entry.getKey());
            if (!ProjectorServer.present(player, quote.dimension)
                || share > 0 && quote.advance(player, System.nanoTime() + share)) iterator.remove();
        }
    }

    private boolean advance(EntityPlayerMP player, long deadline) {
        if (ProjectorServer.projectorAt(player, location) != projector) return true;
        Link link = ProjectorNetwork.of(player, projector, SecurityPermissions.EXTRACT);
        if (cursor == 0) network = link == null ? null : link.key();
        else if (link == null ? network != null : network == null || network != link.key()) return true;
        ProjectorSupply supply = new ProjectorSupply(player, link);
        while (cursor < items.length) {
            int i = cursor++;
            Item item = Item.getItemById(items[i]);
            items[i] = item == null ? -1 : Choice.idOf(item, damages[i]);
            if (item != null && counts[i] > 0)
                available[i] = supply.available(new ItemStack(item, 1, damages[i]), counts[i], estimate);
            if (System.nanoTime() >= deadline && cursor < items.length) return false;
        }
        ScienceNotLeisure.network
            .sendTo(new ProjectorQuoteResultPacket(request, items, available, estimate.reserved()), player);
        return true;
    }
}
