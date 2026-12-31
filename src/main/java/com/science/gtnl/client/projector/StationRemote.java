package com.science.gtnl.client.projector;

import java.util.concurrent.CompletableFuture;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.StationSnapshot.Deployment;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationRemote {

    private final IPanelHandler handler;
    private final ProjectorStationSync sync;
    private final StationWindow window;
    private CompletableFuture<Deployment> pending;
    private long focus;

    public StationRemote(ModularPanel parent, ProjectorStationSync sync) {
        this.sync = sync;
        window = new StationWindow(parent);
        handler = IPanelHandler.simple(parent, (main, player) -> create(main), true);
    }

    public boolean available() {
        return sync.available();
    }

    void deploy(boolean loadStation) {
        pending = sync.deploy(loadStation);
    }

    boolean deploying() {
        return pending != null;
    }

    String update() {
        if (pending == null || !pending.isDone()) return null;
        Deployment result = pending.join();
        pending = null;
        if (result.task() == 0) return result.reason();
        if (sync.canFocusDeployment()) {
            focus = result.task();
            open();
        }
        return null;
    }

    public void open() {
        if (!available() || deploying() || handler.isPanelOpen()) return;
        sync.watch(true);
        handler.openPanel();
    }

    private ModularPanel create(ModularPanel parent) {
        ProjectorStationGui panel = new ProjectorStationGui(sync, window, focus) {

            @Override
            public boolean disablePanelsBelow() {
                return true;
            }

            @Override
            public boolean shouldAnimate() {
                return false;
            }

            @Override
            public void onUpdate() {
                if (!sync.available()) closeIfOpen();
                else super.onUpdate();
            }
        };
        focus = 0;
        parent.setEnabled(false);
        panel.onCloseAction(() -> {
            parent.setEnabled(true);
            sync.watch(false);
            panel.removeAll();
            handler.deleteCachedPanel();
        });
        return panel;
    }
}
