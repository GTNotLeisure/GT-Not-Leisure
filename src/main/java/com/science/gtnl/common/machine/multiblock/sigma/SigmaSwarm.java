package com.science.gtnl.common.machine.multiblock.sigma;

import java.util.Arrays;
import java.util.List;

import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Route;

import gregtech.api.enums.NaniteTier;
import gregtech.api.metatileentity.implementations.MTEHatchNanite;
import tectech.thing.metaTileEntity.multi.bec.MTEBECIONode.RecipeStep;

/** Tier-weighted work rates shared by all nodes of one orrery. */
public class SigmaSwarm {

    private static final int MAX_TIER = Arrays.stream(NaniteTier.values()).mapToInt(NaniteTier::getTier).max().orElseThrow();
    private static final int LOSS_PER_TIER = 5;
    private final int[] counts = new int[MAX_TIER + 1];
    private final double[] rates = new double[MAX_TIER + 1];
    private NaniteTier highest;
    private int count;
    private double speedPercent;

    public void update(List<MTEHatchNanite> buses, Route route) {
        speedPercent = route.autonomousSpeedPercent();
        Arrays.fill(counts, 0);
        highest = null;
        int cap = route.naniteCap();
        for (int i = 0; i < buses.size(); i++) {
            MTEHatchNanite bus = buses.get(i);
            if (!bus.isValid() || bus.getItemCount() <= 0) continue;
            NaniteTier type = NaniteTier.fromStack(bus.getItemStack());
            if (type == null) continue;
            if (highest == null || type.tier > highest.tier) highest = type;
            counts[type.tier] += Math.min(cap - counts[type.tier], bus.getItemCount());
        }

        // Fill the cap from the strongest tier, independently of structure traversal order.
        count = 0;
        for (int tier = MAX_TIER; tier > 0; tier--) {
            counts[tier] = Math.min(counts[tier], cap - count);
            count += counts[tier];
        }

        // Raising the requirement by one penalizes only the tiers already below it.
        long weighted = count * 100L;
        int below = 0;
        for (int tier = 0; tier <= MAX_TIER; tier++) {
            rates[tier] = weighted / 10_000.0;
            below += counts[tier];
            weighted -= (long) below * LOSS_PER_TIER;
        }
    }

    public void power(Route route, long available, long demand) {
        double fraction = demand == 0 ? 0 : (double) Math.min(available, demand) / demand;
        int base = route.autonomousSpeedPercent();
        speedPercent = base + (route.speedPercent() - base) * fraction;
    }

    public int speedPercent() {
        return (int) Math.round(speedPercent);
    }

    public NaniteTier highest() {
        return highest;
    }

    public int count() {
        return count;
    }

    public double rate(NaniteTier required) {
        return rates[required == null ? 0 : required.tier] * speedPercent;
    }

    /** Spend one tick of time across successive steps, repricing the remainder at each boundary. */
    public double advance(List<RecipeStep> steps, int index, double progress, long divisor) {
        double remaining = 1;
        for (int i = index; i < steps.size(); i++) {
            RecipeStep step = steps.get(i);
            double speed = rate(step.nanite()) / divisor;
            double distance = step.end() - progress;
            if (speed * remaining < distance) return progress + speed * remaining;
            progress = step.end();
            remaining -= distance / speed;
            if (remaining <= 0) break;
        }
        return progress;
    }
}
