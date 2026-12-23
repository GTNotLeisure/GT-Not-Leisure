package com.science.gtnl.common.crafting.quantum.crafting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.world.World;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.science.gtnl.common.crafting.quantum.api.crafting.IAssemblerPattern;
import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.networking.crafting.ICraftingService;
import com.science.gtnl.common.crafting.quantum.api.networking.storage.IStorageService;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKeyType;
import com.science.gtnl.common.crafting.quantum.api.stacks.AmountOverflowException;
import com.science.gtnl.common.crafting.quantum.api.stacks.GenericStack;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;
import com.science.gtnl.common.crafting.quantum.core.localization.PlayerMessages;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraph;
import com.science.gtnl.common.crafting.quantum.crafting.graph.GraphBuilder;
import com.science.gtnl.common.crafting.quantum.crafting.inv.NetworkCraftingSimulationState;

import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/** Planning and CPU replay against a small in-memory network, including reuse of the cached graph. */
@Timeout(60)
class QuantumCraftingTest implements ICraftingService, IStorageService {

    private final Key raw = new Key("raw");
    private final Key a = new Key("a");
    private final Key b = new Key("b");
    private final Key c = new Key("c");
    private final Key goal = new Key("goal");
    private final Key ore = new Key("ore");
    private final Key glass = new Key("glass");
    private final Key alternative = new Key("alternative", a);
    private final Map<AEKey, List<IPatternDetails>> recipes = new HashMap<>();
    private final KeyCounter stock = KeyCounter.checked();
    private final CraftingExecutionCache executionCache = new CraftingExecutionCache();
    private CraftingGraph cached;
    private int subsetCopies;
    private int cacheAccesses;
    private boolean requestLocal;
    private Key emitter;

    private void fillLargeNetwork() {
        for (int i = 0; i < NetworkCraftingSimulationState.SNAPSHOT_SUBSET_THRESHOLD; i++) {
            stock.add(new Key("unused-" + i), 1);
        }
    }

    @Test
    void requestLocalEmitterCannotSupplyTheNextRequest() throws Exception {
        add(new Pattern(goal, raw));
        requestLocal = true;
        emitter = raw;
        var local = plan(1);
        assertMissing(local, raw, 0);
        assertEquals(
            1,
            local.emittedItems()
                .get(raw));
        assertNull(cached);
        assertEquals(0, cacheAccesses);

        requestLocal = false;
        emitter = null;
        assertMissing(plan(1), raw, 1);
        assertNotNull(cached);
    }

    @Test
    void requestLocalProducerCannotReadOrReplaceSharedCaches() throws Exception {
        fillLargeNetwork();
        var ordinary = add(new Pattern(goal, raw));
        stock.add(raw, 1);
        stock.add(ore, 1);
        assertMissing(plan(1), raw, 0);
        var shared = cached;
        assertNotNull(shared);
        int accesses = cacheAccesses;

        requestLocal = true;
        var local = new Pattern(goal, ore);
        recipes.put(goal, List.of(local));
        var result = plan(1);
        assertMissing(result, ore, 0);
        assertEquals(
            1,
            result.patternTimes()
                .getLong(local));
        assertEquals(accesses, cacheAccesses);
        assertSame(shared, cached);
        assertEquals(0, subsetCopies);

        requestLocal = false;
        recipes.put(goal, List.of(ordinary));
        assertEquals(
            1,
            plan(1).patternTimes()
                .getLong(ordinary));
        assertSame(shared, cached);
        assertEquals(1, subsetCopies);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void cachedSubstitutionUsesCurrentVariants(boolean large) throws Exception {
        if (large) fillLargeNetwork();
        var first = add(new Grid(goal, a));
        first.substitute = true;
        stock.add(a, 1);
        assertMissing(plan(1), a, 0);
        var shared = cached;
        assertMissing(plan(1), a, 0);
        assertSame(shared, cached);
        assertEquals(large ? 1 : 0, subsetCopies);
        var current = new Grid(goal, a);
        current.substitute = true;
        current.getInputs()[0] = new Input(new GenericStack[] { stack(a, 1), stack(alternative, 1) }, alternative);
        recipes.put(goal, List.of(current));
        stock.set(a, 0);
        stock.add(alternative, 1);
        var result = plan(1);
        assertEquals(large ? 1 : 0, subsetCopies);
        assertMissing(result, a, 0);
        assertEquals(
            1,
            result.patternTimes()
                .getLong(current));
        assertEquals(
            1,
            result.usedItems()
                .get(alternative));
    }

    @Test
    void initialStockCountsAPartialSupplyOnceAndIgnoresLaterChanges() throws Exception {
        add(new Pattern(List.of(stack(goal, 1)), stack(raw, 5), stack(ore, 1), stack(glass, 1)));
        stock.add(raw, 3);
        stock.add(ore, 4);
        var calculation = calculation(1);
        var result = plan(calculation);
        assertEquals(
            2,
            result.missingItems()
                .get(raw));
        assertEquals(
            1,
            result.missingItems()
                .get(glass));
        stock.set(raw, 8);
        stock.set(ore, 0);
        stock.set(glass, 1);
        var initial = KeyCounter.checked();
        calculation.forEachInitialStock(result, initial::add);
        assertEquals(3, initial.get(raw));
        assertEquals(4, initial.get(ore));
        assertEquals(0, initial.get(glass));
    }

    @Test
    void siblingDemandsShareStockAndReportOnlyTheCombinedShortfall() throws Exception {
        add(new Pattern(List.of(stack(a, 1)), stack(raw, 2)));
        add(new Pattern(List.of(stack(b, 1)), stack(raw, 3)));
        add(new Pattern(goal, a, b));
        for (int available = 0; available <= 6; available++) {
            stock.set(raw, available);
            var result = plan(1);
            assertMissing(result, raw, Math.max(0, 5 - available));
            assertEquals(
                Math.min(available, 5),
                result.usedItems()
                    .get(raw));
        }
    }

    @Test
    void oneIntermediateBatchSuppliesBothBranchesEvenWhenOreIsMissing() throws Exception {
        var smelt = add(new Pattern(List.of(stack(c, 4)), stack(ore, 1)));
        add(new Pattern(a, c, c));
        add(new Pattern(b, c, c));
        add(new Pattern(goal, a, b));
        for (int available = 0; available <= 2; available++) {
            stock.set(ore, available);
            var result = plan(1);
            assertMissing(result, ore, available == 0 ? 1 : 0);
            assertEquals(
                1,
                result.patternTimes()
                    .getLong(smelt));
            assertEquals(
                Math.min(available, 1),
                result.usedItems()
                    .get(ore));
        }
    }

    @Test
    void cachedGraphStillFindsByproductWhenPrimaryOutputIsInStock() throws Exception {
        var both = add(new Pattern(List.of(stack(a, 1), stack(b, 1)), stack(raw, 1)));
        add(new Pattern(goal, a, b));
        stock.add(raw, 1);
        stock.add(a, 1);
        for (int run = 0; run < 2; run++) {
            var result = plan(1);
            assertMissing(result, b, 0);
            assertEquals(
                1,
                result.patternTimes()
                    .getLong(both));
            assertEquals(
                1,
                result.usedItems()
                    .get(raw));
        }
    }

    private Grid ring(boolean substitutes, boolean custom) {
        var ring = new Grid(goal, a, a, a, a, a, a, a, a) {

            @Override
            public boolean acceptsCandidate(IInput input, AEKey key, World world) {
                return custom || input.isValid(key, world);
            }

            @Override
            public int candidatePriority(AEKey key) {
                // Force unrelated fuzzy variants ahead of both valid plates.
                return key == a || key == alternative ? 1 : 0;
            }

            @Override
            public void fillCraftingGrid(KeyCounter[] inputs, CraftingGridAccessor grid) {
                enabled = inputs.length == 8;
                for (var slot : inputs) {
                    if (slot.get(a) + (substitute ? slot.get(alternative) : 0) != 1) enabled = false;
                }
            }
        };
        ring.substitute = substitutes;
        var variants = new GenericStack[16];
        variants[0] = stack(a, 1);
        for (int i = 1; i < 15; i++) {
            var unrelated = new Key("unrelated-" + i, a);
            stock.add(unrelated, 64);
            variants[i] = stack(unrelated, 1);
        }
        variants[15] = stack(alternative, 1);
        if (substitutes) {
            for (int i = 0; i < 8; i++) {
                ring.getInputs()[i] = new Input(variants, alternative);
            }
        }
        return ring;
    }

    @ParameterizedTest
    @CsvSource({ "false,8,0", "false,0,8", "true,0,0", "true,5,0", "true,0,8", "true,5,3" })
    void ringReportsOnlyMissingIngredients(boolean substitutes, int stored, int alternatives) throws Exception {
        var ring = add(ring(substitutes, false));
        stock.add(a, stored);
        stock.add(alternative, alternatives);
        int usedAlternatives = substitutes ? alternatives : 0;
        var plan = plan(1);
        assertEquals(
            1,
            plan.patternTimes()
                .getLong(ring));
        assertEquals(
            stored,
            plan.usedItems()
                .get(a));
        assertEquals(
            usedAlternatives,
            plan.usedItems()
                .get(alternative));
        assertMissing(plan, a, 8 - stored - usedAlternatives);
    }

    @ParameterizedTest
    @CsvSource({ "false,0,8", "false,3,5", "false,0,5", "true,0,8", "true,3,5", "true,0,5", "true,3,2" })
    void ringRequestsOnlyTheShortfallFromItsProducer(boolean substituteOnly, int stored, int supply) throws Exception {
        var ring = add(ring(true, false));
        var maker = add(new Pattern(substituteOnly ? alternative : a, raw));
        stock.add(a, stored);
        stock.add(raw, supply);
        for (int run = 0; run < 2; run++) {
            var plan = plan(1);
            assertEquals(
                1,
                plan.patternTimes()
                    .getLong(ring));
            assertEquals(
                8 - stored,
                plan.patternTimes()
                    .getLong(maker));
            assertEquals(
                stored,
                plan.usedItems()
                    .get(a));
            assertEquals(
                supply,
                plan.usedItems()
                    .get(raw));
            assertMissing(plan, raw, 8 - stored - supply);
        }
    }

    @Test
    void customRingTriesDeclaredAndCraftablePlatesBeforeTheGridLimit() {
        var ring = ring(true, true);
        var simulation = new CraftingAssemblerSimulation(ring, null);
        var inventory = new NetworkCraftingSimulationState(copyInventory());
        var encoded = simulation.select(inventory, true);
        assertNotNull(encoded);
        assertEquals(
            8,
            encoded.consumed()
                .get(a));
        var producer = simulation.selectForPlanning(inventory, Collections.nCopies(8, stack(alternative, 1)));
        assertNotNull(producer);
        assertEquals(
            8,
            producer.consumed()
                .get(alternative));

        stock.add(alternative, 8);
        var stocked = simulation.select(new NetworkCraftingSimulationState(copyInventory()), true);
        assertNotNull(stocked);
        assertEquals(
            8,
            stocked.consumed()
                .get(alternative));
        var outputs = KeyCounter.checked();
        var table = CraftingAssemblerSimulation.extractInputs(
            ring,
            new NetworkCraftingSimulationState(copyInventory()),
            null,
            outputs,
            KeyCounter.checked(),
            1);
        assertNotNull(table);
        assertEquals(8, table.length);
        for (var slot : table) assertEquals(1, slot.get(alternative));
        assertEquals(1, outputs.get(goal));
    }

    @Test
    void planningHintsNeverSupplyCpuStockOrOverrideJointValidation() {
        var grid = new Grid(goal, a, a) {

            @Override
            public boolean acceptsCandidate(IInput input, AEKey key, World world) {
                return key == a || key == alternative;
            }

            @Override
            public void fillCraftingGrid(KeyCounter[] inputs, CraftingGridAccessor grid) {
                // Either both plates change together or neither does.
                enabled = inputs[0].get(a) == inputs[1].get(a);
            }
        };
        grid.substitute = true;
        grid.returned = a;
        stock.add(alternative, 1);
        var inventory = new NetworkCraftingSimulationState(copyInventory());
        var simulation = new CraftingAssemblerSimulation(grid, null);
        var hints = List.of(stack(alternative, 1), stack(alternative, 1));
        var planned = simulation.selectForPlanning(inventory, hints);
        assertNotNull(planned);
        assertEquals(
            2,
            planned.consumed()
                .get(alternative));
        assertEquals(
            1,
            planned.returned()
                .get(a));
        assertNull(simulation.select(inventory, false));
        assertNull(
            CraftingAssemblerSimulation
                .extractInputs(grid, inventory, null, KeyCounter.checked(), KeyCounter.checked(), 1));
        assertEquals(1, inventory.getAvailableAmount(alternative));
        var fallback = simulation.select(inventory, true);
        assertNotNull(fallback);
        assertEquals(
            2,
            fallback.consumed()
                .get(a));
    }

    @ParameterizedTest
    @CsvSource({ "1,0,2", "1,1,1", "1,0,1", "2,0,4", "2,1,2", "3,0,6" })
    void siblingConsumesAnInputAlsoNeededByTheFinalGrid(int count, int stored, int supply) throws Exception {
        var maker = add(new Grid(a, raw));
        var part = add(new Grid(b, a));
        var root = add(new Grid(goal, a, b));
        root.substitute = true;
        stock.add(a, stored);
        stock.add(raw, supply);
        int needed = 2 * count - stored;
        for (int run = 0; run < 2; run++) {
            var plan = plan(count);
            assertEquals(
                needed,
                plan.patternTimes()
                    .getLong(maker));
            assertEquals(
                count,
                plan.patternTimes()
                    .getLong(part));
            assertEquals(
                count,
                plan.patternTimes()
                    .getLong(root));
            assertEquals(
                supply,
                plan.usedItems()
                    .get(raw));
            assertEquals(
                stored,
                plan.usedItems()
                    .get(a));
            assertMissing(plan, raw, needed - supply);
        }
    }

    @ParameterizedTest
    @CsvSource({ "1,7", "1,6", "3,21", "3,17", "10000,70000" })
    void nineSlotPatternSharesDustWithComponents(int count, int supply) throws Exception {
        var maker = add(new Grid(a, raw));
        var part = add(new Grid(b, a));
        add(new Grid(goal, a, ore, a, b, glass, b, a, b, a)).substitute = true;
        stock.add(raw, supply);
        stock.add(ore, count);
        stock.add(glass, count);
        var plan = plan(count);
        assertMissing(plan, raw, 7L * count - supply);
        assertEquals(
            7L * count,
            plan.patternTimes()
                .getLong(maker));
        assertEquals(
            3L * count,
            plan.patternTimes()
                .getLong(part));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void returnedToolCanBeShared(boolean stored) throws Exception {
        var maker = add(new Grid(a, raw));
        add(new Grid(b, a)).returned = a;
        add(new Grid(goal, a, b)).substitute = true;
        stock.add(stored ? a : raw, 1);
        var plan = plan(1);
        assertMissing(plan, goal, 0);
        assertEquals(
            stored ? 0 : 1,
            plan.patternTimes()
                .getLong(maker));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2, 3, 4, 5 })
    void dependentInputsCanBeAcquiredInAnyOrder(int order) throws Exception {
        Key[] keys = { a, b, c };
        var first = keys[order / 2];
        var second = keys[(order / 2 + 1 + order % 2) % 3];
        var third = keys[(order / 2 + 2 - order % 2) % 3];
        var maker = add(new Grid(first, raw));
        var middle = add(new Grid(second, first));
        add(new Grid(third, second));
        add(new Grid(goal, a, b, c)).substitute = true;
        stock.add(raw, 3);
        var plan = plan(1);
        assertMissing(plan, goal, 0);
        assertEquals(
            3,
            plan.patternTimes()
                .getLong(maker));
        assertEquals(
            2,
            plan.patternTimes()
                .getLong(middle));
    }

    @Test
    void changedRecipeLeavesOnlyTheUnstockedShareMissing() throws Exception {
        var broken = add(new Grid(a, raw));
        add(new Grid(goal, a, b));
        stock.add(a, 1);
        stock.add(b, 3);
        stock.add(raw, 2);
        assertMissing(plan(3), goal, 0);
        broken.enabled = false;
        var plan = plan(3);
        assertMissing(plan, a, 2);
        assertEquals(
            1,
            plan.usedItems()
                .get(a));
        assertEquals(
            3,
            plan.usedItems()
                .get(b));
        assertEquals(
            0,
            plan.patternTimes()
                .getLong(broken));
        var reason = plan.unavailableReason(a);
        assertNotNull(reason);
        assertEquals(PlayerMessages.CraftingGridOutputMismatch, reason.getDiagnosticReason());
        assertTrue(
            reason.getDiagnosticDetails()
                .contains("observedGrid="));
    }

    @Test
    void rejectedPatternDoesNotHideValidAlternative() throws Exception {
        add(new Grid(goal, a)).enabled = false;
        var usable = add(new Grid(goal, b));
        var plan = plan(2);
        assertMissing(plan, b, 2);
        assertEquals(
            2,
            plan.patternTimes()
                .getLong(usable));
    }

    @Test
    void emptySlotReportsUnavailablePattern() throws Exception {
        add(new Grid(goal, (Key) null));
        var plan = plan(3);
        assertMissing(plan, goal, 3);
        var reason = plan.unavailableReason(goal);
        assertNotNull(reason);
        assertEquals(PlayerMessages.CraftingNoInputCandidate, reason.getDiagnosticReason());
    }

    @Test
    void rejectedGridIsDiagnosedWithoutRepeatingTheCallback() {
        var grid = new Grid(goal, a);
        grid.enabled = false;
        var simulation = new CraftingAssemblerSimulation(grid, null);
        stock.add(a, 1);
        var inventory = new NetworkCraftingSimulationState(copyInventory());
        for (int i = 0; i < 2; i++) {
            assertNull(simulation.select(inventory, false));
            var failure = simulation.selectionFailure(goal, 1, "test");
            assertEquals(PlayerMessages.CraftingGridOutputMismatch, failure.getDiagnosticReason());
            assertTrue(
                failure.getDiagnosticDetails()
                    .contains("actualOutput=EMPTY"));
        }
        assertEquals(1, grid.calls);
    }

    @Test
    void sharedBudgetCannotBeSpentTwiceEvenAfterAnUnrestrictedCacheHit() {
        var simulation = new CraftingAssemblerSimulation(new Grid(goal, a, a), null);
        stock.add(a, 2);
        var inventory = new NetworkCraftingSimulationState(copyInventory());
        assertNotNull(simulation.select(inventory, false));
        var budget = KeyCounter.checked();
        budget.add(a, 1);
        var limits = new KeyCounter[] { budget, budget };
        assertNull(simulation.select(inventory, false, limits));
        assertEquals(1, budget.get(a));
        budget.add(a, 1);
        assertNotNull(simulation.select(inventory, false, limits));
    }

    @Test
    void callbackFailurePreservesStageAndCause() {
        var cause = new IllegalStateException("broken callback");
        var grid = new Grid(goal, a) {

            @Override
            public GenericStack assemble(InventoryCrafting input, World world) {
                throw cause;
            }
        };
        var simulation = new CraftingAssemblerSimulation(grid, null);
        stock.add(a, 1);
        var inventory = new NetworkCraftingSimulationState(copyInventory());
        var failure = assertThrows(IllegalStateException.class, () -> simulation.select(inventory, false));
        assertSame(cause, failure.getCause());
        assertTrue(
            failure.getMessage()
                .contains("stage=assemble"));
    }

    @Test
    void noGainCycleRetainsItsFailureReason() throws Exception {
        add(new Pattern(goal, a));
        add(new Pattern(a, goal));
        var plan = plan(3);
        assertMissing(plan, goal, 3);
        assertTrue(
            plan.patternTimes()
                .isEmpty());
        var reason = plan.unavailableReason(goal);
        assertNotNull(reason);
        assertEquals(PlayerMessages.CraftingNoNetOutput, reason.getLocalizedMessageKey());
        assertTrue(
            reason.getCycle()
                .items()
                .contains(a));
    }

    @Test
    void partiallySuppliedCycleConsumesOnlyRealInputs() throws Exception {
        var forward = add(new Pattern(goal, a));
        var reverse = add(new Pattern(a, goal));
        stock.add(a, 2);
        var plan = plan(5);
        assertMissing(plan, goal, 3);
        assertEquals(
            2,
            plan.patternTimes()
                .getLong(forward));
        assertEquals(
            0,
            plan.patternTimes()
                .getLong(reverse));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void stockedOutputCannotMakeALosingCycleProductive(int mode) throws Exception {
        var forward = add(new Pattern(goal, b));
        var reverse = add(new Pattern(b, goal, goal));
        if (mode == 1) add(new Pattern(goal, goal));
        if (mode == 2) add(new Pattern(b, ore));
        stock.add(goal, 10);
        for (int run = 0; run < 2; run++) {
            var plan = plan(3);
            assertMissing(plan, mode == 2 ? ore : goal, 3);
            assertEquals(
                0,
                plan.usedItems()
                    .get(goal));
            assertEquals(
                0,
                plan.patternTimes()
                    .getLong(reverse));
            assertEquals(
                mode == 2 ? 3 : 0,
                plan.patternTimes()
                    .getLong(forward));
        }
    }

    @Test
    void preferDirectShortageOverAFeedbackLoop() throws Exception {
        add(new Pattern(goal, a, b, b, b, b));
        add(new Pattern(a, goal, goal));
        var useful = add(new Pattern(goal, raw, raw));
        stock.add(b, 12);
        stock.add(raw, 3);
        var plan = plan(3);
        assertMissing(plan, raw, 3);
        assertEquals(
            3,
            plan.patternTimes()
                .getLong(useful));
    }

    @Test
    void losingIntermediatePreservesIndependentBranches() throws Exception {
        add(new Pattern(goal, a, a, c));
        add(new Pattern(c, ore, ore));
        var forward = add(new Pattern(a, b));
        var reverse = add(new Pattern(b, a, a));
        stock.add(a, 1);
        stock.add(b, 2);
        stock.add(ore, 5);
        var plan = plan(3);
        assertEquals(
            3,
            plan.missingItems()
                .get(a));
        assertEquals(
            1,
            plan.missingItems()
                .get(ore));
        assertEquals(
            2,
            plan.patternTimes()
                .getLong(forward));
        assertEquals(
            0,
            plan.patternTimes()
                .getLong(reverse));
    }

    private static GenericStack stack(Key key, long amount) {
        return new GenericStack(key, amount);
    }

    @Test
    void conversionCostIsIndependentOfTheEntryIntoTheCycle() throws Exception {
        add(new Pattern(List.of(stack(a, 1)), stack(glass, 1), stack(b, 1000)));
        var source = add(new Pattern(List.of(stack(a, 4)), stack(ore, 16), stack(glass, 16)));
        add(new Pattern(List.of(stack(b, 1000)), stack(a, 1)));
        add(new Pattern(List.of(stack(goal, 1)), stack(b, 1000), stack(a, 2)));
        var scarcity = new Object2DoubleOpenHashMap<AEKey>();
        scarcity.put(a, 1);
        scarcity.put(b, 1);
        for (var start : List.of(a, b, goal)) {
            var builder = new GraphBuilder(calculation(1));
            var graph = builder.buildGraph(start, 1);
            assertTrue(graph.hasRecursion());
            assertSame(
                source,
                builder.choosePatterns(graph, scarcity, null)
                    .get(a));
        }
    }

    @Test
    void partialSwitchRequiresTiedPriorityAndRechecksStockAfterCacheHit() throws Exception {
        var preferred = add(new Pattern(a, raw));
        var alternate = add(new Pattern(a, ore));
        add(new Pattern(b, raw));
        add(new Pattern(goal, a, b, glass));
        stock.add(raw, 1);
        stock.add(ore, 1);
        var partial = plan(1);
        assertMissing(partial, glass, 1);
        assertEquals(
            1,
            partial.patternTimes()
                .getLong(alternate));
        stock.set(raw, 2);
        var stocked = plan(1);
        assertMissing(stocked, glass, 1);
        assertEquals(
            1,
            stocked.patternTimes()
                .getLong(preferred));
        stock.set(raw, 1);
        preferred.priority = 10;
        var prioritized = plan(1);
        assertEquals(
            1,
            prioritized.missingItems()
                .get(raw));
        assertEquals(
            1,
            prioritized.missingItems()
                .get(glass));
        assertEquals(
            1,
            prioritized.patternTimes()
                .getLong(preferred));
        stock.add(glass, 1);
        var complete = plan(1);
        assertMissing(complete, raw, 0);
        assertEquals(
            1,
            complete.patternTimes()
                .getLong(alternate));
    }

    @Test
    void largeGraphCanBypassADeadEndWithoutLosingOtherRequirements() throws Exception {
        var cycle = add(new Pattern(List.of(stack(a, 1)), stack(b, 1000), stack(glass, 1)));
        var maker = add(new Pattern(List.of(stack(a, 4)), stack(ore, 16), stack(glass, 16)));
        var drain = add(new Pattern(List.of(stack(b, 1000)), stack(a, 1)));
        int width = 700;
        var inputs = new ArrayList<GenericStack>();
        for (int i = 0; i < width; i++) {
            var part = new Key("part-" + i);
            add(new Pattern(part, raw));
            inputs.add(stack(part, 1));
        }
        inputs.addAll(List.of(stack(b, 2000), stack(a, 6), stack(c, 1)));
        add(new Pattern(List.of(stack(goal, 1)), inputs.toArray(GenericStack[]::new)));
        stock.add(raw, width);
        stock.add(ore, 32);
        stock.add(glass, 32);
        var result = plan(1);
        assertMissing(result, c, 1);
        assertEquals(
            width,
            result.usedItems()
                .get(raw));
        assertEquals(
            32,
            result.usedItems()
                .get(ore));
        assertEquals(
            32,
            result.usedItems()
                .get(glass));
        assertEquals(
            0,
            result.patternTimes()
                .getLong(cycle));
        assertEquals(
            2,
            result.patternTimes()
                .getLong(maker));
        assertEquals(
            2,
            result.patternTimes()
                .getLong(drain));
    }

    @Test
    void competingBranchesCannotBothSpendTheLastSubstitute() throws Exception {
        var spare = new Key("spare");
        var alternate = new Key("alternate");
        var fixed = new Key("fixed");
        var unrelated = new Key("unrelated");
        add(new Pattern(a, raw));
        add(new Pattern(a, spare));
        add(new Pattern(b, ore));
        add(new Pattern(b, spare));
        add(new Pattern(c, glass));
        add(new Pattern(c, alternate));
        add(new Pattern(fixed, raw, ore, glass));
        add(new Pattern(goal, a, b, c, fixed, unrelated));
        for (var key : List.of(spare, raw, ore, alternate, glass)) stock.add(key, 1);
        var result = plan(1);
        for (var key : List.of(spare, raw, ore, alternate, glass)) assertEquals(
            1,
            result.usedItems()
                .get(key));
        assertEquals(
            2,
            result.missingItems()
                .size());
        assertEquals(
            1,
            result.missingItems()
                .get(unrelated));
        assertEquals(
            1,
            result.missingItems()
                .get(raw)
                + result.missingItems()
                    .get(ore));
    }

    @Test
    void linkedSwitchesReleaseStockWhenNeitherSwitchHelpsAlone() throws Exception {
        var shared = new Key("shared");
        var spare = new Key("spare");
        var scarce = new Key("scarce");
        var fixed = new Key("fixed");
        add(new Pattern(a, shared, shared));
        var release = add(new Pattern(a, spare, spare, spare));
        add(new Pattern(b, spare, spare));
        add(new Pattern(b, shared, shared));
        add(new Pattern(c, scarce, scarce, scarce));
        add(new Pattern(c, shared, shared, shared));
        add(new Pattern(fixed, shared, shared));
        add(new Pattern(ore, scarce, scarce));
        add(new Pattern(ore, shared, shared, shared));
        add(new Pattern(goal, a, b, c, fixed, ore, glass));
        stock.add(scarce, 3);
        stock.add(spare, 5);
        stock.add(shared, 5);
        for (int run = 0; run < 2; run++) {
            var result = plan(1);
            assertMissing(result, glass, 1);
            assertEquals(
                1,
                result.patternTimes()
                    .getLong(release));
            assertEquals(
                5,
                result.usedItems()
                    .get(shared));
            assertEquals(
                5,
                result.usedItems()
                    .get(spare));
        }
    }

    @Test
    void closedConversionRequiresASeed() throws Exception {
        add(new Pattern(List.of(stack(a, 1)), stack(b, 1000)));
        add(new Pattern(List.of(stack(b, 1000)), stack(a, 1)));
        add(new Pattern(List.of(stack(goal, 1)), stack(a, 1), stack(b, 1000)));
        var result = plan(1);
        assertTrue(result.simulation());
        assertTrue(
            result.missingItems()
                .get(a) > 0
                || result.missingItems()
                    .get(b) > 0);
        assertTrue(
            result.usedItems()
                .isEmpty());
    }

    @Test
    void smallerTotalCannotMoveShortageToAnotherMaterial() throws Exception {
        add(new Pattern(List.of(stack(goal, 1)), stack(raw, 1000)));
        add(new Pattern(goal, ore));
        assertMissing(plan(1), raw, 1000);
    }

    @Test
    void materialLedgerWidensOnlyWhenNeededAndPreservesCancellation() {
        var counts = new Object2LongOpenHashMap<IPatternDetails>();
        var recycle = new Pattern(List.of(stack(raw, Long.MAX_VALUE - 1), stack(goal, 1)), stack(raw, Long.MAX_VALUE));
        counts.put(recycle, 2);
        var result = new CraftingPlan(
            stack(goal, 2),
            0,
            false,
            KeyCounter.checked(),
            KeyCounter.checked(),
            KeyCounter.checked(),
            counts,
            null);
        assertEquals(
            2,
            CraftingCpuReplay.materialDeficits(result)
                .get(raw));
        var allowance = KeyCounter.checked();
        allowance.add(raw, 2);
        assertTrue(
            CraftingCpuReplay.materialDeficits(result, allowance)
                .isEmpty());
        counts.clear();
        counts.put(new Pattern(List.of(stack(goal, 1)), stack(raw, Long.MAX_VALUE)), 2);
        assertThrows(AmountOverflowException.class, () -> CraftingCpuReplay.materialDeficits(result));
        result.usedItems()
            .add(raw, Long.MAX_VALUE);
        assertEquals(
            Long.MAX_VALUE,
            CraftingCpuReplay.materialDeficits(result)
                .get(raw));
        assertEquals(
            Long.MAX_VALUE - 2,
            CraftingCpuReplay.materialDeficits(result, allowance)
                .get(raw));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1 })
    void stockConversionChecksTheHighestDependencyBit(int seed) throws Exception {
        var keys = new Key[64];
        keys[0] = goal;
        for (int i = 1; i < keys.length; i++) {
            keys[i] = new Key("key-" + i);
            add(new Pattern(keys[i - 1], keys[i]));
        }
        add(new Pattern(keys[63], keys[62]));
        stock.set(keys[63], seed);
        var calculation = calculation(1);
        var missing = KeyCounter.checked();
        missing.add(goal, 1);
        var original = new CraftingPlan(
            stack(goal, 1),
            0,
            true,
            KeyCounter.checked(),
            KeyCounter.checked(),
            missing,
            new Object2LongOpenHashMap<>(),
            null);
        var converted = CraftingStockConversion.tryPlan(original, calculation);
        if (seed == 0) {
            assertNull(converted);
        } else {
            assertNotNull(converted);
            assertMissing(converted, goal, 0);
            assertEquals(
                63,
                converted.patternTimes()
                    .size());
            assertTrue(CraftingCpuReplay.runs(converted, calculation));
        }
    }

    @Test
    void duplicateSlotsPreserveSingleItemExtractionInEitherOrder() throws Exception {
        add(
            new Pattern(
                List.of(stack(goal, 1), stack(a, 2), stack(b, 2)),
                stack(a, 1),
                stack(b, 6),
                stack(a, 6),
                stack(b, 1)));
        stock.add(a, 17);
        stock.add(b, 17);
        var result = plan(3);
        assertMissing(result, a, 0);
        assertEquals(
            17,
            result.usedItems()
                .get(a));
        assertEquals(
            17,
            result.usedItems()
                .get(b));
    }

    private <T extends Pattern> T add(T pattern) {
        recipes.computeIfAbsent(
            pattern.getPrimaryOutput()
                .what(),
            key -> new ArrayList<>())
            .add(pattern);
        return pattern;
    }

    private CraftingCalculation calculation(long count) {
        return new CraftingCalculation(null, this, this, "test", new GenericStack(goal, count)) {

            @Override
            public void handlePausing() throws InterruptedException {
                // Only the calculation thread needs a time slice. Independent replay runs after it has finished.
                if (isCalculationThread()) super.handlePausing();
            }
        };
    }

    private CraftingPlan plan(long count) throws Exception {
        return plan(calculation(count));
    }

    private CraftingPlan plan(CraftingCalculation calculation) throws Exception {
        var task = new FutureTask<>(calculation::run);
        var worker = new Thread(task);
        worker.setDaemon(true);
        worker.start();
        try {
            while (!task.isDone() && calculation.simulateFor(100_000)) {
                if (Thread.interrupted()) throw new InterruptedException();
            }
            var plan = task.get(2, TimeUnit.SECONDS);
            assertTrue(CraftingCpuReplay.runs(plan, calculation));
            for (var entry : plan.usedItems()) assertTrue(entry.getLongValue() <= stock.get(entry.getKey()));
            return plan;
        } finally {
            calculation.cancel();
        }
    }

    private static void assertMissing(CraftingPlan plan, Key what, long amount) {
        assertEquals(
            amount,
            plan.missingItems()
                .get(what));
        assertEquals(
            amount > 0 ? 1 : 0,
            plan.missingItems()
                .size());
        assertEquals(amount > 0, plan.simulation());
    }

    @Override
    public Collection<IPatternDetails> getCraftingFor(AEKey key) {
        return recipes.getOrDefault(key, List.of());
    }

    @Override
    public boolean hasTopPriority(AEKey key, IPatternDetails candidate) {
        var patterns = recipes.get(key);
        return patterns.contains(candidate)
            && ((Pattern) candidate).priority == ((Pattern) patterns.getFirst()).priority;
    }

    @Override
    public AEKey getFuzzyCraftable(AEKey key, Predicate<AEKey> filter) {
        for (var candidate : recipes.keySet()) {
            if (candidate.getPrimaryKey() == key.getPrimaryKey() && filter.test(candidate)) return candidate;
        }
        return null;
    }

    @Override
    public boolean canEmitFor(AEKey key) {
        return key == emitter;
    }

    @Override
    public long getRecursiveIngredientReserveAmount() {
        return 0;
    }

    @Override
    public int getInventorySize() {
        return stock.size();
    }

    @Override
    public KeyCounter copyInventory() {
        var copy = KeyCounter.checked();
        copy.addAll(stock);
        return copy;
    }

    @Override
    public KeyCounter copyInventory(Collection<AEKey> keys, Set<AEKey> fuzzy) {
        subsetCopies++;
        var copy = KeyCounter.checked();
        for (var key : keys) {
            if (fuzzy.contains(key)) {
                for (var entry : stock) {
                    if (entry.getKey()
                        .getPrimaryKey() == key.getPrimaryKey()) copy.set(entry.getKey(), entry.getLongValue());
                }
            } else if (stock.get(key) > 0) copy.set(key, stock.get(key));
        }
        return copy;
    }

    @Override
    public long getGraphCacheRevision() {
        return requestLocal ? UNCACHED_REVISION : 1;
    }

    @Override
    public CraftingExecutionCache getExecutionCache() {
        cacheAccesses++;
        return executionCache;
    }

    @Override
    public CraftingGraph peekCachedGraph(AEKey key) {
        cacheAccesses++;
        return cached;
    }

    @Override
    public CraftingGraph takeCachedGraph(AEKey key) {
        cacheAccesses++;
        var graph = cached;
        cached = null;
        return graph;
    }

    @Override
    public void putCachedGraph(AEKey key, CraftingGraph graph) {
        cacheAccesses++;
        cached = graph;
    }

    private static class Key extends AEKey {

        private static final AEKeyType TYPE = new AEKeyType("test", 1, 8, false);
        private final String name;
        private final Object primary;

        Key(String name) {
            this(name, null);
        }

        Key(String name, Key primary) {
            this.name = name;
            this.primary = primary == null ? this : primary;
        }

        @Override
        public AEKeyType getType() {
            return TYPE;
        }

        @Override
        public Object getPrimaryKey() {
            return primary;
        }

        @Override
        public Object toTag() {
            return name;
        }

        @Override
        public String toString() {
            return name;
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public boolean equals(Object other) {
            return other == this;
        }
    }

    private record Input(GenericStack[] possibleInputs, Key alternative) implements IPatternDetails.IInput {

        Input(GenericStack[] possibleInputs) {
            this(possibleInputs, null);
        }

        @Override
        public long getMultiplier() {
            return 1;
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            return null;
        }

        @Override
        public boolean isValid(AEKey key, World world) {
            return possibleInputs.length > 0 && (possibleInputs[0].what() == key || alternative == key);
        }
    }

    private static class Pattern implements IPatternDetails {

        int priority;
        private final IInput[] inputs;
        private final List<GenericStack> outputs;

        Pattern(List<GenericStack> products, GenericStack... ingredients) {
            outputs = products;
            inputs = new IInput[ingredients.length];
            Arrays.setAll(inputs, i -> new Input(new GenericStack[] { ingredients[i] }));
        }

        Pattern(Key output, Key... ingredients) {
            outputs = List.of(new GenericStack(output, 1));
            inputs = new IInput[ingredients.length];
            for (int i = 0; i < ingredients.length; i++) {
                var key = ingredients[i];
                inputs[i] = new Input(key == null ? new GenericStack[0] : new GenericStack[] { stack(key, 1) });
            }
        }

        @Override
        public IInput[] getInputs() {
            return inputs;
        }

        @Override
        public List<GenericStack> getOutputs() {
            return outputs;
        }

        @Override
        public boolean supportsStaticExecution() {
            return true;
        }
    }

    private static class Grid extends Pattern implements IAssemblerPattern {

        int calls;
        boolean enabled = true;
        boolean substitute;
        Key returned;

        Grid(Key output, Key... ingredients) {
            super(output, ingredients);
        }

        @Override
        public boolean isCrafting() {
            return true;
        }

        @Override
        public boolean canSubstitute() {
            return substitute;
        }

        @Override
        public boolean supportsStaticExecution() {
            return false;
        }

        @Override
        public GenericStack assemble(InventoryCrafting input, World world) {
            calls++;
            return enabled ? getPrimaryOutput() : null;
        }

        @Override
        public List<GenericStack> getRemainingItems(InventoryCrafting input) {
            return returned == null ? List.of() : List.of(new GenericStack(returned, 1));
        }

        @Override
        public void fillCraftingGrid(KeyCounter[] inputs, CraftingGridAccessor grid) {}
    }
}
