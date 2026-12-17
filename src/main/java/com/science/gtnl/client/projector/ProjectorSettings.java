package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.BUTTON;
import static com.science.gtnl.client.projector.ProjectorWidgets.LINE;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;

import com.cleanroommc.modularui.api.GuiAxis;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.DecimalEntryWidget;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.gtnllib.gui.widget.SlideSwitch;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorSettings extends Flow {

    private static final int CONTROL_WIDTH = 64, STEP_WIDTH = NumberEntryWidget.ARROW_WIDTH, GAP = 1;

    private final NumberEntryWidget reach = new NumberEntryWidget();
    private final DecimalEntryWidget guiScale = scale(
        () -> ClientConfig.projector.guiScale,
        value -> ClientConfig.projector.guiScale = value);
    private final DecimalEntryWidget hudScale = scale(
        () -> ClientConfig.projector.hudScale,
        value -> ClientConfig.projector.hudScale = value);
    private boolean changed;

    public ProjectorSettings(int width) {
        super(GuiAxis.Y);
        crossAxisAlignment(Alignment.CrossAxis.START).width(width)
            .coverChildrenHeight()
            .childPadding(6);
        IKey hint = IKey.lang(ProjectorGui.LANG + "reach_hint");
        child(
            IKey.lang("gtnl.gui.config.client.projector_reach")
                .asWidget()
                .size(width, LINE)
                .addTooltipLine(hint));
        reach.arrows(false)
            .wheel(true)
            .fieldHint(hint)
            .bounds(1, 100)
            .textAlignment(Alignment.Center)
            .resetValue(10)
            .follow(() -> ClientConfig.projector.reach)
            .onChange(value -> {
                ClientConfig.projector.reach = (int) value;
                changed = true;
            });
        stepper(reach, reach::step);
        scaleRow(width, "gui_scale", guiScale);
        scaleRow(width, "hud_scale", hudScale);
        toggleRow(
            width,
            "gtnl.gui.config.client.projector_toggle_hud",
            ProjectorGui.LANG + "toggle_hud_hint",
            () -> ClientConfig.projector.toggleHud,
            () -> ClientConfig.projector.toggleHud = !ClientConfig.projector.toggleHud);
        String shake = "gtnl.gui.config.client.structure_landing_shake";
        toggleRow(
            width,
            shake,
            shake + ".tooltip",
            () -> ClientConfig.structureLandingShake,
            () -> ClientConfig.structureLandingShake = !ClientConfig.structureLandingShake);
    }

    private void toggleRow(int width, String label, String hint, BooleanSupplier value, Runnable toggle) {
        child(
            new SlideSwitch().value(value)
                .label(IKey.lang(label))
                .size(width, BUTTON)
                .addTooltipLine(IKey.lang(hint))
                .onMousePressed(button -> {
                    if (button != 0 && button != 1) return false;
                    toggle.run();
                    changed = true;
                    return true;
                }));
    }

    private void scaleRow(int width, String key, DecimalEntryWidget field) {
        IKey hint = IKey.lang(ProjectorGui.LANG + "scale_hint");
        child(
            IKey.lang("gtnl.gui.config.client.projector_" + key)
                .asWidget()
                .size(width, LINE)
                .addTooltipLine(hint));
        stepper(field.addTooltipLine(hint), field::step);
    }

    private void stepper(Widget<?> field, IntConsumer step) {
        child(
            Flow.row()
                .size(CONTROL_WIDTH, BUTTON)
                .childPadding(GAP)
                .child(new AE2Button(() -> "-", () -> step.accept(-1)).size(STEP_WIDTH, BUTTON))
                .child(field.size(CONTROL_WIDTH - 2 * (STEP_WIDTH + GAP), BUTTON))
                .child(new AE2Button(() -> "+", () -> step.accept(1)).size(STEP_WIDTH, BUTTON)));
    }

    private DecimalEntryWidget scale(DoubleSupplier source, DoubleConsumer save) {
        return new DecimalEntryWidget(source, value -> {
            save.accept(value);
            changed = true;
        }, 0.50, 1.50, 2, 0.10, 0.01);
    }

    public boolean changed() {
        return changed;
    }
}
