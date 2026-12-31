package com.science.gtnl.common.crafting.cycle;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.ImmutableList;

import appeng.api.AEApi;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.security.IActionHost;
import appeng.api.storage.data.IAEStack;
import appeng.api.util.DimensionalCoord;
import appeng.me.cache.CraftingGridCache;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;

/**
 * Finds the crafting cycles a request can run into, whatever calculates it: the patterns reachable from the requested
 * item whose inputs lead back to their own outputs, and the machines that hold them. A cycle none of whose patterns
 * makes more of the cycle than it takes cannot make anything on its own, which is what a calculation reports as having
 * no net output.
 */
public class RecursivePatternFinder {

    private static final int MAX_KEYS = 8192;

    /**
     * @param pattern the encoded pattern, by which the crafts of a crafting tree are matched to it
     * @param icon    what a crafting tree shows for the machine crafting it
     */
    public record PatternLocation(@Nullable ItemStack pattern, IAEStack<?> output, List<DimensionalCoord> machines,
        @Nullable ItemStack icon) {}

    public record Cycle(boolean netOutput, List<IAEStack<?>> items, List<PatternLocation> patterns) {}

    private final Function<IAEStack<?>, Collection<ICraftingPatternDetails>> craftingFor;
    private final Function<ICraftingPatternDetails, List<DimensionalCoord>> machines;
    private final Function<ICraftingPatternDetails, ItemStack> icons;
    private final List<IAEStack<?>> keys = new ObjectArrayList<>();
    private final Object2IntOpenHashMap<IAEStack<?>> index = new Object2IntOpenHashMap<>();
    // Each key has its producing patterns and the distinct input keys they require.
    private final List<List<ICraftingPatternDetails>> patterns = new ObjectArrayList<>();
    private final List<int[]> edges = new ObjectArrayList<>();

    private RecursivePatternFinder(Function<IAEStack<?>, Collection<ICraftingPatternDetails>> craftingFor,
        Function<ICraftingPatternDetails, List<DimensionalCoord>> machines,
        Function<ICraftingPatternDetails, ItemStack> icons) {
        this.craftingFor = craftingFor;
        this.machines = machines;
        this.icons = icons;
        this.index.defaultReturnValue(-1);
    }

    public static List<Cycle> find(CraftingGridCache crafting, IAEStack<?> request) {
        var patternsByOutput = crafting.getCraftingMultiPatterns();
        return find(request, stack -> patternsByOutput.getOrDefault(stack, ImmutableList.of()), pattern -> {
            var machines = new ObjectArrayList<DimensionalCoord>();
            for (ICraftingMedium medium : crafting.getMediums(pattern)) {
                var coord = locate(medium);
                if (coord != null && !machines.contains(coord)) {
                    machines.add(coord);
                }
            }
            return machines;
        }, pattern -> {
            for (ICraftingMedium medium : crafting.getMediums(pattern)) {
                var icon = medium.getCrafterIcon();
                if (icon != null) return icon;
            }
            return AEApi.instance()
                .definitions()
                .blocks()
                .iface()
                .maybeStack(1)
                .orNull();
        });
    }

    /**
     * @param craftingFor the patterns making a key
     * @param machines    where a pattern is
     * @param icons       the machine crafting a pattern, as a crafting tree shows it
     */
    public static List<Cycle> find(IAEStack<?> request,
        Function<IAEStack<?>, Collection<ICraftingPatternDetails>> craftingFor,
        Function<ICraftingPatternDetails, List<DimensionalCoord>> machines,
        Function<ICraftingPatternDetails, ItemStack> icons) {
        var finder = new RecursivePatternFinder(craftingFor, machines, icons);
        finder.explore(request);
        return finder.cycles();
    }

    private int indexOf(IAEStack<?> stack) {
        var key = normalized(stack);
        int known = this.index.getInt(key);
        if (known >= 0 || this.keys.size() == MAX_KEYS) return known;
        int id = this.keys.size();
        this.keys.add(key);
        this.index.put(key, id);
        return id;
    }

    private void explore(IAEStack<?> request) {
        // IDs are assigned in discovery order, so the key list doubles as the breadth-first queue.
        // At the limit we still visit known keys and keep edges between them.
        indexOf(request);
        var targets = new IntArrayList();
        var seen = new BitSet();
        for (int id = 0; id < this.keys.size(); id++) {
            var found = List.copyOf(this.craftingFor.apply(this.keys.get(id)));
            this.patterns.add(found);
            targets.clear();
            seen.clear();
            for (var pattern : found) {
                for (var input : pattern.getCondensedAEInputs()) {
                    if (input == null) continue;
                    int target = indexOf(input);
                    if (target < 0 || seen.get(target)) continue;
                    seen.set(target);
                    targets.add(target);
                }
            }
            this.edges.add(targets.toIntArray());
        }
    }

    private static boolean hasSelfLoop(int node, int[] targets) {
        for (int target : targets) {
            if (target == node) return true;
        }
        return false;
    }

    // Iterative Tarjan: every strongly connected group of keys with a pattern leading back into it
    private List<Cycle> cycles() {
        int count = this.keys.size();
        int[] order = new int[count];
        int[] low = new int[count];
        boolean[] onStack = new boolean[count];
        Arrays.fill(order, -1);
        var stack = new IntArrayList(count);
        int[] path = new int[count];
        int[] nextEdge = new int[count];
        var result = new ObjectArrayList<Cycle>();
        int counter = 0;
        for (int start = 0; start < count; start++) {
            if (order[start] >= 0) continue;
            int depth = 0;
            path[depth++] = start;
            order[start] = low[start] = counter++;
            stack.add(start);
            onStack[start] = true;
            while (depth > 0) {
                int node = path[depth - 1];
                var targets = this.edges.get(node);
                if (nextEdge[node] < targets.length) {
                    int next = targets[nextEdge[node]++];
                    if (order[next] < 0) {
                        order[next] = low[next] = counter++;
                        stack.add(next);
                        onStack[next] = true;
                        path[depth++] = next;
                    } else if (onStack[next]) {
                        low[node] = Math.min(low[node], order[next]);
                    }
                    continue;
                }
                depth--;
                if (depth > 0) {
                    int parent = path[depth - 1];
                    low[parent] = Math.min(low[parent], low[node]);
                }
                if (low[node] == order[node]) {
                    // A singleton without a self-loop cannot take part in a crafting cycle.
                    if (stack.topInt() == node && !hasSelfLoop(node, targets)) {
                        stack.popInt();
                        onStack[node] = false;
                        continue;
                    }
                    var members = new IntLinkedOpenHashSet();
                    int member;
                    do {
                        member = stack.popInt();
                        onStack[member] = false;
                        members.add(member);
                    } while (member != node);
                    var cycle = describe(members);
                    if (cycle != null) {
                        result.add(cycle);
                    }
                }
            }
        }
        // Cycles without net output first: they are what stops a calculation
        result.sort((a, b) -> Boolean.compare(a.netOutput(), b.netOutput()));
        return result;
    }

    private @Nullable Cycle describe(IntSet members) {
        var inCycle = new ObjectLinkedOpenHashSet<ICraftingPatternDetails>();
        boolean netOutput = false;
        for (IntIterator it = members.iterator(); it.hasNext();) {
            int member = it.nextInt();
            var made = this.patterns.get(member);
            for (var pattern : made) {
                long taken = 0;
                boolean closes = false;
                for (var input : pattern.getCondensedAEInputs()) {
                    if (input == null) continue;
                    int key = knownKey(input);
                    if (key >= 0 && members.contains(key)) {
                        closes = true;
                        taken += input.getStackSize();
                    }
                }
                if (!closes || !inCycle.add(pattern)) continue;
                long given = 0;
                for (var output : pattern.getCondensedAEOutputs()) {
                    if (output == null) continue;
                    int key = knownKey(output);
                    if (key >= 0 && members.contains(key)) {
                        given += output.getStackSize();
                    }
                }
                netOutput |= given > taken;
            }
        }
        if (inCycle.isEmpty()) {
            return null;
        }
        var items = new ObjectArrayList<IAEStack<?>>(members.size());
        for (IntIterator it = members.iterator(); it.hasNext();) {
            items.add(this.keys.get(it.nextInt()));
        }
        var located = new ObjectArrayList<PatternLocation>(inCycle.size());
        for (var pattern : inCycle) {
            var outputs = pattern.getCondensedAEOutputs();
            var output = outputs.length > 0 && outputs[0] != null ? outputs[0].copy() : null;
            if (output == null) continue;
            var encoded = pattern.getPattern();
            var icon = this.icons.apply(pattern);
            located.add(
                new PatternLocation(
                    encoded == null ? null : encoded.copy(),
                    output,
                    this.machines.apply(pattern),
                    icon == null ? null : icon.copy()));
        }
        return new Cycle(netOutput, items, located);
    }

    private int knownKey(IAEStack<?> stack) {
        return this.index.getInt(stack.getStackSize() == 1 ? stack : normalized(stack));
    }

    private static IAEStack<?> normalized(IAEStack<?> stack) {
        var key = stack.copy();
        key.setStackSize(1);
        return key;
    }

    private static @Nullable DimensionalCoord locate(Object medium) {
        IGridNode node = null;
        if (medium instanceof IActionHost host) {
            node = host.getActionableNode();
        }
        if (node == null && medium instanceof IGridHost host) {
            node = host.getGridNode(ForgeDirection.UNKNOWN);
        }
        if (node != null && node.getGridBlock() != null) {
            return node.getGridBlock()
                .getLocation();
        }
        if (medium instanceof TileEntity tile) {
            return new DimensionalCoord(tile);
        }
        return null;
    }
}
