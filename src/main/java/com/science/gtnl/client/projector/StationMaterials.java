package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.tr;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2ListRowPainter;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.gtnllib.gui.widget.ListRow;
import com.science.gtnl.client.projector.StationPages.Tab;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;

@SideOnly(Side.CLIENT)
public class StationMaterials {

    private static final int WIDTH = StationPages.REPORT_WIDTH, TOP = 36, ITEM_HEIGHT = 18, TASK_HEIGHT = 30;
    private static final int LIST = WIDTH, WELL = LIST - AE2Theme.SMALL_SCROLLER_WIDTH - 4;
    private static final int END = WELL - 4, COLUMN = 64, COUNT = END - COLUMN * 2, OWNER = COUNT - 81;
    private static final String LANG = "materials.";

    private final long[] tasks;
    private final Int2ObjectLinkedOpenHashMap<Material> index = new Int2ObjectLinkedOpenHashMap<>();
    private List<NBTTagCompound> orders;
    private ListWidget<IWidget, ?> current;
    private StationView seen;
    private int selected, usageScroll;
    private boolean partial;

    private StationMaterials(List<NBTTagCompound> orders) {
        tasks = orders.stream()
            .mapToLong(row -> row.getLong("Task"))
            .toArray();
        collect(orders);
    }

    public static void open(StationWindow window, List<NBTTagCompound> orders) {
        open(window, orders, null);
    }

    static void open(StationWindow window, List<NBTTagCompound> orders, Supplier<StationView> source) {
        StationMaterials report = new StationMaterials(orders);
        window.open(report.height(), pages -> {
            report.layout(pages);
            if (source != null) pages.onRefresh(() -> report.refresh(pages, source.get()));
        });
    }

    // Keep the original selection even if the main window switches tabs or changes its filter.
    private void refresh(StationPages pages, StationView view) {
        if (seen == view) return;
        seen = view;
        List<NBTTagCompound> next = new ArrayList<>(tasks.length);
        for (long task : tasks) {
            NBTTagCompound row = view.order(task);
            if (row != null) next.add(row);
        }
        if (sameMaterials(next)) return;
        boolean usage = pages.current() == Tab.USAGE;
        if (current != null) {
            int scroll = current.getScrollData()
                .getScroll();
            if (usage) usageScroll = scroll;
            else pages.rememberScroll(scroll);
        }
        collect(next);
        pages.resizeReport(height());
        layout(pages);
        if (usage && index.containsKey(selected)) usage(pages, index.get(selected));
    }

    private boolean sameMaterials(List<NBTTagCompound> next) {
        if (next.size() != orders.size()) return false;
        for (int i = 0; i < next.size(); i++) {
            NBTTagCompound old = orders.get(i), row = next.get(i);
            if (old.getLong("Task") != row.getLong("Task")
                || old.getBoolean("ItemsTruncated") != row.getBoolean("ItemsTruncated")
                || !Objects.equals(old.getTag("Items"), row.getTag("Items"))) return false;
        }
        return true;
    }

    private int rows() {
        return Math.max(1, Math.min(7, index.size()));
    }

    private int height() {
        return TOP + Math.max(rows() * ITEM_HEIGHT, Math.min(4, orders.size()) * TASK_HEIGHT) + (partial ? 30 : 17);
    }

    private void collect(List<NBTTagCompound> orders) {
        this.orders = orders;
        index.clear();
        partial = false;
        for (NBTTagCompound order : orders) {
            partial |= order.getBoolean("ItemsTruncated");
            NBTTagList items = order.getTagList("Items", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < items.tagCount(); i++) {
                NBTTagCompound item = items.getCompoundTagAt(i);
                ItemStack stack = ItemStack.loadItemStackFromNBT(item.getCompoundTag("Stack"));
                if (stack == null) {
                    partial = true;
                    continue;
                }
                // Match the server's item and metadata identity when grouping reservations.
                index.computeIfAbsent(Choice.idOf(stack), key -> new Material(stack))
                    .add(order, item.getInteger("Count"), item.getInteger("Held"));
            }
        }
    }

    private void layout(StationPages pages) {
        List<Material> materials = new ArrayList<>(index.values());
        materials.sort(
            Comparator.comparingLong((Material m) -> m.count)
                .reversed());
        int rows = rows();
        pages.open(Tab.MATERIALS, panel -> {
            if (orders.size() == 1) {
                NBTTagCompound order = orders.get(0);
                panel.child(
                    StationView.machine(order, 128)
                        .pos(0, 6));
                panel.child(text(tr(LANG + "single", StationView.number(order)), 134, 9, WIDTH - 156, true));
            } else panel.child(text(tr(LANG + "all", orders.size()), 0, 9, WIDTH - 36, false));
            ListWidget<IWidget, ?> list = table(panel, rows, ITEM_HEIGHT, pages.scroll());
            current = list;
            long count = 0, held = 0;
            String hint = tr(LANG + "hint");
            for (Material material : materials) {
                count += material.count;
                held += material.held;
                ListRow row = new AmountRow(material.count, material.held, null);
                row.child(
                    StationWidgets.item(material.stack, COUNT - 8)
                        .pos(4, 1));
                row.addTooltipLine(hint)
                    .onClick(button -> {
                        if (button != 0) return false;
                        pages.rememberScroll(
                            list.getScrollData()
                                .getScroll());
                        selected = Choice.idOf(material.stack);
                        usageScroll = 0;
                        usage(pages, material);
                        return true;
                    });
                list.child(row);
            }
            if (materials.isEmpty()) list.child(new ListRow(() -> tr(LANG + "empty")).size(WELL, ITEM_HEIGHT));
            String types = materials.isEmpty() ? "" : tr(LANG + "types", materials.size());
            footer(panel, rows, ITEM_HEIGHT, types, count, held, partial);
        });
    }

    private void usage(StationPages pages, Material material) {
        int rows = Math.min(4, material.uses.size());
        pages.open(Tab.USAGE, panel -> {
            panel.child(
                StationWidgets.item(material.stack, WIDTH - 36)
                    .pos(0, 6));
            ListWidget<IWidget, ?> list = table(panel, rows, TASK_HEIGHT, usageScroll);
            current = list;
            for (Usage use : material.uses) {
                ListRow row = new AmountRow(use.count, use.held, StationView.number(use.order));
                row.child(
                    StationView.machine(use.order, OWNER - 8)
                        .pos(4, 1));
                row.child(
                    StationView.player(use.order, COUNT - OWNER - 4)
                        .pos(OWNER, 1));
                list.child(row);
            }
            String hint = tr(LANG + "usage", material.uses.size());
            footer(panel, rows, TASK_HEIGHT, hint, material.count, material.held, partial);
        });
    }

    private static ListWidget<IWidget, ?> table(ParentWidget<?> panel, int rows, int rowHeight, int scroll) {
        boolean tasks = rowHeight == TASK_HEIGHT;
        panel.child(text(tr(LANG + (tasks ? "task" : "item")), 4, 26, OWNER - 8, false));
        if (tasks) panel.child(text(tr(LANG + "owner"), OWNER, 26, COUNT - OWNER, false));
        panel.child(text(tr(LANG + "count"), COUNT, 26, COLUMN, true));
        panel.child(text(tr(LANG + "held"), COUNT + COLUMN, 26, COLUMN, true));
        int height = rows * rowHeight;
        ListWidget<IWidget, ?> list = new GTNLListWidget<>(scroll)
            .scrollDirection(new HandleScrollData(true).rows(rowHeight))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .pos(0, 1)
            .size(LIST, height);
        panel.child(
            new ParentWidget<>().pos(0, TOP)
                .size(LIST, height + 2)
                .background(AE2PanelPainter.well(panel, WELL))
                .disableHoverThemeBackground(true)
                .child(list));
        return list;
    }

    private static void footer(ParentWidget<?> panel, int rows, int rowHeight, String hint, long count, long held,
        boolean partial) {
        int top = TOP + rows * rowHeight + 3;
        panel.child(text(hint, 0, top, COUNT - 4, false));
        panel.child(text(amount(count), COUNT, top, COLUMN, true));
        panel.child(text(amount(held), COUNT + COLUMN, top, COLUMN, true));
        if (partial) panel.child(text(tr(LANG + "partial"), 0, top + 13, LIST, false));
    }

    private static Widget<?> text(String value, int x, int y, int width, boolean right) {
        String shown = ProjectorWidgets.trim(value, width);
        Widget<?> label = IKey.str(shown)
            .asWidget()
            .textAlign(right ? Alignment.CenterRight : Alignment.CenterLeft)
            .pos(x, y)
            .size(width, 10);
        if (shown.length() < value.length()) label.addTooltipLine(value);
        return label;
    }

    private static String amount(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private record Usage(NBTTagCompound order, long count, int held) {}

    private static class Material {

        private final ItemStack stack;
        private final List<Usage> uses = new ArrayList<>();
        private long count, held;

        private Material(ItemStack stack) {
            this.stack = stack;
        }

        private void add(NBTTagCompound order, int requested, int reserved) {
            count += requested;
            // Held is the whole order's reserve for this item, even if multiple targets request it.
            if (!uses.isEmpty() && uses.get(uses.size() - 1).order == order) {
                Usage last = uses.remove(uses.size() - 1);
                uses.add(new Usage(order, last.count + requested, reserved));
            } else {
                uses.add(new Usage(order, requested, reserved));
                held += reserved;
            }
        }
    }

    private static class AmountRow extends ListRow {

        private final String count, held, task;

        private AmountRow(long count, long held, String task) {
            super(() -> "");
            this.count = amount(count);
            this.held = amount(held);
            this.task = task;
            size(WELL, task == null ? ITEM_HEIGHT : TASK_HEIGHT);
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            super.draw(context, widgetTheme);
            AE2Look look = AE2Look.of(this);
            int top = AE2ListRowPainter.textTop(getArea().height);
            if (task != null) AE2Draw.text(task, 4, 18, look.listDetail(), look.listShadow());
            drawAmount(count, END - COLUMN, top, look);
            drawAmount(held, END, top, look);
        }

        private static void drawAmount(String text, int end, int top, AE2Look look) {
            int x = end - Minecraft.getMinecraft().fontRenderer.getStringWidth(text);
            AE2Draw.text(text, x, top, look.listText(), look.listShadow());
        }
    }
}
