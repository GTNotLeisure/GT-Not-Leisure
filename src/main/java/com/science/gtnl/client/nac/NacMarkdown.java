package com.science.gtnl.client.nac;

import java.util.Map;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.NotNull;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.Icon;
import com.cleanroommc.modularui.drawable.text.RichText;
import com.cleanroommc.modularui.drawable.text.TextRenderer;

public class NacMarkdown {

    private static final int CODE_BACKGROUND = 0xff1c2132;

    public static void render(RichText rich, String text, int width, Map<Integer, IDrawable> icons) {
        int start = 0;
        while (start < text.length()) {
            int end = lineEnd(text, start);
            int fence = fenceLength(text, start, end);
            if (fence >= 3) {
                int body = Math.min(end + 1, text.length());
                int close = body;
                while (close < text.length()) {
                    int next = lineEnd(text, close);
                    int ticks = fenceLength(text, close, next);
                    if (ticks >= fence && text.substring(close + ticks, next)
                        .isBlank()) break;
                    close = next + 1;
                }
                close = Math.min(close, text.length());
                String code = text.substring(body, close);
                if (code.endsWith("\n")) code = code.substring(0, code.length() - 1);
                codeBlock(
                    rich,
                    text.substring(start + fence, end)
                        .strip(),
                    code,
                    width);
                start = lineEnd(text, close) + 1;
            } else {
                prose(rich, text, start, end, width, icons);
                start = end + 1;
            }
        }
    }

    private static int lineEnd(String text, int start) {
        int end = text.indexOf('\n', start);
        return end < 0 ? text.length() : end;
    }

    private static int fenceLength(String text, int start, int end) {
        int i = start;
        while (i < end && text.charAt(i) == '`') i++;
        return i - start;
    }

    private static void prose(RichText rich, String text, int start, int end, int width,
        Map<Integer, IDrawable> icons) {
        if (start == end) {
            rich.spaceLine(4);
            return;
        }
        int hashes = start;
        while (hashes < end && text.charAt(hashes) == '#') hashes++;
        boolean heading = hashes > start && hashes - start <= 6 && hashes < end && text.charAt(hashes) == ' ';
        if (heading) start = hashes + 1;
        if (text.startsWith("- ", start) || text.startsWith("* ", start)) {
            rich.add("• ");
            start += 2;
        }
        boolean bold = false;
        int plain = start;
        for (int i = start; i < end;) {
            boolean ticks = text.charAt(i) == '`';
            boolean emphasis = text.startsWith("**", i);
            IDrawable icon = icons.get(i);
            if (!ticks && !emphasis && icon == null) {
                i++;
                continue;
            }
            addText(rich, text, plain, i, heading || bold);
            if (ticks) {
                int stop = text.indexOf('`', i + 1);
                if (stop < 0 || stop > end) stop = end;
                codeLines(rich, text.substring(i + 1, stop), width, false);
                i = Math.min(end, stop + 1);
            } else if (emphasis) {
                bold = !bold;
                i += 2;
            } else {
                rich.add(
                    icon.asIcon()
                        .size(12));
                plain = i;
                i++;
                continue;
            }
            plain = i;
        }
        addText(rich, text, plain, end, heading || bold);
        rich.newLine();
    }

    private static void addText(RichText rich, String value, int from, int to, boolean bold) {
        if (from < to) rich.add((bold ? "§f§l" : "") + value.substring(from, to) + (bold ? "§r" : ""));
    }

    private static void codeBlock(RichText rich, String language, String code, int width) {
        FontRenderer font = TextRenderer.getFontRenderer();
        String copy = StatCollector.translateToLocal("gtnl.nac.chat.copy");
        int button = Math.min(width / 2, font.getStringWidth(copy) + 8);
        int title = width - button;
        rich.add(tile(font.trimStringToWidth(language, Math.max(0, title - 6)), title, 0xffa5b6ce));
        rich.add(new CopyCode(code, copy, button))
            .newLine();
        for (String line : code.split("\n", -1)) codeLines(rich, line.replace("\t", "    "), width, true);
    }

    private static void codeLines(RichText rich, String value, int width, boolean block) {
        FontRenderer font = TextRenderer.getFontRenderer();
        int start = 0;
        do {
            int end = start, pixels = 0;
            while (end < value.length()) {
                int next = value.offsetByCodePoints(end, 1);
                int glyph = Math.max(1, font.getStringWidth(value.substring(end, next)));
                if (end > start && pixels + glyph > width - 6) break;
                pixels += glyph;
                end = next;
            }
            rich.add(tile(value.substring(start, end), block ? width : Math.min(width, pixels + 6), 0xffe1dfed));
            if (block || end < value.length()) rich.newLine();
            start = end;
        } while (start < value.length());
    }

    private static Icon tile(String text, int width, int color) {
        IDrawable drawable = (context, x, y, w, h, theme) -> {
            GuiDraw.drawRect(x, y, w, h, CODE_BACKGROUND);
            TextRenderer.getFontRenderer()
                .drawString(text, x + 3, y + 2, color);
        };
        return drawable.asIcon()
            .size(width, 12);
    }

    private static class CopyCode extends Icon implements Interactable {

        private final String code;

        private CopyCode(String code, String label, int width) {
            super(tile(label, width, 0xff88c9d5));
            size(width, 12);
            this.code = code;
        }

        @Override
        public @NotNull Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            GuiScreen.setClipboardString(code);
            return Result.SUCCESS;
        }
    }
}
