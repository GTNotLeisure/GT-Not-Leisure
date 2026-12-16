package com.science.gtnl.common.machine.tooltip;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.StringJoiner;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.science.gtnl.api.IMultiblockTooltipRules;
import com.science.gtnl.api.IMultiblockTooltipRules.HeatRules;
import com.science.gtnl.api.IMultiblockTooltipRules.TieredPart;
import com.science.gtnl.api.IMultiblockTooltipRules.TooltipStats;
import com.science.gtnl.common.machine.tooltip.InfoSummary.BonusStat;
import com.science.gtnl.common.machine.tooltip.InfoSummary.TierBonus;
import com.science.gtnl.common.machine.tooltip.InfoSummary.TierThreshold;
import com.science.gtnl.common.machine.tooltip.StructureSummary.BlockLine;
import com.science.gtnl.common.machine.tooltip.StructureSummary.ControllerPosition;
import com.science.gtnl.common.machine.tooltip.StructureSummary.HatchLine;
import com.science.gtnl.common.machine.tooltip.StructureSummary.MaterialTier;
import com.science.gtnl.common.machine.tooltip.StructureSummary.Section;
import com.science.gtnl.common.machine.tooltip.StructureSummary.Size;
import com.science.gtnl.utils.recipes.GTNLOverclockCalculator;

import gregtech.api.enums.GTValues;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.structure.IStructureChannels;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.tooltip.TooltipHelper;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class GTNLMultiblockTooltipBuilder extends MultiblockTooltipBuilder {

    private static final String NAME_SEPARATOR = MultiblockTooltipReader.NAME_SEPARATOR;
    private static final int MAX_ALTERNATIVE_CHARS = 72;
    private static final String PARALLEL_KEY = "GT5U.MBTT.Parallel.Base";
    private static final String SPEED_KEY = "GT5U.MBTT.Speed.Base";
    private static final String EU_KEY = "GT5U.MBTT.EuDiscount.Base";
    private static final String STEAM_KEY = "GT5U.MBTT.SteamDiscount.Base";
    private static final String WITH_BONUS_KEY = "gtnl.structure.tooltip.stat_with_bonus";
    private static final String BONUS_KEY = "gtnl.structure.tooltip.per_tier";
    private static final String INCREASE_KEY = "gtnl.structure.tooltip.change.increase";
    private static final String DECREASE_KEY = "gtnl.structure.tooltip.change.decrease";
    private static final String DURATION_BONUS_KEY = "gtnl.structure.tooltip.per_tier.duration";
    private static final String COMPOUND_KEY = "gtnl.structure.tooltip.change.compound";
    private static final String SWITCH_BONUS_KEY = "gtnl.structure.tooltip.switch_bonus";
    private static final String LIST_JOIN_KEY = "gtnl.structure.tooltip.join.list";
    private static final String LAST_JOIN_KEY = "gtnl.structure.tooltip.join.last";
    private static final String PART_TIER_KEY = "gtnl.structure.tooltip.part.tier";
    private static final String EFFECT_KEY = "gtnl.structure.tooltip.effect.";
    // GT 5.09.54.265 has no hatch or mechanic tooltip colors yet; these match newer GT versions.
    public static final EnumChatFormatting HATCH_COLOR = EnumChatFormatting.GREEN;
    public static final EnumChatFormatting MECHANIC_COLOR = EnumChatFormatting.LIGHT_PURPLE;

    private static final String VOLTAGE_HEAT_KEY = "gtnl.structure.tooltip.voltage_heat";
    private static final String FREE_PERFECT_OC_KEY = "gtnl.structure.tooltip.free_perfect_overclocks";
    private static final String HEAT_DISCOUNT_KEY = "gtnl.structure.tooltip.heat_discount";
    private static final String HEAT_OVERCLOCK_KEY = "gtnl.structure.tooltip.heat_overclock";
    private static final String PERFECT_OC_FROM_KEY = "gtnl.structure.tooltip.perfect_oc_from";
    private static final String TIER_FROM_KEY = "gtnl.structure.tooltip.tier_from.";
    private static final String CASING_LEVEL_FROM_KEY = TIER_FROM_KEY + "casing_level";
    private static final String HEAT_UNIT = "K";

    private final List<List<String>> pendingGroups = new ObjectArrayList<>();
    private StructureSummary structure;

    public <T extends MTEEnhancedMultiBlockBase<T>> GTNLMultiblockTooltipBuilder addAutoTooltip(T machine) {
        return addAutoTooltip(machine, MultiblockTooltipReader.keyPrefixOf(machine));
    }

    public <T extends MTEEnhancedMultiBlockBase<T>> GTNLMultiblockTooltipBuilder addAutoTooltip(T machine,
        String keyPrefix) {
        StructureReadResult result = MultiblockTooltipReader.readStructureResult(machine);
        List<String> problems = new ObjectArrayList<>(result.problems());
        addAutoTooltip(
            MultiblockTooltipReader.readInfo(machine, keyPrefix, result.summary(), problems),
            result.summary());
        if (!problems.isEmpty()) {
            addStructureInfo(StatCollector.translateToLocal("gtnl.structure.tooltip.incomplete"));
        }
        return this;
    }

    public GTNLMultiblockTooltipBuilder addAutoTooltip(InfoSummary info, StructureSummary structure) {
        this.structure = structure;
        addAutoInfo(info);
        addAutoStructure(structure);
        return this;
    }

    private void addAutoInfo(InfoSummary info) {
        if (info == null) return;
        if (info.machineType() != null) addMachineType(info.machineType());
        TooltipStats stats = info.stats();
        if (stats != null) addStatLines(stats, info.tierBonuses());
        for (String line : info.lines()) addInfo(line);
        for (String line : info.features()) addInfo(line);
        if (info.heat() != null) addHeatLines(info.heat(), stats != null && stats.perfectOverclock());
        if (stats != null) addRecipeRuleLines(stats, info.perfectOverclockFrom(), info.tierSkips());
        addPollutionAmount(info.pollution());
        if (info.supportAny()) addSupportAny();
        else if (info.supportMultiAmp()) addSupportMultiAmp();
        pendingGroups.addAll(info.groups());
    }

    @Override
    public MultiblockTooltipBuilder toolTipFinisher(EnumChatFormatting separatorColor, int separatorLength) {
        for (List<String> group : pendingGroups) {
            addSeparator();
            for (String line : group) addInfo(line);
        }
        pendingGroups.clear();
        return super.toolTipFinisher(separatorColor, separatorLength);
    }

    public static String hatchName(String langKey) {
        return TooltipHelper.coloredText(StatCollector.translateToLocal(langKey), HATCH_COLOR);
    }

    public static String mechanicName(String langKey) {
        return TooltipHelper.coloredText(StatCollector.translateToLocal(langKey), MECHANIC_COLOR);
    }

    public static String joinPhrases(List<String> phrases) {
        if (phrases.isEmpty()) return "";
        String joined = phrases.get(0);
        for (int i = 1; i < phrases.size() - 1; i++) {
            joined = StatCollector.translateToLocalFormatted(LIST_JOIN_KEY, joined, phrases.get(i));
        }
        if (phrases.size() == 1) return joined;
        return StatCollector.translateToLocalFormatted(LAST_JOIN_KEY, joined, phrases.get(phrases.size() - 1));
    }

    private void addAutoStructure(StructureSummary summary) {
        if (summary == null) return;
        boolean structureTiers = summary.sections()
            .size() > 1;

        if (!summary.hasIndependentTiers()) {
            addSize(summary.firstTier(), summary.allTiers(), summary.hollow());
            addControllerLine(summary.controller());
            for (HatchLine line : summary.hatchLines()) addHatchLine(line);
        }
        for (int tier = 0; tier < summary.sections()
            .size(); tier++) {
            if (structureTiers) {
                addStructureInfo("");
                addStructureInfo(
                    summary.layered() ? layerHeader(tier)
                        : structureTierHeader(tier + 1, !summary.hasIndependentTiers()));
            }
            Section section = summary.sections()
                .get(tier);
            if (section.details() != null) {
                var details = section.details();
                addSize(details.size(), details.size(), details.hollow());
                addControllerLine(details.controller());
                for (HatchLine line : details.hatchLines()) addHatchLine(line);
            }
            addSection(section, !structureTiers);
        }
        addChannelLines(summary, structureTiers);
    }

    private void addStatLines(TooltipStats stats, List<TierBonus> bonuses) {
        addStatLine(statText(PARALLEL_KEY, TooltipHelper.parallelText(stats.parallels())), bonuses, BonusStat.PARALLEL);
        if (!Double.isNaN(stats.speed())) {
            addStatLine(
                statText(SPEED_KEY, TooltipHelper.speedText((float) stats.speed())),
                bonuses,
                BonusStat.SPEED,
                BonusStat.DURATION);
        }
        if (!Double.isNaN(stats.energyUsage())) addStatLine(energyText(stats), bonuses, BonusStat.ENERGY);
    }

    private void addHeatLines(HeatRules heat, boolean alwaysPerfectOverclock) {
        if (heat.heatPerVoltageTier() > 0) {
            addInfo(
                StatCollector.translateToLocalFormatted(
                    VOLTAGE_HEAT_KEY,
                    heat.heatPerVoltageTier() + HEAT_UNIT,
                    EnumChatFormatting.AQUA + GTValues.VN[heat.voltageHeatFrom()] + EnumChatFormatting.GRAY));
        }
        if (heat.freePerfectOverclocks() > 0 && !alwaysPerfectOverclock) {
            addInfo(
                StatCollector.translateToLocalFormatted(
                    FREE_PERFECT_OC_KEY,
                    EnumChatFormatting.WHITE + String.valueOf(heat.freePerfectOverclocks()) + EnumChatFormatting.GRAY));
        }
        if (!heat.usesRecipeHeat()) return;
        if (heat.discount()) {
            addInfo(
                StatCollector.translateToLocalFormatted(
                    HEAT_DISCOUNT_KEY,
                    GTNLOverclockCalculator.HEAT_DISCOUNT_THRESHOLD + HEAT_UNIT,
                    TooltipHelper.percentageFormat.format(1 - heat.discountFactor())));
        }
        if (heat.overclock() && !alwaysPerfectOverclock) {
            addInfo(
                StatCollector.translateToLocalFormatted(
                    HEAT_OVERCLOCK_KEY,
                    GTNLOverclockCalculator.HEAT_OVERCLOCK_THRESHOLD + HEAT_UNIT));
        }
    }

    private void addRecipeRuleLines(TooltipStats stats, List<TierThreshold> perfectFrom, OptionalInt tierSkips) {
        if (stats.perfectOverclock()) addPerfectOCInfo();
        for (TierThreshold threshold : perfectFrom) {
            addInfo(StatCollector.translateToLocalFormatted(PERFECT_OC_FROM_KEY, thresholdText(threshold)));
        }
        if (!tierSkips.isPresent()) return;
        int skips = tierSkips.getAsInt();
        if (skips == IMultiblockTooltipRules.UNLIMITED_TIER_SKIPS) addUnlimitedTierSkips();
        else if (skips == IMultiblockTooltipRules.NO_TIER_SKIP) addNoTierSkips();
        else addMaxTierSkips(skips);
    }

    private static String thresholdText(TierThreshold threshold) {
        if (threshold.tierName() == null) {
            return StatCollector.translateToLocalFormatted(
                CASING_LEVEL_FROM_KEY,
                EnumChatFormatting.WHITE + String.valueOf(threshold.tier()) + EnumChatFormatting.GRAY);
        }
        String partKey = TIER_FROM_KEY + threshold.part()
            .name()
            .toLowerCase(Locale.ROOT);
        return StatCollector.translateToLocalFormatted(partKey, threshold.tierName());
    }

    private static String energyText(TooltipStats stats) {
        float usage = (float) stats.energyUsage();
        if (stats.steam())
            return statText(STEAM_KEY, TooltipHelper.effText(TooltipHelper.percentageFormat.format(usage)));
        return statText(EU_KEY, TooltipHelper.effText(usage));
    }

    private static String statText(String key, String value) {
        return String.format(StatCollector.translateToLocal(key), value);
    }

    private void addStatLine(String line, List<TierBonus> bonuses, BonusStat... stats) {
        List<BonusStat> shown = Arrays.asList(stats);
        Map<TierBonus, List<TieredPart>> partsBySameBonus = new Object2ObjectLinkedOpenHashMap<>();
        for (TierBonus bonus : bonuses) {
            if (!shown.contains(bonus.stat())) continue;
            partsBySameBonus
                .computeIfAbsent(sameBonusAs(partsBySameBonus.keySet(), bonus), ignored -> new ObjectArrayList<>())
                .add(bonus.part());
        }
        String casingName = structure == null ? null : structure.casingName();
        for (Map.Entry<TierBonus, List<TieredPart>> entry : partsBySameBonus.entrySet()) {
            line = StatCollector.translateToLocalFormatted(
                WITH_BONUS_KEY,
                line,
                bonusText(entry.getKey(), entry.getValue(), casingName));
        }
        addInfo(line);
    }

    private static TierBonus sameBonusAs(Collection<TierBonus> shown, TierBonus bonus) {
        for (TierBonus other : shown) {
            if (other.perTier() && bonus.perTier()
                && other.stat() == bonus.stat()
                && other.multiplicative() == bonus.multiplicative()
                && changeText(other).equals(changeText(bonus))) return other;
        }
        return bonus;
    }

    public static String partTierText(TieredPart... parts) {
        return partTierText(Arrays.asList(parts));
    }

    public static String partTierText(List<TieredPart> parts) {
        return partTierText(parts, null);
    }

    public static String partTierText(List<TieredPart> parts, String casingName) {
        List<String> names = new ObjectArrayList<>();
        for (TieredPart part : parts) names.add(partName(part, casingName));
        return StatCollector.translateToLocalFormatted(PART_TIER_KEY, joinPhrases(names));
    }

    public static String partName(TieredPart part, String casingName) {
        boolean namedCasing = part == TieredPart.CASING && casingName != null;
        return TooltipHelper.tierText(namedCasing ? casingName : StatCollector.translateToLocal(part.langKey));
    }

    public static String perTierText(TieredPart part, List<String> effects) {
        return StatCollector.translateToLocalFormatted(BONUS_KEY, partTierText(part), joinEffects(effects));
    }

    public static String joinEffects(List<String> effects) {
        String joined = effects.get(0);
        for (int i = 1; i < effects.size(); i++) {
            joined = StatCollector.translateToLocalFormatted(WITH_BONUS_KEY, joined, effects.get(i));
        }
        return joined;
    }

    public static String effectText(TierBonus bonus) {
        String text = effectText(bonus.stat(), changeText(bonus));
        return bonus.multiplicative() ? StatCollector.translateToLocalFormatted(COMPOUND_KEY, text) : text;
    }

    public static String effectText(BonusStat stat, double change) {
        return effectText(stat, changeText(stat, change, false));
    }

    private static String effectText(BonusStat stat, String change) {
        return StatCollector.translateToLocalFormatted(
            EFFECT_KEY + stat.name()
                .toLowerCase(Locale.ROOT),
            change);
    }

    private static String bonusText(TierBonus bonus, List<TieredPart> parts, String casingName) {
        String part = partTierText(parts, casingName);
        if (!bonus.perTier()) return StatCollector.translateToLocalFormatted(SWITCH_BONUS_KEY, part, changeText(bonus));
        String key = bonus.stat() == BonusStat.DURATION ? DURATION_BONUS_KEY : BONUS_KEY;
        String text = StatCollector.translateToLocalFormatted(key, part, changeText(bonus));
        return bonus.multiplicative() ? StatCollector.translateToLocalFormatted(COMPOUND_KEY, text) : text;
    }

    private static String changeText(TierBonus bonus) {
        double change = bonus.multiplicative() ? bonus.value() - 1 : bonus.value();
        return changeText(bonus.stat(), change, bonus.multiplicative());
    }

    private static String changeText(BonusStat stat, double change, boolean multiplicative) {
        String amount = stat == BonusStat.PARALLEL && !multiplicative ? Long.toString(Math.round(Math.abs(change)))
            : TooltipHelper.percentageFormat.format(Math.abs(change));
        return StatCollector.translateToLocalFormatted(
            change < 0 ? DECREASE_KEY : INCREASE_KEY,
            TooltipHelper.coloredText(amount, colorOf(stat)));
    }

    private static EnumChatFormatting colorOf(BonusStat stat) {
        return switch (stat) {
            case PARALLEL -> TooltipHelper.PARALLEL_COLOR;
            case SPEED, DURATION -> TooltipHelper.SPEED_COLOR;
            case ENERGY -> TooltipHelper.EFF_COLOR;
        };
    }

    private void addSize(Size first, Size all, boolean hollow) {
        if (first.equals(all)) {
            beginStructureBlock(first.width(), first.height(), first.length(), hollow);
            return;
        }
        beginVariableStructureBlock(
            first.width(),
            all.width(),
            first.height(),
            all.height(),
            first.length(),
            all.length(),
            hollow);
    }

    private void addControllerLine(ControllerPosition controller) {
        String key = controller.frontCenter() ? "gtnl.structure.tooltip.controller.front_center"
            : "gtnl.structure.tooltip.controller.layer";
        addController(StatCollector.translateToLocalFormatted(key, controller.layer()));
    }

    private void addHatchLine(HatchLine line) {
        String name = String.join(NAME_SEPARATOR, line.names());
        String location = String.join(NAME_SEPARATOR, line.locations());
        List<Integer> hints = line.dots();
        int[] dots = IntArrays.EMPTY_ARRAY;
        if (!hints.isEmpty()) {
            dots = new int[hints.size()];
            StringJoiner numbers = new StringJoiner(", ");
            for (int i = 0; i < dots.length; i++) {
                dots[i] = hints.get(i);
                numbers.add(Integer.toString(dots[i]));
            }
            location += StatCollector.translateToLocalFormatted("GT5U.MBTT.HatchHint", numbers.toString());
        }
        int end = alternativeLineEnd(location);
        String first = location.substring(0, end);
        if (line.count() == null) addOtherStructurePart(name, first, dots);
        else addMiscHatch(line.count(), name, first, dots);
        addRemainingAlternatives(location, end, EnumChatFormatting.GRAY);
    }

    private void addBlockLine(BlockLine block) {
        String name = block.name();
        int end = alternativeLineEnd(name);
        addCasing(block.count(), name.substring(0, end), block.tiered());
        addRemainingAlternatives(name, end, EnumChatFormatting.WHITE);
    }

    private static int alternativeLineEnd(String names) {
        if (names.length() <= MAX_ALTERNATIVE_CHARS) return names.length();
        int end = names.lastIndexOf(NAME_SEPARATOR, MAX_ALTERNATIVE_CHARS);
        if (end < 0) end = names.indexOf(NAME_SEPARATOR);
        return end < 0 ? names.length() : end;
    }

    private void addRemainingAlternatives(String names, int end, EnumChatFormatting color) {
        while (end < names.length()) {
            names = names.substring(end + NAME_SEPARATOR.length());
            end = alternativeLineEnd(names);
            addStructureInfo("   " + color + NAME_SEPARATOR + names.substring(0, end));
        }
    }

    private void addSection(Section section, boolean leadingBlank) {
        if (leadingBlank && !section.blocks()
            .isEmpty()) addStructureInfo("");
        for (BlockLine block : section.blocks()) addBlockLine(block);
        for (MaterialTier tier : section.materialTiers()) {
            addStructureInfo("");
            addStructureInfo(tier.header());
            for (BlockLine block : tier.blocks()) addBlockLine(block);
        }
        for (String requirement : section.casingRequirements()) addStructureInfo(requirement);
    }

    private void addChannelLines(StructureSummary summary, boolean structureTiers) {
        if (!structureTiers && summary.channels()
            .isEmpty()) return;
        addStructureInfo("");
        if (structureTiers) addMasterChannel(StatCollector.translateToLocal(masterChannelKey(summary)));
        for (IStructureChannels channel : summary.channels()) addSubChannelUsage(channel);
    }

    private static String masterChannelKey(StructureSummary summary) {
        if (!summary.layered()) return "gtnl.structure.tooltip.channel.structure_tier";
        Size first = summary.firstTier();
        Size all = summary.allTiers();
        return first.height() != all.height() ? "channels.gregtech.master.height" : "channels.gregtech.master.length";
    }

    private static String structureTierHeader(int tier, boolean additive) {
        String key = tier == 1 || !additive ? "gtnl.structure.tooltip.tier" : "gtnl.structure.tooltip.tier.extra";
        return StatCollector.translateToLocalFormatted(key, tier);
    }

    private static String layerHeader(int section) {
        return StatCollector.translateToLocal(section == 0 ? "GT5U.MBTT.Structure.Base" : "GT5U.MBTT.Structure.Layer");
    }
}
