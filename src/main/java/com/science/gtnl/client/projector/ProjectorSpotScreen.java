package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.sizer.Unit;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.gtnllib.gui.widget.ListRow;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ConfigRegistry;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorSpotScreen extends ModularScreen {

    public static final String LANG = "gtnl.projector.spot.";
    private static final String NAME = "projector_spot", CANCEL = "cancel";
    private static final int PAD = 7, TOP = 6, LINE = 10, HEADER = 10, ROW = IconRowList.ROW, VISIBLE = 7,
        KIND_WIDTH = 76, MODEL_WIDTH = 150, TIER_WIDTH = 40, AMPERES_WIDTH = 64, CHOICE_WIDTH = 160, GAP = 2,
        TITLE_GAP = 6, BUTTON = 16, BUTTON_WIDTH = 60, CONFIRM_WIDTH = 50, CROSSHAIR_GAP = 12, SCREEN_MARGIN = 4,
        HATCH_COLOR = 0x40D8FF, GROUP_COLOR = 0xB070FF;
    private static final int SCROLL = IconRowList.AE2_SCROLL_COLUMN;

    private final int location;
    private final ProjectorPlan working;
    private final NBTTagCompound before;
    private final Runnable quickPick;
    private final ProjectorHatchPage hatches;
    private boolean confirmed;

    private ProjectorSpotScreen(ModularPanel panel, ProjectorPlan working, Runnable quickPick,
        ProjectorHatchPage hatches) {
        super(ScienceNotLeisure.MODID, panel);
        location = ProjectorClient.activeSlot();
        this.working = working;
        before = working.writeToNBT();
        this.quickPick = quickPick;
        this.hatches = hatches;
    }

    public static void openHatch(ProjectorStructure shown, int cell) {
        ProjectorPlan working = ProjectorClient.plan.copy();
        ProjectorHatchPage hatches = new ProjectorHatchPage(() -> shown, working, () -> cell, spot -> {});
        int kinds = KIND_WIDTH + SCROLL, models = MODEL_WIDTH + SCROLL, tiers = TIER_WIDTH + SCROLL,
            amperes = AMPERES_WIDTH + SCROLL;
        int inner = kinds + GAP + models + GAP + tiers + GAP + amperes, listHeight = 2 + VISIBLE * ROW;
        ModularPanel panel = panel(inner, HEADER + 2 + listHeight + 4 + ROW);
        title(panel, inner, StatCollector.translateToLocal(LANG + "hatch"), hatches.placeLine(), "close");
        int headTop = TOP + LINE + 4, top = headTop + HEADER + 2;
        panel.child(
            muted(StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_kind")).textAlign(Alignment.CenterLeft)
                .pos(PAD + 2, headTop)
                .size(kinds - 2, HEADER));
        panel.child(
            muted(StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_variant")).textAlign(Alignment.CenterLeft)
                .pos(PAD + kinds + GAP + 2, headTop)
                .size(models - 2, HEADER));
        panel.child(
            muted(StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_level")).textAlign(Alignment.CenterLeft)
                .pos(PAD + kinds + GAP + models + GAP + 2, headTop)
                .size(tiers - 2, HEADER));
        panel.child(
            muted(StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_amperes")).textAlign(Alignment.CenterLeft)
                .pos(PAD + kinds + GAP + models + GAP + tiers + GAP + 2, headTop)
                .size(amperes - 2, HEADER));
        Runnable confirmAction = () -> confirm(panel);
        panel.child(
            new IconRowList(untilEdited(working, () -> kindRows(hatches))).reuseRows()
                .revealSelected()
                .pos(PAD, top)
                .size(kinds, listHeight));
        panel.child(
            new IconRowList(untilEdited(working, () -> modelRows(hatches, confirmAction))).reuseRows()
                .revealSelected()
                .pos(PAD + kinds + GAP, top)
                .size(models, listHeight));
        panel.child(
            new IconRowList(untilEdited(working, () -> tierRows(hatches, confirmAction))).reuseRows()
                .revealSelected()
                .pos(PAD + kinds + GAP + models + GAP, top)
                .size(tiers, listHeight));
        panel.child(
            new IconRowList(untilEdited(working, () -> amperesRows(hatches, confirmAction))).reuseRows()
                .revealSelected()
                .pos(PAD + kinds + GAP + models + GAP + tiers + GAP, top)
                .size(amperes, listHeight));
        int bottom = top + listHeight + 4;
        int leftFooterWidth = inner - CONFIRM_WIDTH - BUTTON_WIDTH - 2 * GAP;
        panel.child(
            ProjectorWidgets.sameRow(hatches, LANG)
                .pos(PAD, bottom)
                .size(leftFooterWidth, ROW)
                .setEnabledIf(w -> !hatches.channelCasing()));
        panel.child(
            muted(StatCollector.translateToLocal(LANG + "channel_casing")).textAlign(Alignment.CenterLeft)
                .pos(PAD + ListRow.TEXT_INSET, bottom)
                .size(leftFooterWidth - ListRow.TEXT_INSET, ROW)
                .setEnabledIf(w -> hatches.channelCasing()));
        panel.child(new AE2Button(() -> StatCollector.translateToLocal(LANG + "full"), () -> {
            confirm(panel);
            ProjectorClient.openAt(shown, cell);
        }).pos(PAD + inner - CONFIRM_WIDTH - GAP - BUTTON_WIDTH, bottom + 1)
            .size(BUTTON_WIDTH, BUTTON));
        panel.child(
            new AE2Button(() -> StatCollector.translateToLocal(LANG + "confirm"), confirmAction)
                .pos(PAD + inner - CONFIRM_WIDTH, bottom + 1)
                .size(CONFIRM_WIDTH, BUTTON));
        open(panel, working, null, hatches, new int[] { cell }, HATCH_COLOR);
    }

    public static void openChoice(ProjectorStructure shown, int cell) {
        Choice choice = shown.choiceAt(cell);
        int group = shown.choiceOf[cell];
        ProjectorPlan working = ProjectorClient.plan.copy();
        ProjectorHatchPage hatches = new ProjectorHatchPage(() -> shown, working, () -> cell, spot -> {});
        int need = hatches.sameCasing() ? shown.countOf(group) : 1;
        Int2IntOpenHashMap have = ProjectorClient.inventory(Minecraft.getMinecraft().thePlayer);
        List<Row> rows = new ArrayList<>();
        String chosen = hatches.blockKey();
        String title = StatCollector.translateToLocal(LANG + "block"),
            detail = StatCollector.translateToLocalFormatted(LANG + "cells", need),
            hint = StatCollector.translateToLocalFormatted(LANG + "group_hint", need);
        int inner = choiceWidth(title, detail, hint);
        ModularPanel panel = panel(inner, 0);
        if (choice.air()) rows.add(
            Row.item(
                null,
                StatCollector.translateToLocal(LANG + "empty"),
                null,
                ProjectorPlan.AIR.equals(chosen),
                () -> choose(panel, hatches, ProjectorPlan.AIR)));
        for (ItemStack block : choice.blocks()) {
            String key = ProjectorPlan.blockKey(block);
            rows.add(
                countedRow(
                    block,
                    ProjectorChannels.name(block),
                    key.equals(chosen),
                    have,
                    need,
                    () -> choose(panel, hatches, key)));
        }
        int listHeight = 2 + Math.min(VISIBLE, rows.size()) * ROW;
        panel.size(PAD * 2 + inner, TOP + LINE + 4 + listHeight + 4 + LINE + PAD);
        title(panel, inner, title, detail, CANCEL);
        int top = TOP + LINE + 4;
        panel.child(
            new IconRowList(() -> rows).reuseRows()
                .revealSelected()
                .pos(PAD, top)
                .size(inner, listHeight));
        panel.child(
            muted(hint).pos(PAD, top + listHeight + 5)
                .size(inner, LINE));
        int[] focus = hatches.sameCasing() ? cellsOf(shown, group) : new int[] { cell };
        open(panel, working, null, hatches, focus, GROUP_COLOR);
    }

    public static void openChannel(ProjectorStructure shown, int group, String channel, ItemStack clicked) {
        ProjectorPlan working = ProjectorClient.plan.copy();
        if (group < 0) group = shown.groupOfChannel(channel);
        Choice choice = group < 0 ? null : shown.choices.get(group);
        TreeMap<Integer, ItemStack> tiers = choice == null ? ProjectorChannels.tiers(channel)
            : ProjectorChannels.tiers(choice);
        int current = working.channel(channel);
        Integer clickedTier = clicked == null ? null : tierOf(choice, clicked, channel);
        int preselected = clickedTier != null ? clickedTier : current;
        int need = group < 0 ? shown.countChannel(channel) : shown.countOf(group);
        Int2IntOpenHashMap have = ProjectorClient.inventory(Minecraft.getMinecraft().thePlayer);
        String title = ProjectorChannels.title(channel),
            detail = StatCollector.translateToLocalFormatted(LANG + "blocks", need),
            hint = StatCollector.translateToLocal(LANG + (clickedTier != null ? "pick_again_hint" : "pick_hint"));
        int inner = choiceWidth(title, detail, hint);
        ModularPanel panel = panel(inner, 0);
        List<Row> rows = new ArrayList<>();
        rows.add(
            Row.item(
                null,
                marked(StatCollector.translateToLocal(LANG + "default"), 0, current, preselected),
                null,
                preselected == 0,
                () -> {
                    working.setChannel(channel, 0);
                    confirm(panel);
                }));
        for (Map.Entry<Integer, ItemStack> tier : tiers.entrySet()) {
            int value = tier.getKey();
            String name = marked(ProjectorChannels.name(tier.getValue()), value, current, preselected);
            rows.add(countedRow(tier.getValue(), name, value == preselected, have, need, () -> {
                working.setChannel(channel, value);
                confirm(panel);
            }));
        }
        int listHeight = 2 + Math.min(VISIBLE, rows.size()) * ROW;
        panel.size(PAD * 2 + inner, TOP + LINE + 4 + listHeight + 4 + LINE + PAD);
        title(panel, inner, title, detail, CANCEL);
        int top = TOP + LINE + 4;
        panel.child(
            new IconRowList(() -> rows).reuseRows()
                .revealSelected()
                .pos(PAD, top)
                .size(inner, listHeight));
        panel.child(
            muted(hint).pos(PAD, top + listHeight + 5)
                .size(inner, LINE));
        Runnable quickPick = clickedTier == null ? null : () -> working.setChannel(channel, preselected);
        open(panel, working, quickPick, null, channelCells(shown, channel), GROUP_COLOR);
    }

    @Override
    public boolean onMousePressed(int mouseButton) {
        if (mouseButton - 100 == Minecraft.getMinecraft().gameSettings.keyBindPickBlock.getKeyCode()) {
            pickAgain();
            return true;
        }
        return super.onMousePressed(mouseButton);
    }

    @Override
    public boolean onKeyPressed(char typedChar, int keyCode) {
        if (hatches != null && (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER)) {
            confirmed = true;
            close();
            return true;
        }
        int pick = Minecraft.getMinecraft().gameSettings.keyBindPickBlock.getKeyCode();
        if (pick > 0 && keyCode == pick) {
            pickAgain();
            return true;
        }
        return super.onKeyPressed(typedChar, keyCode);
    }

    @Override
    public void onClose() {
        super.onClose();
        ProjectorClient.focus = new int[0];
        if (hatches != null && hatches.configChanged()) ConfigRegistry.save(ClientConfig.class);
        if (!confirmed || location != ProjectorClient.activeSlot() || working.writeToNBT()
            .equals(before)) return;
        // A machine reading may have ended while this was open; without the merge this edit would undo its result.
        ProjectorPlan opened = new ProjectorPlan(), latest = ProjectorClient.plan;
        opened.readFromNBT(before);
        if (latest != null && latest.machine == working.machine) working.merge(opened, latest);
        ProjectorClient.send(location, working);
    }

    private void pickAgain() {
        if (quickPick != null) quickPick.run();
        confirmed = true;
        close();
    }

    private static void open(ModularPanel panel, ProjectorPlan working, Runnable quickPick, ProjectorHatchPage hatches,
        int[] focus, int focusColor) {
        ProjectorClient.focus = focus;
        ProjectorClient.focusColor = focusColor;
        ClientGUI.open(new ProjectorSpotScreen(panel, working, quickPick, hatches).useTheme(ScreenThemes.projector()));
    }

    private static ModularPanel panel(int inner, int body) {
        int width = PAD * 2 + inner;
        ModularPanel panel = new ModularPanel(NAME).size(width, TOP + LINE + 4 + body + PAD)
            .topRel(0.5f, 0, 0.5f);
        panel.left(() -> left(panel, width), Unit.Measure.PIXEL)
            .transform(
                (widget, stack) -> PanelScale
                    .scaleAround(stack, PanelScale.fit(widget, 1), width, widget.getArea().height / 2f));
        return panel;
    }

    private static int left(ModularPanel panel, int width) {
        int screen = panel.getScreen()
            .getScreenArea().width, beside = screen / 2 + CROSSHAIR_GAP;
        if (beside + width + SCREEN_MARGIN <= screen) return beside;
        return screen - width - (width + 2 * SCREEN_MARGIN <= screen ? SCREEN_MARGIN : 0);
    }

    private static Supplier<List<Row>> untilEdited(ProjectorPlan plan, Supplier<List<Row>> build) {
        return new Supplier<>() {

            private ProjectorPlan.Settings builtFor;
            private List<Row> rows;

            @Override
            public List<Row> get() {
                ProjectorPlan.Settings settings = plan.settings();
                if (settings != builtFor) {
                    builtFor = settings;
                    rows = build.get();
                }
                return rows;
            }
        };
    }

    private static void choose(ModularPanel panel, ProjectorHatchPage hatches, String key) {
        hatches.chooseBlock(key);
        confirm(panel);
    }

    private static void confirm(ModularPanel panel) {
        if (!panel.isValid() || !(panel.getScreen() instanceof ProjectorSpotScreen screen)) return;
        screen.confirmed = true;
        screen.close();
    }

    private static int choiceWidth(String title, String detail, String hint) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int line = font.getStringWidth(title) + font.getStringWidth(detail)
            + font.getStringWidth(StatCollector.translateToLocal(LANG + CANCEL))
            + 2 * (TITLE_GAP + 1);
        return Math.max(CHOICE_WIDTH + SCROLL, Math.max(line, font.getStringWidth(hint) + 1));
    }

    private static void title(ModularPanel panel, int inner, String main, String detail, String keys) {
        panel.child(
            Flow.row()
                .pos(PAD, TOP)
                .size(inner, LINE)
                .childPadding(TITLE_GAP)
                .child(
                    IKey.str(main)
                        .asWidget()
                        .textAlign(Alignment.CenterLeft)
                        .height(LINE))
                .child(
                    muted(detail).textAlign(Alignment.CenterLeft)
                        .expanded()
                        .height(LINE))
                .child(
                    muted(StatCollector.translateToLocal(LANG + keys)).textAlign(Alignment.CenterRight)
                        .height(LINE)));
    }

    private static TextWidget<?> muted(String text) {
        return IKey.str(text)
            .asWidget()
            .color(
                AE2Look.ofTheme(ScreenThemes.projector())
                    .listMuted());
    }

    private static List<Row> kindRows(ProjectorHatchPage hatches) {
        List<Row> rows = new ArrayList<>();
        Object current = hatches.kind();
        for (Object kind : hatches.kinds()) {
            String name = ProjectorHatchPage.CASING.equals(kind) ? StatCollector.translateToLocal(LANG + "casing")
                : hatches.kindName(kind);
            rows.add(
                Row.item(hatches.kindIcon(kind), name, null, kind.equals(current), () -> hatches.chooseKind(kind)));
        }
        return rows;
    }

    private static List<Row> modelRows(ProjectorHatchPage hatches, Runnable confirm) {
        List<Row> rows = new ArrayList<>();
        if (ProjectorHatchPage.CASING.equals(hatches.kind())) {
            String chosen = hatches.casingKey();
            for (ItemStack block : hatches.casings()) {
                String key = ProjectorPlan.blockKey(block);
                rows.add(
                    Row.item(
                        block,
                        ProjectorChannels.name(block),
                        null,
                        key.equals(chosen),
                        () -> hatches.chooseCasing(key))
                        .onDoubleClick(confirm));
            }
            return rows;
        }
        Integer current = hatches.variant();
        for (int id : hatches.variants()) rows.add(
            Row.item(
                hatches.variantIcon(id),
                hatches.variantLabel(id),
                null,
                current != null && current == id,
                () -> hatches.chooseVariant(id))
                .onDoubleClick(confirm));
        return rows;
    }

    private static List<Row> amperesRows(ProjectorHatchPage hatches, Runnable confirm) {
        return levelRows(hatches, hatches::amperes, ProjectorHatchPage::amperesName, hatches::chooseAmperes, confirm);
    }

    private static List<Row> tierRows(ProjectorHatchPage hatches, Runnable confirm) {
        return levelRows(hatches, hatches::tiers, ProjectorHatchPage::tierName, hatches::chooseTier, confirm);
    }

    private static List<Row> levelRows(ProjectorHatchPage hatches, Supplier<List<Integer>> levels,
        IntFunction<String> name, IntConsumer choose, Runnable confirm) {
        List<Integer> ids = ProjectorHatchPage.CASING.equals(hatches.kind()) ? List.of() : levels.get();
        if (ids.size() < 2)
            return List.of(Row.item(null, StatCollector.translateToLocal(LANG + "no_tier"), null, false, null));
        List<Row> rows = new ArrayList<>();
        int held = hatches.held();
        for (int id : ids) rows.add(
            Row.item(null, name.apply(id), null, id == held, () -> choose.accept(id))
                .onDoubleClick(confirm));
        return rows;
    }

    private static Row countedRow(ItemStack icon, String name, boolean selected, Int2IntOpenHashMap have, int need,
        Runnable click) {
        int owned = have.get(Choice.idOf(icon));
        return Row.item(icon, name, owned + "/" + need, selected, click)
            .withDetailColor(owned >= need ? IconRowList.GOOD : IconRowList.BAD);
    }

    private static Integer tierOf(Choice choice, ItemStack clicked, String channel) {
        int tier = choice == null ? 0 : choice.tierOf(clicked);
        return tier > 0 ? tier : ProjectorChannels.tierOf(clicked, channel);
    }

    private static String marked(String name, int value, int current, int preselected) {
        if (value != current || value == preselected) return name;
        return StatCollector.translateToLocalFormatted(LANG + "current", name);
    }

    private static int[] cellsOf(ProjectorStructure shown, int group) {
        int[] cells = new int[shown.countOf(group)];
        int next = 0;
        for (int i = 0; i < shown.slotCells() && next < cells.length; i++) {
            int cell = shown.slotCell(i);
            if (shown.choiceOf[cell] == group) cells[next++] = cell;
        }
        return cells;
    }

    private static int[] channelCells(ProjectorStructure shown, String channel) {
        return cellsWhere(shown, cell -> {
            Choice choice = shown.choiceAt(cell);
            return choice != null && channel.equals(choice.channel());
        });
    }

    private static int[] cellsWhere(ProjectorStructure shown, IntPredicate test) {
        IntArrayList cells = new IntArrayList();
        for (int cell = 0; cell < shown.size; cell++) if (test.test(cell)) cells.add(cell);
        return cells.toIntArray();
    }
}
