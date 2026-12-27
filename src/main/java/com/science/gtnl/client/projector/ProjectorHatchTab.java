package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.MENU_WIDTH;
import static com.science.gtnl.client.projector.ProjectorWidgets.ROW;
import static com.science.gtnl.client.projector.ProjectorWidgets.SMALL;
import static com.science.gtnl.client.projector.ProjectorWidgets.column;
import static com.science.gtnl.client.projector.ProjectorWidgets.overlay;
import static com.science.gtnl.client.projector.ProjectorWidgets.trim;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.layout.CollapsingColumn;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.CycleDropdown;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.ValueStepper;
import com.science.gtnl.common.projector.ProjectorPlan;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorHatchTab {

    private static final String LANG = ProjectorGui.LANG;
    private static final int HEADER_HEIGHT = 26, CARD_HEIGHT = HEADER_HEIGHT + 5 * ROW + 2, NAME_Y = 9, TEXT_INSET = 17,
        ICON_WIDTH = 19, NEVER = -1, CLEAR_WIDTH = 44, HINT_Y = 4, HINT_LINE = 12, HINT_INSET = 4, KIND_MARGIN = 36,
        UNSELECTED_HEIGHT = 58, WIDE_CONTROL = 112;

    private final String searchHint = StatCollector.translateToLocal(LANG + "search_blocks"),
        noResults = StatCollector.translateToLocal(LANG + "no_matches");
    private final ProjectorGui gui;
    private final ProjectorHatchPage hatches;
    private final IconRowList hatchList = new IconRowList(this::shownRows).reuseRows();
    private final AE2Button clear = new AE2Button(ProjectorHatchTab::clearLabel, this::clearHatches);
    private final ItemDrawable spotIcon = new ItemDrawable();
    private List<Row> rows = Collections.emptyList();
    private int rowsVersion = NEVER, cardHeight = UNSELECTED_HEIGHT;

    public ProjectorHatchTab(ProjectorGui gui) {
        this.gui = gui;
        this.hatches = gui.hatches;
    }

    public Flow build() {
        int cardWidth = ProjectorGui.RIGHT_WIDTH;
        BooleanSupplier editable = hatches::editable, block = hatches::blockCell,
            casing = () -> editable.getAsBoolean() && ProjectorHatchPage.CASING.equals(hatches.kind()),
            model = () -> editable.getAsBoolean() && !casing.getAsBoolean(),
            casings = () -> casing.getAsBoolean() && hatches.casings()
                .size() > 1,
            any = () -> editable.getAsBoolean() || block.getAsBoolean();
        Flow card = new CollapsingColumn().size(cardWidth, cardHeight)
            .padding(0, 0, 1, 1)
            .background(gui.fullWell())
            .child(new SpotHeader(cardWidth))
            .child(new PickHint(cardWidth).setEnabledIf(w -> hatches.unselected()))
            .child(
                new ListRow(
                    () -> StatCollector.translateToLocal(LANG + (block.getAsBoolean() ? "block" : "hatch_kind")))
                        .width(cardWidth)
                        .control(
                            overlay(
                                WIDE_CONTROL,
                                kindDropdown().setEnabledIf(w -> editable.getAsBoolean()),
                                blockDropdown().setEnabledIf(w -> block.getAsBoolean())),
                            WIDE_CONTROL,
                            SMALL)
                        .setEnabledIf(w -> any.getAsBoolean()))
            .child(
                new ListRow(() -> StatCollector.translateToLocal(LANG + "hatch_variant")).width(cardWidth)
                    .control(
                        overlay(
                            WIDE_CONTROL,
                            variantDropdown().setEnabledIf(w -> model.getAsBoolean()),
                            casingDropdown().setEnabledIf(w -> casings.getAsBoolean())),
                        WIDE_CONTROL,
                        SMALL)
                    .setEnabledIf(w -> model.getAsBoolean() || casings.getAsBoolean()))
            .child(
                new ListRow(() -> StatCollector.translateToLocal(LANG + "hatch_level")).width(cardWidth)
                    .control(
                        new ValueStepper(hatches::tierLabel, hatches::stepTier).wheel(true)
                            .available(hatches::hasTiers)
                            .size(WIDE_CONTROL, SMALL),
                        WIDE_CONTROL,
                        SMALL)
                    .setEnabledIf(
                        w -> model.getAsBoolean() && !hatches.tiers()
                            .isEmpty()))
            .child(
                new ListRow(() -> StatCollector.translateToLocal(LANG + "hatch_amperes")).width(cardWidth)
                    .control(
                        new ValueStepper(hatches::amperesLabel, hatches::stepAmperes).wheel(true)
                            .available(hatches::hasAmperes)
                            .size(WIDE_CONTROL, SMALL),
                        WIDE_CONTROL,
                        SMALL)
                    .setEnabledIf(
                        w -> model.getAsBoolean() && !hatches.amperes()
                            .isEmpty()))
            .child(
                new ParentWidget<>().size(cardWidth, ROW)
                    .setEnabledIf(w -> any.getAsBoolean())
                    .child(
                        ProjectorWidgets.sameRow(hatches, LANG)
                            .width(cardWidth)
                            .setEnabledIf(w -> !hatches.channelCasing()))
                    .child(
                        new ListRow(() -> StatCollector.translateToLocal(ProjectorSpotScreen.LANG + "channel_casing"))
                            .width(cardWidth)
                            .setEnabledIf(w -> hatches.channelCasing())));
        int width = ProjectorGui.RIGHT_WIDTH, height = ProjectorGui.PAGE_HEIGHT;
        return column().size(width, height)
            .childPadding(4)
            .child(card)
            .child(hatchList.size(width, height - cardHeight - 4))
            .onUpdateListener(page -> {
                int needed = hatches.unselected() ? UNSELECTED_HEIGHT : CARD_HEIGHT;
                if (needed == cardHeight) return;
                cardHeight = needed;
                card.height(needed);
                hatchList.height(height - needed - 4);
                page.scheduleResize();
            });
    }

    private <T> CycleDropdown<T> options(CycleDropdown<T> dropdown, Supplier<List<T>> choices) {
        int[] shown = { NEVER };
        return dropdown.width(WIDE_CONTROL)
            .menuWidth(MENU_WIDTH)
            .onUpdateListener(widget -> {
                int version = hatches.version();
                if (shown[0] == version) return;
                shown[0] = version;
                widget.choices(choices.get());
            }, true);
    }

    private CycleDropdown<String> blockMenu(String name, Supplier<String> get, Consumer<String> choose,
        Supplier<List<String>> keys) {
        return options(ProjectorWidgets.dropdown(name, String.class, get, choose, this::blockOption), keys)
            .searchAsync(searchHint, noResults, hatches::searchBlocks);
    }

    private CycleDropdown<String> casingDropdown() {
        return blockMenu("casing", hatches::casingKey, hatches::chooseCasing, hatches::casingKeys);
    }

    private CycleDropdown<String> blockDropdown() {
        return blockMenu("block", hatches::blockKey, hatches::chooseBlock, hatches::blockKeys);
    }

    private IWidget blockOption(String key) {
        if (key == null) return CycleDropdown.iconOption(null, "");
        if (ProjectorPlan.AIR.equals(key))
            return CycleDropdown.iconOption(null, StatCollector.translateToLocal(ProjectorSpotScreen.LANG + "empty"));
        ItemStack stack = hatches.stackOf(key);
        return CycleDropdown.iconOption(stack, stack == null ? key : ProjectorChannels.name(stack));
    }

    private CycleDropdown<Integer> kindDropdown() {
        return options(
            ProjectorWidgets.dropdown(
                "kind",
                Integer.class,
                hatches::kindId,
                hatches::chooseKind,
                id -> id == null ? CycleDropdown.iconOption(null, "")
                    : CycleDropdown.iconOption(hatches.hatchIcon(id), hatches.kindName(id))),
            hatches::kindIds).searchAsync(searchHint, noResults, hatches::searchKinds);
    }

    private CycleDropdown<Integer> variantDropdown() {
        CycleDropdown<Integer> dropdown = ProjectorWidgets
            .dropdown("variant", Integer.class, hatches::variant, hatches::chooseVariant, this::variantOption);
        dropdown.optionToWidget(
            (id, selected) -> selected || id == null ? variantOption(id)
                : CycleDropdown.iconOption(hatches.hatchIcon(id), hatches.variantOption(id)));
        return options(dropdown, hatches::variants).searchAsync(searchHint, noResults, hatches::searchModels);
    }

    private IWidget variantOption(Integer id) {
        return id == null ? CycleDropdown.iconOption(null, "")
            : CycleDropdown.iconOption(hatches.hatchIcon(id), hatches.variantLabel(id));
    }

    private List<Row> shownRows() {
        int version = hatches.version();
        if (version != rowsVersion) {
            rowsVersion = version;
            rows = hatches.spotRows(title -> title.withControl(clear, CLEAR_WIDTH), gui.wellWidth - KIND_MARGIN);
            rows.addAll(hatches.choiceRows());
            rows.addAll(hatches.addRows());
        }
        return rows;
    }

    private static String clearLabel() {
        return ProjectorBuildRequest.armed(ProjectorBuildRequest.CLEAR_HATCHES)
            ? EnumChatFormatting.RED + StatCollector.translateToLocal(ProjectorHud.LANG + "confirm")
            : StatCollector.translateToLocal(LANG + "clear_hatches");
    }

    private void clearHatches() {
        if (ProjectorBuildRequest.confirm(ProjectorBuildRequest.CLEAR_HATCHES)) gui.working.clearHatches();
    }

    private class PickHint extends Widget<PickHint> {

        private final List<String> lines = new ObjectArrayList<>();

        private PickHint(int width) {
            size(width, UNSELECTED_HEIGHT - HEADER_HEIGHT - 2);
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            for (int part = 0; part < 2; part++) {
                String text = StatCollector.translateToLocal(LANG + "pick_hint." + part);
                lines.addAll(font.listFormattedStringToWidth(text, width - 2 * HINT_INSET));
            }
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            int width = getArea().width, y = HINT_Y;
            for (String line : lines) {
                AE2Draw.text(line, (width - font.getStringWidth(line)) / 2, y, gui.muted, false);
                y += HINT_LINE;
            }
        }
    }

    private class SpotHeader extends ParentWidget<SpotHeader> {

        private SpotHeader(int width) {
            size(width, HEADER_HEIGHT);
            child(
                new AE2Button(() -> "<", () -> hatches.step(-1)).repeat()
                    .size(ValueStepper.ARROW_WIDTH, ProjectorWidgets.BUTTON)
                    .left(2)
                    .top(3));
            child(
                new AE2Button(() -> ">", () -> hatches.step(1)).repeat()
                    .size(ValueStepper.ARROW_WIDTH, ProjectorWidgets.BUTTON)
                    .right(2)
                    .top(3));
        }

        @Override
        public boolean canHover() {
            return true;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            int left = TEXT_INSET, right = getArea().width - TEXT_INSET;
            String name = hatches.nameLine();
            if (name.isEmpty()) {
                String spots = trim(hatches.placeLine(), right - left);
                AE2Draw.text(
                    spots,
                    left + (right - left - font.getStringWidth(spots)) / 2,
                    NAME_Y,
                    gui.look.listText(),
                    false);
                return;
            }
            ItemStack icon = hatches.icon();
            String count = hatches.countLine();
            int countWidth = count.isEmpty() ? 0 : font.getStringWidth(count) + 3;
            int iconWidth = icon == null ? 0 : ICON_WIDTH;
            String shown = trim(name, right - left - countWidth - iconWidth);
            int group = iconWidth + font.getStringWidth(shown);
            int start = Math.max(left, Math.min(left + (right - left - group) / 2, right - countWidth - group));
            if (icon != null) spotIcon.setItem(icon)
                .draw(context, start, 5, 16, 16, widgetTheme.getTheme());
            AE2Draw.text(shown, start + iconWidth, NAME_Y, gui.look.listText(), false);
            if (!count.isEmpty()) AE2Draw.text(count, right - countWidth + 3, NAME_Y, gui.muted, false);
        }
    }
}
