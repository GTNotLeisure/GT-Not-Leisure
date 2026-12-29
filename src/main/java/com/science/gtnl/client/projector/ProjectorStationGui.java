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
import com.gtnllib.gui.widget.PageTabs;
import com.gtnllib.gui.widget.SearchInputWidget;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.StationControls.Action;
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
    private static final int LIST = 252, DETAIL = 168, TAB_X = WIDTH - AE2Theme.PAGE_TAB_SIZE;
    private final StationWindows windows = new StationWindows(this);
    private final ProjectorStationSync sync;
    private final StationManagement management;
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
    private int muted;
    private String elapsed = "";

    public ProjectorStationGui(ProjectorStationSync sync) {
        super("projector_station");
        this.sync = sync;
        management = new StationManagement(windows, sync, () -> view);
        size(WIDTH, HEIGHT);
        PanelScale.bindCentered(this, () -> ClientConfig.projector.guiScale);
        background(AE2PanelPainter.panelBackground(this, LEFT - 8, LEFT - 8)).disableHoverThemeBackground(true);
    }

    public static String tr(String suffix, Object... args) {
        String key = "gtnl.projector.station." + suffix;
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
        page = next;
        selected = null;
        query = search;
        ownOnly = false;
        rebuild = true;
    }

    private void build() {
        removeAll();
        theme = ScreenThemes.projector();
        getScreen().useTheme(theme);
        themeOverride(theme);
        windows.applyTheme(theme);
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
        buildBars();
        if (page == Page.NETWORK) {
            child(
                IKey.dynamic(() -> tr("load", view.load()))
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .size(LIST, 18)
                    .pos(LEFT, TOP));
        } else {
            child(new SearchInputWidget(tr(page == Page.PLAYERS ? "search_player" : "search"), () -> query, text -> {
                query = text;
                refresh = true;
                if (entries != null && entries.isValid()) entries.getScrollData()
                    .scrollTo(entries.getScrollArea(), 0);
            }).size(LIST, 18)
                .pos(LEFT, TOP));
        }
        child(caption(tr("head." + page), LEFT + 4, 48, 112));
        if (tasks()) child(caption(tr("owner"), LEFT + 113, 48, 65));
        child(caption(tr(page == Page.HISTORY ? "result" : "status"), LEFT + 184, 48, 66));
        entries = new GTNLListWidget<>().scrollDirection(new HandleScrollData(true).rows(32))
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .size(LIST, 209)
            .pos(LEFT, 62);
        entries.background(AE2PanelPainter.well(this, LIST - 14));
        child(entries);
        detail = new ParentWidget<>().size(DETAIL, 266)
            .pos(RIGHT, TOP);
        preview = new ParentWidget<>().size(DETAIL, 115)
            .pos(RIGHT, TOP + 19);
        child(detail);
        child(preview);
        shownPlan = null;
        if (page == Page.HISTORY || page == Page.PLAYERS) {
            child(
                button("statistics", LEFT, 275, 116, () -> statistics(page == Page.HISTORY ? shown : view.history())));
        } else if (page == Page.ORDERS) {
            child(
                button("totals", LEFT, 275, 116, () -> StationMaterials.open(windows, shown))
                    .available(() -> !shown.isEmpty()));
        }
        child(
            IKey.dynamic(() -> snapshot.getBoolean("Truncated") ? tr("limited") : tr("load", view.load()))
                .asWidget()
                .textAlign(Alignment.CenterRight)
                .size(132, 18)
                .pos(LEFT + 120, 276));
        rebuild = false;
        refresh = true;
    }

    private String state() {
        return tr("state." + (snapshot.hasKey("State") ? snapshot.getString("State") : "STARTING"));
    }

    private void buildBars() {
        VerticalButtonBar bar = new VerticalButtonBar().excludeAreaInRecipeViewer(false);
        IconSource[] icons = { AE2Icon.FILE, IconSource.of(new ItemStack(Items.skull, 1, 3)), AE2Icon.PROCESSOR,
            AE2Icon.SHIFT_BACKWARD };
        for (Page tab : Page.values()) bar
            .toggle(() -> icons[tab.ordinal()], () -> tr("page." + tab), () -> page == tab, () -> changePage(tab, ""));
        if (tasks()) bar.gap()
            .toggle(() -> AE2Icon.FILTER, () -> tr("mine"), () -> ownOnly, () -> {
                ownOnly = !ownOnly;
                refresh = true;
            });
        if (page == Page.ORDERS) {
            bar.button(() -> AE2Icon.FILE, () -> tr("batch"), () -> management.batch(shown));
        }
        if (page == Page.NETWORK) bar.gap().button(() -> AE2Icon.FILE,
            () -> tr("stations", snapshot.getInteger("Stations")), management::stations);
        child(bar.pos(0, TOP));
        Flow right = ProjectorWidgets.column()
            .width(AE2Theme.PAGE_TAB_SIZE)
            .coverChildrenHeight()
            .collapseDisabledChild()
            .childPadding(8)
            .pos(TAB_X, TOP);
        if (tasks()) {
            PageTabs tools = new PageTabs(() -> -1, index -> {
                switch (index) {
                    case 0 -> openDetails(current);
                    case 1 -> openPosition(current);
                    case 2 -> openRecord(current);
                    case 3 -> openPreview(current);
                    case 4 -> management.open(current);
                }
            }).excludeAreaInRecipeViewer(false);
            tools.tab(() -> AE2Icon.GEAR, () -> tr("details"));
            tools.tab(() -> AE2Icon.MOVE_TO, () -> tr("position"));
            tools.tab(() -> AE2Icon.FILE, () -> tr("record"));
            tools.tab(() -> AE2Icon.MAXIMIZE, () -> tr("zoom"))
                .available(() -> current != null && current.hasKey("Plan"));
            if (page == Page.ORDERS) tools.tab(() -> AE2Icon.PROCESSOR, () -> tr("manage"))
                .available(() -> current != null && current.getBoolean("Cancellable"));
            right.child(tools.setEnabledIf(widget -> current != null));
        }
        IconButton themeButton = ProjectorWidgets.mode(() -> AE2Icon.THEME, this::themeLabel, step -> {
            ClientConfig.projector.theme = ProjectorPlan.cycle(ClientConfig.projector.theme, step);
            changedTheme = true;
            rebuild = true;
        });
        IDrawable frame = AE2ButtonPainter.pageTab(themeButton, () -> AE2Icon.THEME, () -> false);
        themeButton.background(frame)
            .hoverBackground(frame);
        right.child(themeButton.size(AE2Theme.PAGE_TAB_SIZE, AE2Theme.PAGE_TAB_SIZE));
        child(right);
    }

    private String themeLabel() {
        String key = theme == null ? "gtnllib.widget_gallery.theme.plain" : PaletteThemes.configurationValue(theme);
        return StatCollector
            .translateToLocalFormatted(ProjectorGui.LANG + "theme", StatCollector.translateToLocal(key));
    }

    private String key(NBTTagCompound row, int index) {
        return switch (page) {
            case PLAYERS -> row.getString("Owner");
            case NETWORK -> row.getString("Identity").isEmpty() ? Integer.toString(index) : row.getString("Identity");
            default -> row.getString("Owner") + number(row);
        };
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
        String viewer = Minecraft.getMinecraft().thePlayer.getUniqueID()
            .toString();
        List<NBTTagCompound> rows = new ArrayList<>();
        for (NBTTagCompound row : sourceRows) {
            if (ownOnly && !viewer.equals(row.getString("Owner"))) continue;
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
            String empty = !snapshot.hasKey("State") || !"ONLINE".equals(snapshot.getString("State")) ? state()
                : !snapshot.getBoolean("Allowed") ? tr("denied") : tr("empty");
            entries.child(
                IKey.str(empty)
                    .asWidget()
                    .size(LIST - 14, 36)
                    .textAlign(Alignment.Center));
        }
        select(selectedIndex);
    }

    private void select(int index) {
        current = shown.isEmpty() ? null : shown.get(index);
        selected = current == null ? null : key(current, index);
        detail.removeAll();
        NBTTagCompound plan = current != null && tasks() && current.hasKey("Plan") ? current.getCompoundTag("Plan")
            : null;
        if (!Objects.equals(shownPlan, plan)) {
            preview.removeAll();
            shownPlan = plan;
            ProjectorPlan next = plan == null ? null : StationView.plan(current);
            if (next != null) preview.child(StationWidgets.preview(next, DETAIL, 115));
        }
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
        int width = LIST - 14;
        ParentWidget<?> content = new ParentWidget<>().size(width, 32);
        if (tasks()) {
            content.child(machine(row, 105).pos(4, 2))
                .child(player(row, 69).pos(111, 8))
                .child(label(number(row), 5, 18, 103))
                .child(label(status(row), 182, 4, 54))
                .child(caption(page == Page.HISTORY ? duration(row.getLong("Elapsed")) : progress(row), 182, 17, 54));
        } else if (page == Page.PLAYERS) {
            content.child(player(row, 147).pos(4, 8))
                .child(label(tr(row.getBoolean("Online") ? "online" : "offline"), 182, 10, 54));
        } else {
            NBTTagCompound order = view.assigned(index);
            content.child(label(cpuName(row, index), 5, 2, 165))
                .child(label(tr(row.getBoolean("Busy") ? "busy" : "idle"), 182, 4, 54))
                .child(caption(progress(row), 182, 17, 54));
            if (order != null) content.child(machine(order, 105).pos(4, 14))
                .child(player(order, 67).pos(111, 14));
            else content.child(caption(row.getLong("Bytes") + " B", 5, 16, 166));
        }
        ButtonWidget<?> button = new ButtonWidget<>().size(width, 32)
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
            ? "  " + tr("status.DELEGATED") : "";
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
            .child(row.getBoolean("CanDelegate") ? button("delegate", 86, 222, 82, () -> confirm(row, true))
                : button("record", 86, 222, 82, () -> openRecord(row)))
            .child(
                button(
                    "materials",
                    0,
                    246,
                    cancellable ? 82 : DETAIL,
                    () -> StationMaterials.open(windows, Collections.singletonList(row)))
                        .available(() -> row.hasKey("Items")));
        if (cancellable) detail.child(button("cancel", 86, 246, 82, () -> confirm(row, false)));
    }

    private void confirm(NBTTagCompound row, boolean delegating) {
        long task = row.getLong("Task");
        String permission = delegating ? "CanDelegate" : "Cancellable";
        boolean su = delegating && !snapshot.getString("SU").isEmpty();
        int width = su ? 350 : 290;
        int bottom = su ? 157 : delegating ? 126 : 86;
        int buttonWidth = su ? 108 : 132;
        BooleanSupplier valid = () -> view.order(task) != null && view.order(task).getBoolean(permission);
        windows.open(width, bottom + 30, window -> {
            window.child(machine(row, width - 46).pos(9, 7))
                .child(label(number(row), 10, 28, width - 22))
                .child(
                    IKey.str(tr(delegating ? "delegate_hint" : "cancel_hint"))
                        .asWidget()
                        .textAlign(Alignment.CenterLeft)
                        .size(width - 22, su ? 60 : bottom - 50)
                        .pos(10, 43))
                .child(button("back", 9, bottom, buttonWidth, window::closeIfOpen))
                .child(
                    button(delegating ? "confirm_delegate" : "confirm_cancel", su ? 121 : 148, bottom, buttonWidth, () -> {
                        if (delegating) sync.delegate(task, false);
                        else sync.cancel(task);
                        window.closeIfOpen();
                    }).available(valid));
            if (su) window.child(
                IKey.dynamic(() -> snapshot.hasKey("SU") ? tr("su." + snapshot.getString("SU")) : "")
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .size(width - 22, 46)
                    .pos(10, 104))
                .child(button("su.delegate", 233, bottom, buttonWidth, () -> {
                    sync.delegate(task, true);
                    window.closeIfOpen();
                }).available(() -> "ready".equals(snapshot.getString("SU")) && valid.getAsBoolean()));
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
            .child(caption(tr(row.getBoolean("Online") ? "online" : "offline"), 0, 24, DETAIL))
            .child(label(tr("count", active.size(), past.size()), 0, 46, DETAIL))
            .child(label(tr("quota", snapshot.getInteger("PersonalLimit"), snapshot.getInteger("SharedLimit")), 0, 68, DETAIL))
            .child(button("page.ORDERS", 0, 198, DETAIL, () -> changePage(Page.ORDERS, "@" + StationView.name(row))))
            .child(button("page.HISTORY", 0, 222, DETAIL, () -> changePage(Page.HISTORY, "@" + StationView.name(row))))
            .child(button("statistics", 0, 246, DETAIL, () -> statistics(past)));
    }

    private void cpuDetail(NBTTagCompound row, int index) {
        detail.child(label(cpuName(row, index), 0, 0, DETAIL))
            .child(caption(tr(row.getBoolean("Busy") ? "busy" : "idle") + "  " + progress(row), 0, 20, DETAIL))
            .child(label(tr("bytes", row.getLong("Bytes")), 0, 40, DETAIL))
            .child(label(tr("coprocessors", row.getInteger("CoProcessors")), 0, 58, DETAIL))
            .child(label(tr("stations", snapshot.getInteger("Stations")), 0, 144, DETAIL))
            .child(label(row.getString("Identity"), 0, 163, DETAIL));
        NBTTagCompound order = view.assigned(index);
        if (order != null) detail.child(machine(order, DETAIL).pos(0, 86))
            .child(player(order, DETAIL).pos(0, 110))
            .child(button("details", 0, 246, DETAIL, () -> openDetails(order)));
    }

    private void openDetails(NBTTagCompound row) {
        windows.open(328, 176, window -> {
            window.child(machine(row, 193).pos(9, 7))
                .child(player(row, 94).pos(207, 7))
                .child(label(number(row), 10, 31, 303))
                .child(label(taskStatus(row), 10, 50, 303))
                .child(
                    label(
                        tr("mode", tr(row.getBoolean("Build") ? "build" : "craft"), row.getInteger("Copies")),
                        10,
                        69,
                        303))
                .child(label(orderTime(row), 10, 88, 303))
                .child(label(tr("target", row.getInteger("Dimension"), coordinates(row)), 10, 107, 303))
                .child(label(row.hasKey("Reason") ? StationView.reason(row) : "", 10, 126, 303))
                .child(button("record", 9, 145, 100, () -> openRecord(row)))
                .child(button("position", 114, 145, 100, () -> openPosition(row)))
                .child(
                    button(
                        "materials",
                        219,
                        145,
                        100,
                        () -> StationMaterials.open(windows, Collections.singletonList(row)))
                            .available(() -> row.hasKey("Items")));
        });
    }

    private void openPosition(NBTTagCompound row) {
        int[] bounds = row.getIntArray("Bounds");
        boolean hasBounds = bounds.length == 6;
        int height = hasBounds ? 150 : 112;
        windows.open(292, height, window -> {
            window.child(machine(row, 247).pos(9, 7))
                .child(label(tr("target", row.getInteger("Dimension"), coordinates(row)), 10, 35, 270))
                .child(label(tr("chunk", row.getInteger("X") >> 4, row.getInteger("Z") >> 4), 10, 54, 270));
            if (hasBounds) {
                int x = row.getInteger("X"), y = row.getInteger("Y"), z = row.getInteger("Z");
                window.child(label(tr("minimum", x + bounds[0], y + bounds[1], z + bounds[2]), 10, 73, 270))
                    .child(label(tr("maximum", x + bounds[3], y + bounds[4], z + bounds[5]), 10, 92, 270));
            }
            window.child(button("zoom", 9, height - 32, 274, () -> openPreview(row)).available(() -> row.hasKey("Plan")));
        });
    }

    private void openPreview(NBTTagCompound row) {
        ProjectorPlan plan = StationView.plan(row);
        if (plan == null) return;
        windows.open(
            440,
            282,
            window -> window.child(machine(row, 268).pos(9, 6))
                .child(player(row, 126).pos(280, 6))
                .child(
                    StationWidgets.preview(plan, 422, 245)
                        .pos(9, 26)));
    }

    private void openRecord(NBTTagCompound row) {
        windows.open(
            328,
            172,
            window -> window.child(machine(row, 193).pos(9, 7))
                .child(player(row, 94).pos(207, 7))
                .child(label(number(row), 10, 30, 305))
                .child(label(orderTime(row), 10, 47, 305))
                .child(
                    IKey.str(StationView.reason(row))
                        .asWidget()
                        .textAlign(Alignment.CenterLeft)
                        .size(304, 43)
                        .pos(10, 66))
                .child(button("timeline", 9, 141, 310, () -> management.timeline(row)))
                .child(button("details", 9, 117, 152, () -> openDetails(row)))
                .child(
                    button(
                        "materials",
                        167,
                        117,
                        152,
                        () -> StationMaterials.open(windows, Collections.singletonList(row)))
                            .available(() -> row.hasKey("Items"))));
    }

    private void statistics(List<NBTTagCompound> history) {
        windows.open(304, 206, window -> {
            window.child(label(tr("statistics"), 8, 8, 264));
            ListWidget<IWidget, ?> list = new GTNLListWidget<>().scrollDirection(new HandleScrollData(true).rows(21))
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .size(288, 147)
                .pos(8, 49);
            list.background(AE2PanelPainter.well(window, 274));
            window.child(list);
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
                    new ParentWidget<>().size(272, 21)
                        .child(player(owner, 125).pos(3, 2))
                        .child(label(tr("jobs", jobs.size()), 132, 5, 58))
                        .child(label(duration(known == 0 ? -1 : elapsed), 191, 5, 78)));
            }
            window.child(caption(tr("summary", history.size(), timed, duration(total)), 9, 28, 286));
        });
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        NBTTagCompound next = sync.snapshot();
        if (snapshot != next) {
            if (snapshot != null
                && (!next.getBoolean("Allowed") || snapshot.getBoolean("Admin") && !next.getBoolean("Admin")))
                windows.closeWindows();
            boolean sameLists = snapshot != null && next.hasKey("Orders")
                && snapshot.getTag("Orders") == next.getTag("Orders")
                && snapshot.getTag("History") == next.getTag("History")
                && snapshot.getTag("Cpus") == next.getTag("Cpus")
                && snapshot.getInteger("Stations") == next.getInteger("Stations");
            snapshot = next;
            if (!sameLists) {
                view = new StationView(snapshot);
                refresh = true;
            } else if (tasks() && current != null) elapsed = orderTime(current);
        }
        if (rebuild) build();
        if (refresh) refreshEntries();
    }

    @Override
    public boolean onKeyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (Keyboard.isRepeatEvent() || windows.escape()) return true;
            if (getContext().isFocused()) {
                super.onKeyPressed(typedChar, keyCode);
                return true;
            }
        }
        return super.onKeyPressed(typedChar, keyCode);
    }

    @Override
    public void onClose() {
        super.onClose();
        if (changedTheme) ConfigRegistry.save(ClientConfig.class);
    }
}
