package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.widget.Widget;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorCraftPacket;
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

@SideOnly(Side.CLIENT)
public class ProjectorMaterialTab {

    private static final String LANG = ProjectorGui.LANG;
    private static final int QUOTE_TICKS = 40, EXPIRES = 100;
    private static int sequence;

    private final ProjectorGui gui;
    private final Int2IntOpenHashMap quote = new Int2IntOpenHashMap();
    private ProjectorStructure quotedStructure;
    private ProjectorSite quotedSite;
    private int quotedCopies, request, nextPage, nextRequest, expires, lastRequest = -QUOTE_TICKS;
    private List<Row> cachedRows;
    private int rowFocus;
    private boolean rowFilter;
    private Int2IntOpenHashMap have = new Int2IntOpenHashMap();
    private int siteRevision = -1;
    private boolean missingOnly, carriesTerminal;
    public int focusKind = -1;

    public ProjectorMaterialTab(ProjectorGui gui) {
        this.gui = gui;
    }

    public Widget<?> build() {
        AE2Button craftButton = new AE2Button(this::craftLabel, this::requestCraft).available(this::canCraft)
            .tooltipAutoUpdate(true)
            .tooltipBuilder(this::craftTooltip)
            .widthRel(1f)
            .height(ProjectorWidgets.BUTTON);
        return ProjectorWidgets.column()
            .sizeRel(1f)
            .childPadding(4)
            .child(craftButton)
            .child(
                new IconRowList(this::rows).reuseRows()
                    .smoothScroll()
                    .scrollLabels(true)
                    .widthRel(1f)
                    .expanded());
    }

    public void refreshInventory(EntityPlayer player) {
        Int2IntOpenHashMap inventory = ProjectorClient.inventory(player);
        if (!have.equals(inventory)) {
            have = inventory;
            cachedRows = null;
        }
        carriesTerminal = WirelessCardInventory.carried(player)
            .stream()
            .anyMatch(ProjectorNetwork::isTerminal);
    }

    public void tick(int ticks) {
        ProjectorStructure structure = gui.structure();
        updateContext(structure);
        if (ticks >= expires && !quote.isEmpty()) {
            quote.clear();
            cachedRows = null;
        }
        if (structure == null || structure.materials.isEmpty()
            || ticks < nextRequest
            || ticks - lastRequest < ProjectorServer.QUOTE_COOLDOWN_TICKS) return;
        lastRequest = ticks;
        nextRequest = ticks + QUOTE_TICKS;
        if (request == 0) request = ++sequence;
        int size = Math.min(structure.materials.size() - nextPage, ProjectorQuote.MAX_KINDS);
        int[] items = new int[size], damages = new int[size], counts = new int[size];
        for (int i = 0; i < size; i++) {
            Material material = structure.materials.get(nextPage + i);
            ItemStack stack = material.stack();
            items[i] = Item.getIdFromItem(stack.getItem());
            damages[i] = stack.getItemDamage();
            counts[i] = (int) Math.min(Integer.MAX_VALUE, (long) material.count() * quotedCopies);
        }
        ScienceNotLeisure.network
            .sendToServer(new ProjectorQuotePacket(request, gui.location(), items, damages, counts));
    }

    public void quoted(int id, int[] kinds, int[] available) {
        updateContext(gui.structure());
        if (request == 0 || id != request || quotedStructure == null) return;
        request = 0;
        for (int i = 0; i < kinds.length; i++) {
            if (kinds[i] < 0) continue;
            if (quote.getOrDefault(kinds[i], -1) != available[i]) cachedRows = null;
            quote.put(kinds[i], available[i]);
        }
        nextPage += kinds.length;
        if (nextPage >= quotedStructure.materials.size()) nextPage = 0;
        else nextRequest = lastRequest + ProjectorServer.QUOTE_COOLDOWN_TICKS;
        expires = lastRequest + EXPIRES + nextPage / ProjectorQuote.MAX_KINDS * QUOTE_TICKS;
    }

    private boolean updateContext(ProjectorStructure structure) {
        ProjectorCheck check = ProjectorClient.CHECK;
        ProjectorSite site = check.scanned && check.structure == structure && check.covers(gui.working) ? check.site
            : null;
        int copies = gui.working.copies();
        if (quotedStructure != structure || quotedSite != site || quotedCopies != copies) {
            quotedStructure = structure;
            quotedSite = site;
            quotedCopies = copies;
            quote.clear();
            request = nextPage = nextRequest = 0;
            cachedRows = null;
        }
        if (site != null && siteRevision != check.revision) {
            siteRevision = check.revision;
            cachedRows = null;
        }
        return site != null;
    }

    private boolean hasNetwork() {
        return carriesTerminal || gui.hasNetwork();
    }

    private boolean isPlaced() {
        ProjectorPlan known = ProjectorClient.plan;
        return gui.location() == ProjectorClient.activeSlot() && known != null
            && known.machine == gui.working.machine
            && gui.working.isPlaced();
    }

    private boolean canCraft() {
        ProjectorStructure structure = gui.structure();
        if (structure == null || structure.materials.isEmpty() || !hasNetwork() || !isPlaced()) return false;
        return GuiScreen.isShiftKeyDown() || hasMissing(structure);
    }

    private boolean hasMissing(ProjectorStructure structure) {
        boolean onSite = updateContext(structure);
        for (Material material : structure.materials) {
            long needed = needed(material, onSite);
            if (needed > available(Choice.idOf(material.stack()))) return true;
        }
        return false;
    }

    private String craftLabel() {
        return StatCollector
            .translateToLocal(LANG + (GuiScreen.isShiftKeyDown() ? "materials_craft_all" : "materials_craft_missing"));
    }

    private void craftTooltip(RichTooltip tooltip) {
        if (!hasNetwork()) {
            tooltip.addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "materials_craft_no_ae"));
            return;
        }
        ProjectorStructure structure = gui.structure();
        if (structure == null || structure.materials.isEmpty()) {
            tooltip.addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_empty"));
            return;
        }
        if (!isPlaced()) {
            tooltip
                .addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "materials_craft_not_placed"));
            return;
        }
        if (GuiScreen.isShiftKeyDown()) {
            tooltip.addLine(StatCollector.translateToLocal(LANG + "materials_craft_all_hint"));
            tooltip.addLine(
                EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_release_shift"));
        } else if (!hasMissing(structure)) {
            tooltip.addLine(
                EnumChatFormatting.GREEN + StatCollector.translateToLocal(LANG + "materials_craft_none_missing"));
            tooltip
                .addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_shift_hint"));
        } else {
            tooltip.addLine(StatCollector.translateToLocal(LANG + "materials_craft_missing_hint"));
            tooltip
                .addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_shift_hint"));
        }
    }

    private void requestCraft() {
        if (!canCraft()) return;
        boolean full = GuiScreen.isShiftKeyDown();
        if (!gui.sendEdits()) return;
        ScienceNotLeisure.network.sendToServer(new ProjectorCraftPacket(gui.location(), full));
        gui.info(full ? "materials_craft_all_sent" : "materials_craft_missing_sent");
    }

    private long needed(Material material, boolean onSite) {
        return onSite ? ProjectorClient.CHECK.materials.needed(Choice.idOf(material.stack()))
            : (long) material.count() * gui.working.copies();
    }

    private long available(int kind) {
        return quote.getOrDefault(kind, have.get(kind));
    }

    private List<Row> rows() {
        ProjectorStructure structure = gui.structure();
        boolean onSite = updateContext(structure);
        if (structure == null) return List.of();
        if (cachedRows != null && rowFocus == focusKind && rowFilter == missingOnly) return cachedRows;
        rowFocus = focusKind;
        rowFilter = missingOnly;
        ProjectorCheck.Materials counts = ProjectorClient.CHECK.materials;
        List<Row> rows = new ArrayList<>(structure.materials.size() + 2);
        rows.add(
            Row.header(
                onSite
                    ? StatCollector.translateToLocalFormatted(
                        LANG + "materials_site",
                        structure.materials.size(),
                        counts.placed,
                        counts.placed + counts.missing + counts.blocked,
                        counts.blocked)
                    : StatCollector.translateToLocalFormatted(
                        LANG + "materials_total",
                        structure.materials.size(),
                        (long) structure.size * gui.working.copies())));
        rows.add(
            Row.checkbox(
                StatCollector.translateToLocal(LANG + "materials_missing_only"),
                missingOnly,
                () -> missingOnly = !missingOnly));
        for (Material material : structure.materials) {
            ItemStack stack = material.stack();
            int kind = Choice.idOf(stack);
            long needed = needed(material, onSite);
            long owned = available(kind);
            if (missingOnly && owned >= needed) continue;
            rows.add(
                Row.item(
                    stack,
                    stack.getDisplayName(),
                    Math.min(owned, needed) + "/" + needed,
                    kind == focusKind,
                    () -> gui.focusMaterial(kind))
                    .withDetailColor(owned >= needed ? IconRowList.GOOD : IconRowList.BAD));
        }
        cachedRows = rows;
        return rows;
    }
}
