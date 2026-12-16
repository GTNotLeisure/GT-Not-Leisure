/*
 * This file is part of Applied Energistics 2.
 * Copyright (c) 2021, TeamAppliedEnergistics, All rights reserved.
 * Applied Energistics 2 is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * Applied Energistics 2 is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 * You should have received a copy of the GNU Lesser General Public License
 * along with Applied Energistics 2. If not, see <http://www.gnu.org/licenses/lgpl>.
 */

package com.science.gtnl.common.crafting.quantum.crafting.inv;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Iterables;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey2LongMap;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingCalculation;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingPlan;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public abstract class CraftingSimulationState implements ICraftingSimulationState {

    /**
     * Partial cache of the parent's items, never modified.
     */
    private final KeyCounter unmodifiedCache;
    /**
     * Partial cache of the parent's items, but modifiable. The different between this cache and the unmodified cache is
     * the items that were injected/extracted.
     */
    private final KeyCounter modifiableCache;
    /**
     * Primary keys whose fuzzy variants have been loaded into the local caches.
     */
    private final ReferenceOpenHashSet<Object> loadedFuzzyGroups;
    private final Object2LongOpenHashMap<IPatternDetails> crafts = new Object2LongOpenHashMap<>(0);
    /**
     * List of items to emit.
     */
    private final KeyCounter emittedItems;
    /**
     * Virtual outputs produced by pseudo patterns during planning. They may satisfy later pseudo-pattern inputs, but do
     * not count as real simulated inventory or as network extraction requirements.
     */
    private final KeyCounter pseudoItems;
    /**
     * Inputs supplied by graph boundaries while previewing a local compatibility unit.
     */
    private final KeyCounter boundaryRequests = KeyCounter.checked();
    private @Nullable Set<AEKey> recordedReads;
    /**
     * Minimum amount of each item that needs to be extracted from the network. This is the maximum of (unmodified -
     * modifiable).
     */
    private final KeyCounter requiredExtract;
    /**
     * Byte count.
     */
    private double bytes = 0;

    protected CraftingSimulationState() {
        this.unmodifiedCache = KeyCounter.checked();
        this.modifiableCache = KeyCounter.checked();
        this.loadedFuzzyGroups = new ReferenceOpenHashSet<>(1);
        this.emittedItems = KeyCounter.checked();
        this.pseudoItems = KeyCounter.checked();
        this.requiredExtract = KeyCounter.checked();
        this.crafts.defaultReturnValue(0);
    }

    public static CraftingPlan buildCraftingPlan(CraftingSimulationState state, CraftingCalculation calculation,
        long calculatedAmount) {
        var plan = new CraftingPlan(
            new GenericStack(calculation.getOutput(), calculatedAmount),
            (long) Math.ceil(state.bytes),
            calculation.isSimulation(),
            state.requiredExtract,
            state.emittedItems,
            calculation.getMissingItems(),
            state.crafts,
            null);
        plan.recordRecursiveReserveTargets(calculation.recursiveReserveTargets());
        return plan;
    }

    protected abstract long simulateExtractParent(AEKey what);

    protected abstract Iterable<AEKey> findFuzzyParent(AEKey input);

    protected void cacheFuzzyParent(AEKey what) {
        for (var key : findFuzzyParent(what)) cacheInherited(key, simulateExtractParent(key));
    }

    protected final void cacheInherited(AEKey key, long amount) {
        modifiableCache.add(key, amount);
        unmodifiedCache.add(key, amount);
    }

    final void copyFuzzyTo(AEKey what, CraftingSimulationState child) {
        cacheFuzzy(what);
        modifiableCache.forEachFuzzy(
            what,
            FuzzyMode.IGNORE_ALL,
            (key, amount) -> { if (amount > 0) child.cacheInherited(key, amount); });
    }

    private void cacheFuzzy(AEKey what) {
        if (!loadedFuzzyGroups.add(what.getPrimaryKey())) {
            return;
        }
        if (this.recordedReads != null) {
            this.recordedReads.add(what);
        }

        cacheFuzzyParent(what);
    }

    @Override
    public void insert(AEKey what, long amount, Actionable mode) {
        cacheFuzzy(what);

        if (mode == Actionable.MODULATE) {
            modifiableCache.add(what, amount);
        }
    }

    private void updateRequiredExtract(AEKey key, long delta) {
        if (delta > 0) {
            long max = Math.max(delta, this.requiredExtract.get(key));
            this.requiredExtract.set(key, max);
        }
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode) {
        cacheFuzzy(what);

        var cachedAmount = modifiableCache.get(what);
        if (cachedAmount == 0) return 0;

        long extracted = Math.min(cachedAmount, amount);
        if (mode == Actionable.MODULATE) {
            modifiableCache.remove(what, extracted);
        }

        if (mode == Actionable.MODULATE) {
            updateRequiredExtract(what, unmodifiedCache.get(what) - modifiableCache.get(what));
        }

        return extracted;
    }

    @Nullable
    @Override
    public Iterable<AEKey> findFuzzyTemplates(AEKey input) {
        if (input == null) return Collections.emptyList();
        cacheFuzzy(input);

        return Iterables.transform(
            Iterables.filter(
                modifiableCache.findFuzzy(input, FuzzyMode.IGNORE_ALL),
                entry -> Objects.requireNonNull(entry)
                    .getLongValue() > 0),
            Object2LongMap.Entry::getKey);
    }

    @Override
    public void emitItems(AEKey what, long amount) {
        this.emittedItems.add(what, amount);
    }

    public void insertPseudo(AEKey what, long amount, Actionable mode) {
        if (mode == Actionable.MODULATE) {
            this.pseudoItems.add(what, amount);
        }
    }

    public void recordBoundaryRequest(AEKey what, long amount) {
        if (amount > 0) this.boundaryRequests.add(what, amount);
    }

    public KeyCounter getBoundaryDemands() {
        var result = KeyCounter.checked();
        result.addAll(this.boundaryRequests);
        return result;
    }

    /**
     * Extracts virtual pseudo outputs. This intentionally does not update requiredExtract because pseudo outputs are
     * never pulled from network storage.
     */
    public long extractPseudo(AEKey what, long amount, Actionable mode) {
        var available = this.pseudoItems.get(what);
        if (available == 0) {
            return 0;
        }

        long extracted = Math.min(available, amount);
        if (mode == Actionable.MODULATE) {
            this.pseudoItems.remove(what, extracted);
        }
        return extracted;
    }

    public double getBytes() {
        return bytes;
    }

    @Override
    public void addBytes(double bytes) {
        this.bytes += bytes;
    }

    @Override
    public void addCrafting(IPatternDetails details, long crafts) {
        this.crafts.put(
            details,
            KeyAmounts.add(
                details.getPrimaryOutput()
                    .what(),
                this.crafts.getLong(details),
                crafts));
    }

    public long getOriginalAmount(AEKey what) {
        cacheFuzzy(what);
        return this.unmodifiedCache.get(what);
    }

    /**
     * Start before using an isolated state whose result may be memoized.
     */
    public void recordInventoryReads() {
        this.recordedReads = new ObjectOpenHashSet<>();
    }

    public InventorySnapshot snapshotInventoryReads() {
        var amounts = KeyCounter.checked();
        amounts.addAll(this.unmodifiedCache);
        return new InventorySnapshot(amounts, List.copyOf(Objects.requireNonNull(this.recordedReads)));
    }

    public void applyDiff(CraftingSimulationState parent) {
        // Check all exact-key changes before modifying the parent. An immediate child commit needs neither a
        // frozen diff nor another inventory/variant index just to hold its deltas.
        this.modifiableCache.forEach((ObjLongConsumer<? super AEKey>) (key1, amount1) -> {
            long delta = amount1 - this.unmodifiedCache.get(key1);
            if (delta < 0 && parent.extract(key1, -delta, Actionable.SIMULATE) != -delta) {
                throw new IllegalStateException("Crafting simulation diff cannot be applied to parent");
            }
        });
        parent.applyRequiredExtract(this.requiredExtract);
        this.modifiableCache.forEach(
            (ObjLongConsumer<? super AEKey>) (key, amount) -> parent
                .applyInventoryDelta(key, amount - this.unmodifiedCache.get(key)));
        parent.boundaryRequests.addAll(this.boundaryRequests);
        parent.applyAdditionalChanges(this.emittedItems, this.pseudoItems, this.crafts, this.bytes);
    }

    public long getRequiredExtractAmount(AEKey what) {
        return this.requiredExtract.get(what);
    }

    public long getAvailableAmount(AEKey what) {
        cacheFuzzy(what);
        return this.modifiableCache.get(what);
    }

    public void applyIndexedResult(AEKey key, long initial, long remaining, long required) {
        cacheFuzzy(key);
        if (remaining < 0 || required < 0 || required > initial || modifiableCache.get(key) != initial) {
            throw new IllegalStateException("Indexed inventory does not match its source");
        }
        if (remaining != initial) modifiableCache.set(key, remaining);
        updateRequiredExtract(key, KeyAmounts.add(key, unmodifiedCache.get(key) - initial, required));
    }

    public long getAvailableNonProducedAmount(AEKey what) {
        cacheFuzzy(what);
        return Math.max(0, this.unmodifiedCache.get(what) - this.requiredExtract.get(what));
    }

    public long returnExtractedForReserve(AEKey what, long amount) {
        cacheFuzzy(what);
        long returned = Math.min(amount, this.requiredExtract.get(what));
        if (returned <= 0) {
            return 0;
        }

        this.requiredExtract.remove(what, returned);
        this.modifiableCache.add(what, returned);
        return returned;
    }

    /**
     * Sum positive per-recipe net output for all requested keys in one pass over the plan.
     * A returned catalyst contributes no net output and must be present before the first craft.
     */
    public void addNetCraftedAmounts(AEKey2LongMap requested) {
        if (requested.isEmpty()) return;
        var produced = new AEKey2LongMap.CheckedOpenHashMap();
        Consumer<GenericStack> collect = output -> {
            if (requested.containsKey(output.what())) produced.addTo(output.what(), output.amount());
        };
        for (var it = Object2LongMaps.fastIterator(crafts); it.hasNext();) {
            var entry = it.next();
            var pattern = entry.getKey();
            pattern.getOutputs()
                .forEach(collect);
            if (produced.isEmpty()) continue;
            for (var input : pattern.getInputs()) {
                var options = input.possibleInputs();
                if (options.length == 0) continue;
                var first = options[0];
                var key = first.what();
                if (produced.containsKey(key))
                    produced.addTo(key, -KeyAmounts.multiply(key, first.amount(), input.getMultiplier()));
            }
            for (var outputs = Object2LongMaps.fastIterator(produced); outputs.hasNext();) {
                var output = outputs.next();
                long net = output.getLongValue();
                if (net > 0)
                    requested.addTo(output.getKey(), KeyAmounts.multiply(output.getKey(), net, entry.getLongValue()));
            }
            produced.clear();
        }
    }

    public void ignore(AEKey stack) {
        cacheFuzzy(stack);
        unmodifiedCache.set(stack, 0);
        modifiableCache.set(stack, 0);
    }

    /**
     * How much of each key this state holds more or less than its parent.
     */
    public KeyCounter getInventoryDelta() {
        var inventoryDelta = KeyCounter.checked();
        modifiableCache.forEach((ObjLongConsumer<? super AEKey>) (key, amount) -> {
            long delta = amount - unmodifiedCache.get(key);
            if (delta != 0) {
                inventoryDelta.add(key, delta);
            }
        });
        return inventoryDelta;
    }

    public CraftingSimulationDiff freezeDiff() {
        return new CraftingSimulationDiff(
            requiredExtract,
            getInventoryDelta(),
            emittedItems,
            pseudoItems,
            crafts,
            bytes);
    }

    void applyDiff(CraftingSimulationDiff diff) {
        applyRequiredExtract(diff.requiredExtract);
        diff.inventoryDelta.forEach(this::applyInventoryDelta);
        applyAdditionalChanges(diff.emittedItems, diff.pseudoItems, diff.crafts, diff.bytes);
    }

    private void applyRequiredExtract(KeyCounter required) {
        // It's important to apply this here to ensure that the extract below doesn't make us count some stacks twice.
        // To compute the new parent max difference during the processing of the child's queries:
        // Take current parent difference, and add required extract (= max difference observed in the child).
        required.forEach((ObjLongConsumer<? super AEKey>) (key, amount) -> {
            // To compute the new parent max difference during the processing of the child's queries:
            // Take current parent difference, and add required extract (= max difference observed in the child).
            long delta = KeyAmounts.add(key, this.unmodifiedCache.get(key) - this.modifiableCache.get(key), amount);
            this.updateRequiredExtract(key, delta);
        });
    }

    private void applyInventoryDelta(AEKey key, long delta) {
        if (delta > 0) {
            this.insert(key, delta, Actionable.MODULATE);
        } else if (delta < 0) {
            if (this.extract(key, -delta, Actionable.MODULATE) != -delta) {
                throw new IllegalStateException("Failed to extract from parent. This is a bug!");
            }
        }
    }

    private void applyAdditionalChanges(KeyCounter emitted, KeyCounter pseudo,
        Object2LongMap<IPatternDetails> addedCrafts, double addedBytes) {
        emitted.forEach(this::emitItems);

        pseudo.forEach((entryKey, entryAmount) -> this.insertPseudo(entryKey, entryAmount, Actionable.MODULATE));

        this.addBytes(addedBytes);

        for (Object2LongMap.Entry<IPatternDetails> entry : addedCrafts.object2LongEntrySet()) {
            this.addCrafting(entry.getKey(), entry.getLongValue());
        }
    }

    /**
     * Inventory assumptions, including absent keys and newly appearing fuzzy variants.
     */
    public static class InventorySnapshot {

        private final KeyCounter amounts;
        private final List<AEKey> probes;

        private InventorySnapshot(KeyCounter amounts, List<AEKey> probes) {
            this.amounts = amounts;
            this.probes = probes;
        }

        public boolean matches(CraftingSimulationState inventory) {
            for (var entry : this.amounts) {
                if (inventory.getAvailableAmount(entry.getKey()) != entry.getLongValue()) return false;
            }
            for (int i = 0; i < this.probes.size(); i++) {
                var probe = this.probes.get(i);
                for (var key : Objects.requireNonNull(inventory.findFuzzyTemplates(probe))) {
                    if (inventory.getAvailableAmount(key) != this.amounts.get(key)) return false;
                }
            }
            return true;
        }
    }

    public Object2LongMap<IPatternDetails> getCrafts() {
        return crafts;
    }

    public KeyCounter getExtractedItems() {
        return requiredExtract;
    }

    // 新增 getter：供 MemoRecorder 录制副作用
    public KeyCounter getEmittedItems() {
        return emittedItems;
    }

    public KeyCounter getPseudoItems() {
        return pseudoItems;
    }

    public KeyCounter getModifiableCache() {
        return modifiableCache;
    }
}
