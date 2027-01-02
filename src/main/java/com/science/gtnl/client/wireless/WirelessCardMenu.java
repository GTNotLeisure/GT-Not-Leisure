package com.science.gtnl.client.wireless;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widget.sizer.Area;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.IconSource;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectLists;

@SideOnly(Side.CLIENT)
public class WirelessCardMenu extends ModularPanel {

    public static final String NAME = WirelessCardGui.NAME + "_menu";
    private static final int ROW = 18, GAP = 5, EDGE = 2, FOOT = 4, LABEL = 21, ICON = 2, TAIL = 5, MARGIN = 2;

    private Flow options;

    public record Item(@Nullable IconSource icon, String label, String tail, @Nullable Runnable action,
        List<Item> options) {

        public static Item of(IconSource icon, String key, Runnable action) {
            return new Item(icon, WirelessCardGui.tr(key), "", action, ObjectLists.emptyList());
        }
    }

    public WirelessCardMenu(WirelessCardGui owner, List<Item> items, int x, int top, boolean hanging) {
        this(owner, items, x, top, hanging, 0);
    }

    public WirelessCardMenu(WirelessCardGui owner, List<Item> items, int x, int top, boolean hanging, int minimum) {
        super(NAME);
        fullScreenInvisible();
        themeOverride(owner.themeId());
        Area screen = owner.getScreen()
            .getScreenArea();
        int width = Math.max(minimum, width(items)), height = height(items);
        int left = Math.max(MARGIN, Math.min(hanging ? x - width : x, screen.width - width - MARGIN));
        int y = Math.max(MARGIN, Math.min(top, screen.height - height - MARGIN));
        child(
            column(items, width).pos(left, y)
                .size(width, height));
        int at = y + EDGE;
        for (Item item : items) {
            if (item != null && !item.options()
                .isEmpty()) addOptions(item, left, width, at, screen);
            at += item == null ? GAP : ROW;
        }
    }

    private void addOptions(Item item, int left, int width, int y, Area screen) {
        int wide = width(item.options()), tall = height(item.options());
        int side = left + width - EDGE + wide > screen.width ? left - wide + EDGE : left + width - EDGE;
        options = column(item.options(), wide);
        options.pos(side, Math.max(MARGIN, Math.min(y - EDGE, screen.height - tall - MARGIN)))
            .size(wide, tall)
            .setEnabled(false);
        child(options);
    }

    private static int width(List<Item> items) {
        int width = 0;
        for (Item item : items) {
            if (item == null) continue;
            int tail = item.options()
                .isEmpty()
                    ? item.tail()
                        .isEmpty() ? 0 : WirelessCardPane.textWidth(item.tail()) + 12
                    : 16;
            width = Math.max(width, WirelessCardPane.textWidth(item.label()) + tail + 30);
        }
        return width;
    }

    private static int height(List<Item> items) {
        int height = EDGE + FOOT;
        for (Item item : items) height += item == null ? GAP : ROW;
        return height;
    }

    private Flow column(List<Item> items, int width) {
        Flow column = Flow.column()
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .padding(EDGE, EDGE, EDGE, FOOT);
        column.background(AE2PanelPainter.panelBackground(column, 0, 0));
        for (Item item : items) column
            .child(item == null ? new Gap().size(width - 2 * EDGE, GAP) : new Row(item).size(width - 2 * EDGE, ROW));
        return column;
    }

    private void choose(Item item) {
        if (item.action() == null) {
            options.setEnabled(!options.isEnabled());
            return;
        }
        closeIfOpen();
        item.action()
            .run();
    }

    @Override
    public boolean isDraggable() {
        return false;
    }

    @Override
    public boolean closeOnOutOfBoundsClick() {
        return true;
    }

    @Override
    public boolean onKeyPressed(char character, int key) {
        if (key != Keyboard.KEY_ESCAPE) return super.onKeyPressed(character, key);
        closeIfOpen();
        return true;
    }

    private static class Gap extends Widget<Gap> {

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin.of(this)
                .separator(2, 1, getArea().width - 4);
        }
    }

    private class Row extends ButtonWidget<Row> {

        private final Item item;

        private Row(Item item) {
            this.item = item;
            invisible();
            onMousePressed(button -> {
                if (button != 0) return false;
                choose(item);
                return true;
            });
        }

        @Override
        public void draw(@NotNull ModularGuiContext context, @NotNull WidgetThemeEntry<?> widgetTheme) {
            WirelessCardSkin skin = WirelessCardSkin.of(this);
            int width = getArea().width;
            boolean opens = item.action() == null, lit = isHovering() || opens && options.isEnabled();
            if (lit) skin.row(0, 0, width, ROW, true);
            int ink = lit ? skin.highlightText : skin.panelText;
            if (item.icon() != null) item.icon()
                .drawIcon(context, widgetTheme.getTheme(), skin.look, ICON, 1, true);
            skin.label(item.label(), LABEL, 5, ink);
            if (opens) skin.caret(width - TAIL - 3, 6, false, ink);
            else if (!item.tail()
                .isEmpty()) skin.label(item.tail(), width - TAIL - skin.width(item.tail()), 5, ink);
        }
    }
}
