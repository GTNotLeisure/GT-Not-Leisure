package com.science.gtnl.common.wireless;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import it.unimi.dsi.fastutil.objects.ObjectArrayFIFOQueue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public class EntranceCandidates {

    private static final int NEED_RADIUS = 2;
    private static final int CAPTURE_RADIUS = 6;

    public static class Batch<N> {

        private final Set<N> members;
        private final Function<N, Iterable<N>> neighbours;
        private final Reference2IntOpenHashMap<N> distanceFromEntrance = new Reference2IntOpenHashMap<>();
        private final Reference2IntOpenHashMap<N> local = new Reference2IntOpenHashMap<>();
        private final Set<N> missingSet = new ReferenceOpenHashSet<>();
        private final Reference2IntOpenHashMap<N> seen = new Reference2IntOpenHashMap<>();
        private final ObjectArrayFIFOQueue<N> queue = new ObjectArrayFIFOQueue<>();

        public Batch(Set<N> members, Collection<N> occupied, Function<N, Iterable<N>> neighbours) {
            this.members = members;
            this.neighbours = neighbours;
            distances(occupied, Integer.MAX_VALUE, distanceFromEntrance);
        }

        public N select(Collection<N> missing, Predicate<N> eligible, ToIntFunction<N> rank, ToIntFunction<N> capacity,
            Comparator<N> order) {
            // The caller may reuse the same collection after changing its contents.
            missingSet.clear();
            N first = null;
            int farthest = -1;
            for (N need : missing) {
                missingSet.add(need);
                int distance = distanceFromEntrance.getOrDefault(need, Integer.MAX_VALUE);
                if (distance > farthest || distance == farthest && order.compare(need, first) < 0) {
                    first = need;
                    farthest = distance;
                }
            }
            if (first == null) return null;
            N best = selectNear(first, eligible, rank, capacity, order);
            if (best != null || missingSet.size() == 1) return best;

            // Most batches succeed on the first need. Sort only when that neighbourhood is exhausted.
            List<N> needs = new ObjectArrayList<>(missing);
            needs.sort(
                Comparator.<N>comparingInt(node -> distanceFromEntrance.getOrDefault(node, Integer.MAX_VALUE))
                    .reversed()
                    .thenComparing(order));
            for (N need : needs) {
                if (need == first) continue;
                best = selectNear(need, eligible, rank, capacity, order);
                if (best != null) return best;
            }
            return null;
        }

        private N selectNear(N need, Predicate<N> eligible, ToIntFunction<N> rank, ToIntFunction<N> capacity,
            Comparator<N> order) {
            distances(List.of(need), NEED_RADIUS, local);
            N best = null;
            int bestCount = -1;
            int bestRank = 0;
            int bestDistance = 0;
            for (N candidate : local.keySet()) {
                if (!eligible.test(candidate)) continue;
                int limit = capacity.applyAsInt(candidate);
                if (limit <= 0 || limit < bestCount) continue;
                int count = captured(candidate, limit);
                if (count < bestCount) continue;
                int candidateRank = rank.applyAsInt(candidate);
                int distance = local.getInt(candidate);
                if (count == bestCount) {
                    if (candidateRank > bestRank) continue;
                    if (candidateRank == bestRank
                        && (distance > bestDistance || distance == bestDistance && order.compare(candidate, best) >= 0))
                        continue;
                }
                best = candidate;
                bestCount = count;
                bestRank = candidateRank;
                bestDistance = distance;
            }
            return best;
        }

        private int captured(N candidate, int limit) {
            seen.clear();
            queue.clear();
            seen.put(candidate, 0);
            queue.enqueue(candidate);
            int count = 0;
            while (!queue.isEmpty()) {
                N node = queue.dequeue();
                int distance = seen.getInt(node);
                if (distance >= distanceFromEntrance.getOrDefault(node, Integer.MAX_VALUE)) continue;
                if (missingSet.contains(node) && ++count >= limit) return count;
                if (distance >= CAPTURE_RADIUS) continue;
                for (N other : neighbours.apply(node)) {
                    if (members.contains(other) && !seen.containsKey(other)) {
                        seen.put(other, distance + 1);
                        queue.enqueue(other);
                    }
                }
            }
            return count;
        }

        public void occupy(N entrance) {
            if (!members.contains(entrance) || distanceFromEntrance.getOrDefault(entrance, Integer.MAX_VALUE) == 0)
                return;
            distanceFromEntrance.put(entrance, 0);
            queue.clear();
            queue.enqueue(entrance);
            while (!queue.isEmpty()) {
                N node = queue.dequeue();
                int next = distanceFromEntrance.getInt(node) + 1;
                for (N other : neighbours.apply(node)) {
                    if (!members.contains(other) || distanceFromEntrance.getOrDefault(other, Integer.MAX_VALUE) <= next)
                        continue;
                    distanceFromEntrance.put(other, next);
                    queue.enqueue(other);
                }
            }
        }

        private void distances(Collection<N> seeds, int maxDistance, Reference2IntOpenHashMap<N> result) {
            result.clear();
            queue.clear();
            for (N seed : seeds) {
                if (members.contains(seed) && !result.containsKey(seed)) {
                    result.put(seed, 0);
                    queue.enqueue(seed);
                }
            }
            while (!queue.isEmpty()) {
                N node = queue.dequeue();
                int distance = result.getInt(node);
                if (distance >= maxDistance) continue;
                for (N other : neighbours.apply(node)) {
                    if (members.contains(other) && !result.containsKey(other)) {
                        result.put(other, distance + 1);
                        queue.enqueue(other);
                    }
                }
            }
        }
    }
}
