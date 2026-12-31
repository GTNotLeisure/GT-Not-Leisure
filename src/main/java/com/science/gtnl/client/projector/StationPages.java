package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.button;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.widget.ParentWidget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationPages {

    static final int SIDE = 168, WIDTH = 426, HEIGHT = 266, FOOT = HEIGHT - 20;

    static final int REPORT_WIDTH = 332, REPORT_HEIGHT = 214, REPORT_FOOT = REPORT_HEIGHT - 20;

    public enum Tab {

        DETAILS,
        POSITION,
        RECORD,
        PREVIEW,
        MANAGE,
        SETTINGS,
        CANCEL,
        DELEGATE,
        ACTIVITY,
        PROCESSORS,
        BATCH,
        CONFIRM,
        TIMELINE,
        MATERIALS,
        USAGE,
        STATISTICS,
        TIMINGS;

        boolean wide() {
            return switch (this) {
                case DETAILS, POSITION, RECORD, MANAGE, SETTINGS, CANCEL, DELEGATE, ACTIVITY -> false;
                default -> true;
            };
        }
    }

    private record Entry(Tab tab, Consumer<ParentWidget<?>> layout) {}

    private final List<Entry> history = new ArrayList<>();
    private ParentWidget<?> body;
    private boolean dirty;
    private Runnable refresh;
    private final int width;
    private int height, scroll;
    private final boolean report;

    public StationPages() {
        width = WIDTH;
        height = HEIGHT;
        report = false;
    }

    StationPages(int reportHeight) {
        width = REPORT_WIDTH;
        height = reportHeight;
        report = true;
    }

    void attachReport(ModularPanel panel) {
        panel.size(width + 14, height + 14);
        attach(panel, 7, 7);
    }

    int scroll() {
        return scroll;
    }

    void rememberScroll(int value) {
        scroll = value;
    }

    void resizeReport(int height) {
        if (this.height == height) return;
        this.height = height;
        body.height(height);
        body.getPanel()
            .height(height + 14);
        dirty = true;
    }

    void attach(ModularPanel panel, int left, int top) {
        body = new ParentWidget<>().size(width, height)
            .pos(left, top);
        panel.child(body);
        dirty = true;
    }

    Tab current() {
        return history.isEmpty() ? null
            : history.get(history.size() - 1)
                .tab();
    }

    boolean wide() {
        return !history.isEmpty() && current().wide();
    }

    void open(Tab tab, Consumer<ParentWidget<?>> layout) {
        // Cross-links between details and receipts must not grow the back stack.
        for (int i = 0; i < history.size(); i++) {
            if (history.get(i)
                .tab() != tab) continue;
            history.subList(i, history.size())
                .clear();
            break;
        }
        history.add(new Entry(tab, layout));
        dirty = true;
    }

    boolean back() {
        if (history.isEmpty()) return false;
        history.remove(history.size() - 1);
        dirty = true;
        return true;
    }

    void refreshCurrent() {
        dirty = true;
    }

    void selectionChanged() {
        if (history.isEmpty()) return;
        switch (history.get(0)
            .tab()) {
            case SETTINGS, BATCH, STATISTICS, MATERIALS -> {}
            default -> reset();
        }
    }

    void reset() {
        if (history.isEmpty()) return;
        history.clear();
        dirty = true;
    }

    void onRefresh(Runnable refresh) {
        this.refresh = refresh;
    }

    // Rebuild after input dispatch so a click never disposes its own widget.
    void update() {
        if (refresh != null) refresh.run();
        if (!dirty) return;
        dirty = false;
        body.removeAll();
        body.setEnabled(!history.isEmpty());
        if (!history.isEmpty()) {
            if (wide()) body.getContext()
                .removeFocus();
            int span = wide() ? width : SIDE;
            ParentWidget<?> page = new ParentWidget<>().size(span, height)
                .pos(width - span, 0);
            history.get(history.size() - 1)
                .layout()
                .accept(page);
            if (!report) page.child(button("back", 0, FOOT, wide() ? 116 : SIDE, this::back));
            body.child(page);
        }
        body.scheduleResize();
    }
}
