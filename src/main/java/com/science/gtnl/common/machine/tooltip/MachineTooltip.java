package com.science.gtnl.common.machine.tooltip;

import java.util.List;
import java.util.Map;

import net.minecraft.util.ResourceLocation;

import com.science.gtnl.ScienceNotLeisure;

import gregtech.api.util.tooltip.MarkdownTooltipLoader;

public class MachineTooltip {

    private MachineTooltip() {}

    public static List<String> lines(String name, Map<String, Object> vars) {
        ResourceLocation path = new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, name);
        return MarkdownTooltipLoader.STANDARD.loadStandardPath(path, vars);
    }

    public static String[] description(String name) {
        return description(name, Map.of());
    }

    public static String[] description(String name, Map<String, Object> vars) {
        try {
            return lines(name, vars).toArray(new String[0]);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Cannot load the machine tooltip {}", name, e);
            return new String[0];
        }
    }
}
