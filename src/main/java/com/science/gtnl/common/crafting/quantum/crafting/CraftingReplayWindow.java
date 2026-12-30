package com.science.gtnl.common.crafting.quantum.crafting;

import java.util.Arrays;

import com.gtnllib.utils.LongMath;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey2LongMap;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;

import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

/**
 * Adapted from Applied Energistics 2 Supergiant, CraftingReplayWindow (7f463f9ad).
 * A sequence of visits in CPU order, including failed attempts. Translating every visit by the
 * same stock offset preserves the sequence if the offset satisfies every recorded bound. The
 * next copy is translated by the net change, the second by twice that change, and so on.
 */
public class CraftingReplayWindow {

    private final Object2ObjectOpenHashMap<AEKey, Material> materials = new Object2ObjectOpenHashMap<>();
    private final ObjectArrayList<Material> active = new ObjectArrayList<>();
    private final Reference2ObjectOpenHashMap<KeyCounter, AEKey2LongMap> allocations = new Reference2ObjectOpenHashMap<>();
    private final long[] crafts;
    private long passes;

    public CraftingReplayWindow(int tasks) {
        crafts = new long[tasks];
    }

    public void beginPass() {
        clear();
        passes = 1;
    }

    public void recordCraft(int index) {
        crafts[index] = 1;
    }

    public long crafts(int index) {
        return crafts[index];
    }

    public long passes() {
        return passes;
    }

    private Material material(AEKey key) {
        var entry = materials.computeIfAbsent(key, Material::new);
        if (!entry.active) {
            active.add(entry);
            entry.active = true;
        }
        return entry;
    }

    public void clear() {
        passes = 0;
        Object[] entries = active.elements();
        for (int i = 0, size = active.size(); i < size; i++) ((Material) entries[i]).reset();
        active.clear();
        for (var it = Reference2ObjectMaps.fastIterator(allocations); it.hasNext();) it.next()
            .getValue()
            .clear();
        Arrays.fill(crafts, 0);
    }

    public void consumed(AEKey key, long amount, long after, long reserve) {
        var entry = material(key);
        entry.delta -= amount;
        entry.low = Math.min(entry.low, after);
        entry.loss = Math.min(entry.loss, after - reserve);
    }

    public void produced(AEKey key, long amount, long after) {
        var entry = material(key);
        entry.delta += amount;
        entry.gain = Math.min(entry.gain, Long.MAX_VALUE - after);
    }

    // One unmet mandatory input suffices to keep the whole task idle.
    public void shortage(AEKey key, long available, long needed) {
        var entry = material(key);
        entry.gain = Math.min(entry.gain, needed - 1 - Math.max(0, available));
    }

    // A cached grid observes exactly clamp(stock - reserve, 0, capacity) of each candidate.
    public void observe(AEKey key, long available, long capacity) {
        var entry = material(key);
        if (available > 0) entry.loss = Math.min(entry.loss, Math.max(0, available - capacity));
        if (available < capacity) entry.gain = Math.min(entry.gain, Math.max(0, -available));
    }

    public void allocated(KeyCounter target, AEKey2LongMap amounts) {
        var change = allocations
            .computeIfAbsent(target, ignored -> new AEKey2LongMap.CheckedOpenHashMap(amounts.size()));
        amounts.forEachEntry(change::addTo);
    }

    public long repetitions(long limit) {
        Object[] entries = active.elements();
        for (int i = 0, size = active.size(); i < size && limit > 0; i++) {
            var entry = (Material) entries[i];
            if (entry.delta < 0) limit = Math.min(limit, entry.loss / -entry.delta);
            else if (entry.delta > 0) limit = Math.min(limit, entry.gain / entry.delta);
        }
        return limit;
    }

    // Keep the compressed sequence in the window. A short repeat may be just one part of a longer cycle.
    public void repeat(long extra, AEKey2LongMap inventory, AEKey2LongMap initial, KeyCounter required) {
        Object[] entries = active.elements();
        for (int i = 0, size = active.size(); i < size; i++) {
            var entry = (Material) entries[i];
            if (entry.delta == 0) continue;
            var key = entry.key;
            long shift = KeyAmounts.multiply(key, entry.delta, extra);
            if (shift < 0) {
                long needed = initial.getLong(key) - (entry.low + shift);
                if (needed > required.get(key)) required.set(key, needed);
                entry.low += shift;
                entry.loss += shift;
            } else {
                entry.gain -= shift;
            }
            inventory.addTo(key, shift);
            entry.delta += shift;
        }
        for (var it = Reference2ObjectMaps.fastIterator(allocations); it.hasNext();) {
            var entry = it.next();
            var target = entry.getKey();
            for (var changes = Object2LongMaps.fastIterator(entry.getValue()); changes.hasNext();) {
                var change = changes.next();
                var key = change.getKey();
                long amount = change.getLongValue();
                long added = KeyAmounts.multiply(key, amount, extra);
                target.add(key, added);
                change.setValue(amount + added);
            }
        }
        for (int i = 0; i < crafts.length; i++) crafts[i] *= extra + 1;
        passes = LongMath.saturatedMultiply(passes, extra + 1);
    }

    public void append(CraftingReplayWindow pass, int taskCount) {
        Object[] entries = pass.active.elements();
        for (int i = 0, size = pass.active.size(); i < size; i++) {
            var part = (Material) entries[i];
            var entry = material(part.key);
            entry.delta += part.delta;
            entry.loss = Math.min(entry.loss, part.loss);
            entry.gain = Math.min(entry.gain, part.gain);
            entry.low = Math.min(entry.low, part.low);
        }
        passes = LongMath.saturatedAdd(passes, pass.passes);
        for (int i = 0; i < taskCount; i++) crafts[i] += pass.crafts[i];
        for (var it = Reference2ObjectMaps.fastIterator(pass.allocations); it.hasNext();) {
            var entry = it.next();
            allocated(entry.getKey(), entry.getValue());
        }
    }

    private static class Material {

        final AEKey key;
        boolean active;
        long delta;
        long loss = Long.MAX_VALUE;
        long gain = Long.MAX_VALUE;
        long low = Long.MAX_VALUE;

        Material(AEKey key) {
            this.key = key;
        }

        void reset() {
            active = false;
            delta = 0;
            loss = gain = low = Long.MAX_VALUE;
        }
    }
}
