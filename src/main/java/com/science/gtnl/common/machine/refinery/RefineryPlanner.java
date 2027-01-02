package com.science.gtnl.common.machine.refinery;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.util.GTUtility.FluidId;
import gregtech.api.util.GTUtility.ItemId;
import gregtech.api.util.ParallelHelper;

public class RefineryPlanner {

    private final RefineryProcess process;
    private final RefineryStorage storage;
    private final RefineryRoutes routes;
    private final long voltage;
    private final long budget;
    private final Supplier<List<List<FluidStack>>> supplies;
    private List<List<FluidStack>> inlets;
    private final long[] available = new long[RefineryProcess.INLETS];
    private final Map<ItemId, Feed> sources = new LinkedHashMap<>();
    private final Map<ItemStack, Boolean> seen = new IdentityHashMap<>(4);

    private static class Feed {

        private final RefineryOre ore;
        private final List<ItemStack> stacks = new ArrayList<>();
        private long count;

        private Feed(RefineryOre ore) {
            this.ore = ore;
        }

        private boolean consume(int amount, Map<ItemStack, Integer> before) {
            for (ItemStack stack : stacks) {
                if (stack.stackSize <= 0) continue;
                int n = Math.min(amount, stack.stackSize);
                before.put(stack, stack.stackSize);
                stack.stackSize -= n;
                amount -= n;
                if (amount == 0) return true;
            }
            return false;
        }
    }

    public RefineryPlanner(RefineryProcess process, RefineryStorage storage, long voltage, long budget,
        Supplier<List<List<FluidStack>>> supplies) {
        this.process = process;
        this.storage = storage;
        this.voltage = voltage;
        this.budget = budget;
        this.supplies = supplies;
        this.routes = RefineryRoutes.get();
    }

    private void readSupplies() {
        if (inlets != null) return;
        inlets = supplies.get();
        for (int i = 0; i < available.length; i++) {
            for (FluidStack stack : inlets.get(i)) available[i] = Math.addExact(available[i], stack.amount);
        }
    }

    public void inputs(Iterable<ItemStack> stacks) {
        sources.clear();
        seen.clear();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.stackSize <= 0 || seen.put(stack, Boolean.TRUE) != null) continue;
            var id = ItemId.createNoCopy(stack);
            var feed = sources.get(id);
            if (feed == null) {
                ItemId key = stack.hasTagCompound() ? ItemId.create(stack) : id;
                var ore = RefineryOre.lookup(key)
                    .orElse(null);
                if (ore == null && !eligible(key)) continue;
                feed = new Feed(ore);
                sources.put(key, feed);
            }
            feed.stacks.add(stack);
            feed.count += stack.stackSize;
        }
    }

    private boolean eligible(ItemId key) {
        return storage.accepts(key) && routes.select(key, process, voltage, 0) != null;
    }

    public Plan plan(int maximum) {
        return sources.isEmpty() ? null : plan(maximum, false);
    }

    public Plan planBuffer(int maximum) {
        return storage.keys()
            .isEmpty() ? null : plan(maximum, true);
    }

    private Plan plan(int maximum, boolean bufferOnly) {
        int limit = maximum;
        while (limit > 0) {
            var attempt = new Plan();
            if (bufferOnly) {
                for (ItemId key : storage.keys()) {
                    if (eligible(key)) attempt.pending.add(key);
                }
            } else {
                attempt.collect(limit);
                if (attempt.parallel == 0) return null;
            }
            try {
                if (attempt.decompose(bufferOnly ? limit : 0)) {
                    return attempt.parallel > 0 ? attempt : null;
                }
            } catch (ArithmeticException overflow) {
                // Shrink before debiting when a modded recipe exceeds a long output balance.
            }
            if (attempt.parallel < 2) return null;
            int estimate = attempt.power > budget ? (int) (attempt.parallel * ((double) budget / attempt.power))
                : attempt.parallel / 2;
            limit = Math.max(1, Math.min(attempt.parallel - Math.max(1, attempt.parallel / 8), estimate));
        }
        return null;
    }

    public static int topUp(long fresh, int held, int size) {
        int missing = size - (int) (fresh % size);
        return missing < size && missing <= held ? missing : 0;
    }

    // GT multiplies the integral part as an int. Only the fractional part needs a roll.
    public static long rolls(int chance, int copies) {
        if (chance <= 0 || copies <= 0) return 0;
        int fraction = chance % 10000;
        long guaranteed = (long) (chance / 10000) * copies;
        return fraction == 0 ? guaranteed
            : guaranteed + ParallelHelper.calculateIntegralChancedOutputMultiplier(fraction, copies);
    }

    // The inventory is tentative until GT has ended the ME transaction.
    public class Plan {

        private Map<ItemStack, Integer> itemSnapshot;
        private Map<FluidStack, Integer> fluidSnapshot;
        private final Map<Feed, Integer> debits = new LinkedHashMap<>();
        private final Map<ItemId, Long> borrowed = new HashMap<>();
        private final Map<ItemId, Long> carry = new HashMap<>();
        private final Map<ItemId, Long> items = new LinkedHashMap<>();
        private final Map<FluidId, Long> fluids = new LinkedHashMap<>();
        private final Map<ItemId, Long> residue = new LinkedHashMap<>();
        private final Map<ItemId, Integer> arrival = new HashMap<>();
        private final TreeSet<ItemId> pending = new TreeSet<>(Comparator.comparingInt(routes::rank));
        private final long[] consumed = new long[RefineryProcess.INLETS];
        private int parallel;
        private int oreCount;
        private int duration = RefineryProcess.MIN_SECONDS * 20;
        private long power;
        private boolean debited;
        private boolean closed;

        private Plan() {}

        private void collect(int limit) {
            int powered = process.poweredOres(limit, budget);
            for (var entry : sources.entrySet()) {
                Feed feed = entry.getValue();
                int amount = (int) Math.min(feed.count, limit - parallel);
                if (feed.ore != null) {
                    if (oreCount == powered) continue;
                    if (process.usesFluids()) readSupplies();
                    amount = Math.min(amount, powered - oreCount);
                    for (int i = 0; i < consumed.length; i++) {
                        if (process.enabled(i))
                            amount = (int) Math.min(amount, (available[i] - consumed[i]) / feed.ore.cost(i));
                    }
                    if (amount == 0) continue;
                    refine(feed.ore, amount);
                } else add(entry.getKey(), amount, 0);
                debits.put(feed, amount);
                parallel += amount;
                if (parallel == limit) break;
            }
            power = process.orePower(oreCount);
        }

        private void refine(RefineryOre ore, int amount) {
            oreCount += amount;
            duration = process.oreTicks();
            settle(ore.primary(), (long) amount * ore.units() * process.multiplier());
            for (var product : ore.extras()) settle(product.item(), (long) amount * product.units());
            for (int i = 0; i < consumed.length; i++) {
                if (process.enabled(i)) consumed[i] += (long) amount * ore.cost(i);
            }
        }

        private void settle(ItemId key, long units) {
            Long prior = carry.get(key);
            long total = Math.addExact(units, prior == null ? storage.fraction(key) : prior);
            carry.put(key, total % RefineryOre.SCALE);
            add(key, total / RefineryOre.SCALE, 0);
        }

        private void add(ItemId key, long amount, int ticks) {
            if (amount <= 0) return;
            items.merge(key, amount, Math::addExact);
            if (eligible(key)) {
                pending.add(key);
                arrival.merge(key, ticks, Math::max);
            }
        }

        private boolean decompose(int bufferLimit) {
            int spin = 0;
            int cell = 0;
            while (!pending.isEmpty()) {
                var key = pending.pollFirst();
                long fresh = items.getOrDefault(key, 0L);
                int held = storage.free(key);
                var route = routes.select(key, process, voltage, Math.addExact(fresh, held));
                if (route == null) continue;

                // A new feed may borrow only the missing part of its last lot. Whole cached lots
                // get an independent admission and can never consume a fresh job's power budget.
                int size = route.size();
                int borrow = topUp(fresh, held, size);
                long total = Math.addExact(fresh, borrow);
                long used = total - total % size;
                boolean centrifuge = route.stage() == RefineryProcess.CENTRIFUGE;
                int capacity = Integer.MAX_VALUE - (centrifuge ? spin : cell);
                if (used > capacity) return false;

                if (bufferLimit > parallel) {
                    long affordable = Math.min(capacity, (budget - power) / route.power());
                    long extra = Math.min(held - borrow, Math.max(0, affordable - used));
                    int copies = Math.min(bufferLimit - parallel, (int) (extra / size));
                    int dust = copies * size;
                    parallel += copies;
                    borrow += dust;
                    total += dust;
                    used += dust;
                }
                if (total == 0) continue;
                if (centrifuge) spin += (int) used;
                else cell += (int) used;
                items.remove(key);
                if (borrow > 0) borrowed.put(key, (long) borrow);
                long left = total - used;
                if (left > 0) residue.put(key, left);
                if (used == 0) continue;
                int finish = arrival.getOrDefault(key, 0) + route.ticks();
                duration = Math.max(duration, finish);
                power += route.power() * used;
                if (power > budget) return false;
                products(route, (int) (used / route.size()), finish);
            }
            return true;
        }

        private void products(RefineryRoutes.Route route, int copies, int finish) {
            var recipe = route.recipe();
            for (int i = 0; i < recipe.mOutputs.length; i++) {
                ItemStack product = recipe.mOutputs[i];
                if (product == null || product.getItem() == null || product.stackSize <= 0) continue;
                long rolls = rolls(recipe.getOutputChance(i), copies);
                if (rolls == 0) continue;
                add(ItemId.create(product), Math.multiplyExact(rolls, product.stackSize), finish);
            }
            for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
                FluidStack product = recipe.mFluidOutputs[i];
                if (product == null || product.getFluid() == null || product.amount <= 0) continue;
                long rolls = rolls(recipe.getFluidOutputChance(i), copies);
                long amount = Math.multiplyExact(rolls, product.amount);
                if (amount > 0) fluids.merge(FluidId.create(product), amount, Math::addExact);
            }
        }

        public boolean consume() {
            if (closed || debited) return false;
            debited = true;
            if (debits.isEmpty()) return true;
            itemSnapshot = new IdentityHashMap<>(debits.size());
            for (var debit : debits.entrySet()) {
                if (!debit.getKey()
                    .consume(debit.getValue(), itemSnapshot)) {
                    restoreInputs();
                    return false;
                }
            }
            if (oreCount == 0 || inlets == null) return true;
            fluidSnapshot = new IdentityHashMap<>(RefineryProcess.INLETS);
            for (int i = 0; i < consumed.length; i++) {
                long left = consumed[i];
                if (left == 0) continue;
                for (FluidStack stack : inlets.get(i)) {
                    if (stack.amount <= 0 || fluidSnapshot.containsKey(stack)) continue;
                    int n = (int) Math.min(left, stack.amount);
                    fluidSnapshot.put(stack, stack.amount);
                    stack.amount -= n;
                    left -= n;
                    if (left == 0) break;
                }
                if (left != 0) {
                    restoreInputs();
                    return false;
                }
            }
            return true;
        }

        public void restoreInputs() {
            if (!debited || closed) return;
            closed = true;
            if (itemSnapshot != null) itemSnapshot.forEach((stack, size) -> stack.stackSize = size);
            if (fluidSnapshot != null) fluidSnapshot.forEach((stack, amount) -> stack.amount = amount);
        }

        public RefineryJob commit() {
            if (!debited || closed) throw new IllegalStateException("Refinery plan is not awaiting confirmation");
            storage.commit(borrowed, carry);
            closed = true;
            return new RefineryJob(parallel, duration, power, consumed, items, fluids, residue);
        }
    }
}
