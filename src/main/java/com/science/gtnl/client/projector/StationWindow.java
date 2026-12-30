package com.science.gtnl.client.projector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.gtnllib.gui.layout.PanelScale;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationWindow {

    private static final int MAX_REPORTS = 12;
    private final ModularPanel parent;
    private final List<IPanelHandler> handlers = new ArrayList<>();
    private final ArrayDeque<ModularPanel> openings = new ArrayDeque<>();
    private StationPages pending;

    StationWindow(ModularPanel parent) {
        this.parent = parent;
    }

    void open(int height, Consumer<StationPages> layout) {
        if (openings.size() >= MAX_REPORTS) openings.getFirst()
            .closeIfOpen();
        int index = 0;
        while (index < handlers.size() && handlers.get(index)
            .isPanelOpen()) index++;
        if (index == handlers.size()) {
            int slot = index;
            handlers.add(IPanelHandler.simple(parent, (main, player) -> create(slot), true));
        }
        pending = new StationPages(height);
        layout.accept(pending);
        handlers.get(index)
            .openPanel();
        pending = null;
    }

    void theme(String theme) {
        for (ModularPanel panel : openings) panel.themeOverride(theme);
    }

    void close() {
        if (openings.isEmpty()) return;
        stopDrag();
        for (ModularPanel panel : new ArrayList<>(openings)) panel.closeIfOpen();
    }

    private void stopDrag() {
        if (parent.getContext()
            .hasDraggable())
            parent.getContext()
                .dropDraggable(true);
    }

    private ModularPanel create(int slot) {
        StationPages content = pending;
        ModularPanel panel = new ModularPanel("projector_station_report_" + slot) {

            @Override
            public boolean shouldAnimate() {
                return false;
            }

            @Override
            public boolean onKeyPressed(char typedChar, int keyCode) {
                if (keyCode != Keyboard.KEY_ESCAPE) return super.onKeyPressed(typedChar, keyCode);
                if (Keyboard.isRepeatEvent()) return true;
                if (getContext().isFocused()) {
                    getContext().removeFocus();
                    return true;
                }
                if (openings.peekLast() != this) return false;
                stopDrag();
                content.back();
                if (content.current() == null) closeIfOpen();
                return true;
            }

            @Override
            public void onUpdate() {
                super.onUpdate();
                if (content.current() == null) closeIfOpen();
                else content.update();
            }
        };
        parent.getContext()
            .removeFocus();
        int offset = openings.size() % 6 * 12;
        content.attachReport(panel);
        panel.leftRel(0.5f, offset - 36, 0.5f)
            .topRel(0.5f, offset - 24, 0.5f)
            .themeOverride(ScreenThemes.projector());
        panel.transform(
            (widget, stack) -> PanelScale
                .scaleAround(stack, PanelScale.fit(parent, ClientConfig.projector.guiScale), 0, 0));
        panel.child(ButtonWidget.panelCloseButton());
        openings.addLast(panel);
        panel.onCloseAction(() -> {
            openings.remove(panel);
            panel.removeAll();
            handlers.get(slot)
                .deleteCachedPanel();
        });
        return panel;
    }
}
