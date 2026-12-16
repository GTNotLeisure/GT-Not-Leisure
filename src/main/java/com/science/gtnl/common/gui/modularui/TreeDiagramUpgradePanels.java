package com.science.gtnl.common.gui.modularui;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.utils.Alignment.CrossAxis;
import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.scroll.ScrollArea;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.slot.ItemSlot;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.cleanroommc.modularui.widgets.slot.SlotGroup;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.science.gtnl.common.circuit.CircuitCatalog;
import com.science.gtnl.common.circuit.CircuitFamily;
import com.science.gtnl.common.gui.GTNLMui2Textures;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard.Net;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard.Palette;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard.Trace;
import com.science.gtnl.common.machine.multiblock.wireless.TreeDiagram;

import codechicken.nei.recipe.GuiCraftingRecipe;
import codechicken.nei.recipe.GuiUsageRecipe;
import gregtech.api.enums.GTValues;
import gregtech.common.gui.modularui.synchandler.NBTTagSyncHandler;
import gregtech.common.modularui2.widget.SlotLikeButtonWidget;

public class TreeDiagramUpgradePanels extends GTNLControllerUpgradePanels {

    private static final String PAID_KEY = "treeDiagramFamilyPayments";
    public static final int WIDTH = 298;
    public static final int HEIGHT = 196;
    public static final int ROWS = 6;
    public static final int ROW_HEIGHT = 24;
    public static final int LIST_X = 8, LIST_Y = 38, LIST_WIDTH = 199, LIST_HEIGHT = 150;
    public static final int INPUT_X = 218, INPUT_Y = 38;

    private static final Trace UNLOCK_TOP = new Trace(9, 17, 60, 17, 63, 14, 100, 14);
    private static final Trace CU_LEFT = new Trace(4, 40, 4, 120, 6, 122, 6, 186);
    private static final Trace NANITE_GUTTER = new Trace(212, 40, 212, 100, 214, 102, 214, 110);
    private static final Trace FLUID_RIGHT = new Trace(294, 40, 294, 150);
    private static final Trace SUBMIT_FLOW = new Trace(217, 120, 212, 120, 208, 116, 207, 116);
    private static final Trace NANITE_CORNER = new Trace(294, 168, 268, 168, 262, 162, 238, 162);
    private static final Trace CU_CORNER = new Trace(294, 174, 254, 174, 248, 180, 228, 180);
    private static final Trace FLUID_CORNER = new Trace(294, 186, 278, 186);

    private final TreeDiagram machine;
    private final Map<String, IPanelHandler> panels;

    public TreeDiagramUpgradePanels(TreeDiagram machine, Map<String, IPanelHandler> panels) {
        super(machine, machine, panels);
        this.machine = machine;
        this.panels = panels;
    }

    @Override
    public void registerPanels(ModularPanel parent, PanelSyncManager sync) {
        panels.put(
            UPGRADE_CURRENT_PANEL_KEY,
            sync.syncedPanel(
                UPGRADE_CURRENT_PANEL_KEY,
                true,
                (panelSync, handler) -> createUpgradePanel(parent, sync, panelSync, true, 0)));
    }

    @Override
    public void registerSyncValues(PanelSyncManager sync) {
        sync.syncValue(PAID_KEY, new NBTTagSyncHandler(machine::getUnlockDisplayData, ignored -> {}));
    }

    @Override
    public IWidget createUpgradeButton(PanelSyncManager sync) {
        return new ButtonWidget<>().size(18)
            .overlay(GTNLMui2Textures.OVERLAY_BUTTON_ARROW_GREEN_UP)
            .onMousePressed(button -> {
                panels.get(UPGRADE_CURRENT_PANEL_KEY)
                    .openPanel();
                return true;
            })
            .tooltipBuilder(tooltip -> tooltip.addLine(IKey.lang("gtnl.tree_diagram.gui.unlock")));
    }

    @Override
    protected ModularPanel createUpgradePanel(ModularPanel parent, PanelSyncManager rootSync,
        PanelSyncManager panelSync, boolean currentPanel, int displayPage) {
        NBTTagSyncHandler paid = rootSync.findSyncHandler(PAID_KEY, NBTTagSyncHandler.class);
        FamilyView view = new FamilyView(paid, machine.getUpgradeInputSlotHandler());
        Dialog<?> panel = new Dialog<>(UPGRADE_CURRENT_PANEL_KEY, null);
        panel.relative(parent)
            .size(WIDTH, HEIGHT)
            .background(new UnlockBoard(view));
        panel.setDisablePanelsBelow(false)
            .setCloseOnOutOfBoundsClick(false)
            .setDraggable(true);
        ButtonWidget<?> close = new ButtonWidget<>();
        panel.child(
            close.pos(WIDTH - 15, 4)
                .size(11)
                .background(TreeDiagramBoard.closeBackground())
                .hoverBackground(TreeDiagramBoard.closeBackground())
                .onMousePressed(button -> {
                    close.getPanel()
                        .closeIfOpen();
                    return true;
                }));
        Palette palette = TreeDiagramBoard.palette();
        panel.child(
            new TextFieldWidget().value(view.search)
                .setMaxLength(128)
                .autoUpdateOnChange(true)
                .setTextColor(TreeDiagramTheme.textColor(palette.text()))
                .hintText(tr("gtnl.tree_diagram.gui.search"))
                .hintColor(TreeDiagramTheme.textColor(palette.dim()))
                .onUpdateListener(field -> {
                    Palette current = TreeDiagramBoard.palette();
                    field.setTextColor(TreeDiagramTheme.textColor(current.text()))
                        .hintColor(TreeDiagramTheme.textColor(current.dim()));
                })
                .background(TreeDiagramBoard.fieldBackground())
                .hoverBackground(TreeDiagramBoard.fieldBackground())
                .pos(8, 20)
                .size(128, 14));
        panel.child(filterButton(view, false, 140, 28));
        panel.child(filterButton(view, true, 170, 36));
        panel.child(
            new FamilyList(view).pos(LIST_X + 2, LIST_Y + 2)
                .size(LIST_WIDTH - 4, ROWS * ROW_HEIGHT));
        panelSync.registerSlotGroup(UPGRADE_INPUT_SLOT_GROUP, 4, SlotGroup.STORAGE_SLOT_PRIO - 1);
        for (int slot = 0; slot < 16; slot++) {
            panel
                .child(
                    new ItemSlot()
                        .slot(
                            new ModularSlot(machine.getUpgradeInputSlotHandler(), slot).ignoreMaxStackSize(true)
                                .slotGroup(UPGRADE_INPUT_SLOT_GROUP))
                        .background(IDrawable.EMPTY)
                        .pos(INPUT_X + slot % 4 * 18, INPUT_Y + slot / 4 * 18));
        }
        IDrawable submit = (context, x, y, width, height, theme) -> {
            TreeDiagramBoard board = new TreeDiagramBoard(x, y);
            board.button(0, 0, width, height, Net.UNLOCK, true);
            board.textCenter(tr("gtnl.tree_diagram.gui.submit"), width / 2, (height - 8) / 2, board.palette.text());
            board.flush();
        };
        panel.child(
            new ButtonWidget<>().pos(INPUT_X, 113)
                .size(72, 16)
                .background(submit)
                .hoverBackground(submit)
                .syncHandler(new InteractionSyncHandler().setOnMousePressed(mouse -> {
                    if (machine.getBaseMetaTileEntity() == null || !machine.getBaseMetaTileEntity()
                        .isServerSide()) return;
                    machine.tryConsumeItems();
                    paid.notifyUpdate();
                })));
        return panel;
    }

    private static ButtonWidget<?> filterButton(FamilyView view, boolean lockedOnly, int x, int width) {
        IDrawable look = (context, left, top, w, h, theme) -> {
            TreeDiagramBoard board = new TreeDiagramBoard(left, top);
            boolean selected = view.lockedOnly == lockedOnly;
            board.button(0, 0, w, h, Net.UNLOCK, selected);
            board.textCenter(
                tr(lockedOnly ? "gtnl.tree_diagram.gui.locked_only" : "gtnl.tree_diagram.gui.all_families"),
                w / 2,
                (h - 8) / 2,
                selected ? board.palette.text() : board.palette.muted());
            board.flush();
        };
        return new ButtonWidget<>().pos(x, 20)
            .size(width, 14)
            .background(look)
            .hoverBackground(look)
            .onMousePressed(button -> {
                view.lockedOnly = lockedOnly;
                return true;
            });
    }

    private static String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted(key, args);
    }

    public static String familyName(CircuitFamily family) {
        String key = "gtnl.tree_diagram.family." + family.id();
        if (StatCollector.canTranslate(key)) return StatCollector.translateToLocal(key);
        return family.unlockItem()
            .toStack(1)
            .getDisplayName();
    }

    public static String tierRange(CircuitFamily family) {
        int first = Math.max(
            0,
            family.unlockTier() - family.members()
                .size() + 1);
        return first == family.unlockTier() ? GTValues.VN[first]
            : GTValues.VN[first] + "–" + GTValues.VN[family.unlockTier()];
    }

    public static class FamilyList extends GTNLListWidget<IWidget, FamilyList> {

        private final FamilyView view;
        private final List<CircuitFamily> families = CircuitCatalog.INSTANCE.families();
        private String lastSearch;
        private boolean lastLockedOnly;
        private NBTTagCompound lastPayments;

        private final HandleScrollData scroll = new HandleScrollData(true) {

            @Override
            public int getThickness() {
                return 6;
            }

            @Override
            public int getScrollBarLength(ScrollArea area) {
                int visible = getFullVisibleSize(area);
                return Math.max(getMinLength(), visible * visible / Math.max(1, getScrollSize()));
            }

            @Override
            public void drawTrack(ScrollArea area) {
                if (!isScrollBarActive(area)) return;
                int width = getThickness();
                int left = area.w() - width;
                GuiDraw.drawRect(left, 0, width, area.h(), area.getScrollBarBackgroundColor());
                int height = getScrollBarLength(area);
                GuiDraw.drawRect(
                    left + 1,
                    getScrollBarStart(area, height, false),
                    width - 2,
                    height,
                    TreeDiagramBoard.palette()
                        .wire(Net.GRAY)
                        .bright());
            }
        };

        public FamilyList(FamilyView view) {
            this.view = view;
            scroll.setScrollSpeed(ROW_HEIGHT);
            scrollDirection(scroll);
            crossAxisAlignment(CrossAxis.START);
            for (CircuitFamily family : families) child(createRow(family));
        }

        private IWidget createRow(CircuitFamily family) {
            ItemStack item = family.unlockItem()
                .toStack(1);
            return new ParentWidget<>().fullWidth()
                .height(ROW_HEIGHT)
                .background((context, x, y, width, height, theme) -> drawRow(view, family, x, y, width))
                .child(
                    new SlotLikeButtonWidget(item).pos(2, 3)
                        .size(18)
                        .background(IDrawable.EMPTY)
                        .onMousePressed(button -> {
                            if (button == 0) GuiCraftingRecipe.openRecipeGui("item", item);
                            else if (button == 1) GuiUsageRecipe.openRecipeGui("item", item);
                            else return false;
                            return true;
                        })
                        .tooltipBuilder(tooltip -> {
                            tooltip.addLine(IKey.lang("gtnl.tree_diagram.gui.family_members"));
                            for (ItemId member : family.members()) tooltip.addLine(
                                member.toStack(1)
                                    .getDisplayName());
                        }));
        }

        private static void drawRow(FamilyView view, CircuitFamily family, int x, int y, int width) {
            TreeDiagramBoard board = new TreeDiagramBoard(x, y);
            Palette p = board.palette;
            int right = width - 5;
            int required = family.requiredItems();
            int paid = view.paid(family);
            int pending = paid < required ? Math.min(view.pending(family), required - paid) : 0;
            boolean unlocked = paid >= required;
            String count = unlocked ? tr("gtnl.tree_diagram.gui.unlocked")
                : NumberFormatUtil.formatNumber(paid) + " / " + NumberFormatUtil.formatNumber(required);
            board.slot(2, 3, 18, 0);
            board.textRight(count, right, 3, unlocked ? p.ok() : p.muted());
            int countLeft = right - TreeDiagramBoard.width(count);
            if (pending > 0) {
                String extra = "+" + NumberFormatUtil.formatNumber(pending);
                board.textRight(extra, countLeft - 4, 3, p.ok());
                countLeft -= TreeDiagramBoard.width(extra) + 4;
            }
            String name = familyName(family);
            String tiers = tierRange(family);
            int nameWidth = TreeDiagramBoard.width(name);
            int available = countLeft - 4 - 24;
            if (nameWidth + 4 + TreeDiagramBoard.width(tiers) <= available) {
                board.text(name, 24, 3, p.text());
                board.text(
                    tiers,
                    24 + nameWidth + 4,
                    3,
                    p.wire(Net.CU)
                        .bright());
            } else if (available > 0) {
                board.textFit(name, 24, 3, available, p.text(), false);
            }
            board.litBar(
                24,
                14,
                right - 30,
                paid / (double) required,
                Net.UNLOCK,
                pending / (double) required,
                Net.FLUID);
            for (int dot = 2; dot < width - 1; dot += 3) board.rect(dot, ROW_HEIGHT - 1, 1, 1, p.separator());
            board.flush();
        }

        @Override
        public void onUpdate() {
            super.onUpdate();
            String query = view.search.getStringValue()
                .trim()
                .toLowerCase(Locale.ROOT);
            NBTTagCompound payments = view.paid.getValue();
            boolean filterChanged = !query.equals(lastSearch) || lastLockedOnly != view.lockedOnly;
            if (!filterChanged && (!view.lockedOnly || payments == lastPayments)) return;
            lastSearch = query;
            lastLockedOnly = view.lockedOnly;
            lastPayments = payments;
            for (int i = 0; i < families.size(); i++) {
                CircuitFamily family = families.get(i);
                getChildren().get(i)
                    .setEnabled(
                        (!view.lockedOnly || view.paid(family) < family.requiredItems())
                            && FamilyView.matches(family, query));
            }
            if (filterChanged) {
                scroll.stopInteraction();
                scroll.scrollTo(getScrollArea(), 0);
            }
        }

        @Override
        public void onChildChangeEnabled(IWidget child, boolean enabled) {
            // A filter can change many rows in one update. Lay them out together before drawing.
            scheduleResize();
        }

        @Override
        public boolean layoutWidgets() {
            boolean laidOut = super.layoutWidgets();
            if (laidOut) getScrollData().clamp(getScrollArea());
            return laidOut;
        }

    }

    public static class UnlockBoard implements IDrawable {

        private final FamilyView view;

        public UnlockBoard(FamilyView view) {
            this.view = view;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            TreeDiagramBoard board = new TreeDiagramBoard(x, y);
            Palette p = board.palette;
            float phase = Minecraft.getSystemTime() % 2400 / 2400f;
            board.panel(0, 0, width, height);
            board.text(tr("gtnl.tree_diagram.gui.unlock"), 9, 7, p.text());
            List<CircuitFamily> all = CircuitCatalog.INSTANCE.families();
            int unlocked = 0;
            for (CircuitFamily family : all) if (view.paid(family) >= family.requiredItems()) unlocked++;
            board.runsRight(
                width - 20,
                7,
                tr("gtnl.tree_diagram.gui.unlocked_label") + " ",
                p.muted(),
                unlocked,
                p.wire(Net.UNLOCK)
                    .bright(),
                " / " + all.size(),
                p.muted());
            board.trace(UNLOCK_TOP, Net.UNLOCK, false);
            board.pad(101, 14, Net.UNLOCK, false);
            board.trace(CU_LEFT, Net.CU, false);
            board.trace(NANITE_GUTTER, Net.NANITE, false);
            board.trace(FLUID_RIGHT, Net.FLUID, false);
            board.pad(294, 151, Net.FLUID, false);
            boolean loaded = view.hasInput();
            if (loaded) board.trace(SUBMIT_FLOW, Net.UNLOCK, true, phase + 0.3f);
            else board.trace(SUBMIT_FLOW, Net.UNLOCK, false);
            board.pad(218, 120, Net.UNLOCK, loaded);
            board.trace(NANITE_CORNER, Net.NANITE, false);
            board.pad(237, 162, Net.NANITE, false);
            board.trace(CU_CORNER, Net.CU, false);
            board.pad(227, 180, Net.CU, false);
            board.trace(FLUID_CORNER, Net.FLUID, false);
            board.pad(277, 186, Net.FLUID, false);
            board.screen(LIST_X, LIST_Y, LIST_WIDTH, LIST_HEIGHT);
            board.text(tr("gtnl.tree_diagram.gui.input"), INPUT_X, 23, p.muted());
            board.textRight(tr("gtnl.tree_diagram.gui.input_slots", 16), 290, 23, p.dim());
            for (int slot = 0; slot < 16; slot++) board.slot(INPUT_X + slot % 4 * 18, INPUT_Y + slot / 4 * 18, 18, 0);
            board.flush();
        }
    }

    public static class FamilyView {

        private final NBTTagSyncHandler paid;
        private final ItemStackHandler input;
        public final StringValue search = new StringValue("");
        public boolean lockedOnly;

        public FamilyView(NBTTagSyncHandler paid, ItemStackHandler input) {
            this.paid = paid;
            this.input = input;
        }

        private static boolean matches(CircuitFamily family, String query) {
            if (query.isEmpty() || family.id()
                .contains(query)
                || familyName(family).toLowerCase(Locale.ROOT)
                    .contains(query)
                || tierRange(family).toLowerCase(Locale.ROOT)
                    .contains(query))
                return true;
            for (ItemId member : family.members()) {
                if (member.toStack(1)
                    .getDisplayName()
                    .toLowerCase(Locale.ROOT)
                    .contains(query)) return true;
            }
            return false;
        }

        public int paid(CircuitFamily family) {
            NBTTagCompound payments = paid.getValue();
            return payments == null ? 0
                : Math.max(0, Math.min(family.requiredItems(), payments.getInteger(family.id())));
        }

        public int pending(CircuitFamily family) {
            int total = 0;
            for (int slot = 0; slot < input.getSlots(); slot++) {
                ItemStack stack = input.getStackInSlot(slot);
                if (stack != null && family.equals(CircuitCatalog.INSTANCE.unlockFamily(stack)))
                    total += stack.stackSize;
            }
            return total;
        }

        public boolean hasInput() {
            for (int slot = 0; slot < input.getSlots(); slot++) {
                ItemStack stack = input.getStackInSlot(slot);
                if (stack != null && stack.stackSize > 0) return true;
            }
            return false;
        }
    }
}
