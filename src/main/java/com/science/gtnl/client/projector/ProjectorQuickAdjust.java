package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectSortedMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorQuickAdjust {

    private record Option(String name, Supplier<String> value, IntConsumer change, Supplier<ItemStack> icon) {}

    private final ProjectorPlan original = ProjectorClient.plan, working = original.copy();
    private final List<Option> options = new ArrayList<>();
    private final ProjectorStructure shown;
    private final Choice choice;
    private final ProjectorHatchPage hatches;
    private final Runnable tap;
    private final long pressedAt = Minecraft.getSystemTime();
    private int selected;
    private boolean used;
    private ItemStack icon;
    private String name;

    private ProjectorQuickAdjust(ProjectorStructure shown, int cell, boolean controller, Runnable tap) {
        this.shown = shown;
        choice = shown.choiceAt(cell);
        this.tap = tap;
        if (controller) {
            hatches = null;
            ItemStack machine = ProjectorMachines.stackOf(working.machine);
            options.add(
                new Option(
                    label("master"),
                    () -> Integer.toString(working.master),
                    step -> working.master = clamp(working.master + step, 1, ProjectorPlan.MAX_MASTER),
                    () -> machine));
            options.add(
                new Option(
                    label("hatch_tier"),
                    () -> ProjectorHatchPage.coloredTier(working.hatchTier),
                    step -> working.hatchTier = clamp(working.hatchTier + step, 0, ProjectorPlan.MAX_HATCH_TIER),
                    () -> machine));
            for (String channel : shown.channels) addChannel(channel, null);
        } else {
            hatches = new ProjectorHatchPage(() -> shown, working, () -> cell, spot -> {}).singleCell();
            rebuildOptions();
        }
        refresh();
    }

    static ProjectorQuickAdjust start(ProjectorStructure shown, int cell, boolean controller, Runnable tap) {
        if (!controller) {
            Choice choice = shown.choiceAt(cell);
            if (shown.slotAt(cell) == null && (choice == null || choice.channel() == null)) return null;
        }
        return new ProjectorQuickAdjust(shown, cell, controller, tap);
    }

    private static String label(String key) {
        return StatCollector.translateToLocal(ProjectorGui.LANG + key);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private void rebuildOptions() {
        options.clear();
        if (hatches.editable()) {
            options.add(
                new Option(
                    label("hatch_kind"),
                    () -> hatches.held() < 0 ? "-" : hatches.kindName(hatches.held()),
                    step -> cycle(hatches.kindIds(), step, hatches::chooseKind),
                    hatches::icon));
            if (hatches.variants()
                .size() > 1)
                options.add(
                    new Option(
                        label("hatch_variant"),
                        () -> hatches.variantLabel(hatches.held()),
                        step -> cycle(hatches.variants(), step, hatches::chooseVariant),
                        hatches::icon));
            if (hatches.hasTiers())
                options.add(new Option(label("hatch_level"), hatches::tierLabel, hatches::stepTier, hatches::icon));
            if (hatches.hasAmperes()) options
                .add(new Option(label("hatch_amperes"), hatches::amperesLabel, hatches::stepAmperes, hatches::icon));
        }
        if (choice != null && choice.channel() != null) addChannel(choice.channel(), choice);
        selected = Math.min(selected, options.size() - 1);
    }

    private void cycle(List<Integer> ids, int step, IntConsumer choose) {
        if (ids.isEmpty()) return;
        int index = ids.indexOf(hatches.held());
        choose.accept(ids.get(index < 0 ? 0 : Math.floorMod(index + step, ids.size())));
    }

    private void addChannel(String channel, Choice choice) {
        Channel option = new Channel(channel, choice);
        options.add(new Option(ProjectorChannels.shortName(channel), option::value, option::change, option::icon));
    }

    // A controller can expose many channels. Resolve the item lists only when selected.
    private class Channel {

        private final String channel;
        private final Choice choice;
        private Int2ObjectSortedMap<ItemStack> tiers;
        private IntArrayList values;

        private Channel(String channel, Choice choice) {
            this.channel = channel;
            this.choice = choice;
        }

        private void load() {
            if (tiers != null) return;
            tiers = choice == null ? ProjectorChannels.tiers(channel, shown) : ProjectorChannels.tiers(choice);
            values = new IntArrayList(tiers.size() + 1);
            values.add(0);
            for (int value : tiers.keySet()) if (value > 0) values.add(value);
        }

        private String value() {
            int value = working.channel(channel);
            return value == 0
                ? StatCollector.translateToLocalFormatted(ProjectorGui.LANG + "channel_default", working.master)
                : Integer.toString(value);
        }

        private void change(int step) {
            load();
            int current = working.channel(channel);
            if (values.size() == 1) {
                working.setChannel(channel, clamp(current + step, 0, ProjectorChannels.max(channel)));
                return;
            }
            int index = 0;
            while (index < values.size() && values.getInt(index) < current) index++;
            if (step > 0 && index < values.size() && values.getInt(index) == current) index++;
            else if (step < 0) index--;
            working.setChannel(channel, values.getInt(clamp(index, 0, values.size() - 1)));
        }

        private ItemStack icon() {
            load();
            int value = working.channel(channel);
            return tiers.get(value == 0 ? working.master : value);
        }
    }

    private void refresh() {
        Option active = options.get(selected);
        icon = active.icon.get();
        name = icon == null ? active.name : ProjectorChannels.name(icon);
    }

    void scroll(int step, boolean switchOption) {
        used = true;
        if (switchOption) selected = Math.floorMod(selected + step, options.size());
        else {
            options.get(selected).change.accept(step);
            if (hatches != null && hatches.editable()) rebuildOptions();
        }
        refresh();
    }

    void paint(int target) {
        used = true;
        int id = hatches == null ? 0 : hatches.held();
        HatchSlot slot = shown.slotAt(target);
        if (id <= 0 || slot == null || !slot.offers(id)) {
            ProjectorInput.hint(ProjectorClient.LANG + "quick.incompatible");
            return;
        }
        if (working.setHatch(shown.positionOf(target), id)) {
            ProjectorInput.show(
                StatCollector.translateToLocalFormatted(
                    ProjectorClient.LANG + "quick.applied",
                    ProjectorChannels.name(hatches.hatchIcon(id)),
                    working.settings()
                        .hatches()
                        .size()),
                24);
        } else ProjectorInput.show(
            StatCollector.translateToLocalFormatted(ProjectorGui.LANG + "hatches_full", ProjectorPlan.MAX_HATCHES, 1),
            40);
    }

    boolean valid() {
        return ProjectorClient.quick() && original == ProjectorClient.plan
            && ProjectorClient.activeSlot() == Minecraft.getMinecraft().thePlayer.inventory.currentItem + 1;
    }

    boolean visible() {
        return used || Minecraft.getSystemTime() - pressedAt >= 150;
    }

    void finish() {
        if (!valid()) return;
        if (!used) {
            if (hatches != null) tap.run();
            return;
        }
        if (working.settings()
            .equals(original.settings())) return;
        if (ProjectorClient.send(working)) {
            ProjectorHistory.open(ProjectorClient.activeSlot(), original)
                .recordDesign(working);
            ProjectorDesigns.get()
                .edited(working);
        }
    }

    ItemStack icon() {
        return icon;
    }

    String name() {
        return name;
    }

    int rows() {
        return Math.min(3, options.size());
    }

    private int first() {
        return clamp(selected - 1, 0, options.size() - rows());
    }

    boolean selected(int row) {
        return first() + row == selected;
    }

    String title(int row) {
        return options.get(first() + row).name;
    }

    String value(int row) {
        return options.get(first() + row).value.get();
    }
}
