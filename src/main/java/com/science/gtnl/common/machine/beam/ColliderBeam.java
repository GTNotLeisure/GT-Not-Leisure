package com.science.gtnl.common.machine.beam;

import java.util.function.IntFunction;

import net.minecraftforge.fluids.FluidStack;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.VoltageIndex;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTELargeHadronCollider;
import gtPlusPlus.core.material.MaterialsElements;

public record ColliderBeam(double energyKeV, int rate, int cycles) {

    public static final ColliderBeam IDLE = new ColliderBeam(0, 0, 0);
    public static final long MAX_EV = 1_000_000_000_000L;
    public static final int MAX_CYCLES = 1_000;
    public static final int MAX_RATE = (int) (Integer.MAX_VALUE * 2L / 3);

    public enum Booster {

        NONE(0, 0.50, 0, n -> null),
        HELIUM(1, 0.53, 32, n -> Materials.Helium.getPlasma(n)),
        SILVER(5, 0.56, 16, n -> Materials.Silver.getPlasma(n)),
        AMERICIUM(64, 0.59, 16, n -> Materials.Americium.getPlasma(n)),
        CELESTIAL_TUNGSTEN(250, 0.62, 8,
            n -> new FluidStack(MaterialsElements.STANDALONE.CELESTIAL_TUNGSTEN.getPlasma(), n)),
        PLUTONIUM_241(500, 0.66, 4, n -> Materials.Plutonium241.getPlasma(n)),
        QGP(1000, 0.70, 1, n -> Materials.QuarkGluonPlasma.getFluid(n)),
        MAGMATTER(1000, 0.90, 1, n -> Materials.MagMatter.getMolten(n));

        private static final Booster[] OPTIONS = values();
        public final int startGeV;
        public final double exponent;
        public final int divisor;
        private final IntFunction<FluidStack> fluid;

        private Booster(int startGeV, double exponent, int divisor, IntFunction<FluidStack> fluid) {
            this.startGeV = startGeV;
            this.exponent = exponent;
            this.divisor = divisor;
            this.fluid = fluid;
        }

        public static Booster at(int index) {
            return index >= 0 && index < OPTIONS.length ? OPTIONS[index] : NONE;
        }

        public int liters(int rate) {
            return divisor == 0 ? 0 : (int) ((rate + (long) divisor - 1) / divisor);
        }

        public FluidStack required(int rate) {
            return fluid.apply(liters(rate));
        }
    }

    public static ColliderBeam start(double inputKeV, int rate, Booster booster) {
        double energy = Math.min(MAX_EV / 1000, Math.max(inputKeV, booster.startGeV * 1_000_000D));
        return new ColliderBeam(energy, rate, 0);
    }

    public ColliderBeam advance(long targetEV, Booster booster) {
        if (energyKeV * 1000 < targetEV) {
            double gain = MTELargeHadronCollider.perCycleEnergyGainKeV(cycles, 20);
            return new ColliderBeam(Math.min(MAX_EV / 1000, energyKeV + gain), rate, cycles + 1);
        }
        double extra = rate * 0.3;
        if (rate >= MTELargeHadronCollider.RATE_NERF_CUTOFF) extra = Math.pow(extra, booster.exponent);
        return new ColliderBeam(energyKeV, (int) Math.min(MAX_RATE, rate + Math.ceil(extra)), cycles + 1);
    }

    public long power() {
        long unit = GTValues.V[VoltageIndex.UHV] / 8 * (cycles + 1) * (cycles + 1);
        return rate > Long.MAX_VALUE / unit ? Long.MAX_VALUE : unit * rate;
    }
}
