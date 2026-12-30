package com.science.gtnl.common.crafting.quantum.crafting;

import java.util.List;
import java.util.RandomAccess;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.common.crafting.quantum.api.crafting.IAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey2LongMap;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

/**
 * Bounded, grid-local proofs. Recipe selection always precedes lookup; supply is checked on every hit.
 */
public class CraftingExecutionCache {

    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private static final int MAX_ENTRIES = 8;
    private final ObjectArrayList<Proof> proofs = new ObjectArrayList<>();
    private final CraftingPatternStructure.Cache patternStructures = new CraftingPatternStructure.Cache();
    private long retainedBytes;

    @Nullable
    CraftingPatternStructure patternStructure(IPatternDetails pattern) {
        return this.patternStructures.get(pattern);
    }

    synchronized boolean apply(CraftingPlan plan, CraftingCalculation calculation) {
        Object[] elements = proofs.elements();
        for (int i = 0, size = proofs.size(); i < size; i++) {
            var proof = (Proof) elements[i];
            if (!proof.matches(plan, calculation) || !proof.suppliedBy(plan)) continue;
            plan.recordCachedDispatchOrder(proof.order.batches());
            // A required-items result belongs to this proof, never a mutable counter borrowed from another plan.
            var required = KeyCounter.checked();
            proof.required.forEachEntry(required::add);
            plan.recordRequiredItems(required);
            proofs.remove(i);
            proofs.add(proof);
            return true;
        }
        return false;
    }

    void remember(CraftingPlan plan, CraftingCalculation calculation) throws InterruptedException {
        try {
            rememberChecked(plan, calculation);
        } catch (ArithmeticException unusableLongProof) {
            // A proof exceeding long arithmetic cannot be reused; keep the uncached plan.
        }
    }

    private void rememberChecked(CraftingPlan plan, CraftingCalculation calculation) throws InterruptedException {
        if (plan.dispatchOrder()
            .isEmpty()
            || !plan.inputAllocations()
                .isEmpty()
            || !plan.remainderAllocations()
                .isEmpty())
            return;
        var shapes = new ObjectArrayList<Shape>();
        var counts = new Reference2LongOpenHashMap<IPatternDetails>();
        var flows = new Reference2ObjectOpenHashMap<IPatternDetails, CraftingFlow>();
        var index = new CraftingFlow.Index();
        for (var iterator = Object2LongMaps.fastIterator(plan.patternTimes()); iterator.hasNext();) {
            var entry = iterator.next();
            var shape = Shape.capture(entry.getKey());
            if (shape == null || entry.getLongValue() <= 0) return;
            shapes.add(shape);
            counts.put(entry.getKey(), entry.getLongValue());
            var delta = new AEKey2LongMap.CheckedOpenHashMap();
            var peak = KeyCounter.checked();
            for (int i = 0; i < shape.inputs.length; i++) {
                var stack = shape.inputs[i];
                long amount = KeyAmounts.multiply(stack.what(), stack.amount(), shape.multipliers[i]);
                delta.addTo(stack.what(), -amount);
                peak.add(stack.what(), amount);
            }
            for (var stack : shape.outputs) delta.addTo(stack.what(), stack.amount());
            flows.put(shape.pattern, CraftingFlow.of(index, delta, peak));
        }
        var totalFlow = new CraftingFlow.Builder(index);
        var pass = new CraftingFlow.Builder(index);
        var actualCounts = new Reference2LongOpenHashMap<IPatternDetails>();
        var order = plan.dispatchOrder();
        var encoded = EncodedOrder.encode(order, calculation);
        long bytes = 128L + 96L * counts.size() + 64L * index.keys.size() + encoded.bytes();
        if (bytes > MAX_BYTES) return;
        for (int b = 0, batches = order.size(); b < batches; b++) {
            calculation.handlePausing();
            var batch = order.get(b);
            if (!batch.ordered() && !CraftingOrderReplay.independent(batch.steps())) return;
            pass.clear();
            var steps = batch.steps();
            for (int s = 0, size = steps.size(); s < size; s++) {
                calculation.handlePausing();
                var step = steps.get(s);
                var flow = flows.get(step.pattern());
                if (flow == null) return;
                pass.append(flow, step.crafts());
                long count = Math.multiplyExact(step.crafts(), batch.repetitions());
                actualCounts.put(step.pattern(), Math.addExact(actualCounts.getLong(step.pattern()), count));
            }
            totalFlow.append(pass, batch.repetitions());
        }
        var total = totalFlow.freeze();
        Object[] materials = index.keys.elements();
        if (!counts.equals(actualCounts) || bytes > MAX_BYTES) return;
        var required = new AEKey2LongMap.CheckedOpenHashMap();
        var change = new AEKey2LongMap.CheckedOpenHashMap();
        var maximumRise = new AEKey2LongMap.CheckedOpenHashMap();
        for (int i = 0; i < total.keys.length; i++) {
            var key = (AEKey) materials[total.keys[i]];
            if (total.peak[i] > 0) required.put(key, total.peak[i]);
            if (total.delta[i] != 0) change.put(key, total.delta[i]);
            if (total.rise[i] > 0) maximumRise.put(key, total.rise[i]);
        }
        var proof = new Proof(
            calculation.getLevel(),
            calculation.executionSession(),
            calculation.getRecursiveIngredientReserveAmount(),
            plan.finalOutput(),
            shapes.toArray(Shape[]::new),
            counts,
            required,
            change,
            maximumRise,
            encoded,
            bytes);
        if (!proof.suppliedBy(plan)) return;
        synchronized (this) {
            int count = proofs.size();
            while (count > 0 && (count >= MAX_ENTRIES || retainedBytes + bytes > MAX_BYTES)) {
                retainedBytes -= proofs.removeFirst().bytes;
                count--;
            }
            proofs.add(proof);
            retainedBytes += bytes;
        }
    }

    private record Proof(Object world, long session, long reservePolicy, GenericStack output, Shape[] shapes,
        Reference2LongOpenHashMap<IPatternDetails> counts, AEKey2LongMap required, AEKey2LongMap delta,
        AEKey2LongMap rise, EncodedOrder order, long bytes) {

        boolean matches(CraftingPlan plan, CraftingCalculation calculation) {
            if (world != calculation.getLevel() || session != calculation.executionSession()
                || reservePolicy != calculation.getRecursiveIngredientReserveAmount()
                || !output.equals(plan.finalOutput())
                || counts.size() != plan.patternTimes()
                    .size()
                || !plan.inputAllocations()
                    .isEmpty()
                || !plan.remainderAllocations()
                    .isEmpty())
                return false;
            for (var iterator = Object2LongMaps.fastIterator(plan.patternTimes()); iterator.hasNext();) {
                var entry = iterator.next();
                if (entry.getLongValue() <= 0 || entry.getLongValue() != counts.getLong(entry.getKey())) return false;
            }
            for (var shape : shapes) if (!shape.matches()) return false;
            return true;
        }

        boolean suppliedBy(CraftingPlan plan) {
            var stock = new AEKey2LongMap.CheckedOpenHashMap();
            plan.usedItems()
                .forEach(stock::addTo);
            plan.missingItems()
                .forEach(stock::addTo);
            plan.emittedItems()
                .forEach(stock::addTo);
            for (var iterator = Object2LongMaps.fastIterator(required); iterator.hasNext();) {
                var entry = iterator.next();
                if (stock.getLong(entry.getKey()) < entry.getLongValue()) return false;
            }
            for (var iterator = Object2LongMaps.fastIterator(stock); iterator.hasNext();) if (iterator.next()
                .getLongValue() < 0) return false;
            for (var iterator = Object2LongMaps.fastIterator(rise); iterator.hasNext();) {
                var entry = iterator.next();
                if (stock.getLong(entry.getKey()) > Long.MAX_VALUE - entry.getLongValue()) return false;
            }
            var output = plan.finalOutput();
            try {
                if (KeyAmounts.add(output.what(), stock.getLong(output.what()), delta.getLong(output.what()))
                    < output.amount()) return false;

            } catch (ArithmeticException invalidSupply) {
                return false;
            }
            return true;
        }
    }

    private record EncodedOrder(List<CraftingDispatchOrder.Batch<IPatternDetails>> batches, long bytes) {

        private static EncodedOrder encode(List<CraftingDispatchOrder.Batch<IPatternDetails>> order,
            CraftingCalculation calculation) throws InterruptedException {
            int count = 0;
            for (var batch : order) count = Math.addExact(
                count,
                batch.steps()
                    .size());
            int[] steps = new int[count];
            var indices = new Object2IntOpenHashMap<CraftingDispatchOrder.Step<IPatternDetails>>();
            indices.defaultReturnValue(-1);
            var unique = new ObjectArrayList<CraftingDispatchOrder.Step<IPatternDetails>>();
            int cursor = 0;
            for (var batch : order) {
                for (var step : batch.steps()) {
                    calculation.handlePausing();
                    int id = indices.putIfAbsent(step, unique.size());
                    if (id < 0) {
                        id = unique.size();
                        unique.add(step);
                    }
                    steps[cursor++] = id;
                }
            }

            // Each slice shares the step table and the index array. The batch already owns its flags and count.
            var table = List.copyOf(unique);
            var batches = new ObjectArrayList<CraftingDispatchOrder.Batch<IPatternDetails>>(order.size());
            int start = 0;
            for (var batch : order) {
                calculation.handlePausing();
                int end = start + batch.steps()
                    .size();
                batches.add(
                    new CraftingDispatchOrder.Batch<>(
                        CraftingDispatchOrder.packedSteps(table, steps, start, end),
                        batch.repetitions(),
                        batch.ordered()));
                start = end;
            }
            long bytes = 128L + 64L * table.size() + 4L * steps.length + 96L * batches.size();
            return new EncodedOrder(List.copyOf(batches), bytes);
        }
    }

    private record Shape(IPatternDetails pattern, GenericStack[] inputs, long[] multipliers, GenericStack[] outputs) {

        static @Nullable Shape capture(IPatternDetails pattern) {
            if (!pattern.supportsStaticExecution() || pattern instanceof IAssemblerPattern) return null;
            var slots = pattern.getInputs();
            var inputs = new GenericStack[slots.length];
            long[] multipliers = new long[slots.length];
            for (int i = 0; i < slots.length; i++) {
                var options = slots[i].possibleInputs();
                if (options.length != 1 || slots[i].getRemainingKey(options[0].what()) != null) return null;
                inputs[i] = options[0];
                multipliers[i] = slots[i].getMultiplier();
                if (inputs[i].amount() <= 0 || multipliers[i] <= 0) return null;
            }
            var outputs = pattern.getOutputs()
                .toArray(GenericStack[]::new);
            for (var output : outputs) if (output.amount() <= 0) return null;
            return new Shape(pattern, inputs, multipliers, outputs);
        }

        boolean matches() {
            if (!pattern.supportsStaticExecution()) return false;
            var slots = pattern.getInputs();
            if (slots.length != inputs.length) return false;
            for (int i = 0; i < slots.length; i++) {
                var options = slots[i].possibleInputs();
                if (options.length != 1 || !inputs[i].equals(options[0])
                    || multipliers[i] != slots[i].getMultiplier()
                    || slots[i].getRemainingKey(options[0].what()) != null) return false;
            }
            var current = pattern.getOutputs();
            if (current.size() != outputs.length) return false;
            if (current instanceof ObjectArrayList<?>list) {
                Object[] elements = list.elements();
                for (int i = 0; i < outputs.length; i++) if (!outputs[i].equals(elements[i])) return false;
            } else if (current instanceof RandomAccess) {
                for (int i = 0; i < outputs.length; i++) if (!outputs[i].equals(current.get(i))) return false;
            } else {
                var iterator = current.iterator();
                for (var output : outputs) if (!output.equals(iterator.next())) return false;
            }
            return true;
        }
    }
}
