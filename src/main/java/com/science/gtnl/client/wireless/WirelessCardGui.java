package com.science.gtnl.client.wireless;

import static com.science.gtnl.common.wireless.WirelessCardActions.CYCLE_VISUALISATION;
import static com.science.gtnl.common.wireless.WirelessCardActions.SET_VISUALISATION;
import static com.science.gtnl.common.wireless.WirelessCardActions.TOGGLE_AUTO;

import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.menu.MenuPanel;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.theme.ae2.IconSource;
import com.gtnllib.gui.widget.FadingNotice;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.PageTabs;
import com.gtnllib.gui.widget.Scrollbar;
import com.gtnllib.gui.widget.SearchInputWidget;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.wireless.WirelessCardContainer;
import com.science.gtnl.common.wireless.WirelessCardVisualisation;
import com.science.gtnl.config.WirelessCardClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLists;

@SideOnly(Side.CLIENT)
public class WirelessCardGui extends ModularPanel {

    public static final String KEY_PREFIX = "gtnl.wireless.gui.", NAME = "wireless_card";
    private static final Set<String> CLOSING_MESSAGES = Set.of("highlight_started", "teleport_done");
    private static final Set<String> FAILURES = Set.of(
        "display.limit",
        "denied",
        "stale",
        "teleport_unavailable",
        "teleport_no_space",
        "teleport_failed",
        "highlight_dimension",
        "remote.no_gui",
        "remote.unsupported",
        "remote.unloaded",
        "remote.stale",
        "remote.denied",
        "remote.card",
        "remote.failed");
    private static final int SUCCESS_COLOR = 0x55FF55, FAILURE_COLOR = 0xFF5555, NOTICE_MILLIS = 3500;
    private static final int TAB_OVERLAP = 3, LEFT = VerticalButtonBar.WIDTH - VerticalButtonBar.OVERLAP,
        RIGHT = AE2Theme.PAGE_TAB_SIZE - TAB_OVERLAP;
    private static final int EDGE = 8, TITLE_TOP = 7, TITLE = 13, HEADER = 19, FIELD = 16, FOOT = 20, FOOTER = 9;
    private static final int LIST_TOP = TITLE_TOP + TITLE + HEADER, BAR_TOP = 4, TABS_TOP = 22, BAR_GAP = 3,
        BAR_SPACE = 15;
    private static final int[] WIDTHS = { 440, 440, 644, 848 };
    private static final int NARROWEST = 280, SPLIT_WIDTH = 380, MARGIN = 40, WIDE_MARGIN = 92, MARGIN_Y = 16;
    private static final int NEI_CORNER_X = 46, NEI_CORNER_Y = 25;
    private static final int SMALL = 254, MEDIUM = 340, LARGE = 500, AUTOMATIC = 440, LOWEST = 160;
    private static final int SEARCH = 168, MENU_X = 4, MENU_PITCH = 22, DIMENSION_MENU = 110;

    public final WirelessCardContainer container;
    private final WirelessCardController controller;
    private final WirelessCardList list;
    private final WirelessCardPane pane;
    private final WirelessCardSettings settings;
    private final WirelessCardEditor editor;
    private final SearchInputWidget search;
    private final Flow header = Flow.row(), pages = Flow.column(), content = Flow.row();
    private final VerticalButtonBar tools = new VerticalButtonBar();
    private final FadingNotice notice = new FadingNotice().duration(NOTICE_MILLIS);
    private final IPanelHandler menus;
    private WirelessCardMenu menu;
    private String themeId = ScreenThemes.wirelessCard();
    private int windowWidth = WIDTHS[0], windowHeight = SMALL, windowRaised, screenWidth, screenHeight, searchWidth;
    private boolean resized, rebuildSettings;
    private long measured = -1;

    public WirelessCardGui(WirelessCardContainer container) {
        super(NAME);
        this.container = container;
        controller = new WirelessCardController(this, container);
        list = new WirelessCardList(controller);
        pane = new WirelessCardPane(controller);
        settings = new WirelessCardSettings(this, controller);
        editor = new WirelessCardEditor(controller);
        search = new SearchInputWidget(tr("search"), () -> controller.state().query, this::search);
        menus = IPanelHandler.simple(this, (parent, player) -> menu, true);
        background(AE2PanelPainter.panelBackground(this, LEFT, RIGHT)).disableHoverThemeBackground(true);
        addTools();
        child(tools.pos(0, BAR_TOP));
        PageTabs tabs = new PageTabs(() -> controller.state().page, this::openPage);
        IconSource card = IconSource.of(container.card);
        tabs.tab(() -> card, () -> tr("page.list"))
            .tab(() -> AE2Icon.GEAR, () -> tr("page.settings"));
        child(
            tabs.right(0)
                .top(TABS_TOP));
        addList();
        child(pages.setEnabledIf(page -> controller.state().page == 0));
        child(
            new Title().setEnabledIf(title -> controller.state().page != 0)
                .pos(LEFT + EDGE, TITLE_TOP)
                .size(NARROWEST - 2 * EDGE, TITLE));
        child(
            settings.setEnabledIf(page -> controller.state().page != 0)
                .pos(LEFT + EDGE, TITLE_TOP + TITLE + 2));
        child(editor);
        child(notice);
        resize();
    }

    private void addList() {
        WirelessCardScroll scroll = list.scroll();
        header.widthRel(1f)
            .height(HEADER)
            .childPadding(EDGE)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                new WirelessCardStates(controller).expanded()
                    .height(FIELD))
            .child(search.height(FIELD));
        content.widthRel(1f)
            .expanded()
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .collapseDisabledChild()
            .child(
                list.expanded()
                    .heightRel(1f))
            .child(
                new Scrollbar(scroll::position, scroll::max, scroll::jump).step(WirelessCardScroll.NOTCH)
                    .heightRel(1f)
                    .marginLeft(BAR_GAP))
            .child(
                pane.heightRel(1f)
                    .marginLeft(WirelessCardPane.GAP));
        pages.pos(LEFT + EDGE, TITLE_TOP)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                new Title().widthRel(1f)
                    .height(TITLE))
            .child(header)
            .child(content)
            .child(
                new WirelessCardFooter(controller).widthRel(1f)
                    .height(FOOTER)
                    .marginTop(FOOT - 15));
    }

    private void addTools() {
        IconSource globe = WirelessCardSkin.icon(WirelessCardSkin.GLOBE);
        IconSource automatic = (context, theme, look, x, y, enabled) -> {
            AE2Variant variant = look.variant();
            if (variant == null) AE2Icon.PLAY.drawIcon(context, theme, look, x, y, enabled);
            else variant.sprite("states", 256, 128, 96, 16, 16)
                .draw(x, y, 16, 16);
        };
        tool(
            AE2Icon.LAYERS,
            controller::toggleGrouping,
            () -> summary().grouped(),
            () -> tr("tool.grouping"),
            () -> tr("tool.grouping.about"));
        tool(
            globe,
            this::openDimensions,
            () -> controller.state().dimension != null,
            () -> tr("tool.dimension"),
            this::dimensionName);
        tool(
            AE2Icon.CHUNKS,
            this::openVisualisation,
            () -> summary().visualMode() > 0,
            () -> tr("tool.visualisation"),
            () -> StatCollector.translateToLocal(WirelessCardVisualisation.modeKey(summary().visualMode())));
        tool(
            automatic,
            () -> controller.request(TOGGLE_AUTO, 0, ""),
            () -> summary().automatic(),
            () -> tr("tool.automatic"),
            () -> tr("tool.automatic.about"));
    }

    private void tool(IconSource icon, Runnable action, BooleanSupplier on, Supplier<String> name,
        Supplier<String> about) {
        tools.add(
            new IconButton(() -> icon, action).selected(on)
                .tooltipAutoUpdate(true)
                .tooltipBuilder(lines -> {
                    if (controller.menuOpen()) return;
                    lines.addLine(name.get());
                    WirelessCardController.gray(lines, about.get());
                }));
    }

    public static String tr(String key, Object... args) {
        return args.length == 0 ? StatCollector.translateToLocal(KEY_PREFIX + key)
            : StatCollector.translateToLocalFormatted(KEY_PREFIX + key, args);
    }

    public WirelessCardClientView clientView() {
        return container.clientView();
    }

    private WirelessCardSummary summary() {
        return clientView().summary();
    }

    public WirelessCardEditor editor() {
        return editor;
    }

    public @Nullable String themeId() {
        return themeId;
    }

    public boolean splits() {
        return windowWidth >= SPLIT_WIDTH;
    }

    public void holdSelected() {
        list.holdSelected();
    }

    private void search(String text) {
        if (text.equals(controller.state().query)) return;
        clientView().search(text);
        controller.state().scroll = 0;
    }

    private void openPage(int page) {
        controller.cancelEdit();
        getContext().removeFocus();
        controller.state().page = page;
    }

    private String dimensionName() {
        Integer dimension = controller.state().dimension;
        return dimension == null ? tr("dimension.all") : clientView().dimensionName(dimension);
    }

    private void openDimensions() {
        var items = new ObjectArrayList<WirelessCardMenu.Item>();
        WirelessCardState state = controller.state();
        int all = 0;
        for (WirelessCardDimension place : clientView().dimensions()) all += place.groups;
        items.add(dimension(null, tr("dimension.all"), all));
        for (WirelessCardDimension place : clientView().dimensions())
            items.add(dimension(place.id, place.name, place.groups));
        openToolMenu(items, 1, DIMENSION_MENU);
        state.page = 0;
    }

    private WirelessCardMenu.Item dimension(@Nullable Integer id, String name, int groups) {
        boolean current = id == null ? controller.state().dimension == null : id.equals(controller.state().dimension);
        return new WirelessCardMenu.Item(
            current ? AE2Icon.CHECKMARK : null,
            name,
            Integer.toString(groups),
            () -> list.showDimension(id),
            ObjectLists.emptyList());
    }

    private void openVisualisation() {
        var items = new ObjectArrayList<WirelessCardMenu.Item>();
        int current = summary().visualMode();
        for (int mode = 0; mode < WirelessCardVisualisation.MODE_COUNT; mode++) {
            int chosen = mode;
            items.add(
                new WirelessCardMenu.Item(
                    mode == current ? AE2Icon.CHECKMARK : null,
                    StatCollector.translateToLocal(WirelessCardVisualisation.modeKey(mode)),
                    "",
                    () -> controller.request(SET_VISUALISATION, chosen, ""),
                    ObjectLists.emptyList()));
        }
        openToolMenu(items, 2, 0);
    }

    private void openToolMenu(ObjectArrayList<WirelessCardMenu.Item> items, int button, int minimum) {
        controller.openMenu(
            new WirelessCardMenu(
                this,
                items,
                getArea().x + LEFT + MENU_X,
                getArea().y + BAR_TOP + button * MENU_PITCH,
                false,
                minimum));
    }

    public void openMenu(WirelessCardMenu next) {
        menu = next;
        menus.deleteCachedPanel();
        menus.openPanel();
    }

    public void themeChanged() {
        themeId = ScreenThemes.wirelessCard();
        getScreen().useTheme(themeId);
        themeOverride(themeId);
        rebuildSettings = true;
        scheduleResize();
    }

    public void settingsChanged() {
        resize();
        arrange();
    }

    public void arrange() {
        boolean open = controller.selected() != null;
        if (pane.isEnabled() != open) pane.setEnabled(open);
        if (open) pane.arrange(windowHeight - LIST_TOP - FOOT);
    }

    private void resize() {
        int columns = WirelessCardClientConfig.columns;
        int widest = screenWidth == 0 ? WIDTHS[0]
            : Math.max(NARROWEST, Math.max(screenWidth - WIDE_MARGIN, Math.min(WIDTHS[0], screenWidth - MARGIN)));
        int width = Math.min(WIDTHS[Math.max(1, Math.min(WIDTHS.length, columns)) - 1], widest);
        int height = switch (WirelessCardClientConfig.height) {
            case AUTO -> AUTOMATIC;
            case SMALL -> SMALL;
            case MEDIUM -> MEDIUM;
            case LARGE -> LARGE;
        };
        // NEI draws its buttons over the lower left corner of the screen.
        int corner = screenWidth > 0 && (screenWidth - width) / 2 < NEI_CORNER_X ? NEI_CORNER_Y : 0;
        if (screenHeight > 0)
            height = Math.max(LOWEST, Math.min(height, screenHeight - Math.max(MARGIN_Y, corner + 4)));
        int raised = Math.max(0, corner - (screenHeight - height) / 2);
        if (width == windowWidth && height == windowHeight && raised == windowRaised && resized) return;
        windowRaised = raised;
        topRel(0.5F, -raised, 0.5F);
        windowWidth = width;
        windowHeight = height;
        resized = rebuildSettings = true;
        measured = -1;
        size(LEFT + width + RIGHT, height);
        pages.size(width - 2 * EDGE, height - TITLE_TOP - 6);
        notice.pos(LEFT + EDGE, height - FOOT - FIELD - 4)
            .size(width - 2 * EDGE, FIELD);
        scheduleResize();
    }

    private void fitSearch() {
        long version = clientView().version();
        if (measured == version) return;
        measured = version;
        int usual = WirelessCardStates.usualWidth(WirelessCardSkin.of(this), clientView(), windowWidth - 2 * EDGE - 96);
        int right = windowWidth - EDGE, across = right - EDGE - BAR_SPACE - 2, over = right - SEARCH;
        int columns = WirelessCardList.columns(across + 2, WirelessCardClientConfig.columns);
        if (columns > 2) over = EDGE + 1 + (columns - 1) * ((across - columns + 1) / columns + 1);
        int width = right - Math.max(EDGE + usual + 6, over);
        if (width == searchWidth) return;
        searchWidth = width;
        search.width(width);
        search.hintText(tr(WirelessCardPane.textWidth(tr("search")) <= width - 8 ? "search" : "search.short"));
        header.scheduleResize();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        WirelessCardState returned = RemoteDeviceClient.takeCardState(container.display.getLong("returnSession"));
        if (returned != null) clientView().restore(returned);
        if (rebuildSettings) {
            rebuildSettings = false;
            settings.build(windowWidth - 2 * EDGE, windowHeight - TITLE_TOP - TITLE - 2 - EDGE);
        }
        fitSearch();
        arrange();
    }

    @Override
    public void onClose() {
        clientView().remember();
        super.onClose();
    }

    public void receive(ChatComponentTranslation message) {
        String key = message.getKey()
            .substring(KEY_PREFIX.length());
        if (CLOSING_MESSAGES.contains(key)) return;
        notice.show(message.getUnformattedText(), FAILURES.contains(key) ? FAILURE_COLOR : SUCCESS_COLOR);
    }

    private boolean typing() {
        return getContext().getFocusedWidget()
            .getElement() instanceof TextFieldWidget;
    }

    private boolean closeDropdowns() {
        boolean closed = false;
        for (ModularPanel panel : getScreen().getPanelManager()
            .getOpenPanels()) {
            if (!(panel instanceof MenuPanel dropdown)) continue;
            dropdown.closeAllMenus(false, false);
            closed = true;
        }
        return closed;
    }

    @Override
    public boolean onKeyPressed(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            if (closeDropdowns()) return true;
            if (controller.editing()) {
                controller.cancelEdit();
                return true;
            }
        }
        if (WirelessCardInput.visualisationKey(key) && !typing()) {
            controller.request(CYCLE_VISUALISATION, 0, "");
            return true;
        }
        return super.onKeyPressed(character, key);
    }

    @Override
    public boolean isDraggable() {
        return false;
    }

    public ModularScreen screen() {
        return new ModularScreen(ScienceNotLeisure.MODID, this) {

            @Override
            public void onResize(int width, int height) {
                screenWidth = width;
                screenHeight = height;
                resize();
                super.onResize(width, height);
            }

            @Override
            public boolean onMousePressed(int button) {
                if (button > 1 && WirelessCardInput.visualisationKey(button - 100) && !typing()) {
                    controller.request(CYCLE_VISUALISATION, 0, "");
                    return true;
                }
                return super.onMousePressed(button) || button == 1;
            }

            @Override
            public boolean onMouseRelease(int button) {
                return super.onMouseRelease(button) || button == 1;
            }
        }.useTheme(themeId);
    }

    private class Title extends Widget<Title> {

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin skin = WirelessCardSkin.of(AE2Look.of(this));
            String title = controller.state().page == 0 ? container.card.getDisplayName() : tr("page.settings");
            int end = skin.label(skin.trim(title, getArea().width), 0, 0, skin.panelText);
            String source = summary().sourceLabel();
            if (controller.state().page == 0 && !source.isEmpty())
                skin.label(skin.trim("· " + source, getArea().width - end - 4), end + 4, 0, skin.panelSub);
        }
    }
}
