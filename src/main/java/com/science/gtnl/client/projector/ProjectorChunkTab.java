package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorGui.LANG;
import static com.science.gtnl.client.projector.ProjectorWidgets.SMALL;

import java.util.function.Supplier;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.science.gtnl.common.projector.ProjectorPlan;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorChunkTab extends ParentWidget<ProjectorChunkTab> {

    private static final String[] AXES = { "X", "Y", "Z" };
    private static final int VALUE_WIDTH = 96, COORDINATE_WIDTH = 86;
    private static final int[] AXIS_COLORS = { 0xFFE86464, 0xFF64C864, 0xFFE8C850 };
    private static final EnumChatFormatting[] COLORS = { EnumChatFormatting.RED, EnumChatFormatting.GREEN,
        EnumChatFormatting.YELLOW };

    public ProjectorChunkTab(ProjectorGui gui, ProjectorPreviewWidget preview) {
        int width = ProjectorGui.RIGHT_WIDTH;
        size(width, ProjectorGui.PAGE_HEIGHT);
        background(gui.fullWell()).disableHoverThemeBackground(true);
        Flow rows = ProjectorWidgets.column()
            .pos(0, 1)
            .size(width, ProjectorGui.PAGE_HEIGHT - 2);
        for (int i = 0; i < AXES.length; i++) {
            int axis = i;
            Supplier<String> mode = () -> StatCollector
                .translateToLocal(LANG + "snap." + gui.working.chunkSnap[axis].name());
            rows.child(
                new ListRow(() -> StatCollector.translateToLocalFormatted(LANG + "snap_axis", AXES[axis])).width(width)
                    .control(
                        ProjectorWidgets.mode(mode, step -> preview.cycleSnap(axis, step))
                            .available(gui.working::hasMachine)
                            .tooltipAutoUpdate(true)
                            .tooltipBuilder(lines -> {
                                lines.addLine(mode.get());
                                lines.addLine(IKey.lang(LANG + (axis == 1 ? "snap_height_hint" : "snap_hint")));
                            }),
                        VALUE_WIDTH,
                        SMALL));
        }
        rows.child(
            ListRow.header(() -> StatCollector.translateToLocal(LANG + "snap_controller"))
                .width(width));
        for (int i = 0; i < AXES.length; i++) {
            int axis = i;
            NumberEntryWidget coordinate = new NumberEntryWidget().plusMinus()
                .rightClickReset(false)
                .fineStep(() -> ProjectorHud.positionStep(axis, gui.structure(), preview.previewFacing()))
                .bounds(
                    axis == 1 ? 0 : -ProjectorHud.WORLD_EDGE,
                    axis == 1 ? ProjectorPlan.MAX_Y : ProjectorHud.WORLD_EDGE)
                .textAlignment(Alignment.Center)
                .textColor(AXIS_COLORS[axis])
                .wheel(true)
                .follow(() -> preview.coordinate(axis))
                .available(preview::canMove)
                .fieldHint(IKey.lang(LANG + "snap_edit_hint"))
                .onChange(value -> gui.setCoordinate(axis, (int) value));
            rows.child(
                new ListRow(() -> StatCollector.translateToLocalFormatted(LANG + "snap_coord", AXES[axis])).width(width)
                    .control(coordinate, COORDINATE_WIDTH, SMALL));
        }
        rows.child(
            ListRow.header(() -> StatCollector.translateToLocal(LANG + "snap_group"))
                .width(width));
        rows.child(value(width, () -> StatCollector.translateToLocal(LANG + "snap_size"), () -> preview.spans(false)));
        rows.child(
            value(width, () -> StatCollector.translateToLocal(LANG + "snap_sections"), () -> preview.spans(true)));
        rows.child(
            value(
                width,
                () -> StatCollector.translateToLocal(ProjectorHud.LANG + "facing"),
                () -> gui.working.hasMachine() ? facingLabel(preview) : "–"));
        child(rows);
    }

    private static String facingLabel(ProjectorPreviewWidget preview) {
        var front = preview.previewFacing()
            .getDirection();
        int axis = front.offsetX != 0 ? 0 : front.offsetY != 0 ? 1 : 2;
        return COLORS[axis] + StatCollector.translateToLocal(LANG + "snap_face." + front.name());
    }

    private static ListRow value(int width, Supplier<String> label, Supplier<String> value) {
        return new ListRow(label).width(width)
            .control(
                IKey.dynamic(value)
                    .asWidget()
                    .textAlign(Alignment.CenterRight),
                VALUE_WIDTH,
                SMALL);
    }
}
