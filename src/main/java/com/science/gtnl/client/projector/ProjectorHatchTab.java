package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.CONTROL;
import static com.science.gtnl.client.projector.ProjectorWidgets.MENU_WIDTH;
import static com.science.gtnl.client.projector.ProjectorWidgets.ROW;
import static com.science.gtnl.client.projector.ProjectorWidgets.SMALL;
import static com.science.gtnl.client.projector.ProjectorWidgets.column;
import static com.science.gtnl.client.projector.ProjectorWidgets.overlay;
import static com.science.gtnl.client.projector.ProjectorWidgets.trim;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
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

@SideOnly(Side.CLIENT)
public class ProjectorHatchTab {

    private static final String LANG = ProjectorGui.LANG;
    private static final int HEADER_HEIGHT = 26, CARD_HEIGHT = HEADER_HEIGHT + 5 * ROW + 2, NAME_Y = 9, TEXT_INSET = 17,
        ICON_WIDTH = 19, NEVER = -1, CLEAR_WIDTH = 44, HINT_Y = 25, HINT_LINE = 12, HINT_INSET = 4, KIND_MARGIN = 36;

    private final ProjectorGui gui;
    private final ProjectorHatchPage hatches;
    private final IconRowList hatchList = new IconRowList(this::shownRows).reuseRows();
    private final AE2Button clear = new AE2Button(ProjectorHatchTab::clearLabel, this::clearHatches);
    private final ItemDrawable spotIcon = new ItemDrawable();
    private List<Row> rows = Collections.emptyList();
    private int rowsVersion = NEVER;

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
        Flow card = column().size(cardWidth, CARD_HEIGHT)
            .collapseDisabledChild()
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
                                kindDropdown().setEnabledIf(w -> editable.getAsBoolean()),
                                blockDropdown().setEnabledIf(w -> block.getAsBoolean())),
                            CONTROL,
                            SMALL)
                        .setEnabledIf(w -> any.getAsBoolean()))
            .child(
                new ListRow(() -> StatCollector.translateToLocal(LANG + "hatch_variant")).width(cardWidth)
                    .control(
                        overlay(
                            variantDropdown().setEnabledIf(w -> model.getAsBoolean()),
                            casingDropdown().setEnabledIf(w -> casings.getAsBoolean())),
                        CONTROL,
                        SMALL)
                    .setEnabledIf(w -> model.getAsBoolean() || casings.getAsBoolean()))
            .child(
                new ListRow(() -> StatCollector.translateToLocal(LANG + "hatch_level")).width(cardWidth)
                    .control(
                        new ValueStepper(hatches::tierLabel, hatches::stepTier).wheel(true)
                            .size(CONTROL, SMALL),
                        CONTROL,
                        SMALL)
                    .setEnabledIf(w -> model.getAsBoolean() && hatches.hasTiers()))
            .child(
                new ListRow(() -> StatCollector.translateToLocal(LANG + "hatch_amperes")).width(cardWidth)
                    .control(
                        new ValueStepper(hatches::amperesLabel, hatches::stepAmperes).wheel(true)
                            .size(CONTROL, SMALL),
                        CONTROL,
                        SMALL)
                    .setEnabledIf(w -> model.getAsBoolean() && hatches.hasAmperes()))
            .child(
                new ParentWidget<>().size(cardWidth, ROW)
                    .setEnabledIf(w -> any.getAsBoolean())
                    .child(
                        ProjectorWidgets.sameRow(hatches, LANG)
                            .width(cardWidth)
                            .setEnabledIf(w -> !block.getAsBoolean() && !hatches.channelCasing()))
                    .child(
                        new ListRow(
                            () -> block.getAsBoolean()
                                ? StatCollector.translateToLocalFormatted(LANG + "group_cells", hatches.groupSize())
                                : StatCollector.translateToLocal(ProjectorSpotScreen.LANG + "channel_casing"))
                                    .width(cardWidth)
                                    .setEnabledIf(w -> block.getAsBoolean() || hatches.channelCasing())));
        int width = ProjectorGui.RIGHT_WIDTH, height = ProjectorGui.PAGE_HEIGHT;
        return column().size(width, height)
            .childPadding(4)
            .child(card)
            .child(hatchList.size(width, height - CARD_HEIGHT - 4));
    }

    private <T> CycleDropdown<T> live(CycleDropdown<T> dropdown, Supplier<List<T>> choices) {
        int[] shown = { NEVER };
        dropdown.menuWidth(MENU_WIDTH)
            .onUpdateListener(widget -> {
                int version = hatches.version();
                if (shown[0] == version) return;
                shown[0] = version;
                widget.choices(choices.get());
            }, true);
        return dropdown;
    }

    private CycleDropdown<String> casingDropdown() {
        return live(
            ProjectorWidgets
                .dropdown("casing", String.class, hatches::casingKey, hatches::chooseCasing, this::blockOption),
            hatches::casingKeys);
    }

    private CycleDropdown<String> blockDropdown() {
        return live(
            ProjectorWidgets
                .dropdown("block", String.class, hatches::blockKey, hatches::chooseBlock, this::blockOption),
            hatches::blockKeys);
    }

    private IWidget blockOption(String key) {
        if (key == null) return CycleDropdown.iconOption(null, "");
        if (ProjectorPlan.AIR.equals(key))
            return CycleDropdown.iconOption(null, StatCollector.translateToLocal(ProjectorSpotScreen.LANG + "empty"));
        ItemStack stack = hatches.stackOf(key);
        return CycleDropdown.iconOption(stack, stack == null ? key : ProjectorChannels.name(stack));
    }

    private CycleDropdown<Object> kindDropdown() {
        return live(
            ProjectorWidgets.dropdown(
                "kind",
                Object.class,
                hatches::kind,
                hatches::chooseKind,
                kind -> CycleDropdown.iconOption(hatches.kindIcon(kind), hatches.kindName(kind))),
            hatches::kinds);
    }

    private CycleDropdown<Integer> variantDropdown() {
        return live(
            ProjectorWidgets.dropdown(
                "variant",
                Integer.class,
                hatches::variant,
                hatches::chooseVariant,
                first -> CycleDropdown.iconOption(
                    first == null ? null : hatches.variantIcon(first),
                    first == null ? "" : hatches.variantLabel(first))),
            hatches::variants);
    }

    private List<Row> shownRows() {
        int version = hatches.version();
        if (version != rowsVersion) {
            rowsVersion = version;
            rows = hatches.spotRows(title -> title.withControl(clear, CLEAR_WIDTH), gui.wellWidth - KIND_MARGIN);
            rows.addAll(hatches.choiceRows());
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

        private PickHint(int width) {
            size(width, CARD_HEIGHT - HEADER_HEIGHT - 2);
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            int width = getArea().width, y = HINT_Y;
            for (int part = 0; part < 2; part++) {
                String text = StatCollector.translateToLocal(LANG + "pick_hint." + part);
                for (String line : font.listFormattedStringToWidth(text, width - 2 * HINT_INSET)) {
                    AE2Draw.text(line, (width - font.getStringWidth(line)) / 2, y, gui.muted, false);
                    y += HINT_LINE;
                }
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
