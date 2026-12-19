package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.Arrays;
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
import com.science.gtnl.common.projector.ProjectorQuote;
import com.science.gtnl.common.projector.ProjectorSite;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.Material;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;

@SideOnly(Side.CLIENT)
public class ProjectorMaterialTab {

    private static final String LANG = ProjectorGui.LANG;
    private static final int QUOTE_TICKS = 40;

    private final ProjectorGui gui;
    private final Int2IntOpenHashMap siteNeeded = new Int2IntOpenHashMap();
    private Int2IntOpenHashMap have = new Int2IntOpenHashMap();
    private int siteRevision = -1, sitePlaced, siteMissing, siteBlocked;
    private boolean missingOnly;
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
                new IconRowList(this::rows).scrollLabels(true)
                    .widthRel(1f)
                    .expanded());
    }

    public void refreshInventory(EntityPlayer player) {
        have = ProjectorClient.inventory(player);
    }

    public void tick(int ticks) {
        if (ticks % QUOTE_TICKS == 1) requestQuote();
    }

    private void requestQuote() {
        ProjectorStructure structure = gui.structure();
        if (structure == null || structure.materials.isEmpty()) return;
        boolean onSite = countSite(structure);
        int size = Math.min(structure.materials.size(), ProjectorQuote.MAX_KINDS);
        int[] items = new int[size], damages = new int[size], counts = new int[size];
        for (int i = 0; i < size; i++) {
            Material material = structure.materials.get(i);
            ItemStack stack = material.stack();
            items[i] = Item.getIdFromItem(stack.getItem());
            damages[i] = stack.getItemDamage();
            counts[i] = (int) Math.min(Integer.MAX_VALUE, needed(material, onSite));
        }
        ScienceNotLeisure.network.sendToServer(new ProjectorQuotePacket(gui.location(), items, damages, counts));
    }

    private boolean canCraft() {
        ProjectorStructure structure = gui.structure();
        if (structure == null || structure.materials.isEmpty() || !gui.hasNetwork()) return false;
        return GuiScreen.isShiftKeyDown() || hasMissing(structure);
    }

    private boolean hasMissing(ProjectorStructure structure) {
        boolean onSite = countSite(structure);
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
        if (!gui.hasNetwork()) {
            tooltip.addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "materials_craft_no_ae"));
            return;
        }
        ProjectorStructure structure = gui.structure();
        if (structure == null || structure.materials.isEmpty()) {
            tooltip.addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_empty"));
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
        ProjectorStructure structure = gui.structure();
        if (structure == null || structure.materials.isEmpty() || !gui.hasNetwork()) return;
        boolean full = GuiScreen.isShiftKeyDown();
        boolean onSite = !full && countSite(structure);
        int size = Math.min(structure.materials.size(), ProjectorQuote.MAX_KINDS);
        int[] items = new int[size], damages = new int[size], counts = new int[size];
        int written = 0;
        for (int i = 0; i < size; i++) {
            Material material = structure.materials.get(i);
            long count = full ? (long) material.count() * gui.working.copies() : needed(material, onSite);
            if (count <= 0) continue;
            ItemStack stack = material.stack();
            items[written] = Item.getIdFromItem(stack.getItem());
            damages[written] = stack.getItemDamage();
            counts[written] = (int) Math.min(Integer.MAX_VALUE, count);
            written++;
        }
        if (written == 0) return;
        if (written < size) {
            items = Arrays.copyOf(items, written);
            damages = Arrays.copyOf(damages, written);
            counts = Arrays.copyOf(counts, written);
        }
        ScienceNotLeisure.network.sendToServer(new ProjectorCraftPacket(gui.location(), full, items, damages, counts));
        gui.info(full ? "materials_craft_all_sent" : "materials_craft_missing_sent");
    }

    private long needed(Material material, boolean onSite) {
        return onSite ? siteNeeded.get(Choice.idOf(material.stack())) : (long) material.count() * gui.working.copies();
    }

    // The server's answer counts everything the build can take, such as a linked AE terminal; until it arrives the
    // player's own inventory stands in.
    private long available(int kind) {
        int quoted = ProjectorClient.quoted(kind);
        return quoted >= 0 ? quoted : have.get(kind);
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        ProjectorStructure structure = gui.structure();
        if (structure == null) return rows;
        boolean onSite = countSite(structure);
        rows.add(
            Row.header(
                onSite
                    ? StatCollector.translateToLocalFormatted(
                        LANG + "materials_site",
                        structure.materials.size(),
                        sitePlaced,
                        sitePlaced + siteMissing + siteBlocked,
                        siteBlocked)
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
        return rows;
    }

    // Once the edited plan is the one placed in the world, rows count only what is still to be placed there.
    private boolean countSite(ProjectorStructure structure) {
        ProjectorCheck check = ProjectorClient.CHECK;
        if (!check.isActive() || check.structure != structure
            || !check.scanned
            || check.copies() != gui.working.copies()
            || !gui.working.isPlaced()) return false;
        if (check.revision == siteRevision) return true;
        siteRevision = check.revision;
        siteNeeded.clear();
        sitePlaced = siteMissing = siteBlocked = 0;
        for (int index = 0; index < check.status.length; index++) {
            if (!check.site.isBlock(index) || check.site.isShadowed(index)) continue;
            ItemStack item = structure.items[check.site.local(index)];
            if (item == null) continue;
            int status = check.status[index];
            if (status == ProjectorSite.CORRECT) {
                sitePlaced++;
                continue;
            }
            if (status == ProjectorSite.WRONG) siteBlocked++;
            else siteMissing++;
            siteNeeded.addTo(Choice.idOf(item), 1);
        }
        return true;
    }
}
