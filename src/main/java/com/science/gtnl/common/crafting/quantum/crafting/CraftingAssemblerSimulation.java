package com.science.gtnl.common.crafting.quantum.crafting;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import org.jetbrains.annotations.Nullable;

import com.gtnllib.utils.LongMath;
import com.science.gtnl.common.crafting.quantum.ae2.QuantumAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;
import com.science.gtnl.common.crafting.quantum.core.localization.PlayerMessages;
import com.science.gtnl.common.crafting.quantum.crafting.execution.CraftingCpuHelper;
import com.science.gtnl.common.crafting.quantum.crafting.inv.ICraftingInventory;

import appeng.api.config.Actionable;
import appeng.container.ContainerNull;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

/**
 * Complete-grid allocation and deterministic state transitions. Caches belong to one calculation, never a world.
 */
public class CraftingAssemblerSimulation {

    private static final int CACHE_SIZE = 256;
    private static final int MAX_GRID_CHOICES = 65_536;
    private static final int MAX_SEARCH_STEPS = 1_048_576;
    private final IAssemblerPattern pattern;
    private final World level;
    private final Map<List<List<GenericStack>>, Evaluation> results = boundedCache();
    private final Map<Validity, Boolean> valid = boundedCache();
    private final Map<Selection, SelectionOutcome> selections = boundedCache();
    private @Nullable SelectionFailure lastFailure;
    private @Nullable Grid scratch;
    private boolean defaultEvaluated;
    private @Nullable Evaluation defaultEvaluation;
    private @Nullable QuantumAssemblerPattern.AssemblyFailure assemblyFailure;
    private final Consumer<QuantumAssemblerPattern.AssemblyFailure> assemblyDiagnostics = failure -> assemblyFailure = failure;

    public CraftingAssemblerSimulation(IAssemblerPattern pattern, World level) {
        this.pattern = pattern;
        this.level = level;
    }

    /**
     * CPU execution bridge; mutable simulation state and selected results stay inside the crafting package.
     */
    public static KeyCounter @Nullable [] extractInputs(IAssemblerPattern assembler, ICraftingInventory source,
        World level, KeyCounter outputs, KeyCounter containers, int multiplier) {
        if (multiplier <= 0) return null;
        var simulation = new CraftingAssemblerSimulation(assembler, level);
        // A provider receives per-slot bags, not a sequence of grids. Keep a merged push homogeneous so
        // independently draining those bags cannot recombine two valid grids into an invalid one.
        var scaled = new ICraftingInventory() {

            public void insert(AEKey key, long amount, Actionable mode) {
                throw new UnsupportedOperationException();
            }

            public long extract(AEKey key, long amount, Actionable mode) {
                if (mode != Actionable.SIMULATE) throw new UnsupportedOperationException();
                return Math.min(amount, source.extract(key, Long.MAX_VALUE, Actionable.SIMULATE) / multiplier);
            }

            public Iterable<AEKey> findFuzzyTemplates(AEKey key) {
                return source.findFuzzyTemplates(key);
            }
        };
        var choice = simulation.select(scaled, false);
        if (choice == null) return null;
        var table = new KeyCounter[assembler.getInputs().length];
        for (int i = 0; i < table.length; i++) {
            table[i] = KeyCounter.checked();
            for (var stack : choice.inputs()
                .get(i)) {
                long amount = KeyAmounts.multiply(stack.what(), stack.amount(), multiplier);
                long extracted = source.extract(stack.what(), amount, Actionable.MODULATE);
                table[i].add(stack.what(), extracted);
                if (extracted != amount) {
                    CraftingCpuHelper.reinjectPatternInputs(source, table);
                    return null;
                }
            }
        }
        choice.returned()
            .forEach((key, amount) -> containers.add(key, KeyAmounts.multiply(key, amount, multiplier)));
        for (var output : assembler.getOutputs())
            outputs.add(output.what(), KeyAmounts.multiply(output.what(), output.amount(), multiplier));
        return table;
    }

    private static <K, V> Map<K, V> boundedCache() {
        return new Object2ObjectLinkedOpenHashMap<>(0) {

            @Override
            public V put(K key, V value) {
                V previous = putAndMoveToLast(key, value);
                if (size() > CACHE_SIZE) removeFirst();
                return previous;
            }
        };
    }

    public @Nullable Result select(ICraftingInventory inventory, boolean allowMissing) {
        return select(inventory, allowMissing, null);
    }

    /** Shared counter instances denote slots that consume the same variant budget. Null counters are unrestricted. */
    public @Nullable Result select(ICraftingInventory inventory, boolean allowMissing,
        KeyCounter @Nullable [] inputBudgets) {
        return select(inventory, allowMissing, inputBudgets, null);
    }

    @Nullable
    Result selectForPlanning(ICraftingInventory inventory, @Nullable List<GenericStack> craftableInputs) {
        return select(inventory, true, null, craftableInputs);
    }

    private @Nullable Result select(ICraftingInventory inventory, boolean allowMissing,
        KeyCounter @Nullable [] inputBudgets, @Nullable List<GenericStack> craftableInputs) {
        if (CraftingCalculation.isCalculationThread()) {
            return CraftingCalculation
                .runOnMainThread(() -> select(inventory, allowMissing, inputBudgets, craftableInputs));
        }
        lastFailure = null;
        var inputs = pattern.getInputs();
        if (inputBudgets != null && inputBudgets.length != inputs.length)
            throw new IllegalArgumentException("Input budgets do not match pattern slots");
        long capacity = 0;
        for (var input : inputs) {
            long largest = 0;
            for (var possible : input.possibleInputs()) largest = Math.max(largest, possible.amount());
            capacity = LongMath.saturatedAdd(capacity, LongMath.saturatedMultiply(largest, input.getMultiplier()));
        }
        var available = new Object2LongOpenHashMap<AEKey>();
        var choices = new ObjectArrayList<List<GenericStack>>(inputs.length);
        long combinations = 1;
        for (int inputIndex = 0; inputIndex < inputs.length; inputIndex++) {
            var input = inputs[inputIndex];
            var budget = inputBudgets == null ? null : inputBudgets[inputIndex];
            var options = new ObjectArrayList<GenericStack>();
            var seen = new ObjectOpenHashSet<GenericStack>();
            int templatesSeen = 0, understockedTemplates = 0, invalidTemplates = 0;
            var declared = input.possibleInputs();
            for (int p = 0; p < declared.length; p++) {
                var possible = declared[p];
                if (p > 0 && possible.equals(declared[0])) continue;
                for (var key : inventory.findFuzzyTemplates(possible.what())) {
                    templatesSeen++;
                    if (!available.containsKey(key)) {
                        available.put(key, inventory.extract(key, capacity, Actionable.SIMULATE));
                    }
                    if (available.getLong(key) < possible.amount()
                        || budget != null && budget.get(key) < possible.amount()) {
                        understockedTemplates++;
                        continue;
                    }
                    var option = new GenericStack(key, possible.amount());
                    if (seen.add(option)) {
                        if (accepts(input, key)
                            || pattern instanceof QuantumAssemblerPattern assembler && assembler.mayMatchJointly(key))
                            options.add(option);
                        else invalidTemplates++;
                    }
                }
            }
            if (options.size() > 1) options.sort(Comparator.comparingInt(o -> pattern.candidatePriority(o.what())));
            if (allowMissing && declared.length > 0) {
                var first = declared[0];
                var replacement = craftableInputs == null ? null : craftableInputs.get(inputIndex);
                if (replacement != null) {
                    if (!available.containsKey(replacement.what())) {
                        available.put(
                            replacement.what(),
                            inventory.extract(replacement.what(), capacity, Actionable.SIMULATE));
                    }
                    if (seen.add(replacement) && accepts(input, replacement.what())) options.add(replacement);
                }
                if (!available.containsKey(first.what())) {
                    available.put(first.what(), inventory.extract(first.what(), capacity, Actionable.SIMULATE));
                }
                if ((budget == null || budget.get(first.what()) >= first.amount()) && !options.contains(first))
                    options.add(first);
            }
            if (options.isEmpty()) {
                lastFailure = new SelectionFailure(
                    PlayerMessages.CraftingNoInputCandidate,
                    inputIndex,
                    allowMissing,
                    available,
                    null,
                    null,
                    0,
                    0,
                    templatesSeen,
                    understockedTemplates,
                    invalidTemplates);
                return null;
            }
            choices.add(options);
            if (combinations <= MAX_GRID_CHOICES) combinations *= options.size();
        }
        // Only simultaneous input capacity matters to a grid choice. Larger stock counts may change between
        // crafts without changing this search. New variants, depleted inputs and missing-item mode remain in the key.
        var selection = new Selection(choices, available, allowMissing, craftableInputs);
        var cachedSelection = inputBudgets == null ? selections.get(selection) : null;
        if (cachedSelection instanceof Result result) return result;
        if (cachedSelection instanceof SelectionFailure failure) {
            lastFailure = failure;
            return null;
        }
        var order = new Integer[inputs.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(
            order,
            Comparator.comparingInt(
                i -> choices.get(i)
                    .size()));
        var search = new Search(available, inputs, choices, order, allowMissing, inputBudgets, craftableInputs);
        if (combinations > MAX_GRID_CHOICES) search.visitDeclaredFirst();
        else search.visit(0, 0);
        var result = search.best == null ? null : result(search.bestInputs, search.best);
        if (result == null) {
            lastFailure = new SelectionFailure(
                search.failureReason(),
                -1,
                allowMissing,
                available,
                search.firstRejectedInputs,
                search.firstRejected,
                search.completeChoices,
                search.stockRejections,
                0,
                0,
                0);
        }
        // A large search may have evicted its winning grid. Keep that evaluation for narrower replay inventories.
        if (search.best != null) results.put(search.bestInputs, search.best);
        // Live budget groups are deliberately excluded from the inventory-only selection cache.
        if (inputBudgets == null) selections.put(selection, result == null ? lastFailure : result);
        // An exhaustive missing-mode search that found a fully stocked grid also solved real-stock mode,
        // provided that mode enumerates exactly the same choices. A truncated search cannot prove this.
        if (inputBudgets == null && allowMissing
            && search.bestMissing == 0
            && search.completeChoices < MAX_GRID_CHOICES
            && search.searchSteps < MAX_SEARCH_STEPS) {
            selections.put(new Selection(choices, available, false, null), result);
        }
        return result;
    }

    private boolean accepts(IPatternDetails.IInput input, AEKey key) {
        var probe = new Validity(input, key);
        var cached = valid.get(probe);
        if (cached != null) return cached;
        boolean accepted;
        try {
            accepted = pattern.acceptsCandidate(input, key, level);
        } catch (RuntimeException failure) {
            throw new IllegalStateException(
                "Assembler callback failed: stage=validateInput, candidate=" + key.toTag() + ", " + describePattern(),
                failure);
        }
        valid.put(probe, accepted);
        return accepted;
    }

    public boolean acceptsReplacement(AEKey seed, AEKey returned) {
        if (CraftingCalculation.isCalculationThread()) {
            return CraftingCalculation.runOnMainThread(() -> acceptsReplacement(seed, returned));
        }
        for (var input : pattern.getInputs()) {
            for (var possible : input.possibleInputs()) {
                if (seed.matches(possible) && accepts(input, returned)) return true;
            }
        }
        return false;
    }

    public long defaultRemainderAmount(AEKey key) {
        var remainders = defaultRemainders();
        return remainders == null ? 0 : remainders.get(key);
    }

    public @Nullable KeyCounter defaultRemainders() {
        if (defaultEvaluated) return defaultEvaluation == null ? null : defaultEvaluation.returned;
        if (CraftingCalculation.isCalculationThread()) {
            return CraftingCalculation.runOnMainThread(this::defaultRemainders);
        }
        var inputs = pattern.getInputs();
        var selected = new ObjectArrayList<List<GenericStack>>(inputs.length);
        for (var input : inputs) {
            var possible = input.possibleInputs();
            if (possible.length == 0) {
                defaultEvaluated = true;
                return null;
            }
            var bag = new ObjectArrayList<GenericStack>(1);
            bag.add(
                new GenericStack(
                    possible[0].what(),
                    KeyAmounts.multiply(possible[0].what(), possible[0].amount(), input.getMultiplier())));
            selected.add(bag);
        }
        defaultEvaluation = evaluate(selected);
        defaultEvaluated = true;
        return defaultEvaluation.returned;
    }

    public boolean hasFixedResultWithoutRemainders() {
        for (var input : pattern.getInputs()) {
            if (input.possibleInputs().length > 1) return false;
        }
        var returned = defaultRemainders();
        return returned != null && returned.isEmpty();
    }

    private Evaluation evaluate(List<List<GenericStack>> inputs) {
        var cached = results.get(inputs);
        if (cached != null) return cached;
        if (scratch == null) scratch = new Grid(inputs.size());
        var evaluated = evaluateUncached(inputs, scratch);
        results.put(inputs, evaluated);
        return evaluated;
    }

    private Evaluation evaluateUncached(List<List<GenericStack>> inputs, Grid scratch) {
        // The adapter may consume its input table or write only occupied grid slots. Reset both before reuse.
        // No scratch counter or ItemStack is retained in an evaluation or a selected result.
        scratch.fill(inputs);
        var grid = scratch.inventory;
        String stage = "fillCraftingGrid";
        try {
            pattern.fillCraftingGrid(scratch.table, grid::setInventorySlotContents);
            stage = "assemble";
            assemblyFailure = null;
            // Subclasses may override assemble; their callback must keep its original virtual dispatch.
            var actual = pattern.getClass() == QuantumAssemblerPattern.class
                ? ((QuantumAssemblerPattern) pattern).assemble(grid, level, assemblyDiagnostics)
                : pattern.assemble(grid, level);
            if (!pattern.getPrimaryOutput()
                .equals(actual)) {
                var observedGrid = new String[grid.getSizeInventory()];
                for (int slot = 0; slot < observedGrid.length; slot++) {
                    var item = grid.getStackInSlot(slot);
                    observedGrid[slot] = item == null ? "EMPTY"
                        : item.writeToNBT(new NBTTagCompound())
                            .toString();
                }
                return new Evaluation(null, 0, actual, observedGrid, assemblyFailure);
            }
            stage = "getRemainingItems";
            var returns = KeyCounter.checked();
            for (var stack : pattern.getRemainingItems(grid)) {
                if (stack != null) returns.add(stack.what(), stack.amount());
            }
            long reusable = 0;
            stage = "validateRemainder";
            for (var returned : returns) {
                for (var input : pattern.getInputs()) {
                    if (accepts(input, returned.getKey())) {
                        reusable = LongMath.saturatedAdd(reusable, returned.getLongValue());
                        break;
                    }
                }
            }
            return new Evaluation(returns, reusable, null, null, null);
        } catch (RuntimeException failure) {
            throw new IllegalStateException(
                "Assembler callback failed: stage=" + stage
                    + ", "
                    + describePattern()
                    + ", selectedInputs="
                    + describeInputs(inputs),
                failure);
        }
    }

    CraftBranchFailure selectionFailure(AEKey what, long amount, String stage) {
        var failure = java.util.Objects.requireNonNull(lastFailure, "select must fail before reporting its failure");
        var reported = CraftBranchFailure.diagnosed(
            what,
            amount,
            failure.reason(),
            "stage=" + stage + ", " + describePattern() + ", " + failure.describe());
        if (failure.rejected() != null && failure.rejected()
            .assemblyFailure() != null) {
            var cause = failure.rejected()
                .assemblyFailure()
                .cause();
            if (cause != null) reported.initCause(cause);
        }
        return reported;
    }

    String describePattern() {
        var detail = new StringBuilder("patternClass=").append(
            pattern.getClass()
                .getName())
            .append(", definition=")
            .append(pattern)
            .append(", expectedOutput=")
            .append(describeStack(pattern.getPrimaryOutput()))
            .append(", declaredInputs=[");
        var inputs = pattern.getInputs();
        for (int slot = 0, size = inputs.length; slot < size; slot++) {
            detail.append(slot)
                .append(" multiplier=")
                .append(inputs[slot].getMultiplier())
                .append(" options=[");
            for (var option : inputs[slot].possibleInputs()) detail.append(describeStack(option))
                .append(';');
            detail.append("];");
        }
        return detail.append(']')
            .toString();
    }

    private static String describeStack(@Nullable GenericStack stack) {
        return stack == null ? "EMPTY"
            : stack.what()
                .toTag() + " x "
                + stack.amount();
    }

    private static String describeInputs(List<List<GenericStack>> inputs) {
        var result = new StringBuilder("[");
        int[] slot = { 0 };
        CollectionLoops.forEach(inputs, bag -> {
            result.append(" slot ")
                .append(slot[0]++)
                .append('=');
            CollectionLoops.forEach(
                bag,
                stack -> result.append(describeStack(stack))
                    .append(';'));
        });
        return result.append(']')
            .toString();
    }

    private record SelectionFailure(PlayerMessages reason, int slot, boolean allowMissing,
        Object2LongMap<AEKey> available, @Nullable List<List<GenericStack>> rejectedInputs,
        @Nullable Evaluation rejected, int evaluatedGrids, long stockRejections, int templatesSeen,
        int understockedTemplates, int invalidTemplates) implements SelectionOutcome {

        String describe() {
            var detail = new StringBuilder("allowMissing=").append(allowMissing)
                .append(", inputSlot=")
                .append(slot)
                .append(", evaluatedGrids=")
                .append(evaluatedGrids)
                .append(", gridLimit=")
                .append(MAX_GRID_CHOICES)
                .append(", stockRejectedBranches=")
                .append(stockRejections)
                .append(", observedStock=[");
            available.forEach(
                (key, amount) -> detail.append(key.toTag())
                    .append('=')
                    .append(amount)
                    .append(';'));
            detail.append(']');
            if (slot >= 0) detail.append(", templatesSeen=")
                .append(templatesSeen)
                .append(", understockedTemplates=")
                .append(understockedTemplates)
                .append(", invalidTemplates=")
                .append(invalidTemplates);
            if (rejected != null) {
                detail.append(", firstRejectedInputs=")
                    .append(describeInputs(rejectedInputs))
                    .append(", actualOutput=")
                    .append(describeStack(rejected.actualOutput()))
                    .append(", observedGrid=[");
                var grid = rejected.observedGrid();
                for (int i = 0, size = grid.length; i < size; i++) detail.append(i)
                    .append('=')
                    .append(grid[i])
                    .append(';');
                detail.append(']');
                var nativeFailure = rejected.assemblyFailure();
                if (nativeFailure != null) detail.append(", nativeRejection=")
                    .append(
                        nativeFailure.reason()
                            .getTranslationKey());
            }
            return detail.toString();
        }
    }

    private Result result(List<List<GenericStack>> inputs, Evaluation evaluated) {
        // Only the selected grid needs full material accounting. Candidate evaluations retain their returns alone.
        var consumed = KeyCounter.checked();
        for (var bag : inputs) {
            for (var stack : bag) consumed.add(stack.what(), stack.amount());
        }
        var output = KeyCounter.checked();
        output.addAll(evaluated.returned);
        for (var stack : pattern.getOutputs()) output.add(stack.what(), stack.amount());
        return new Result(inputs, consumed, evaluated.returned, output);
    }

    /**
     * Required stock before this same complete grid can execute a sequential batch.
     */
    public long required(Result result, AEKey key, long crafts) {
        if (CraftingCalculation.isCalculationThread()) {
            return CraftingCalculation.runOnMainThread(() -> required(result, key, crafts));
        }
        long in = result.consumed.get(key);
        for (var input : pattern.getInputs()) {
            boolean sameGroup = false;
            for (var possible : input.possibleInputs()) {
                if (possible.what()
                    .getPrimaryKey() == key.getPrimaryKey()) {
                    sameGroup = true;
                    break;
                }
            }
            if (!sameGroup) continue;
            for (var returned : result.returned) {
                if (!returned.getKey()
                    .equals(key)
                    && (accepts(input, returned.getKey()) || returned.getKey()
                        .getPrimaryKey() == key.getPrimaryKey()))
                    return in;
            }
        }
        return KeyAmounts.add(key, in, KeyAmounts.multiply(key, Math.max(0, in - result.output.get(key)), crafts - 1));
    }

    // Borrowed, read-only material accounts. The simulator never changes a published result.
    public record Result(List<List<GenericStack>> inputs, KeyCounter consumed, KeyCounter returned, KeyCounter output)
        implements SelectionOutcome {

        public long batchSize(ICraftingInventory inventory, long limit) {
            for (var entry : consumed) {
                long held = inventory.extract(entry.getKey(), Long.MAX_VALUE, Actionable.SIMULATE);
                if (held < entry.getLongValue()) return 0;
                long loss = entry.getLongValue() - output.get(entry.getKey());
                if (loss > 0) limit = Math.min(limit, (held - entry.getLongValue()) / loss + 1);
            }
            return limit;
        }
    }

    private record Validity(IPatternDetails.IInput input, AEKey key) {}

    private record Evaluation(@Nullable KeyCounter returned, long reusable, @Nullable GenericStack actualOutput,
        String @Nullable [] observedGrid, @Nullable QuantumAssemblerPattern.AssemblyFailure assemblyFailure) {}

    private sealed interface SelectionOutcome permits Result,SelectionFailure {
    }

    private static class Grid {

        private final KeyCounter[] table;
        private final InventoryCrafting inventory = new InventoryCrafting(new ContainerNull(), 3, 3);

        private Grid(int inputs) {
            table = new KeyCounter[inputs];
            Arrays.setAll(table, i -> KeyCounter.checked());
        }

        private void fill(List<List<GenericStack>> inputs) {
            for (int slot = 0; slot < inventory.getSizeInventory(); slot++)
                inventory.setInventorySlotContents(slot, null);
            for (int i = 0; i < table.length; i++) {
                table[i].clear();
                for (var stack : inputs.get(i)) table[i].add(stack.what(), stack.amount());
            }
        }
    }

    private record Selection(List<List<GenericStack>> choices, Object2LongMap<AEKey> available, boolean allowMissing,
        @Nullable List<GenericStack> craftableInputs) {}

    private class Search {

        private final Object2LongMap<AEKey> available;
        private final IPatternDetails.IInput[] inputs;
        private List<List<GenericStack>> options;
        private final Integer[] order;
        private final boolean allowMissing;
        private final @Nullable List<GenericStack> craftableInputs;
        private final KeyCounter[] selected;
        private final KeyCounter taken = KeyCounter.checked();
        private final KeyCounter @Nullable [] inputBudgets;
        private final KeyCounter @Nullable [] budgetTaken;
        private long bestMissing = Long.MAX_VALUE;
        private long uncraftable;
        private long bestUncraftable = Long.MAX_VALUE;
        private int completeChoices;
        private int searchSteps;
        private Evaluation best;
        private List<List<GenericStack>> bestInputs;

        private Evaluation firstRejected;
        private List<List<GenericStack>> firstRejectedInputs;
        private long stockRejections;

        private PlayerMessages failureReason() {
            if (completeChoices >= MAX_GRID_CHOICES || searchSteps >= MAX_SEARCH_STEPS)
                return PlayerMessages.CraftingGridSearchLimit;
            if (firstRejected == null) return PlayerMessages.CraftingGridInsufficientStock;
            var nativeFailure = firstRejected.assemblyFailure();
            return nativeFailure == null ? PlayerMessages.CraftingGridOutputMismatch : nativeFailure.reason();
        }

        private Search(Object2LongMap<AEKey> available, IPatternDetails.IInput[] inputs,
            List<List<GenericStack>> options, Integer[] order, boolean allowMissing,
            KeyCounter @Nullable [] inputBudgets, @Nullable List<GenericStack> craftableInputs) {
            this.available = available;
            this.inputs = inputs;
            this.options = options;
            this.order = order;
            this.allowMissing = allowMissing;
            this.craftableInputs = craftableInputs;
            this.inputBudgets = inputBudgets;
            this.budgetTaken = inputBudgets == null ? null : new KeyCounter[inputs.length];
            if (inputBudgets != null) {
                var groups = new Reference2ObjectOpenHashMap<KeyCounter, KeyCounter>();
                for (int input = 0; input < inputs.length; input++) {
                    if (inputBudgets[input] != null) this.budgetTaken[input] = groups
                        .computeIfAbsent(inputBudgets[input], ignored -> KeyCounter.checked());
                }
            }
            selected = new KeyCounter[inputs.length];
            Arrays.setAll(selected, i -> KeyCounter.checked());
        }

        // Legacy AE also puts fuzzy network variants in possibleInputs. Try the encoded and producer-backed
        // stacks alone first, then declared alternatives, then all candidates. All passes share both limits.
        private void visitDeclaredFirst() {
            var all = options;
            var preferred = new ObjectArrayList<List<GenericStack>>(inputs.length);
            var declared = new ObjectArrayList<List<GenericStack>>(inputs.length);
            for (int i = 0; i < inputs.length; i++) {
                var candidates = all.get(i);
                var remaining = new ObjectOpenHashSet<>(candidates);
                var first = new ObjectArrayList<GenericStack>(2);
                var replacement = craftableInputs == null ? null : craftableInputs.get(i);
                if (replacement != null && remaining.remove(replacement)) first.add(replacement);
                var possible = inputs[i].possibleInputs();
                if (remaining.remove(possible[0])) first.add(possible[0]);
                var alternatives = new ObjectArrayList<>(first);
                // Network snapshots may list every fuzzy hit. Slot validity is a preference here, never
                // a veto on joint substitutions in the final, unrestricted pass.
                for (var stack : possible) {
                    if (remaining.remove(stack) && inputs[i].isValid(stack.what(), level)) alternatives.add(stack);
                }
                if (pattern instanceof QuantumAssemblerPattern) {
                    // The CPU adapter only has the encoded stack and discovers alternatives in its inventory.
                    for (var stack : candidates) {
                        if (remaining.contains(stack) && accepts(inputs[i], stack.what())) alternatives.add(stack);
                    }
                }
                var narrowed = alternatives.isEmpty() ? candidates : alternatives;
                preferred.add(first.isEmpty() ? narrowed : first);
                declared.add(narrowed);
            }
            options = preferred;
            visit(0, 0);
            options = declared;
            if (!declared.equals(preferred)) visit(0, 0);
            options = all;
            if (!all.equals(declared)) visit(0, 0);
        }

        private void visit(int depth, long missing) {
            if (missing > bestMissing || completeChoices >= MAX_GRID_CHOICES || searchSteps >= MAX_SEARCH_STEPS) return;
            if (depth == order.length) {
                if (++completeChoices > MAX_GRID_CHOICES) return;
                var key = new ObjectArrayList<List<GenericStack>>(selected.length);
                for (var bag : selected) {
                    var stacks = new ObjectArrayList<GenericStack>();
                    for (var entry : bag) {
                        if (entry.getLongValue() > 0)
                            stacks.add(new GenericStack(entry.getKey(), entry.getLongValue()));
                    }
                    key.add(stacks);
                }
                var result = evaluate(key);
                if (result.returned() == null) {
                    if (firstRejected == null) {
                        firstRejected = result;
                        firstRejectedInputs = key;
                    }
                    return;
                }
                // Damage values and NBT are opaque recipe state. Prefer grids that return usable inputs,
                // so a consumable alternative cannot crowd a circulating tool out of every slot.
                if (missing < bestMissing || best == null
                    || uncraftable < bestUncraftable
                    || uncraftable == bestUncraftable && result.reusable() > best.reusable()) {
                    best = result;
                    bestInputs = key;
                    bestMissing = missing;
                    bestUncraftable = uncraftable;
                }
                return;
            }
            int index = order[depth];
            visitUnits(depth, index, inputs[index].getMultiplier(), 0, missing);
        }

        private void visitUnits(int depth, int index, long units, int start, long missing) {
            if (missing > bestMissing || completeChoices >= MAX_GRID_CHOICES || searchSteps >= MAX_SEARCH_STEPS) return;
            if (units == 0) {
                visit(depth + 1, missing);
                return;
            }
            var budget = inputBudgets == null ? null : inputBudgets[index];
            var spent = budgetTaken == null ? null : budgetTaken[index];
            var candidates = options.get(index);
            for (int optionIndex = start; optionIndex < candidates.size(); optionIndex++) {
                if (completeChoices >= MAX_GRID_CHOICES || ++searchSteps >= MAX_SEARCH_STEPS) return;
                var option = candidates.get(optionIndex);
                long count = option.amount();
                if (spent != null && count > budget.get(option.what()) - spent.get(option.what())) continue;
                long held = this.available.getLong(option.what());
                long already = taken.get(option.what());
                long available = Math.max(0, held - already);
                long addedMissing = Math.max(0, count - available);
                if (addedMissing > 0 && !allowMissing) {
                    stockRejections++;
                    continue;
                }
                long previousUncraftable = uncraftable;
                if (addedMissing > 0) {
                    var replacement = craftableInputs == null ? null : craftableInputs.get(index);
                    if (!option.equals(replacement)) {
                        // Keep the encoded grid as a fallback if the recipe rejects a joint substitution.
                        if (!option.equals(inputs[index].possibleInputs()[0])) continue;
                        if (replacement != null) uncraftable = LongMath.saturatedAdd(uncraftable, addedMissing);
                    }
                }
                taken.add(option.what(), count);
                if (spent != null) spent.add(option.what(), count);
                selected[index].add(option.what(), count);
                visitUnits(depth, index, units - 1, optionIndex, LongMath.saturatedAdd(missing, addedMissing));
                selected[index].remove(option.what(), count);
                if (spent != null) spent.remove(option.what(), count);
                taken.remove(option.what(), count);
                uncraftable = previousUncraftable;
            }
        }
    }
}
