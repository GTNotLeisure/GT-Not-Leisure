package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.label;
import static com.science.gtnl.client.projector.ProjectorStationGui.tr;
import static com.science.gtnl.client.projector.StationPages.REPORT_WIDTH;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.StationTimings;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationTimingTable extends ParentWidget<StationTimingTable> {

    private final ProjectorStationSync sync;
    private final long task;
    private final StationPages report;
    private final Supplier<StationView> source;
    private StationView seen;
    private boolean settled, waiting;
    private ListWidget<IWidget, ?> list;
    private CompletableFuture<NBTTagCompound> request;
    private NBTTagCompound received;
    private int page, count, retry, omitted;

    static void open(StationWindow window, ProjectorStationSync sync, NBTTagCompound row,
        Supplier<StationView> source) {
        window.open(heightFor(row.getInteger("TimedItems")), report -> {
            StationTimingTable table = new StationTimingTable(report, sync, row, source);
            report.open(StationPages.Tab.TIMINGS, panel -> {
                table.layout(row);
                panel.child(table);
            });
        });
    }

    private static int heightFor(int count) {
        return 42 + Math.min(count, 8) * 18 + (count > StationTimings.PAGE_SIZE ? 24 : 0);
    }

    private StationTimingTable(StationPages report, ProjectorStationSync sync, NBTTagCompound row,
        Supplier<StationView> source) {
        this.report = report;
        this.sync = sync;
        this.source = source;
        task = row.getLong("Task");
        settled = row.hasKey("Result");
        count = row.getInteger("TimedItems");
        omitted = row.getInteger("OmittedItems");
    }

    private void layout(NBTTagCompound row) {
        removeAll();
        int height = heightFor(count);
        size(REPORT_WIDTH, height);
        child(
            StationView.machine(row, 154)
                .pos(0, 0));
        child(label(StationView.number(row), 160, 2, 150));
        child(label(tr("materials.item"), 4, 22, 122));
        child(label(tr("log.round"), 130, 22, 34));
        child(label(tr("materials.count"), 168, 22, 54));
        child(label(tr("log.latency"), 226, 22, 90).addTooltipLine(tr("log.latency_hint")));
        int viewport = Math.min(count, 8) * 18;
        list = new GTNLListWidget<>().scrollDirection(new HandleScrollData(true).rows(18))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .size(REPORT_WIDTH, viewport)
            .pos(0, 2);
        child(
            new ParentWidget<>().size(REPORT_WIDTH, viewport + 4)
                .pos(0, 38)
                .background(AE2PanelPainter.well(this, REPORT_WIDTH - 14))
                .disableHoverThemeBackground(true)
                .child(list));
        if (received == null) message("status.waiting");
        else populate(received);
        if (pages() == 1) return;
        int footer = height - 20;
        child(
            IKey.dynamic(() -> omitted == 0 ? "" : tr("log.omitted", omitted))
                .asWidget()
                .size(202, 20)
                .pos(4, footer));
        child(
            new AE2Button(() -> "<", () -> move(-1)).size(24, 20)
                .pos(212, footer)
                .available(() -> page > 0));
        child(
            ProjectorWidgets.mode(() -> (page + 1) + " / " + pages(), this::move)
                .size(64, 20)
                .pos(240, footer));
        child(
            new AE2Button(() -> ">", () -> move(1)).size(24, 20)
                .pos(308, footer)
                .available(() -> page + 1 < pages()));
    }

    private int pages() {
        return (count + StationTimings.PAGE_SIZE - 1) / StationTimings.PAGE_SIZE;
    }

    private void move(int step) {
        page = Math.floorMod(page + step, pages());
        received = null;
        request = null;
        retry = 0;
        list.getScrollData()
            .scrollTo(list.getScrollArea(), 0);
        message("status.waiting");
    }

    private void message(String key) {
        list.removeAll();
        list.child(label(tr(key), 4, 1, REPORT_WIDTH - 22));
        list.scheduleResize();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!settled && seen != source.get()) {
            seen = source.get();
            NBTTagCompound order = seen.order(task);
            if (order != null) omitted = order.getInteger("OmittedItems");
            if (order == null || order.getInteger("TimedItems") > count) {
                waiting = true;
                retry = 0;
            }
        }
        if (request != null) {
            if (!request.isDone()) return;
            NBTTagCompound next = request.getNow(null);
            request = null;
            retry = 20;
            if (next == null) {
                waiting = true;
                return;
            }
            settled = next.getBoolean("Settled") || !next.hasKey(StationTimings.DATA);
            if (next.equals(received)) return;
            received = next;
            int previous = heightFor(count);
            if (!next.hasKey(StationTimings.DATA)) {
                message("log.unavailable");
                return;
            }
            count = next.getInteger("Count");
            if (heightFor(count) != previous) report.resizeReport(heightFor(count));
            else populate(next);
            return;
        }
        if (received != null && (settled || !waiting)) return;
        if (--retry <= 0) request = sync.requestTimings(task, page);
    }

    private void populate(NBTTagCompound detail) {
        list.removeAll();
        waiting = false;
        int[] data = detail.getIntArray(StationTimings.DATA);
        for (int i = 0; i < data.length; i += StationTimings.STRIDE) {
            Item item = Item.getItemById(data[i] >>> 16);
            ItemStack stack = item == null ? null : new ItemStack(item, 1, data[i] & 0xFFFF);
            int time = data[i + 3];
            waiting |= time == StationTimings.WAITING;
            String value = switch (time) {
                case StationTimings.WAITING -> tr("status.waiting");
                case StationTimings.STOPPED -> tr("log.stopped");
                default -> time < 0 ? tr("log.by_delivery", StationView.duration(-3L - time))
                    : StationView.duration(time);
            };
            list.child(
                new ParentWidget<>().size(REPORT_WIDTH - 14, 18)
                    .child(
                        StationWidgets.item(stack, 122)
                            .pos(4, 1))
                    .child(label(Integer.toString(data[i + 2]), 130, 3, 34))
                    .child(label(Integer.toString(data[i + 1]), 168, 3, 54))
                    .child(label(value, 226, 3, 90).addTooltipLine(tr("log.latency_hint"))));
        }
        list.scheduleResize();
    }
}
