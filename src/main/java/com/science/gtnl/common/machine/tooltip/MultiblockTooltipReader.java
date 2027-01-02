package com.science.gtnl.common.machine.tooltip;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.BlocksToPlace;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.ScienceNotLeisure;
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
import com.science.gtnl.common.machine.tooltip.StructureSummary.TierDetails;
import com.science.gtnl.common.machine.tooltip.StructureTooltipHooks.CheckRecord;
import com.science.gtnl.common.machine.tooltip.StructureTooltipHooks.HatchRule;
import com.science.gtnl.common.machine.tooltip.StructureTooltipHooks.PieceCall;
import com.science.gtnl.utils.enums.GTNLStructureChannels;

import gregtech.api.enums.HatchElement;
import gregtech.api.enums.HeatingCoilLevel;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.structure.IStructureChannels;
import gregtech.api.util.tooltip.TooltipHelper;
import gregtech.common.misc.GTStructureChannels;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class MultiblockTooltipReader {

    private static final int MAX_STRUCTURE_TIERS = 5;
    private static final int MAX_PROJECTOR_STACK = 64;
    private static final int MIN_LAYERED_SIZES = 3;
    private static final int MAX_INFO_LINES = 64;
    private static final Pattern FORMAT_PLACEHOLDER = Pattern.compile("%(\\d+\\$)?[sd]");
    private static final int TIER_PROBES = 2;
    private static final int BONUS_PROBE_TIERS = 4;
    private static final double BONUS_TOLERANCE = 1e-6;
    private static final int FIRST_VOLTAGE_PROBE_TIER = 1;
    private static final int LOWEST_PROBE_TIER = 0;
    private static final int FIRST_GLASS_PROBE_TIER = 3;
    public static final int FIRST_PARALLEL_CONTROLLER_PROBE_TIER = 2;
    private static final int MAX_JOINED_TIER_NAMES = 2;
    public static final String NAME_SEPARATOR = " / ";
    private static final String GTNL_KEY_PREFIX = "gtnl.";
    private static final String MACHINE_KEY_PREFIX = "gtnl.machine.";
    private static final String NAME_KEY_SUFFIX = ".name";
    private static final String RECIPE_TYPE_SUFFIX = ".recipe_type";
    private static final Pattern ACRONYM_END = Pattern.compile("([A-Z]+)([A-Z][a-z])");
    private static final Pattern LOWER_TO_UPPER = Pattern.compile("([a-z0-9])([A-Z])");
    private static final Map<String, IStructureChannels> KNOWN_CHANNELS = knownChannels();
    private static final Set<String> NOT_CASING_CHANNELS = new ObjectOpenHashSet<>(
        Arrays.asList(
            GTStructureChannels.BOROGLASS.get(),
            GTStructureChannels.HEATING_COIL.get(),
            GTNLStructureChannels.STRUCTURE_RENDER.get()));
    private static final int MAX_MACHINE_MODES = 16;
    private static final String[] HATCH_KEY_PREFIXES = { "GT5U.MBTT.", "gt.blockmachines.", "hatch_type_",
        "gtnl.structure.hatch.", "gtnl.hatch." };
    private static final HatchElement[] HATCH_ORDER = { HatchElement.Energy, HatchElement.ExoticEnergy,
        HatchElement.MultiAmpEnergy, HatchElement.Dynamo, HatchElement.ExoticDynamo, HatchElement.Maintenance,
        HatchElement.Muffler, HatchElement.InputBus, HatchElement.InputHatch, HatchElement.OutputBus,
        HatchElement.OutputHatch };

    private static Map<String, IStructureChannels> knownChannels() {
        Map<String, IStructureChannels> channels = new Object2ObjectOpenHashMap<>();
        channels.put(GTStructureChannels.TIER_CASING.get(), GTStructureChannels.TIER_CASING);
        for (IStructureChannels channel : GTStructureChannels.values()) channels.putIfAbsent(channel.get(), channel);
        for (IStructureChannels channel : GTNLStructureChannels.values()) channels.putIfAbsent(channel.get(), channel);
        return channels;
    }

    public static <T extends MTEEnhancedMultiBlockBase<T>> StructureSummary readStructure(T machine) {
        return readStructureResult(machine).summary();
    }

    public static <T extends MTEEnhancedMultiBlockBase<T>> StructureReadResult readStructureResult(T machine) {
        List<String> problems = new ObjectArrayList<>();
        StructureSummary summary = null;
        try {
            summary = TooltipProbeFactory.withProbe(machine, controller -> readPrototype(controller, problems));
        } catch (RuntimeException e) {
            problems.add("Structure of " + nameOf(machine) + ": " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the structure of {} for its tooltip: {}", nameOf(machine), e.toString());
        }
        return new StructureReadResult(summary, problems);
    }

    /** Retained for callers that used the old prototype reader; the callback now receives an isolated instance. */
    public static <T extends MTEEnhancedMultiBlockBase<T>, R> R withPrototype(T machine, Function<T, R> read) {
        return TooltipProbeFactory.withProbe(machine, read);
    }

    public static String keyPrefixOf(MTEEnhancedMultiBlockBase<?> machine) {
        if (machine instanceof IMultiblockTooltipRules rules) {
            String prefix = rules.getTooltipKeyPrefix();
            if (prefix != null) return prefix;
        }
        String nameKey = machine.getLocalNameKey();
        if (nameKey.startsWith(GTNL_KEY_PREFIX) && nameKey.endsWith(NAME_KEY_SUFFIX)) {
            return nameKey.substring(0, nameKey.length() - NAME_KEY_SUFFIX.length());
        }
        String fromClass = MACHINE_KEY_PREFIX + snakeCase(
            machine.getClass()
                .getSimpleName());
        boolean known = StatCollector.canTranslate(fromClass + NAME_KEY_SUFFIX)
            || StatCollector.canTranslate(fromClass + RECIPE_TYPE_SUFFIX);
        return known ? fromClass : null;
    }

    private static String snakeCase(String name) {
        String split = LOWER_TO_UPPER.matcher(
            ACRONYM_END.matcher(name)
                .replaceAll("$1_$2"))
            .replaceAll("$1_$2");
        return split.toLowerCase(Locale.ROOT);
    }

    public static <T extends MTEEnhancedMultiBlockBase<T>> InfoSummary readInfo(T machine, String keyPrefix,
        StructureSummary structure) {
        return readInfo(machine, keyPrefix, structure, new ObjectArrayList<>());
    }

    public static <T extends MTEEnhancedMultiBlockBase<T>> InfoSummary readInfo(T machine, String keyPrefix,
        StructureSummary structure, List<String> problems) {
        try {
            return TooltipProbeFactory.withProbe(
                machine,
                controller -> readPrototypeInfo(machine, controller, keyPrefix, structure, problems));
        } catch (RuntimeException e) {
            problems.add("Tooltip information: " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the information of {} for its tooltip: {}", nameOf(machine), e.toString());
            return new InfoSummary(
                keyPrefix == null ? null : translatedOrNull(keyPrefix + RECIPE_TYPE_SUFFIX),
                null,
                List.of(),
                keyPrefix == null ? List.of() : ownLines(keyPrefix, Collections.emptyMap(), problems),
                List.of(),
                null,
                List.of(),
                OptionalInt.empty(),
                0,
                List.of(),
                false,
                false);
        }
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> InfoSummary readPrototypeInfo(T machine, T controller,
        String keyPrefix, StructureSummary structure, List<String> problems) {
        IMultiblockTooltipRules rules = controller instanceof IMultiblockTooltipRules machineRules ? machineRules
            : null;
        if (rules != null) rules.setTooltipCasingName(structure == null ? null : structure.casingName());
        TooltipStats stats = null;
        List<TierBonus> bonuses = Collections.emptyList();
        List<TierThreshold> perfectFrom = Collections.emptyList();
        OptionalInt tierSkips = OptionalInt.empty();
        try {
            if (rules != null) stats = rules.getTooltipStats();
            if (stats != null && structure != null) {
                List<TieredPart> parts = probedParts(structure.channels());
                bonuses = tierBonuses(rules, parts, stats);
                perfectFrom = perfectOverclockThresholds(rules, parts, stats, structure.casingTierNames());
            }
            if (stats != null) tierSkips = rules.getTooltipTierSkips();
        } catch (RuntimeException e) {
            problems.add("Tooltip numbers: " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the numbers of {} for its tooltip: {}", nameOf(machine), e.toString());
        }
        String machineType = rules == null ? null : rules.getTooltipMachineType();
        if (machineType == null && keyPrefix != null) machineType = translatedOrNull(keyPrefix + RECIPE_TYPE_SUFFIX);
        if (machineType == null) machineType = recipeMapNames(machine, controller, problems);
        List<String> lines = keyPrefix == null ? new ObjectArrayList<>()
            : ownLines(keyPrefix, tooltipVars(machine, rules, stats, problems), problems);
        List<String> hatchKeys = structure == null ? Collections.emptyList() : structure.hatchKeys();
        List<String> features = rules == null ? new ObjectArrayList<>() : featureLines(machine, rules, problems);
        HeatRules heat = rules == null || stats == null ? null : heatRules(machine, rules, problems);
        List<List<String>> groups = rules == null ? new ObjectArrayList<>()
            : lineGroups(machine, rules, hatchKeys, problems);
        boolean supportAny = hatchKeys.contains(HatchElement.ExoticEnergy.getDescriptionLangKey());
        boolean supportMultiAmp = !supportAny
            && hatchKeys.contains(HatchElement.MultiAmpEnergy.getDescriptionLangKey());
        return new InfoSummary(
            machineType,
            stats,
            bonuses,
            lines,
            features,
            heat,
            perfectFrom,
            tierSkips,
            pollutionOf(controller, problems),
            groups,
            supportAny,
            supportMultiAmp);
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> HeatRules heatRules(T machine,
        IMultiblockTooltipRules rules, List<String> problems) {
        try {
            return rules.getTooltipHeatRules();
        } catch (RuntimeException e) {
            problems.add("Tooltip heat rules: " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the heat rules of {} for its tooltip: {}", nameOf(machine), e.toString());
            return null;
        }
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> String recipeMapNames(T machine, T controller,
        List<String> problems) {
        Set<String> names = new ObjectLinkedOpenHashSet<>();
        int original = controller.machineMode;
        try {
            for (int mode : machineModes(controller)) {
                controller.machineMode = mode;
                for (RecipeMap<?> map : controller.getAvailableRecipeMaps()) {
                    names.add(StatCollector.translateToLocal(map.unlocalizedName));
                }
            }
        } catch (RuntimeException e) {
            problems.add("Tooltip recipe maps: " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the recipe maps of {} for its tooltip: {}", nameOf(machine), e.toString());
        } finally {
            controller.machineMode = original;
        }
        return names.isEmpty() ? null : String.join(NAME_SEPARATOR, names);
    }

    public static List<Integer> machineModes(MTEEnhancedMultiBlockBase<?> controller) {
        if (!controller.supportsMachineModeSwitch()) return Collections.singletonList(controller.machineMode);
        int original = controller.machineMode;
        List<Integer> modes = new IntArrayList();
        try {
            for (int mode = 0; modes.size() < MAX_MACHINE_MODES
                && !modes.contains(mode); mode = controller.nextMachineMode()) {
                modes.add(mode);
                controller.machineMode = mode;
            }
        } finally {
            controller.machineMode = original;
        }
        return modes;
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> List<String> featureLines(T machine,
        IMultiblockTooltipRules rules, List<String> problems) {
        try {
            return new ObjectArrayList<>(rules.getTooltipFeatureLines());
        } catch (RuntimeException e) {
            problems.add("Tooltip feature lines: " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the feature lines of {} for its tooltip: {}", nameOf(machine), e.toString());
            return new ObjectArrayList<>();
        }
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> List<List<String>> lineGroups(T machine,
        IMultiblockTooltipRules rules, List<String> hatchKeys, List<String> problems) {
        List<List<String>> groups = new ObjectArrayList<>();
        try {
            List<String> hatchLines = new ObjectArrayList<>();
            for (String hatchKey : hatchKeys) hatchLines.addAll(rules.getTooltipHatchLines(hatchKey));
            if (!hatchLines.isEmpty()) groups.add(hatchLines);
            List<String> upgradeLines = rules.getTooltipUpgradeLines();
            if (!upgradeLines.isEmpty()) groups.add(upgradeLines);
        } catch (RuntimeException e) {
            problems.add("Tooltip hatch and upgrade lines: " + e);
            ScienceNotLeisure.LOG.warn(
                "Cannot read the hatch and upgrade lines of {} for its tooltip: {}",
                nameOf(machine),
                e.toString());
        }
        return groups;
    }

    private static List<String> ownLines(String keyPrefix, Map<String, Object> vars, List<String> problems) {
        List<String> lines = markdownLines(keyPrefix, vars, problems);
        if (lines != null) return lines;
        lines = numberedLines(keyPrefix + ".tooltip");
        if (lines.isEmpty()) lines = numberedLines(keyPrefix + ".info");
        if (lines.isEmpty()) addPlainLine(lines, keyPrefix + ".info");
        return lines;
    }

    private static List<String> markdownLines(String keyPrefix, Map<String, Object> vars, List<String> problems) {
        String name = keyPrefix.substring(keyPrefix.lastIndexOf('.') + 1)
            .replace('_', '-');
        try {
            return MachineTooltip.lines(name, vars);
        } catch (RuntimeException e) {
            if (!(e.getCause() instanceof IOException)) {
                problems.add("Tooltip markdown: " + e);
                ScienceNotLeisure.LOG.warn("Cannot parse the markdown tooltip {}: {}", name, e.toString());
            }
            return null;
        }
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> Map<String, Object> tooltipVars(T machine,
        IMultiblockTooltipRules rules, TooltipStats stats, List<String> problems) {
        Map<String, Object> vars = new Object2ObjectOpenHashMap<>();
        if (stats != null) {
            vars.put("parallels", String.valueOf(stats.parallels()));
            vars.put("speed", TooltipHelper.percentageFormat.format(stats.speed()));
            vars.put("energy_usage", TooltipHelper.percentageFormat.format(stats.energyUsage()));
        }
        try {
            if (rules != null) vars.putAll(rules.getTooltipVars());
        } catch (RuntimeException e) {
            problems.add("Tooltip variables: " + e);
            ScienceNotLeisure.LOG.warn("Cannot read the tooltip values of {}: {}", nameOf(machine), e.toString());
        }
        return vars;
    }

    private static List<String> numberedLines(String prefix) {
        List<String> lines = new ObjectArrayList<>();
        for (int index = 0; index < MAX_INFO_LINES; index++) addPlainLine(lines, prefix + "." + index);
        return lines;
    }

    private static void addPlainLine(List<String> lines, String key) {
        if (!StatCollector.canTranslate(key)) return;
        String line = StatCollector.translateToLocal(key);
        if (!FORMAT_PLACEHOLDER.matcher(line)
            .find()) lines.add(line);
    }

    private static int pollutionOf(MTEEnhancedMultiBlockBase<?> machine, List<String> problems) {
        try {
            return machine.getPollutionPerSecond(null);
        } catch (RuntimeException e) {
            problems.add("Tooltip pollution: " + e);
            ScienceNotLeisure.LOG
                .warn("Cannot read the pollution of {} for its tooltip: {}", nameOf(machine), e.toString());
            return 0;
        }
    }

    public static boolean runsRecipes(MTEEnhancedMultiBlockBase<?> machine, Supplier<ProcessingLogic> logic) {
        try {
            return logic.get() != null;
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG
                .debug("Cannot build the processing logic of {} for its tooltip: {}", nameOf(machine), e.toString());
            return true;
        }
    }

    private static List<TieredPart> probedParts(List<IStructureChannels> channels) {
        List<TieredPart> parts = new ObjectArrayList<>();
        parts.add(TieredPart.VOLTAGE);
        if (channels.contains(GTStructureChannels.HEATING_COIL)) parts.add(TieredPart.COIL);
        if (channels.contains(GTStructureChannels.BOROGLASS)) parts.add(TieredPart.GLASS);
        parts.add(TieredPart.CASING);
        return parts;
    }

    private static List<TierBonus> tierBonuses(IMultiblockTooltipRules rules, List<TieredPart> parts,
        TooltipStats base) {
        List<TierBonus> bonuses = new ObjectArrayList<>();
        for (TieredPart part : parts) addTierBonuses(bonuses, rules, part);
        addSwitchBonuses(bonuses, rules, TieredPart.HIGH_PRESSURE, base);
        return bonuses;
    }

    private static List<TierThreshold> perfectOverclockThresholds(IMultiblockTooltipRules rules, List<TieredPart> parts,
        TooltipStats base, List<String> casingTierNames) {
        if (base.perfectOverclock()) return Collections.emptyList();
        List<TierThreshold> thresholds = new ObjectArrayList<>();
        for (TieredPart part : parts) {
            int firstTier = firstProbeTier(part);
            TooltipStats[] probes = probeTiers(rules, part, part.maxTier + 1 - firstTier);
            if (probes == null) continue;
            int from = -1;
            for (int index = probes.length - 1; index >= 0 && probes[index].perfectOverclock(); index--) from = index;
            if (from < 0) continue;
            int tier = firstTier + from;
            thresholds.add(new TierThreshold(part, tier, tierName(part, tier, casingTierNames)));
        }
        return thresholds;
    }

    private static String tierName(TieredPart part, int tier, List<String> casingTierNames) {
        return switch (part) {
            case VOLTAGE, GLASS, PARALLEL_CONTROLLER -> TooltipHelper.voltageTierText(tier, false);
            case COIL -> HeatingCoilLevel.getDisplayNameFromHeat(
                (int) HeatingCoilLevel.getFromTier((byte) tier)
                    .getHeat(),
                true) + EnumChatFormatting.GRAY;
            case CASING -> tier < casingTierNames.size()
                ? EnumChatFormatting.WHITE + casingTierNames.get(tier) + EnumChatFormatting.GRAY
                : null;
            case HIGH_PRESSURE -> null;
        };
    }

    private static void addSwitchBonuses(List<TierBonus> bonuses, IMultiblockTooltipRules rules, TieredPart part,
        TooltipStats base) {
        TooltipStats switched = rules.getTooltipStatsAtTier(part, 1);
        if (switched == null) return;
        addSwitchBonus(bonuses, part, BonusStat.PARALLEL, switched.parallels() - base.parallels());
        addSwitchBonus(bonuses, part, BonusStat.SPEED, switched.speed() - base.speed());
        addSwitchBonus(bonuses, part, BonusStat.ENERGY, switched.energyUsage() - base.energyUsage());
    }

    private static void addSwitchBonus(List<TierBonus> bonuses, TieredPart part, BonusStat stat, double change) {
        if (Double.isFinite(change) && !isNearly(change, 0))
            bonuses.add(new TierBonus(part, stat, false, change, false));
    }

    public static List<TierBonus> tierBonusesOf(IMultiblockTooltipRules rules, TieredPart part) {
        List<TierBonus> bonuses = new ObjectArrayList<>();
        addTierBonuses(bonuses, rules, part);
        return bonuses;
    }

    private static void addTierBonuses(List<TierBonus> bonuses, IMultiblockTooltipRules rules, TieredPart part) {
        TooltipStats[] probes = probeTiers(rules, part, BONUS_PROBE_TIERS);
        if (probes == null) return;
        addBonus(bonuses, part, BonusStat.PARALLEL, values(probes, TooltipStats::parallels), true);
        Double speedStep = steadyStep(values(probes, TooltipStats::speed), false);
        if (speedStep != null) bonuses.add(new TierBonus(part, BonusStat.SPEED, false, speedStep, true));
        else addBonus(bonuses, part, BonusStat.DURATION, durations(probes), false);
        addBonus(bonuses, part, BonusStat.ENERGY, values(probes, TooltipStats::energyUsage), false);
    }

    public static int firstProbeTier(TieredPart part) {
        return switch (part) {
            case VOLTAGE -> FIRST_VOLTAGE_PROBE_TIER;
            case COIL, CASING, HIGH_PRESSURE -> LOWEST_PROBE_TIER;
            case GLASS -> FIRST_GLASS_PROBE_TIER;
            case PARALLEL_CONTROLLER -> FIRST_PARALLEL_CONTROLLER_PROBE_TIER;
        };
    }

    public static TooltipStats[] probeTiers(IMultiblockTooltipRules rules, TieredPart part, int count) {
        TooltipStats[] probes = new TooltipStats[count];
        int firstTier = firstProbeTier(part);
        for (int index = 0; index < count; index++) {
            probes[index] = rules.getTooltipStatsAtTier(part, firstTier + index);
            if (probes[index] == null) return null;
        }
        return probes;
    }

    public static double[] values(TooltipStats[] probes, ToDoubleFunction<TooltipStats> stat) {
        double[] values = new double[probes.length];
        for (int tier = 0; tier < probes.length; tier++) values[tier] = stat.applyAsDouble(probes[tier]);
        return values;
    }

    public static double[] durations(TooltipStats[] probes) {
        return values(probes, stats -> 1 / stats.speed());
    }

    private static void addBonus(List<TierBonus> bonuses, TieredPart part, BonusStat stat, double[] values,
        boolean whole) {
        Double step = steadyStep(values, whole);
        if (step != null) {
            bonuses.add(new TierBonus(part, stat, false, step, true));
            return;
        }
        Double factor = steadyFactor(values, whole);
        if (factor != null) bonuses.add(new TierBonus(part, stat, true, factor, true));
    }

    private static Double steadyStep(double[] values, boolean whole) {
        if (!allFinite(values)) return null;
        double step = values[1] - values[0];
        if (isNearly(step, 0) || whole && !isWhole(step)) return null;
        for (int tier = 2; tier < values.length; tier++) {
            if (!isNearly(values[tier] - values[tier - 1], step)) return null;
        }
        return step;
    }

    private static Double steadyFactor(double[] values, boolean whole) {
        if (!allFinite(values)) return null;
        for (double value : values) if (isNearly(value, 0)) return null;
        double factor = values[1] / values[0];
        if (isNearly(factor, 1) || whole && !isWhole(factor)) return null;
        for (int tier = 2; tier < values.length; tier++) {
            if (!isNearly(values[tier] / values[tier - 1], factor)) return null;
        }
        return factor;
    }

    public static boolean allFinite(double[] values) {
        for (double value : values) if (!Double.isFinite(value)) return false;
        return true;
    }

    private static boolean isWhole(double value) {
        return isNearly(value, Math.rint(value));
    }

    public static boolean isNearly(double a, double b) {
        return Math.abs(a - b) <= BONUS_TOLERANCE * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    private static String translatedOrNull(String key) {
        return key != null && StatCollector.canTranslate(key) ? StatCollector.translateToLocal(key) : null;
    }

    private static <T extends MTEEnhancedMultiBlockBase<T>> StructureSummary readPrototype(T controller,
        List<String> problems) {
        StructureSummary wrapped = StructureWrapperReader.readIfPresent(controller);
        if (wrapped != null) return wrapped;

        IStructureDefinition<T> definition = controller.getStructureDefinition();
        Set<String> channelNames = new ObjectLinkedOpenHashSet<>();
        List<List<PieceCall>> sizes = TooltipProbeFactory
            .withProbe(controller, layout -> recordSizes(layout, channelNames, problems));
        if (!problems.isEmpty()) return null;
        if (sizes.isEmpty()) {
            problems.add("No structure pieces found for " + nameOf(controller));
            ScienceNotLeisure.LOG.warn("Cannot find the structure pieces of {} for its tooltip", nameOf(controller));
            return null;
        }
        IMultiblockTooltipRules rules = controller instanceof IMultiblockTooltipRules machineRules ? machineRules
            : null;
        int materialTiers = rules == null ? 0 : rules.getStructureTooltipMaterialTiers();
        IStructureElement<T> air = StructureUtility.isAir();
        IStructureElement<T> anyBlock = StructureUtility.notAir();
        Predicate<IStructureElement<T>> solid = element -> element != air && element != anyBlock;
        Map<IStructureElement<T>, Integer> layer = layerCounts(definition, sizes, solid);
        boolean layered = layer != null;
        List<List<PieceCall>> tiers = layered ? sizes.subList(0, 1) : structureTiers(sizes);
        boolean independentTiers = !layered && tiers.size() > 1 && !isAdditive(sizes);
        List<PieceCall> largest = sizes.get(layered || tiers.size() > 1 ? sizes.size() - 1 : 0);
        CheckRecord checks = independentTiers ? null : readChecks(controller, largest, problems);
        List<Layout<T>> layouts = new ObjectArrayList<>();
        Layout<T> full = null;
        for (List<PieceCall> tier : tiers) {
            Layout<T> layout = readLayout(definition, tier, solid, air);
            layouts.add(layout);
            if (tier.equals(largest)) full = layout;
        }
        if (full == null) full = readLayout(definition, largest, solid, air);
        Map<String, HatchGroup> hatches = new Object2ObjectLinkedOpenHashMap<>();
        List<List<BlockGroup>> tierGroups = new ObjectArrayList<>();
        List<List<String>> casingRequirements = new ObjectArrayList<>();
        List<TierDetails> tierDetails = new ObjectArrayList<>();
        Set<String> hatchKeys = new ObjectLinkedOpenHashSet<>();
        Map<IStructureElement<T>, Set<String>> elementChannels = new Object2ObjectLinkedOpenHashMap<>();
        for (int tier = 0; tier < layouts.size() + (layered ? 1 : 0); tier++) {
            Map<IStructureElement<T>, Integer> counts = tier == layouts.size() ? layer : layouts.get(tier).counts;
            for (IStructureElement<T> element : counts.keySet())
                elementChannels.computeIfAbsent(element, key -> new ObjectLinkedOpenHashSet<>());
            List<PieceCall> pieces = independentTiers ? tiers.get(tier) : Collections.emptyList();
            TierRead read = independentTiers
                ? TooltipProbeFactory.withProbe(
                    controller,
                    tierController -> readTier(
                        tierController,
                        counts,
                        materialTiers,
                        new Object2ObjectLinkedOpenHashMap<>(),
                        readChecks(tierController, pieces, problems),
                        true,
                        true,
                        problems))
                : readTier(controller, counts, materialTiers, hatches, checks, false, tier == 0, problems);
            casingRequirements.add(independentTiers || tier == 0 ? read.casingRequirements() : Collections.emptyList());
            tierGroups.add(read.groups());
            hatchKeys.addAll(read.hatchKeys());
            tierDetails.add(
                independentTiers ? new TierDetails(
                    layouts.get(tier)
                        .size(),
                    layouts.get(tier).hollow,
                    layouts.get(tier)
                        .controller(),
                    read.hatchLines()) : null);
        }
        for (Map.Entry<IStructureElement<T>, Set<String>> entry : elementChannels.entrySet()) {
            StructureTooltipHooks.recordChannels(controller, entry.getKey(), entry.getValue(), problems);
            channelNames.addAll(entry.getValue());
        }
        Set<IStructureChannels> channels = new ObjectLinkedOpenHashSet<>();
        for (String channelName : channelNames) {
            IStructureChannels channel = KNOWN_CHANNELS.get(channelName);
            if (channel != null) channels.add(channel);
        }
        List<Section> sections = new ObjectArrayList<>();
        for (int tier = 0; tier < tierGroups.size(); tier++) {
            sections.add(
                toSection(
                    tierGroups.get(tier),
                    materialTiers,
                    rules,
                    tierDetails.get(tier),
                    casingRequirements.get(tier)));
        }
        IStructureChannels materialChannel = rules == null ? null : rules.getStructureTooltipMaterialTierChannel();
        if (materialTiers > 0 && materialChannel != null) channels.add(materialChannel);

        IStructureElement<T> casing = casingElement(controller, elementChannels, problems);
        return new StructureSummary(
            layouts.get(0)
                .size(),
            full.size(),
            full.hollow,
            layouts.get(0)
                .controller(),
            independentTiers ? Collections.emptyList()
                : toHatchLines(hatches, checks.hatchRules(), checks.failure() == null),
            new ObjectArrayList<>(hatchKeys),
            sections,
            new ObjectArrayList<>(channels),
            casingTierNames(controller, casing, problems),
            casingName(controller, casing, problems),
            layered);
    }

    private static CheckRecord readChecks(MTEEnhancedMultiBlockBase<?> controller, List<PieceCall> pieces,
        List<String> problems) {
        Map<PieceCall, Boolean> present = new Object2ObjectOpenHashMap<>(pieces.size());
        for (PieceCall piece : pieces) present.put(piece, true);
        CheckRecord checks = StructureTooltipHooks.recordChecks(controller, present);
        if (checks.failure() != null) problems.add("Structure requirements " + pieces + ": " + checks.failure());
        return checks;
    }

    private static <T> TierRead readTier(T controller, Map<IStructureElement<T>, Integer> counts, int materialTiers,
        Map<String, HatchGroup> hatches, CheckRecord checks, boolean independent, boolean includeRequirements,
        List<String> problems) {
        IMultiblockTooltipRules rules = controller instanceof IMultiblockTooltipRules machineRules ? machineRules
            : null;
        List<BlockGroup> groups = readGroups(controller, counts, materialTiers, rules, hatches, checks, problems);
        List<String> requirements;
        if (checks.failure() == null) {
            requirements = includeRequirements ? casingRequirements(groups, checks.casingMinimums(), rules)
                : Collections.emptyList();
        } else {
            for (BlockGroup group : groups) if (group.replaceable > 0) group.minimum = -1;
            requirements = List.of(StatCollector.translateToLocal("gtnl.structure.tooltip.requirements_unknown"));
        }
        Set<String> keys = new ObjectLinkedOpenHashSet<>();
        for (HatchGroup hatch : hatches.values()) {
            for (String hatchKey : hatch.keys) {
                boolean exoticEnergy = HatchElement.ExoticEnergy.getDescriptionLangKey()
                    .equals(hatchKey)
                    || HatchElement.MultiAmpEnergy.getDescriptionLangKey()
                        .equals(hatchKey);
                if (checks.failure() == null || !exoticEnergy) keys.add(energyHatchKey(hatchKey, checks));
            }
        }
        return new TierRead(
            groups,
            requirements,
            new ObjectArrayList<>(keys),
            independent ? toHatchLines(hatches, checks.hatchRules(), checks.failure() == null)
                : Collections.emptyList());
    }

    private record TierRead(List<BlockGroup> groups, List<String> casingRequirements, List<String> hatchKeys,
        List<HatchLine> hatchLines) {}

    private static List<List<PieceCall>> recordSizes(MTEEnhancedMultiBlockBase<?> controller, Set<String> channelNames,
        List<String> problems) {
        List<List<PieceCall>> sizes = new ObjectArrayList<>();
        Set<PieceCall> previous = Collections.emptySet();
        for (int stackSize = 1; stackSize <= MAX_PROJECTOR_STACK; stackSize++) {
            List<PieceCall> calls = StructureTooltipHooks
                .recordConstruct(controller, stackSize, channelNames, problems);
            if (calls.isEmpty()) break;
            Set<PieceCall> current = new ObjectOpenHashSet<>(calls);
            if (current.equals(previous)) continue;
            sizes.add(calls);
            previous = current;
        }
        return sizes;
    }

    private static List<List<PieceCall>> structureTiers(List<List<PieceCall>> sizes) {
        if (sizes.size() > MAX_STRUCTURE_TIERS) return sizes.subList(0, 1);
        if (!isAdditive(sizes)) return sizes;
        List<List<PieceCall>> tiers = new ObjectArrayList<>();
        List<PieceCall> previous = Collections.emptyList();
        for (List<PieceCall> calls : sizes) {
            List<PieceCall> added = new ObjectArrayList<>(calls);
            added.removeAll(previous);
            tiers.add(added);
            previous = calls;
        }
        return tiers;
    }

    private static <T> Map<IStructureElement<T>, Integer> layerCounts(IStructureDefinition<T> definition,
        List<List<PieceCall>> sizes, Predicate<IStructureElement<T>> kept) {
        if (sizes.size() < MIN_LAYERED_SIZES || isAdditive(sizes)) return null;
        Map<IStructureElement<T>, Integer> layer = null;
        Map<IStructureElement<T>, Integer> previous = null;
        // Moving a piece vertically preserves its horizontal planes and the counts of repeated overlaps.
        Map<PieceCall, Int2ObjectOpenHashMap<Plane<T>>> pieces = new Object2ObjectOpenHashMap<>();
        Map<List<Plane<T>>, Object2IntOpenHashMap<IStructureElement<T>>> combinations = new Object2ObjectOpenHashMap<>();
        Int2ObjectOpenHashMap<List<Plane<T>>> planes = new Int2ObjectOpenHashMap<>();
        for (List<PieceCall> calls : sizes) {
            planes.clear();
            for (PieceCall call : calls) {
                PieceCall flat = new PieceCall(call.piece(), call.horizontalOffset(), 0, call.depthOffset());
                var piece = pieces.computeIfAbsent(flat, key -> Plane.read(definition, key, kept));
                for (var entry : piece.int2ObjectEntrySet()) {
                    int height = entry.getIntKey() - call.verticalOffset();
                    planes.computeIfAbsent(height, y -> new ObjectArrayList<>(1))
                        .add(entry.getValue());
                }
            }
            Object2IntOpenHashMap<IStructureElement<T>> counts = new Object2IntOpenHashMap<>();
            for (var group : planes.values()) {
                var row = combinations.computeIfAbsent(group, Plane::count);
                var entries = row.object2IntEntrySet()
                    .fastIterator();
                while (entries.hasNext()) {
                    var entry = entries.next();
                    counts.addTo(entry.getKey(), entry.getIntValue());
                }
            }
            if (previous != null) {
                Map<IStructureElement<T>, Integer> added = addedCounts(counts, previous);
                if (added == null || added.isEmpty() || layer != null && !layer.equals(added)) return null;
                layer = added;
            }
            previous = counts;
        }
        return layer;
    }

    private static class Plane<T> {

        private final Long2ObjectOpenHashMap<IStructureElement<T>> cells = new Long2ObjectOpenHashMap<>();

        private static <T> Int2ObjectOpenHashMap<Plane<T>> read(IStructureDefinition<T> definition, PieceCall call,
            Predicate<IStructureElement<T>> kept) {
            Int2ObjectOpenHashMap<Plane<T>> planes = new Int2ObjectOpenHashMap<>();
            visit(
                definition,
                List.of(call),
                (element, a, b, c) -> {
                    if (kept.test(element))
                        planes.computeIfAbsent(b, y -> new Plane<>()).cells.put(pair(a, c), element);
                });
            return planes;
        }

        private static <T> Object2IntOpenHashMap<IStructureElement<T>> count(List<Plane<T>> planes) {
            var cells = planes.get(0).cells;
            if (planes.size() > 1) {
                // Later pieces win at overlapping coordinates.
                cells = cells.clone();
                for (int i = 1; i < planes.size(); i++) cells.putAll(planes.get(i).cells);
            }
            Object2IntOpenHashMap<IStructureElement<T>> counts = new Object2IntOpenHashMap<>();
            for (IStructureElement<T> element : cells.values()) counts.addTo(element, 1);
            return counts;
        }
    }

    private static boolean isAdditive(List<List<PieceCall>> sizes) {
        for (int i = 1; i < sizes.size(); i++) {
            if (!new ObjectOpenHashSet<>(sizes.get(i)).containsAll(sizes.get(i - 1))) return false;
        }
        return true;
    }

    private static <T> Map<IStructureElement<T>, Integer> addedCounts(Map<IStructureElement<T>, Integer> counts,
        Map<IStructureElement<T>, Integer> previous) {
        Map<IStructureElement<T>, Integer> added = new Object2ObjectLinkedOpenHashMap<>();
        Set<IStructureElement<T>> elements = new ObjectLinkedOpenHashSet<>(previous.keySet());
        elements.addAll(counts.keySet());
        for (IStructureElement<T> element : elements) {
            int change = counts.getOrDefault(element, 0) - previous.getOrDefault(element, 0);
            if (change < 0) return null;
            if (change > 0) added.put(element, change);
        }
        return added;
    }

    private interface Visitor<T> {

        void accept(IStructureElement<T> element, int a, int b, int c);
    }

    private static <T> void visit(IStructureDefinition<T> definition, List<PieceCall> calls, Visitor<T> visitor) {
        for (PieceCall call : calls) {
            int a = 0, b = 0, c = 0;
            for (IStructureElement<T> element : definition.getStructureFor(call.piece())) {
                if (element.isNavigating()) {
                    a = (element.resetA() ? 0 : a) + element.getStepA();
                    b = (element.resetB() ? 0 : b) + element.getStepB();
                    c = (element.resetC() ? 0 : c) + element.getStepC();
                    continue;
                }
                visitor.accept(element, a - call.horizontalOffset(), b - call.verticalOffset(), c - call.depthOffset());
                a++;
            }
        }
    }

    private static class Layout<T> {

        private final Object2IntLinkedOpenHashMap<IStructureElement<T>> counts = new Object2IntLinkedOpenHashMap<>();
        private int minA, minB, minC, maxA, maxB, maxC;
        private boolean front = true, hollow;

        private void add(IStructureElement<T> element, int a, int b, int c) {
            counts.addTo(element, 1);
            minA = Math.min(minA, a);
            minB = Math.min(minB, b);
            minC = Math.min(minC, c);
            maxA = Math.max(maxA, a);
            maxB = Math.max(maxB, b);
            maxC = Math.max(maxC, c);
            if (a == 0 && b == 0 && c < 0) front = false;
        }

        private Size size() {
            return new Size(maxA - minA + 1, maxB - minB + 1, maxC - minC + 1);
        }

        private ControllerPosition controller() {
            return new ControllerPosition(maxB + 1, front && -minA == maxA);
        }
    }

    private static <T> Layout<T> readLayout(IStructureDefinition<T> definition, List<PieceCall> calls,
        Predicate<IStructureElement<T>> solid, IStructureElement<T> air) {
        Layout<T> layout = new Layout<>();
        List<Position> gaps = new ObjectArrayList<>();
        visit(definition, calls, (element, a, b, c) -> {
            if (solid.test(element)) layout.add(element, a, b, c);
            else if (element == air) gaps.add(new Position(a, b, c));
        });
        if (gaps.isEmpty()) return layout;
        // Only lines through an explicit air cell can establish that a structure is hollow.
        Long2ObjectOpenHashMap<int[]> alongA = new Long2ObjectOpenHashMap<>(), alongC = new Long2ObjectOpenHashMap<>();
        for (Position gap : gaps) {
            alongA.computeIfAbsent(pair(gap.b(), gap.c()), key -> new int[] { Integer.MAX_VALUE, Integer.MIN_VALUE });
            alongC.computeIfAbsent(pair(gap.a(), gap.b()), key -> new int[] { Integer.MAX_VALUE, Integer.MIN_VALUE });
        }
        visit(definition, calls, (element, a, b, c) -> {
            if (!solid.test(element)) return;
            widen(alongA.get(pair(b, c)), a);
            widen(alongC.get(pair(a, b)), c);
        });
        for (Position gap : gaps) {
            if (isInside(alongA.get(pair(gap.b(), gap.c())), gap.a())
                && isInside(alongC.get(pair(gap.a(), gap.b())), gap.c())) {
                layout.hollow = true;
                break;
            }
        }
        return layout;
    }

    private static long pair(int first, int second) {
        return (long) first << 32 | second & 0xFFFFFFFFL;
    }

    private static void widen(int[] span, int value) {
        if (span == null) return;
        span[0] = Math.min(span[0], value);
        span[1] = Math.max(span[1], value);
    }

    private static boolean isInside(int[] span, int value) {
        return span[0] < value && value < span[1];
    }

    private static <T> List<BlockGroup> readGroups(T controller, Map<IStructureElement<T>, Integer> counts,
        int materialTiers, IMultiblockTooltipRules rules, Map<String, HatchGroup> hatches, CheckRecord checks,
        List<String> problems) {
        List<Map.Entry<IStructureElement<T>, Integer>> entries = new ObjectArrayList<>(counts.entrySet());
        entries.sort(
            Map.Entry.<IStructureElement<T>, Integer>comparingByValue()
                .reversed());

        Map<List<String>, BlockGroup> blocks = new Object2ObjectLinkedOpenHashMap<>();
        for (Map.Entry<IStructureElement<T>, Integer> entry : entries) {
            int count = entry.getValue();
            List<String> hatchKeys = new ObjectArrayList<>();
            List<String> blockKeys = new ObjectArrayList<>();
            for (String key : describe(controller, entry.getKey(), problems)) {
                if (isHatchKey(key)) hatchKeys.add(key);
                else blockKeys.add(key);
            }

            List<String> blockNames = Collections.emptyList();
            if (!blockKeys.isEmpty()) {
                List<String> tierNames = tierNames(
                    controller,
                    entry.getKey(),
                    Math.max(materialTiers, TIER_PROBES),
                    problems);
                blockNames = blockNames(controller, entry.getKey(), blockKeys, tierNames, problems);
                boolean byMaterialTier = materialTiers > 0 && tierNames != null && blockKeys.size() > 1;
                List<String> names = blockNames;
                BlockGroup group = blocks.computeIfAbsent(
                    byMaterialTier ? tierNames : names,
                    key -> new BlockGroup(names, tierNames, byMaterialTier));
                if (hatchKeys.isEmpty()) group.fixed += count;
                else group.replaceable += count;
            }

            Set<String> countedLines = new ObjectOpenHashSet<>();
            for (String hatchKey : hatchKeys) {
                String supportedKey = energyHatchKey(hatchKey, checks);
                String lineKey = rules == null ? supportedKey : rules.getStructureTooltipHatchLine(supportedKey);
                HatchGroup hatch = hatches.computeIfAbsent(lineKey, key -> new HatchGroup());
                hatch.keys.add(hatchKey);
                hatch.names.add(StatCollector.translateToLocal(lineKey));
                hatch.order = Math.min(hatch.order, hatchOrder(hatchKey));
                if (!blockNames.isEmpty()) hatch.replacesBlocks = true;
                else if (countedLines.add(lineKey)) hatch.dedicated += count;
                else continue;

                String location = rules == null ? null : rules.getStructureTooltipHatchLocation(supportedKey);
                if (location == null) {
                    location = blockNames.isEmpty()
                        ? StatCollector.translateToLocal("gtnl.structure.tooltip.hatch.dedicated")
                        : StatCollector.translateToLocalFormatted(
                            "gtnl.structure.tooltip.hatch.replaces",
                            String.join(NAME_SEPARATOR, blockNames));
                }
                hatch.locations.add(location);
            }
        }
        return new ObjectArrayList<>(blocks.values());
    }

    private static String energyHatchKey(String hatchKey, CheckRecord checks) {
        if (checks.failure() == null && !checks.allowsLaserEnergyHatches()
            && HatchElement.ExoticEnergy.getDescriptionLangKey()
                .equals(hatchKey)) {
            return HatchElement.MultiAmpEnergy.getDescriptionLangKey();
        }
        return hatchKey;
    }

    private static <T> List<String> describe(T controller, IStructureElement<T> element, List<String> problems) {
        try {
            List<String> keys = StructureTooltipHooks.describe(controller, element);
            if (keys != null && !keys.isEmpty()) return keys;
            List<String> placed = placedNames(controller, element, 1);
            return placed == null ? Collections.emptyList() : placed;
        } catch (RuntimeException e) {
            problems.add("Structure element description: " + e);
            ScienceNotLeisure.LOG.warn(
                "Cannot describe a structure element of {} for its tooltip: {}",
                nameOf(controller),
                e.toString());
            return Collections.emptyList();
        }
    }

    private static <T> List<String> blockNames(T controller, IStructureElement<T> element, List<String> keys,
        List<String> tierNames, List<String> problems) {
        List<String> names = new ObjectArrayList<>();
        for (String key : keys) {
            if (!StatCollector.canTranslate(key)) return placedNamesOr(controller, element, tierNames, keys, problems);
            names.add(StatCollector.translateToLocal(key));
        }
        return names;
    }

    private static <T> List<String> placedNamesOr(T controller, IStructureElement<T> element, List<String> tierNames,
        List<String> fallback, List<String> problems) {
        if (tierNames != null) return tierNames;
        try {
            List<String> placed = placedNames(controller, element, 1);
            if (placed != null && !placed.isEmpty()) return placed;
        } catch (RuntimeException e) {
            problems.add("Structure element block names: " + e);
            ScienceNotLeisure.LOG
                .debug("Cannot name a structure element of {} for its tooltip: {}", nameOf(controller), e.toString());
        }
        return fallback;
    }

    private static <T> List<String> tierNames(T controller, IStructureElement<T> element, int tiers,
        List<String> problems) {
        List<String> names = placedTierNames(controller, element, tiers, problems);
        return names != null && names.size() == tiers ? names : null;
    }

    private static <T> List<String> placedTierNames(T controller, IStructureElement<T> element, int tiers,
        List<String> problems) {
        List<String> names = new ObjectArrayList<>();
        try {
            for (int tier = 1; tier <= tiers; tier++) {
                List<String> placed = placedNames(controller, element, tier);
                if (placed == null || placed.isEmpty()) break;
                names.add(String.join(NAME_SEPARATOR, placed));
            }
        } catch (RuntimeException e) {
            problems.add("Structure element tiers: " + e);
            ScienceNotLeisure.LOG
                .debug("Cannot probe the block tiers of {} for its tooltip: {}", nameOf(controller), e.toString());
            return null;
        }
        return new ObjectOpenHashSet<>(names).size() > 1 ? names : null;
    }

    private static <T> IStructureElement<T> casingElement(T controller,
        Map<IStructureElement<T>, Set<String>> elementChannels, List<String> problems) {
        IStructureElement<T> found = null;
        for (Map.Entry<IStructureElement<T>, Set<String>> entry : elementChannels.entrySet()) {
            if (!hasCasingChannel(entry.getValue())) continue;
            if (placedTierNames(controller, entry.getKey(), TieredPart.CASING.maxTier + 1, problems) == null) continue;
            if (found != null) return null;
            found = entry.getKey();
        }
        return found;
    }

    private static <T> List<String> casingTierNames(T controller, IStructureElement<T> casing, List<String> problems) {
        List<String> names = casing == null ? null
            : placedTierNames(controller, casing, TieredPart.CASING.maxTier + 1, problems);
        return names == null ? Collections.emptyList() : names;
    }

    private static <T> String casingName(T controller, IStructureElement<T> casing, List<String> problems) {
        if (casing == null) return null;
        Block block = null;
        try {
            for (int tier = 1; tier <= TieredPart.CASING.maxTier + 1; tier++) {
                Iterable<ItemStack> stacks = placedStacks(controller, casing, tier);
                if (stacks == null) break;
                for (ItemStack stack : stacks) {
                    Block placed = Block.getBlockFromItem(stack.getItem());
                    if (placed == Blocks.air || block != null && placed != block) return null;
                    block = placed;
                }
            }
        } catch (RuntimeException e) {
            problems.add("Structure casing name: " + e);
            ScienceNotLeisure.LOG
                .debug("Cannot name the casing of {} for its tooltip: {}", nameOf(controller), e.toString());
            return null;
        }
        if (block == null || !StatCollector.canTranslate(block.getUnlocalizedName() + ".name")) return null;
        return block.getLocalizedName();
    }

    private static boolean hasCasingChannel(Set<String> channels) {
        for (String channel : channels) {
            if (!NOT_CASING_CHANNELS.contains(channel)) return true;
        }
        return false;
    }

    private static <T> List<String> placedNames(T controller, IStructureElement<T> element, int tier) {
        Iterable<ItemStack> stacks = placedStacks(controller, element, tier);
        if (stacks == null) return null;
        List<String> names = new ObjectArrayList<>();
        for (ItemStack stack : stacks) names.add(stack.getDisplayName());
        return names;
    }

    private static <T> Iterable<ItemStack> placedStacks(T controller, IStructureElement<T> element, int tier) {
        BlocksToPlace placement = element
            .getBlocksToPlace(controller, null, 0, 0, 0, new ItemStack(Items.stick, tier), null);
        return placement == null ? null : placement.getStacks();
    }

    private static List<String> casingRequirements(List<BlockGroup> groups, List<Integer> minimums,
        IMultiblockTooltipRules rules) {
        if (minimums.size() == 1 && rules != null) {
            List<String> requirements = rules.getStructureTooltipCasingRequirements(minimums.get(0));
            if (!requirements.isEmpty()) return requirements;
        }
        applyCasingMinimum(groups, minimums);
        return Collections.emptyList();
    }

    private static void applyCasingMinimum(List<BlockGroup> groups, List<Integer> minimums) {
        if (minimums.size() != 1) return;
        BlockGroup target = null;
        for (BlockGroup group : groups) {
            if (group.replaceable > 0 && (target == null || group.replaceable > target.replaceable)) target = group;
        }
        if (target != null) target.minimum = Math.min(minimums.get(0), target.replaceable);
    }

    private static Section toSection(List<BlockGroup> groups, int materialTiers, IMultiblockTooltipRules rules,
        TierDetails details, List<String> casingRequirements) {
        List<BlockGroup> sorted = new ObjectArrayList<>(groups);
        sorted.sort(
            Comparator.comparingInt(BlockGroup::total)
                .reversed());
        List<BlockLine> blocks = new ObjectArrayList<>();
        List<BlockGroup> byTier = new ObjectArrayList<>();
        for (BlockGroup group : sorted) {
            if (group.byMaterialTier) byTier.add(group);
            else blocks.add(new BlockLine(group.countText(), group.displayName(), group.tierNames != null));
        }

        List<MaterialTier> tiers = new ObjectArrayList<>();
        if (!byTier.isEmpty()) {
            for (int tier = 1; tier <= materialTiers; tier++) {
                List<BlockLine> lines = new ObjectArrayList<>();
                for (BlockGroup group : byTier) {
                    lines.add(new BlockLine(group.countText(), group.tierNames.get(tier - 1), false));
                }
                tiers.add(new MaterialTier(materialTierHeader(tier, rules), lines));
            }
        }
        return new Section(blocks, tiers, details, casingRequirements);
    }

    private static String materialTierHeader(int tier, IMultiblockTooltipRules rules) {
        String header = rules == null ? null : rules.getStructureTooltipMaterialTierHeader(tier);
        return header != null ? header : StatCollector.translateToLocalFormatted("gtnl.structure.tooltip.tier", tier);
    }

    private static List<HatchLine> toHatchLines(Map<String, HatchGroup> hatches, List<HatchRule> hatchRules,
        boolean requirementsKnown) {
        mergeLinkedLines(hatches, hatchRules);
        List<HatchGroup> groups = new ObjectArrayList<>(hatches.values());
        groups.sort(Comparator.comparingInt(group -> group.order));
        List<HatchLine> lines = new ObjectArrayList<>();
        for (HatchGroup hatch : groups) {
            lines.add(
                new HatchLine(
                    requirementsKnown || !hatch.replacesBlocks ? hatchCount(hatch, hatchRules) : unknownCount(),
                    new ObjectArrayList<>(hatch.names),
                    hatchLocations(hatch, hatchRules)));
        }
        return lines;
    }

    private static List<String> hatchLocations(HatchGroup hatch, List<HatchRule> hatchRules) {
        for (HatchRule rule : hatchRules) {
            if (rule.perLayer() > 0 && !Collections.disjoint(hatch.keys, rule.hatchKeys())) {
                return Collections.singletonList(
                    StatCollector.translateToLocalFormatted("gtnl.structure.tooltip.hatch.per_layer", rule.perLayer()));
            }
        }
        return new ObjectArrayList<>(hatch.locations);
    }

    private static void mergeLinkedLines(Map<String, HatchGroup> hatches, List<HatchRule> hatchRules) {
        for (HatchRule rule : hatchRules) {
            List<String> linked = new ObjectArrayList<>();
            for (Map.Entry<String, HatchGroup> entry : hatches.entrySet()) {
                if (!Collections.disjoint(entry.getValue().keys, rule.hatchKeys())) linked.add(entry.getKey());
            }
            for (int i = 1; i < linked.size(); i++) {
                hatches.get(linked.get(0))
                    .absorb(hatches.remove(linked.get(i)));
            }
        }
    }

    private static String hatchCount(HatchGroup hatch, List<HatchRule> hatchRules) {
        if (!hatch.replacesBlocks) return String.valueOf(hatch.dedicated);
        int min = 0, max = StructureTooltipHooks.UNLIMITED;
        for (HatchRule rule : hatchRules) {
            if (Collections.disjoint(hatch.keys, rule.hatchKeys())) continue;
            min = Math.max(min, rule.min());
            max = Math.min(max, rule.max());
        }
        if (min == max) return String.valueOf(min);
        if (max == StructureTooltipHooks.UNLIMITED) return min + "+";
        return min + "-" + max;
    }

    private static boolean isHatchKey(String key) {
        for (String prefix : HATCH_KEY_PREFIXES) {
            if (key.startsWith(prefix)) return true;
        }
        return StructureTooltipHooks.isHatchBlockKey(key);
    }

    private static String unknownCount() {
        return StatCollector.translateToLocal("gtnl.structure.tooltip.count_unknown");
    }

    private static int hatchOrder(String hatchKey) {
        for (int i = 0; i < HATCH_ORDER.length; i++) {
            if (HATCH_ORDER[i].getDescriptionLangKey()
                .equals(hatchKey)) return i;
        }
        return -1;
    }

    private static String nameOf(Object controller) {
        return controller.getClass()
            .getSimpleName();
    }

    private record Position(int a, int b, int c) {}

    private static class BlockGroup {

        private final List<String> names;
        private final List<String> tierNames;
        private final boolean byMaterialTier;
        private int fixed;
        private int replaceable;
        private int minimum;

        private BlockGroup(List<String> names, List<String> tierNames, boolean byMaterialTier) {
            this.names = names;
            this.tierNames = tierNames;
            this.byMaterialTier = byMaterialTier;
        }

        private int total() {
            return fixed + replaceable;
        }

        private String countText() {
            if (minimum < 0) return unknownCount() + "-" + total();
            if (replaceable == 0 || minimum == replaceable) return String.valueOf(total());
            return (fixed + minimum) + "-" + total();
        }

        private String displayName() {
            if (tierNames == null || names.size() <= MAX_JOINED_TIER_NAMES) return String.join(NAME_SEPARATOR, names);
            return names.get(0) + " ~ " + names.get(names.size() - 1);
        }
    }

    private static class HatchGroup {

        private final Set<String> keys = new ObjectLinkedOpenHashSet<>();
        private final Set<String> names = new ObjectLinkedOpenHashSet<>();
        private final Set<String> locations = new ObjectLinkedOpenHashSet<>();
        private int dedicated;
        private boolean replacesBlocks;
        private int order = Integer.MAX_VALUE;

        private void absorb(HatchGroup other) {
            keys.addAll(other.keys);
            names.addAll(other.names);
            locations.addAll(other.locations);
            dedicated += other.dedicated;
            replacesBlocks |= other.replacesBlocks;
            order = Math.min(order, other.order);
        }
    }
}
