package com.science.gtnl.client.wireless;

import static com.science.gtnl.common.wireless.WirelessCardActions.REFRESH;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.ObjectValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ScreenTheme;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.CycleDropdown;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.SlideSwitch;
import com.science.gtnl.config.ConfigRegistry;
import com.science.gtnl.config.ScreenThemeConfig;
import com.science.gtnl.config.WirelessCardClientConfig;
import com.science.gtnl.config.WirelessCardClientConfig.Height;
import com.science.gtnl.config.WirelessCardClientConfig.Layout;
import com.science.gtnl.config.WirelessCardClientConfig.Order;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class WirelessCardSettings extends ParentWidget<WirelessCardSettings> {

    private static final int TITLE = 15, ROW = 21, EDGE = 6, CONTROL = 16, CARET_ROOM = 20, SCROLLBAR = 15;
    private static final List<Integer> SECONDS = List.of(5, 10, 20, 30);

    private final WirelessCardGui panel;
    private final WirelessCardController controller;
    private final int controls;

    public WirelessCardSettings(WirelessCardGui panel, WirelessCardController controller) {
        this.panel = panel;
        this.controller = controller;
        int widest = WirelessCardPane.textWidth(tr("refresh"));
        for (Layout layout : Layout.values()) widest = wider(widest, name("layout", layout));
        for (Order order : Order.values()) widest = wider(widest, name("order", order));
        for (Height height : Height.values()) widest = wider(widest, name("height", height));
        for (ScreenTheme theme : ScreenTheme.values()) widest = wider(widest, name("theme", theme));
        for (int seconds : SECONDS) widest = wider(widest, tr("seconds", seconds));
        controls = widest + CARET_ROOM;
    }

    private static int wider(int widest, String text) {
        return Math.max(widest, WirelessCardPane.textWidth(text));
    }

    private static String tr(String key, Object... args) {
        return WirelessCardGui.tr("settings." + key, args);
    }

    private static String name(String setting, Enum<?> value) {
        return tr(
            setting + "."
                + value.name()
                    .toLowerCase(Locale.ROOT));
    }

    public void build(int width, int height) {
        removeAll();
        size(width, height);
        ObjectList<Widget<?>> rows = rows();
        int content = 0;
        for (Widget<?> row : rows) content += row instanceof Heading ? TITLE : ROW;
        boolean fits = content + 3 <= height;
        int well = fits ? width : width - SCROLLBAR;
        Flow column = Flow.column()
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .width(well - 2 * AE2Look.WELL_EDGE)
            .height(content);
        for (Widget<?> row : rows) column.child(
            row.widthRel(1f)
                .height(row instanceof Heading ? TITLE : ROW));
        if (fits) {
            child(
                Flow.column()
                    .background(AE2PanelPainter.well(this, well))
                    .crossAxisAlignment(Alignment.CrossAxis.START)
                    .padding(AE2Look.WELL_EDGE, 2)
                    .sizeRel(1f)
                    .child(column));
            return;
        }
        GTNLListWidget<IWidget, ?> list = new GTNLListWidget<>();
        list.scrollDirection(new HandleScrollData().rows(ROW))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .padding(AE2Look.WELL_EDGE, 0)
            .sizeRel(1f)
            .background(AE2PanelPainter.well(this, well))
            .child(column);
        child(list);
    }

    private ObjectList<Widget<?>> rows() {
        ObjectList<Widget<?>> rows = new ObjectArrayList<>();
        rows.add(new Heading(tr("list")));
        rows.add(
            row(
                "layout",
                dropdown(
                    "layout",
                    Layout.class,
                    List.of(Layout.values()),
                    value -> name("layout", value),
                    () -> WirelessCardClientConfig.layout,
                    this::setLayout)));
        rows.add(row("columns", columns()));
        rows.add(
            row(
                "order",
                dropdown(
                    "order",
                    Order.class,
                    List.of(Order.values()),
                    value -> name("order", value),
                    () -> WirelessCardClientConfig.order,
                    value -> {
                        WirelessCardClientConfig.order = value;
                        controller.view()
                            .regroup();
                        changed();
                    })));
        rows.add(
            row(
                "coordinates",
                toggle(
                    () -> WirelessCardClientConfig.showCoordinates,
                    value -> WirelessCardClientConfig.showCoordinates = value)));
        rows.add(
            row(
                "recent",
                toggle(
                    () -> WirelessCardClientConfig.showRecent,
                    value -> WirelessCardClientConfig.showRecent = value)));
        rows.add(new Heading(tr("window")));
        rows.add(
            row(
                "theme",
                dropdown(
                    "theme",
                    ScreenTheme.class,
                    List.of(ScreenTheme.values()),
                    value -> name("theme", value),
                    () -> ScreenThemeConfig.wirelessCard,
                    value -> {
                        ScreenThemeConfig.wirelessCard = value;
                        ScreenThemeConfig.wirelessCardCustomTheme = "";
                        ConfigRegistry.save(ScreenThemeConfig.class);
                        panel.themeChanged();
                    }).directionUp()));
        rows.add(
            row(
                "height",
                dropdown(
                    "height",
                    Height.class,
                    List.of(Height.values()),
                    value -> name("height", value),
                    () -> WirelessCardClientConfig.height,
                    value -> {
                        WirelessCardClientConfig.height = value;
                        changed();
                    }).directionUp()));
        rows.add(new Heading(tr("actions")));
        rows.add(
            row(
                "highlight",
                dropdown(
                    "highlight",
                    Integer.class,
                    SECONDS,
                    value -> tr("seconds", value),
                    () -> WirelessCardClientConfig.highlightSeconds,
                    value -> {
                        WirelessCardClientConfig.highlightSeconds = value;
                        changed();
                    }).directionUp()));
        String refresh = tr("refresh");
        rows.add(
            row(
                "refresh",
                new AE2Button(() -> refresh, () -> controller.request(REFRESH, 0, "")).size(controls, CONTROL + 2)));
        return rows;
    }

    private void setLayout(Layout layout) {
        WirelessCardClientConfig.layout = layout;
        controller.state().selected = "";
        controller.state()
            .touch();
        changed();
    }

    private void changed() {
        WirelessCardClientConfig.save();
        controller.settingsChanged();
    }

    private static Flow row(String key, Widget<?> control) {
        return Flow.row()
            .padding(EDGE, EDGE, 0, 0)
            .childPadding(EDGE)
            .child(
                new Line(tr(key), tr(key + ".about")).expanded()
                    .heightRel(1f))
            .child(control);
    }

    private <T> CycleDropdown<T> dropdown(String name, Class<T> type, List<T> choices, Function<T, String> label,
        Supplier<T> get, Consumer<T> set) {
        CycleDropdown<T> dropdown = new CycleDropdown<>(WirelessCardGui.NAME + "_" + name, type);
        dropdown.optionToWidget((value, shown) -> WirelessCardPane.option(label.apply(value)))
            .value(
                new ObjectValue.Dynamic<>(
                    type,
                    get,
                    value -> {
                        if (!get.get()
                            .equals(value)) set.accept(value);
                    }))
            .choices(choices)
            .maxVerticalMenuSize(choices.size() * CycleDropdown.OPTION_HEIGHT)
            .size(controls, CONTROL);
        return dropdown;
    }

    private SlideSwitch toggle(Supplier<Boolean> get, Consumer<Boolean> set) {
        return WirelessCardPane.toggle(get::get, () -> {
            set.accept(!get.get());
            changed();
        });
    }

    private Flow columns() {
        Flow keys = Flow.row()
            .coverChildrenWidth()
            .heightRel(1f)
            .childPadding(1);
        for (int i = 1; i <= WirelessCardClientConfig.MAX_COLUMNS; i++) {
            int count = i;
            var icon = WirelessCardSkin.icon(WirelessCardSkin.columns(count));
            keys.child(new IconButton(() -> icon, () -> {
                WirelessCardClientConfig.columns = count;
                changed();
            }).selected(() -> WirelessCardClientConfig.columns == count)
                .size(WirelessCardSkin.KEY_WIDTH, WirelessCardSkin.KEY_WIDTH)
                .tooltipBuilder(lines -> lines.addLine(tr("columns.count", count))));
        }
        return keys;
    }

    private static class Heading extends Widget<Heading> {

        private final String title;

        private Heading(String title) {
            this.title = title;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin skin = WirelessCardSkin.of(this);
            int end = 9 + skin.text(title, 4, 4, skin.text);
            skin.separator(end, 8, getArea().width - end - 5);
        }
    }

    private static class Line extends Widget<Line> {

        private final String label, about;
        private boolean cut;

        private Line(String label, String about) {
            this.label = label;
            this.about = about;
            tooltipAutoUpdate(true);
            tooltipBuilder(lines -> { if (cut) lines.addLine(about); });
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin skin = WirelessCardSkin.of(this);
            int left = 9 + skin.text(label, 1, 6, skin.text, getArea().width), room = getArea().width - left;
            cut = skin.width(about) > room;
            if (room > 24) skin.text(about, left, 6, skin.sub, room);
        }
    }
}
