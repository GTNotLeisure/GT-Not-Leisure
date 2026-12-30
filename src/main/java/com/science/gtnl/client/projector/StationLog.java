package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.label;
import static com.science.gtnl.client.projector.ProjectorStationGui.tr;
import static com.science.gtnl.client.projector.StationView.duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationLog extends ParentWidget<StationLog> {

    private static final int PITCH = 14, SHORT_TOP = 60, BOTTOM = StationPages.FOOT - 28;
    private static final int EVENTS = 174, TIMES = StationPages.REPORT_WIDTH - EVENTS - 4;

    private record Line(String name, String value) {}

    private final Supplier<StationView> source;
    private final ProjectorStationSync sync;
    private final long task;

    private final List<Line> events = new ArrayList<>();
    private final List<Line> totals = new ArrayList<>();
    private NBTTagCompound row;
    private StationView seen;
    private long clock, elapsedBase;
    private Line activeLine, recoveryLine;
    private String elapsed, recovery;
    private ListWidget<IWidget, ?> history, times;

    StationLog(NBTTagCompound row, Supplier<StationView> source, ProjectorStationSync sync) {
        this.source = source;
        this.sync = sync;
        task = row.getLong("Task");
        seen = source.get();
        read(row);
    }

    boolean needsWindow() {
        if ((events.size() + totals.size()) * PITCH > BOTTOM - SHORT_TOP) return true;
        for (Line line : events) if (!fits(line, 53)) return true;
        for (Line line : totals) if (!fits(line, 62)) return true;
        return false;
    }

    private static boolean fits(Line line, int split) {
        var font = Minecraft.getMinecraft().fontRenderer;
        return font.getStringWidth(line.name()) <= split - 6
            && font.getStringWidth(line.value()) <= StationPages.SIDE - split - 18;
    }

    void layout(ParentWidget<?> page, StationWindow window, boolean wide) {
        int width = wide ? StationPages.REPORT_WIDTH : StationPages.SIDE;
        int bottom = wide ? StationPages.REPORT_FOOT - 4 : BOTTOM;
        removeAll();
        size(width, bottom);
        child(
            StationView.machine(row, wide ? 156 : width)
                .pos(0, 0));
        child(
            StationView.player(row, wide ? 150 : width)
                .pos(wide ? 162 : 0, wide ? 0 : 19));
        child(label(StationView.number(row), 0, wide ? 22 : 41, width));
        if (wide) {
            child(label(tr("log.events"), 4, 39, EVENTS - 18));
            child(label(tr("log.durations"), EVENTS + 8, 39, TIMES - 18));
            history = table(0, EVENTS, 52, bottom);
            times = table(EVENTS + 4, TIMES, 52, bottom);
        } else history = table(0, width, SHORT_TOP, bottom);
        populate();
        page.child(this);
        page.child(
            ProjectorStationGui
                .button(
                    "log.materials",
                    wide ? width - 132 : 0,
                    wide ? StationPages.REPORT_FOOT : StationPages.FOOT - 24,
                    wide ? 132 : width,
                    () -> StationTimingTable.open(window, sync, row, source))
                .available(() -> row.getInteger("TimedItems") > 0));
    }

    private ListWidget<IWidget, ?> table(int x, int width, int top, int bottom) {
        ListWidget<IWidget, ?> table = new GTNLListWidget<>().scrollDirection(new HandleScrollData(true).rows(PITCH))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .size(width, bottom - top)
            .pos(x, top);
        table.background(AE2PanelPainter.well(this, width - 14));
        child(table);
        return table;
    }

    private void populate() {
        history.removeAll();
        if (times == null) {
            append(history, events, StationPages.SIDE - 14, 53);
            append(history, totals, StationPages.SIDE - 14, 62);
        } else {
            times.removeAll();
            append(history, events, EVENTS - 14, 49);
            append(times, totals, TIMES - 14, 62);
        }
    }

    private void append(ListWidget<IWidget, ?> table, List<Line> rows, int width, int split) {
        for (Line line : rows) {
            int space = width - split - 4;
            ParentWidget<?> entry = new ParentWidget<>().size(width, PITCH)
                .child(label(line.name(), 4, 1, split - 6));
            if (line == activeLine || line == recoveryLine) {
                Supplier<String> value = line == activeLine ? () -> elapsed : () -> recovery;
                entry.child(
                    IKey.dynamic(() -> ProjectorWidgets.trim(value.get(), space))
                        .asWidget()
                        .textAlign(Alignment.CenterLeft)
                        .size(space, 12)
                        .pos(split, 1)
                        .tooltipAutoUpdate(true)
                        .tooltipBuilder(lines -> lines.addLine(value.get())));
            } else entry.child(label(line.value(), split, 1, space));
            table.child(entry);
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (row.hasKey("Result")) return;
        StationView view = source.get();
        if (seen == view && clock == sync.snapshot()
            .getLong("Time")) return;
        seen = view;
        NBTTagCompound next = view.order(task);
        if (next == null) {
            for (NBTTagCompound receipt : view.history()) {
                if (receipt.getLong("Task") == task) {
                    next = receipt;
                    break;
                }
            }
        }
        if (next == null) {
            clock = sync.snapshot()
                .getLong("Time");
            return;
        }
        if (!next.hasKey("Result") && sameEvents(next)) {
            long now = sync.snapshot()
                .getLong("Time");
            if (activeLine != null && now != clock)
                elapsed = duration(elapsedBase + Math.max(0, now - next.getLong("Since")));
            if (recoveryLine != null && next.getInteger("Reclaimed") != row.getInteger("Reclaimed"))
                recovery = tr("log.recovered", next.getInteger("Reclaimed"));
            clock = now;
            row = next;
            return;
        }
        read(next);
        populate();
        scheduleResize();
    }

    private boolean sameEvents(NBTTagCompound next) {
        return row == next || row.getLong("Started") == next.getLong("Started") && row.getString("Stage")
            .equals(next.getString("Stage"))
            && row.getLong("Since") == next.getLong("Since")
            && row.hasKey("Reclaimed") == next.hasKey("Reclaimed")
            && row.getInteger("Submissions") == next.getInteger("Submissions")
            && Objects.equals(row.getTag("Times"), next.getTag("Times"))
            && row.getString("Phase")
                .equals(next.getString("Phase"))
            && row.getString("Reason")
                .equals(next.getString("Reason"))
            && row.getString("Message")
                .equals(next.getString("Message"))
            && row.getBoolean("EventsClipped") == next.getBoolean("EventsClipped")
            && Objects.equals(row.getTag("Events"), next.getTag("Events"));
    }

    private void read(NBTTagCompound next) {
        row = next;
        events.clear();
        long start = row.hasKey("Started") ? row.getLong("Started") : -1;
        if (start >= 0) events.add(new Line(tr("log.start"), duration(start)));
        if (row.getBoolean("EventsClipped")) events.add(new Line("...", tr("log.clipped")));
        NBTTagList entries = row.getTagList("Events", Constants.NBT.TAG_STRING);
        for (int i = 0; i < entries.tagCount(); i++) {
            String[] item = entries.getStringTagAt(i)
                .split(" ", 3);
            if (item.length < 2) continue;
            long tick;
            try {
                tick = Long.parseLong(item[0]);
            } catch (NumberFormatException invalidStamp) {
                continue;
            }
            String stamp = start < 0 ? duration(tick) : "+" + duration(tick - start);
            events.add(new Line(stamp, event(item[1], item.length == 3 ? item[2] : "")));
        }
        readTotals();
        if (row.hasKey("Reason")) events.add(new Line(StationView.status(row), StationView.reason(row)));
        if (row.hasKey("Result")) {
            long elapsed = row.getLong("Elapsed");
            if (start >= 0 && elapsed >= 0) events.add(new Line(tr("log.end"), duration(start + elapsed)));
        } else if (!row.hasKey("Reason")) events.add(new Line(tr("status"), StationView.status(row)));
    }

    private void readTotals() {
        clock = sync.snapshot()
            .getLong("Time");
        totals.clear();
        activeLine = recoveryLine = null;
        NBTTagCompound times = row.getCompoundTag("Times");
        String active = row.getString("Stage");
        for (String phase : List.of(
            "PLANNED",
            "CALCULATING",
            "WAITING",
            "CRAFTING",
            "DONE",
            "BUILDING",
            "PAUSED",
            "station_wait",
            "station_su_wait",
            "station_short",
            "site_busy",
            "RECLAIMING",
            "RETURNING")) {
            long ticks = times.getLong(phase);
            if (phase.equals(active) && !row.hasKey("Result")) {
                elapsedBase = ticks;
                elapsed = duration(ticks + Math.max(0, clock - row.getLong("Since")));
                activeLine = new Line(tr("status." + phase), elapsed);
                totals.add(activeLine);
            } else if (ticks > 0 || phase.equals("RECLAIMING") && row.hasKey("Reclaimed")) {
                totals.add(new Line(tr("status." + phase), duration(ticks)));
            }
        }
        if (row.hasKey("Submissions")) {
            totals.add(new Line(tr("log.orders"), Integer.toString(row.getInteger("Submissions"))));
            recovery = row.hasKey("Reclaimed") ? tr("log.recovered", row.getInteger("Reclaimed")) : tr("log.none");
            Line line = new Line(tr("log.recovery"), recovery);
            if (row.hasKey("Reclaimed") && !row.hasKey("Result")) recoveryLine = line;
            totals.add(line);
        }
        if (row.hasKey("Elapsed") && row.getLong("Elapsed") >= 0)
            totals.add(new Line(tr("log.total"), duration(row.getLong("Elapsed"))));
    }

    private static String event(String action, String detail) {
        return switch (action) {
            case "STAGE" -> tr("status." + detail);
            case "SUBMIT" -> tr("event.SUBMIT", detail);
            case "NEXT", "PREVIOUS" -> tr("event." + action) + "  " + tr("priority." + detail);
            case "NOTIFY" -> tr("notify." + detail);
            case "FAILOVER" -> tr("fallback." + detail);
            default -> tr("event." + action) + (detail.isEmpty() ? "" : "  " + detail);
        };
    }
}
