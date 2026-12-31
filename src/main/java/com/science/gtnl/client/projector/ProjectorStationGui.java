package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.StationView.coordinates;
import static com.science.gtnl.client.projector.StationView.duration;
import static com.science.gtnl.client.projector.StationView.machine;
import static com.science.gtnl.client.projector.StationView.number;
import static com.science.gtnl.client.projector.StationView.player;
import static com.science.gtnl.client.projector.StationView.progress;
import static com.science.gtnl.client.projector.StationView.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.PaletteThemes;
import com.gtnllib.gui.theme.ae2.AE2ButtonPainter;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.IconSource;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.PageTabs;
import com.gtnllib.gui.widget.SearchInputWidget;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.client.projector.StationPages.Tab;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ConfigRegistry;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorStationGui extends ModularPanel {

    private enum Page {
        ORDERS,
        PLAYERS,
        NETWORK,
        HISTORY
    }

    private static final int WIDTH = 480, HEIGHT = 303, LEFT = 27, RIGHT = 285, TOP = 27;
    private static final int LIST = 252, DETAIL = StationPages.SIDE, TAB_X = WIDTH - AE2Theme.PAGE_TAB_SIZE;
    private static final int WELL_WIDTH = LIST - 14, ROW_WIDTH = WELL_WIDTH - 2 * AE2Look.WELL_EDGE;
    private static final int ROW_LEFT = LEFT + AE2Look.WELL_EDGE, ROW_HEIGHT = 32;
    private static final int NAME_X = 3, OWNER_X = 110, STATUS_X = 181;
    private final StationPages pages = new StationPages();
    private final ProjectorStationSync sync;
    private final StationManagement management;
    private final StationWindow window;
    private NBTTagCompound snapshot;
    private StationView view;
    private Page page = Page.ORDERS;
    private String selected, query = "", theme;
    private boolean rebuild = true, refresh, changedTheme, ownOnly;
    private List<NBTTagCompound> shown = Collections.emptyList();
    private ListWidget<IWidget, ?> entries;
    private ParentWidget<?> detail;
    private ParentWidget<?> preview;
    private NBTTagCompound shownPlan;
    private NBTTagCompound current;
    private int muted, scroll;
    private long focusTask;
    private String elapsed = "";

    public ProjectorStationGui(ProjectorStationSync sync) {
        this(sync, null, 0);
    }

    ProjectorStationGui(ProjectorStationSync sync, StationWindow window, long focusTask) {
        super("projector_station");
        this.focusTask = focusTask;
        this.window = window == null ? new StationWindow(this) : window;
        this.sync = sync;
        management = new StationManagement(pages, this.window, sync, () -> view);
        size(WIDTH, HEIGHT);
        PanelScale.bindCentered(this, () -> ClientConfig.projector.guiScale);
        background(AE2PanelPainter.panelBackground(this, LEFT - 8, LEFT - 8)).disableHoverThemeBackground(true);
    }

    public static String tr(String suffix, Object... args) {
        String key = "gtnl.projector.station." + suffix.toLowerCase(Locale.ROOT);
        return args.length == 0 ? StatCollector.translateToLocal(key)
            : StatCollector.translateToLocalFormatted(key, args);
    }

    static Widget<?> label(String value, int x, int y, int width) {
        String clipped = ProjectorWidgets.trim(value, width);
        Widget<?> widget = IKey.str(clipped)
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .size(width, 12)
            .pos(x, y);
        if (!clipped.equals(value)) widget.addTooltipLine(value);
        return widget;
    }

    private Widget<?> caption(String value, int x, int y, int width) {
        return IKey.str(ProjectorWidgets.trim(value, width))
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .color(muted)
            .size(width, 12)
            .pos(x, y);
    }

    static AE2Button button(String key, int x, int y, int width, Runnable action) {
        String title = tr(key);
        return new AE2Button(() -> title, action).size(width, 20)
            .pos(x, y);
    }

    private boolean tasks() {
        return page == Page.ORDERS || page == Page.HISTORY;
    }

    private void changePage(Page next, String search) {
        focusTask = 0;
        pages.reset();
        page = next;
        selected = null;
        query = search;
        scroll = 0;
        ownOnly = false;
        rebuild = true;
    }

    private void build() {
        getContext().removeFocus();
        removeAll();
        theme = ScreenThemes.projector();
        getScreen().useTheme(theme);
        themeOverride(theme);
        window.theme(theme);
        muted = AE2Look.ofTheme(theme)
            .listMuted();
        child(
            StationWidgets.item(new ItemStack(BlockLoader.projectorStation), 149)
                .pos(LEFT, 5));
        child(
            IKey.dynamic(() -> tr("page." + page) + " (" + shown.size() + ")")
                .asWidget()
                .textAlign(Alignment.CenterLeft)
                .size(102, 14)
                .pos(181, 6));
        child(
            IKey.dynamic(this::state)
                .asWidget()
                .textAlign(Alignment.CenterRight)
                .size(90, 14)
                .pos(284, 6));
        var viewer = Minecraft.getMinecraft().thePlayer;
        child(
            StationWidgets.player(viewer.getUniqueID(), viewer.getCommandSenderName(), 74)
                .pos(379, 5));
        ParentWidget<?> browser = new ParentWidget<>().size(WIDTH, HEIGHT)
            .setEnabledIf(widget -> !pages.wide());
        child(browser);
        if (page == Page.NETWORK) {
            browser.child(
                IKey.dynamic(() -> tr("load", view.load()))
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .size(LIST, 18)
                    .pos(LEFT, TOP));
        } else {
            browser.child(
                new SearchInputWidget(tr(page == Page.PLAYERS ? "search_player" : "search"), () -> query, text -> {
                    query = text;
                    refresh = true;
                    if (entries != null && entries.isValid()) entries.getScrollData()
                        .scrollTo(entries.getScrollArea(), 0);
                }).size(LIST, 18)
                    .pos(LEFT, TOP));
        }
        browser.child(caption(tr("head." + page), ROW_LEFT + NAME_X, 48, 112));
        if (tasks()) browser.child(caption(tr("owner"), ROW_LEFT + OWNER_X, 48, 65));
        browser.child(caption(tr(page == Page.HISTORY ? "result" : "status"), ROW_LEFT + STATUS_X, 48, 66));
        entries = new GTNLListWidget<>(scroll).scrollDirection(new HandleScrollData(true).rows(ROW_HEIGHT))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .padding(AE2Look.WELL_EDGE, 0)
            .size(LIST, 209)
            .pos(LEFT, 62);
        scroll = 0;
        entries.background(AE2PanelPainter.well(this, WELL_WIDTH));
        browser.child(entries);
        detail = new ParentWidget<>().size(DETAIL, 266)
            .pos(RIGHT, TOP);
        preview = new ParentWidget<>().size(DETAIL, 115)
            .pos(RIGHT, TOP + 19);
        child(detail.setEnabledIf(widget -> pages.current() == null));
        child(preview.setEnabledIf(widget -> pages.current() == null));
        pages.attach(this, LEFT, TOP);
        buildBars();
        shownPlan = null;
        if (page == Page.HISTORY || page == Page.PLAYERS) {
            browser.child(
                button(
                    "statistics",
                    LEFT,
                    TOP + StationPages.FOOT,
                    116,
                    () -> statistics(page == Page.HISTORY ? shown : view.history())));
        } else if (page == Page.ORDERS) {
            browser.child(
                button(
                    "totals",
                    LEFT,
                    TOP + StationPages.FOOT,
                    116,
                    () -> StationMaterials.open(window, shown, () -> view)).available(() -> !shown.isEmpty()));
        }
        browser.child(
            IKey.dynamic(() -> snapshot.getBoolean("Truncated") ? tr("limited") : tr("load", view.load()))
                .asWidget()
                .textAlign(Alignment.CenterRight)
                .size(132, 18)
                .pos(LEFT + 120, TOP + StationPages.FOOT + 1));
        rebuild = false;
        refresh = true;
    }

    private String state() {
        return tr("state." + (snapshot.hasKey("State") ? snapshot.getString("State") : "starting"));
    }

    private void buildBars() {
        VerticalButtonBar bar = new VerticalButtonBar().excludeAreaInRecipeViewer(false);
        IconSource[] icons = { AE2Icon.FILE, IconSource.of(new ItemStack(Items.skull, 1, 3)), AE2Icon.PROCESSOR,
            AE2Icon.SHIFT_BACKWARD };
        for (Page tab : Page.values()) bar
            .toggle(() -> icons[tab.ordinal()], () -> tr("page." + tab), () -> page == tab, () -> changePage(tab, ""));
        if (tasks()) bar.gap()
            .toggle(() -> AE2Icon.FILTER, () -> tr("mine"), () -> ownOnly, () -> {
                pages.reset();
                ownOnly = !ownOnly;
                entries.getScrollData()
                    .scrollTo(entries.getScrollArea(), 0);
                refresh = true;
            });
        if (page == Page.ORDERS) {
            bar.toggle(
                () -> AE2Icon.FILE,
                () -> tr("batch"),
                () -> pages.current() == Tab.BATCH || pages.current() == Tab.CONFIRM,
                () -> {
                    pages.reset();
                    management.batch(shown);
                })
                .available(
                    () -> shown.stream()
                        .anyMatch(row -> row.getBoolean("Cancellable")));
        }
        child(bar.pos(0, TOP));
        Flow right = ProjectorWidgets.column()
            .width(AE2Theme.PAGE_TAB_SIZE)
            .coverChildrenHeight()
            .collapseDisabledChild()
            .childPadding(8)
            .pos(TAB_X, TOP);
        if (tasks()) {
            PageTabs tools = new PageTabs(this::activeTool, index -> {
                pages.reset();
                switch (index) {
                    case 0 -> openDetails(current);
                    case 1 -> openPosition(current);
                    case 2 -> openRecord(current);
                    case 3 -> openPreview(current);
                    case 4 -> management.open(current);
                }
            }).excludeAreaInRecipeViewer(false);
            tools.tab(() -> AE2Icon.MORE, () -> tr("details"));
            tools.tab(() -> AE2Icon.MOVE_TO, () -> tr("position"));
            tools.tab(() -> AE2Icon.FILE, () -> tr("record"));
            tools.tab(() -> AE2Icon.MAXIMIZE, () -> tr("zoom"))
                .available(() -> current != null && current.hasKey("Plan"));
            if (page == Page.ORDERS) tools.tab(() -> AE2Icon.PROCESSOR, () -> tr("manage"))
                .available(
                    () -> current != null && (current.getBoolean("Cancellable")
                        || current.getBoolean("CanMove") && current.getLong("DockId") != snapshot.getLong("DockId")));
            right.child(tools.setEnabledIf(widget -> current != null));
        }
        IconButton settings = ProjectorWidgets.mode(() -> AE2Icon.GEAR, () -> tr("settings"), step -> {
            if (pages.current() == Tab.SETTINGS) pages.back();
            else pages.open(Tab.SETTINGS, section -> {
                section.child(
                    ProjectorWidgets.text(tr("settings"))
                        .width(DETAIL - ListRow.TEXT_INSET)
                        .pos(ListRow.TEXT_INSET, 0));
                int top = ProjectorWidgets.LINE + 4;
                section.child(
                    StationManagement.reclaimOption(DETAIL)
                        .height(StationPages.FOOT - top - 4)
                        .pos(0, top));
            });
        });
        IDrawable gear = AE2ButtonPainter.pageTab(settings, () -> AE2Icon.GEAR, () -> pages.current() == Tab.SETTINGS);
        right.child(
            settings.background(gear)
                .hoverBackground(gear)
                .size(AE2Theme.PAGE_TAB_SIZE, AE2Theme.PAGE_TAB_SIZE));
        IconButton themeButton = ProjectorWidgets.mode(() -> AE2Icon.THEME, this::themeLabel, step -> {
            ClientConfig.projector.theme = ProjectorPlan.cycle(ClientConfig.projector.theme, step);
            scroll = entries.getScrollData()
                .getScroll();
            changedTheme = true;
            rebuild = true;
        });
        IDrawable frame = AE2ButtonPainter.pageTab(themeButton, () -> AE2Icon.THEME, () -> false);
        themeButton.background(frame)
            .hoverBackground(frame);
        right.child(themeButton.size(AE2Theme.PAGE_TAB_SIZE, AE2Theme.PAGE_TAB_SIZE));
        child(right);
    }

    private int activeTool() {
        if (pages.current() == null) return -1;
        return switch (pages.current()) {
            case DETAILS -> 0;
            case POSITION -> 1;
            case RECORD -> 2;
            case PREVIEW -> 3;
            case MANAGE, PROCESSORS -> 4;
            default -> -1;
        };
    }

    private String themeLabel() {
        String key = theme == null ? "gtnllib.widget_gallery.theme.plain" : PaletteThemes.configurationValue(theme);
        return StatCollector
            .translateToLocalFormatted(ProjectorGui.LANG + "theme", StatCollector.translateToLocal(key));
    }

    private String key(NBTTagCompound row, int index) {
        return switch (page) {
            case PLAYERS -> row.getString("Owner");
            case NETWORK -> row.getString("Identity") + "/" + row.getInteger("Instance");
            default -> row.getString("Owner") + number(row);
        };
    }

    private void focusDeployment() {
        long task = focusTask;
        focusTask = 0;
        // A small build can finish between acceptance and the first monitor snapshot.
        if (view.order(task) == null) page = Page.HISTORY;
        List<NBTTagCompound> rows = page == Page.ORDERS ? view.orders() : view.history();
        for (int i = 0; i < rows.size(); i++) {
            NBTTagCompound row = rows.get(i);
            if (row.getLong("Task") != task) continue;
            selected = key(row, i);
            scroll = Math.max(0, i - 3) * 32;
            rebuild = true;
            return;
        }
        changePage(Page.ORDERS, "#" + task);
    }

    private void refreshEntries() {
        refresh = false;
        List<NBTTagCompound> sourceRows = switch (page) {
            case ORDERS -> view.orders();
            case PLAYERS -> view.players();
            case NETWORK -> view.cpus();
            case HISTORY -> view.history();
        };
        String search = query.trim()
            .toLowerCase(Locale.ROOT);
        List<NBTTagCompound> rows = new ArrayList<>();
        for (NBTTagCompound row : sourceRows) {
            if (ownOnly && !row.getBoolean("Self")) continue;
            if (page == Page.PLAYERS && !StationView.name(row)
                .toLowerCase(Locale.ROOT)
                .contains(search)) continue;
            if (tasks() && !StationView.matches(row, search)) continue;
            rows.add(row);
        }
        shown = rows;
        entries.removeAll();
        int selectedIndex = 0;
        for (int i = 0; i < shown.size(); i++) {
            NBTTagCompound row = shown.get(i);
            String id = key(row, i);
            if (id.equals(selected)) selectedIndex = i;
            entries.child(entry(row, id, i));
        }
        if (shown.isEmpty()) {
            String empty = switch (snapshot.getString("State")) {
                case "CONFLICT" -> tr("conflict");
                case "ONLINE" -> tr(snapshot.getBoolean("Allowed") ? "empty" : "denied");
                default -> state();
            };
            entries.child(
                IKey.str(empty)
                    .asWidget()
                    .size(ROW_WIDTH, 36)
                    .textAlign(Alignment.Center));
        }
        select(selectedIndex);
    }

    private void select(int index) {
        current = shown.isEmpty() ? null : shown.get(index);
        String nextKey = current == null ? null : key(current, index);
        if (!Objects.equals(selected, nextKey)) pages.selectionChanged();
        selected = nextKey;
        detail.removeAll();
        NBTTagCompound plan = current != null && tasks() && current.hasKey("Plan") ? current.getCompoundTag("Plan")
            : null;
        if (!Objects.equals(shownPlan, plan)) {
            preview.removeAll();
            shownPlan = plan;
            ProjectorPlan next = plan == null ? null : StationView.plan(current);
            if (next != null) preview.child(StationWidgets.preview(next, DETAIL, 115));
        }
        if (page == Page.NETWORK && snapshot.hasKey("Dock")) stationDetail(snapshot.getCompoundTag("Dock"));
        if (current != null) {
            if (tasks()) taskDetail(current);
            else if (page == Page.PLAYERS) playerDetail(current);
            else cpuDetail(current, index);
        }
        scheduleResize();
    }

    private String cpuName(NBTTagCompound row, int index) {
        return row.getString("Name")
            .isEmpty() ? "CPU " + (index + 1) : row.getString("Name");
    }

    private ButtonWidget<?> entry(NBTTagCompound row, String id, int index) {
        ParentWidget<?> content = new ParentWidget<>().size(ROW_WIDTH, ROW_HEIGHT);
        if (tasks()) {
            String value = page == Page.HISTORY ? duration(row.getLong("Elapsed")) : progress(row);
            content.child(machine(row, 105).pos(NAME_X, 2))
                .child(player(row, 69).pos(OWNER_X, 8))
                .child(label(number(row), NAME_X, 18, 103))
                .child(label(status(row), STATUS_X, 4, 54))
                .child(caption(value, STATUS_X, 17, 54));
        } else if (page == Page.PLAYERS) {
            content.child(player(row, 147).pos(NAME_X, 8))
                .child(label(tr(row.getBoolean("Online") ? "online" : "absent"), STATUS_X, 10, 54));
        } else {
            NBTTagCompound order = view.assigned(index);
            content.child(label(cpuName(row, index), NAME_X, 2, 165))
                .child(label(tr(row.getBoolean("Busy") ? "busy" : "idle"), STATUS_X, 4, 54))
                .child(caption(progress(row), STATUS_X, 17, 54));
            if (order != null) content.child(machine(order, 105).pos(NAME_X, 14))
                .child(player(order, 67).pos(OWNER_X, 14));
            else content.child(caption(row.getLong("Bytes") + " B", NAME_X, 16, 166));
        }
        ButtonWidget<?> button = new ButtonWidget<>().size(ROW_WIDTH, ROW_HEIGHT)
            .child(content);
        BooleanSupplier highlighted = () -> id.equals(selected);
        StationWidgets.styleRow(content, highlighted);
        IDrawable frame = (context, x, y, w, h, widgetTheme) -> {
            AE2Look look = AE2Look.of(button);
            boolean active = highlighted.getAsBoolean();
            AE2PanelPainter.drawListRow(look, active, x, y, w, h);
            if (!active && button.isHovering()) GuiDraw.drawRect(x + 1, y + 1, w - 2, h - 2, look.hover());
        };
        return button.background(frame)
            .hoverBackground(frame)
            .onMousePressed(mouse -> {
                if (mouse != 0) return false;
                if (!id.equals(selected)) select(index);
                return true;
            });
    }

    private String orderTime(NBTTagCompound row) {
        long started = row.getLong("Started");
        long now = snapshot.getLong("Time");
        long ticks = row.hasKey("Elapsed") ? row.getLong("Elapsed")
            : started >= 0 && now >= started ? now - started : -1;
        return tr("time", duration(ticks));
    }

    private static String taskStatus(NBTTagCompound row) {
        String suffix = row.getBoolean("Delegated") && !"DELEGATED".equals(row.getString("Phase"))
            ? "  " + tr("status.delegated")
            : "";
        return status(row) + "  " + progress(row) + suffix + (row.getBoolean("SU") ? "  SU" : "");
    }

    private void taskDetail(NBTTagCompound row) {
        elapsed = orderTime(row);
        boolean cancellable = row.getBoolean("Cancellable");
        Widget<?> statusLine = label(taskStatus(row), 0, 172, DETAIL);
        if (row.hasKey("Reason")) statusLine.addTooltipLine(StationView.reason(row));
        detail.child(machine(row, DETAIL).pos(0, 0));
        if (shownPlan == null) {
            detail.child(
                IKey.str(tr("no_plan"))
                    .asWidget()
                    .textAlign(Alignment.Center)
                    .size(DETAIL, 115)
                    .pos(0, 19)
                    .background(AE2PanelPainter.well(this, DETAIL)));
        }
        detail.child(caption(tr("owner"), 0, 139, 62))
            .child(player(row, 102).pos(66, 137))
            .child(label(number(row), 0, 156, DETAIL))
            .child(statusLine)
            .child(caption(coordinates(row), 0, 188, DETAIL))
            .child(
                IKey.dynamic(() -> elapsed)
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .color(muted)
                    .pos(0, 204)
                    .size(DETAIL, 12))
            .child(button("details", 0, 222, 82, () -> openDetails(row)))
            .child(
                row.getBoolean("CanDelegate") ? button("delegate", 86, 222, 82, () -> confirm(row, true))
                    : button("record", 86, 222, 82, () -> openRecord(row)))
            .child(
                button(
                    "materials",
                    0,
                    246,
                    cancellable ? 82 : DETAIL,
                    () -> StationMaterials.open(window, Collections.singletonList(row), () -> view))
                        .available(() -> row.hasKey("Items")));
        if (cancellable) detail.child(button("cancel", 86, 246, 82, () -> confirm(row, false)));
    }

    private Widget<?> liveLabel(Supplier<String> value, int y) {
        return IKey.dynamic(() -> ProjectorWidgets.trim(value.get(), DETAIL))
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .size(DETAIL, 12)
            .pos(0, y);
    }

    private NBTTagCompound live(NBTTagCompound row) {
        if (row.hasKey("Result")) return row;
        NBTTagCompound order = view.order(row.getLong("Task"));
        return order == null ? row : order;
    }

    private Widget<?> reason(NBTTagCompound row, int y, int height) {
        Supplier<String> message = new Supplier<>() {

            private NBTTagCompound last;
            private String text;

            @Override
            public String get() {
                NBTTagCompound next = live(row);
                if (last != next) {
                    last = next;
                    text = StationView.reason(next);
                }
                return text;
            }
        };
        return IKey.dynamic(message)
            .asWidget()
            .textAlign(Alignment.TopLeft)
            .size(DETAIL, height)
            .pos(0, y)
            .tooltipAutoUpdate(true)
            .tooltipBuilder(lines -> lines.addLine(message.get()));
    }

    private Widget<?> description(String value, int y, int height) {
        return IKey.str(value)
            .asWidget()
            .textAlign(Alignment.TopLeft)
            .size(DETAIL, height)
            .pos(0, y)
            .addTooltipLine(value);
    }

    private void confirm(NBTTagCompound row, boolean delegating) {
        long task = row.getLong("Task");
        String permission = delegating ? "CanDelegate" : "Cancellable";
        BooleanSupplier valid = () -> view.order(task) != null && view.order(task)
            .getBoolean(permission);
        pages.open(delegating ? Tab.DELEGATE : Tab.CANCEL, section -> {
            section.child(machine(row, DETAIL).pos(0, 0))
                .child(label(number(row), ListRow.TEXT_INSET, 21, DETAIL - ListRow.TEXT_INSET))
                .child(button(delegating ? "confirm_delegate" : "confirm_cancel", 0, 222, DETAIL, () -> {
                    if (delegating) sync.delegate(task, false);
                    else sync.cancel(task);
                    pages.back();
                }).addTooltipLine(tr(delegating ? "delegate_hint" : "cancel_hint"))
                    .available(valid));
            if (!delegating && row.getBoolean("Delegated")) section.child(
                StationManagement.reclaimOption(DETAIL)
                    .coverChildrenHeight()
                    .pos(0, 42));
            if (delegating && !snapshot.getString("SU")
                .isEmpty()) {
                section.child(button("su.delegate", 0, 198, DETAIL, () -> {
                    sync.delegate(task, true);
                    pages.back();
                }).tooltipAutoUpdate(true)
                    .tooltipBuilder(lines -> {
                        String status = snapshot.getString("SU");
                        if (!status.isEmpty()) lines.addLine(tr("su." + status));
                    })
                    .available(() -> "ready".equals(snapshot.getString("SU")) && valid.getAsBoolean()));
            }
        });
    }

    private static List<NBTTagCompound> owned(List<NBTTagCompound> rows, NBTTagCompound player) {
        List<NBTTagCompound> matching = new ArrayList<>();
        for (NBTTagCompound row : rows) {
            if (row.getString("Owner")
                .equals(player.getString("Owner"))) matching.add(row);
        }
        return matching;
    }

    private void playerDetail(NBTTagCompound row) {
        List<NBTTagCompound> active = owned(view.orders(), row);
        List<NBTTagCompound> past = owned(view.history(), row);
        detail.child(player(row, DETAIL).pos(0, 2))
            .child(caption(tr(row.getBoolean("Online") ? "online" : "absent"), 0, 24, DETAIL))
            .child(label(tr("count", active.size(), past.size()), 0, 46, DETAIL))
            .child(
                label(
                    tr("quota", snapshot.getInteger("PersonalLimit"), snapshot.getInteger("SharedLimit")),
                    0,
                    68,
                    DETAIL))
            .child(button("page.orders", 0, 198, DETAIL, () -> changePage(Page.ORDERS, "@" + StationView.name(row))))
            .child(button("page.history", 0, 222, DETAIL, () -> changePage(Page.HISTORY, "@" + StationView.name(row))))
            .child(button("statistics", 0, 246, DETAIL, () -> statistics(past)));
    }

    private void stationDetail(NBTTagCompound dock) {
        int inset = ListRow.TEXT_INSET, width = DETAIL - 2 * inset;
        String position = tr("station_position", dock.getInteger("Dimension"), coordinates(dock));
        String load = tr(
            "load_detail",
            dock.getInteger("Running"),
            dock.getInteger("Waiting"),
            dock.getInteger("Blocked"));
        detail.child(
            new ParentWidget<>().size(DETAIL, 38)
                .background(AE2PanelPainter.well(this, DETAIL))
                .child(label(position, inset, 4, width))
                .child(label(load, inset, 22, width)));
    }

    private void cpuDetail(NBTTagCompound row, int index) {
        detail.child(label(cpuName(row, index), 0, 46, DETAIL))
            .child(caption(tr(row.getBoolean("Busy") ? "busy" : "idle") + "  " + progress(row), 0, 64, DETAIL))
            .child(label(tr("bytes", row.getLong("Bytes")), 0, 82, DETAIL))
            .child(label(tr("coprocessors", row.getInteger("CoProcessors")), 0, 100, DETAIL))
            .child(label(row.getString("Identity"), 0, 118, DETAIL));
        NBTTagCompound order = view.assigned(index);
        if (order != null) detail.child(machine(order, DETAIL).pos(0, 142))
            .child(player(order, DETAIL).pos(0, 164))
            .child(button("details", 0, 246, DETAIL, () -> openDetails(order)));
    }

    private void openDetails(NBTTagCompound row) {
        pages.open(Tab.DETAILS, section -> {
            section.child(machine(row, DETAIL).pos(0, 0))
                .child(player(row, DETAIL).pos(0, 20))
                .child(label(number(row), 0, 41, DETAIL))
                .child(liveLabel(() -> taskStatus(live(row)), 60))
                .child(
                    label(
                        tr("mode", tr(row.getBoolean("Build") ? "build" : "craft"), row.getInteger("Copies")),
                        0,
                        79,
                        DETAIL))
                .child(liveLabel(() -> orderTime(row), 98))
                .child(label(tr("target", row.getInteger("Dimension"), coordinates(row)), 0, 117, DETAIL))
                .child(reason(row, 137, 48))
                .child(button("record", 0, 198, 82, () -> openRecord(row)))
                .child(button("position", 86, 198, 82, () -> openPosition(row)))
                .child(
                    button(
                        "materials",
                        0,
                        222,
                        DETAIL,
                        () -> StationMaterials.open(window, List.of(live(row)), () -> view))
                            .available(() -> row.hasKey("Items")));
        });
    }

    private void openPosition(NBTTagCompound row) {
        pages.open(Tab.POSITION, section -> {
            int[] bounds = row.getIntArray("Bounds");
            int x = row.getInteger("X"), y = row.getInteger("Y"), z = row.getInteger("Z");
            section.child(machine(row, DETAIL).pos(0, 0))
                .child(label(number(row), 0, 21, DETAIL))
                .child(description(tr("target", row.getInteger("Dimension"), coordinates(row)), 46, 32))
                .child(description(tr("chunk", x >> 4, z >> 4), 82, 32));
            if (bounds.length == 6) {
                section.child(description(tr("minimum", x + bounds[0], y + bounds[1], z + bounds[2]), 118, 32))
                    .child(description(tr("maximum", x + bounds[3], y + bounds[4], z + bounds[5]), 154, 32));
            }
            section.child(button("zoom", 0, 222, DETAIL, () -> openPreview(row)).available(() -> row.hasKey("Plan")));
        });
    }

    private void openPreview(NBTTagCompound row) {
        ProjectorPlan plan = StationView.plan(row);
        if (plan == null) return;
        pages.open(
            Tab.PREVIEW,
            section -> section.child(StationWidgets.preview(plan, StationPages.WIDTH, 240))
                .child(machine(row, 169).pos(122, 248))
                .child(player(row, 129).pos(297, 248)));
    }

    private void openRecord(NBTTagCompound row) {
        pages.open(
            Tab.RECORD,
            section -> section.child(machine(row, DETAIL).pos(0, 0))
                .child(player(row, DETAIL).pos(0, 20))
                .child(label(number(row), 0, 41, DETAIL))
                .child(liveLabel(() -> orderTime(row), 60))
                .child(reason(row, 82, 104))
                .child(button("details", 0, 198, 82, () -> openDetails(row)))
                .child(
                    button(
                        "materials",
                        86,
                        198,
                        82,
                        () -> StationMaterials.open(window, List.of(live(row)), () -> view))
                            .available(() -> row.hasKey("Items")))
                .child(button("timeline", 0, 222, DETAIL, () -> management.timeline(live(row)))));
    }

    private void statistics(List<NBTTagCompound> history) {
        pages.open(Tab.STATISTICS, section -> {
            section.child(label(tr("statistics"), 0, 2, StationPages.WIDTH));
            var list = StationManagement.list(section, 189, 47, 21);
            long total = 0;
            int timed = 0;
            for (NBTTagCompound owner : view.players()) {
                List<NBTTagCompound> jobs = owned(history, owner);
                if (jobs.isEmpty()) continue;
                long elapsed = 0;
                int known = 0;
                for (NBTTagCompound job : jobs) {
                    long ticks = job.getLong("Elapsed");
                    if (ticks < 0) continue;
                    elapsed += ticks;
                    known++;
                }
                timed += known;
                total += elapsed;
                list.child(
                    new ParentWidget<>().size(410, 21)
                        .child(player(owner, 184).pos(3, 2))
                        .child(label(tr("jobs", jobs.size()), 196, 5, 106))
                        .child(label(duration(known == 0 ? -1 : elapsed), 310, 5, 96)));
            }
            section.child(caption(tr("summary", history.size(), timed, duration(total)), 0, 23, StationPages.WIDTH));
        });
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        NBTTagCompound next = sync.snapshot();
        if (snapshot != next) {
            if (snapshot != null
                && (!next.getBoolean("Allowed") || snapshot.getBoolean("Admin") && !next.getBoolean("Admin"))) {
                window.close();
                pages.reset();
            }
            NBTTagCompound previous = snapshot;
            snapshot = next;
            boolean orders = previous == null || previous.getTag("Orders") != next.getTag("Orders");
            boolean history = previous == null || previous.getTag("History") != next.getTag("History");
            boolean cpus = previous == null || previous.getTag("Cpus") != next.getTag("Cpus");
            boolean hosts = previous == null || previous.getTag("Hosts") != next.getTag("Hosts")
                || previous.getInteger("HostPage") != next.getInteger("HostPage")
                || previous.getInteger("HostPages") != next.getInteger("HostPages");
            // The totals include processors beyond the visible CPU list.
            if (orders || history
                || cpus
                || hosts
                || previous.getInteger("CpuBusy") != next.getInteger("CpuBusy")
                || previous.getInteger("CpuTotal") != next.getInteger("CpuTotal")) {
                view = new StationView(snapshot);
                if (focusTask != 0 && snapshot.getBoolean("Allowed")) focusDeployment();
                if (hosts && pages.current() == Tab.PROCESSORS) pages.refreshCurrent();
            }
            // A busy CPU should not recreate the history rows under the mouse.
            refresh |= previous == null || previous.getBoolean("Allowed") != next.getBoolean("Allowed")
                || !previous.getString("State")
                    .equals(next.getString("State"))
                || switch (page) {
                case ORDERS -> orders;
                case HISTORY -> history;
                case PLAYERS -> orders || history;
                case NETWORK -> cpus || orders || previous.getTag("Dock") != next.getTag("Dock");
                };
            if (!refresh && tasks() && current != null) elapsed = orderTime(current);
        }
        if (rebuild) build();
        if (refresh) refreshEntries();
        if (pages.current() != Tab.PROCESSORS) sync.hostPage(-1);
        pages.update();
    }

    @Override
    public boolean onKeyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (Keyboard.isRepeatEvent()) return true;
            if (getContext().isFocused()) {
                super.onKeyPressed(typedChar, keyCode);
                return true;
            }
            if (pages.back()) return true;
            if (!isMainPanel()) {
                closeIfOpen();
                return true;
            }
        }
        return super.onKeyPressed(typedChar, keyCode);
    }

    @Override
    public void onClose() {
        window.close();
        super.onClose();
        if (changedTheme) ConfigRegistry.save(ClientConfig.class);
    }
}
