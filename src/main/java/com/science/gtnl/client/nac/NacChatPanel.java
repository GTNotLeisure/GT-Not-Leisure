package com.science.gtnl.client.nac;

import java.awt.Point;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.layout.IViewportStack;
import com.cleanroommc.modularui.api.widget.IGuiAction;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.api.widget.ResizeDragArea;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.TextFieldTheme;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.DoubleValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.scroll.ScrollData;
import com.cleanroommc.modularui.widget.scroll.VerticalScrollData;
import com.cleanroommc.modularui.widget.sizer.Unit;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.SliderWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextEditorWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldHandler;
import com.cleanroommc.modularui.widgets.textfield.TextFieldRenderer;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.science.gtnl.common.nac.NacChatSync;
import com.science.gtnl.common.nac.NacChatSync.Choice;
import com.science.gtnl.common.nac.NacStream;
import com.science.gtnl.common.nac.NacStream.Event;
import com.science.gtnl.common.nac.NacTerminalData.Selection;
import com.science.gtnl.config.ClientConfig;

import gregtech.api.modularui2.GTGuiTextures;

public class NacChatPanel extends ModularPanel {

    private static final int RIGHT_INSET = 12;
    private final NacChatSync sync;
    private final Transcript rows = new Transcript();

    private class Transcript extends ListWidget<IWidget, Transcript> {

        @Override
        public boolean onMouseScroll(UpOrDown direction, int amount) {
            if (!getContext().isMouseAbove(this)) return false;
            if (direction.isUp()) follow = false;
            return getScrollArea()
                .mouseScroll(getContext().getMouseX(), getContext().getMouseY(), direction.modifier, false);
        }
    }

    private String status = "ready";
    private String retry = "";
    private long retryAt;
    private final NacChatStats stats = new NacChatStats(() -> choice().context());
    private NacReplyWidget reply;
    private StringBuilder thought = new StringBuilder();
    private boolean follow;
    private List<Choice> previousChoices = List.of();
    private long reloadNoticeUntil;
    private String reloadNotice = "";
    private boolean replaying;

    private enum Menu {
        NONE,
        COMMANDS,
        EFFORT,
        MODELS
    }

    private Menu menu = Menu.NONE;
    private Selection displayedSelection;
    private final Input input = new Input();
    private static final List<String> COMMANDS = List.of("/new", "/compact", "/model", "/effort");
    private int selectedCommand;

    public static IWidget entry(ModularPanel parent, IWidget original, NacChatSync sync) {
        if (!ClientConfig.enableNacChat) return original;
        IPanelHandler handler = IPanelHandler.simple(parent, (p, player) -> new NacChatPanel(sync), true);
        if (original instanceof TextFieldWidget field) field.setEnabledIf(
            w -> sync.choices()
                .isEmpty() && !sync.reloadAllowed());
        return Flow.column()
            .coverChildren()
            .child(original)
            .child(
                new ButtonWidget<>().size(96, 14)
                    .overlay(IKey.str("GREGOS AI"))
                    .setEnabledIf(
                        w -> !sync.choices()
                            .isEmpty() || sync.reloadAllowed())
                    .onMousePressed(b -> {
                        handler.openPanel();
                        sync.requestTranscript();
                        return true;
                    }));
    }

    public NacChatPanel(NacChatSync sync) {
        super("gtnl_nac_chat");
        this.sync = sync;
        size(310, 215).center()
            .resizeableOnDrag(true)
            .background(NacChatSkin.PANEL)
            .overlay(NacChatSkin.RESIZE_GRIP);
        child(
            new TextWidget<>("GREGOS").pos(10, 7)
                .color(0xffdddddf));
        child(
            ButtonWidget.panelCloseButton()
                .background(GTGuiTextures.BUTTON_NANOCHIP)
                .hoverBackground(GTGuiTextures.BUTTON_NANOCHIP_PRESSED));
        child(
            new ButtonWidget<>().name("nac_reload_config")
                .top(4)
                .right(24)
                .size(18, 18)
                .background(GTGuiTextures.BUTTON_NANOCHIP)
                .hoverBackground(GTGuiTextures.BUTTON_NANOCHIP_PRESSED)
                .overlay(
                    GuiTextures.FOLDER.asIcon()
                        .size(12))
                .setEnabledIf(w -> sync.reloadAllowed())
                .addTooltipLine(tr("reload"))
                .onMousePressed(button -> {
                    if (button != 0 || !sync.reloadAllowed()) return false;
                    sync.requestReload();
                    return true;
                }));
        child(
            rows.left(NacChatSkin.SCREEN_INSET)
                .right(NacChatSkin.SCREEN_INSET)
                .top(NacChatSkin.SCREEN_TOP)
                .bottom(NacChatSkin.COMPOSER_TOP_FROM_BOTTOM)
                .padding(2, 0)
                .showScrollShadows(false)
                .collapseDisabledChild());
        child(
            input.left(9)
                .bottom(33)
                .height(34)
                .widthRelOffset(1, -43)
                .background(IDrawable.EMPTY)
                .setTextColor(0xffefeff1)
                .hintText(tr("input")));
        child(
            new ButtonWidget<>().name("nac_send")
                .right(RIGHT_INSET)
                .bottom(40)
                .size(20, 18)
                .background(GTGuiTextures.BUTTON_NANOCHIP)
                .hoverBackground(GTGuiTextures.BUTTON_NANOCHIP_PRESSED)
                .overlay(NacChatSkin.sendIcon(this::showStop))
                .tooltipAutoUpdate(true)
                .tooltipBuilder(
                    tooltip -> tooltip.addLine(tr(showStop() ? "stop" : sync.isRunning() ? "guide" : "send")))
                .onMousePressed(button -> {
                    if (button != 0) return false;
                    if (showStop()) sync.requestStop();
                    else input.submit();
                    return true;
                }));
        Supplier<String> nearby = () -> tr("nearby") + (sync.selection()
            .nearby() ? " +" : " −");
        Supplier<String> thinking = () -> tr("thinking") + (sync.selection()
            .thinking() ? " +" : " −");
        child(
            modeButton(
                "nac_nearby",
                nearby,
                () -> sync.selectModes(
                    !sync.selection()
                        .nearby(),
                    sync.selection()
                        .thinking())).left(9)
                            .tooltipBuilder(tooltip -> tooltip.addLine(tr("nearby.tooltip"))));
        child(
            modeButton(
                "nac_thinking",
                thinking,
                () -> sync.selectModes(
                    sync.selection()
                        .nearby(),
                    !sync.selection()
                        .thinking())).left(() -> 10 + labelWidth(nearby), Unit.Measure.PIXEL));
        ButtonWidget<?> selector = new ButtonWidget<>().name("model_selector")
            .height(15)
            .right(RIGHT_INSET)
            .bottom(17)
            .width(
                () -> Math.min(
                    font().getStringWidth(selectionLabel()) + font().FONT_HEIGHT + 8,
                    Math.max(24, getArea().width - RIGHT_INSET - 12 - labelWidth(nearby) - labelWidth(thinking))),
                Unit.Measure.PIXEL)
            .background(GTGuiTextures.BUTTON_NANOCHIP)
            .hoverBackground(GTGuiTextures.BUTTON_NANOCHIP_PRESSED)
            .overlay(NacChatSkin.contextLabel(this::selectionLabel, stats::fraction))
            .onMousePressed(b -> {
                showMenu(menu == Menu.EFFORT || menu == Menu.MODELS ? Menu.NONE : Menu.EFFORT);
                return true;
            });
        child(selector);
        child(new TextWidget<>(IKey.dynamic(this::statusLine)).pos(78, 7));
        stats.attach(this, RIGHT_INSET, () -> menu = Menu.NONE, () -> menu == Menu.NONE);
        IWidget levels = effortPicker(), models = modelMenu(), slash = commands();
        child(levels).child(models)
            .child(slash);
        listenGuiAction((IGuiAction.MousePressed) b -> {
            IWidget pane = switch (menu) {
                case EFFORT -> levels;
                case MODELS -> models;
                case COMMANDS -> slash;
                case NONE -> null;
            };
            IWidget trigger = menu == Menu.COMMANDS ? input : selector;
            if (pane != null && !getContext().isMouseAbove(pane) && !getContext().isMouseAbove(trigger))
                showMenu(Menu.NONE);
            return false;
        });
    }

    @Override
    public Object getAdditionalHoverInfo(IViewportStack stack, int mouseX, int mouseY) {
        int dx = getArea().width - stack.unTransformX(mouseX, mouseY);
        int dy = getArea().height - stack.unTransformY(mouseX, mouseY);
        if (dx >= 0 && dx <= 10 && dy >= 0 && dy <= 10) return ResizeDragArea.BOTTOM_RIGHT;
        return super.getAdditionalHoverInfo(stack, mouseX, mouseY);
    }

    private void showMenu(Menu next) {
        stats.closePopup();
        menu = next;
    }

    private IWidget commands() {
        Flow options = Flow.column()
            .left(3)
            .top(3)
            .widthRelOffset(1, -6)
            .coverChildrenHeight()
            .collapseDisabledChild();
        for (String command : COMMANDS) {
            options.child(
                new ButtonWidget<>().fullWidth()
                    .height(16)
                    .padding(4, 0)
                    .background(
                        (c, x, y, w, h, theme) -> {
                            if (input.selected(command))
                                GTGuiTextures.BUTTON_NANOCHIP_PRESSED.draw(c, x, y, w, h, theme);
                        })
                    .hoverBackground(GTGuiTextures.BUTTON_NANOCHIP)
                    .overlay(
                        IKey.dynamic(
                            () -> (input.selected(command) ? "› " : "  ") + command
                                + "  "
                                + tr("cmd." + command.substring(1)))
                            .alignment(Alignment.CenterLeft))
                    .setEnabledIf(w -> input.matches.contains(command))
                    .onMousePressed(b -> {
                        input.execute(command);
                        return true;
                    }));
        }
        return new ParentWidget<>().left(9)
            .bottom(67)
            .widthRelOffset(1, -18)
            .height(() -> input.matches.size() * 16 + 6, Unit.Measure.PIXEL)
            .overlay(NacChatSkin.DROPDOWN)
            .setEnabledIf(w -> menu == Menu.COMMANDS)
            .child(options);
    }

    private String level() {
        List<String> levels = choice().efforts();
        int effort = sync.selection()
            .effort();
        return effort < 0 || effort >= levels.size() ? "" : tr("effort." + levels.get(effort));
    }

    private static FontRenderer font() {
        return Minecraft.getMinecraft().fontRenderer;
    }

    private String selectionLabel() {
        String level = level();
        return level.isEmpty() ? choice().label() : choice().label() + " " + level;
    }

    private int menuWidth() {
        int widest = font().getStringWidth(tr("search"));
        for (Choice option : sync.choices()) {
            widest = Math.max(widest, font().getStringWidth("✓ " + option.label()));
        }
        return Math.min(widest + 16, Math.max(40, getArea().width - 2 * RIGHT_INSET));
    }

    private IWidget effortPicker() {
        ParentWidget<?> pane = new ParentWidget<>().right(RIGHT_INSET)
            .bottom(33)
            .width(this::menuWidth, Unit.Measure.PIXEL)
            .height(
                () -> choice().efforts()
                    .isEmpty() ? 21 : 44,
                Unit.Measure.PIXEL)
            .overlay(NacChatSkin.DROPDOWN)
            .setEnabledIf(w -> menu == Menu.EFFORT);
        pane.child(
            new TextWidget<>(IKey.dynamic(this::level)).top(3)
                .alignX(.5f)
                .setEnabledIf(
                    w -> !choice().efforts()
                        .isEmpty()));
        pane.child(
            button(0, () -> choice().label(), () -> showMenu(Menu.MODELS)).name("model_catalogue")
                .right(4)
                .widthRelOffset(1, -8)
                .top(
                    () -> choice().efforts()
                        .isEmpty() ? 3 : 13,
                    Unit.Measure.PIXEL));
        for (int size = 1; size <= 8; size++) {
            int stops = size;
            double[] positions = new double[size];
            for (int i = 0; i < size; i++) positions[i] = i;
            pane.child(
                new SliderWidget().bounds(0, Math.max(1, size - 1))
                    .stopper(positions)
                    .value(
                        new DoubleValue.Dynamic(
                            () -> Math.max(
                                0,
                                sync.selection()
                                    .effort()),
                            v -> {
                                int next = Math.max(0, Math.min(stops - 1, (int) Math.round(v)));
                                if (next != sync.selection()
                                    .effort()) {
                                    sync.selectEffort(next);
                                    scheduleResize();
                                }
                            }))
                    .background(NacChatSkin.EFFORT_TRACK)
                    .stopperSize(2, 5)
                    .stopperTexture(GTGuiTextures.BUTTON_STANDARD_LIGHT_16x16)
                    .sliderWidth(7)
                    .sliderHeight(9)
                    .sliderTexture(GTGuiTextures.BUTTON_STANDARD_LIGHT_16x16)
                    .setEnabledIf(
                        w -> choice().efforts()
                            .size() == stops)
                    .pos(4, 30)
                    .widthRelOffset(1, -8)
                    .height(10));
        }
        return pane;
    }

    private IWidget modelMenu() {
        TextFieldWidget search = new TextFieldWidget() {

            @Override
            protected void onTextChanged() {
                super.onTextChanged();
                if (isValid()) NacChatPanel.this.scheduleResize();
            }
        }.setMaxLength(48)
            .hintText(tr("search"))
            .pos(3, 3)
            .widthRelOffset(1, -6)
            .height(14);
        ParentWidget<?> menu = new ParentWidget<>().right(RIGHT_INSET)
            .bottom(33)
            .width(this::menuWidth, Unit.Measure.PIXEL)
            .height(() -> {
                String query = search.getText()
                    .toLowerCase(Locale.ROOT);
                long count = sync.choices()
                    .stream()
                    .filter(
                        c -> c.label()
                            .toLowerCase(Locale.ROOT)
                            .contains(query))
                    .limit(4)
                    .count();
                return 21 + count * 15;
            }, Unit.Measure.PIXEL)
            .overlay(NacChatSkin.DROPDOWN)
            .setEnabledIf(w -> this.menu == Menu.MODELS);
        ListWidget<IWidget, ?> options = new ListWidget<>().pos(3, 18)
            .widthRelOffset(1, -6)
            .heightRelOffset(1, -21)
            .collapseDisabledChild();
        options.onUpdateListener(list -> {
            List<Choice> choices = sync.choices();
            if (previousChoices.equals(choices)) return;
            previousChoices = choices;
            options.removeAll();
            for (int i = 0; i < choices.size(); i++) {
                int value = i;
                String label = choices.get(i)
                    .label();
                options.child(
                    button(
                        0,
                        () -> (sync.selection()
                            .model() == value ? "✓ " : "") + label,
                        () -> {
                            if (!choices.equals(sync.choices())) return;
                            sync.selectModel(value);
                            showMenu(Menu.EFFORT);
                            scheduleResize();
                        }).name("model_option_" + i)
                            .fullWidth()
                            .setEnabledIf(
                                w -> label.toLowerCase(Locale.ROOT)
                                    .contains(
                                        search.getText()
                                            .toLowerCase(Locale.ROOT))));
            }
            scheduleResize();
        }, true);
        return menu.child(search)
            .child(options);
    }

    private Choice choice() {
        List<Choice> choices = sync.choices();
        return choices.isEmpty() ? new Choice(tr("no_models"), 1, List.of())
            : choices.get(
                Math.min(
                    sync.selection()
                        .model(),
                    choices.size() - 1));
    }

    private static int labelWidth(Supplier<String> label) {
        return font().getStringWidth(label.get()) + 8;
    }

    private ButtonWidget<?> modeButton(String name, Supplier<String> label, Runnable toggle) {
        return button(0, label, () -> {
            toggle.run();
            scheduleResize();
        }).name(name)
            .bottom(17)
            .width(() -> labelWidth(label), Unit.Measure.PIXEL);
    }

    private static ButtonWidget<?> button(int width, Supplier<String> label, Runnable action) {
        return new ButtonWidget<>().size(width, 15)
            .background(GTGuiTextures.BUTTON_NANOCHIP)
            .hoverBackground(GTGuiTextures.BUTTON_NANOCHIP_PRESSED)
            .overlay(IKey.dynamic(label))
            .onMousePressed(b -> {
                action.run();
                return true;
            });
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtnl.nac.chat." + key);
    }

    private String statusLine() {
        if (System.currentTimeMillis() < reloadNoticeUntil) return tr(reloadNotice);
        long seconds = Math.max(0, (retryAt - System.currentTimeMillis() + 999) / 1000);
        String state = status.equals("retry") ? tr("retry") + " " + retry + " · " + seconds + "s" : tr(status);
        return state;
    }

    private boolean showStop() {
        return sync.isRunning() && !input.hasMessage();
    }

    @Override
    public int getMinDragWidth() {
        return 278;
    }

    @Override
    public int getMinDragHeight() {
        return 140;
    }

    @Override
    public void onClose() {
        sync.closeTranscript();
        super.onClose();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (sync.choices()
            .isEmpty() && !sync.reloadAllowed()) {
            closeIfOpen();
            return;
        }
        Selection current = sync.selection();
        if (!current.equals(displayedSelection)) {
            displayedSelection = current;
            scheduleResize();
        }
        ScrollData scroll = rows.getScrollData();
        int bottom = Math.max(0, scroll.getScrollSize() - scroll.getFullVisibleSize(rows.getScrollArea()));
        if (scroll.isDragging() || scroll.isAnimating() && scroll.getAnimationDirection() < 0) follow = false;
        if (follow && bottom > scroll.getScroll() && (!scroll.isAnimating() || scroll.getAnimatingTo() != bottom))
            scroll.animateTo(rows.getScrollArea(), bottom);
        boolean atEnd = follow || scroll.getScroll() >= bottom - 2;
        Event e;
        while ((e = sync.pollDisplay()) != null) {
            accept(e);
            follow = atEnd;
        }
    }

    private void accept(Event event) {
        switch (event.kind()) {
            case NacChatSync.RELOAD_STATUS -> {
                reloadNotice = event.text();
                reloadNoticeUntil = System.currentTimeMillis() + 4000;
            }
            case NacChatSync.RESET -> {
                replaying = event.text()
                    .equals("restore");
                rows.removeAll();
                reply = new NacReplyWidget();
                thought = new StringBuilder();
                stats.reset();
                status = "ready";
            }
            case NacChatSync.BEGIN -> {
                while (rows.getChildren()
                    .size() >= 92) rows.remove(0);
                int separator = event.text()
                    .indexOf('\t');
                if (separator > 0) addUserMessage(
                    event.text()
                        .substring(0, separator),
                    event.text()
                        .substring(separator + 1));
                stats.begin(!replaying);
                reply = new NacReplyWidget();
                thought = new StringBuilder();
                StringBuilder reasoning = thought;
                rows.child(
                    new TextWidget<>(IKey.dynamic(reasoning::toString)).fullWidth()
                        .color(0xff999999)
                        .setEnabledIf(
                            w -> sync.selection()
                                .thinking() && !reasoning.isEmpty()));
                rows.child(reply);
            }
            case NacStream.TEXT -> {
                stats.token();
                if (reply != null) {
                    reply.append(event.text());
                    if (replaying) reply.showHistory();
                }
                status = "streaming";
            }
            case NacStream.THOUGHT -> thought.append(event.text());
            case 17 -> stats.usage(event.text());
            case 18 -> stats.context(true, event.text());
            case 19 -> {
                stats.tool(event.text());
                if (reply != null) reply.scanned();
            }
            case NacChatSync.COMMAND -> {
                if (reply != null && "auto_compact".equals(event.text())) reply.autoCompacted();
            }
            case NacChatSync.REPLAY_END -> replaying = false;
            case NacChatSync.QUEUE_FULL -> {
                reloadNotice = "queue_full";
                reloadNoticeUntil = System.currentTimeMillis() + 4000;
            }
            case NacChatSync.USAGE -> stats.context(false, event.text());
            case NacChatSync.STATUS -> {
                status = event.text();
                switch (status) {
                    case "ready", "failed", "stopped", "guided" -> {
                        if (reply != null) reply.finish();
                        stats.end();
                    }
                }
            }
            case NacStream.RETRY -> {
                String[] parts = event.text()
                    .split("/");
                if (parts.length == 3) {
                    stats.retry();
                    status = "retry";
                    retry = parts[0] + "/" + parts[1];
                    retryAt = System.currentTimeMillis() + Integer.parseInt(parts[2]) * 1000L;
                }
            }
            case NacChatSync.OBSERVATION -> {
                if (reply != null) reply.reference(event.text());
            }
            case NacChatSync.CENSUS -> {
                if (reply != null) reply.census(event.text());
            }
        }
    }

    private void addUserMessage(String sender, String message) {
        int width = font().getStringWidth(sender) + 11;
        for (String line : message.split("\n", -1)) width = Math.max(width, font().getStringWidth(line) + 11);
        int natural = width;
        rows.child(
            Flow.row()
                .fullWidth()
                .coverChildrenHeight()
                .mainAxisAlignment(Alignment.MainAxis.END)
                .child(
                    Flow.column()
                        .width(() -> Math.min(natural, Math.max(12, rows.getArea().width * 0.68)), Unit.Measure.PIXEL)
                        .coverChildrenHeight()
                        .padding(5, 3)
                        .background(NacChatSkin.BUBBLE)
                        .child(
                            new TextWidget<>(sender).fullWidth()
                                .textAlign(Alignment.TopLeft)
                                .color(0xffb0b0b0))
                        .child(
                            new TextWidget<>(message).fullWidth()
                                .textAlign(Alignment.TopLeft)
                                .color(0xfff1f1f1))));
    }

    private class Input extends TextEditorWidget {

        private List<String> matches = List.of();
        private int cursorLine = -1;

        private Input() {
            handler = new TextFieldHandler(this) {

                @Override
                public void insert(String value, boolean horizontal) {
                    if (value.isEmpty() || value.length() > 1024) return;
                    List<String> lines = getText();
                    int total = lines.stream()
                        .mapToInt(String::length)
                        .sum() + lines.size()
                        - 1;
                    if (total - getSelectedText().length() + value.length() > 1024) return;
                    String[] added = value.replace("\r\n", "\n")
                        .replace('\r', '\n')
                        .split("\n", -1);
                    Point start = getStartCursor(), end = getEndCursor();
                    int row = start.y, column = start.x;
                    if (lines.size() - (end.y - row) + added.length - 1 > 128) return;
                    String prefix = lines.get(row)
                        .substring(0, column);
                    String suffix = lines.get(end.y)
                        .substring(end.x);
                    int last = added.length - 1;
                    int nextColumn = added[last].length() + (last == 0 ? column : 0);
                    added[0] = prefix + added[0];
                    added[last] += suffix;
                    lines.subList(row, end.y + 1)
                        .clear();
                    lines.addAll(row, Arrays.asList(added));
                    setCursor(row + last, nextColumn, true);
                    onChanged();
                }

                @Override
                public void newLine() {
                    insert("\n", true);
                }
            };
            renderer = new TextFieldRenderer(handler);
            handler.setRenderer(renderer);
            handler.setScrollArea(getScrollArea());
            getScrollArea().setScrollDataY(new VerticalScrollData(false, 4));
            getScrollArea().getScrollY()
                .setScrollSpeed(18);
            textAlignment = Alignment.TopLeft;
            padding(4, 2);
            handler.setMaxCharacters(1024);
            handler.setMaxLines(128);
            handler.getText()
                .add("");
        }

        @Override
        public boolean canHover() {
            return true;
        }

        @Override
        protected void setupDrawText(ModularGuiContext context, TextFieldTheme theme) {
            super.setupDrawText(context, theme);
            renderer.setAlignment(textAlignment, getArea().paddedWidth(), -1);
        }

        @Override
        public boolean onMouseScroll(UpOrDown direction, int amount) {
            return getContext().isMouseAbove(this) && getScrollArea().mouseScroll(
                getContext().getMouseX(),
                getContext().getMouseY(),
                direction.modifier,
                Interactable.hasShiftDown());
        }

        @Override
        public void onUpdate() {
            super.onUpdate();
            ScrollData scroll = getScrollArea().getScrollY();
            int lineHeight = font().FONT_HEIGHT;
            scroll.setScrollSize(
                handler.getText()
                    .size() * lineHeight + 4);
            scroll.clamp(getScrollArea());
            int line = handler.getMainCursor().y;
            if (line == cursorLine) return;
            cursorLine = line;
            int last = (line + 1) * lineHeight + 4 - scroll.getFullVisibleSize(getScrollArea());
            int target = Math.max(last, Math.min(scroll.getScroll(), line * lineHeight));
            if (target != scroll.getScroll()) scroll.animateTo(getScrollArea(), target);
        }

        @Override
        protected void onTextChanged() {
            super.onTextChanged();
            String query = handler.getText()
                .size() == 1 ? handler.getText()
                    .get(0) : "";
            matches = query.startsWith("/") ? COMMANDS.stream()
                .filter(c -> c.startsWith(query))
                .toList() : List.of();
            selectedCommand = 0;
            if (isValid()) NacChatPanel.this.scheduleResize();
            if (!matches.isEmpty()) showMenu(Menu.COMMANDS);
            else if (menu == Menu.COMMANDS) showMenu(Menu.NONE);
        }

        private boolean selected(String command) {
            return !matches.isEmpty() && matches.get(selectedCommand)
                .equals(command);
        }

        private void execute(String command) {
            if (command.equals("/model") || command.equals("/effort")) {
                showMenu(command.equals("/model") ? Menu.MODELS : Menu.EFFORT);
            } else sync.send(command);
            clearInput();
        }

        private boolean hasMessage() {
            for (String line : handler.getText()) if (!line.isBlank()) return true;
            return false;
        }

        private void submit() {
            String message = String.join("\n", handler.getText())
                .trim();
            if (message.isEmpty() || sync.choices()
                .isEmpty() && !(sync.reloadAllowed() && "/new".equals(message))) return;
            if (COMMANDS.contains(message)) {
                execute(message);
                return;
            }
            sync.send(message);
            clearInput();
        }

        private void clearInput() {
            selectedCommand = 0;
            matches = List.of();
            if (menu == Menu.COMMANDS) showMenu(Menu.NONE);
            handler.getText()
                .clear();
            handler.getText()
                .add("");
            handler.setCursor(0, 0, false);
        }

        @Override
        public @NotNull Result onKeyPressed(char character, int key) {
            if (isFocused() && menu == Menu.COMMANDS && !matches.isEmpty() && !Interactable.hasShiftDown()) {
                if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) {
                    selectedCommand = Math
                        .floorMod(selectedCommand + (key == Keyboard.KEY_UP ? -1 : 1), matches.size());
                    return Result.SUCCESS;
                }
                if (key == Keyboard.KEY_ESCAPE) {
                    showMenu(Menu.NONE);
                    return Result.SUCCESS;
                }
                if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER || key == Keyboard.KEY_TAB) {
                    execute(matches.get(selectedCommand));
                    return Result.SUCCESS;
                }
            }
            if (isFocused() && (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER)
                && !Interactable.hasShiftDown()) {
                submit();
                return Result.SUCCESS;
            }
            Result result = super.onKeyPressed(character, key);
            if (handler.getText()
                .isEmpty())
                handler.getText()
                    .add("");
            return result;
        }
    }
}
