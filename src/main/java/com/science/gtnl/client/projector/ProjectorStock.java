package com.science.gtnl.client.projector;

import java.util.ArrayList;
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
import com.science.gtnl.common.projector.ProjectorSupply;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;

@SideOnly(Side.CLIENT)
public class ProjectorStock {

    private static final int EXTRA_TICKS = 60, PAGE_TICKS = 40;
    private static int sequence, lastAsked = -ProjectorServer.QUOTE_COOLDOWN_TICKS;

    private final int interval;
    private Int2IntOpenHashMap have = new Int2IntOpenHashMap(), quote = new Int2IntOpenHashMap(),
        pending = new Int2IntOpenHashMap();
    private List<String> terminals = List.of();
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
        Long bound = MultiblockProjector.parseEncryptionKey(ProjectorServer.projectorAt(player, location));
        Int2IntOpenHashMap inventory = new Int2IntOpenHashMap();
        List<String> carried = new ArrayList<>();
        for (ItemStack stack : ProjectorClient.carried(player)) {
            if (stack.stackSize <= 0) continue;
            if (ProjectorNetwork.isTerminal(stack)) {
                if (bound != null) continue;
                String key = ProjectorNetwork.terminalKey(stack);
                if (key != null) carried.add(key);
            } else if (ProjectorSupply.isPlain(stack)) inventory.addTo(Choice.idOf(stack), stack.stackSize);
        }
        // The server quote already includes carried items. Do not retain it after spending a material.
        if (!Objects.equals(binding, bound) || !terminals.equals(carried) || materialsChanged(inventory)) forget();
        have = inventory;
        binding = bound;
        terminals = carried;
    }

    private boolean materialsChanged(Int2IntOpenHashMap inventory) {
        if (structure == null || have.equals(inventory)) return false;
        for (Material material : structure.materials) {
            int id = Choice.idOf(material.stack());
            if (have.get(id) != inventory.get(id)) return true;
        }
        return false;
    }

    public void follow(ProjectorPlan plan, ProjectorStructure shown) {
        ProjectorCheck check = ProjectorClient.CHECK;
        ProjectorSite checked = check.scanned && check.structure == shown && check.covers(plan) ? check.site : null;
        if (structure != shown || site != checked || copies != plan.copies()) forget();
        else if (checked != null && siteRevision != check.revision) {
            if (nextPage != 0 || request != 0 && shown.materials.size() > ProjectorQuote.MAX_KINDS) restartPages();
            revision++;
        }
        structure = shown;
        site = checked;
        copies = plan.copies();
        siteRevision = check.revision;
    }

    private void restartPages() {
        request = nextPage = nextRequest = 0;
        reserved = 0;
        pending.clear();
    }

    private void forget() {
        restartPages();
        quote.clear();
        revision++;
    }

    private static int now() {
        return Minecraft.getMinecraft().ingameGUI.getUpdateCounter();
    }

    public void ask(int location) {
        int now = now();
        if (now < lastAsked) {
            lastAsked = now - ProjectorServer.QUOTE_COOLDOWN_TICKS;
            forget();
        }
        if (now >= expires && !quote.isEmpty()) {
            quote.clear();
            revision++;
        }
        if (structure == null || structure.materials.isEmpty()
            || now < nextRequest
            || now - lastAsked < ProjectorServer.QUOTE_COOLDOWN_TICKS) return;
        if (onSite()) {
            ProjectorCheck.Materials counts = ProjectorClient.CHECK.materials;
            if (counts.missing == 0 && counts.blocked == 0) return;
        }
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
