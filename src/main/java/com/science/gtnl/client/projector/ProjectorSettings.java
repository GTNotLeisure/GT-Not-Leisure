package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.SMALL;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.GuiAxis;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.DecimalEntryWidget;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.NumberEntryWidget;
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
        this(width, null);
    }

    public ProjectorSettings(int width, Runnable onResetHud) {
        super(GuiAxis.Y);
        style(this, width);
        coverChildrenHeight();
        IKey reachHint = IKey.lang(ProjectorGui.LANG + "reach_hint");
        reach.arrows(false)
            .wheel(true)
            .fieldHint(reachHint)
            .bounds(1, 100)
            .textAlignment(Alignment.Center)
            .resetValue(10)
            .follow(() -> ClientConfig.projector.reach)
            .onChange(value -> {
                ClientConfig.projector.reach = (int) value;
                changed = true;
            });
        child(
            new ListRow(() -> StatCollector.translateToLocal("gtnl.gui.config.client.projector_reach")).width(width)
                .control(stepper(reach, reach::step), CONTROL_WIDTH, SMALL)
                .addTooltipLine(reachHint));
        scaleRow(width, "gui_scale", guiScale);
        scaleRow(width, "hud_scale", hudScale);
        String resetOffsets = "gtnl.gui.config.client.projector_reset_offsets_on_build";
        toggleRow(
            width,
            resetOffsets,
            resetOffsets + ".tooltip",
            () -> ClientConfig.projector.resetOffsetsOnBuild,
            () -> ClientConfig.projector.resetOffsetsOnBuild = !ClientConfig.projector.resetOffsetsOnBuild);
        toggleRow(
            width,
            "gtnl.gui.config.client.projector_toggle_hud",
            ProjectorGui.LANG + "toggle_hud_hint",
            () -> ClientConfig.projector.toggleHud,
            () -> ClientConfig.projector.toggleHud = !ClientConfig.projector.toggleHud);
        toggleRow(
            width,
            "gtnl.gui.config.client.projector_compact_hud",
            "gtnl.gui.config.client.projector_compact_hud.tooltip",
            () -> ClientConfig.projector.compactHud,
            () -> {
                ClientConfig.projector.compactHud = !ClientConfig.projector.compactHud;
                ProjectorHud.resetFloating();
            });
        toggleRow(
            width,
            "gtnl.gui.config.client.projector_controller_highlight",
            ProjectorGui.LANG + "controller_highlight_hint",
            () -> ClientConfig.projector.controllerHighlight,
            () -> ClientConfig.projector.controllerHighlight = !ClientConfig.projector.controllerHighlight);
        // The HUD shows these settings too, but only the screen's preview has outlines.
        if (onResetHud == null) {
            toggleRow(
                width,
                ProjectorGui.LANG + "hatch_outlines",
                "gtnl.gui.config.client.projector_hatch_outlines.tooltip",
                () -> ClientConfig.projector.hatchOutlines,
                () -> ClientConfig.projector.hatchOutlines = !ClientConfig.projector.hatchOutlines);
            toggleRow(
                width,
                ProjectorGui.LANG + "outline_merge",
                "gtnl.gui.config.client.projector_merge_outlines.tooltip",
                () -> ClientConfig.projector.mergeOutlines,
                () -> ClientConfig.projector.mergeOutlines = !ClientConfig.projector.mergeOutlines);
        }
        String shake = "gtnl.gui.config.client.structure_landing_shake";
        toggleRow(
            width,
            ProjectorGui.LANG + "landing_shake",
            shake + ".tooltip",
            () -> ClientConfig.structureLandingShake,
            () -> ClientConfig.structureLandingShake = !ClientConfig.structureLandingShake);
        child(
            new ListRow(() -> StatCollector.translateToLocal(ProjectorGui.LANG + "reset_hud_pos")).width(width)
                .control(new AE2Button(() -> StatCollector.translateToLocal(ProjectorGui.LANG + "reset_btn"), () -> {
                    ClientConfig.projector.hudX = 1.0;
                    ClientConfig.projector.hudY = 0.3;
                    changed = true;
                    if (onResetHud != null) onResetHud.run();
                    else ProjectorHud.resetFloating();
                }), CONTROL_WIDTH, SMALL));
    }

    static void style(Flow rows, int width) {
        rows.crossAxisAlignment(Alignment.CrossAxis.START)
            .width(width)
            .padding(0, 0, 1, 1)
            .background(AE2PanelPainter.well(rows, width))
            .disableHoverThemeBackground(true);
    }

    private void toggleRow(int width, String label, String hint, BooleanSupplier value, Runnable toggle) {
        child(
            new ListRow(() -> StatCollector.translateToLocal(label)).width(width)
                .checkbox(value, () -> {
                    toggle.run();
                    changed = true;
                })
                .addTooltipLine(IKey.lang(hint)));
    }

    private void scaleRow(int width, String key, DecimalEntryWidget field) {
        IKey hint = IKey.lang(ProjectorGui.LANG + "scale_hint");
        child(
            new ListRow(() -> StatCollector.translateToLocal("gtnl.gui.config.client.projector_" + key)).width(width)
                .control(stepper(field.addTooltipLine(hint), field::step), CONTROL_WIDTH, SMALL)
                .addTooltipLine(hint));
    }

    private static Flow stepper(Widget<?> field, IntConsumer step) {
        return Flow.row()
            .size(CONTROL_WIDTH, SMALL)
            .childPadding(GAP)
            .child(
                new AE2Button(() -> "-", () -> step.accept(-1)).repeat()
                    .size(STEP_WIDTH, SMALL))
            .child(field.size(CONTROL_WIDTH - 2 * (STEP_WIDTH + GAP), SMALL))
            .child(
                new AE2Button(() -> "+", () -> step.accept(1)).repeat()
                    .size(STEP_WIDTH, SMALL));
    }

    private DecimalEntryWidget scale(DoubleSupplier source, DoubleConsumer save) {
        return new DecimalEntryWidget(source, value -> {
            save.accept(value);
            changed = true;
        }, 0.50, 1.50, 2, 0.10, 0.01).resetValue(1.0)
            .wheel(true);
    }

    public boolean changed() {
        return changed;
    }
}
