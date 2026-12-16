package com.science.gtnl.client.nac;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.client.gui.Gui;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IGuiAction;
import com.cleanroommc.modularui.drawable.text.TextRenderer;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.sizer.Unit;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;

public class NacChatStats {

    private final IntSupplier capacity;
    private int open, turns, steps, samples, system, conversation;
    private long started, first, modelTime, toolTime, latency, generating, timedTokens;
    private long input, output, cached;
    private boolean hasUsage, hasCache;

    public NacChatStats(IntSupplier capacity) {
        this.capacity = capacity;
    }

    public void begin() {
        begin(true);
    }

    void begin(boolean timed) {
        turns++;
        steps++;
        first = 0;
        started = timed ? System.nanoTime() : 0;
    }

    public void token() {
        if (started != 0 && first == 0) first = System.nanoTime();
    }

    public void end() {
        if (started == 0) return;
        long now = System.nanoTime();
        modelTime += now - started;
        if (first > 0) {
            latency += first - started;
            samples++;
        }
        started = 0;
    }

    public void usage(String counts) {
        String[] parts = counts.split("/");
        if (parts.length != 3) return;
        long in = Long.parseLong(parts[0]), out = Long.parseLong(parts[1]), hit = Long.parseLong(parts[2]);
        if (in >= 0 && out >= 0) {
            hasUsage = true;
            input += in;
            output += out;
            if (out > 0 && first > 0) {
                timedTokens += out;
                generating += System.nanoTime() - first;
            }
        }
        if (hit >= 0) {
            hasCache = true;
            cached += hit;
        }
    }

    public void context(boolean prompt, String value) {
        if (prompt) system = Integer.parseInt(value);
        else conversation = Integer.parseInt(value);
    }

    public void tool(String milliseconds) {
        toolTime += Long.parseLong(milliseconds) * 1000000L;
        steps++;
    }

    public void retry() {
        steps++;
    }

    public void reset() {
        turns = steps = samples = system = conversation = open = 0;
        started = first = modelTime = toolTime = latency = generating = timedTokens = input = output = cached = 0;
        hasUsage = hasCache = false;
    }

    public double fraction() {
        return Math.min(1, (double) (system + conversation) / Math.max(1, capacity.getAsInt()));
    }

    private String percent() {
        return String.format(Locale.ROOT, "%.1f%%", fraction() * 100);
    }

    private static String shortCount(long n) {
        if (n < 1000) return Long.toString(n);
        return String.format(Locale.ROOT, "%.1fK", n / 1000.0);
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtnl.nac.chat." + key);
    }

    private static String seconds(long ns) {
        return String.format(Locale.ROOT, "%.2f s", ns / 1.0e9);
    }

    private String speed() {
        return generating > 0 ? Math.round(timedTokens * 1e9 / generating) + " tok/s" : "—";
    }

    private String hit() {
        return hasCache && input > 0 ? Math.round(100.0 * cached / input) + "%" : "—";
    }

    private String contextUsage() {
        return "≈ " + (system + conversation) + " / " + capacity.getAsInt() + " · " + percent();
    }

    public void attach(ModularPanel parent, int rightInset, Runnable closeMenus, BooleanSupplier menusClosed) {
        IntConsumer toggle = id -> {
            closeMenus.run();
            open = open == id ? 0 : id;
        };
        Flow bar = Flow.row()
            .right(rightInset)
            .bottom(0)
            .height(14)
            .coverChildrenWidth()
            .crossAxisAlignment(Alignment.CrossAxis.CENTER);
        bar.child(
            tab(107, () -> turns + tr("turns") + " " + steps + tr("steps") + " · " + speed(), () -> toggle.accept(1)));
        bar.child(
            tab(
                115,
                () -> (hasUsage ? shortCount(input + output) : "—") + " tok · " + tr("hit") + " " + hit(),
                () -> toggle.accept(2)));
        ButtonWidget<?> meter = new ButtonWidget<>().size(48, 13)
            .background(IDrawable.EMPTY)
            .overlay(NacChatSkin.contextLabel(this::percent, this::fraction))
            .onMousePressed(b -> {
                toggle.accept(3);
                return true;
            });
        bar.child(meter);
        parent.child(bar);
        parent.child(
            new ParentWidget<>().right(rightInset)
                .bottom(35)
                .height(18)
                .width(
                    () -> TextRenderer.getFontRenderer()
                        .getStringWidth(contextUsage()) + 12,
                    Unit.Measure.PIXEL)
                .overlay(NacChatSkin.TOOLTIP)
                .setEnabledIf(w -> open == 0 && menusClosed.getAsBoolean() && meter.isHovering())
                .child(
                    new TextWidget<>(IKey.dynamic(this::contextUsage)).fullWidth()
                        .fullHeight()
                        .textAlign(Alignment.CENTER)));
        ParentWidget<?> stats = popup(parent, 1, tr("statistics"), () -> "");
        row(stats, 0, "duration", () -> seconds(modelTime));
        row(stats, 1, "tool_time", () -> seconds(toolTime));
        row(stats, 2, "ttft", () -> samples == 0 ? "—" : seconds(latency / samples));
        row(stats, 3, "speed", this::speed);
        ParentWidget<?> usage = popup(parent, 2, tr("token_usage"), () -> hasUsage ? (input + output) + " tok" : "—");
        row(usage, 0, "hit", this::hit);
        row(usage, 1, "uncached", () -> hasUsage && hasCache ? Long.toString(Math.max(0, input - cached)) : "—");
        row(usage, 2, "cached", () -> hasCache ? Long.toString(cached) : "—");
        row(usage, 3, "output", () -> hasUsage ? Long.toString(output) : "—");
        ParentWidget<?> ctx = popup(parent, 3, tr("context"), this::contextUsage);
        parent.listenGuiAction((IGuiAction.MousePressed) b -> {
            ParentWidget<?> pane = switch (open) {
                case 1 -> stats;
                case 2 -> usage;
                case 3 -> ctx;
                default -> null;
            };
            if (pane != null && !parent.getContext()
                .isMouseAbove(pane)
                && !parent.getContext()
                    .isMouseAbove(bar))
                closePopup();
            return false;
        });
        IDrawable distribution = (c, x, y, w, h, theme) -> {
            Gui.drawRect(x, y, x + w, y + h, 0xff4a4c59);
            int a = Math.round((float) w * system / Math.max(1, capacity.getAsInt()));
            int b = (int) Math.ceil(w * fraction());
            Gui.drawRect(x, y, x + a, y + h, 0xffa890df);
            Gui.drawRect(x + a, y, x + b, y + h, 0xff519acf);
        };
        ctx.child(
            distribution.asWidget()
                .left(6)
                .top(19)
                .widthRelOffset(1, -12)
                .height(3));
        row(ctx, 1, "system", () -> "≈ " + system);
        row(ctx, 2, "tools", () -> "0");
        row(ctx, 3, "messages", () -> "≈ " + conversation);
    }

    private ButtonWidget<?> tab(int width, Supplier<String> label, Runnable action) {
        return new ButtonWidget<>().size(width, 13)
            .background(IDrawable.EMPTY)
            .overlay(IKey.dynamic(label))
            .onMousePressed(b -> {
                action.run();
                return true;
            });
    }

    public void closePopup() {
        open = 0;
    }

    private ParentWidget<?> popup(ModularPanel parent, int id, String title, Supplier<String> value) {
        ParentWidget<?> pane = new ParentWidget<>().alignX(0.5f)
            .bottom(35)
            .size(195, 76)
            .overlay(NacChatSkin.TOOLTIP)
            .setEnabledIf(w -> open == id);
        pane.child(new TextWidget<>(title).pos(6, 4));
        pane.child(
            new TextWidget<>(IKey.dynamic(value)).right(6)
                .top(4)
                .textAlign(Alignment.CenterRight));
        parent.child(pane);
        return pane;
    }

    private static void row(ParentWidget<?> parent, int index, String label, Supplier<String> value) {
        int y = 19 + 13 * index;
        parent.child(
            new TextWidget<>(tr(label)).left(6)
                .top(y));
        parent.child(
            new TextWidget<>(IKey.dynamic(value)).right(6)
                .top(y)
                .textAlign(Alignment.CenterRight));
    }
}
