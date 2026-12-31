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

package com.science.gtnl.common.crafting.quantum.crafting;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import com.gtnllib.utils.LongMath;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;

import it.unimi.dsi.fastutil.objects.Object2LongMap;

public class CraftingPlan {

    private final GenericStack finalOutput;
    private final long bytes;
    private final boolean simulation;
    private final KeyCounter usedItems;
    private final KeyCounter emittedItems;
    private final KeyCounter missingItems;
    private final Object2LongMap<IPatternDetails> patternTimes;
    private final @Nullable Map<IPatternDetails, Map<AEKey, KeyCounter>> variantBudgets;
    // Written by the calculation's successful CPU replay before publishing the plan
    private Map<IPatternDetails, KeyCounter> inputAllocations = Map.of();
    private Map<IPatternDetails, KeyCounter> remainderAllocations = Map.of();
    private @Nullable KeyCounter requiredItems;
    private KeyCounter recursiveReserveTargets = KeyCounter.checked();
    private List<CraftingDispatchOrder.Batch<IPatternDetails>> dispatchOrder = List.of();

    private Map<AEKey, CraftBranchFailure> unavailableReasons = Map.of();

    void recordUnavailableReasons(Map<AEKey, CraftBranchFailure> reasons) {
        var failures = new java.util.HashMap<AEKey, CraftBranchFailure>();
        for (var entry : missingItems) {
            var reason = reasons.get(entry.getKey());
            if (reason != null) failures.put(entry.getKey(), reason);
        }
        unavailableReasons = Map.copyOf(failures);
    }

    public @Nullable CraftBranchFailure unavailableReason(AEKey what) {
        return missingItems.get(what) == 0 ? null : unavailableReasons.get(what);
    }

    public CraftingPlan(GenericStack finalOutput, long bytes, boolean simulation, KeyCounter usedItems,
        KeyCounter emittedItems, KeyCounter missingItems, Object2LongMap<IPatternDetails> patternTimes,
        @Nullable Map<IPatternDetails, Map<AEKey, KeyCounter>> variantBudgets) {
        this.finalOutput = finalOutput;
        this.bytes = bytes;
        this.simulation = simulation || !missingItems.isEmpty();
        this.usedItems = usedItems;
        this.emittedItems = emittedItems;
        this.missingItems = missingItems;
        this.patternTimes = patternTimes;
        this.variantBudgets = variantBudgets;
    }

    public GenericStack finalOutput() {
        return this.finalOutput;
    }

    public long bytes() {
        return this.bytes;
    }

    public boolean simulation() {
        return this.simulation;
    }

    public KeyCounter usedItems() {
        return this.usedItems;
    }

    public KeyCounter emittedItems() {
        return this.emittedItems;
    }

    public void recordRecursiveReserveTargets(KeyCounter targets) {
        this.recursiveReserveTargets = targets;
    }

    KeyCounter recursiveReserveTargets() {
        return this.recursiveReserveTargets;
    }

    public KeyCounter missingItems() {
        return this.missingItems;
    }

    public Object2LongMap<IPatternDetails> patternTimes() {
        return this.patternTimes;
    }

    public void recordDispatchOrder(List<CraftingDispatchOrder.Batch<IPatternDetails>> order) {
        this.dispatchOrder = List.copyOf(order);
    }

    // The cache already owns an immutable list. Java 8's backport of List.copyOf would copy it on every hit.
    void recordCachedDispatchOrder(List<CraftingDispatchOrder.Batch<IPatternDetails>> order) {
        this.dispatchOrder = order;
    }

    public List<CraftingDispatchOrder.Batch<IPatternDetails>> dispatchOrder() {
        return this.dispatchOrder;
    }

    @Nullable
    public Map<IPatternDetails, Map<AEKey, KeyCounter>> variantBudgets() {
        return this.variantBudgets;
    }

    public void recordRequiredItems(KeyCounter required) {
        this.requiredItems = required;
    }

    public @Nullable KeyCounter requiredItems() {
        return this.requiredItems;
    }

    public void recordRemainderAllocations(Map<IPatternDetails, KeyCounter> allocations) {
        this.remainderAllocations = allocations;
    }

    public Map<IPatternDetails, KeyCounter> remainderAllocations() {
        return Collections.unmodifiableMap(this.remainderAllocations);
    }

    public void recordInputAllocations(Map<IPatternDetails, KeyCounter> allocations) {
        this.inputAllocations = allocations;
    }

    public Map<IPatternDetails, KeyCounter> inputAllocations() {
        return this.inputAllocations;
    }

    public CraftingPlan withMissing(KeyCounter missing) {
        var result = new CraftingPlan(
            this.finalOutput,
            this.bytes,
            this.simulation,
            this.usedItems,
            this.emittedItems,
            missing,
            this.patternTimes,
            this.variantBudgets);
        result.unavailableReasons = this.unavailableReasons;
        result.recursiveReserveTargets = this.recursiveReserveTargets;
        result.inputAllocations = this.inputAllocations;
        result.remainderAllocations = this.remainderAllocations;
        result.requiredItems = this.requiredItems;
        result.dispatchOrder = this.dispatchOrder;
        return result;
    }

    /**
     * The same plan with repaired contents.
     */
    public CraftingPlan withContents(KeyCounter usedItems, KeyCounter emittedItems, KeyCounter missingItems,
        Object2LongMap<IPatternDetails> patternTimes) {
        return withContents(
            usedItems,
            emittedItems,
            missingItems,
            patternTimes,
            patternTimes.equals(this.patternTimes) ? this.variantBudgets : null);
    }

    public CraftingPlan withContents(KeyCounter usedItems, KeyCounter emittedItems, KeyCounter missingItems,
        Object2LongMap<IPatternDetails> patternTimes,
        @Nullable Map<IPatternDetails, Map<AEKey, KeyCounter>> variantBudgets) {
        // Additional crafts also need storage; retain the original bound when a repair only reduces crafts.
        double additionalBytes = 0;
        for (var entry : patternTimes.object2LongEntrySet()) {
            long added = entry.getLongValue() - this.patternTimes.getLong(entry.getKey());
            if (added <= 0) continue;
            additionalBytes += added;
            for (var input : entry.getKey()
                .getInputs()) {
                if (input.possibleInputs().length == 0) continue;
                var first = input.possibleInputs()[0];
                additionalBytes += (double) added * first.amount()
                    * input.getMultiplier()
                    / first.what()
                        .getType()
                        .getAmountPerByte()
                    * 8;
            }
        }
        long repairedBytes = LongMath.saturatedAdd(this.bytes, (long) Math.ceil(additionalBytes));
        boolean samePatterns = patternTimes.equals(this.patternTimes);
        var result = new CraftingPlan(
            this.finalOutput,
            repairedBytes,
            !missingItems.isEmpty(),
            usedItems,
            emittedItems,
            missingItems,
            patternTimes,
            variantBudgets);
        result.unavailableReasons = this.unavailableReasons;
        result.recursiveReserveTargets = this.recursiveReserveTargets;
        if (samePatterns) {
            result.inputAllocations = this.inputAllocations;
            result.remainderAllocations = this.remainderAllocations;
            result.dispatchOrder = this.dispatchOrder;
        }
        return result;
    }
}
