package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.SearchableIconList;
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
import it.unimi.dsi.fastutil.ints.Int2ObjectSortedMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorSpotScreen extends ModularScreen {

    public static final String LANG = "gtnl.projector.spot.";
    private static final String NAME = "projector_spot", CANCEL = "cancel";
    private static final int PAD = 7, TOP = 6, LINE = 10, HEADER = AE2Theme.TEXT_FIELD_HEIGHT, ROW = IconRowList.ROW,
        VISIBLE = 7, KIND_WIDTH = 76, MODEL_WIDTH = 150, TIER_WIDTH = 40, AMPERES_WIDTH = 64, CHOICE_WIDTH = 160,
        GAP = 2, TITLE_GAP = 6, BUTTON = 16, BUTTON_WIDTH = 60, CONFIRM_WIDTH = 50, CROSSHAIR_GAP = 12,
        SCREEN_MARGIN = 4, HATCH_COLOR = 0x40D8FF, GROUP_COLOR = 0xB070FF;
    private static final int SCROLL = IconRowList.AE2_SCROLL_COLUMN;

    private final int location;
    private final ProjectorPlan working;
    private final NBTTagCompound before;
    private final Runnable quickPick;
    private final ProjectorHatchPage hatches;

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
        Runnable confirmAction = () -> confirm(panel);
        hatchColumns(panel, hatches, confirmAction, headTop, kinds, models, listHeight);
        panel.child(
            muted(StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_level")).textAlign(Alignment.CenterLeft)
                .pos(PAD + kinds + GAP + models + GAP + 2, headTop)
                .size(tiers - 2, HEADER));
        panel.child(
            muted(StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_amperes")).textAlign(Alignment.CenterLeft)
                .pos(PAD + kinds + GAP + models + GAP + tiers + GAP + 2, headTop)
                .size(amperes - 2, HEADER));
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
        panel.child(
            new AE2Button(
                () -> StatCollector.translateToLocal(LANG + "full"),
                () -> { if (confirm(panel)) ProjectorClient.openAt(shown, cell); })
                    .pos(PAD + inner - CONFIRM_WIDTH - GAP - BUTTON_WIDTH, bottom + 1)
                    .size(BUTTON_WIDTH, BUTTON));
        panel.child(
            new AE2Button(() -> StatCollector.translateToLocal(LANG + "confirm"), confirmAction)
                .pos(PAD + inner - CONFIRM_WIDTH, bottom + 1)
                .size(CONFIRM_WIDTH, BUTTON));
        open(panel, working, null, hatches, new int[] { cell }, HATCH_COLOR);
    }

    public static void openChoice(ProjectorStructure shown, int cell) {
        Choice choice = shown.choiceAt(cell);
        ProjectorPlan working = ProjectorClient.plan.copy();
        ProjectorHatchPage hatches = new ProjectorHatchPage(() -> shown, working, () -> cell, spot -> {});
        int need = hatches.sameCasing() ? hatches.groupSize() : 1;
        Int2IntOpenHashMap have = ProjectorClient.inventory(Minecraft.getMinecraft().thePlayer);
        String chosen = hatches.blockKey();
        String title = StatCollector.translateToLocal(LANG + "block"),
            detail = StatCollector.translateToLocalFormatted(LANG + "cells", need),
            hint = StatCollector.translateToLocalFormatted(LANG + "group_hint", need);
        int inner = choiceWidth(title, detail, hint);
        List<String> keys = hatches.blockKeys();
        int height = SearchableIconList.HEADER + 2 + Math.min(VISIBLE, keys.size()) * ROW;
        ModularPanel panel = panel(inner, height + 4 + LINE);
        title(panel, inner, title, detail, CANCEL);
        int top = TOP + LINE + 4;
        SearchableIconList<String> blocks = new SearchableIconList<>(
            StatCollector.translateToLocal(ProjectorGui.LANG + "search_blocks"),
            StatCollector.translateToLocal(ProjectorGui.LANG + "no_matches"),
            hatches::searchBlocks,
            key -> choose(panel, hatches, key),
            (key, click) -> {
                if (ProjectorPlan.AIR.equals(key)) return Row
                    .item(null, StatCollector.translateToLocal(LANG + "empty"), null, key.equals(chosen), click);
                ItemStack block = hatches.stackOf(key);
                return countedRow(block, ProjectorChannels.name(block), key.equals(chosen), have, need, click);
            });
        blocks.options(keys);
        panel.child(
            blocks.pos(PAD, top)
                .size(inner, height));
        panel.child(
            muted(hint).pos(PAD, top + height + 5)
                .size(inner, LINE));
        int[] focus = hatches.sameCasing() ? cellsOf(shown, choice, need) : new int[] { cell };
        open(panel, working, null, hatches, focus, GROUP_COLOR);
    }

    public static void openChannel(ProjectorStructure shown, int group, String channel, ItemStack clicked) {
        ProjectorPlan working = ProjectorClient.plan.copy();
        if (group < 0) group = shown.groupOfChannel(channel);
        Choice choice = group < 0 ? null : shown.choices.get(group);
        Int2ObjectSortedMap<ItemStack> tiers = choice == null ? ProjectorChannels.tiers(channel)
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
        for (var tier : tiers.int2ObjectEntrySet()) {
            int value = tier.getIntKey();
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
        if (!getContext().isFocused()
            && mouseButton - 100 == Minecraft.getMinecraft().gameSettings.keyBindPickBlock.getKeyCode()) {
            pickAgain();
            return true;
        }
        return super.onMousePressed(mouseButton);
    }

    @Override
    public boolean onKeyPressed(char typedChar, int keyCode) {
        if (getContext().isFocused()) return super.onKeyPressed(typedChar, keyCode);
        if (hatches != null && (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER)) {
            commit();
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
    }

    private boolean commit() {
        if (location != ProjectorClient.activeSlot()) {
            close();
            return false;
        }
        if (working.writeToNBT()
            .equals(before)) {
            close();
            return true;
        }
        // A machine reading may have ended while this was open; without the merge this edit would undo its result.
        ProjectorPlan opened = new ProjectorPlan(), latest = ProjectorClient.plan;
        opened.readFromNBT(before);
        if (latest == null || latest.machine != working.machine) return false;
        working.merge(opened, latest);
        if (!ProjectorClient.send(location, working)) return false;
        ProjectorHistory.open(location, latest)
            .recordDesign(working);
        close();
        return true;
    }

    private void pickAgain() {
        if (quickPick != null) quickPick.run();
        commit();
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
                (widget, stack) -> PanelScale.scaleAround(
                    stack,
                    PanelScale.fit(widget, ClientConfig.projector.guiScale),
                    width,
                    widget.getArea().height / 2f));
        return panel;
    }

    private static int left(ModularPanel panel, int width) {
        int screen = panel.getScreen()
            .getScreenArea().width, beside = screen / 2 + CROSSHAIR_GAP;
        int visible = Math.round(width * PanelScale.fit(panel, ClientConfig.projector.guiScale));
        int margin = visible + 2 * SCREEN_MARGIN <= screen ? SCREEN_MARGIN : 0;
        return Math.min(beside + visible, screen - margin) - width;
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

    private static boolean confirm(ModularPanel panel) {
        return panel.isValid() && panel.getScreen() instanceof ProjectorSpotScreen screen && screen.commit();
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

    private static void hatchColumns(ModularPanel panel, ProjectorHatchPage hatches, Runnable confirm, int top,
        int kinds, int models, int listHeight) {
        String empty = StatCollector.translateToLocal(ProjectorGui.LANG + "no_matches");
        String model = StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_variant");
        int left = PAD + kinds + GAP, height = listHeight + SearchableIconList.HEADER;
        SearchableIconList<Integer> variants = new SearchableIconList<>(
            model,
            empty,
            hatches::searchModels,
            hatches::chooseVariant,
            (id, click) -> Row.item(hatches.hatchIcon(id), hatches.variantOption(id), null, id == hatches.held(), click)
                .onDoubleClick(confirm));
        SearchableIconList<String> casings = new SearchableIconList<>(
            model,
            empty,
            hatches::searchBlocks,
            hatches::chooseCasing,
            (key, click) -> {
                ItemStack block = hatches.stackOf(key);
                return Row.item(block, ProjectorChannels.name(block), null, key.equals(hatches.casingKey()), click)
                    .onDoubleClick(confirm);
            });
        SearchableIconList<Integer> types = new SearchableIconList<>(
            StatCollector.translateToLocal(ProjectorGui.LANG + "hatch_kind"),
            empty,
            hatches::searchKinds,
            id -> {
                Object previous = hatches.kind();
                hatches.chooseKind(id);
                if (!Objects.equals(previous, hatches.kind())) {
                    variants.clearQuery();
                    casings.clearQuery();
                }
            },
            (id, click) -> {
                String name = id == ProjectorPlan.CASING ? StatCollector.translateToLocal(LANG + "casing")
                    : hatches.kindName(id);
                return Row.item(hatches.hatchIcon(id), name, null, id == hatches.held(), click);
            });
        panel.child(
            types.pos(PAD, top)
                .size(kinds, height));
        panel.child(
            variants.pos(left, top)
                .size(models, height));
        panel.child(
            casings.pos(left, top)
                .size(models, height));
        int[] shown = { -1 };
        panel.onUpdateListener(widget -> {
            int version = hatches.version();
            if (version == shown[0]) return;
            shown[0] = version;
            boolean casing = ProjectorHatchPage.CASING.equals(hatches.kind());
            variants.setEnabled(!casing);
            casings.setEnabled(casing);
            types.options(hatches.kindIds());
            if (casing) casings.options(hatches.casingKeys());
            else variants.options(hatches.variants());
        }, true);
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
        if (ids.isEmpty())
            return List.of(Row.item(null, StatCollector.translateToLocal(LANG + "no_tier"), null, false, null));
        if (ids.size() == 1) return List.of(Row.item(null, name.apply(ids.get(0)), null, true, null));
        List<Row> rows = new ArrayList<>();
        int held = hatches.held();
        for (int id : ids) rows.add(
            Row.item(null, name.apply(id), null, id == held, () -> choose.accept(id))
                .withKey(id)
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

    private static int[] cellsOf(ProjectorStructure shown, Choice group, int count) {
        int[] cells = new int[count];
        int next = 0;
        for (int i = 0; i < shown.slotCells() && next < cells.length; i++) {
            int cell = shown.slotCell(i);
            if (ProjectorHatchPage.sameGroup(group, shown.choiceAt(cell))) cells[next++] = cell;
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
