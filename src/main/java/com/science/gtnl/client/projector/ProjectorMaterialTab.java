package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorCraftPacket;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.Material;

import codechicken.nei.BookmarkPanel;
import codechicken.nei.ItemPanels;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorMaterialTab {

    private static final String LANG = ProjectorGui.LANG;
    private static final int QUOTE_TICKS = 40;

    private final ProjectorGui gui;
    private final ProjectorStock stock = new ProjectorStock(QUOTE_TICKS);
    private int countedRevision = -1;
    private List<Row> cachedRows;
    private int rowFocus;
    private boolean rowFilter;
    private boolean missingOnly;
    private final List<ItemStack> lacking = new ArrayList<>();
    private long missingItems;
    public int focusKind = -1;

    public ProjectorMaterialTab(ProjectorGui gui) {
        this.gui = gui;
    }

    public Widget<?> build() {
        AE2Button craftButton = new AE2Button(this::craftLabel, this::requestCraft).available(this::canCraft)
            .tooltipAutoUpdate(true)
            .tooltipBuilder(this::craftTooltip)
            .expanded()
            .height(ProjectorWidgets.BUTTON);
        IconButton bookmark = new IconButton(() -> AE2Icon.COPY, this::bookmark).available(this::lacksMaterials);
        bookmark.addTooltipLine(StatCollector.translateToLocal(LANG + "bookmark"))
            .size(ProjectorWidgets.BUTTON, ProjectorWidgets.BUTTON);
        return ProjectorWidgets.column()
            .sizeRel(1f)
            .childPadding(4)
            .child(
                Flow.row()
                    .widthRel(1f)
                    .height(ProjectorWidgets.BUTTON)
                    .childPadding(2)
                    .child(craftButton)
                    .child(bookmark))
            .child(
                new IconRowList(this::rows).reuseRows()
                    .smoothScroll()
                    .scrollLabels(true)
                    .widthRel(1f)
                    .expanded());
    }

    public void refreshInventory(EntityPlayer player) {
        stock.carry(player, gui.location());
    }

    public void tick() {
        ProjectorStructure structure = gui.finishedStructure();
        count(structure);
        stock.ask(gui.location());
    }

    public void quoted(int id, int[] kinds, int[] available, long charge) {
        stock.quoted(id, kinds, available, charge);
    }

    private void count(ProjectorStructure structure) {
        stock.follow(gui.working, structure);
        if (countedRevision == stock.revision()) return;
        countedRevision = stock.revision();
        cachedRows = null;
        lacking.clear();
        missingItems = 0;
        if (structure == null) return;
        for (Material material : structure.materials) {
            long shortfall = stock.shortfall(material);
            if (shortfall <= 0) continue;
            ItemStack stack = material.stack()
                .copy();
            stack.stackSize = (int) Math.min(Integer.MAX_VALUE, shortfall);
            lacking.add(stack);
            missingItems += shortfall;
        }
    }

    private boolean lacksMaterials() {
        count(gui.finishedStructure());
        return !lacking.isEmpty();
    }

    private boolean isPlaced() {
        ProjectorPlan known = ProjectorClient.plan;
        return gui.location() == ProjectorClient.activeSlot() && known != null
            && known.machine == gui.working.machine
            && gui.working.isPlaced();
    }

    private boolean canCraft() {
        ProjectorStructure structure = gui.finishedStructure();
        if (structure == null || structure.materials.isEmpty() || !stock.hasNetwork() || !isPlaced()) return false;
        if (craftBlocked() != null) return false;
        // The server can see more of the site than the client's render distance permits.
        return GuiScreen.isShiftKeyDown() || lacksMaterials() || hasUnloadedMaterials();
    }

    private boolean hasUnloadedMaterials() {
        return stock.onSite() && ProjectorClient.CHECK.materials.unloaded > 0;
    }

    private String craftBlocked() {
        String task = ProjectorBuildRequest.taskStatus();
        return task != null ? task : ProjectorBuildRequest.structureBlocked(gui.working, false);
    }

    private void bookmark() {
        if (lacksMaterials() && ItemPanels.bookmarkPanel
            .addGroup(new ArrayList<>(lacking), BookmarkPanel.BookmarkViewMode.TODO_LIST, false))
            gui.info("bookmarked");
    }

    private String craftLabel() {
        return StatCollector
            .translateToLocal(LANG + (GuiScreen.isShiftKeyDown() ? "materials_craft_all" : "materials_craft_missing"));
    }

    private void craftTooltip(RichTooltip tooltip) {
        String task = ProjectorBuildRequest.taskStatus();
        if (task != null) {
            tooltip.addLine(StatCollector.translateToLocal(ProjectorHud.LANG + "blocked." + task));
            return;
        }
        if (!stock.hasNetwork()) {
            tooltip.addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "materials_craft_no_ae"));
            return;
        }
        ProjectorStructure structure = gui.finishedStructure();
        if (structure == null || structure.materials.isEmpty()) {
            tooltip.addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_empty"));
            return;
        }
        if (!isPlaced()) {
            tooltip
                .addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "materials_craft_not_placed"));
            return;
        }
        String reason = craftBlocked();
        if (reason != null) {
            tooltip.addLine(
                EnumChatFormatting.RED + StatCollector.translateToLocal(ProjectorHud.LANG + "blocked." + reason));
            return;
        }
        if (GuiScreen.isShiftKeyDown()) {
            tooltip.addLine(StatCollector.translateToLocal(LANG + "materials_craft_all_hint"));
            tooltip.addLine(
                EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "materials_craft_release_shift"));
        } else {
            if (lacksMaterials() || hasUnloadedMaterials()) {
                tooltip.addLine(StatCollector.translateToLocal(LANG + "materials_craft_missing_hint"));
                if (hasUnloadedMaterials()) tooltip
                    .addLine(EnumChatFormatting.YELLOW + StatCollector.translateToLocal(LANG + "materials_unloaded"));
            } else tooltip.addLine(
                EnumChatFormatting.GREEN + StatCollector.translateToLocal(LANG + "materials_craft_none_missing"));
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

    private List<Row> rows() {
        ProjectorStructure structure = gui.finishedStructure();
        if (structure == null) return List.of();
        count(structure);
        if (cachedRows != null && rowFocus == focusKind && rowFilter == missingOnly) return cachedRows;
        rowFocus = focusKind;
        rowFilter = missingOnly;
        ProjectorCheck.Materials counts = ProjectorClient.CHECK.materials;
        List<Row> rows = new ArrayList<>(structure.materials.size() + 3);
        rows.add(
            Row.header(
                stock.onSite()
                    ? StatCollector.translateToLocalFormatted(
                        LANG + (counts.blocked > 0 ? "materials_site" : "materials_placed"),
                        structure.materials.size(),
                        counts.placed,
                        counts.placed + counts.missing + counts.blocked + counts.unloaded,
                        counts.blocked)
                    : StatCollector.translateToLocalFormatted(
                        LANG + "materials_total",
                        structure.materials.size(),
                        (long) structure.size * gui.working.copies())));
        if (hasUnloadedMaterials()) rows.add(
            Row.header(
                StatCollector.translateToLocalFormatted(ProjectorClient.LANG + "locked.unloaded", counts.unloaded))
                .withTooltip(StatCollector.translateToLocal(LANG + "materials_unloaded")));
        rows.add(
            Row.checkbox(
                StatCollector.translateToLocalFormatted(LANG + "materials_shortfall", lacking.size(), missingItems),
                missingOnly,
                () -> missingOnly = !missingOnly)
                .withTooltip(StatCollector.translateToLocal(LANG + "materials_missing_only")));
        for (Material material : structure.materials) {
            ItemStack stack = material.stack();
            int kind = Choice.idOf(stack);
            long needed = stock.needed(material);
            long owned = stock.available(kind);
            if (missingOnly && owned >= needed) continue;
            rows.add(
                Row.item(
                    stack,
                    stack.getDisplayName(),
                    Math.min(owned, needed) + "/" + needed,
                    kind == focusKind,
                    () -> gui.focusMaterial(kind))
                    .withTooltip(
                        StatCollector.translateToLocalFormatted(
                            LANG + "materials_details",
                            needed,
                            owned,
                            stock.shortfall(material)))
                    .withDetailColor(owned >= needed ? IconRowList.GOOD : IconRowList.BAD));
        }
        cachedRows = rows;
        return rows;
    }
}
