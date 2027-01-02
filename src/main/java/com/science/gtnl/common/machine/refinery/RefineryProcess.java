package com.science.gtnl.common.machine.refinery;

import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.Materials;
import gregtech.api.util.GTModHandler;

public record RefineryProcess(int disabled) {

    public static final int BASE_EUT = 14;
    public static final int BASE_SECONDS = 24;
    public static final int MIN_SECONDS = 8;
    public static final int INLETS = 5;
    public static final int CENTRIFUGE = 5;
    public static final int ELECTROLYZER = 6;
    public static final int WORKERS = 16;
    public static final int BUFFER_TYPES = 20;
    public static final int FILTER_SIZE = 81;

    public boolean enabled(int index) {
        return (disabled & 1 << index) == 0;
    }

    public boolean usesFluids() {
        int mask = (1 << INLETS) - 1;
        return (disabled & mask) != mask;
    }

    public static FluidStack fluid(int index) {
        return switch (index) {
            case 0 -> Materials.SulfuricAcid.getFluid(1);
            case 1 -> GTModHandler.getDistilledWater(1);
            case 2 -> Materials.HydrochloricAcid.getFluid(1);
            case 3 -> Materials.Oxygen.getGas(1);
            case 4 -> Materials.Lubricant.getFluid(1);
            default -> throw new IllegalArgumentException("Unknown refinery inlet " + index);
        };
    }

    public int multiplier() {
        return 5 - Integer.bitCount(disabled & 0b01101);
    }

    public int timePercent() {
        return (enabled(0) ? 100 : 125) * (enabled(1) ? 1 : 2) * (enabled(4) ? 1 : 2);
    }

    public int powerPercent() {
        return 100 - 10 * (5 - multiplier()) + (enabled(1) ? 0 : 25) + (enabled(4) ? 0 : 50);
    }

    public long orePower(int count) {
        return ((long) count * BASE_EUT * powerPercent() + 50) / 100;
    }

    public int poweredOres(int limit, long budget) {
        if (budget >= orePower(limit)) return limit;
        if (budget <= 0) return 0;
        return (int) ((budget * 100 + 49) / (BASE_EUT * powerPercent()));
    }

    public int oreTicks() {
        return BASE_SECONDS * 20 * timePercent() / 100;
    }
}
