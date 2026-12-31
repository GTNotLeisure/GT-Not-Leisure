package com.science.gtnl.client.quantum;

import static com.science.gtnl.client.quantum.CraftingTreeRings.STACK_TYPE;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import net.minecraft.world.World;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.client.quantum.CraftingCycleIndex.Match;
import com.science.gtnl.client.quantum.CraftingTreeRings.Ring;
import com.science.gtnl.common.crafting.cycle.RecursivePatternFinder.Cycle;

import appeng.api.config.CraftingMode;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEStack;
import appeng.client.gui.widgets.GuiCraftingTree;
import appeng.crafting.v2.CraftingRequest;
import appeng.crafting.v2.resolvers.CraftableItemResolver.CraftFromPatternTask;
import appeng.util.item.AEItemStack;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * Makes a ring of a crafting cycle found in the patterns, for when the crafting tree has none to show: the lightweight
 * calculation makes no tree, and the standard one keeps what a pattern takes of its own output out of it. The ring is
 * made of the nodes a crafting tree would have for one round of the cycle, each craft done once.
 */
public class CraftingCycleRings {

    private static final int MAX_STEPS = 50_000;

    /**
     * @param matches the cycle pattern each craft of the ring uses
     * @param omitted the patterns of the cycle the ring does not go through
     */
    public record Built(Ring ring, Map<Object, Match> matches, int omitted) {}

    /**
     * @param start the item the ring should go through, if it can
     */
    public static @Nullable Built build(GuiCraftingTree tree, CraftingCycleIndex index, Cycle cycle,
        @Nullable IAEStack<?> start, World world) {
        return build(tree, index, cycle, start, match -> {
            var stack = match.location()
                .pattern();
            return stack != null && stack.getItem() instanceof ICraftingPatternItem item
                ? item.getPatternForItem(stack, world)
                : null;
        });
    }

    /**
     * @param decode the pattern a cycle pattern is encoded as
     */
    public static @Nullable Built build(GuiCraftingTree tree, CraftingCycleIndex index, Cycle cycle,
        @Nullable IAEStack<?> start, Function<Match, ICraftingPatternDetails> decode) {
        var patterns = new ObjectArrayList<ICraftingPatternDetails>();
        var located = new ObjectArrayList<Match>();
        for (var match : index.all(List.of(cycle))) {
            var details = decode.apply(match);
            if (details == null) continue;
            patterns.add(details);
            located.add(match);
        }
        if (patterns.isEmpty()) return null;
        var types = new Object2ObjectLinkedOpenCustomHashMap<IAEStack<?>, Vertex>(STACK_TYPE);
        for (var item : cycle.items()) {
            types.computeIfAbsent(item, Vertex::new);
        }
        if (start != null) types.getAndMoveToFirst(start);
        for (int p = 0; p < patterns.size(); p++) {
            indexPattern(types, patterns.get(p), p);
        }

        var search = new Search(types.size(), patterns.size());
        for (var first : types.values()) {
            var path = search.from(first);
            if (path != null) return assemble(tree, first.item, path, patterns, located);
        }
        return null;
    }

    private static class Vertex {

        private final IAEStack<?> item;
        private final List<Edge> edges = new ObjectArrayList<>();
        private boolean active;
        private int next;

        private Vertex(IAEStack<?> item) {
            this.item = item;
        }
    }

    private record Edge(int pattern, Vertex target, IAEStack<?> input) {}

    private static void indexPattern(Map<IAEStack<?>, Vertex> types, ICraftingPatternDetails pattern, int index) {
        var edges = new ObjectArrayList<Edge>();
        for (var input : pattern.getCondensedAEInputs()) {
            if (input == null) continue;
            var target = types.get(input);
            if (target != null) edges.add(new Edge(index, target, input));
        }
        if (edges.isEmpty()) return;
        for (var output : pattern.getCondensedAEOutputs()) {
            if (output == null) continue;
            var source = types.get(output);
            if (source == null) continue;
            var choices = source.edges;
            // Multiple outputs of the same type still give the pattern just one turn.
            if (choices.isEmpty() || choices.get(choices.size() - 1).pattern != index) choices.addAll(edges);
        }
    }

    // Depth-first search in pattern and input order. Each type and pattern occurs at most once on a path.
    private static class Search {

        private final boolean[] used;
        private final Edge[] path;

        private Search(int types, int patterns) {
            this.used = new boolean[patterns];
            this.path = new Edge[Math.min(types, patterns)];
        }

        private Edge[] from(Vertex start) {
            Edge[] best = null;
            int depth = 0;
            int steps = 0;
            start.active = true;
            while (true) {
                var node = depth == 0 ? start : path[depth - 1].target;
                if (node.next == node.edges.size()) {
                    node.active = false;
                    node.next = 0;
                    if (depth == 0) return best;
                    used[path[--depth].pattern] = false;
                    continue;
                }
                var edge = node.edges.get(node.next++);
                if (used[edge.pattern]) continue;
                if (edge.target == start) {
                    if (best == null || depth + 1 > best.length) {
                        path[depth] = edge;
                        if (depth + 1 == path.length) return path;
                        best = Arrays.copyOf(path, depth + 1);
                    }
                } else if (!edge.target.active && steps < MAX_STEPS) {
                    steps++;
                    edge.target.active = true;
                    used[edge.pattern] = true;
                    path[depth++] = edge;
                }
            }
        }
    }

    private static long made(ICraftingPatternDetails pattern, IAEStack<?> item) {
        for (var output : pattern.getCondensedAEOutputs()) {
            if (output != null && output.isSameType(item)) return output.getStackSize();
        }
        return 1;
    }

    private static CraftingRequest request(@Nullable CraftingRequest parent, IAEStack<?> stack) {
        return new CraftingRequest(
            parent,
            stack,
            CraftingRequest.SubstitutionMode.PRECISE,
            false,
            CraftingMode.STANDARD,
            x -> true);
    }

    private static Built assemble(GuiCraftingTree tree, IAEStack<?> start, Edge[] path,
        List<ICraftingPatternDetails> patterns, List<Match> located) {
        var first = patterns.get(path[0].pattern);
        var request = request(
            null,
            start.copy()
                .setStackSize(made(first, start)));
        var entry = CraftingTreeRings.newRequestNode(tree, null, request);
        var members = new ObjectArrayList<Object>();
        members.add(entry);
        var external = new ObjectArrayList<Object>();
        var matches = new Reference2ObjectOpenHashMap<Object, Match>();
        Object parent = entry;
        for (var edge : path) {
            var pattern = patterns.get(edge.pattern);
            var match = located.get(edge.pattern);
            var task = new CraftFromPatternTask(request, pattern, 0, false, false);
            CraftingTreeRings.setCraftsDone(task, 1);
            var icon = match.location()
                .icon();
            if (icon != null) task.craftingMachine = AEItemStack.create(icon);
            var resolver = new CraftingRequest.UsedResolverEntry(request, task, request.stack.copy());
            request.usedResolvers.add(resolver);
            var taskNode = CraftingTreeRings.newTaskNode(tree, parent, resolver);
            members.add(taskNode);
            matches.put(taskNode, match);
            var next = edge.input;
            Object nextNode = null;
            CraftingRequest nextRequest = null;
            for (var input : pattern.getCondensedAEInputs()) {
                if (input == null) continue;
                var inputRequest = request(request, input.copy());
                var node = CraftingTreeRings.newRequestNode(tree, taskNode, inputRequest);
                if (nextNode == null && input.isSameType(next)) {
                    nextNode = node;
                    nextRequest = inputRequest;
                } else {
                    external.add(node);
                }
            }
            members.add(nextNode);
            parent = nextNode;
            request = nextRequest;
        }
        var back = new ReferenceOpenHashSet<>();
        back.add(parent);
        return new Built(new Ring(entry, members, back, external), matches, patterns.size() - path.length);
    }
}
