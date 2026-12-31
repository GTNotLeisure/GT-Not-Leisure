package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.CONTROL;
import static com.science.gtnl.client.projector.ProjectorWidgets.ROW;
import static com.science.gtnl.client.projector.ProjectorWidgets.SMALL;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.widget.CycleDropdown;
import com.gtnllib.gui.widget.GTNLListWidget;
import com.gtnllib.gui.widget.HandleScrollData;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectSortedMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class ProjectorParameterTab {

    public static final int CHANNEL_MENUS = 16;
    private static final int ROWS_ABOVE_CHANNELS = 4;
    private static final String LANG = ProjectorGui.LANG;

    private final ProjectorGui gui;
    private final ProjectorPlan working;
    private final ListWidget<IWidget, ?> parameterList;
    private Object parameterLayout;
    private String pendingChannel;

    private record ParameterLayout(int machine, List<String> channels) {}

    public ProjectorParameterTab(ProjectorGui gui) {
        this.gui = gui;
        this.working = gui.working;
        parameterList = new GTNLListWidget<>().scrollDirection(new HandleScrollData(gui.variant).rows(ROW))
            .crossAxisAlignment(Alignment.CrossAxis.START);
    }

    public ParentWidget<?> build() {
        int width = ProjectorGui.RIGHT_WIDTH, height = ProjectorGui.PAGE_HEIGHT;
        return new ParentWidget<>().size(width, height)
            .background(gui.well())
            .disableHoverThemeBackground(true)
            .child(
                parameterList.left(0)
                    .top(1)
                    .size(width, height - 2)
                    .onUpdateListener(list -> refresh(), true));
    }

    public void reveal(String channel) {
        pendingChannel = channel;
    }

    private void refresh() {
        ProjectorStructure structure = gui.structure();
        ParameterLayout layout = new ParameterLayout(
            working.machine,
            structure == null ? List.of() : structure.channels);
        if (layout.equals(parameterLayout)) {
            if (pendingChannel != null) {
                int index = layout.channels()
                    .indexOf(pendingChannel);
                pendingChannel = null;
                if (index >= 0) parameterList.getScrollData()
                    .scrollTo(
                        parameterList.getScrollArea(),
                        (index + ROWS_ABOVE_CHANNELS) * ROW - (parameterList.getArea().height - ROW) / 2);
            }
            return;
        }
        parameterLayout = layout;
        parameterList.removeAll();
        Consumer<IWidget> add = parameterList::child;
        add.accept(
            gui.controlRow(
                LANG + "master",
                entry(1, ProjectorPlan.MAX_MASTER, 1, () -> working.master, value -> working.master = (int) value))
                .addTooltipLine(IKey.lang(LANG + "master_hint")));
        add.accept(
            gui.controlRow(LANG + "hatch_tier", hatchTierDropdown())
                .addTooltipLine(IKey.lang(LANG + "hatch_tier_hint")));
        add.accept(
            gui.controlRow(
                LANG + "build_style",
                ProjectorWidgets
                    .dropdown(
                        "build_style",
                        StructureAnimationStyle.class,
                        () -> working.buildStyle,
                        style -> working.buildStyle = style,
                        style -> CycleDropdown
                            .iconOption(null, style == null ? "" : ProjectorWidgets.styleName(style), Alignment.Center))
                    .choices(ObjectList.of(StructureAnimationStyle.values()))));
        if (!layout.channels()
            .isEmpty()) {
            add.accept(gui.header(LANG + "channels"));
            for (int i = 0; i < layout.channels()
                .size(); i++)
                add.accept(
                    channelRow(
                        layout.channels()
                            .get(i),
                        i));
        }
        parameterList.scheduleResize();
    }

    private CycleDropdown<Integer> hatchTierDropdown() {
        IntArrayList tiers = new IntArrayList(ProjectorPlan.MAX_HATCH_TIER + 1);
        for (int tier = 0; tier <= ProjectorPlan.MAX_HATCH_TIER; tier++) tiers.add(tier);
        return ProjectorWidgets
            .dropdown(
                "hatch_tier",
                Integer.class,
                () -> working.hatchTier,
                tier -> working.hatchTier = tier,
                tier -> CycleDropdown
                    .iconOption(null, tier == null ? "" : ProjectorHatchPage.coloredTier(tier), Alignment.Center))
            .ascendingWheel(true)
            .choices(tiers);
    }

    private String followsDefault(String key) {
        return StatCollector.translateToLocalFormatted(LANG + key, working.master);
    }

    // CycleDropdown.iconOption keeps showing the old number: its scrolling text misses a change during a resize.
    private IWidget defaultOption() {
        return Flow.row()
            .widthRel(1f)
            .height(CycleDropdown.OPTION_HEIGHT)
            .child(
                IKey.dynamic(() -> followsDefault("channel_default"))
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .expanded()
                    .heightRel(1f));
    }

    private ListRow channelRow(String channel, int index) {
        Int2ObjectSortedMap<ItemStack> tiers = ProjectorChannels.tiers(channel, gui.structure());
        Widget<?> control;
        if (tiers.isEmpty()) {
            control = entry(
                0,
                ProjectorChannels.max(channel),
                0,
                () -> working.channel(channel),
                next -> working.setChannel(channel, (int) next));
        } else {
            IntArrayList choices = new IntArrayList(tiers.size() + 1);
            choices.add(0);
            choices.addAll(tiers.keySet());
            control = ProjectorWidgets.dropdown(
                "channel_" + Math.min(index, CHANNEL_MENUS - 1),
                Integer.class,
                () -> working.channel(channel),
                value -> working.setChannel(channel, value == null ? 0 : value),
                value -> {
                    if (value == null || value == 0) return defaultOption();
                    ItemStack stack = tiers.get(value.intValue());
                    return CycleDropdown.iconOption(stack, ProjectorChannels.name(stack));
                })
                .ascendingWheel(true)
                .choices(choices);
        }
        String description = ProjectorChannels.description(channel);
        ListRow row = new ListRow(() -> ProjectorChannels.shortName(channel)).width(gui.parameterRowWidth())
            .control(control, CONTROL, SMALL);
        if (tiers.isEmpty()) row.addTooltipLine(IKey.dynamic(() -> followsDefault("channel_zero")));
        if (description != null && !description.isEmpty()) {
            String gray = EnumChatFormatting.GRAY.toString();
            String text = description.replace(EnumChatFormatting.RESET.toString(), gray);
            for (String line : text.split("\\r?\\n")) row.addTooltipLine(gray + line);
        }
        return row;
    }

    private static NumberEntryWidget entry(long min, long max, long reset, LongSupplier current, LongConsumer set) {
        return new NumberEntryWidget().wheel(true)
            .bounds(min, max)
            .textAlignment(Alignment.Center)
            .resetValue(reset)
            .follow(current)
            .onChange(set)
            .size(CONTROL, SMALL);
    }
}
