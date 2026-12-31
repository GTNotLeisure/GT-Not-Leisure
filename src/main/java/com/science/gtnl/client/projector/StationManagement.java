package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.button;
import static com.science.gtnl.client.projector.ProjectorStationGui.label;
import static com.science.gtnl.client.projector.ProjectorStationGui.tr;
import static com.science.gtnl.client.projector.StationPages.SIDE;
import static com.science.gtnl.client.projector.StationPages.WIDTH;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.nbt.NBTTagCompound;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.gtnllib.gui.widget.ListRow;
import com.science.gtnl.client.projector.StationPages.Tab;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.StationControls.Action;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ConfigRegistry;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

@SideOnly(Side.CLIENT)
public class StationManagement {

    private final StationPages pages;
    private final StationWindow window;
    private final ProjectorStationSync sync;
    private final Supplier<StationView> source;

    public StationManagement(StationPages pages, StationWindow window, ProjectorStationSync sync,
        Supplier<StationView> source) {
        this.window = window;
        this.pages = pages;
        this.sync = sync;
        this.source = source;
    }

    static ListWidget<IWidget, ?> list(ParentWidget<?> page, int height, int top, int pitch) {
        return list(page, height, top, pitch, 0);
    }

    private static ListWidget<IWidget, ?> list(ParentWidget<?> page, int height, int top, int pitch, int scroll) {
        ListWidget<IWidget, ?> rows = new GTNLListWidget<>(scroll)
            .scrollDirection(new HandleScrollData(true).rows(pitch))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .size(WIDTH, height)
            .pos(0, top);
        rows.background(AE2PanelPainter.well(page, WIDTH - 14));
        page.child(rows);
        return rows;
    }

    private NBTTagCompound live(NBTTagCompound original) {
        NBTTagCompound current = source.get()
            .order(original.getLong("Task"));
        return current == null ? original : current;
    }

    private boolean editable(long task) {
        NBTTagCompound current = source.get()
            .order(task);
        return current != null && current.getBoolean("Cancellable");
    }

    private void send(long task, Action action) {
        sync.manage(action, new long[] { task }, "");
    }

    public void open(NBTTagCompound original) {
        long task = original.getLong("Task");
        pages.open(Tab.MANAGE, page -> {
            page.child(
                StationView.machine(original, SIDE)
                    .pos(0, 0))
                .child(
                    StationView.player(original, SIDE)
                        .pos(0, 19))
                .child(label(StationView.number(original), 0, 39, SIDE))
                .child(
                    ProjectorWidgets
                        .mode(
                            () -> tr("priority", tr("priority." + live(original).getInteger("Priority"))),
                            step -> send(task, step > 0 ? Action.NEXT : Action.PREVIOUS))
                        .size(SIDE, 20)
                        .pos(0, 58)
                        .available(() -> editable(task)))
                .child(
                    new AE2Button(
                        () -> tr(live(original).getBoolean("Suspended") ? "resume" : "pause"),
                        () -> send(task, live(original).getBoolean("Suspended") ? Action.RESUME : Action.PAUSE))
                            .size(SIDE, 20)
                            .pos(0, 82)
                            .addTooltipLine(tr("pause_hint"))
                            .available(
                                () -> editable(task)
                                    && (live(original).getBoolean("Delegated") || !building(live(original)))))
                .child(
                    new AE2Button(
                        () -> tr(live(original).getBoolean("Silent") ? "notify.off" : "notify.on"),
                        () -> send(task, Action.NOTIFY)).size(SIDE, 20)
                            .pos(0, 106)
                            .available(() -> editable(task)))
                .child(
                    button("cpu_policy", 0, 130, SIDE, () -> processors(live(original)))
                        .available(() -> editable(task) && live(original).getBoolean("CanChooseCpu")))
                .child(
                    new AE2Button(
                        () -> tr(live(original).getBoolean("Failover") ? "fallback.on" : "fallback.off"),
                        () -> send(task, Action.FAILOVER)).size(SIDE, 20)
                            .pos(0, 154)
                            .addTooltipLine(tr("fallback_hint"))
                            .available(() -> editable(task) && live(original).getBoolean("Delegated")))
                .child(button("move", 0, 178, SIDE, () -> send(task, Action.MOVE)).available(() -> {
                    NBTTagCompound row = source.get()
                        .order(task);
                    return row != null && row.getBoolean("CanMove")
                        && row.getLong("DockId") != sync.snapshot()
                            .getLong("DockId");
                }))
                .child(button("timeline", 0, 222, SIDE, () -> timeline(live(original))));
        });
    }

    private static boolean building(NBTTagCompound row) {
        String phase = row.getString("Phase");
        return "BUILDING".equals(phase) || "PREPARING".equals(phase);
    }

    private void processors(NBTTagCompound order) {
        long id = order.getLong("Task");
        sync.hostPage(0);
        // Keep the scroll state local to this CPU policy page.
        pages.open(Tab.PROCESSORS, new Consumer<>() {

            private ListWidget<IWidget, ?> processors;
            private int displayed;

            @Override
            public void accept(ParentWidget<?> page) {
                StationView view = source.get();
                int number = view.hostPage();
                int total = view.hostPages();
                NBTTagCompound selected = live(order);
                page.child(label(tr("cpu_policy"), 0, 2, WIDTH))
                    .child(
                        label(
                            selected.hasKey("TargetCpu")
                                ? tr(selected.getBoolean("Exclude") ? "exclude" : "use") + "  "
                                    + selected.getString("TargetCpu")
                                : tr("automatic"),
                            0,
                            21,
                            WIDTH));
                int scroll = processors == null || displayed != number ? 0
                    : processors.getScrollData()
                        .getScroll();
                displayed = number;
                processors = list(page, 192, 42, 24, scroll);
                for (NBTTagCompound cpu : view.hosts()) {
                    String target = cpu.getString("Identity");
                    String name = cpu.getString("Name");
                    processors.child(
                        new ParentWidget<>().size(410, 24)
                            .child(label(name.isEmpty() ? "CPU  " + target : name + "  " + target, 4, 6, 217))
                            .child(
                                button("use", 226, 2, 88, () -> choose(id, Action.USE, target))
                                    .available(() -> canChoose(id)))
                            .child(
                                button("exclude", 318, 2, 88, () -> choose(id, Action.EXCLUDE, target))
                                    .available(() -> canChoose(id))));
                }
                if (total > 1) {
                    page.child(
                        new AE2Button(() -> "<", () -> sync.hostPage(number - 1)).size(22, 20)
                            .pos(126, StationPages.FOOT)
                            .available(() -> number > 0))
                        .child(
                            IKey.str((number + 1) + " / " + total)
                                .asWidget()
                                .textAlign(Alignment.Center)
                                .size(78, 20)
                                .pos(148, StationPages.FOOT))
                        .child(
                            new AE2Button(() -> ">", () -> sync.hostPage(number + 1)).size(22, 20)
                                .pos(226, StationPages.FOOT)
                                .available(() -> number + 1 < total));
                }
                page.child(
                    button("automatic", WIDTH - 168, StationPages.FOOT, 168, () -> choose(id, Action.AUTO, ""))
                        .available(() -> canChoose(id)));
            }
        });
    }

    private boolean canChoose(long id) {
        return editable(id) && source.get()
            .order(id)
            .getBoolean("CanChooseCpu");
    }

    private void choose(long task, Action action, String target) {
        sync.manage(action, new long[] { task }, target);
        pages.back();
    }

    private static boolean supports(NBTTagCompound row, Action action) {
        if (!row.getBoolean("Cancellable")) return false;
        return switch (action) {
            case PAUSE -> !row.getBoolean("Suspended") && (!building(row) || row.getBoolean("Delegated"));
            case RESUME -> row.getBoolean("Suspended");
            case CANCEL -> true;
            default -> false;
        };
    }

    public void batch(List<NBTTagCompound> filtered) {
        LongLinkedOpenHashSet selected = new LongLinkedOpenHashSet();
        for (NBTTagCompound row : filtered) if (row.getBoolean("Cancellable")) selected.add(row.getLong("Task"));
        pages.open(Tab.BATCH, page -> {
            page.child(label(tr("batch"), 0, 2, WIDTH));
            var list = list(page, 216, 22, 24);
            for (NBTTagCompound row : filtered) {
                if (!row.getBoolean("Cancellable")) continue;
                long id = row.getLong("Task");
                list.child(
                    new ParentWidget<>().size(410, 24)
                        .child(
                            StationView.machine(row, 166)
                                .pos(3, 4))
                        .child(label(StationView.number(row), 174, 6, 137))
                        .child(
                            new AE2Button(
                                () -> tr(selected.contains(id) ? "selected" : "select"),
                                () -> { if (!selected.remove(id)) selected.add(id); })
                                    .selected(() -> selected.contains(id))
                                    .size(92, 20)
                                    .pos(314, 2)
                                    .available(() -> editable(id))));
            }
            int x = 124;
            for (Action action : List.of(Action.PAUSE, Action.RESUME, Action.CANCEL)) {
                page.child(button("event." + action.name(), x, StationPages.FOOT, 98, () -> {
                    long[] ids = source.get()
                        .orders()
                        .stream()
                        .filter(row -> selected.contains(row.getLong("Task")) && supports(row, action))
                        .mapToLong(row -> row.getLong("Task"))
                        .toArray();
                    if (ids.length > 0) confirm(action, ids);
                }).available(() -> {
                    for (var it = selected.iterator(); it.hasNext();) {
                        NBTTagCompound row = source.get()
                            .order(it.nextLong());
                        if (row != null && supports(row, action)) return true;
                    }
                    return false;
                }));
                x += 102;
            }
        });
    }

    static Flow reclaimOption(int width) {
        Flow rows = ProjectorWidgets.column();
        ProjectorSettings.style(rows, width);
        return rows.child(
            new ListRow(() -> tr("reclaim")).width(width)
                .checkbox(() -> ClientConfig.projector.reclaimOnCancel, () -> {
                    ClientConfig.projector.reclaimOnCancel = !ClientConfig.projector.reclaimOnCancel;
                    ConfigRegistry.save(ClientConfig.class);
                })
                .addTooltipLine(tr("reclaim_hint")));
    }

    private void confirm(Action action, long[] ids) {
        pages.open(Tab.CONFIRM, page -> {
            page.child(label(tr("batch_confirm", tr("event." + action.name()), ids.length), 0, 2, WIDTH));
            var list = list(page, 168, 24, 24);
            for (long id : ids) {
                NBTTagCompound order = source.get()
                    .order(id);
                if (order != null) list.child(
                    new ParentWidget<>().size(410, 24)
                        .child(
                            StationView.machine(order, 218)
                                .pos(4, 4))
                        .child(label(StationView.number(order), 227, 6, 178)));
            }
            if (action == Action.CANCEL) page.child(
                reclaimOption(WIDTH).coverChildrenHeight()
                    .pos(0, 207));
            page.child(button("event." + action.name(), WIDTH - 148, StationPages.FOOT, 148, () -> {
                sync.manage(action, ids, "");
                pages.reset();
            }).available(() -> {
                for (long id : ids) {
                    NBTTagCompound order = source.get()
                        .order(id);
                    if (order == null || !supports(order, action)) return false;
                }
                return true;
            }));
        });
    }

    public void timeline(NBTTagCompound row) {
        StationLog log = new StationLog(row, source, sync);
        if (log.needsWindow()) window.open(
            StationPages.REPORT_HEIGHT,
            report -> report.open(Tab.TIMELINE, page -> log.layout(page, window, true)));
        else pages.open(Tab.ACTIVITY, page -> log.layout(page, window, false));
    }
}
