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
public class StationWindows {

    private final ModularPanel main;
    private final List<Slot> slots = new ArrayList<>();
    private final ArrayDeque<ModularPanel> openings = new ArrayDeque<>();

    public StationWindows(ModularPanel main) {
        this.main = main;
    }

    // The panel manager keeps handlers by name for the lifetime of the screen. Reuse vacant slots.
    public void open(int width, int height, Consumer<ModularPanel> content) {
        if (openings.size() >= 126) return;
        int index = 0;
        while (index < slots.size() && slots.get(index).handler.isPanelOpen()) index++;
        if (index == slots.size()) slots.add(new Slot(index));
        Slot slot = slots.get(index);
        slot.content = content;
        slot.width = width;
        slot.height = height;
        slot.handler.openPanel();
        slot.content = null;
    }

    public boolean escape() {
        if (openings.isEmpty()) return false;
        if (Keyboard.isRepeatEvent()) return true;
        stopDrag();
        openings.getLast()
            .closeIfOpen();
        return true;
    }

    private void stopDrag() {
        if (main.getContext()
            .hasDraggable())
            main.getContext()
                .dropDraggable(true);
    }

    public void closeWindows() {
        if (openings.isEmpty()) return;
        stopDrag();
        for (ModularPanel panel : new ArrayList<>(openings)) panel.closeIfOpen();
    }

    public void applyTheme(String theme) {
        for (ModularPanel panel : openings) panel.themeOverride(theme);
    }

    private class Slot {

        private final IPanelHandler handler;
        private Consumer<ModularPanel> content;
        private int width, height;

        private Slot(int index) {
            handler = IPanelHandler.simple(main, (parent, player) -> create(index), false);
        }

        private ModularPanel create(int index) {
            ModularPanel window = new ModularPanel("projector_station_window_" + index) {

                // Each key press should remove exactly one window, even during rapid input.
                @Override
                public boolean shouldAnimate() {
                    return false;
                }

                @Override
                public boolean onKeyPressed(char typedChar, int keyCode) {
                    if (keyCode == Keyboard.KEY_ESCAPE) return escape();
                    return super.onKeyPressed(typedChar, keyCode);
                }
            };
            int offset = (openings.size() % 5) * 9;
            window.size(width, height)
                .leftRel(0.5f, offset, 0.5f)
                .topRel(0.5f, offset, 0.5f)
                .themeOverride(ScreenThemes.projector());
            window.transform(
                (panel, stack) -> PanelScale.scaleAround(
                    stack,
                    PanelScale.fit(main, ClientConfig.projector.guiScale),
                    panel.getArea().width / 2f,
                    panel.getArea().height / 2f));
            window.child(ButtonWidget.panelCloseButton());
            content.accept(window);
            openings.addLast(window);
            window.onCloseAction(() -> {
                openings.remove(window);
                // The manager defers disposal of recently closed panels. Release preview meshes now.
                window.removeAll();
                handler.deleteCachedPanel();
            });
            return window;
        }
    }
}
