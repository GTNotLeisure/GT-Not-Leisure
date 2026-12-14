package com.science.gtnl.common.crafting.quantum.crafting.graph;

import java.util.Set;

import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;
import com.science.gtnl.common.crafting.quantum.crafting.CraftBranchFailure;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingCalculation;
import com.science.gtnl.common.crafting.quantum.crafting.inv.ChildCraftingSimulationState;
import com.science.gtnl.common.crafting.quantum.crafting.inv.CraftingSimulationState;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

public class LocalGraphPlanner {

    private static final int MAX_REPLANS = 256;

    private final CraftingCalculation calculation;
    private final CraftingGraph graph;

    public LocalGraphPlanner(CraftingCalculation calculation, CraftingGraph graph) {
        this.calculation = calculation;
        this.graph = graph;
    }

    public boolean plan(CraftingSimulationState inventory, long requestedAmount) throws InterruptedException {
        var propagation = new DemandPropagation(this.calculation);
        var previousDemands = new Object2LongOpenHashMap<CraftingGraphNode>();
        for (int round = 0; round < MAX_REPLANS; round++) {
            if (round > 0) {
                for (var node : this.graph.getAllNodes()) node.resetPlanningAmounts();
                var root = this.graph.getRootNode();
                if (root == null) throw new IllegalStateException("Graph has no root node");
                root.setDemandAmount(requestedAmount);
            }
            propagation.propagate(this.graph, new ChildCraftingSimulationState(inventory));
            if (this.graph.requiresLegacyFallback()) return false;
            var components = new IntOpenHashSet();
            var demands = new Object2LongOpenHashMap<CraftingGraphNode>();
            for (var node : this.graph.getTopologicalOrder()) {
                if (node.getLocalComponentId() >= 0) demands.put(node, node.getDemandAmount());
                else if (node.isLocalUnit() && !this.graph.getTopology()
                    .isCyclic(node)) demands.put(node, node.getProductionDemand());
            }
            if (demands.equals(previousDemands)) return true;
            try {
                for (var node : this.graph.getTopologicalOrder()) {
                    this.calculation.handlePausing();
                    int componentId = node.getLocalComponentId();
                    if (componentId >= 0) {
                        if (components.add(componentId)) {
                            var component = this.graph.getTopology()
                                .getComponents()
                                .get(componentId);
                            var plan = this.calculation.previewLocalComponent(component.nodes(), inventory);
                            // Propagate the upper bound discovered on replay, but commit only the actual transaction.
                            planBoundaries(
                                component.nodes()
                                    .getFirst(),
                                plan.boundaryDemands());
                            this.graph.setLocalComponentPlan(componentId, plan);
                        }
                    } else if (demands.containsKey(node)) {
                        long amount = node.getProductionDemand();
                        if (amount <= 0) {
                            node.setPlannedBoundaryDemands(null);
                            continue;
                        }
                        var plan = this.calculation.previewLocalUnit(
                            node.getWhat(),
                            node.getPatternCandidates(),
                            amount,
                            Set.of(node.getWhat()),
                            inventory);
                        planBoundaries(node, plan.boundaryDemands());
                        this.graph.setLocalUnitPlan(node, plan);
                    }
                }
            } catch (CraftBranchFailure failure) {
                return false;
            }
            this.calculation.recordPerformanceCount("localComponents", components.size());
            previousDemands = demands;
        }
        return false;
    }

    private static void planBoundaries(CraftingGraphNode node, KeyCounter demands) {
        var previous = node.getPlannedBoundaryDemands();
        if (previous != null) previous.forEach((key, count) -> demands.set(key, Math.max(count, demands.get(key))));
        node.setPlannedBoundaryDemands(demands);
    }
}
