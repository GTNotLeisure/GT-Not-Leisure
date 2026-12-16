package com.science.gtnl.common.crafting.quantum.crafting.graph;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.gtnllib.utils.LongMath;
import com.science.gtnl.common.crafting.quantum.api.crafting.IAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey2LongMap;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingCalculation;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingPlan;

import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class GraphBuilder {

    private final CraftingCalculation calc;
    private final boolean trackPerformance;
    private long patternLookupNanos;
    private long emitLookupNanos;
    private long nodeCount;
    private final Set<AEKey> substituteClosureVisited = new ObjectOpenHashSet<>();
    private final Map<AEKey, IPatternDetails> choices;

    public GraphBuilder(CraftingCalculation calc) {
        this(calc, Map.of());
    }

    // Builds the graph with the given pattern of each key instead of the one of highest priority
    public GraphBuilder(CraftingCalculation calc, Map<AEKey, IPatternDetails> choices) {
        this.calc = calc;
        this.trackPerformance = calc.isPerformanceTrackingEnabled();
        this.choices = choices;
    }

    public Map<AEKey, IPatternDetails> choosePatterns(AEKey output, Object2DoubleMap<AEKey> scarcity)
        throws InterruptedException {
        return choosePatterns(buildGraph(output, 1), scarcity, null);
    }

    /**
     * Price dependencies before consumers on the existing graph. Within a cycle only a route from outside
     * the component supplies an initial price. A back edge to an unresolved material is never free.
     */
    public Object2ObjectMap<AEKey, IPatternDetails> choosePatterns(CraftingGraph graph,
        Object2DoubleMap<AEKey> scarcity, @Nullable CraftingPlan plan) throws InterruptedException {
        var chosen = new Object2ObjectLinkedOpenHashMap<AEKey, IPatternDetails>();
        var prices = new double[graph.getNodeCount()];
        var topology = graph.getTopology();
        var order = topology.getTopologicalOrder();
        for (int i = order.size() - 1; i >= 0;) {
            var node = order.get(i);
            if (!topology.isCyclic(node)) {
                prices[node.getOrdinal()] = price(graph, node, scarcity, prices, chosen, plan);
                i--;
                continue;
            }
            var members = topology.getComponents()
                .get(topology.getComponentId(node))
                .nodes();
            int count = members.size();
            for (int j = 0; j < count; j++) prices[members.get(j)
                .getOrdinal()] = Double.POSITIVE_INFINITY;
            // A simple route needs at most one visit per component member. Productive feedback, stock and
            // startup seeds are still handled by the quantity solver, not inferred from these estimates.
            for (int round = 0; round < count; round++) {
                boolean changed = false;
                for (int j = 0; j < count; j++) {
                    var member = members.get(j);
                    int index = member.getOrdinal();
                    double price = price(graph, member, scarcity, prices, null, null);
                    if (price < prices[index]) {
                        prices[index] = price;
                        changed = true;
                    }
                }
                if (!changed) break;
            }
            for (int j = 0; j < count; j++) {
                var member = members.get(j);
                if (member.getPatternCandidates()
                    .size() > 1) price(graph, member, scarcity, prices, chosen, plan);
            }
            // A closed component may be supplied by an existing seed. Propagate its own scarcity without
            // pricing an unavailable conversion as an infinite cost for all of its external consumers.
            for (int j = 0; j < count; j++) {
                var member = members.get(j);
                if (!Double.isFinite(prices[member.getOrdinal()]))
                    prices[member.getOrdinal()] = scarcity.getDouble(member.getWhat());
            }
            i -= count;
        }
        return chosen;
    }

    private double price(CraftingGraph graph, CraftingGraphNode node, Object2DoubleMap<AEKey> scarcity, double[] prices,
        @Nullable Map<AEKey, IPatternDetails> chosen, @Nullable CraftingPlan plan) throws InterruptedException {
        calc.handlePausing();
        if (node.isEmitter()) return 0;
        var what = node.getWhat();
        var patterns = node.getPatternCandidates();
        double best = Double.POSITIVE_INFINITY;
        IPatternDetails selected = null;
        for (int index = 0, size = patterns.size(); index < size; index++) {
            var pattern = patterns.get(index);
            long made = index == 0 ? node.getOutputPerCraft() : candidateOutputAmount(what, pattern);
            double cost = 0;
            for (var input : pattern.getInputs()) {
                var possible = input.possibleInputs();
                if (possible.length == 0 || input.getMultiplier() <= 0 || possible[0].amount() <= 0) continue;
                var key = possible[0].what();
                if (key.equals(what)) {
                    if (possible[0].amount() > made / input.getMultiplier()) {
                        made = 0;
                        break;
                    }
                    made -= possible[0].amount() * input.getMultiplier();
                    continue;
                }
                var child = graph.getNodeFor(key);
                double amount = (double) possible[0].amount() * input.getMultiplier();
                cost += amount * (child == null ? scarcity.getDouble(key) : prices[child.getOrdinal()]);
            }
            if (made <= 0) continue;
            cost /= made;
            if (index > 0 && cost > 0 && plan != null && calc.canSupplyFromSurplus(node, pattern, made, plan)) {
                cost = 0;
            }
            if (cost < best) {
                best = cost;
                selected = pattern;
                if (cost == 0) break;
            }
        }
        if (chosen != null && selected != null && selected != node.getPattern()) chosen.put(what, selected);
        return scarcity.getDouble(what) + (patterns.isEmpty() ? 0 : best);
    }

    public CraftingGraph buildGraph(AEKey output, long requestedAmount) throws InterruptedException {
        long start = this.trackPerformance ? System.nanoTime() : 0;
        this.patternLookupNanos = 0;
        this.emitLookupNanos = 0;
        this.nodeCount = 0;
        this.substituteClosureVisited.clear();
        var graph = new CraftingGraph();

        var rootNode = buildNodeRecursive(output, graph, true, false);
        if (rootNode == null) throw new IllegalStateException("Graph root was not created");
        graph.setRootNode(rootNode);
        rootNode.setDemandAmount(requestedAmount);
        graph.setMaterialClosure(MaterialClosureBuilder.build(calc, graph));

        if (this.trackPerformance) {
            long total = System.nanoTime() - start;
            calc.recordPerformanceCount("buildGraphNodes", nodeCount);
            calc.recordPerformanceStage("buildGraphPatternLookup", patternLookupNanos);
            calc.recordPerformanceStage("buildGraphEmitLookup", emitLookupNanos);
            calc.recordPerformanceStage(
                "buildGraphStructure",
                Math.max(0, total - patternLookupNanos - emitLookupNanos));
        }
        return graph;
    }

    public boolean addBoundary(CraftingGraph graph, CraftingGraphNode consumer, AEKey key) throws InterruptedException {
        for (var edge : consumer.getInputs()) if (edge.inputKey()
            .equals(key)) return false;
        var producer = buildNodeRecursive(key, graph, false, false);
        consumer.addInput(new CraftingGraphEdge(key, 0, producer));
        if (producer != null) producer.addParent(consumer);
        graph.setMaterialClosure(MaterialClosureBuilder.build(calc, graph));
        graph.invalidateTopology();
        return true;
    }

    private CraftingGraphNode buildNodeRecursive(AEKey what, CraftingGraph graph, boolean root, boolean substitutable)
        throws InterruptedException {
        // Every producer choice is fixed for one build, including recursive visits. Registering
        // nodes before their inputs lets both back edges and shared dependencies reuse the node.
        var existing = graph.getNodeFor(what);
        if (existing != null) return existing;
        long emitStart = this.trackPerformance ? System.nanoTime() : 0;
        boolean canEmit = calc.canEmitFor(what);
        if (this.trackPerformance) {
            this.emitLookupNanos += System.nanoTime() - emitStart;
        }
        if (canEmit) {
            var nodeKey = new CraftingGraph.NodeKey(what, null);
            var emitter = new CraftingGraphNode(what, null, List.of(new GenericStack(what, 1)), 1);
            graph.putNode(nodeKey, emitter);
            this.nodeCount++;
            return emitter;
        }

        long patternStart = this.trackPerformance ? System.nanoTime() : 0;
        var patterns = calc.getCraftingFor(what);
        if (this.trackPerformance) {
            this.patternLookupNanos += System.nanoTime() - patternStart;
        }
        if (patterns.isEmpty()) {
            var substitute = substitutable ? calc.getFuzzyCraftable(what) : null;
            if (substitute != null) {
                graph.requireLegacyFallback();
                collectSubstituteClosure(substitute, graph);
            }
            if (root) {
                var nodeKey = new CraftingGraph.NodeKey(what, null);
                var leaf = new CraftingGraphNode(what, null, List.of(), 1, false, true);
                graph.putNode(nodeKey, leaf);
                this.nodeCount++;
                return leaf;
            }
            return null;
        }
        var primaryPattern = this.choices.getOrDefault(what, patterns.getFirst());
        boolean localUnit = false;
        String localReason = null;
        if (patterns.size() != 1) {
            graph.markAlternatives();
            // A native node commits to one producer. Recursive alternatives may have to share the request
            // when each has a different finite fuel supply; choosing either one alone invents a shortage.
            for (var input : primaryPattern.getInputs()) {
                for (var stack : input.possibleInputs()) {
                    if (stack.what()
                        .equals(what)) localUnit = true;
                }
            }
            localReason = localUnit ? "recursive-alternatives" : "alternative-producers";
            localUnit = true;
        }

        var nodeKey = new CraftingGraph.NodeKey(what, primaryPattern);

        long outputAmount = getRequestedOutputAmount(what, primaryPattern);
        if (outputAmount <= 0) {
            throw invalidPattern("mismatched pattern outputs");
        }
        if (!localUnit && !isNativePattern(primaryPattern)) {
            localUnit = true;
            localReason = "unsupported-pattern-semantics";
        }
        List<IPatternDetails> candidates = patterns;
        if (primaryPattern != patterns.getFirst()) {
            var ordered = new ObjectArrayList<>(patterns);
            ordered.remove(primaryPattern);
            ordered.addFirst(primaryPattern);
            candidates = ordered;
        }
        var node = new CraftingGraphNode(
            what,
            primaryPattern,
            candidates,
            primaryPattern.getOutputs(),
            outputAmount,
            localUnit,
            false,
            localReason);
        graph.putNode(nodeKey, node);
        this.nodeCount++;

        calc.handlePausing();

        if (!localUnit) {
            buildExactInputs(node, graph);
            return node;
        }

        var graphInputs = new Object2LongLinkedOpenHashMap<AEKey>();
        for (var pattern : patterns) {
            var patternInputs = new Object2LongLinkedOpenHashMap<AEKey>();
            for (var inputEntry : pattern.getInputs()) {
                var possibleInputs = inputEntry.possibleInputs();
                if (possibleInputs.length == 0 || inputEntry.getMultiplier() <= 0) continue;
                // Fuzzy variants are only consumed by ingredient substitution, an assembler-pattern feature, so gate
                // on the pattern type instead of inferring it from the input list.
                boolean inputSubstitutable = pattern.canSubstitute();
                int possibleInputIndex = 0;
                while (possibleInputIndex < possibleInputs.length) {
                    var possible = possibleInputs[possibleInputIndex++];
                    if (possible.amount() > 0 && !possible.what()
                        .equals(what)) {
                        long amount = KeyAmounts
                            .multiply(possible.what(), possible.amount(), inputEntry.getMultiplier());
                        patternInputs.put(
                            possible.what(),
                            KeyAmounts.add(possible.what(), patternInputs.getLong(possible.what()), amount));
                        if (inputSubstitutable) {
                            graph.addFuzzyKey(possible.what());
                        }
                    }
                }
            }
            // A local unit is previewed with one selected pattern. Keep the largest per-key demand
            // across candidates, while still summing repeated slots within the same candidate.
            for (var input : patternInputs.object2LongEntrySet()) {
                graphInputs.put(input.getKey(), Math.max(graphInputs.getLong(input.getKey()), input.getLongValue()));
            }
        }

        var extractionUnits = new Object2LongLinkedOpenHashMap<AEKey>();
        var returned = new Object2LongLinkedOpenHashMap<AEKey>();
        var primaryInputs = new Object2LongLinkedOpenHashMap<AEKey>();
        boolean fixedFlow = primaryPattern.supportsStaticExecution() && isNativePattern(primaryPattern);
        if (fixedFlow) {
            for (var input : primaryPattern.getInputs()) {
                var stack = input.possibleInputs()[0];
                var key = stack.what();
                if (!graphInputs.containsKey(key)) continue;
                long amount = KeyAmounts.multiply(key, stack.amount(), input.getMultiplier());
                primaryInputs.put(key, KeyAmounts.add(key, primaryInputs.getLong(key), amount));
                long unit = extractionUnits.getLong(key);
                extractionUnits.put(stack.what(), gcd(unit, stack.amount()));
            }
            for (var output : node.getOutputs()) {
                if (!output.what()
                    .equals(what) && extractionUnits.containsKey(output.what())) {
                    returned.put(
                        output.what(),
                        KeyAmounts.add(output.what(), returned.getLong(output.what()), output.amount()));
                }
            }
        }
        for (var graphInput : graphInputs.object2LongEntrySet()) {
            var inputKey = graphInput.getKey();
            long inputAmount = graphInput.getLongValue();

            var childNode = buildNodeRecursive(inputKey, graph, false, primaryPattern.canSubstitute());

            var edge = new CraftingGraphEdge(inputKey, inputAmount, childNode);
            if (fixedFlow) {
                edge.configureNativeFlow(
                    primaryInputs.getLong(inputKey),
                    returned.getLong(inputKey),
                    Math.max(1, extractionUnits.getLong(inputKey)));
            }
            node.addInput(edge);

            if (childNode != null) {
                childNode.addParent(node);
            }
        }

        return node;
    }

    private void buildExactInputs(CraftingGraphNode node, CraftingGraph graph) throws InterruptedException {
        var pattern = node.getPattern();
        var slots = pattern.getInputs();
        if (slots.length <= 1) {
            // Most ordinary producers have one slot. Avoid allocating any temporary hash tables for them.
            if (slots.length == 0) {
                return;
            }
            var input = slots[0];
            var stack = input.possibleInputs()[0];
            long amount = KeyAmounts.multiply(stack.what(), stack.amount(), input.getMultiplier());
            long returned = 0;
            if (!stack.what()
                .equals(node.getWhat())) {
                var outputs = node.getOutputs();
                for (int i = 0, size = outputs.size(); i < size; i++) {
                    var output = outputs.get(i);
                    if (output.what()
                        .equals(stack.what())) {
                        returned = KeyAmounts.add(stack.what(), returned, output.amount());
                    }
                }
            }
            addExactEdge(node, graph, stack.what(), amount, stack.amount(), returned);
            return;
        }

        var amounts = new AEKey2LongMap.LinkdOpenHashMap();
        // A unit-sized first slot fixes the GCD at one regardless of later duplicates.
        AEKey2LongMap extractionUnits = null;
        for (var input : slots) {
            var stack = input.possibleInputs()[0];
            var key = stack.what();
            long amount = KeyAmounts.multiply(key, stack.amount(), input.getMultiplier());
            long previous = amounts.addTo(key, amount);
            KeyAmounts.add(key, previous, amount);
            if (previous == 0) {
                if (stack.amount() == 1) continue;
                if (extractionUnits == null) {
                    extractionUnits = new AEKey2LongMap.OpenHashMap();
                    extractionUnits.defaultReturnValue(1);
                }
                extractionUnits.put(key, stack.amount());
            } else if (extractionUnits != null) {
                long unit = extractionUnits.getLong(key);
                if (unit > 1 && unit != stack.amount()) extractionUnits.put(key, gcd(unit, stack.amount()));
            }
        }

        // A single output can only be the requested key, which never counts as an input return.
        AEKey2LongMap returned = null;
        var outputs = node.getOutputs();
        int outputCount = outputs.size();
        if (outputCount > 1) {
            returned = new AEKey2LongMap.CheckedOpenHashMap();
            for (int i = 0; i < outputCount; i++) {
                var output = outputs.get(i);
                if (!output.what()
                    .equals(node.getWhat()) && amounts.containsKey(output.what())) {
                    returned.addTo(output.what(), output.amount());
                }
            }
        }
        for (var iterator = Object2LongMaps.fastIterator(amounts); iterator.hasNext();) {
            var input = iterator.next();
            var key = input.getKey();
            addExactEdge(
                node,
                graph,
                key,
                input.getLongValue(),
                extractionUnits == null ? 1 : extractionUnits.getLong(key),
                returned == null ? 0 : returned.getLong(key));
        }
    }

    private void addExactEdge(CraftingGraphNode node, CraftingGraph graph, AEKey key, long amount, long extractionUnit,
        long returned) throws InterruptedException {
        var child = buildNodeRecursive(key, graph, false, false);
        var edge = new CraftingGraphEdge(key, amount, child);
        edge.configureNativeFlow(amount, returned, extractionUnit);
        node.addInput(edge);
        if (child != null) child.addParent(node);
    }

    /**
     * Records the keys the tree can reach through fuzzy substitution: it replaces a key without patterns of its own by
     * a craftable fuzzy variant and crafts that variant's patterns instead, so their material is consumed even though
     * the graph never expands it.
     */
    private void collectSubstituteClosure(AEKey what, CraftingGraph graph) throws InterruptedException {
        if (!this.substituteClosureVisited.add(what)) {
            return;
        }
        graph.addExtraSnapshotKey(what);
        calc.handlePausing();
        if (calc.canEmitFor(what)) {
            return;
        }
        var patterns = calc.getCraftingFor(what);
        if (patterns.isEmpty()) {
            collectFuzzyVariants(what, graph);
            return;
        }
        for (var pattern : patterns) {
            for (var input : pattern.getInputs()) {
                if (input.getMultiplier() <= 0) {
                    continue;
                }
                for (var possible : input.possibleInputs()) {
                    if (possible.amount() > 0) {
                        collectSubstituteClosure(possible.what(), graph);
                    }
                }
            }
        }
    }

    private void collectFuzzyVariants(AEKey what, CraftingGraph graph) throws InterruptedException {
        var collected = new ObjectOpenHashSet<AEKey>();
        while (true) {
            var variant = calc.getFuzzyCraftable(what, candidate -> !collected.contains(candidate));
            if (variant == null) {
                return;
            }
            collected.add(variant);
            collectSubstituteClosure(variant, graph);
        }
    }

    private static long getRequestedOutputAmount(AEKey what, IPatternDetails pattern) {
        var outputs = pattern.getOutputs();
        long requestedOutputAmount = 0;
        for (var output : outputs) {
            if (output.amount() <= 0) {
                throw invalidPattern("empty pattern output");
            }
            if (output.what()
                .equals(what)) {
                requestedOutputAmount = LongMath.saturatedAdd(requestedOutputAmount, output.amount());
            }
        }
        if (requestedOutputAmount <= 0) {
            throw invalidPattern("mismatched pattern outputs");
        }
        return requestedOutputAmount;
    }

    private static long candidateOutputAmount(AEKey what, IPatternDetails pattern) {
        long amount = 0;
        for (var output : pattern.getOutputs()) {
            if (output.amount() > 0 && output.what()
                .equals(what)) {
                amount = KeyAmounts.add(what, amount, output.amount());
            }
        }
        return amount;
    }

    private boolean isNativePattern(IPatternDetails pattern) {
        // The variants a substituting pattern lists depend on the stored items, which a cached graph must not
        if (pattern.canSubstitute()) return false;
        if (pattern instanceof IAssemblerPattern assembler && !calc.assemblerSimulation(assembler)
            .hasFixedResultWithoutRemainders()) return false;
        for (var input : pattern.getInputs()) {
            var possible = input.possibleInputs();
            if (possible.length != 1 || possible[0].amount() <= 0
                || input.getMultiplier() <= 0
                || input.getRemainingKey(possible[0].what()) != null) {
                return false;
            }
        }
        return true;
    }

    private static long gcd(long left, long right) {
        while (right != 0) {
            long next = left % right;
            left = right;
            right = next;
        }
        return left;
    }

    private static IllegalArgumentException invalidPattern(String reason) {
        return new IllegalArgumentException("Invalid graph crafting pattern: " + reason);
    }
}
