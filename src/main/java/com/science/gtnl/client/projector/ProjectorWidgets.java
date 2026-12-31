package com.science.gtnl.client.projector;

import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.ObjectValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.theme.ae2.IconSource;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.CycleDropdown;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorWidgets {

    public static final String MENU = "multiblock_projector_menu_", POSE = "gtnl.projector.pose.";
    public static final int ROW = 18, BUTTON = 20, SMALL = 16, LINE = 10, CONTROL = 84, MENU_WIDTH = 150,
        WARNING = 0xFFFFB84D;

    /** A change of facing, given the facings the machine allows. */
    public interface Turn {

        ExtendedFacing apply(ExtendedFacing facing, Predicate<ExtendedFacing> valid);
    }

    private ProjectorWidgets() {}

    public static Flow column() {
        return Flow.column()
            .crossAxisAlignment(Alignment.CrossAxis.START);
    }

    public static Widget<?> text(String text) {
        return IKey.str(text)
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .height(LINE);
    }

    public static ParentWidget<?> overlay(int width, Widget<?> first, Widget<?> second) {
        return new ParentWidget<>().size(width, SMALL)
            .child(first.pos(0, 0))
            .child(second.pos(0, 0));
    }

    public static String trim(String text, int width) {
        return Minecraft.getMinecraft().fontRenderer.trimStringToWidth(text, Math.max(0, width));
    }

    public static <T> CycleDropdown<T> dropdown(String menu, Class<T> type, Supplier<T> get, Consumer<T> set,
        Function<T, IWidget> option) {
        CycleDropdown<T> dropdown = new CycleDropdown<>(MENU + menu, type) {

            @Override
            public void openMenu(boolean soft) {
                boolean opening = !isOpen();
                super.openMenu(soft);
                if (opening && getMenu().isValid())
                    PanelScale.bindMenu(getMenu(), () -> ClientConfig.projector.guiScale);
            }
        }.wheel(true);
        dropdown.optionToWidget((value, forShown) -> option.apply(value))
            .value(new ObjectValue.Dynamic<>(type, get, set))
            .size(CONTROL, SMALL);
        return dropdown;
    }

    public static ListRow sameRow(ProjectorHatchPage hatches, String lang) {
        BooleanSupplier casing = () -> hatches.blockCell() || ProjectorHatchPage.CASING.equals(hatches.kind());
        return new ListRow(
            () -> casing.getAsBoolean() && hatches.choice() != null
                ? StatCollector.translateToLocalFormatted(ProjectorGui.LANG + "group_cells", hatches.groupSize())
                : StatCollector.translateToLocal(lang + (casing.getAsBoolean() ? "same_casing" : "same_kind")))
                    .checkbox(() -> casing.getAsBoolean() ? hatches.sameCasing() : hatches.sameKind(), () -> {
                        if (casing.getAsBoolean()) hatches.toggleSameCasing();
                        else hatches.toggleSameKind();
                    });
    }

    public static int listWarning() {
        AE2Variant variant = AE2Look.ofTheme(ScreenThemes.projector())
            .variant();
        return variant == null ? WARNING : variant.colors.warning();
    }

    public static String enumLabel(String prefix, Enum<?> value) {
        return StatCollector.translateToLocal(
            prefix + value.name()
                .toLowerCase(Locale.ROOT));
    }

    public static String styleName(StructureAnimationStyle style) {
        return enumLabel(ProjectorGui.LANG + "style.", style);
    }

    private static boolean cycle(int button, IntConsumer action) {
        if (button != 0 && button != 1) return false;
        action.accept(button == 0 ? 1 : -1);
        return true;
    }

    public static AE2Button mode(Supplier<String> label, IntConsumer action) {
        return new AE2Button(label, () -> {}).onMousePressed(button -> cycle(button, action));
    }

    public static IconButton mode(Supplier<? extends IconSource> icon, Supplier<String> tooltip, IntConsumer action) {
        return new IconButton(icon, () -> {}).tooltipAutoUpdate(true)
            .tooltipBuilder(lines -> lines.addLine(tooltip.get()))
            .onMousePressed(button -> cycle(button, action));
    }

    public static VerticalButtonBar poseButtons(VerticalButtonBar bar, Supplier<ForgeDirection> front,
        Consumer<Turn> turn) {
        return poseButtons(bar, front, turn, (action, button) -> button);
    }

    public static VerticalButtonBar poseButtons(VerticalButtonBar bar, Supplier<ForgeDirection> front,
        Consumer<Turn> turn, BiFunction<ProjectorGuide.Action, IconButton, IconButton> bind) {
        return bar.add(
            bind.apply(
                ProjectorGuide.Action.TURN,
                mode(
                    () -> AE2Icon.SHIFT_BACKWARD,
                    () -> StatCollector.translateToLocal(ProjectorGui.LANG + "turn"),
                    step -> turn.accept((facing, valid) -> ProjectorOrientation.rotateY(facing, step, valid)))
                        .tooltipBuilder(
                            lines -> lines.addLine(StatCollector.translateToLocal(ProjectorGui.LANG + "turn_hint")))))
            .add(
                bind.apply(
                    ProjectorGuide.Action.MIRROR,
                    mode(
                        () -> GuiScreen.isShiftKeyDown() ? AE2Icon.FLIP_VERTICAL : AE2Icon.MIRROR_HORIZONTAL,
                        () -> StatCollector.translateToLocal(POSE + (GuiScreen.isShiftKeyDown() ? "flip" : "mirror")),
                        step -> turn.accept(
                            GuiScreen.isShiftKeyDown() ? ProjectorOrientation::flipVertical
                                : ProjectorOrientation::mirror)).tooltipBuilder(
                                    lines -> lines.addLine(StatCollector.translateToLocal(POSE + "mirror_hint")))))
            .add(
                bind.apply(
                    ProjectorGuide.Action.FRONT,
                    mode(
                        () -> frontIcon(front.get()),
                        () -> ProjectorClient.frontLabel(front.get()),
                        step -> turn.accept(
                            (facing, valid) -> ProjectorOrientation.withFront(
                                facing,
                                ProjectorOrientation.nextFront(facing.getDirection(), step),
                                valid)))))
            .add(
                bind.apply(
                    ProjectorGuide.Action.ROLL,
                    mode(
                        () -> AE2Icon.REFRESH,
                        () -> StatCollector.translateToLocal(POSE + "rotate"),
                        step -> turn
                            .accept((facing, valid) -> ProjectorOrientation.nextRotation(facing, valid, step)))));
    }

    public static AE2Icon frontIcon(ForgeDirection front) {
        return front == ForgeDirection.UP ? AE2Icon.MOVE_TO_UP
            : front == ForgeDirection.DOWN ? AE2Icon.MOVE_TO_DOWN : AE2Icon.MOVE_TO;
    }
}
