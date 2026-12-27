package com.science.gtnl.client.projector;

import java.util.List;
import java.util.Objects;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.packet.ProjectorQuotePacket;
import com.science.gtnl.common.projector.ProjectorNetwork;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorQuote;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.ProjectorSite;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.Material;
import com.science.gtnl.common.wireless.WirelessCardInventory;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLists;

@SideOnly(Side.CLIENT)
public class ProjectorStock {

    private static final int EXTRA_TICKS = 60, PAGE_TICKS = 40;
    private static int sequence, lastAsked = -ProjectorServer.QUOTE_COOLDOWN_TICKS;

    private final int interval;
    private Int2IntOpenHashMap have = new Int2IntOpenHashMap(), quote = new Int2IntOpenHashMap(),
        pending = new Int2IntOpenHashMap();
    private List<String> terminals = ObjectLists.emptyList();
    private Long binding;
    private ProjectorStructure structure;
    private ProjectorSite site;
    private int copies, siteRevision, request, nextPage, nextRequest, expires, revision;
    private long reserved;

    public ProjectorStock(int interval) {
        this.interval = interval;
    }

    public int revision() {
        return revision;
    }

    public boolean onSite() {
        return site != null;
    }

    public boolean hasNetwork() {
        return !terminals.isEmpty() || binding != null;
    }

    public long needed(Material material) {
        return onSite() ? ProjectorClient.CHECK.materials.needed(Choice.idOf(material.stack()))
            : (long) material.count() * copies;
    }

    public long available(int kind) {
        return Math.max(quote.get(kind), have.get(kind));
    }

    public long shortfall(Material material) {
        return Math.max(0, needed(material) - available(Choice.idOf(material.stack())));
    }

    public void carry(EntityPlayer player, int location) {
        Int2IntOpenHashMap inventory = ProjectorClient.inventory(player);
        Long bound = MultiblockProjector.parseEncryptionKey(ProjectorServer.projectorAt(player, location));
        List<String> carried = ObjectLists.emptyList();
        if (bound == null) {
            carried = new ObjectArrayList<>();
            for (ItemStack terminal : WirelessCardInventory.carried(player)) {
                String key = ProjectorNetwork.terminalKey(terminal);
                if (key != null) carried.add(key);
            }
        }
        if (!Objects.equals(binding, bound) || !terminals.equals(carried)) forget();
        else if (!have.equals(inventory)) revision++;
        have = inventory;
        binding = bound;
        terminals = carried;
    }

    public void follow(ProjectorPlan plan, ProjectorStructure shown) {
        ProjectorCheck check = ProjectorClient.CHECK;
        ProjectorSite checked = check.scanned && check.structure == shown && check.covers(plan) ? check.site : null;
        if (structure != shown || site != checked || copies != plan.copies()) forget();
        else if (checked != null && siteRevision != check.revision) revision++;
        structure = shown;
        site = checked;
        copies = plan.copies();
        siteRevision = check.revision;
    }

    private void forget() {
        request = nextPage = nextRequest = 0;
        reserved = 0;
        pending.clear();
        quote.clear();
        revision++;
    }

    private static int now() {
        return Minecraft.getMinecraft().ingameGUI.getUpdateCounter();
    }

    public void ask(int location) {
        int now = now();
        if (now >= expires && !quote.isEmpty()) {
            quote.clear();
            revision++;
        }
        if (structure == null || structure.materials.isEmpty()
            || now < nextRequest
            || now - lastAsked < ProjectorServer.QUOTE_COOLDOWN_TICKS) return;
        lastAsked = now;
        nextRequest = now + interval;
        if (request == 0) request = ++sequence;
        int size = Math.min(structure.materials.size() - nextPage, ProjectorQuote.MAX_KINDS);
        int[] items = new int[size], damages = new int[size], counts = new int[size];
        for (int i = 0; i < size; i++) {
            Material material = structure.materials.get(nextPage + i);
            ItemStack stack = material.stack();
            items[i] = Item.getIdFromItem(stack.getItem());
            damages[i] = stack.getItemDamage();
            counts[i] = (int) Math.min(Integer.MAX_VALUE, needed(material));
        }
        ScienceNotLeisure.network
            .sendToServer(new ProjectorQuotePacket(request, location, items, damages, counts, reserved));
    }

    public void quoted(int id, int[] kinds, int[] available, long charge) {
        if (request == 0 || id != request || structure == null) return;
        request = 0;
        for (int i = 0; i < kinds.length; i++) if (kinds[i] >= 0) pending.put(kinds[i], available[i]);
        nextPage += kinds.length;
        if (nextPage < structure.materials.size()) {
            reserved = charge;
            nextRequest = lastAsked + ProjectorServer.QUOTE_COOLDOWN_TICKS;
            return;
        }
        if (!quote.equals(pending)) {
            Int2IntOpenHashMap previous = quote;
            quote = pending;
            pending = previous;
            revision++;
        }
        pending.clear();
        expires = now() + interval + EXTRA_TICKS + (nextPage - 1) / ProjectorQuote.MAX_KINDS * PAGE_TICKS;
        nextPage = 0;
        reserved = 0;
    }
}
