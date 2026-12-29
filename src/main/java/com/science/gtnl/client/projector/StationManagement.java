package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.button;
import static com.science.gtnl.client.projector.ProjectorStationGui.label;
import static com.science.gtnl.client.projector.ProjectorStationGui.tr;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.StationControls.Action;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

@SideOnly(Side.CLIENT)
public class StationManagement {

    private final StationWindows windows;
    private final ProjectorStationSync sync;
    private final Supplier<StationView> source;

    public StationManagement(StationWindows windows, ProjectorStationSync sync, Supplier<StationView> source) {
        this.windows = windows;
        this.sync = sync;
        this.source = source;
    }

    static ListWidget<IWidget, ?> list(ModularPanel window, int width, int height, int top, int pitch) {
        ListWidget<IWidget, ?> rows = new GTNLListWidget<>().scrollDirection(new HandleScrollData(true).rows(pitch))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .size(width - 16, height)
            .pos(8, top);
        rows.background(AE2PanelPainter.well(window, width - 30));
        window.child(rows);
        return rows;
    }

    static ParentWidget<?> line(String text, int width, int height) {
        return new ParentWidget<>().size(width, height).child(label(text, 4, (height - 12) / 2, width - 8));
    }

    private NBTTagCompound live(NBTTagCompound original) {
        NBTTagCompound current = source.get().order(original.getLong("Task"));
        return current == null ? original : current;
    }

    private boolean editable(long task) {
        NBTTagCompound current = source.get().order(task);
        return current != null && current.getBoolean("Cancellable");
    }

    private void send(long task, Action action) {
        sync.manage(action, new long[] { task }, "");
    }

    public void open(NBTTagCompound original) {
        long task = original.getLong("Task");
        windows.open(340, 188, window -> {
            window.child(StationView.machine(original, 194).pos(9, 7))
                .child(StationView.player(original, 107).pos(206, 7))
                .child(label(StationView.number(original), 10, 30, 315));
            AE2Button priority = new AE2Button(
                () -> tr("priority", tr("priority." + live(original).getInteger("Priority"))), () -> {});
            priority.onMousePressed(mouse -> {
                if (mouse != 0 && mouse != 1) return false;
                send(task, mouse == 0 ? Action.NEXT : Action.PREVIOUS);
                return true;
            });
            window.child(priority.size(158, 20).pos(9, 49).available(() -> editable(task)))
                .child(new AE2Button(() -> tr(live(original).getBoolean("Suspended") ? "resume" : "pause"),
                    () -> send(task, live(original).getBoolean("Suspended") ? Action.RESUME : Action.PAUSE))
                        .size(159, 20).pos(172, 49).available(() -> editable(task)
                            && (live(original).getBoolean("Delegated") || !building(live(original)))))
                .child(new AE2Button(() -> tr(live(original).getBoolean("Silent") ? "notify.off" : "notify.on"),
                    () -> send(task, Action.NOTIFY)).size(158, 20).pos(9, 73).available(() -> editable(task)))
                .child(button("cpu_policy", 172, 73, 159, () -> processors(live(original)))
                    .available(() -> editable(task) && live(original).getBoolean("CanChooseCpu")))
                .child(new AE2Button(() -> tr(live(original).getBoolean("Failover") ? "fallback.on" : "fallback.off"),
                    () -> send(task, Action.FAILOVER)).size(158, 20).pos(9, 97)
                        .available(() -> editable(task) && live(original).getBoolean("Delegated")))
                .child(button("move", 172, 97, 159, () -> send(task, Action.MOVE))
                    .available(() -> editable(task) && live(original).getBoolean("Delegated")
                        && !building(live(original)) && live(original).getLong("DockId") != sync.snapshot().getLong("DockId")))
                .child(label(tr("pause_hint"), 10, 124, 320))
                .child(label(tr("fallback_hint"), 10, 138, 320))
                .child(button("timeline", 9, 159, 322, () -> timeline(live(original))));
        });
    }

    private static boolean building(NBTTagCompound row) {
        String phase = row.getString("Phase");
        return "BUILDING".equals(phase) || "PREPARING".equals(phase);
    }

    private void processors(NBTTagCompound order) {
        long id = order.getLong("Task");
        windows.open(370, 220, window -> {
            window.child(label(tr("cpu_policy"), 9, 8, 325))
                .child(label(order.hasKey("TargetCpu") ? tr(order.getBoolean("Exclude") ? "exclude" : "use")
                    + "  " + order.getString("TargetCpu") : tr("automatic"), 9, 25, 344));
            var list = list(window, 370, 144, 42, 24);
            int index = 0;
            for (NBTTagCompound cpu : source.get().cpus()) {
                String target = cpu.getString("Identity");
                String name = cpu.getString("Name");
                index++;
                if (name.isEmpty()) name = "CPU " + index;
                list.child(new ParentWidget<>().size(336, 24)
                    .child(label(name + "  " + target, 4, 6, 161))
                    .child(button("use", 168, 2, 80, () -> choose(window, id, Action.USE, target))
                        .available(() -> !target.isEmpty() && editable(id)))
                    .child(button("exclude", 252, 2, 80, () -> choose(window, id, Action.EXCLUDE, target))
                        .available(() -> !target.isEmpty() && editable(id))));
            }
            window.child(button("automatic", 9, 191, 352, () -> choose(window, id, Action.AUTO, "")));
        });
    }

    private void choose(ModularPanel window, long task, Action action, String target) {
        sync.manage(action, new long[] { task }, target);
        window.closeIfOpen();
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

    void stations() {
        NBTTagList docks = sync.snapshot().getTagList("Docks", Constants.NBT.TAG_COMPOUND);
        windows.open(360, 208, window -> {
            window.child(label(tr("stations", sync.snapshot().getInteger("Stations")), 9, 9, 310));
            var list = list(window, 360, 170, 28, 34);
            for (int i = 0; i < docks.tagCount(); i++) {
                NBTTagCompound dock = docks.getCompoundTagAt(i);
                list.child(new ParentWidget<>().size(326, 34)
                    .child(label(tr("target", dock.getInteger("Dimension"), StationView.coordinates(dock)), 4, 3, 316))
                    .child(label(tr("load_detail", dock.getInteger("Running"), dock.getInteger("Waiting"),
                        dock.getInteger("Blocked")), 4, 17, 316)));
            }
        });
    }

    public void batch(List<NBTTagCompound> filtered) {
        LongLinkedOpenHashSet selected = new LongLinkedOpenHashSet();
        windows.open(372, 235, window -> {
            window.child(label(tr("batch"), 9, 8, 330));
            var list = list(window, 372, 168, 28, 24);
            for (NBTTagCompound row : filtered) {
                if (!row.getBoolean("Cancellable")) continue;
                long id = row.getLong("Task");
                selected.add(id);
                list.child(new ParentWidget<>().size(338, 24)
                    .child(StationView.machine(row, 118).pos(3, 4))
                    .child(label(StationView.number(row), 124, 6, 129))
                    .child(new AE2Button(() -> tr(selected.contains(id) ? "selected" : "select"), () -> {
                        if (!selected.remove(id)) selected.add(id);
                    }).selected(() -> selected.contains(id)).size(80, 20).pos(255, 2).available(() -> editable(id))));
            }
            int x = 9;
            for (Action action : List.of(Action.PAUSE, Action.RESUME, Action.CANCEL)) {
                window.child(button("event." + action.name(), x, 205, 115, () -> {
                    long[] ids = source.get().orders().stream()
                        .filter(row -> selected.contains(row.getLong("Task")) && supports(row, action))
                        .mapToLong(row -> row.getLong("Task")).toArray();
                    if (ids.length > 0) confirm(action, ids);
                }).available(() -> {
                    for (var it = selected.iterator(); it.hasNext();) {
                        NBTTagCompound row = source.get().order(it.nextLong());
                        if (row != null && supports(row, action)) return true;
                    }
                    return false;
                }));
                x += 119;
            }
        });
    }

    private void confirm(Action action, long[] ids) {
        windows.open(290, 76, window -> window
            .child(label(tr("batch_confirm", tr("event." + action.name()), ids.length), 9, 13, 252))
            .child(button("back", 9, 46, 133, window::closeIfOpen))
            .child(button("event." + action.name(), 148, 46, 133, () -> {
                sync.manage(action, ids, "");
                window.closeIfOpen();
            })));
    }

    public void timeline(NBTTagCompound row) {
        windows.open(346, 230, window -> {
            window.child(StationView.machine(row, 194).pos(9, 7))
                .child(StationView.player(row, 110).pos(204, 7))
                .child(label(StationView.number(row), 9, 28, 321));
            var list = list(window, 346, 168, 48, 16);
            NBTTagCompound times = row.getCompoundTag("Times");
            for (String phase : List.of("PLANNED", "CALCULATING", "WAITING", "CRAFTING", "RETURNING", "DONE",
                "BUILDING", "PAUSED")) {
                long ticks = times.getLong(phase);
                if (phase.equals(row.getString("Stage"))) ticks += Math.max(0, sync.snapshot().getLong("Time") - row.getLong("Since"));
                if (ticks > 0) list.child(line(tr("status." + phase) + "   " + StationView.duration(ticks) + "   " + ticks + " t", 314, 16));
            }
            NBTTagList events = row.getTagList("Events", Constants.NBT.TAG_STRING);
            for (int i = 0; i < events.tagCount(); i++) {
                String[] item = events.getStringTagAt(i).split(" ", 3);
                String detail = item.length == 3 ? switch (item[1]) {
                    case "NEXT", "PREVIOUS" -> tr("priority." + item[2]);
                    case "NOTIFY" -> tr("notify." + item[2]);
                    case "FAILOVER" -> tr("fallback." + item[2]);
                    default -> item[2];
                } : "";
                String actor = "TAKEOVER".equals(item[1]) ? "" : StationView.name(row) + "   ";
                String action = "NOTIFY".equals(item[1]) || "FAILOVER".equals(item[1]) ? "" : tr("event." + item[1]);
                list.child(line(item[0] + " t   " + actor + action + "  " + detail, 314, 16));
            }
            if (row.hasKey("Reason")) list.child(line(StationView.reason(row), 314, 16));
        });
    }
}
