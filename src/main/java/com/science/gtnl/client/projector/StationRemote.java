package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.label;
import static com.science.gtnl.client.projector.ProjectorStationGui.tr;

import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationRemote {

    private final StationWindows windows;
    private final ProjectorStationSync sync;
    private ModularPanel panel;
    private ListWidget<IWidget, ?> list;
    private NBTTagCompound shown;

    public StationRemote(ModularPanel parent, ProjectorStationSync sync) {
        windows = new StationWindows(parent);
        this.sync = sync;
    }

    public void open() {
        if (panel != null) return;
        windows.open(406, 239, window -> {
            panel = window;
            window.child(label(tr("remote"), 9, 9, 364));
            list = StationManagement.list(window, 406, 200, 28, 28);
            sync.watch(true);
        });
    }

    public boolean escape() {
        return windows.escape();
    }

    public void update() {
        if (panel == null) return;
        if (!panel.isOpen()) {
            sync.watch(false);
            panel = null;
            shown = null;
            list = null;
            return;
        }
        NBTTagCompound next = sync.snapshot();
        if (shown == next || shown != null && shown.getTag("Orders") == next.getTag("Orders")
            && shown.getTag("History") == next.getTag("History")) return;
        shown = next;
        list.removeAll();
        if (next.getBoolean("Allowed")) {
            StationView view = new StationView(next);
            add(tr("page.ORDERS"), view.orders());
            add(tr("page.HISTORY"), view.history());
        } else list.child(StationManagement.line(tr("remote_empty"), 372, 28));
        panel.scheduleResize();
    }

    private void add(String title, List<NBTTagCompound> orders) {
        list.child(StationManagement.line(title + " (" + orders.size() + ")", 372, 20));
        for (NBTTagCompound order : orders) {
            list.child(new ParentWidget<>().size(372, 28)
                .child(StationView.machine(order, 116).pos(3, 5))
                .child(StationView.player(order, 106).pos(122, 5))
                .child(label(StationView.status(order) + "  " + StationView.progress(order), 232, 1, 135))
                .child(label(StationView.number(order), 232, 14, 135)));
        }
    }
}
