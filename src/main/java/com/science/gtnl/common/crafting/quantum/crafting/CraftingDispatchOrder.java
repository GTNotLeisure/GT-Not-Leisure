package com.science.gtnl.common.crafting.quantum.crafting;

import java.util.AbstractList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.ToLongFunction;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/**
 * Compressed dispatch batches shared by planning and execution adapters.
 * Only accepted pushes advance the schedule. Repetitions never expand into individual crafts.
 */
public class CraftingDispatchOrder<P> {

    private static final int INDEX_THRESHOLD = 16;

    public record Step<P> (P pattern, long crafts) {

        public Step {
            Objects.requireNonNull(pattern, "pattern");
            if (crafts <= 0) throw new IllegalArgumentException("Invalid dispatch count");
        }
    }

    public record Batch<P> (List<Step<P>> steps, long repetitions, boolean ordered) {

        public Batch {
            if (!(steps instanceof PackedSteps<?>)) steps = List.copyOf(steps);
            if (steps.isEmpty() || repetitions <= 0) throw new IllegalArgumentException("Invalid dispatch batch");
            if (!ordered && steps.size() > 1) {
                var patterns = new ObjectOpenHashSet<P>(steps.size());
                for (var step : steps) {
                    if (!patterns.add(step.pattern())) throw new IllegalArgumentException("Duplicate unordered task");
                }
            }
        }
    }

    private final ArrayDeque<Batch<P>> batches = new ArrayDeque<>();
    private Object2IntOpenHashMap<P> positions;
    private long[] remaining = new long[0];
    private long repetitions;
    private int cursor;

    static <P> List<Step<P>> packedSteps(List<Step<P>> table, int[] indices, int start, int end) {
        return new PackedSteps<>(table, indices, start, end);
    }

    private static class PackedSteps<P> extends AbstractList<Step<P>> implements RandomAccess {

        private final List<Step<P>> table;
        private final int[] indices;
        private final int start;
        private final int size;

        private PackedSteps(List<Step<P>> table, int[] indices, int start, int end) {
            this.table = table;
            this.indices = indices;
            this.start = start;
            this.size = end - start;
        }

        @Override
        public int size() {
            return size;
        }

        @Override
        public Step<P> get(int index) {
            return table.get(indices[start + Objects.checkIndex(index, size)]);
        }
    }

    public CraftingDispatchOrder(List<Batch<P>> batches) {
        this.batches.addAll(batches);
        startBatch();
    }

    public static <P> List<Batch<P>> unordered(Iterable<P> patterns, ToLongFunction<P> count) {
        var steps = new ArrayList<Step<P>>();
        for (var pattern : patterns) {
            long crafts = count.applyAsLong(pattern);
            if (crafts > 0) steps.add(new Step<>(pattern, crafts));
        }
        return steps.isEmpty() ? List.of() : List.of(new Batch<>(steps, 1, false));
    }

    public void append(List<Batch<P>> additions) {
        boolean idle = this.batches.isEmpty();
        this.batches.addAll(additions);
        if (idle) startBatch();
    }

    public boolean isEmpty() {
        return this.batches.isEmpty();
    }

    public long limit(P pattern, long maximum) {
        int index = index(pattern);
        return index < 0 ? 0 : Math.min(maximum, this.remaining[index]);
    }

    public void accepted(P pattern, long count) {
        int index = index(pattern);
        if (index < 0 || count <= 0 || count > this.remaining[index]) {
            throw new IllegalStateException("Push does not match dispatch schedule");
        }
        this.remaining[index] -= count;
        while (this.cursor < this.remaining.length && this.remaining[this.cursor] == 0) this.cursor++;
        if (this.cursor < this.remaining.length) return;
        if (--this.repetitions > 0) {
            resetRemaining();
        } else {
            this.batches.removeFirst();
            startBatch();
        }
    }

    /** Returns the unconsumed schedule for persistence without mutating the running state. */
    public List<Batch<P>> remainingBatches() {
        var result = new ArrayList<Batch<P>>();
        boolean first = true;
        for (var batch : this.batches) {
            if (first) {
                var tail = new ArrayList<Step<P>>();
                for (int i = this.cursor; i < this.remaining.length; i++) {
                    if (this.remaining[i] > 0) tail.add(
                        new Step<>(
                            batch.steps()
                                .get(i)
                                .pattern(),
                            this.remaining[i]));
                }
                result.add(new Batch<>(tail, 1, batch.ordered()));
                if (this.repetitions > 1) result.add(new Batch<>(batch.steps(), this.repetitions - 1, batch.ordered()));
                first = false;
            } else result.add(batch);
        }
        return List.copyOf(result);
    }

    private int index(P pattern) {
        if (this.positions != null) return this.positions.getInt(pattern);
        var batch = this.batches.peekFirst();
        if (batch == null) return -1;
        var steps = batch.steps();
        int end = batch.ordered() ? this.cursor + 1 : steps.size();
        for (int i = this.cursor; i < end; i++) {
            if (steps.get(i)
                .pattern()
                .equals(pattern)) return i;
        }
        return -1;
    }

    private void startBatch() {
        var batch = this.batches.peekFirst();
        this.positions = null;
        if (batch == null) {
            this.remaining = new long[0];
            return;
        }
        var steps = batch.steps();
        // Only the active unordered batch needs random access by pattern.
        if (!batch.ordered() && steps.size() >= INDEX_THRESHOLD) {
            this.positions = new Object2IntOpenHashMap<>(steps.size());
            this.positions.defaultReturnValue(-1);
            for (int i = 0; i < steps.size(); i++) this.positions.put(
                steps.get(i)
                    .pattern(),
                i);
        }
        this.repetitions = batch.repetitions();
        if (this.remaining.length != steps.size()) this.remaining = new long[steps.size()];
        resetRemaining();
    }

    private void resetRemaining() {
        var steps = this.batches.getFirst()
            .steps();
        for (int i = 0; i < this.remaining.length; i++) this.remaining[i] = steps.get(i)
            .crafts();
        this.cursor = 0;
    }
}
