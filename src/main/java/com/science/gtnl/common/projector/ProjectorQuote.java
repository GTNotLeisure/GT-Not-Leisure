package com.science.gtnl.common.projector;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorQuoteResultPacket;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

public class ProjectorQuote {

    public static final int MAX_KINDS = 256;

    private ProjectorQuote() {}

    public static void answer(EntityPlayerMP player, int location, int[] items, int[] damages, int[] counts) {
        if (!ProjectorServer.QUOTES.pass(player.getUniqueID())) return;
        ProjectorSupply supply = ProjectorSupply.of(player, ProjectorServer.projectorAt(player, location));
        int[] kinds = new int[items.length], available = new int[items.length];
        for (int i = 0; i < items.length; i++) {
            Item item = Item.getItemById(items[i]);
            int wanted = Math.max(0, counts[i]);
            kinds[i] = item == null ? -1 : Choice.idOf(item, damages[i]);
            if (item == null || wanted == 0) continue;
            available[i] = supply.available(new ItemStack(item, 1, damages[i]), wanted);
        }
        ScienceNotLeisure.network.sendTo(new ProjectorQuoteResultPacket(kinds, available), player);
    }
}
