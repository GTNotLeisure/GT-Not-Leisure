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
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

public class ProjectorQuote {

    public static final int MAX_KINDS = 256;

    private static final Map<UUID, ProjectorQuote> PENDING = new LinkedHashMap<>();

    private final int request, location, dimension;
    private final int[] items, damages, counts, available;
    private int cursor;

    private ProjectorQuote(int request, int location, int dimension, int[] items, int[] damages, int[] counts) {
        this.request = request;
        this.location = location;
        this.dimension = dimension;
        this.items = items;
        this.damages = damages;
        this.counts = counts;
        available = new int[items.length];
    }

    public static void answer(EntityPlayerMP player, int request, int location, int[] items, int[] damages,
        int[] counts) {
        UUID owner = player.getUniqueID();
        ProjectorQuote pending = PENDING.get(owner);
        if (pending != null && pending.request == request) return;
        if (ProjectorServer.QUOTES.pass(owner) && ProjectorServer.projectorAt(player, location) != null)
            PENDING.put(owner, new ProjectorQuote(request, location, player.dimension, items, damages, counts));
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
        ItemStack projector = ProjectorServer.projectorAt(player, location);
        if (projector == null) return true;
        ProjectorSupply supply = ProjectorSupply.of(player, projector);
        while (cursor < items.length) {
            int i = cursor++;
            Item item = Item.getItemById(items[i]);
            items[i] = item == null ? -1 : Choice.idOf(item, damages[i]);
            if (item != null && counts[i] > 0)
                available[i] = supply.available(new ItemStack(item, 1, damages[i]), counts[i]);
            if (System.nanoTime() >= deadline && cursor < items.length) return false;
        }
        ScienceNotLeisure.network.sendTo(new ProjectorQuoteResultPacket(request, items, available), player);
        return true;
    }
}
