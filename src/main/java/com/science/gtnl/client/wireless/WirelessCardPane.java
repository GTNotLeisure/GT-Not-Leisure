package com.science.gtnl.client.wireless;

import java.util.List;
import java.util.function.BooleanSupplier;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.GuiAxis;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.ObjectValue;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.LayoutTheme;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.CycleDropdown;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.Scrollbar;
import com.gtnllib.gui.widget.SlideSwitch;
import com.science.gtnl.common.wireless.WirelessCardBinding;
import com.science.gtnl.config.WirelessCardClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@SideOnly(Side.CLIENT)
public class WirelessCardPane extends Flow {

    public static final int WIDTH = 219, GAP = 6, SCROLLBAR = 15;
    private static final int TITLE = 23, MACHINE = 28, OPTION = 19, BUTTONS = 23, BUTTON_GAP = 4;
    private static final int SWITCH_WIDTH = 22, SWITCH_HEIGHT = 12, CONTROL = 16, MIXED = -1;

    private final WirelessCardController controller;
    private final WirelessCardMates mates;
    private final Flow matesRow = Flow.row();
    private final int optionsHeight;
    private int matesHeight = -1, wells = -1;

    public WirelessCardPane(WirelessCardController controller) {
        super(GuiAxis.Y);
        this.controller = controller;
        mates = new WirelessCardMates(controller);
        width(WIDTH);
        crossAxisAlignment(Alignment.CrossAxis.START);
        collapseDisabledChild();
        child(title());
        child(list());
        child(machine());
        Flow icon = iconOption(), pause = pauseOption();
        boolean wide = optionWidth() <= WIDTH;
        optionsHeight = wide ? OPTION : 2 * OPTION;
        if (wide) child(
            Flow.row()
                .widthRel(1f)
                .height(OPTION)
                .mainAxisAlignment(Alignment.MainAxis.SPACE_BETWEEN)
                .child(icon)
                .child(pause));
        else child(icon.widthRel(1f)).child(pause.widthRel(1f));
        child(buttons());
    }

    private Flow list() {
        return matesRow.widthRel(1f)
            .mainAxisAlignment(Alignment.MainAxis.SPACE_BETWEEN)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .collapseDisabledChild()
            .child(mates)
            .child(
                new Scrollbar(mates.scroll()::position, mates.scroll()::max, mates.scroll()::jump)
                    .step(WirelessCardScroll.NOTCH));
    }

    private Flow title() {
        return Flow.row()
            .widthRel(1f)
            .height(TITLE)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                new Title(controller).expanded()
                    .height(AE2Theme.BUTTON_HEIGHT))
            .child(
                new IconButton(() -> AE2Icon.CLOSE, controller::shut)
                    .tooltipBuilder(lines -> lines.addLine(WirelessCardGui.tr("close"))));
    }

    private Flow machine() {
        return Flow.row()
            .widthRel(1f)
            .height(MACHINE)
            .childPadding(1)
            .collapseDisabledChild()
            .child(
                new Machine().expanded()
                    .heightRel(1f))
            .child(
                new IconButton(WirelessCardSkin::star, () -> controller.toggleFavorite(controller.selected()))
                    .selected(() -> controller.selected() != null && controller.selected().favorite)
                    .tooltipAutoUpdate(true)
                    .tooltipBuilder(lines -> {
                        WirelessCardGroup group = controller.selected();
                        if (group != null)
                            lines.addLine(WirelessCardGui.tr(group.favorite ? "favorite.remove" : "favorite.add"));
                    }))
            .child(
                new IconButton(
                    () -> AE2Icon.EDIT,
                    () -> controller.startEdit(WirelessCardPlace.PANE, controller.selected()))
                        .tooltipBuilder(lines -> lines.addLine(WirelessCardGui.tr("rename")))
                        .setEnabledIf(key -> controller.selected() != null && controller.selected().rename != null));
    }

    private static Widget<?> label(String key) {
        String text = WirelessCardGui.tr(key);
        var label = IKey.str(text)
            .asWidget();
        return label.color(() -> WirelessCardSkin.of(label).panelSub)
            .shadow(false)
            .textAlign(Alignment.CenterLeft)
            .size(textWidth(text) + 1, CONTROL);
    }

    public static int textWidth(String text) {
        return Minecraft.getMinecraft().fontRenderer.getStringWidth(text);
    }

    private static String modeLabel(Integer mode) {
        return WirelessCardGui.tr(mode == MIXED ? "display.mode.mixed" : "display.mode." + mode);
    }

    private static int dropdownWidth() {
        int widest = 0;
        for (int mode = MIXED; mode < WirelessCardBinding.DISPLAY_MODES; mode++)
            widest = Math.max(widest, textWidth(modeLabel(mode)));
        return widest + 20;
    }

    private static int optionWidth() {
        return textWidth(WirelessCardGui.tr("icon")) + dropdownWidth()
            + textWidth(WirelessCardGui.tr("pause"))
            + SWITCH_WIDTH
            + 24;
    }

    private Flow iconOption() {
        List<Integer> modes = new ObjectArrayList<>();
        for (int mode = 0; mode < WirelessCardBinding.DISPLAY_MODES; mode++) modes.add(mode);
        int width = dropdownWidth();
        CycleDropdown<Integer> dropdown = new CycleDropdown<>(WirelessCardGui.NAME + "_icon", Integer.class)
            .directionUp()
            .optionToWidget((mode, shown) -> option(modeLabel(mode)))
            .value(
                new ObjectValue.Dynamic<>(
                    Integer.class,
                    () -> controller.selected() == null ? MIXED : controller.mode(controller.selected()),
                    mode -> {
                        if (mode != MIXED && controller.selected() != null)
                            controller.setMode(controller.selected(), mode);
                    }))
            .choices(modes);
        dropdown.maxVerticalMenuSize(modes.size() * CycleDropdown.OPTION_HEIGHT)
            .tooltipBuilder(lines -> lines.addLine(WirelessCardGui.tr("icon.tip")));
        return option("icon", dropdown.size(width, CONTROL))
            .setEnabledIf(row -> controller.selected() != null && controller.selected().varied);
    }

    public static IWidget option(String text) {
        return IKey.str(text)
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .widthRel(1f)
            .height(CycleDropdown.OPTION_HEIGHT)
            .paddingLeft(5);
    }

    private Flow pauseOption() {
        return option("pause", toggle(() -> {
            WirelessCardGroup group = controller.selected();
            return group != null && group.allPaused();
        }, () -> { if (controller.selected() != null) controller.pause(controller.selected()); }));
    }

    public static SlideSwitch toggle(BooleanSupplier on, Runnable press) {
        return new SlideSwitch().value(on)
            .onMousePressed(button -> {
                if (button != 0) return false;
                press.run();
                return true;
            })
            .onUpdateListener(WirelessCardPane::fit)
            .size(SWITCH_WIDTH, SWITCH_HEIGHT);
    }

    private static void fit(SlideSwitch toggle) {
        LayoutTheme style = LayoutTheme.of(
            toggle.getPanel()
                .getTheme());
        int width = Math.min(SWITCH_WIDTH, SlideSwitch.widthFor(style, 0));
        if (toggle.getArea().width == width) return;
        toggle.width(width);
        toggle.scheduleResize();
    }

    private static Flow option(String key, Widget<?> control) {
        return Flow.row()
            .coverChildrenWidth()
            .height(OPTION)
            .mainAxisAlignment(Alignment.MainAxis.SPACE_BETWEEN)
            .childPadding(5)
            .child(label(key))
            .child(control);
    }

    private Flow buttons() {
        return Flow.row()
            .widthRel(1f)
            .height(BUTTONS)
            .childPadding(BUTTON_GAP)
            .crossAxisAlignment(Alignment.CrossAxis.END)
            .collapseDisabledChild()
            .child(button("open", group -> controller.open(group.parts.get(0))).setEnabledIf(key -> opens()))
            .child(button("go", controller::teleport))
            .child(button("mark", controller::highlight));
    }

    private interface GroupAction {

        void run(WirelessCardGroup group);
    }

    private AE2Button button(String key, GroupAction action) {
        String label = WirelessCardGui.tr(key);
        return new AE2Button(() -> label, () -> {
            WirelessCardGroup group = controller.selected();
            if (group != null) action.run(group);
        }).expanded()
            .height(AE2Theme.BUTTON_HEIGHT);
    }

    private boolean opens() {
        WirelessCardGroup group = controller.selected();
        return group != null && group.parts.size() == 1 && !group.listsParts();
    }

    public void arrange(int height) {
        WirelessCardGroup chosen = controller.selected();
        if (chosen == null) return;
        WirelessCardKind kind = controller.view()
            .kindOf(chosen);
        if (kind == null) return;
        WirelessCardSkin skin = WirelessCardSkin.of(this);
        int list = height - TITLE - MACHINE - optionsHeight - BUTTONS - 3;
        boolean barred = WirelessCardMates.height(skin, controller, kind, WIDTH - SCROLLBAR) > list - 3;
        resize(list, barred ? WIDTH - SCROLLBAR : WIDTH);
    }

    private void resize(int height, int width) {
        if (matesHeight == height && wells == width) return;
        matesHeight = height;
        wells = width;
        int tall = Math.max(1, height);
        matesRow.height(tall + 3);
        mates.size(width, tall);
        for (IWidget child : matesRow.getChildren()) if (child instanceof Scrollbar bar) {
            bar.height(tall);
            bar.setEnabled(width < WIDTH);
        }
        scheduleResize();
    }

    private static class Title extends WirelessCardCanvas<Title> {

        private Title(WirelessCardController controller) {
            super(controller);
        }

        @Override
        protected void paint(int width, int height) {
            WirelessCardGroup chosen = controller.selected();
            WirelessCardKind kind = chosen == null ? null
                : controller.view()
                    .kindOf(chosen);
            if (kind == null) return;
            WirelessCardSkin.item(context, kind.icon, 1, 2);
            String count = kind.groups.size() > 1 ? "×" + kind.groups.size() : "";
            if (skin.width(kind.name) + skin.width(count) + 29 > width) count = "";
            String shown = skin.trim(kind.name, width - 25 - skin.width(count));
            int end = 25 + skin.label(shown, 21, 7, skin.panelText);
            if (!count.isEmpty()) skin.label(count, end, 7, skin.panelSub);
            if (!shown.equals(kind.name))
                zone(WirelessCardHit.TEXT, WirelessCardPlace.PANE, kind.name, 0, 0, width, height);
        }

        @Override
        protected boolean press(WirelessCardZone zone, int button) {
            return false;
        }

        @Override
        protected void describe(WirelessCardZone zone, RichTooltip tooltip) {
            tooltip.addLine((String) zone.subject);
        }
    }

    private class Machine extends WirelessCardCanvas<Machine> {

        private Machine() {
            super(WirelessCardPane.this.controller);
        }

        @Override
        protected void paint(int width, int height) {
            WirelessCardGroup group = controller.selected();
            if (group == null) return;
            if (controller.editing(WirelessCardPlace.PANE, group)) {
                controller.placeEditor(this, 0, 5, WIDTH);
                return;
            }
            String title = controller.view()
                .title(group);
            boolean chip = !group.energy.isEmpty() && !mates.showsEnergy();
            int room = width - 17 - (chip ? skin.width(group.energy) + 9 : 0);
            skin.panelSign(group.status, 2, 4, true);
            int end = 20 + skin.label(skin.trim(title.isEmpty() ? group.place : title, room), 15, 4, skin.panelText);
            if (chip) skin.tier(group.energy, end, 4);
            String below = controller.view()
                .dimensionName(group.dimension);
            if (!title.isEmpty() && WirelessCardClientConfig.showCoordinates) below += "  " + group.place;
            skin.label(skin.trim(below, width - 17), 15, 16, skin.panelSub);
            zone(WirelessCardHit.GROUP, WirelessCardPlace.PANE, group, 0, 0, width, height - 3);
        }

        @Override
        protected boolean press(WirelessCardZone zone, int button) {
            if (button != 1) return false;
            controller.toggleFavorite(zone.group());
            return true;
        }

        @Override
        protected void describe(WirelessCardZone zone, RichTooltip tooltip) {
            controller.describe(zone.group(), tooltip);
        }
    }
}
