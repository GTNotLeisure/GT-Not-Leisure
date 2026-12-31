/*
 * This file is part of Applied Energistics 2.
 * Copyright (c) 2013 - 2014, AlgorithmX2, All rights reserved.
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

import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.world.World;

import org.jetbrains.annotations.Nullable;

import com.google.common.base.Stopwatch;
import com.gtnllib.utils.LongMath;
import com.science.gtnl.common.crafting.quantum.api.crafting.IAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.networking.crafting.ICraftingService;
import com.science.gtnl.common.crafting.quantum.api.networking.storage.IStorageService;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey2LongMap;
import com.science.gtnl.common.crafting.quantum.api.stacks.AmountOverflowException;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;
import com.science.gtnl.common.crafting.quantum.core.AEConfig;
import com.science.gtnl.common.crafting.quantum.core.AELog;
import com.science.gtnl.common.crafting.quantum.core.localization.PlayerMessages;
import com.science.gtnl.common.crafting.quantum.crafting.execution.InputTemplate;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraph;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraphEdge;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraphNode;
import com.science.gtnl.common.crafting.quantum.crafting.graph.GraphBuilder;
import com.science.gtnl.common.crafting.quantum.crafting.graph.GraphExecutor;
import com.science.gtnl.common.crafting.quantum.crafting.graph.LocalBoundaryChanged;
import com.science.gtnl.common.crafting.quantum.crafting.graph.LocalComponentPlan;
import com.science.gtnl.common.crafting.quantum.crafting.graph.LocalGraphPlanner;
import com.science.gtnl.common.crafting.quantum.crafting.graph.LocalPatternPlan;
import com.science.gtnl.common.crafting.quantum.crafting.inv.ChildCraftingSimulationState;
import com.science.gtnl.common.crafting.quantum.crafting.inv.CraftingSimulationState;
import com.science.gtnl.common.crafting.quantum.crafting.inv.NetworkCraftingSimulationState;
import com.science.gtnl.common.crafting.quantum.hooks.ticking.TickHandler;

import appeng.api.config.Actionable;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public class CraftingCalculation {

    private final String requesterName;
    public final ICraftingService craftingService;
    private final NetworkCraftingSimulationState networkInv;
    private final World level;
    private KeyCounter missing = KeyCounter.checked();
    private final KeyCounter recursiveMissingSeeds = KeyCounter.checked();
    private final Object monitor = new Object();
    private final @Nullable CraftingPerformanceLog performanceLog;
    private final Stopwatch watch = Stopwatch.createUnstarted();
    private @Nullable CraftingTreeNode tree;
    private final AEKey output;
    private final ObjectArrayList<AEKey> requestStack = new ObjectArrayList<>();
    private final ObjectArrayList<AEKey> availabilityStack = new ObjectArrayList<>();
    private final ObjectArrayList<CraftingTreeProcess> processStack = new ObjectArrayList<>();
    private final IntArrayList processHashPrefixes = new IntArrayList();
    private final IntArrayList processHashPowers = new IntArrayList();
    private final Reference2LongOpenHashMap<IPatternDetails> minimumPatternCrafts = new Reference2LongOpenHashMap<>();
    private final AEKey2LongMap boundaryCapacities = new AEKey2LongMap.OpenHashMap();
    private @Nullable Object2ObjectOpenHashMap<AEKey, CraftBranchFailure> unavailableReasons;
    private @Nullable AEKey stalledMaterial;
    private long localOperations;
    private long localOperationLimit;
    private final Map<AEKey, ObjectList<IPatternDetails>> patternCache = new Object2ObjectOpenHashMap<>();
    private final Map<IPatternDetails, AEKey2LongMap> expandedPatternNetOutputCache = new Reference2ObjectOpenHashMap<>();
    private final Map<IPatternDetails, AEKey2LongMap> patternOutputCountCache = new Reference2ObjectOpenHashMap<>();
    private final Map<IPatternDetails, AEKey2LongMap> patternInputCountCache = new Reference2ObjectOpenHashMap<>();
    private final Map<IPatternDetails, Map<AEKey, RecursivePatternBatch>> recursivePatternBatchCache = new Reference2ObjectOpenHashMap<>();
    private final Reference2BooleanOpenHashMap<IPatternDetails> positiveRecursiveNetCache = new Reference2BooleanOpenHashMap<>();
    private final Map<RecursiveNetKey, RecursiveNet> recursiveNetCache = new Object2ObjectOpenHashMap<>();
    private final RecursiveNetKey recursiveNetLookup = RecursiveNetKey.mutableProbe();
    private final ObjectPool<RecursiveNetKey> recursiveNetKeyPool = new ObjectPool<>(RecursiveNetKey::new, 100);
    private final Map<IPatternDetails, CraftingPatternStructure> patternStructures = new Reference2ObjectOpenHashMap<>();
    private final Map<IAssemblerPattern, CraftingAssemblerSimulation> assemblerSimulations = new Reference2ObjectOpenHashMap<>();
    // Plans the crafting CPU was already shown to run, which need no repair
    private final Set<CraftingPlan> plansKnownToRun = new ReferenceOpenHashSet<>();
    private final Set<AEKey> realSeededRecursiveRequests = new ObjectOpenHashSet<>();
    private final Set<AEKey> realRecursiveSeeds = new ObjectOpenHashSet<>();
    private final Set<AEKey> realSeededRecursiveKeys = new ObjectOpenHashSet<>();
    private final Set<AEKey> recursiveFinalOutputInputs = new ObjectOpenHashSet<>();
    private final KeyCounter recursiveReserveCandidates = KeyCounter.checked();
    private @Nullable CraftingGraph graph;
    private final long cacheRevision;
    private @Nullable CraftingGraph graphToCache;
    private @Nullable Set<AEKey> cachedMaterialKeys;
    private final long recursiveIngredientReserveAmount;
    // The initially requested amount of "output", may be reduced depending on the strategy used
    private final long requestedAmount;
    private final long craftingSessionEpoch;
    private final List<CraftAttempt> attempts = AELog.isCraftingLogEnabled() ? new ObjectArrayList<>() : null;
    private boolean simulate = false;
    private boolean allowMissing = false;
    private int missingSuppression = 0;
    private boolean running = false;
    private static final int MAX_GRAPH_REPLANS = 256;
    private static final int ALTERNATIVE_ROUNDS = 4;
    private static final int PARTIAL_ALTERNATIVE_ATTEMPTS = 16;
    private static final int LEGACY_FALLBACK_STEPS = 20_000;
    private long fallbackDeadline = Long.MAX_VALUE;
    private int fallbackSteps;
    private long limitDeadline = Long.MAX_VALUE;
    private int limitChecks;
    private boolean limitExceeded;
    private boolean tryingAlternatives;
    private static final ThreadLocal<CraftingCalculation> CURRENT = new ThreadLocal<>();
    @Nullable
    private Runnable steppingThreadTask;
    private boolean done = false;
    private boolean cancelled = false;
    @Nullable
    private Thread workerThread;
    private int time = 5;
    private int incTime = Integer.MAX_VALUE;
    private int maxRequestDepth = 0;
    private long intermediateFinalOutputAmount = 0;
    private int recursiveMissingSeedSuppression = 0;
    @Nullable
    private KeyCounter reserveProtectedMissingSeeds = null;
    private boolean applyingRecursiveIngredientReserve = false;
    private boolean recursiveReserveBlockedByMissingSeed = false;
    private boolean localUnitMode = false;
    private @Nullable Set<AEKey> localUnitScope;
    private @Nullable AEKey localProducedOutput;

    public CraftingCalculation(World level, ICraftingService craftingService, IStorageService storage,
        String requesterName, GenericStack output) {
        this.level = level;
        this.output = output.what();
        this.requestedAmount = output.amount();
        this.craftingSessionEpoch = TickHandler.instance()
            .getCraftingSessionEpoch();
        this.requesterName = requesterName;
        this.performanceLog = AEConfig.instance()
            .isCraftingPerformanceLogEnabled() ? new CraftingPerformanceLog() : null;

        this.craftingService = craftingService;
        // Decide before taking the inventory snapshot. Local producers can change both the graph and its keys.
        this.cacheRevision = craftingService.getGraphCacheRevision();
        this.networkInv = createNetworkInventory(storage);
        this.recursiveIngredientReserveAmount = Math.max(0, craftingService.getRecursiveIngredientReserveAmount());
        this.processHashPrefixes.add(0);
        this.processHashPowers.add(1);

    }

    private boolean canShareCaches() {
        return this.cacheRevision != ICraftingService.UNCACHED_REVISION;
    }

    private boolean matchesRequest(CraftingGraph graph) {
        if (graph.cacheRevision() != this.cacheRevision) return false;
        var closure = graph.getMaterialClosure();
        return closure == null || closure.matchesVariants(this);
    }

    /**
     * Copies only the keys of the cached graph when there is one for the output, the whole inventory otherwise. A graph
     * built without the alternative patterns of its keys cannot tell what the legacy tree reads.
     */
    private NetworkCraftingSimulationState createNetworkInventory(IStorageService storage) {
        if (canShareCaches() && storage.getInventorySize() > NetworkCraftingSimulationState.SNAPSHOT_SUBSET_THRESHOLD) {
            var graph = this.craftingService.peekCachedGraph(this.output);
            if (graph != null && !matchesRequest(graph)) graph = null;
            if (graph != null && graph.getMaterialClosure() != null) {
                var closure = graph.getMaterialClosure();
                var keys = closure.keys();
                if (keys.size() < storage.getInventorySize()) {
                    var stock = storage.copyInventory(keys, closure.fuzzyKeysOf(keys));
                    var snapshot = new NetworkCraftingSimulationState(stock);
                    recordPerformanceCount("inventorySnapshotKeys", snapshot.getSnapshotEntryCount());
                    return snapshot;
                }
            }
            if (graph != null && !graph.hasAlternatives()) {
                var keys = graph.getSnapshotKeys();
                if (keys.size() < storage.getInventorySize()) {
                    var fuzzyKeys = new ObjectOpenHashSet<AEKey>();
                    fuzzyKeys.addAll(keys);
                    fuzzyKeys.retainAll(graph.getFuzzyKeys());
                    var subset = new NetworkCraftingSimulationState(storage.copyInventory(keys, fuzzyKeys));
                    recordPerformanceCount("inventorySnapshotKeys", subset.getSnapshotEntryCount());
                    return subset;
                }
            }
        }
        var snapshot = new NetworkCraftingSimulationState(storage.copyInventory());
        recordPerformanceCount("inventorySnapshotKeys", snapshot.getSnapshotEntryCount());
        return snapshot;
    }

    private CraftingTreeNode getOrCreateLegacyTree() {
        var result = this.tree;
        if (result != null) {
            return result;
        }

        if (isPerformanceTrackingEnabled()) {
            long treeStart = System.nanoTime();
            result = new CraftingTreeNode(this.craftingService, this, this.output, 1, null, -1);
            recordPerformanceStage("construct-tree", System.nanoTime() - treeStart);

            long preloadStart = System.nanoTime();
            preloadPatternCache(this.output);
            recordPerformanceStage("preload-pattern-cache", System.nanoTime() - preloadStart);
        } else {
            result = new CraftingTreeNode(this.craftingService, this, this.output, 1, null, -1);
            preloadPatternCache(this.output);
        }
        this.tree = result;
        return result;
    }

    private void preloadPatternCache(AEKey what) {
        var patterns = getCraftingFor(what);
        for (int i = 0, size = patterns.size(); i < size; i++) {
            var pattern = patterns.get(i);
            var inputs = pattern.getInputs();
            for (var input : inputs) {
                var possibleInputs = input.possibleInputs();
                for (var possible : possibleInputs) {
                    getCraftingFor(possible.what());
                }
            }
        }
    }

    private long getPatternOutputCount(IPatternDetails pattern, AEKey what) {
        var outputsByKey = this.patternOutputCountCache
            .computeIfAbsent(pattern, ignored -> new AEKey2LongMap.OpenHashMap());
        return outputsByKey.computeIfAbsent(what, key -> computePatternOutputCount(pattern, (AEKey) key));
    }

    private static long computePatternOutputCount(IPatternDetails pattern, AEKey what) {
        long total = 0;
        var outputs = pattern.getOutputs();
        if (outputs instanceof RandomAccess) {
            for (int i = 0, size = outputs.size(); i < size; i++) {
                var output = outputs.get(i);
                if (what.matches(output)) {
                    total = KeyAmounts.add(what, total, output.amount());
                }
            }
        } else {
            for (var output : outputs) {
                if (what.matches(output)) {
                    total = KeyAmounts.add(what, total, output.amount());
                }
            }
        }
        return total;
    }

    private long getPatternInputCount(IPatternDetails pattern, AEKey what) {
        var inputsByKey = this.patternInputCountCache
            .computeIfAbsent(pattern, ignored -> new AEKey2LongMap.OpenHashMap());
        return inputsByKey.computeIfAbsent(what, key -> computePatternInputCount(pattern, (AEKey) key));
    }

    private static long computePatternInputCount(IPatternDetails pattern, AEKey what) {
        long total = 0;
        for (var input : pattern.getInputs()) {
            var possibleInputs = input.possibleInputs();
            for (var possibleInput : possibleInputs) {
                if (what.matches(possibleInput)) {
                    total = KeyAmounts
                        .add(what, total, KeyAmounts.multiply(what, possibleInput.amount(), input.getMultiplier()));
                    break;
                }
            }
        }
        return total;
    }

    private static void accumulatePatternNet(KeyCounter netByKey, IPatternDetails pattern) {
        accumulatePatternNet(netByKey, pattern, 1);
    }

    private static void accumulatePatternNet(KeyCounter netByKey, IPatternDetails pattern, long times) {
        accumulatePatternNet(netByKey, null, pattern, times);
    }

    private static void accumulatePatternNet(KeyCounter netByKey, @Nullable Collection<AEKey> inputKeys,
        IPatternDetails pattern, long times) {
        var outputs = pattern.getOutputs();
        if (outputs instanceof RandomAccess) {
            for (int i = 0, size = outputs.size(); i < size; i++) {
                var output = outputs.get(i);
                netByKey.add(output.what(), KeyAmounts.multiply(output.what(), output.amount(), times));
            }
        } else {
            for (var output : outputs) {
                netByKey.add(output.what(), KeyAmounts.multiply(output.what(), output.amount(), times));
            }
        }

        for (var input : pattern.getInputs()) {
            var possibleInputs = input.possibleInputs();
            if (possibleInputs.length == 0) {
                continue;
            }
            var primaryInput = possibleInputs[0];
            var inputKey = primaryInput.what();
            long inputAmount = KeyAmounts
                .multiply(inputKey, primaryInput.amount(), KeyAmounts.multiply(inputKey, input.getMultiplier(), times));
            netByKey.add(inputKey, KeyAmounts.subtract(inputKey, 0, inputAmount));
            if (inputKeys != null) {
                inputKeys.add(inputKey);
            }
        }
    }

    private static long divideCeil(long dividend, long divisor) {
        long quotient = dividend / divisor;
        if (dividend % divisor == 0) {
            return quotient;
        }
        return quotient + 1;
    }

    void unavailable(AEKey what, long amount, @Nullable CraftBranchFailure reason) {
        if (reason != null) {
            if (unavailableReasons == null) unavailableReasons = new Object2ObjectOpenHashMap<>();
            unavailableReasons.put(what, reason);
        }
        missing.add(what, amount);
    }

    @Nullable
    CraftBranchFailure unavailableReason(AEKey what) {
        return unavailableReasons == null ? null : unavailableReasons.get(what);
    }

    public void addMissing(AEKey what, long amount) {
        if (this.realSeededRecursiveKeys.contains(what) || this.realRecursiveSeeds.contains(what)
            || hasRealSeededRecursiveRequestFor(what)) {
            return;
        }
        missing.add(what, amount);
    }

    @Nullable
    CraftingPatternStructure patternStructure(IPatternDetails pattern) {
        if (!pattern.supportsStaticExecution()) return null;
        if (this.patternStructures.containsKey(pattern)) return this.patternStructures.get(pattern);
        var cache = executionCache();
        CraftingPatternStructure structure;
        try {
            structure = cache == null ? CraftingPatternStructure.capture(pattern) : cache.patternStructure(pattern);
        } catch (ArithmeticException speculativeOverflow) {
            structure = null;
        }
        this.patternStructures.put(pattern, structure);
        return structure;
    }

    @Nullable
    CraftingExecutionCache executionCache() {
        return canShareCaches() ? this.craftingService.getExecutionCache() : null;
    }

    long executionSession() {
        return this.craftingSessionEpoch;
    }

    public CraftingAssemblerSimulation assemblerSimulation(IAssemblerPattern pattern) {
        return this.assemblerSimulations.computeIfAbsent(pattern, p -> new CraftingAssemblerSimulation(p, this.level));
    }

    /**
     * Candidate discovery only. The compactor accounts for actual amounts and the CPU verifies the final schedule.
     */
    public ChildCraftingSimulationState repairCandidates(CraftingPlan plan) {
        var candidates = new ChildCraftingSimulationState(networkInv);
        // Boundary-only entries do not participate in fuzzy lookup. Insert into a private child,
        // saturating gross production because intermediates can exceed the final net amount.
        ObjLongConsumer<AEKey> supply = (key, amount) -> candidates
            .insert(key, Math.min(amount, Long.MAX_VALUE - candidates.getAvailableAmount(key)), Actionable.MODULATE);
        plan.emittedItems()
            .forEach(supply);
        plan.missingItems()
            .forEach(supply);
        for (var it = Object2LongMaps.fastIterator(plan.patternTimes()); it.hasNext();) {
            var entry = it.next();
            var pattern = entry.getKey();
            long times = entry.getLongValue();
            CollectionLoops.forEach(
                pattern.getOutputs(),
                output -> supply.accept(output.what(), LongMath.saturatedMultiply(output.amount(), times)));
        }
        for (var returned : plan.remainderAllocations()
            .values()) returned.forEach(supply);
        return candidates;
    }

    public Comparator<IPatternDetails> getCpuTaskComparator() {
        return this.craftingService.getCpuTaskComparator();
    }

    public ObjectList<IPatternDetails> getCraftingFor(AEKey what) {
        return this.patternCache.computeIfAbsent(what, key -> {
            var patterns = this.craftingService.getCraftingFor(key);
            if (patterns instanceof ObjectList<IPatternDetails>sorted && sorted instanceof RandomAccess) return sorted;
            return new ObjectArrayList<>(patterns);
        });
    }

    public Set<IPatternDetails> getMissingProducers(KeyCounter missing) {
        // A graph hit skips the lookups that normally populate patternCache. Restore them only if repair
        // needs to find a secondary output whose primary product may already have been in stock.
        if (this.cachedMaterialKeys != null) {
            for (var key : this.cachedMaterialKeys) getCraftingFor(key);
            this.cachedMaterialKeys = null;
        }
        var result = new ObjectOpenHashSet<IPatternDetails>();
        for (var entry : missing) {
            if (entry.getLongValue() > 0) result.addAll(getCraftingFor(entry.getKey()));
        }
        // Providers index primary outputs. Reuse the recipes already visited in this request's material closure
        // to find useful byproducts, including a producer skipped because its primary output was in stock.
        for (var patterns : this.patternCache.values()) {
            for (var pattern : patterns) {
                if (makesAny(pattern, missing)) result.add(pattern);
            }
        }
        return result;
    }

    private static boolean makesAny(IPatternDetails pattern, KeyCounter missing) {
        for (var output : pattern.getOutputs()) {
            if (missing.get(output.what()) > 0) return true;
        }
        for (var input : pattern.getInputs()) {
            for (var possible : input.possibleInputs()) {
                var container = input.getRemainingKey(possible.what());
                if (container != null && missing.get(container) > 0) return true;
            }
        }
        return false;
    }

    public boolean canEmitFor(AEKey what) {
        return this.craftingService.canEmitFor(what);
    }

    @Nullable
    public AEKey getFuzzyCraftable(AEKey what) {
        return getFuzzyCraftable(what, any -> true);
    }

    @Nullable
    public AEKey getFuzzyCraftable(AEKey what, Predicate<AEKey> filter) {
        return this.craftingService.getFuzzyCraftable(what, filter);
    }

    boolean isLocalProducedOutput(AEKey key) {
        return key.equals(this.localProducedOutput);
    }

    private void addLocalInputs(Set<AEKey> scope, IPatternDetails pattern) {
        for (var input : pattern.getInputs()) {
            for (var option : input.possibleInputs()) scope.add(option.what());
        }
        for (var output : pattern.getOutputs()) scope.add(output.what());
        if (pattern instanceof IAssemblerPattern assembler) {
            var remainders = assemblerSimulation(assembler).defaultRemainders();
            if (remainders != null) for (var remainder : remainders) scope.add(remainder.getKey());
        }
    }

    public LocalPatternPlan previewLocalUnit(AEKey what, List<IPatternDetails> candidates, long requestedAmount,
        Set<AEKey> scope, CraftingSimulationState parent) throws InterruptedException, CraftBranchFailure {
        if (candidates.isEmpty()) throw CraftBranchFailure.diagnosed(
            what,
            requestedAmount,
            PlayerMessages.CraftingNoPatternCandidates,
            "stage=previewLocalUnit, key=" + what.toTag());
        var fixed = previewFixedAlternatives(what, candidates, requestedAmount, parent);
        if (fixed != null) return fixed;
        var localInventory = new ChildCraftingSimulationState(parent);
        var previousPatterns = this.patternCache.put(what, new ObjectArrayList<>(candidates));
        var previousOutput = this.localProducedOutput;
        this.localProducedOutput = what;
        var localScope = new ObjectOpenHashSet<>(scope);
        for (var candidate : candidates) addLocalInputs(localScope, candidate);
        try (var context = enterLocalUnit(localScope)) {
            var root = new CraftingTreeNode(this.craftingService, this, what, 1, null, -1);
            root.request(localInventory, requestedAmount, null);
            localInventory.insert(what, requestedAmount, Actionable.MODULATE);
            var preferred = candidates.getFirst();
            return new LocalPatternPlan(
                preferred,
                localInventory.getCrafts()
                    .getLong(preferred),
                requestedAmount,
                localInventory.getBoundaryDemands(),
                localInventory.freezeDiff(),
                context.calculationDelta());
        } finally {
            this.localProducedOutput = previousOutput;
            if (previousPatterns == null) this.patternCache.remove(what);
            else this.patternCache.put(what, previousPatterns);
        }
    }

    private @Nullable LocalPatternPlan previewFixedAlternatives(AEKey what, List<IPatternDetails> candidates,
        long requested, CraftingSimulationState parent) throws InterruptedException {
        var node = this.graph == null ? null : this.graph.getNodeFor(what);
        if (node != null && this.graph.getTopology()
            .isCyclic(node)) return null;
        var byproducts = new ObjectOpenHashSet<AEKey>();
        var shapes = new ObjectArrayList<CraftingPatternStructure>(candidates.size());
        for (var pattern : candidates) {
            var shape = patternStructure(pattern);
            if (shape == null || shape.produced.get(what) <= 0) return null;
            shapes.add(shape);
            for (var output : pattern.getOutputs()) if (!output.what()
                .equals(what)) byproducts.add(output.what());
        }
        for (var shape : shapes) {
            for (var input : shape.inputs) {
                if (input.getKey()
                    .equals(what) || byproducts.contains(input.getKey())) return null;
            }
        }
        var marker = createCalculationMarker();
        var inventory = new ChildCraftingSimulationState(parent);
        var used = KeyCounter.checked();
        long remaining = requested;
        int count = candidates.size();
        for (int index = 0; index <= count && remaining > 0; index++) {
            handlePausing();
            int selected = index == count ? 0 : index;
            var pattern = candidates.get(selected);
            var shape = shapes.get(selected);
            long made = shape.produced.get(what);
            long crafts = divideCeil(remaining, made);
            if (index == 0) {
                for (var input : shape.inputs) KeyAmounts.multiply(input.getKey(), input.getLongValue(), crafts);
                for (var output : shape.produced) KeyAmounts.multiply(output.getKey(), output.getLongValue(), crafts);
            }
            if (index < count) {
                for (var input : shape.inputs) {
                    long capacity = Math
                        .max(parent.getAvailableAmount(input.getKey()), boundaryCapacity(input.getKey(), null));
                    crafts = Math.min(crafts, Math.max(0, capacity - used.get(input.getKey())) / input.getLongValue());
                }
            }
            if (crafts <= 0) continue;
            for (var input : shape.inputs) {
                used.add(input.getKey(), KeyAmounts.multiply(input.getKey(), input.getLongValue(), crafts));
            }
            for (var output : shape.produced) {
                long amount = KeyAmounts.multiply(output.getKey(), output.getLongValue(), crafts);
                inventory.insert(output.getKey(), amount, Actionable.MODULATE);
            }
            inventory.addCrafting(pattern, crafts);
            inventory.addBytes(crafts);
            remaining -= Math.min(remaining, KeyAmounts.multiply(what, crafts, made));
        }
        inventory.addStackBytes(what, 1, requested);
        var preferred = candidates.getFirst();
        return new LocalPatternPlan(
            preferred,
            inventory.getCrafts()
                .getLong(preferred),
            requested,
            used,
            inventory.freezeDiff(),
            createCalculationDelta(marker));
    }

    private long boundaryCapacity(AEKey key, @Nullable Set<AEKey> visiting) throws InterruptedException {
        long cached = this.boundaryCapacities.getLong(key);
        if (cached != 0 || this.boundaryCapacities.containsKey(key)) return cached;
        handlePausing();
        long stocked = getNetworkAmount(key);
        if (visiting == null) visiting = new ObjectOpenHashSet<>();
        if (!visiting.add(key)) return stocked;
        long capacity = stocked;
        if (canEmitFor(key)) {
            capacity = Long.MAX_VALUE;
        } else {
            var patterns = getCraftingFor(key);
            Object[] elements = patterns instanceof ObjectArrayList<?>list ? list.elements() : null;
            for (int i = 0, size = patterns.size(); i < size; i++) {
                var pattern = elements == null ? patterns.get(i) : (IPatternDetails) elements[i];
                if (pattern instanceof IAssemblerPattern assembler
                    && !assemblerSimulation(assembler).hasFixedResultWithoutRemainders()) {
                    capacity = Long.MAX_VALUE;
                    break;
                }
                if (CraftingTreeProcess.emptyInputSlot(pattern) >= 0) continue;
                long made = getPatternOutputCount(pattern, key);
                if (made <= 0) continue;
                long times = Long.MAX_VALUE, feedback = 0;
                for (var input : pattern.getInputs()) {
                    var options = input.possibleInputs();
                    long templates;
                    if (options.length == 1) {
                        var option = options[0];
                        if (option.what()
                            .equals(key)) {
                            feedback = KeyAmounts
                                .add(key, feedback, KeyAmounts.multiply(key, option.amount(), input.getMultiplier()));
                            continue;
                        }
                        templates = boundaryCapacity(option.what(), visiting) / option.amount();
                    } else {
                        templates = 0;
                        var seen = new ObjectOpenHashSet<AEKey>();
                        for (var option : options) if (seen.add(option.what())) templates = LongMath
                            .saturatedAdd(templates, boundaryCapacity(option.what(), visiting) / option.amount());
                    }
                    times = Math.min(times, templates / input.getMultiplier());
                }
                if (feedback > 0) {
                    if (stocked < feedback || made <= feedback) times = 0;
                    made = Math.max(0, made - feedback);
                }
                capacity = LongMath.saturatedAdd(capacity, LongMath.saturatedMultiply(times, made));
            }
        }
        visiting.remove(key);
        this.boundaryCapacities.put(key, capacity);
        return capacity;
    }

    public LocalComponentPlan previewLocalComponent(List<CraftingGraphNode> nodes, CraftingSimulationState parent)
        throws InterruptedException, CraftBranchFailure {
        return previewLocalComponent(nodes, null, 0, parent);
    }

    private LocalComponentPlan previewLocalComponent(List<CraftingGraphNode> nodes,
        @Nullable CraftingGraphNode requestedNode, long requestedAmount, CraftingSimulationState parent)
        throws InterruptedException, CraftBranchFailure {
        var scope = new ObjectOpenHashSet<AEKey>();
        var previousPatterns = new Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>>();
        for (var node : nodes) {
            scope.add(node.getWhat());
            if (node.isLocalUnit()) {
                for (var candidate : node.getPatternCandidates()) addLocalInputs(scope, candidate);
            }
            if (node.getPattern() != null) {
                previousPatterns.put(
                    node.getWhat(),
                    this.patternCache.put(node.getWhat(), new ObjectArrayList<>(node.getPatternCandidates())));
            }
        }
        var localInventory = new ChildCraftingSimulationState(parent);
        var deliveries = KeyCounter.checked();
        try (var context = enterLocalUnit(scope)) {
            for (var node : nodes) {
                long demand = requestedNode == null ? node.getDemandAmount()
                    : node == requestedNode ? requestedAmount : 0;
                if (demand <= 0 || node.getPattern() == null) continue;
                var root = new CraftingTreeNode(this.craftingService, this, node.getWhat(), 1, null, -1);
                root.request(localInventory, demand, null);
                deliveries.add(node.getWhat(), demand);
            }
            // Tree requests consume their delivered outputs. Reserve all deliveries before exposing them to consumers.
            deliveries.forEach((key, amount) -> localInventory.insert(key, amount, Actionable.MODULATE));
            var entries = new ObjectArrayList<LocalComponentPlan.Entry>();
            var remainingCrafts = new Reference2ObjectOpenHashMap<IPatternDetails, Long>();
            localInventory.getCrafts()
                .forEach((pattern, times) -> remainingCrafts.put(pattern, times));
            for (int i = 0; i < nodes.size(); i++) {
                var node = nodes.get(i);
                for (var candidate : node.getPatternCandidates()) {
                    var times = remainingCrafts.remove(candidate);
                    if (times != null && times > 0) entries.add(new LocalComponentPlan.Entry(i, candidate, times));
                }
            }
            return new LocalComponentPlan(
                entries,
                localInventory.getBoundaryDemands(),
                localInventory.freezeDiff(),
                context.calculationDelta());
        } finally {
            previousPatterns.forEach((key, patterns) -> {
                if (patterns == null) this.patternCache.remove(key);
                else this.patternCache.put(key, patterns);
            });
        }
    }

    public List<InputTemplate> collectValidTemplates(Iterable<InputTemplate> templates) {
        ObjectArrayList<InputTemplate> collected = null;
        for (var template : templates) {
            if (collected == null) collected = new ObjectArrayList<>(1);
            collected.add(template);
        }
        return collected == null ? List.of() : collected;
    }

    public CraftingPlan run() throws InterruptedException {
        this.workerThread = Thread.currentThread();
        long limit = AEConfig.instance()
            .getCalculationLimitNanos();
        if (limit > 0) {
            this.limitDeadline = LongMath.saturatedAdd(workerTime(), limit);
        }
        CURRENT.set(this);
        try {
            startPerformanceListener();
            if (!TickHandler.instance()
                .registerCraftingSimulation(this.level, this, this.craftingSessionEpoch)) {
                throw new InterruptedException("Crafting calculation session is closed");
            }
            this.handlePausing();

            CraftingPlan plan;
            long computeStart = System.nanoTime();
            try {
                if (isPerformanceTrackingEnabled()) {
                    plan = timed("compute-plan", this::computePlan);
                } else {
                    plan = computePlan();
                }
            } finally {
                finishPerformanceListener(System.nanoTime() - computeStart);
            }
            // The legacy tree overshoots on cycles spanning several patterns
            if (plan != null) {
                plan = repairPlan(plan);
            }
            if (!TickHandler.instance()
                .isCurrentSession(this.craftingSessionEpoch)) {
                throw new InterruptedException("Crafting calculation session is closed");
            }
            if (plan != null && unavailableReasons != null) plan.recordUnavailableReasons(unavailableReasons);
            this.logCraftingJob(plan);
            // Repair still consults the mutable graph. Only release the original graph after its last use.
            if (this.graphToCache != null) this.craftingService.putCachedGraph(this.output, this.graphToCache);
            return plan;
        } catch (InterruptedException ex) {
            Thread.currentThread()
                .interrupt();
            throw ex;
        } catch (AmountOverflowException overflow) {
            AELog.info(
                "Crafting quantity overflow: output=%s requested=%d material=%s amount=%s limit=%d",
                this.output,
                this.requestedAmount,
                overflow.getKey(),
                overflow.getAmount(),
                Long.MAX_VALUE);
            throw new CraftingAmountOverflow(overflow);
        } catch (CraftingCalculationFailure ex) {
            if (ex.getCause() != null) AELog.info(ex, "Failed to plan quantum crafting branch");
            throw ex;
        } catch (Exception ex) {
            AELog.info(ex, "Exception during crafting calculation.");
            throw new RuntimeException(ex);
        } finally {
            this.finish();
            this.workerThread = null;
            CURRENT.remove();
        }
    }

    private CraftingPlan repairPlan(CraftingPlan plan) throws InterruptedException {
        KeyCounter boundedStock = null;
        KeyCounter shortages = null;
        for (var entry : plan.usedItems()) {
            long available = getNetworkAmount(entry.getKey());
            if (entry.getLongValue() <= available) continue;
            if (boundedStock == null) {
                boundedStock = KeyCounter.checked();
                boundedStock.addAll(plan.usedItems());
                shortages = KeyCounter.checked();
                shortages.addAll(plan.missingItems());
            }
            boundedStock.set(entry.getKey(), available);
            shortages.add(entry.getKey(), entry.getLongValue() - available);
        }
        if (boundedStock != null) {
            boundedStock.removeZeros();
            plan = plan.withContents(boundedStock, plan.emittedItems(), shortages, plan.patternTimes());
        }
        validateAmounts(plan);
        // The compactor may otherwise put a rejected producer back into an already executable
        // partial plan, moving the shortage around a losing cycle and adding redundant crafts.
        if (unavailableReasons != null && !plan.missingItems()
            .isEmpty()
            && CollectionLoops.anyMatch(
                plan.missingItems()
                    .keySet(),
                unavailableReasons::containsKey)
            && CraftingCpuReplay.runs(plan, this)) this.plansKnownToRun.add(plan);
        if (!this.plansKnownToRun.contains(plan) && this.graph != null
            && hasNativeRing(this.graph)
            && CraftingCpuReplay.runs(plan, this)) {
            this.plansKnownToRun.add(plan);
        }
        if (this.plansKnownToRun.contains(plan) && !plan.missingItems()
            .isEmpty()) {
            var converted = CraftingStockConversion.tryPlan(plan, this);
            if (converted != null) {
                plan = converted;
                validateAmounts(plan);
                this.plansKnownToRun.add(plan);
            }
        }
        if (!this.plansKnownToRun.contains(plan)) {
            plan = CraftingPlanCompactor.repair(plan, this);
            validateAmounts(plan);
            if (plan.missingItems()
                .isEmpty()) this.plansKnownToRun.add(plan);
        }
        return this.tryingAlternatives ? plan : CraftingPlanPruner.optimize(plan, this);
    }

    /**
     * Check final per-material totals too: separate producers may each fit while their combined output does not.
     */
    public static void validateAmounts(CraftingPlan plan) {
        var required = KeyCounter.checked();
        required.addAll(plan.usedItems());
        required.addAll(plan.missingItems());
        required.addAll(plan.emittedItems());
        var crafted = KeyCounter.checked();
        for (var entry : plan.patternTimes()
            .object2LongEntrySet()) {
            for (var output : entry.getKey()
                .getOutputs()) {
                crafted.add(output.what(), KeyAmounts.multiply(output.what(), output.amount(), entry.getLongValue()));
            }
        }
    }

    // For game code that must run on the server thread, such as crafting events; it waits in simulateFor meanwhile
    public static <T> T callOnSteppingThread(Supplier<T> task, Supplier<T> fallback) {
        final CraftingCalculation calculation = CURRENT.get();
        if (calculation == null) {
            return task.get();
        }
        return calculation.handOver(task, fallback);
    }

    public static boolean isCalculationThread() {
        return CURRENT.get() != null;
    }

    public static <T> T runOnMainThread(Supplier<T> action) {
        return callOnSteppingThread(
            action,
            () -> {
                throw new IllegalStateException("Recipe callback was cancelled before reaching the server thread");
            });
    }

    private <T> T handOver(Supplier<T> task, Supplier<T> fallback) {
        final Object[] result = new Object[1];
        final RuntimeException[] failure = new RuntimeException[1];
        final Runnable runnable = () -> {
            try {
                result[0] = task.get();
            } catch (RuntimeException e) {
                failure[0] = e;
            }
        };
        synchronized (this.monitor) {
            this.steppingThreadTask = runnable;
            this.monitor.notifyAll();
            while (this.steppingThreadTask != null && !this.cancelled) {
                try {
                    this.monitor.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread()
                        .interrupt();
                    break;
                }
            }
            if (this.steppingThreadTask != null) {
                // Cancelled before the task ran: the result no longer matters
                this.steppingThreadTask = null;
                return fallback.get();
            }
        }
        if (failure[0] != null) {
            throw failure[0];
        }
        @SuppressWarnings("unchecked")
        final T value = (T) result[0];
        return value;
    }

    private void startPerformanceListener() {
        if (this.performanceLog != null) {
            this.performanceLog.start(this.output, this.requestedAmount);
        }
    }

    private CraftingPlan computePlan() throws InterruptedException {
        return computePlanUnmeasured();
    }

    /** Required stock retained after a bounded conversion search. */
    public KeyCounter recursiveReserveTargets() {
        var targets = KeyCounter.checked();
        if (this.recursiveIngredientReserveAmount > 0) {
            this.recursiveReserveCandidates.forEach(
                (key, amount) -> targets.add(
                    key,
                    Math.min(
                        getNetworkAmount(key),
                        LongMath.saturatedMultiply(this.recursiveIngredientReserveAmount, amount))));
        }
        return targets;
    }

    private CraftingPlan computePlanUnmeasured() throws InterruptedException {
        return runGraphBasedAttempt(requestedAmount);
    }

    /**
     * Starts an attempt over. The missing items are a new counter: a plan of an earlier attempt keeps its own.
     */
    private void resetAttemptState() {
        this.stalledMaterial = null;
        this.simulate = false;
        this.allowMissing = true;
        this.boundaryCapacities.clear();
        this.missing = KeyCounter.checked();
        this.recursiveMissingSeeds.clear();
        for (var key : this.recursiveNetCache.keySet()) {
            this.recursiveNetKeyPool.release(key);
        }
        this.recursiveNetCache.clear();
        this.intermediateFinalOutputAmount = 0;
        this.recursiveMissingSeedSuppression = 0;
        this.realSeededRecursiveRequests.clear();
        this.realRecursiveSeeds.clear();
        this.realSeededRecursiveKeys.clear();
        this.recursiveFinalOutputInputs.clear();
        this.recursiveReserveCandidates.clear();
        this.graph = null;
    }

    private CraftingPlan runCraftAttempt(long productionAmount, long finalAmount) throws InterruptedException {
        var tree = getOrCreateLegacyTree();
        resetAttemptState();
        tree.resetPossible();

        final boolean logCrafting = AELog.isCraftingLogEnabled();
        final Stopwatch timer = logCrafting ? Stopwatch.createStarted() : null;
        final boolean trackPerformance = isPerformanceTrackingEnabled();
        final String attemptName = trackPerformance
            ? "attempt amount=%d final=%d".formatted(productionAmount, finalAmount)
            : null;
        final long attemptStart = trackPerformance ? System.nanoTime() : 0;

        ChildCraftingSimulationState craftingInventory = new ChildCraftingSimulationState(networkInv);

        // Do the crafting. Throws in case of failure.
        try {
            if (trackPerformance) {
                runTimedCrafting(
                    "tree-request " + attemptName,
                    () -> tree.request(craftingInventory, productionAmount, null));
            } else {
                tree.request(craftingInventory, productionAmount, null);
            }
        } catch (CraftBranchFailure failure) {
            if (failure.hasExplicitMessageKey()) {
                throw reported(failure);
            }
            if (logCrafting) {
                this.attempts.add(new CraftAttempt(productionAmount + " failed", timer));
            }
            if (trackPerformance) {
                recordPerformanceStage(attemptName + " failed", System.nanoTime() - attemptStart);
            }
            return null;
        }
        applyRecursiveIngredientReserve(craftingInventory);
        clearResolvedRecursiveMissingItems(craftingInventory);
        addRecursiveMissingSeedsToPlan();
        craftingInventory.addBytes((double) tree.getNodeCount() * 8);
        CraftingPlan plan;
        if (trackPerformance) {
            plan = timed(
                "build-plan " + attemptName,
                () -> CraftingSimulationState.buildCraftingPlan(craftingInventory, this, finalAmount));
        } else {
            plan = CraftingSimulationState.buildCraftingPlan(craftingInventory, this, finalAmount);
        }
        if (logCrafting) {
            this.attempts
                .add(new CraftAttempt("%d succeeded (%d bytes)".formatted(productionAmount, plan.bytes()), timer));
        }
        if (trackPerformance) {
            recordPerformanceStage(attemptName + " completed", System.nanoTime() - attemptStart);
        }
        return plan;
    }

    private CraftingPlan runGraphBasedAttempt(long productionAmount) throws InterruptedException {
        long graphCalculationStart = System.nanoTime();
        this.simulate = false;
        this.allowMissing = true;

        var graph = canShareCaches() ? this.craftingService.takeCachedGraph(this.output) : null;
        if (graph == null || !matchesRequest(graph) || !graph.fixedAssemblersStillValid(this)) {
            var graphBuilder = new GraphBuilder(this);
            graph = timed("buildGraph", () -> graphBuilder.buildGraph(this.output, productionAmount));
            graph.setCacheRevision(this.cacheRevision);
        } else {
            var closure = graph.getMaterialClosure();
            this.cachedMaterialKeys = closure == null ? graph.getSnapshotKeys() : closure.keys();
            // Structural reuse: clear all per-attempt planning state, then re-anchor the root demand.
            graph.resetForReuse();
            var cachedRoot = graph.getRootNode();
            if (cachedRoot == null) {
                throw new IllegalStateException("Cached graph has no root node");
            }
            cachedRoot.setDemandAmount(productionAmount);
            recordPerformanceCount("graphCacheHit", 1);
        }
        if (canShareCaches()) this.graphToCache = graph;
        this.graph = graph;
        if (needsLegacyTree(graph)) {
            graph.requireLegacyFallback();
            return runLegacyGraphAttempt(graph, productionAmount);
        }
        return runGraphBasedAttemptBody(graph, productionAmount, graphCalculationStart);
    }

    private static boolean needsLegacyTree(CraftingGraph graph) {
        return graph.requiresLegacyFallback();
    }

    private CraftingPlan runGraphBasedAttemptBody(CraftingGraph graph, long productionAmount,
        long graphCalculationStart) throws InterruptedException {
        recordPerformanceCount("graphNodes", graph.getNodeCount());
        recordPerformanceCount("graphEdges", graph.getEdgeCount());
        long sccUnits = 0;
        var topology = graph.getTopology();
        if (topology.isCondensed()) {
            for (var component : topology.getComponents()) {
                if (component.cyclic()) {
                    sccUnits++;
                }
            }
        }
        recordPerformanceCount("sccUnits", sccUnits);

        CraftingPlan graphPlan;
        try {
            graphPlan = planGraph(graph, productionAmount);
            if (graphPlan == null) graphPlan = runCraftAttempt(productionAmount, productionAmount);
        } catch (AmountOverflowException overflow) {
            var alternative = tryAcyclicAlternative(graph, productionAmount);
            if (alternative != null) return alternative;
            throw overflow;
        } catch (CraftingCalculationFailure failure) {
            if (failure.getMessageKey() != PlayerMessages.CraftingNoNetOutput
                && failure.getMessageKey() != PlayerMessages.CraftingLocalPlanningLimit) throw failure;
            return recoverUnavailablePath(graph, productionAmount);
        }
        if (graphPlan == null) return recoverUnavailablePath(graph, productionAmount);
        if (graphPlan.missingItems()
            .get(this.output) > 0 && graph.hasAlternatives()) {
            var alternative = tryAcyclicAlternative(graph, productionAmount);
            if (alternative != null) return alternative;
        }
        if (graph.hasAlternatives() && !graphPlan.missingItems()
            .isEmpty() && !this.tryingAlternatives) {
            return tryAlternatives(graph, graphPlan, productionAmount);
        }
        return graphPlan;
    }

    private CraftingPlan recoverUnavailablePath(CraftingGraph original, long amount) throws InterruptedException {
        var stalled = this.stalledMaterial;
        var alternative = tryAcyclicAlternative(original, amount);
        if (alternative != null) return alternative;

        if (stalled != null && !stalled.equals(this.output)) {
            var isolated = new Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>>(1);
            isolated.put(stalled, ObjectList.of());
            var partial = tryRestrictedGraph(original, amount, isolated);
            if (partial != null) return partial;
        }

        // A losing feedback path may still have usable intermediate stock or an independent supplier.
        // Remove producers requiring the final product only for this attempt, keeping all other choices.
        var filtered = new Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>>();
        var nodes = original.getAllNodes();
        for (int i = 0, size = nodes.size(); i < size; i++) {
            var node = nodes.get(i);
            var candidates = node.getPatternCandidates();
            ObjectArrayList<IPatternDetails> keep = null;
            for (int j = 0, count = candidates.size(); j < count; j++) {
                var candidate = candidates.get(j);
                if (requiresOutput(candidate)) {
                    if (keep == null) keep = new ObjectArrayList<>(candidates);
                    keep.remove(candidate);
                }
            }
            if (keep != null) filtered.put(node.getWhat(), keep);
        }
        if (!filtered.isEmpty()) {
            var partial = tryRestrictedGraph(original, amount, filtered);
            if (partial != null) return partial;
        }
        resetAttemptState();
        var previous = this.patternCache.put(this.output, ObjectList.of());
        CraftingPlan candidate;
        try {
            this.graph = new GraphBuilder(this).buildGraph(this.output, amount);
            candidate = planGraph(this.graph, amount);
        } finally {
            if (previous == null) this.patternCache.remove(this.output);
            else this.patternCache.put(this.output, previous);
        }
        var converted = CraftingStockConversion.tryPartialPlan(candidate, this);
        return converted != null ? converted : candidate;
    }

    /**
     * A producer that feeds back into the request can prevent the first plan from reaching tryAlternatives.
     * Make one bounded attempt using producers whose inputs already have a route from external materials.
     * Never turn an unresolved dependency into an external shortage just to break a cycle.
     */
    private @Nullable CraftingPlan tryAcyclicAlternative(CraftingGraph original, long amount)
        throws InterruptedException {
        if (!original.hasAlternatives() || !original.getTopology()
            .isCondensed()) return null;
        var components = original.getTopology()
            .getComponents();
        var ready = new boolean[original.getNodeCount()];
        var choices = new Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>>();
        // External dependencies have already been visited. Only members of the same cycle may
        // become ready on a subsequent pass. Large unrelated subgraphs need just one visit.
        for (int i = components.size() - 1; i >= 0; i--) {
            var component = components.get(i);
            var nodes = component.nodes();
            int count = nodes.size();
            boolean changed;
            do {
                changed = false;
                for (int j = count - 1; j >= 0; j--) {
                    var node = nodes.get(j);
                    if (node.getPattern() == null || ready[node.getOrdinal()]) continue;
                    handlePausing();
                    var candidates = node.getPatternCandidates();
                    for (int k = 0, size = candidates.size(); k < size; k++) {
                        var candidate = candidates.get(k);
                        if (!inputsReady(original, candidate, ready)) continue;
                        ready[node.getOrdinal()] = true;
                        if (size > 1) choices.put(node.getWhat(), ObjectList.of(candidate));
                        changed = true;
                        break;
                    }
                }
            } while (component.cyclic() && changed);
        }
        if (!ready[original.getRootNode()
            .getOrdinal()]) return null;
        return tryRestrictedGraph(original, amount, choices);
    }

    private @Nullable CraftingPlan tryRestrictedGraph(CraftingGraph original, long amount,
        Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>> choices) throws InterruptedException {
        var marker = createCalculationMarker();
        var saved = new Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>>(choices.size());
        try {
            for (var it = Object2ObjectMaps.fastIterator(choices); it.hasNext();) {
                var entry = it.next();
                saved.put(entry.getKey(), this.patternCache.put(entry.getKey(), entry.getValue()));
            }
            resetAttemptState();
            this.graph = new GraphBuilder(this).buildGraph(this.output, amount);
            var plan = planGraph(this.graph, amount);
            boolean runs = plan != null && CraftingCpuReplay.runs(plan, this);
            if (plan != null && !runs) {
                plan = repairPlan(plan);
                runs = CraftingCpuReplay.runs(plan, this);
            }
            if (runs && plan.missingItems()
                .get(this.output) == 0) return plan;
        } catch (CraftingCalculationFailure | AmountOverflowException failure) {
            if (this.limitExceeded) throw failure;
        } finally {
            this.boundaryCapacities.clear();
            for (var it = Object2ObjectMaps.fastIterator(saved); it.hasNext();) {
                var entry = it.next();
                if (entry.getValue() == null) this.patternCache.remove(entry.getKey());
                else this.patternCache.put(entry.getKey(), entry.getValue());
            }
        }
        resetAttemptState();
        restoreCalculationMarker(marker);
        this.graph = original;
        return null;
    }

    private boolean requiresOutput(IPatternDetails pattern) {
        for (var input : pattern.getInputs()) {
            var options = input.possibleInputs();
            if (options.length == 0) continue;
            boolean required = true;
            for (var option : options) {
                if (!option.what()
                    .equals(this.output)) {
                    required = false;
                    break;
                }
            }
            if (required) return true;
        }
        return false;
    }

    private static boolean inputsReady(CraftingGraph graph, IPatternDetails pattern, boolean[] ready) {
        for (var input : pattern.getInputs()) {
            var options = input.possibleInputs();
            if (options.length == 0) return false;
            for (var option : options) {
                var dependency = graph.getNodeFor(option.what());
                if (dependency != null && dependency.getPattern() != null && !ready[dependency.getOrdinal()])
                    return false;
            }
        }
        return true;
    }

    /**
     * Plans the graph, or returns null when only the legacy tree can plan it.
     */
    public long minimumCrafts(@Nullable IPatternDetails pattern) {
        return this.minimumPatternCrafts.getLong(pattern);
    }

    private @Nullable CraftingPlan planGraph(CraftingGraph graph, long productionAmount) throws InterruptedException {
        var boundaries = new Reference2ObjectOpenHashMap<CraftingGraphNode, KeyCounter>();
        CraftingPlan beforeIncrease = null;
        KeyCounter previousDeficits = null;
        this.minimumPatternCrafts.clear();
        try {
            for (int pass = 0; pass < MAX_GRAPH_REPLANS; pass++) {
                if (pass > 0) {
                    resetAttemptState();
                    graph.resetForReuse();
                    graph.getRootNode()
                        .setDemandAmount(productionAmount);
                    boundaries.forEach(CraftingGraphNode::setPlannedBoundaryDemands);
                    this.graph = graph;
                }
                CraftingPlan plan;
                try {
                    plan = planGraphOnce(graph, productionAmount);
                } catch (LocalBoundaryChanged changed) {
                    var builder = new GraphBuilder(this);
                    var prior = boundaries.computeIfAbsent(changed.consumer(), ignored -> KeyCounter.checked());
                    boolean progress = false;
                    for (var demand : changed.demands()) {
                        var key = demand.getKey();
                        progress |= builder.addBoundary(graph, changed.consumer(), key);
                        if (demand.getLongValue() > prior.get(key)) {
                            prior.set(key, demand.getLongValue());
                            progress = true;
                        }
                    }
                    if (!progress) {
                        this.stalledMaterial = changed.consumer()
                            .getWhat();
                        break;
                    }
                    recordPerformanceCount("localReplans", 1);
                    continue;
                }
                if (plan == null || plansKnownToRun.contains(plan)) return plan;
                var deficits = CraftingCpuReplay.materialDeficits(plan);
                if (deficits == null || deficits.isEmpty()) return plan;
                // A secondary output can cost more of the same material upstream than it returns.
                // Repeating a non-improving allocation can also grow several deficits at once.
                if (beforeIncrease != null && coversMissing(deficits, previousDeficits)
                    && coversMissing(plan.missingItems(), beforeIncrease.missingItems()))
                    return withMaterialDeficits(beforeIncrease, previousDeficits);
                beforeIncrease = plan;
                previousDeficits = deficits;
                if (scheduleDeficitProducers(graph, plan, deficits)) continue;
                return withMaterialDeficits(plan, deficits);
            }
            throw new CraftingCalculationFailure(PlayerMessages.CraftingLocalPlanningLimit);
        } finally {
            this.minimumPatternCrafts.clear();
        }
    }

    private static boolean coversMissing(KeyCounter current, KeyCounter previous) {
        for (var entry : previous) if (current.get(entry.getKey()) < entry.getLongValue()) return false;
        return true;
    }

    private CraftingPlan withMaterialDeficits(CraftingPlan plan, KeyCounter deficits) {
        // This is a net shortfall after accounting for all supplies, including any legitimate starting seed.
        if (deficits.get(this.output) >= plan.finalOutput()
            .amount()) throw new CraftingCalculationFailure(PlayerMessages.CraftingNoNetOutput);
        var missing = KeyCounter.checked();
        missing.addAll(plan.missingItems());
        missing.addAll(deficits);
        return plan.withMissing(missing);
    }

    private boolean scheduleDeficitProducers(CraftingGraph graph, CraftingPlan plan, KeyCounter deficits)
        throws InterruptedException {
        boolean changed = false;
        for (var deficit : deficits) {
            handlePausing();
            var key = deficit.getKey();
            for (var node : graph.getAllNodes()) {
                var pattern = node.getPattern();
                if (pattern == null || node.getWhat()
                    .equals(key) || (node.isLocalUnit() && !"alternative-producers".equals(node.getLocalReason())))
                    continue;
                var shape = patternStructure(pattern);
                if (shape == null) continue;
                long net = shape.produced.get(key) - shape.inputs.get(key);
                if (net <= 0) continue;
                long required = KeyAmounts.add(
                    key,
                    plan.patternTimes()
                        .getLong(pattern),
                    divideCeil(deficit.getLongValue(), net));
                if (required <= this.minimumPatternCrafts.getLong(pattern)) continue;
                this.minimumPatternCrafts.put(pattern, required);
                changed = true;
                break;
            }
        }
        return changed;
    }

    private @Nullable CraftingPlan planGraphOnce(CraftingGraph graph, long productionAmount)
        throws InterruptedException {
        var compiled = graph.compiled();
        if (compiled != null) {
            var inventory = new ChildCraftingSimulationState(this.networkInv);
            var indexed = compiled.newAttemptFromSnapshot(this, this.networkInv);
            timed("propagateDemand", () -> {
                indexed.propagate();
                return null;
            });
            timed("applyGraph", () -> {
                indexed.apply(inventory);
                return null;
            });
            inventory.addBytes((double) graph.getNodeCount() * 8);
            var plan = CraftingSimulationState.buildCraftingPlan(inventory, this, productionAmount);
            if (plan.missingItems()
                .isEmpty() && indexed.verifiesOutputAmounts(plan.patternTimes())) {
                this.plansKnownToRun.add(plan);
            }
            recordPerformanceCount("compiledGraph", 1);
            return plan;
        }
        var planner = new LocalGraphPlanner(this, graph);
        if (!timed("propagateDemand", () -> planner.plan(this.networkInv, productionAmount))) {
            return null;
        }

        var craftingInventory = new ChildCraftingSimulationState(this.networkInv);
        var executor = new GraphExecutor(this, graph);
        timed("applyGraph", () -> {
            executor.applyGraph(craftingInventory);
            return null;
        });

        reconcileGraphShortages(craftingInventory);
        applyRecursiveIngredientReserve(craftingInventory);
        clearResolvedRecursiveMissingItems(craftingInventory);
        addRecursiveMissingSeedsToPlan();
        craftingInventory.addBytes((double) graph.getNodeCount() * 8);

        return CraftingSimulationState.buildCraftingPlan(craftingInventory, this, productionAmount);
    }

    private void reconcileGraphShortages(CraftingSimulationState inventory) throws InterruptedException {
        if (this.missing.isEmpty()) return;
        var assemblerInputs = new ReferenceOpenHashSet<Object>();
        for (var pattern : inventory.getCrafts()
            .keySet()) {
            if (!(pattern instanceof IAssemblerPattern)) continue;
            for (var input : pattern.getInputs()) {
                for (var option : input.possibleInputs()) assemblerInputs.add(
                    option.what()
                        .getPrimaryKey());
            }
        }
        // A later producer can cover earlier simulated withdrawals. CPU replay checks the startup stock separately.
        for (var entry : this.missing) {
            handlePausing();
            var key = entry.getKey();
            long amount = entry.getLongValue();
            if (amount <= 0 || key.equals(this.output)
                || this.recursiveMissingSeeds.get(key) > 0
                || assemblerInputs.contains(key.getPrimaryKey())) continue;
            long supplied = inventory.extract(key, amount, Actionable.MODULATE);
            if (supplied > 0) entry.setValue(amount - supplied);
        }
        this.missing.removeZeros();
    }

    /** A conversion can use spare inventory even if manufacturing its input would lead back to itself. */
    public boolean canSupplyFromSurplus(CraftingGraphNode node, IPatternDetails candidate, long made,
        CraftingPlan plan) {
        long demand = node.getDemandAmount();
        if (!node.getWhat()
            .equals(output))
            demand -= plan.usedItems()
                .get(node.getWhat());
        if (demand <= 0 || plan.patternTimes()
            .getLong(node.getPattern()) == 0 || candidate instanceof IAssemblerPattern) return false;
        long crafts = divideCeil(demand, made);
        var structure = patternStructure(candidate);
        if (structure != null) {
            return !structure.inputs.anyMatch(
                (key, perCraft) -> key.equals(node.getWhat()) || (getNetworkAmount(key) - plan.usedItems()
                    .get(key)) / crafts < perCraft);
        }
        // Several slots may draw on the same key. Bound the sum before multiplying so that
        // an oversized speculative conversion never rejects the original valid plan.
        var inputs = candidate.getInputs();
        var reserved = new AEKey2LongMap.OpenHashMap(inputs.length);
        for (var input : inputs) {
            var options = input.possibleInputs();
            if (options.length != 1 || options[0].amount() <= 0 || input.getMultiplier() <= 0) return false;
            var key = options[0].what();
            if (key.equals(node.getWhat()) || input.getRemainingKey(key) != null) return false;
            long available = (getNetworkAmount(key) - plan.usedItems()
                .get(key)) / crafts - reserved.getLong(key);
            if (available / input.getMultiplier() < options[0].amount()) return false;
            reserved.addTo(key, options[0].amount() * input.getMultiplier());
        }
        return true;
    }

    /**
     * A complete alternative may resolve contention even across different priorities. For a partial plan
     * keep the preferred producers unless a tied choice reduces a shortage without increasing any other.
     */
    private CraftingPlan tryAlternatives(CraftingGraph priorityGraph, CraftingPlan original, long productionAmount)
        throws InterruptedException {
        var search = new AlternativeSearch(original, productionAmount);
        var scarcity = new Object2DoubleOpenHashMap<AEKey>();
        var pricing = new GraphBuilder(this);
        var plan = original;
        this.tryingAlternatives = true;
        try {
            for (int round = 0; round < ALTERNATIVE_ROUNDS; round++) {
                plan.missingItems()
                    .forEach((key, amount) -> scarcity.addTo(key, 1));
                var choices = timed("choosePatterns", () -> pricing.choosePatterns(priorityGraph, scarcity, original));
                if (choices.isEmpty()) break;
                if (round == 0 && choices.size() > 1) {
                    // First keep switches that do not introduce another scarce input. Aggregate prices
                    // alone can trade away one missing material for a larger shortage of another.
                    var focused = new Object2ObjectLinkedOpenHashMap<AEKey, IPatternDetails>();
                    for (var it = Object2ObjectMaps.fastIterator(choices); it.hasNext();) {
                        var entry = it.next();
                        var node = priorityGraph.getNodeFor(entry.getKey());
                        var candidate = entry.getValue();
                        if (!introducesShortage(node, candidate, original.missingItems())) {
                            focused.put(entry.getKey(), candidate);
                        }
                    }
                    if (!focused.isEmpty() && focused.size() < choices.size()) {
                        search.attempt(focused);
                        if (search.best.missingItems()
                            .isEmpty()) return search.best;
                    }
                }
                if (choices.size() > 1) {
                    for (var it = Object2ObjectMaps.fastIterator(choices); it.hasNext();) {
                        var entry = it.next();
                        search.queue(entry.getKey(), entry.getValue());
                    }
                }
                var alternative = search.attempt(choices);
                if (search.best.missingItems()
                    .isEmpty()) return search.best;
                if (alternative != null) plan = alternative;
            }
            search.tryIndividualChoices(priorityGraph);
            if (!search.best.missingItems()
                .isEmpty() && !priorityGraph.hasRecursion()) {
                var joint = CraftingStockAssignment.propose(this, priorityGraph, original);
                if (joint != null) search.attempt(joint);
            }
            return search.best;
        } finally {
            this.tryingAlternatives = false;
            search.restoreBest();
        }
    }

    private boolean introducesShortage(CraftingGraphNode node, IPatternDetails candidate, KeyCounter missing) {
        for (var input : candidate.getInputs()) {
            var options = input.possibleInputs();
            if (options.length != 1) continue;
            var key = options[0].what();
            if (missing.get(key) > 0 && getPatternInputCount(node.getPattern(), key) == 0) return true;
        }
        return false;
    }

    private static boolean reducesShortages(KeyCounter missing, KeyCounter previous) {
        return !missing.anyMatch((key, count) -> count > previous.get(key))
            && previous.anyMatch((key, count) -> count > missing.get(key));
    }

    private final class AlternativeSearch {

        private final long amount;
        private final ObjectOpenHashSet<Object2ObjectMap<AEKey, IPatternDetails>> tried = new ObjectOpenHashSet<>();
        private final ObjectArrayList<Object2ObjectMap<AEKey, IPatternDetails>> pending = new ObjectArrayList<>();
        private final CraftingPlan originalPlan;
        private CraftingPlan best;
        private Object2ObjectMap<AEKey, IPatternDetails> bestChoices = Object2ObjectMaps.emptyMap();
        private CraftingGraph bestGraph = graph;
        private CraftingTreeNode bestTree = tree;
        private Object2ObjectOpenHashMap<AEKey, CraftBranchFailure> bestReasons = unavailableReasons;
        private CalculationMarker bestState;

        AlternativeSearch(CraftingPlan original, long amount) {
            this.originalPlan = original;
            this.best = original;
            this.amount = amount;
        }

        void queue(AEKey key, IPatternDetails candidate) {
            if (pending.size() >= PARTIAL_ALTERNATIVE_ATTEMPTS) return;
            var choice = Object2ObjectMaps.singleton(key, candidate);
            if (!pending.contains(choice)) pending.add(choice);
        }

        void tryIndividualChoices(CraftingGraph original) throws InterruptedException {
            // A wholesale switch can exhaust the substitute. Bound the number of producer trials, not the
            // number of unrelated single-producer nodes through which the request happened to pass.
            if (best == originalPlan) {
                var nodes = original.getAllNodes();
                for (int i = 0, size = nodes.size(); i < size && pending.size() < PARTIAL_ALTERNATIVE_ATTEMPTS; i++) {
                    var node = nodes.get(i);
                    var candidates = node.getPatternCandidates();
                    if (candidates.size() < 2 || node.getDemandAmount() == 0) continue;
                    // If prices tie, try producers that actually touch the shortage first.
                    var missing = originalPlan.missingItems();
                    if (missing.get(node.getWhat()) == 0
                        && CollectionLoops.noneMatch(node.getInputs(), edge -> missing.get(edge.inputKey()) > 0))
                        continue;
                    for (int j = 1, count = candidates.size(); j < count
                        && pending.size() < PARTIAL_ALTERNATIVE_ATTEMPTS; j++) queue(node.getWhat(), candidates.get(j));
                }
            }
            Object[] elements = pending.elements();
            for (int i = 0, size = pending.size(); i < size && !best.missingItems()
                .isEmpty(); i++) {
                @SuppressWarnings("unchecked")
                var choice = (Object2ObjectMap<AEKey, IPatternDetails>) elements[i];
                if (bestChoices.isEmpty()) {
                    attempt(choice);
                } else {
                    // Preserve independent gains when the entire set competed for one substitute.
                    var combined = new Object2ObjectLinkedOpenHashMap<>(bestChoices);
                    combined.putAll(choice);
                    attempt(combined);
                }
            }
        }

        @Nullable
        CraftingPlan attempt(Object2ObjectMap<AEKey, IPatternDetails> choices) throws InterruptedException {
            if (!tried.add(choices)) return null;
            // Legacy attempts can both have a null graph. Track the saved state independently.
            if (bestState == null) bestState = createCalculationMarker();
            resetAttemptState();
            tree = null;
            unavailableReasons = null;
            try {
                graph = timed(
                    "buildAlternativeGraph",
                    () -> new GraphBuilder(CraftingCalculation.this, choices).buildGraph(output, amount));
                var plan = needsLegacyTree(graph) ? runLegacyWithChoices(choices, amount) : planGraph(graph, amount);
                if (plan == null) return null;
                if (best != originalPlan && cannotImprove(plan)) return plan;
                plan = repairPlan(plan);
                if (plan.missingItems()
                    .isEmpty() || improves(plan, choices)) {
                    bestState = null;
                    best = plan;
                    bestChoices = choices;
                    bestGraph = graph;
                    bestTree = tree;
                    bestReasons = unavailableReasons;
                }
                return plan;
            } catch (CraftingCalculationFailure | AmountOverflowException | IllegalArgumentException
                | IllegalStateException failure) {
                if (limitExceeded) throw failure;
                return null;
            }
        }

        private boolean cannotImprove(CraftingPlan plan) {
            // Only reject before replay if the candidate's fixed inputs exceed even the current
            // shortage allowance plus all unused stock, with no producer for the deficit.
            if (!plan.missingItems()
                .anyMatch(
                    (key, count) -> count > best.missingItems()
                        .get(key)))
                return false;
            var deficits = CraftingCpuReplay.materialDeficits(plan, best.missingItems());
            return deficits != null && deficits.anyMatch(
                (key, amount) -> amount > getNetworkAmount(key) - plan.usedItems()
                    .get(key))
                && getMissingProducers(deficits).isEmpty();
        }

        private boolean improves(CraftingPlan candidate, Object2ObjectMap<AEKey, IPatternDetails> choices)
            throws InterruptedException {
            if (!reducesShortages(candidate.missingItems(), best.missingItems())) return false;
            for (var it = Object2ObjectMaps.fastIterator(choices); it.hasNext();) {
                var entry = it.next();
                if (!craftingService.hasTopPriority(entry.getKey(), entry.getValue())) return false;
            }
            if (plansKnownToRun.contains(candidate)) return true;
            if (!CraftingCpuReplay.runs(candidate, CraftingCalculation.this)) return false;
            plansKnownToRun.add(candidate);
            return true;
        }

        void restoreBest() {
            if (bestState == null) return;
            resetAttemptState();
            restoreCalculationMarker(bestState);
            graph = bestGraph;
            tree = bestTree;
            unavailableReasons = bestReasons;
        }
    }

    private CraftingPlan runLegacyGraphAttempt(CraftingGraph graph, long productionAmount) throws InterruptedException {
        var plan = runCraftAttempt(productionAmount, productionAmount);
        if (plan != null && graph.hasAlternatives()
            && !plan.missingItems()
                .isEmpty()
            && !this.tryingAlternatives) {
            return tryAlternatives(graph, plan, productionAmount);
        }
        return plan;
    }

    private CraftingPlan runLegacyWithChoices(Map<AEKey, IPatternDetails> choices, long amount)
        throws InterruptedException {
        var previous = new Object2ObjectOpenHashMap<AEKey, ObjectList<IPatternDetails>>();
        var previousTree = this.tree;
        long previousDeadline = this.fallbackDeadline;
        int previousSteps = this.fallbackSteps;
        try {
            for (var choice : choices.entrySet()) {
                var patterns = getCraftingFor(choice.getKey());
                var reordered = new ObjectArrayList<>(patterns);
                if (!reordered.remove(choice.getValue())) continue;
                reordered.add(0, choice.getValue());
                previous.put(choice.getKey(), patterns);
                this.patternCache.put(choice.getKey(), reordered);
            }
            this.tree = null;
            // Alternative discovery is bounded even when the optional final legacy fallback is disabled.
            this.fallbackSteps = LEGACY_FALLBACK_STEPS;
            long limit = AEConfig.instance()
                .getCraftingFallbackNanos();
            this.fallbackDeadline = limit > 0 ? LongMath.saturatedAdd(workerTime(), limit) : Long.MAX_VALUE - 1;
            return runCraftAttempt(amount, amount);
        } catch (FallbackTimeout ignored) {
            return null;
        } finally {
            this.patternCache.putAll(previous);
            this.tree = previousTree;
            this.fallbackDeadline = previousDeadline;
            this.fallbackSteps = previousSteps;
        }
    }

    private static long workerTime() {
        var threads = ManagementFactory.getThreadMXBean();
        return threads.isCurrentThreadCpuTimeSupported() ? threads.getCurrentThreadCpuTime() : System.nanoTime();
    }

    private static class FallbackTimeout extends RuntimeException {

        private FallbackTimeout() {
            super("Crafting calculation fallback ran out of time", null, false, false);
        }
    }

    public void handlePausing() throws InterruptedException {
        if (this.localUnitMode && this.limitDeadline == Long.MAX_VALUE
            && ++this.localOperations > this.localOperationLimit) {
            this.stalledMaterial = getCurrentRequestKey();
            throw new CraftingCalculationFailure(PlayerMessages.CraftingLocalPlanningLimit);
        }
        if (this.fallbackDeadline != Long.MAX_VALUE
            && (--this.fallbackSteps < 0 || (this.fallbackSteps & 1023) == 0 && workerTime() > this.fallbackDeadline)) {
            throw new FallbackTimeout();
        }
        if (this.limitDeadline != Long.MAX_VALUE && (++this.limitChecks & 1023) == 0
            && Thread.currentThread() == this.workerThread
            && workerTime() > this.limitDeadline) {
            this.limitExceeded = true;
            throw new CraftingCalculationFailure(PlayerMessages.CraftingTooLong);
        }
        if (this.incTime > AEConfig.CRAFTING.craftingCalculationPausingInterval) {
            this.incTime = 0;

            synchronized (this.monitor) {
                if (this.watch.elapsed(TimeUnit.MICROSECONDS) > this.time) {
                    this.running = false;
                    this.watch.stop();
                    this.monitor.notify();
                }

                if (!this.running) {
                    AELog.craftingDebug("crafting job will now sleep");

                    while (!this.running && !this.cancelled) {
                        this.monitor.wait();
                    }

                    if (this.cancelled) {
                        throw new InterruptedException("Crafting calculation cancelled");
                    }

                    AELog.craftingDebug("crafting job now active");
                }
            }

            if (this.cancelled || Thread.interrupted()) {
                throw new InterruptedException();
            }
        }
        this.incTime++;
    }

    private void finish() {
        synchronized (this.monitor) {
            this.running = false;
            this.done = true;
            this.monitor.notifyAll();
        }
        TickHandler.instance()
            .unregisterCraftingSimulation(this.level, this);
    }

    public void cancel() {
        Thread thread;
        synchronized (this.monitor) {
            if (this.done) {
                return;
            }
            this.cancelled = true;
            this.running = false;
            this.monitor.notifyAll();
            thread = this.workerThread;
        }
        if (thread != null) {
            thread.interrupt();
        }
    }

    public boolean isSimulation() {
        return this.simulate;
    }

    public boolean canUseMissingItems() {
        return (this.simulate || this.allowMissing) && this.missingSuppression == 0;
    }

    String describeMissingPolicy() {
        return "simulate=" + this.simulate
            + ", allowMissing="
            + this.allowMissing
            + ", missingSuppressionDepth="
            + this.missingSuppression;
    }

    public void pushMissingSuppression() {
        this.missingSuppression++;
    }

    public void popMissingSuppression() {
        this.missingSuppression--;
    }

    public boolean isRequesting(AEKey what) {
        for (int i = 0; i < this.requestStack.size(); i++) {
            if (this.requestStack.get(i)
                .equals(what)) {
                return true;
            }
        }
        return false;
    }

    public boolean isCheckingAvailability(AEKey what) {
        for (int i = 0; i < this.availabilityStack.size(); i++) {
            if (this.availabilityStack.get(i)
                .equals(what)) {
                return true;
            }
        }
        return false;
    }

    public void pushRequest(AEKey what) {
        this.requestStack.add(what);
        this.maxRequestDepth = Math.max(this.maxRequestDepth, this.requestStack.size());
    }

    public void popRequest() {
        this.requestStack.removeLast();
    }

    public @Nullable AEKey getCurrentRequestKey() {
        return this.requestStack.isEmpty() ? null : this.requestStack.get(this.requestStack.size() - 1);
    }

    public void pushAvailabilityCheck(AEKey what) {
        this.availabilityStack.add(what);
    }

    public void popAvailabilityCheck() {
        this.availabilityStack.removeLast();
    }

    public void pushProcess(CraftingTreeProcess process) {
        this.processStack.add(process);
        int previousHash = this.processHashPrefixes.getInt(this.processHashPrefixes.size() - 1);
        this.processHashPrefixes.add(31 * previousHash + System.identityHashCode(process));
        int previousPower = this.processHashPowers.getInt(this.processHashPowers.size() - 1);
        this.processHashPowers.add(31 * previousPower);
    }

    public void popProcess() {
        this.processStack.removeLast();
        this.processHashPrefixes.removeInt(this.processHashPrefixes.size() - 1);
        this.processHashPowers.removeInt(this.processHashPowers.size() - 1);
    }

    // The failure the player is told about, with the cycle without net output it ran into
    private CraftingCalculationFailure reported(CraftBranchFailure failure) {
        CraftingCalculationFailure reported;
        if (failure.hasExplicitMessageKey()) {
            reported = new CraftingCalculationFailure(failure.getLocalizedMessageKey(), failure.getCycle());
        } else {
            var reason = failure.getDiagnosticReason();
            reported = CraftingCalculationFailure.withDetails(
                reason == null ? PlayerMessages.CraftingMissingIngredient : reason,
                failure.getWhat()
                    .toString(),
                Long.toString(failure.getMissingAmount()));
        }
        reported.initCause(failure);
        return reported;
    }

    public boolean cycleHasNetOutput(AEKey what) {
        if (getCycleNetOutput(what) > 0) {
            return true;
        }
        int requestIndex = findRecursiveRequestIndex(what);
        return requestIndex >= 0 && getCycleBatchRuns(what, requestIndex) != null;
    }

    public long getCycleNetOutput(AEKey what) {
        int requestIndex = -1;
        for (int i = this.requestStack.size() - 1; i >= 0; i--) {
            if (this.requestStack.get(i)
                .equals(what)) {
                requestIndex = i;
                break;
            }
        }
        if (requestIndex < 0) {
            return 0;
        }

        long netOutput = 0;
        for (int i = requestIndex; i < this.processStack.size(); i++) {
            var process = this.processStack.get(i);
            netOutput = KeyAmounts.add(what, netOutput, process.getOutputCount(what));
            netOutput = KeyAmounts.subtract(what, netOutput, process.getInputCount(what));
        }
        return netOutput;
    }

    public boolean resolveRecursiveRequest(AEKey what, CraftingSimulationState inv, long amount) {
        var resolution = getRecursiveResolution(what, inv);
        if (resolution == null) {
            return false;
        }

        if (resolution.seed() != null) {
            if (resolution.missingSeed() != null) {
                clearRecursiveMissingSeed(
                    resolution.missingSeed()
                        .what());
            }
            clearRecursiveMissingSeed(
                resolution.seed()
                    .what());
            inv.extract(
                resolution.seed()
                    .what(),
                resolution.seed()
                    .amount(),
                Actionable.MODULATE);
            inv.insert(what, amount, Actionable.MODULATE);
            return true;
        }

        if (resolution.missingSeeds()) {
            this.recursiveMissingSeedSuppression++;
            try {
                inv.insert(what, amount, Actionable.MODULATE);
                return true;
            } finally {
                this.recursiveMissingSeedSuppression--;
            }
        }

        return false;
    }

    public boolean canResolveRecursiveRequest(AEKey what, CraftingSimulationState inv, long locallyExtractedAmount) {
        return getRecursiveResolution(what, inv, locallyExtractedAmount) != null;
    }

    private RecursiveResolution getRecursiveResolution(AEKey what, CraftingSimulationState inv) {
        return getRecursiveResolution(what, inv, 0);
    }

    private RecursiveResolution getRecursiveResolution(AEKey what, CraftingSimulationState inv,
        long locallyExtractedAmount) {
        var recursiveNet = getRecursiveNet(what);
        if (recursiveNet == null || !recursiveNet.canResolve()) {
            return null;
        }

        var seed = getRecursiveSeed(inv, recursiveNet, what, locallyExtractedAmount);
        if (seed != null) {
            this.realSeededRecursiveRequests.add(getRecursiveRootKey(recursiveNet.requestIndex()));
            this.realRecursiveSeeds.add(seed.what());
            addRecursiveReserveCandidates(recursiveNet);
            addRealSeededRecursiveKeys(recursiveNet.netByKey());
            var missingSeed = getMissingRecursiveSeed(recursiveNet, what);
            if (missingSeed != null && recursiveNet.netByKey()
                .get(missingSeed.what()) >= 0) {
                clearRecursiveMissingSeed(missingSeed.what());
            }
            return new RecursiveResolution(seed, false, missingSeed);
        }

        AEKey recursiveRoot = getRecursiveRootKey(recursiveNet.requestIndex());
        if (canUseMissingItems() && this.recursiveMissingSeedSuppression == 0) {
            var missingSeed = getMissingRecursiveSeed(recursiveNet, what);
            if (missingSeed == null) {
                return null;
            }
            if (this.applyingRecursiveIngredientReserve && isReserveProtectedMissingSeed(missingSeed.what())) {
                this.recursiveReserveBlockedByMissingSeed = true;
                return null;
            }
            if (!this.realSeededRecursiveRequests.contains(recursiveRoot)) {
                addRecursiveMissingSeed(missingSeed.what(), missingSeed.amount());
            }
            addRecursiveReserveCandidates(recursiveNet);
            return new RecursiveResolution(null, true, missingSeed);
        }

        return null;
    }

    private AEKey getRecursiveRootKey(int requestIndex) {
        return this.requestStack.get(requestIndex);
    }

    private RecursiveNet getRecursiveNet(AEKey what) {
        int requestIndex = findRecursiveRequestIndex(what);
        if (requestIndex < 0) {
            return null;
        }

        int processCount = this.processStack.size() - requestIndex;
        int processHash = getProcessSuffixHash(requestIndex, processCount);
        this.recursiveNetLookup.reset(what, requestIndex, this.processStack, requestIndex, processCount, processHash);

        var cached = this.recursiveNetCache.get(this.recursiveNetLookup);
        if (cached != null) {
            return cached;
        }

        var frozenKey = this.recursiveNetLookup.freeze(this.recursiveNetKeyPool);
        var computed = computeRecursiveNet(frozenKey, null);
        if (!computed.canResolve() && computed.netByKey()
            .get(what) < 0) {
            // The batch only depends on the processes, which the cache key holds.
            long[] runs = getCycleBatchRuns(what, requestIndex);
            if (runs != null && runs[0] > 1) {
                computed = computeRecursiveNet(frozenKey, runs);
            }
        }
        this.recursiveNetCache.put(frozenKey, computed);
        return computed;
    }

    private int getProcessSuffixHash(int offset, int length) {
        int endHash = this.processHashPrefixes.getInt(offset + length);
        int startHash = this.processHashPrefixes.getInt(offset);
        return endHash - startHash * this.processHashPowers.getInt(length);
    }

    private int findRecursiveRequestIndex(AEKey what) {
        for (int i = this.requestStack.size() - 1; i >= 0; i--) {
            if (this.requestStack.get(i)
                .equals(what)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * @param runs how often each process runs, see {@link #getCycleBatchRuns}, or null for once each
     */
    private RecursiveNet computeRecursiveNet(RecursiveNetKey key, @Nullable long[] runs) {
        recordPerformanceCount("recursive-net-analysis", 1);
        var netByKey = KeyCounter.checked();
        var inputKeys = new ObjectOpenHashSet<AEKey>();
        var includedPatterns = new ObjectOpenHashSet<IPatternDetails>();
        for (int i = 0; i < key.processCount(); i++) {
            var process = key.processAt(i);
            process.accumulateNet(netByKey, runs == null ? 1 : runs[i]);
            process.accumulateInputKeys(inputKeys);
            includedPatterns.add(process.details);
        }

        expandRecursiveNetClosure(netByKey, inputKeys, includedPatterns);

        boolean hasPositiveNet = false;
        for (var entry : netByKey) {
            if (entry.getLongValue() > 0) {
                hasPositiveNet = true;
                break;
            }
        }

        return new RecursiveNet(
            key.requestIndex(),
            netByKey,
            inputKeys,
            hasPositiveNet && netByKey.get(key.what()) >= 0);
    }

    public long getExpandedPatternNetOutput(IPatternDetails pattern, AEKey what) {
        var outputsByKey = this.expandedPatternNetOutputCache
            .computeIfAbsent(pattern, ignored -> new AEKey2LongMap.OpenHashMap());
        return outputsByKey.computeIfAbsent(what, key -> computeExpandedPatternNetOutput(pattern, (AEKey) key));
    }

    private long computeExpandedPatternNetOutput(IPatternDetails pattern, AEKey what) {
        long directOutput = getPatternOutputCount(pattern, what);
        if (directOutput <= 0) {
            return 0;
        }

        var netByKey = KeyCounter.checked();
        var includedPatterns = new ObjectOpenHashSet<IPatternDetails>();
        includedPatterns.add(pattern);
        accumulatePatternNet(netByKey, pattern);
        expandRecursiveNetClosure(netByKey, null, includedPatterns);

        return netByKey.get(what);
    }

    /**
     * Whether the fully expanded recursive closure of the pattern has any positive net output for any key. A closure
     * without any positive net can never grow the simulated inventory by crafting, so the SCC can be served natively
     * from seed inventory without falling back to a legacy transaction.
     */
    public boolean hasPositiveRecursiveNet(IPatternDetails pattern) {
        return this.positiveRecursiveNetCache.computeIfAbsent(pattern, this::computeHasPositiveRecursiveNet);
    }

    private boolean computeHasPositiveRecursiveNet(IPatternDetails pattern) {
        var netByKey = KeyCounter.checked();
        var includedPatterns = new ObjectOpenHashSet<IPatternDetails>();
        includedPatterns.add(pattern);
        accumulatePatternNet(netByKey, pattern);
        expandRecursiveNetClosure(netByKey, null, includedPatterns);
        for (var entry : netByKey) {
            if (entry.getLongValue() > 0) {
                return true;
            }
        }
        return false;
    }

    public RecursivePatternBatch getRecursivePatternBatch(IPatternDetails pattern, AEKey what) {
        var batchesByKey = this.recursivePatternBatchCache
            .computeIfAbsent(pattern, ignored -> new Object2ObjectOpenHashMap<>());
        return batchesByKey.computeIfAbsent(what, key -> computeRecursivePatternBatch(pattern, key));
    }

    private RecursivePatternBatch computeRecursivePatternBatch(IPatternDetails pattern, AEKey what) {
        long directOutput = getPatternOutputCount(pattern, what);
        if (directOutput <= 0) {
            return new RecursivePatternBatch(1, 0);
        }

        // Only the single-root pass is needed for SCC eligibility: a cycle that only turns positive after multiple
        // root crafts can never be native (rootTimes must be 1), so scanning further is wasted work whose result is
        // ignored by the local fallback anyway.
        boolean rootConsumesTarget = getPatternInputCount(pattern, what) > 0;
        var netByKey = KeyCounter.checked();
        var recursiveUse = new RecursiveUse(rootConsumesTarget);
        accumulatePatternNet(netByKey, pattern, 1);
        boolean expanded;
        try {
            expanded = expandRecursiveBatchNet(netByKey, what, recursiveUse);
        } catch (AmountOverflowException unavailableNativeBatch) {
            // This is a topology probe, not requested production. A losing cycle can grow its hypothetical
            // deficit without bound. Let the local planner determine the actual demand and report any overflow there.
            expanded = false;
        }
        if (!expanded) {
            return new RecursivePatternBatch(1, directOutput);
        }

        if (!recursiveUse.get()) {
            return new RecursivePatternBatch(1, directOutput);
        }

        long netOutput = netByKey.get(what);
        return new RecursivePatternBatch(1, netOutput > 0 ? netOutput : directOutput);
    }

    /**
     * Checks whether a recursive seed is available. Positive-net recursive closures do not net-consume their seed, so
     * the immutable network snapshot remains authoritative even when the current local transaction has already counted
     * the seed in {@code requiredExtract}.
     */
    public static boolean hasRecursiveSeedAvailability(CraftingSimulationState networkInventory,
        CraftingSimulationState localInventory, AEKey seed, long requiredAmount, long locallyExtractedAmount,
        boolean seedIsRequested) {
        long localAvailable = localInventory.getAvailableNonProducedAmount(seed);
        if (seedIsRequested) {
            localAvailable = LongMath.saturatedAdd(localAvailable, locallyExtractedAmount);
        }
        long networkAvailable = networkInventory.getOriginalAmount(seed);
        return Math.max(networkAvailable, localAvailable) >= requiredAmount;
    }

    private RecursiveSeed getRecursiveSeed(CraftingSimulationState inv, RecursiveNet recursiveNet, AEKey what,
        long locallyExtractedAmount) {
        for (AEKey seed : recursiveNet.inputKeys()) {
            if (recursiveNet.netByKey()
                .get(seed) < 0 || isReserveProtectedMissingSeed(seed)) {
                continue;
            }
            long amount = getRecursiveSeedAmount(seed, recursiveNet.requestIndex());
            if (hasRecursiveSeedAvailability(
                this.networkInv,
                inv,
                seed,
                amount,
                locallyExtractedAmount,
                seed.equals(what))) {
                return new RecursiveSeed(seed, amount);
            }
        }
        return null;
    }

    private long getRecursiveSeedAmount(AEKey seed, int requestIndex) {
        if (requestIndex >= 0 && requestIndex < this.processStack.size()) {
            for (int i = requestIndex; i < this.processStack.size(); i++) {
                var process = this.processStack.get(i);
                long amount = process.getInputCount(seed);
                if (amount > 0) {
                    return amount;
                }
            }
        }
        return 1;
    }

    private RecursiveSeed getMissingRecursiveSeed(RecursiveNet recursiveNet, AEKey what) {
        int requestIndex = recursiveNet.requestIndex();
        if (requestIndex >= 0 && requestIndex < this.processStack.size()) {
            for (AEKey seed : recursiveNet.inputKeys()) {
                if (seed.equals(what) || recursiveNet.netByKey()
                    .get(seed) < 0 || isReserveProtectedMissingSeed(seed)) {
                    continue;
                }
                return new RecursiveSeed(seed, getRecursiveSeedAmount(seed, requestIndex));
            }
        }
        return null;
    }

    private void addRecursiveMissingSeed(AEKey what, long amount) {
        if (hasRealSeededRecursiveRequestFor(what)) {
            clearRecursiveMissingSeed(what);
            return;
        }
        if (this.realRecursiveSeeds.contains(what)) {
            clearRecursiveMissingSeed(what);
            return;
        }
        long existing = this.recursiveMissingSeeds.get(what);
        if (existing >= amount) {
            return;
        }

        long delta = amount - existing;
        this.recursiveMissingSeeds.add(what, delta);
    }

    /**
     * Records a seed cut resolved by the graph executor in the shared recursive bookkeeping.
     */
    public void recordGraphRecursiveSeed(AEKey recursiveRoot, AEKey what, long required, long allocated, long missing,
        long reserve) {
        if (missing > 0) {
            addRecursiveMissingSeed(what, missing);
        } else if (required > 0 && allocated >= required) {
            clearRecursiveMissingSeed(what);
            this.realSeededRecursiveRequests.add(recursiveRoot);
            this.realRecursiveSeeds.add(what);
            this.realSeededRecursiveKeys.add(what);
        }
        if (reserve > 0) {
            long existing = this.recursiveReserveCandidates.get(what);
            if (existing < reserve) {
                this.recursiveReserveCandidates.add(what, reserve - existing);
            }
        }
    }

    /**
     * Try another producer only for the bootstrap material, retaining the growing recipe for bulk production.
     */
    public void craftGraphSeed(AEKey what, long amount, IPatternDetails growingPattern,
        CraftingSimulationState inventory) throws InterruptedException {
        for (var pattern : getCraftingFor(what)) {
            if (pattern == growingPattern || CraftingTreeProcess.emptyInputSlot(pattern) >= 0) continue;
            long output = getPatternOutputCount(pattern, what);
            if (output <= 0) continue;
            var marker = createCalculationMarker();
            var child = new ChildCraftingSimulationState(inventory);
            var root = new CraftingTreeNode(this.craftingService, this, what, 1, null, -1);
            var process = new CraftingTreeProcess(this.craftingService, this, pattern, root);
            try {
                process.request(child, divideCeil(amount, output));
                boolean addedMissing = false;
                for (var entry : this.missing) {
                    if (entry.getLongValue() > marker.missingItems()
                        .get(entry.getKey())) addedMissing = true;
                }
                for (var entry : this.recursiveMissingSeeds) {
                    if (entry.getLongValue() > marker.recursiveMissingSeeds()
                        .get(entry.getKey())) addedMissing = true;
                }
                if (!addedMissing && child.getAvailableAmount(what) >= amount) {
                    child.applyDiff(inventory);
                    return;
                }
            } catch (CraftBranchFailure ignored) {
                // This candidate cannot provide a real seed; try the next without changing the plan.
            }
            restoreCalculationMarker(marker);
        }
    }

    private void clearRecursiveMissingSeed(AEKey what) {
        this.recursiveMissingSeeds.remove(what);
        this.missing.remove(what);
    }

    private void applyRecursiveIngredientReserve(CraftingSimulationState inv) throws InterruptedException {
        if (this.recursiveIngredientReserveAmount <= 0 || this.recursiveReserveCandidates.isEmpty()) {
            return;
        }

        var protectedMissingSeeds = getRecursiveMissingSeedsMarker();
        this.reserveProtectedMissingSeeds = protectedMissingSeeds;
        this.applyingRecursiveIngredientReserve = true;
        try {
            var reserveCandidates = new ObjectArrayList<AEKey>();
            this.recursiveReserveCandidates.forEach((entryKey, entryAmount) -> reserveCandidates.add(entryKey));
            for (int i = 0; i < reserveCandidates.size(); i++) {
                var what = reserveCandidates.get(i);
                if (protectedMissingSeeds.get(what) > 0) {
                    continue;
                }

                long reservePerBatch = this.recursiveReserveCandidates.get(what);
                if (reservePerBatch <= 0) {
                    continue;
                }

                long targetReserve = Math.min(
                    LongMath.saturatedMultiply(this.recursiveIngredientReserveAmount, reservePerBatch),
                    inv.getOriginalAmount(what));
                if (targetReserve <= 0) {
                    continue;
                }

                long available = inv.getAvailableAmount(what);
                if (available >= targetReserve) {
                    continue;
                }

                long deficit = targetReserve - available;
                if (getCraftingFor(what).isEmpty()) {
                    long returned = inv.returnExtractedForReserve(what, deficit);
                    if (returned > 0) {
                        this.missing.add(what, returned);
                    }
                    continue;
                }

                var branchInv = new ChildCraftingSimulationState(inv);
                var branchMarker = createRecursiveReserveBranchMarker();
                this.recursiveReserveBlockedByMissingSeed = false;
                try {
                    reserveLocalBranch(what, deficit, branchInv);
                    if (this.recursiveReserveBlockedByMissingSeed) {
                        restoreRecursiveReserveBranchMarker(branchMarker);
                        continue;
                    }
                    branchInv.applyDiff(inv);
                } catch (CraftBranchFailure failure) {
                    if (this.recursiveReserveBlockedByMissingSeed) {
                        restoreRecursiveReserveBranchMarker(branchMarker);
                        continue;
                    }
                    if (failure.hasExplicitMessageKey()) {
                        throw reported(failure);
                    }
                    restoreRecursiveReserveBranchMarker(branchMarker);
                    this.missing.add(what, deficit);
                } finally {
                    this.recursiveReserveBlockedByMissingSeed = false;
                }
            }
        } finally {
            restoreProtectedRecursiveMissingSeeds(protectedMissingSeeds);
            this.applyingRecursiveIngredientReserve = false;
            this.reserveProtectedMissingSeeds = null;
            this.recursiveReserveBlockedByMissingSeed = false;
        }
    }

    private void reserveLocalBranch(AEKey what, long deficit, ChildCraftingSimulationState branchInv)
        throws InterruptedException, CraftBranchFailure {
        var graph = this.graph;
        var node = graph == null ? null : graph.getNodeFor(what);
        if (node != null && !node.isLocalUnit()) {
            CraftingGraphEdge feedback = null;
            for (var edge : node.getInputs()) {
                if (edge.producer() == node) {
                    feedback = edge;
                    break;
                }
            }
            long gain = feedback == null ? 0 : node.getOutputPerCraft() - feedback.amountPerCraft();
            if (gain > 0 && this.realSeededRecursiveKeys.contains(what)) {
                long times = divideCeil(deficit, gain);
                // The main plan already bootstrapped this loop. Plan its extra net production directly;
                // a local compatibility transaction would try to acquire the same seed a second time.
                for (var edge : node.getInputs()) {
                    if (edge == feedback) continue;
                    long needed = KeyAmounts.multiply(edge.inputKey(), edge.amountPerCraft(), times);
                    var input = new CraftingTreeNode(this.craftingService, this, edge.inputKey(), 1, null, -1);
                    input.request(branchInv, needed, null);
                }
                branchInv.insert(what, KeyAmounts.multiply(what, gain, times), Actionable.MODULATE);
                branchInv.addCrafting(node.getPattern(), times);
                branchInv.addStackBytes(what, feedback.amountPerCraft(), times);
                branchInv.addBytes(times);
                return;
            }
        }
        if (node != null && node.getLocalComponentId() >= 0) {
            var component = graph.getTopology()
                .getComponents()
                .get(node.getLocalComponentId());
            var plan = previewLocalComponent(component.nodes(), node, deficit, branchInv);
            var transaction = new ChildCraftingSimulationState(branchInv);
            plan.commit(this, transaction);
            extractLocalBoundaries(plan.boundaryDemands(), transaction);
            transaction.applyDiff(branchInv);
            return;
        }
        var patterns = node != null && node.isLocalUnit() ? node.getPatternCandidates() : getCraftingFor(what);
        var unitPlan = previewLocalUnit(what, patterns, deficit, Set.of(what), branchInv);
        commitLocalPlanWithBoundaries(unitPlan, branchInv);
    }

    private RecursiveReserveBranchMarker createRecursiveReserveBranchMarker() {
        return new RecursiveReserveBranchMarker(createCalculationMarker());
    }

    private void restoreRecursiveReserveBranchMarker(RecursiveReserveBranchMarker marker) {
        restoreCalculationMarker(marker.calculationMarker());
    }

    /**
     * Captures calculation-global state which is not part of a {@link ChildCraftingSimulationState} diff.
     */
    public CalculationMarker createCalculationMarker() {
        var recursiveFinalOutputInputs = snapshotSet(this.recursiveFinalOutputInputs);
        var recursiveReserveCandidates = KeyCounter.checked();
        recursiveReserveCandidates.addAll(this.recursiveReserveCandidates);
        KeyCounter reserveProtectedMissingSeeds = null;
        if (this.reserveProtectedMissingSeeds != null) {
            reserveProtectedMissingSeeds = KeyCounter.checked();
            reserveProtectedMissingSeeds.addAll(this.reserveProtectedMissingSeeds);
        }
        return new CalculationMarker(
            getMissingItemsMarker(),
            getRecursiveMissingSeedsMarker(),
            getRealSeededRecursiveRequestsMarker(),
            getRealRecursiveSeedsMarker(),
            getRealSeededRecursiveKeysMarker(),
            recursiveFinalOutputInputs,
            recursiveReserveCandidates,
            getIntermediateFinalOutputMarker(),
            reserveProtectedMissingSeeds,
            this.missingSuppression,
            this.recursiveMissingSeedSuppression,
            this.applyingRecursiveIngredientReserve,
            this.recursiveReserveBlockedByMissingSeed);
    }

    public void restoreCalculationMarker(CalculationMarker marker) {
        restoreMissingItemsMarker(marker.missingItems());
        restoreRecursiveMissingSeedsMarker(marker.recursiveMissingSeeds());
        restoreRealSeededRecursiveRequestsMarker(marker.realSeededRecursiveRequests());
        restoreRealRecursiveSeedsMarker(marker.realRecursiveSeeds());
        restoreRealSeededRecursiveKeysMarker(marker.realSeededRecursiveKeys());
        this.recursiveFinalOutputInputs.clear();
        this.recursiveFinalOutputInputs.addAll(marker.recursiveFinalOutputInputs());
        this.recursiveReserveCandidates.clear();
        this.recursiveReserveCandidates.addAll(marker.recursiveReserveCandidates());
        restoreIntermediateFinalOutputMarker(marker.intermediateFinalOutputAmount());
        if (marker.reserveProtectedMissingSeeds() == null) {
            this.reserveProtectedMissingSeeds = null;
        } else {
            this.reserveProtectedMissingSeeds = KeyCounter.checked();
            this.reserveProtectedMissingSeeds.addAll(marker.reserveProtectedMissingSeeds());
        }
        this.missingSuppression = marker.missingSuppression();
        this.recursiveMissingSeedSuppression = marker.recursiveMissingSeedSuppression();
        this.applyingRecursiveIngredientReserve = marker.applyingRecursiveIngredientReserve();
        this.recursiveReserveBlockedByMissingSeed = marker.recursiveReserveBlockedByMissingSeed();
    }

    public CalculationDelta createCalculationDelta(CalculationMarker before) {
        return new CalculationDelta(
            positiveCounterDelta(before.missingItems(), this.missing),
            increasedCounterTargets(before.recursiveMissingSeeds(), this.recursiveMissingSeeds),
            setDelta(before.realSeededRecursiveRequests(), this.realSeededRecursiveRequests),
            setDelta(before.realRecursiveSeeds(), this.realRecursiveSeeds),
            setDelta(before.realSeededRecursiveKeys(), this.realSeededRecursiveKeys),
            setDelta(before.recursiveFinalOutputInputs(), this.recursiveFinalOutputInputs),
            increasedCounterTargets(before.recursiveReserveCandidates(), this.recursiveReserveCandidates),
            Math.max(0, this.intermediateFinalOutputAmount - before.intermediateFinalOutputAmount()));
    }

    public void mergeCalculationDelta(CalculationDelta delta) {
        this.missing.addAll(delta.missingItems());
        mergeCounterMaximum(this.recursiveMissingSeeds, delta.recursiveMissingSeeds());
        this.realSeededRecursiveRequests.addAll(delta.realSeededRecursiveRequests());
        this.realRecursiveSeeds.addAll(delta.realRecursiveSeeds());
        this.realSeededRecursiveKeys.addAll(delta.realSeededRecursiveKeys());
        this.recursiveFinalOutputInputs.addAll(delta.recursiveFinalOutputInputs());
        mergeCounterMaximum(this.recursiveReserveCandidates, delta.recursiveReserveCandidates());
        addIntermediateFinalOutput(delta.intermediateFinalOutputAmount());
    }

    private static KeyCounter positiveCounterDelta(KeyCounter before, KeyCounter after) {
        var result = KeyCounter.checked();
        after.forEach((entryKey, entryAmount) -> {
            long delta = entryAmount - before.get(entryKey);
            if (delta > 0) {
                result.add(entryKey, delta);
            }
        });
        return result;
    }

    private static KeyCounter increasedCounterTargets(KeyCounter before, KeyCounter after) {
        var result = KeyCounter.checked();
        after.forEach((entryKey, entryAmount) -> {
            if (entryAmount > before.get(entryKey)) {
                result.add(entryKey, entryAmount);
            }
        });
        return result;
    }

    private static void mergeCounterMaximum(KeyCounter target, KeyCounter additions) {
        additions.forEach((entryKey, entryAmount) -> {
            long current = target.get(entryKey);
            if (entryAmount > current) {
                target.add(entryKey, entryAmount - current);
            }
        });
    }

    private static <T> Set<T> setDelta(Set<T> before, Set<T> after) {
        Set<T> result = null;
        for (var key : after) {
            if (!before.contains(key)) {
                if (result == null) result = new ObjectOpenHashSet<>(Math.min(4, after.size()));
                result.add(key);
            }
        }
        return result == null ? Set.of() : Collections.unmodifiableSet(result);
    }

    /**
     * Starts a legacy compatibility unit. Requests outside {@code scope} are exposed as graph boundary demands instead
     * of recursively expanding another legacy subtree.
     */
    public LocalUnitContext enterLocalUnit(Set<AEKey> scope) {
        if (this.localUnitMode) {
            throw new IllegalStateException("Nested local crafting units are not supported");
        }
        this.localOperations = 0;
        this.localOperationLimit = Math.max(100_000L, (long) scope.size() * 4096);
        this.localUnitMode = true;
        this.localUnitScope = Set.copyOf(scope);
        return new LocalUnitContext(this, createCalculationMarker());
    }

    public boolean interceptLocalBoundaryRequest(AEKey what, long amount, CraftingSimulationState inventory) {
        if (!interceptLocalBoundaryAvailability(what)) return false;
        inventory.recordBoundaryRequest(what, amount);
        return true;
    }

    public boolean interceptLocalBoundaryAvailability(AEKey what) {
        if (!this.localUnitMode || this.localUnitScope == null || this.localUnitScope.contains(what)) return false;
        for (var key : this.localUnitScope) if (key.getPrimaryKey() == what.getPrimaryKey()) return false;
        return true;
    }

    long localBoundaryAvailability(AEKey what, CraftingSimulationState inventory, long wanted, long unit)
        throws InterruptedException {
        long available = Math.max(inventory.getAvailableAmount(what), boundaryCapacity(what, null));
        return Math.min(wanted, available / unit);
    }

    public boolean isLocalUnitMode() {
        return this.localUnitMode;
    }

    private void commitLocalPlanWithBoundaries(LocalPatternPlan plan, ChildCraftingSimulationState parent)
        throws CraftBranchFailure {
        var marker = createCalculationMarker();
        var transaction = new ChildCraftingSimulationState(parent);
        try {
            plan.commit(this, transaction);
            extractLocalBoundaries(plan.boundaryDemands(), transaction);
            transaction.applyDiff(parent);
        } catch (RuntimeException | Error failure) {
            restoreCalculationMarker(marker);
            throw failure;
        }
    }

    private static void extractLocalBoundaries(KeyCounter boundaries, ChildCraftingSimulationState transaction)
        throws CraftBranchFailure {
        for (var boundary : boundaries) {
            long extracted = transaction.extract(boundary.getKey(), boundary.getLongValue(), Actionable.MODULATE);
            if (extracted < boundary.getLongValue()) {
                throw CraftBranchFailure.diagnosed(
                    boundary.getKey(),
                    boundary.getLongValue() - extracted,
                    PlayerMessages.CraftingBoundaryExtractionFailed,
                    "required=" + boundary.getLongValue()
                        + ", extracted="
                        + extracted
                        + ", key="
                        + boundary.getKey()
                            .toTag());
            }
            transaction.addStackBytes(boundary.getKey(), extracted, 1);
        }
    }

    private void exitLocalUnit() {
        if (!this.localUnitMode) throw new IllegalStateException("No local crafting unit is active");
        this.localUnitMode = false;
        this.localUnitScope = null;
    }

    public static class LocalUnitContext implements AutoCloseable {

        private final CraftingCalculation calculation;
        private final CalculationMarker marker;
        private boolean closed;

        private LocalUnitContext(CraftingCalculation calculation, CalculationMarker marker) {
            this.calculation = calculation;
            this.marker = marker;
        }

        public CalculationDelta calculationDelta() {
            if (this.closed) throw new IllegalStateException("Local crafting unit is already closed");
            return this.calculation.createCalculationDelta(this.marker);
        }

        public void rollback() {
            if (this.closed) {
                throw new IllegalStateException("Local crafting unit is already closed");
            }
            this.closed = true;
            this.calculation.exitLocalUnit();
            this.calculation.restoreCalculationMarker(this.marker);
        }

        @Override
        public void close() {
            if (!this.closed) {
                rollback();
            }
        }
    }

    private void restoreProtectedRecursiveMissingSeeds(KeyCounter protectedSeeds) {
        protectedSeeds.forEach((entryKey, entryAmount) -> {
            long current = this.recursiveMissingSeeds.get(entryKey);
            if (current < entryAmount) {
                this.recursiveMissingSeeds.add(entryKey, entryAmount - current);
            }
        });
    }

    private void addRecursiveMissingSeedsToPlan() {
        this.recursiveMissingSeeds.forEach((entryKey, entryAmount) -> {
            if (hasRealSeededRecursiveRequestFor(entryKey) || this.realRecursiveSeeds.contains(entryKey)
                || this.realSeededRecursiveKeys.contains(entryKey)
                || this.missing.get(entryKey) >= entryAmount) {
                return;
            }
            this.missing.add(entryKey, entryAmount);
        });
    }

    private void clearResolvedRecursiveMissingItems(CraftingSimulationState inv) {
        if (this.missing.isEmpty()) return;
        var resolved = new ObjectArrayList<AEKey>();
        var net = new AEKey2LongMap.CheckedOpenHashMap(this.missing.size());
        this.missing.forEach((key, amount) -> {
            if (this.realSeededRecursiveKeys.contains(key) || this.realRecursiveSeeds.contains(key)
                || hasRealSeededRecursiveRequestFor(key)) {
                resolved.add(key);
            } else if (this.recursiveMissingSeeds.get(key) <= 0) {
                net.put(key, 0);
            }
        });
        inv.addNetCraftedAmounts(net);
        net.forEachEntry((key, amount) -> { if (amount >= this.missing.get(key)) resolved.add(key); });
        Object[] keys = resolved.elements();
        for (int i = 0, size = resolved.size(); i < size; i++) this.missing.remove((AEKey) keys[i]);
    }

    private boolean hasRealSeededRecursiveRequestFor(AEKey seed) {
        if (isReserveProtectedMissingSeed(seed)) {
            return false;
        }
        for (AEKey recursiveRoot : this.realSeededRecursiveRequests) {
            var recursiveNet = getRecursiveNet(recursiveRoot);
            if (recursiveNet != null && recursiveNet.netByKey()
                .get(seed) >= 0) {
                return true;
            }
        }
        return false;
    }

    private boolean isReserveProtectedMissingSeed(AEKey what) {
        return this.reserveProtectedMissingSeeds != null && this.reserveProtectedMissingSeeds.get(what) > 0;
    }

    private void addRealSeededRecursiveKeys(KeyCounter netByKey) {
        netByKey.forEach((entryKey, entryAmount) -> {
            if (entryAmount >= 0) {
                if (isReserveProtectedMissingSeed(entryKey)) {
                    return;
                }
                this.realSeededRecursiveKeys.add(entryKey);
                clearRecursiveMissingSeed(entryKey);
            }
        });
    }

    private void addRecursiveReserveCandidates(RecursiveNet recursiveNet) {
        recursiveNet.netByKey()
            .forEach((entryKey, entryAmount) -> {
                if (entryAmount < 0 || isReserveProtectedMissingSeed(entryKey)) {
                    return;
                }

                long reservePerBatch = entryAmount;
                if (reservePerBatch <= 0 && recursiveNet.inputKeys()
                    .contains(entryKey)) {
                    reservePerBatch = getRecursiveSeedAmount(entryKey, recursiveNet.requestIndex());
                }
                if (reservePerBatch <= 0) {
                    return;
                }

                long existing = this.recursiveReserveCandidates.get(entryKey);
                if (existing < reservePerBatch) {
                    this.recursiveReserveCandidates.add(entryKey, reservePerBatch - existing);
                }
            });
    }

    private void expandRecursiveNetClosure(KeyCounter netByKey, @Nullable Collection<AEKey> inputKeys,
        Set<IPatternDetails> includedPatterns) {
        // Collect all currently negative keys once, then expand each until it turns positive or has no new pattern.
        // Newly negative keys introduced by an expansion are appended to the queue, so the whole net table is only
        // scanned once instead of on every closure round.
        var pending = new ObjectArrayList<AEKey>();
        var queued = new ObjectOpenHashSet<AEKey>();
        netByKey.forEach((entryKey, entryAmount) -> {
            if (entryAmount < 0 && queued.add(entryKey)) {
                pending.add(entryKey);
            }
        });

        for (int i = 0; i < pending.size(); i++) {
            var key = pending.get(i);
            while (netByKey.get(key) < 0) {
                var patterns = this.getCraftingFor(key);
                IPatternDetails selected = null;
                for (int j = 0, size = patterns.size(); j < size; j++) {
                    var pattern = patterns.get(j);
                    if (includedPatterns.add(pattern)) {
                        selected = pattern;
                        break;
                    }
                }
                if (selected == null) {
                    break;
                }
                accumulatePatternNet(netByKey, inputKeys, selected, 1);
                netByKey.forEach((entryKey, entryAmount) -> {
                    if (entryAmount < 0 && queued.add(entryKey)) {
                        pending.add(entryKey);
                    }
                });
            }
        }
    }

    private boolean expandRecursiveBatchNet(KeyCounter netByKey, AEKey target, RecursiveUse recursiveUse) {
        for (int guard = 0; guard < 128; guard++) {
            AEKey missingKey = null;
            long missingAmount = 0;
            for (var entry : netByKey) {
                if (entry.getLongValue() < 0) {
                    missingKey = entry.getKey();
                    missingAmount = LongMath.saturatedSubtract(0, entry.getLongValue());
                    break;
                }
            }

            if (missingKey == null) {
                return true;
            }

            IPatternDetails selectedPattern = null;
            long outputAmount = 0;
            var candidates = this.getCraftingFor(missingKey);
            for (int i = 0, size = candidates.size(); i < size; i++) {
                var candidate = candidates.get(i);
                outputAmount = getPatternOutputCount(candidate, missingKey);
                if (outputAmount > 0) {
                    selectedPattern = candidate;
                    break;
                }
            }

            if (selectedPattern == null) {
                return recursiveUse.get() && netByKey.get(target) > 0;
            }

            if (getPatternInputCount(selectedPattern, target) > 0) {
                recursiveUse.set();
            }
            long times = divideCeil(missingAmount, outputAmount);
            accumulatePatternNet(netByKey, selectedPattern, times);
        }

        return false;
    }

    public AEKey getOutput() {
        return output;
    }

    public KeyCounter getMissingItems() {
        return missing;
    }

    public @Nullable CraftingTreeNode getTree() {
        return tree;
    }

    public long getIntermediateFinalOutputAmount() {
        return intermediateFinalOutputAmount;
    }

    public void addIntermediateFinalOutput(long amount) {
        this.intermediateFinalOutputAmount = KeyAmounts.add(this.output, this.intermediateFinalOutputAmount, amount);
    }

    public void addRecursiveIntermediateFinalOutput(long amount) {
        this.intermediateFinalOutputAmount = KeyAmounts.add(this.output, this.intermediateFinalOutputAmount, amount);
    }

    public void addRecursiveFinalOutputInput(AEKey what) {
        this.recursiveFinalOutputInputs.add(what);
    }

    public boolean isRecursiveFinalOutputInput(AEKey what) {
        return this.recursiveFinalOutputInputs.contains(what);
    }

    public void addIntermediateFinalOutputInput(AEKey what, long amount) {
        if (what.equals(this.output)) {
            addIntermediateFinalOutput(amount);
        }
    }

    public long getIntermediateFinalOutputMarker() {
        return this.intermediateFinalOutputAmount;
    }

    public void restoreIntermediateFinalOutputMarker(long marker) {
        this.intermediateFinalOutputAmount = marker;
    }

    public KeyCounter getRecursiveMissingSeedsMarker() {
        var marker = KeyCounter.checked();
        marker.addAll(this.recursiveMissingSeeds);
        return marker;
    }

    public void restoreRecursiveMissingSeedsMarker(KeyCounter marker) {
        this.recursiveMissingSeeds.clear();
        this.recursiveMissingSeeds.addAll(marker);
    }

    public Set<AEKey> getRealSeededRecursiveRequestsMarker() {
        return snapshotSet(this.realSeededRecursiveRequests);
    }

    public void restoreRealSeededRecursiveRequestsMarker(Set<AEKey> marker) {
        this.realSeededRecursiveRequests.clear();
        this.realSeededRecursiveRequests.addAll(marker);
    }

    public void addRealSeededRecursiveRequests(Collection<AEKey> requests) {
        this.realSeededRecursiveRequests.addAll(requests);
    }

    public Set<AEKey> getRealRecursiveSeedsMarker() {
        return snapshotSet(this.realRecursiveSeeds);
    }

    public void restoreRealRecursiveSeedsMarker(Set<AEKey> marker) {
        this.realRecursiveSeeds.clear();
        this.realRecursiveSeeds.addAll(marker);
    }

    public void addRealRecursiveSeeds(Collection<AEKey> seeds) {
        for (AEKey seed : seeds) {
            if (!isReserveProtectedMissingSeed(seed)) {
                this.realRecursiveSeeds.add(seed);
            }
        }
    }

    public Set<AEKey> getRealSeededRecursiveKeysMarker() {
        return snapshotSet(this.realSeededRecursiveKeys);
    }

    public void restoreRealSeededRecursiveKeysMarker(Set<AEKey> marker) {
        this.realSeededRecursiveKeys.clear();
        this.realSeededRecursiveKeys.addAll(marker);
    }

    public void addRealSeededRecursiveKeys(Collection<AEKey> keys) {
        for (AEKey key : keys) {
            if (!isReserveProtectedMissingSeed(key)) {
                this.realSeededRecursiveKeys.add(key);
            }
        }
    }

    public void applyRecursiveMissingSeedPreview(KeyCounter clearedSeeds, KeyCounter addedSeeds) {
        clearedSeeds.forEach((entryKey, entryAmount) -> {
            if (!isReserveProtectedMissingSeed(entryKey)) {
                clearRecursiveMissingSeed(entryKey);
            }
        });
        this.recursiveMissingSeeds.addAll(addedSeeds);
    }

    public KeyCounter getMissingItemsMarker() {
        var marker = KeyCounter.checked();
        marker.addAll(this.missing);
        return marker;
    }

    public void restoreMissingItemsMarker(KeyCounter marker) {
        this.missing.clear();
        this.missing.addAll(marker);
    }

    public long getNetworkAmount(AEKey what) {
        return this.networkInv.getSnapshotAmount(what);
    }

    /** A partially stocked ingredient occurs in both counters. Report its original stock exactly once. */
    public void forEachInitialStock(CraftingPlan plan, ObjLongConsumer<AEKey> consumer) {
        var used = plan.usedItems();
        used.forEach((key, count) -> {
            long amount = getNetworkAmount(key);
            if (amount > 0 && count > 0) consumer.accept(key, amount);
        });
        plan.missingItems()
            .forEach((key, missing) -> {
                if (used.get(key) > 0) return;
                long amount = getNetworkAmount(key);
                if (amount > 0 && missing > 0) consumer.accept(key, amount);
            });
    }

    public World getLevel() {
        return this.level;
    }

    /**
     * returns true if this needs more simulation.
     *
     * @param micros microseconds of simulation
     * @return true if this needs more simulation
     */
    public boolean simulateFor(int micros) {
        synchronized (this.monitor) {
            if (this.done || this.cancelled) {
                return false;
            }

            this.watch.reset();
            this.watch.start();
            this.time = micros;
            this.running = true;

            AELog.craftingDebug("main thread is now going to sleep");

            this.monitor.notify();

            while (!this.cancelled) {
                final Runnable task = this.steppingThreadTask;
                if (task != null) {
                    task.run();
                    this.steppingThreadTask = null;
                    this.monitor.notifyAll();
                    continue;
                }
                if (!this.running) {
                    break;
                }
                try {
                    this.monitor.wait();
                } catch (InterruptedException ignored) {}
            }

            AELog.craftingDebug("main thread is now active");
        }

        return !this.done && !this.cancelled;
    }

    private void logCraftingJob(CraftingPlan plan) {
        if (AELog.isCraftingLogEnabled()) {
            StringBuilder message = new StringBuilder();
            message.append(
                "CraftingCalculation issued by %s requesting [%dx%s] breakdown:\n"
                    .formatted(this.requesterName, this.requestedAmount, this.output));
            for (int i = 0; i < this.attempts.size(); i++) {
                var attempt = this.attempts.get(i);
                message.append(
                    " - %s in %d ms\n".formatted(
                        attempt.description(),
                        attempt.stopwatch()
                            .elapsed(TimeUnit.MILLISECONDS)));
            }
            message.append(
                " - final plan: %d (%d bytes)".formatted(
                    plan.finalOutput()
                        .amount(),
                    plan.bytes()));

            if (unavailableReasons != null) {
                for (var entry : plan.missingItems()) {
                    var reason = unavailableReason(entry.getKey());
                    if (reason != null) message.append("\n - unavailable: ")
                        .append(reason.getMessage());
                }
            }

            AELog.crafting(message.toString());
        }
    }

    public int getTreeDepth() {
        var tree = this.tree;
        return tree == null ? getMaxRequestDepth() : tree.getDepth();
    }

    public long getTreeNodeCount() {
        var tree = this.tree;
        if (tree != null) {
            return tree.getNodeCount();
        }
        var graph = this.graph;
        return graph == null ? 0 : graph.getNodeCount();
    }

    public long getPatternNodeCount() {
        var tree = this.tree;
        if (tree != null) {
            return tree.getPatternNodeCount();
        }
        long result = 0;
        var graph = this.graph;
        if (graph != null) {
            for (var node : graph.getAllNodes()) {
                if (node.getPattern() != null) {
                    result++;
                }
            }
        }
        return result;
    }

    public int getMaxRequestDepth() {
        return this.maxRequestDepth;
    }

    public boolean isPerformanceTrackingEnabled() {
        return this.performanceLog != null;
    }

    public void recordPerformanceStage(String name, long nanos) {
        if (this.performanceLog != null) {
            this.performanceLog.stage(name, nanos);
        }
    }

    public void recordPerformanceCount(String name, long amount) {
        if (this.performanceLog != null) {
            this.performanceLog.count(name, amount);
        }
    }

    private void finishPerformanceListener(long nanos) {
        if (this.performanceLog != null) {
            this.performanceLog.finish(nanos, this);
        }
    }

    public <T> T timed(String name, InterruptibleSupplier<T> supplier) throws InterruptedException {
        if (this.performanceLog == null) {
            return supplier.get();
        }
        long start = System.nanoTime();
        try {
            return supplier.get();
        } finally {
            recordPerformanceStage(name, System.nanoTime() - start);
        }
    }

    public void runTimedCrafting(String name, CraftingRunnable runnable)
        throws InterruptedException, CraftBranchFailure {
        if (this.performanceLog == null) {
            runnable.run();
            return;
        }
        long start = System.nanoTime();
        try {
            runnable.run();
        } finally {
            recordPerformanceStage(name, System.nanoTime() - start);
        }
    }

    @FunctionalInterface
    public interface InterruptibleSupplier<T> {

        public T get() throws InterruptedException;
    }

    @FunctionalInterface
    public interface CraftingRunnable {

        public void run() throws InterruptedException, CraftBranchFailure;
    }

    private record CraftAttempt(String description, Stopwatch stopwatch) {}

    private record RecursiveSeed(AEKey what, long amount) {}

    private static class RecursiveNetKey {

        private AEKey what;
        private int requestIndex;
        private ObjectArrayList<CraftingTreeProcess> liveProcesses;
        private CraftingTreeProcess[] frozenProcesses;
        private int processOffset;
        private int processCount;
        private int hashCode;

        private static RecursiveNetKey mutableProbe() {
            return new RecursiveNetKey();
        }

        private void reset(AEKey what, int requestIndex, ObjectArrayList<CraftingTreeProcess> processes,
            int processOffset, int processCount, int processHash) {
            this.what = what;
            this.requestIndex = requestIndex;
            this.liveProcesses = processes;
            this.processOffset = processOffset;
            this.processCount = processCount;
            this.hashCode = computeHashCode(what, requestIndex, processCount, processHash);
        }

        private RecursiveNetKey freeze(ObjectPool<RecursiveNetKey> pool) {
            var processes = new CraftingTreeProcess[this.processCount];
            for (int i = 0; i < this.processCount; i++) {
                processes[i] = processAt(i);
            }
            var key = pool.acquire();
            key.what = this.what;
            key.requestIndex = this.requestIndex;
            key.frozenProcesses = processes;
            key.liveProcesses = null;
            key.processOffset = 0;
            key.processCount = processes.length;
            key.hashCode = computeHashCode(
                this.what,
                this.requestIndex,
                this.processCount,
                getProcessIdentityHash(processes));
            return key;
        }

        private static int getProcessIdentityHash(CraftingTreeProcess[] processes) {
            int result = 0;
            for (CraftingTreeProcess process : processes) {
                result = 31 * result + System.identityHashCode(process);
            }
            return result;
        }

        private static int computeHashCode(AEKey what, int requestIndex, int processCount, int processHash) {
            int result = what.hashCode();
            result = 31 * result + requestIndex;
            result = 31 * result + processCount;
            return 31 * result + processHash;
        }

        private AEKey what() {
            return this.what;
        }

        private int requestIndex() {
            return this.requestIndex;
        }

        private int processCount() {
            return this.processCount;
        }

        private CraftingTreeProcess processAt(int index) {
            if (this.frozenProcesses != null) {
                return this.frozenProcesses[index];
            }
            return this.liveProcesses.get(this.processOffset + index);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof RecursiveNetKey other) || this.hashCode != other.hashCode
                || this.requestIndex != other.requestIndex
                || this.processCount != other.processCount
                || !this.what.equals(other.what)) {
                return false;
            }
            for (int i = 0; i < this.processCount; i++) {
                if (this.processAt(i) != other.processAt(i)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            return this.hashCode;
        }
    }

    private record RecursiveNet(int requestIndex, KeyCounter netByKey, Collection<AEKey> inputKeys,
        boolean canResolve) {}

    private record RecursiveResolution(RecursiveSeed seed, boolean missingSeeds, RecursiveSeed missingSeed) {}

    public record CalculationMarker(KeyCounter missingItems, KeyCounter recursiveMissingSeeds,
        Set<AEKey> realSeededRecursiveRequests, Set<AEKey> realRecursiveSeeds, Set<AEKey> realSeededRecursiveKeys,
        Set<AEKey> recursiveFinalOutputInputs, KeyCounter recursiveReserveCandidates,
        long intermediateFinalOutputAmount, @Nullable KeyCounter reserveProtectedMissingSeeds, int missingSuppression,
        int recursiveMissingSeedSuppression, boolean applyingRecursiveIngredientReserve,
        boolean recursiveReserveBlockedByMissingSeed) {}

    public record CalculationDelta(KeyCounter missingItems, KeyCounter recursiveMissingSeeds,
        Set<AEKey> realSeededRecursiveRequests, Set<AEKey> realRecursiveSeeds, Set<AEKey> realSeededRecursiveKeys,
        Set<AEKey> recursiveFinalOutputInputs, KeyCounter recursiveReserveCandidates,
        long intermediateFinalOutputAmount) {}

    private record RecursiveReserveBranchMarker(CalculationMarker calculationMarker) {}

    public record RecursivePatternBatch(long rootTimes, long netOutput) {}

    private static class RecursiveUse {

        private boolean aBoolean;

        private RecursiveUse(boolean aBoolean) {
            this.aBoolean = aBoolean;
        }

        private boolean get() {
            return this.aBoolean;
        }

        private void set() {
            this.aBoolean = true;
        }
    }

    private static class ObjectPool<T> {

        private final ObjectArrayList<T> pool = new ObjectArrayList<>();
        private final Supplier<T> factory;
        private final int maxRetained;

        private ObjectPool(Supplier<T> factory, int maxRetained) {
            this.factory = factory;
            this.maxRetained = maxRetained;
        }

        private T acquire() {
            if (!pool.isEmpty()) {
                return pool.removeLast();
            }
            return factory.get();
        }

        private void release(T obj) {
            if (pool.size() < this.maxRetained) pool.add(obj);
        }
    }

    /**
     * How many root crafts of a cycle are tried before falling back to the batch in which every craft divides evenly,
     * see {@link #getCycleBatchRuns}.
     */
    private static final long MAX_CYCLE_BATCH_SEARCH = 1024;

    /**
     * The cycle the request for an item being requested further up runs around: the items requested from that request
     * down, and the patterns of the processes between them.
     */
    public @Nullable NoNetOutputCycle describeCycle(AEKey what) {
        int requestIndex = this.requestStack.lastIndexOf(what);
        if (requestIndex < 0) {
            return null;
        }
        var items = new ObjectArrayList<>(this.requestStack.subList(requestIndex, this.requestStack.size()));
        items.add(what);
        var patterns = new ObjectArrayList<IPatternDetails>();
        for (int i = requestIndex; i < this.processStack.size(); i++) {
            patterns.add(
                this.processStack.get(i)
                    .getDetails());
        }
        return NoNetOutputCycle.of(items, patterns);
    }

    public KeyCounter getAddedRecursiveMissingSeeds(KeyCounter marker) {
        return positiveCounterDelta(marker, this.recursiveMissingSeeds);
    }

    public KeyCounter getClearedRecursiveMissingSeeds(KeyCounter marker) {
        return positiveCounterDelta(this.recursiveMissingSeeds, marker);
    }

    public Set<AEKey> getRealSeededRecursiveRequestsDelta(Set<AEKey> marker) {
        return setDelta(marker, this.realSeededRecursiveRequests);
    }

    public Set<AEKey> getRealRecursiveSeedsDelta(Set<AEKey> marker) {
        return setDelta(marker, this.realRecursiveSeeds);
    }

    public Set<AEKey> getRealSeededRecursiveKeysDelta(Set<AEKey> marker) {
        return setDelta(marker, this.realSeededRecursiveKeys);
    }

    /**
     * One craft of each process around a cycle can take more of the requested key than it makes although the cycle
     * multiplies it: with 4 stone -> 5 bricks and 1 brick -> 2 stone, one craft each takes 4 stone to make 2. Crafting
     * in the ratio the processes feed each other shows the gain: 5 brick crafts make 10 stone from the 5 bricks that
     * one stone craft makes from 4 stone.
     * <p/>
     * Returns how often each process from {@code requestIndex} up the process stack runs in the smallest batch, by root
     * crafts, that makes at least as much of {@code what} as it takes, or null if the cycle can never net produce it.
     */
    @Nullable
    private long[] getCycleBatchRuns(AEKey what, int requestIndex) {
        int count = this.processStack.size() - requestIndex;
        if (count <= 0 || !what.equals(
            this.processStack.get(requestIndex)
                .getRequestedKey())) {
            return null;
        }

        // Process i crafts for its node from what process i + 1 crafts; the last one takes what itself. The keys come
        // from the processes: not every request in between is on the request stack.
        long[] made = new long[count];
        long[] taken = new long[count];
        var madeProduct = BigInteger.ONE;
        var takenProduct = BigInteger.ONE;
        for (int i = 0; i < count; i++) {
            var process = this.processStack.get(requestIndex + i);
            var input = i + 1 < count ? this.processStack.get(requestIndex + i + 1)
                .getRequestedKey() : what;
            var output = process.getRequestedKey();
            if (input == null || output == null) {
                return null;
            }
            made[i] = process.getOutputCount(output);
            taken[i] = process.getInputCount(input);
            if (made[i] <= 0 || taken[i] <= 0) {
                return null;
            }
            madeProduct = madeProduct.multiply(BigInteger.valueOf(made[i]));
            takenProduct = takenProduct.multiply(BigInteger.valueOf(taken[i]));
        }
        if (madeProduct.compareTo(takenProduct) <= 0) {
            return null;
        }

        // With this many root crafts every process divides evenly into the next, so the gain is exact.
        long evenRootRuns = 1;
        for (int i = 1; i < count; i++) {
            evenRootRuns = LongMath.saturatedMultiply(evenRootRuns, made[i]);
        }
        long[] runs = new long[count];
        long searched = Math.min(evenRootRuns, MAX_CYCLE_BATCH_SEARCH);
        for (long rootRuns = 1; rootRuns <= searched; rootRuns++) {
            if (fillCycleBatchRuns(what, requestIndex, made, taken, rootRuns, runs)) {
                return runs;
            }
        }
        if (evenRootRuns > searched && evenRootRuns < Long.MAX_VALUE
            && fillCycleBatchRuns(what, requestIndex, made, taken, evenRootRuns, runs)) {
            return runs;
        }
        return null;
    }

    private boolean fillCycleBatchRuns(AEKey what, int requestIndex, long[] made, long[] taken, long rootRuns,
        long[] runs) {
        runs[0] = rootRuns;
        for (int i = 1; i < runs.length; i++) {
            long needed = LongMath.saturatedMultiply(runs[i - 1], taken[i - 1]);
            runs[i] = needed / made[i] + (needed % made[i] == 0 ? 0 : 1);
        }

        long net = 0;
        for (int i = 0; i < runs.length; i++) {
            if (runs[i] == Long.MAX_VALUE) {
                return false;
            }
            var process = this.processStack.get(requestIndex + i);
            net = LongMath.saturatedAdd(net, LongMath.saturatedMultiply(runs[i], process.getOutputCount(what)));
            net = LongMath.saturatedSubtract(net, LongMath.saturatedMultiply(runs[i], process.getInputCount(what)));
        }
        return net >= 0;
    }

    private static boolean hasNativeRing(CraftingGraph graph) {
        var topology = graph.getTopology();
        if (!topology.isCondensed()) return false;
        for (var component : topology.getComponents()) {
            var sccPlan = component.cyclic() ? graph.getSccPlan(component.id()) : null;
            if (sccPlan != null && sccPlan.ring()) return true;
        }
        return false;
    }

    /**
     * How much of a crafting graph's crafted final output its crafts take back.
     */
    public void addGraphIntermediateFinalOutput(long amount) {
        addIntermediateFinalOutput(amount);
    }

    /**
     * How much of each recursive ingredient taken from storage the plan should leave there, in crafts of what takes it.
     */
    public long getRecursiveIngredientReserveAmount() {
        return this.recursiveIngredientReserveAmount;
    }

    private static <T> Set<T> snapshotSet(Set<T> source) {
        // Backtracking mutates the source. Non-empty markers must remain detached; empty ones need no allocation.
        return source.isEmpty() ? Set.of() : Collections.unmodifiableSet(new ObjectOpenHashSet<>(source));
    }
}
