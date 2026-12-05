package com.science.gtnl.client.projector;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumChatFormatting;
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
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.widget.CycleDropdown;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorWidgets {

    public static final String MENU = "multiblock_projector_menu_", POSE = "gtnl.projector.pose.";
    public static final int ROW = 18, BUTTON = 20, SMALL = 16, LINE = 10, CONTROL = 84, MENU_WIDTH = 150;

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
            .alignment(Alignment.CenterLeft)
            .height(LINE);
    }

    public static ParentWidget<?> overlay(Widget<?> first, Widget<?> second) {
        return new ParentWidget<>().size(CONTROL, SMALL)
            .child(first.pos(0, 0))
            .child(second.pos(0, 0));
    }

    public static String trim(String text, int width) {
        return Minecraft.getMinecraft().fontRenderer.trimStringToWidth(text, Math.max(0, width));
    }

    public static <T> CycleDropdown<T> dropdown(String menu, Class<T> type, Supplier<T> get, Consumer<T> set,
        Function<T, IWidget> option) {
        CycleDropdown<T> dropdown = new CycleDropdown<>(MENU + menu, type).wheel(true);
        dropdown.optionToWidget((value, forShown) -> option.apply(value))
            .value(new ObjectValue.Dynamic<>(type, get, set))
            .size(CONTROL, SMALL);
        return dropdown;
    }

    // On a casing spot a change goes to the whole casing group, elsewhere to every spot of the same kind.
    public static ListRow sameRow(ProjectorHatchPage hatches, String lang) {
        BooleanSupplier casing = () -> ProjectorHatchPage.CASING.equals(hatches.kind());
        return new ListRow(
            () -> StatCollector.translateToLocal(lang + (casing.getAsBoolean() ? "same_casing" : "same_kind")))
                .checkbox(() -> casing.getAsBoolean() ? hatches.sameCasing() : hatches.sameKind(), () -> {
                    if (casing.getAsBoolean()) hatches.toggleSameCasing();
                    else hatches.toggleSameKind();
                });
    }

    public static String styleName(StructureAnimationStyle style) {
        return StatCollector.translateToLocal(ProjectorGui.LANG + "style." + style.name());
    }

    // The turn, mirror, flip, front and rotate buttons the full screen and the HUD share. front is the side the
    // machine is shown facing, and turn applies a change to the plan.
    public static VerticalButtonBar poseButtons(VerticalButtonBar bar, Supplier<ForgeDirection> front,
        Consumer<Turn> turn) {
        return bar.button(() -> AE2Icon.SHIFT_BACKWARD, tooltip -> {
            tooltip.addLine(StatCollector.translateToLocal(ProjectorGui.LANG + "turn"));
            tooltip.addLine(
                EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal(ProjectorGui.LANG + "turn_hint"));
        }, mouse -> {
            if (mouse != 0 && mouse != 1) return false;
            int quarterTurns = mouse == 0 ? 1 : -1;
            turn.accept((facing, valid) -> ProjectorOrientation.rotateY(facing, quarterTurns, valid));
            return true;
        })
            .button(
                () -> AE2Icon.REVERSE,
                () -> StatCollector.translateToLocal(POSE + "mirror"),
                () -> turn.accept(ProjectorOrientation::mirror))
            .button(
                () -> AE2Icon.FLIP_VERTICAL,
                () -> StatCollector.translateToLocal(POSE + "flip"),
                () -> turn.accept(ProjectorOrientation::flipVertical))
            .button(
                () -> frontIcon(front.get()),
                () -> ProjectorClient.frontLabel(front.get()),
                () -> turn.accept(
                    (facing, valid) -> ProjectorOrientation
                        .withFront(facing, ProjectorOrientation.nextFront(facing.getDirection()), valid)))
            .button(
                () -> AE2Icon.REFRESH,
                () -> StatCollector.translateToLocal(POSE + "rotate"),
                () -> turn.accept(ProjectorOrientation::nextRotation));
    }

    public static AE2Icon frontIcon(ForgeDirection front) {
        return front == ForgeDirection.UP ? AE2Icon.MOVE_TO_UP
            : front == ForgeDirection.DOWN ? AE2Icon.MOVE_TO_DOWN : AE2Icon.MOVE_TO;
    }
}
