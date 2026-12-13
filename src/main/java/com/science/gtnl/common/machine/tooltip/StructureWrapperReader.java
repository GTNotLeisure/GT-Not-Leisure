package com.science.gtnl.common.machine.tooltip;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.util.StatCollector;

import com.gtnewhorizon.structurelib.util.Vec3Impl;
import com.science.gtnl.api.IMultiblockTooltipRules;
import com.science.gtnl.common.machine.tooltip.StructureSummary.BlockLine;
import com.science.gtnl.common.machine.tooltip.StructureSummary.ControllerPosition;
import com.science.gtnl.common.machine.tooltip.StructureSummary.HatchLine;
import com.science.gtnl.common.machine.tooltip.StructureSummary.Section;
import com.science.gtnl.common.machine.tooltip.StructureSummary.Size;

import gregtech.api.casing.ICasing;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.structure.IStructureChannels;
import gregtech.api.structure.IStructureProvider;
import gregtech.api.structure.StructureWrapper;
import gregtech.api.structure.StructureWrapperInstanceInfo;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;

public class StructureWrapperReader {

    private StructureWrapperReader() {}

    /** Read the isolated controller instance. Registered prototypes may have no structure instance. */
    public static StructureSummary readIfPresent(MTEEnhancedMultiBlockBase<?> controller) {
        if (!(controller instanceof IStructureProvider<?>provider)
            || !(provider.getStructureInstance() instanceof StructureWrapperInstanceInfo<?>instance)) return null;

        StructureWrapper<?> wrapper = instance.structure;
        if (wrapper.structureDefinition == null) throw new IllegalStateException("Uncompiled structure wrapper");
        IMultiblockTooltipRules rules = controller instanceof IMultiblockTooltipRules tooltip ? tooltip : null;
        Set<ICasing> casings = new ObjectLinkedOpenHashSet<>();
        Set<IStructureChannels> channels = new ObjectLinkedOpenHashSet<>();
        Set<String> hatchKeys = new ObjectLinkedOpenHashSet<>();
        Map<HatchSlot, Set<Integer>> slots = new Object2ObjectLinkedOpenHashMap<>();
        for (var info : wrapper.casings.values()) {
            casings.add(info.casing);
            if (info.channel != null) channels.add(info.channel);
            if (info.hatches == null) continue;
            // GT indexes its sixteen hint names by dot number minus one during tooltip finalization.
            if (info.dot < 1 || info.dot > 16) throw new IllegalArgumentException("Invalid hatch hint " + info.dot);
            for (var hatch : info.hatches) {
                hatchKeys.addAll(hatch.getDescriptionLangKeys());
                slots.computeIfAbsent(new HatchSlot(info.casing, hatch), ignored -> new TreeSet<>())
                    .add(info.dot);
            }
        }

        List<BlockLine> blocks = new ObjectArrayList<>();
        List<String> tiered = new ObjectArrayList<>();
        for (ICasing casing : casings) {
            int min = wrapper.getCasingMin(casing);
            int max = wrapper.getCasingMax(casing);
            String name = casing.getLocalizedName();
            blocks.add(new BlockLine(min == max ? String.valueOf(max) : min + "-" + max, name, casing.isTiered()));
            if (casing.isTiered()) tiered.add(name);
        }

        List<HatchLine> lines = new ObjectArrayList<>();
        slots.forEach((slot, dots) -> slot.addLines(lines, rules, List.copyOf(dots)));
        Size first = size(wrapper.minSize);
        Vec3Impl offset = wrapper.controllerOffset;
        boolean centered = offset.get2() == 0 && offset.get0() * 2 + 1 == first.width();
        return new StructureSummary(
            first,
            size(wrapper.maxSize),
            rules != null && rules.isStructureTooltipHollow(),
            new ControllerPosition(first.height() - offset.get1(), centered),
            lines,
            List.copyOf(hatchKeys),
            List.of(new Section(blocks, List.of(), null, List.of())),
            List.copyOf(channels),
            List.of(),
            tiered.size() == 1 ? tiered.get(0) : null,
            false);
    }

    private static Size size(Vec3Impl dimensions) {
        return new Size(dimensions.get0(), dimensions.get1(), dimensions.get2());
    }

    private record HatchSlot(ICasing casing, IHatchElement<?> hatch) {

        private void addLines(List<HatchLine> lines, IMultiblockTooltipRules rules, List<Integer> dots) {
            String key = hatch.getDescriptionLangKey();
            String location = rules == null ? null : rules.getStructureTooltipHatchLocation(key);
            if (location == null) {
                location = StatCollector.translateToLocalFormatted("GT5U.MBTT.HatchInfo", casing.getLocalizedName());
            }
            String lineKey = rules == null ? key : rules.getStructureTooltipHatchLine(key);
            for (String name : names(key, lineKey)) {
                lines.add(new HatchLine(null, List.of(name), List.of(location), dots));
            }
        }

        private List<String> names(String key, String lineKey) {
            if (!key.equals(lineKey)) return List.of(StatCollector.translateToLocal(lineKey));
            if (key.equals(HatchElement.ExoticEnergy.getDescriptionLangKey())) {
                return List.of(
                    StatCollector.translateToLocal("GT5U.MBTT.MultiampEnergyHatch"),
                    StatCollector.translateToLocal("GT5U.MBTT.LaserTargetHatch"));
            }
            if (key.equals(HatchElement.ExoticDynamo.getDescriptionLangKey())) {
                return List.of(
                    StatCollector.translateToLocal("GT5U.MBTT.MultiampEnergyDynamo"),
                    StatCollector.translateToLocal("GT5U.MBTT.LaserSourceHatch"));
            }
            return List.of(hatch.getDisplayName());
        }
    }
}
