package com.science.gtnl.common.machine.hatch;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.ToIntBiFunction;

import net.minecraftforge.fluids.FluidStack;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public class HatchFluidDrain {

    /** A single fluid's live stacks, valid only within the current recipe check. */
    public static class FluidSupply {

        private final ArrayDeque<FluidStack> stacks = new ArrayDeque<>();
        private long available;

        public FluidSupply(Iterable<FluidStack> inputs, FluidStack target) {
            // Proxies can expose the same backing stack through more than one hatch.
            var seen = new ReferenceOpenHashSet<FluidStack>();
            for (FluidStack stack : inputs) {
                if (stack == null || stack.amount <= 0 || !stack.isFluidEqual(target) || !seen.add(stack)) continue;
                stacks.addLast(stack);
                available += stack.amount;
            }
        }

        public long available() {
            return available;
        }

        public long drain(long requested) {
            long remaining = Math.min(requested, available);
            if (remaining <= 0) return 0;
            long drained = remaining;
            while (remaining > 0) {
                FluidStack stack = stacks.getFirst();
                int taken = (int) Math.min(stack.amount, remaining);
                stack.amount -= taken;
                remaining -= taken;
                if (stack.amount == 0) stacks.removeFirst();
            }
            available -= drained;
            return drained;
        }
    }

    public static <H> int drainAcross(List<H> hatches, int amount, ToIntBiFunction<H, Integer> drainUpTo) {
        int remaining = amount;
        // A dual input hatch gives one slot per call, so keep visiting the hatches while any of them still gives.
        while (remaining > 0) {
            int drainedThisRound = 0;
            for (H hatch : hatches) {
                if (remaining <= 0) break;
                int drained = Math.min(remaining, drainUpTo.applyAsInt(hatch, remaining));
                drainedThisRound += drained;
                remaining -= drained;
            }
            if (drainedThisRound <= 0) break;
        }
        return amount - remaining;
    }
}
