package com.science.gtnl.common.crafting.quantum.crafting;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.common.crafting.quantum.api.crafting.IAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey2LongMap;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraph;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraphNode;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;

/**
 * Find a joint switch when freeing stock for one producer requires changing another producer first.
 * Only fixed, interchangeable batches drawing directly on stock are modeled here. The graph planner
 * still evaluates the proposal with all other demands, priorities and execution constraints intact.
 */
final class CraftingStockAssignment {

    private static final int MAX_DECISIONS = 32;
    private static final int MAX_TRIALS = 4096;

    private final CraftingCalculation calculation;
    private final AEKey2LongMap available = new AEKey2LongMap.CheckedOpenHashMap();
    private final Decision[] decisions = new Decision[MAX_DECISIONS];
    private final Object2ObjectMap<AEKey, IPatternDetails> choices = new Object2ObjectLinkedOpenHashMap<>();
    private int count;
    private int trials;

    private CraftingStockAssignment(CraftingCalculation calculation) {
        this.calculation = calculation;
    }

    static @Nullable Object2ObjectMap<AEKey, IPatternDetails> propose(CraftingCalculation calculation,
        CraftingGraph graph, CraftingPlan plan) throws InterruptedException {
        var search = new CraftingStockAssignment(calculation);
        try {
            if (search.prepare(graph, plan) && search.assign(0) && !search.choices.isEmpty()) return search.choices;
        } catch (ArithmeticException overflow) {
            // An optional assignment may exceed the aggregate range even when the original plan fits.
        }
        return null;
    }

    private boolean prepare(CraftingGraph graph, CraftingPlan plan) throws InterruptedException {
        var nodes = graph.getAllNodes();
        boolean affected = false;
        for (int i = 0, size = nodes.size(); i < size; i++) {
            var node = nodes.get(i);
            var patterns = node.getPatternCandidates();
            int options = patterns.size();
            if (options < 2 || node.getDemandAmount() == 0) continue;
            calculation.handlePausing();
            var candidates = interchangeableInputs(graph, node);
            if (candidates == null) continue;
            long crafts = 0;
            for (int j = 0; j < options; j++) crafts = Math.addExact(
                crafts,
                plan.patternTimes()
                    .getLong(patterns.get(j)));
            if (crafts == 0) continue;
            if (count == MAX_DECISIONS) return false;

            // Leave all other consumers reserved. Release just the actual batches being reassigned.
            for (int j = 0; j < options; j++) {
                for (var input : candidates[j]) {
                    var key = input.getKey();
                    if (available.containsKey(key)) continue;
                    long missing = plan.missingItems()
                        .get(key);
                    affected |= missing > 0;
                    available.put(
                        key,
                        calculation.getNetworkAmount(key) - plan.usedItems()
                            .get(key) - missing);
                }
                long used = plan.patternTimes()
                    .getLong(patterns.get(j));
                if (used > 0) adjust(candidates[j], used);
            }
            decisions[count++] = new Decision(node, candidates, crafts);
        }
        return affected && count > 1;
    }

    private KeyCounter @Nullable [] interchangeableInputs(CraftingGraph graph, CraftingGraphNode node) {
        var patterns = node.getPatternCandidates();
        var candidates = new KeyCounter[patterns.size()];
        for (int i = 0; i < candidates.length; i++) {
            var pattern = patterns.get(i);
            var outputs = pattern.getOutputs();
            if (pattern instanceof IAssemblerPattern || outputs.size() != 1
                || !outputs.getFirst()
                    .what()
                    .equals(node.getWhat())
                || outputs.getFirst()
                    .amount() != node.getOutputPerCraft())
                return null;
            var structure = calculation.patternStructure(pattern);
            if (structure != null) {
                if (structure.inputs.anyMatch((key, amount) -> graph.getNodeFor(key) != null)) return null;
                candidates[i] = structure.inputs;
                continue;
            }
            var inputs = KeyCounter.checked();
            for (var input : pattern.getInputs()) {
                var options = input.possibleInputs();
                if (options.length != 1 || options[0].amount() <= 0
                    || input.getMultiplier() <= 0
                    || graph.getNodeFor(options[0].what()) != null
                    || input.getRemainingKey(options[0].what()) != null) return null;
                inputs.add(options[0].what(), Math.multiplyExact(options[0].amount(), input.getMultiplier()));
            }
            candidates[i] = inputs;
        }
        return candidates;
    }

    private boolean assign(int index) throws InterruptedException {
        if (index == count) return true;
        var decision = decisions[index];
        for (int i = 0; i < decision.candidates.length; i++) {
            if (++trials > MAX_TRIALS) return false;
            calculation.handlePausing();
            var candidate = decision.candidates[i];
            if (!fits(candidate, decision.crafts)) continue;
            adjust(candidate, -decision.crafts);
            if (assign(index + 1)) {
                if (i != 0) choices.put(
                    decision.node.getWhat(),
                    decision.node.getPatternCandidates()
                        .get(i));
                return true;
            }
            adjust(candidate, decision.crafts);
        }
        return false;
    }

    private boolean fits(KeyCounter inputs, long crafts) {
        return !inputs.anyMatch((key, amount) -> available.getLong(key) / crafts < amount);
    }

    private void adjust(KeyCounter inputs, long crafts) {
        inputs.forEach((key, amount) -> available.addTo(key, Math.multiplyExact(amount, crafts)));
    }

    private record Decision(CraftingGraphNode node, KeyCounter[] candidates, long crafts) {}
}
