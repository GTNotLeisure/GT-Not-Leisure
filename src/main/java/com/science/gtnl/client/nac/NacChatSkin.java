package com.science.gtnl.client.nac;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.drawable.text.TextRenderer;

import gregtech.api.modularui2.GTGuiTextures;

public class NacChatSkin {

    static final int SCREEN_INSET = 8;
    static final int SCREEN_TOP = 25;
    static final int COMPOSER_TOP_FROM_BOTTOM = 68;
    private static final int SCREEN_BORDER = 2;

    static IDrawable sendIcon(BooleanSupplier stop) {
        IDrawable arrow = GTGuiTextures.TT_OVERLAY_BUTTON_ARROW_BLUE_UP.asIcon()
            .size(14);
        IDrawable square = GuiTextures.STOP.asIcon()
            .size(10);
        return (context, x, y, w, h, theme) -> (stop.getAsBoolean() ? square : arrow).draw(context, x, y, w, h, theme);
    }

    private static final IDrawable FRAME = tiles("nanochip_default_large", 600, 306, 84);
    public static final IDrawable COMPOSER = (context, x, y, w, h, theme) -> {
        GuiDraw.drawRect(x, y, w, h, 0xff141727);
        GuiDraw.drawRect(x, y, w, 1, 0xff343c55);
    };
    public static final IDrawable RESIZE_GRIP = (context, x, y, w, h, theme) -> {
        for (int length = 2; length <= 8; length += 3) {
            for (int i = 0; i < length; i++) {
                GuiDraw.drawRect(x + w - 2 - i, y + h - length - 1 + i, 1, 1, 0xff9aa6bc);
            }
        }
    };
    public static final IDrawable PANEL = (context, x, y, w, h, theme) -> {
        FRAME.draw(context, x, y, w, h, theme);
        int frameInset = SCREEN_INSET - SCREEN_BORDER;
        GTGuiTextures.PICTURE_SCREEN_BLACK
            .draw(context, x + frameInset, y + SCREEN_TOP - SCREEN_BORDER, w - 2 * frameInset, h - 37, theme);
        COMPOSER.draw(context, x + SCREEN_INSET, y + h - COMPOSER_TOP_FROM_BOTTOM, w - 2 * SCREEN_INSET, 52, theme);
    };
    public static final IDrawable TOOLTIP = (context, x, y, w, h, theme) -> {
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, 0xff100c18);
        GuiDraw.drawTooltipBackground(null, List.of(), x + 4, y + 4, w - 8, h - 8, null);
    };
    public static final IDrawable BUBBLE = tiles("nanochip_nameplate", 144, 24, 4);
    public static final IDrawable DROPDOWN = GuiTextures.MENU_BACKGROUND.withColorOverride(0xff424c69);
    public static final IDrawable EFFORT_TRACK = (context, x, y, w, h, theme) -> {
        GTGuiTextures.BUTTON_NANOCHIP_PRESSED.draw(context, x, y, w, h, theme);
        int middle = y + h / 2;
        Gui.drawRect(x + 3, middle - 1, x + w - 3, middle + 1, 0xff697792);
    };

    private static IDrawable tiles(String name, int width, int height, int border) {
        ResourceLocation texture = new ResourceLocation("gregtech", "textures/gui/background/" + name + ".png");
        return (context, x, y, w, h, theme) -> {
            int edge = Math.min(border, Math.min(w, h) / 2);
            for (int dy = 0; dy < h;) {
                int v = sample(dy, h, height, edge);
                int sh = span(dy, h, height, edge);
                for (int dx = 0; dx < w;) {
                    int u = sample(dx, w, width, edge);
                    int sw = span(dx, w, width, edge);
                    GuiDraw.drawTexture(texture, x + dx, y + dy, sw, sh, u, v, width, height);
                    dx += sw;
                }
                dy += sh;
            }
        };
    }

    private static int sample(int pos, int size, int source, int edge) {
        if (pos < edge) return pos;
        if (pos >= size - edge) return source - size + pos;
        return edge + (pos - edge) % (source - 2 * edge);
    }

    private static int span(int pos, int size, int source, int edge) {
        if (pos < edge) return edge - pos;
        if (pos >= size - edge) return size - pos;
        return Math.min(size - edge - pos, source - edge - sample(pos, size, source, edge));
    }

    public static IDrawable contextRing(DoubleSupplier fraction) {
        return (context, x, y, w, h, theme) -> {
            int side = Math.max(1, Math.min(w, h) - 1);
            int total = 4 * side;
            int used = (int) Math.ceil(Math.min(1, Math.max(0, fraction.getAsDouble())) * total);
            for (int i = 0; i < total; i++) {
                int along = i % side;
                int dx = switch (i / side) {
                    case 0 -> along;
                    case 1 -> side;
                    case 2 -> side - along;
                    default -> 0;
                };
                int dy = switch (i / side) {
                    case 0 -> 0;
                    case 1 -> along;
                    case 2 -> side;
                    default -> side - along;
                };
                Gui.drawRect(x + dx, y + dy, x + dx + 1, y + dy + 1, i < used ? 0xff47d2d7 : 0xff868d9c);
            }
        };
    }

    public static IDrawable contextLabel(Supplier<String> label, DoubleSupplier fraction) {
        IDrawable ring = contextRing(fraction);
        return (context, x, y, w, h, theme) -> {
            FontRenderer font = TextRenderer.getFontRenderer();
            int size = font.FONT_HEIGHT - 1;
            int top = y + (h - size + 1) / 2;
            int ringX = x + w - size - 2;
            int available = Math.max(0, ringX - x - 5);
            String value = label.get();
            if (font.getStringWidth(value) > available) {
                value = font.trimStringToWidth(value, available - font.getStringWidth("…")) + "…";
            }
            font.drawString(
                value,
                ringX - 3 - font.getStringWidth(value),
                top,
                theme.getTextColor(),
                theme.getTextShadow());
            ring.draw(context, ringX, top, size, size, theme);
        };
    }
}
