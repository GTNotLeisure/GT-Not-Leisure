package com.science.gtnl.common.wireless;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import it.unimi.dsi.fastutil.objects.ObjectArrayFIFOQueue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public class PhysicalClusterTracker<N, F> {

    public interface Topology<N> {

        boolean isLive(N node);

        Iterable<N> neighbours(N node);

        boolean blocksWireless(N node);
    }

    public record Cluster<N, F> (Set<N> nodes, Set<F> frequencies, boolean blocked, boolean limited) {

        public boolean conflicted() {
            return frequencies.size() > 1;
        }
    }

    public record Change<N, F> (List<Cluster<N, F>> removed, List<Cluster<N, F>> added) {}

    public static class ScanLimitException extends IllegalStateException {

        public ScanLimitException() {
            super("Physical cluster scan limit exceeded; this cluster's entrances paused without deleting bindings.");
        }
    }

    private final int maxNodes;
    private Map<N, Set<F>> claims = new Reference2ObjectOpenHashMap<>();
    private Map<N, Cluster<N, F>> byNode = new Reference2ObjectOpenHashMap<>();
    private List<Cluster<N, F>> clusters = List.of();

    public PhysicalClusterTracker(int maxNodes) {
        this.maxNodes = maxNodes;
    }

    public List<Cluster<N, F>> clusters() {
        return clusters;
    }

    public Set<N> nodes() {
        return Collections.unmodifiableSet(byNode.keySet());
    }

    public Cluster<N, F> clusterOf(N node) {
        return byNode.get(node);
    }

    public Set<F> claimsOf(N node) {
        return claims.getOrDefault(node, Set.of());
    }

    public void refresh(Topology<N> topology, Collection<N> extraSeeds, Function<N, Set<F>> savedClaims,
        UnaryOperator<F> frequencyIdentity) {
        Map<N, Scan> owners = new Reference2ObjectOpenHashMap<>(Math.max(claims.size(), extraSeeds.size()));
        for (N seed : claims.keySet()) scan(topology, owners, seed, node -> {});
        for (N seed : extraSeeds) scan(topology, owners, seed, node -> {});
        rebuildClaims(components(topology, owners), savedClaims, frequencyIdentity, owners.size());
    }

    public boolean unchanged(Topology<N> topology, Cluster<N, F> cluster, UnaryOperator<F> frequencyIdentity) {
        if (cluster.limited()) return false;
        Map<N, Scan> found = new Reference2ObjectOpenHashMap<>(
            cluster.nodes()
                .size());
        scan(
            topology,
            found,
            cluster.nodes()
                .iterator()
                .next(),
            node -> {});
        if (!found.keySet()
            .equals(cluster.nodes())) return false;
        Set<F> labels = new ObjectOpenHashSet<>();
        boolean blocked = false;
        for (N node : cluster.nodes()) {
            labels.addAll(claimsOf(node));
            blocked |= topology.blocksWireless(node);
        }
        return blocked == cluster.blocked()
            && canonicalFrequencies(labels, frequencyIdentity).equals(cluster.frequencies());
    }

    public Change<N, F> refreshAround(Topology<N> topology, Collection<N> seeds, Function<N, Set<F>> savedClaims,
        UnaryOperator<F> frequencyIdentity) {
        Map<N, Scan> owners = new Reference2ObjectOpenHashMap<>();
        Set<Cluster<N, F>> affected = identitySet();
        ObjectArrayFIFOQueue<N> worklist = new ObjectArrayFIFOQueue<>();
        Consumer<N> touch = node -> {
            Cluster<N, F> previous = byNode.get(node);
            if (previous != null && affected.add(previous)) for (N member : previous.nodes()) worklist.enqueue(member);
        };
        for (N seed : seeds) worklist.enqueue(seed);
        while (!worklist.isEmpty()) {
            N node = worklist.dequeue();
            if (owners.containsKey(node)) continue;
            touch.accept(node);
            scan(topology, owners, node, touch);
        }
        return replace(affected, components(topology, owners), savedClaims, frequencyIdentity);
    }

    public Change<N, F> commitClaims(Cluster<N, F> cluster, UnaryOperator<F> frequencyIdentity) {
        Set<Cluster<N, F>> affected = identitySet();
        affected.add(cluster);
        // Public callers may supply a cluster backed by a mutable set.
        var snapshot = new Cluster<>(
            Collections.unmodifiableSet(new ReferenceOpenHashSet<>(cluster.nodes())),
            cluster.frequencies(),
            cluster.blocked(),
            cluster.limited());
        return replace(affected, List.of(snapshot), node -> Set.of(), frequencyIdentity);
    }

    private void scan(Topology<N> topology, Map<N, Scan> owners, N seed, Consumer<N> owned) {
        if (owners.containsKey(seed) || !topology.isLive(seed)) return;
        Scan scan = new Scan();
        int discovered = 1;
        ObjectArrayFIFOQueue<N> pending = new ObjectArrayFIFOQueue<>();
        pending.enqueue(seed);
        owners.put(seed, scan);
        owned.accept(seed);
        while (!pending.isEmpty() && !scan.root().limited) {
            N node = pending.dequeue();
            for (N neighbour : topology.neighbours(node)) {
                Scan owner = owners.get(neighbour);
                if (owner == scan) continue;
                if (owner == null) {
                    if (!topology.isLive(neighbour)) continue;
                    owners.put(neighbour, scan);
                    owned.accept(neighbour);
                    pending.enqueue(neighbour);
                    if (++discovered > maxNodes) scan.root().limited = true;
                } else if (owner.root() != scan.root()) {
                    // A complete component cannot meet a different scan in an undirected physical graph.
                    Scan root = scan.root();
                    root.parent = owner.root();
                    root.parent.limited = true;
                }
                if (scan.root().limited) break;
            }
        }
    }

    private List<Cluster<N, F>> components(Topology<N> topology, Map<N, Scan> owners) {
        Map<Scan, Set<N>> components = new Reference2ObjectOpenHashMap<>();
        owners.forEach(
            (node, owner) -> components.computeIfAbsent(owner.root(), ignored -> identitySet())
                .add(node));
        List<Cluster<N, F>> scanned = new ObjectArrayList<>();
        components.forEach(
            (scan, members) -> scanned.add(
                new Cluster<>(
                    Collections.unmodifiableSet(members),
                    Set.of(),
                    members.stream()
                        .anyMatch(topology::blocksWireless),
                    scan.limited)));
        return scanned;
    }

    private void rebuildClaims(List<Cluster<N, F>> scanned, Function<N, Set<F>> savedClaims,
        UnaryOperator<F> frequencyIdentity, int nodeCount) {
        List<Cluster<N, F>> nextClusters = new ObjectArrayList<>(scanned.size());
        Map<N, Set<F>> nextClaims = new Reference2ObjectOpenHashMap<>(nodeCount);
        Map<N, Cluster<N, F>> nextByNode = new Reference2ObjectOpenHashMap<>(nodeCount);
        for (var component : scanned) {
            Cluster<N, F> cluster = rebuild(component, savedClaims, frequencyIdentity, nextClaims);
            nextClusters.add(cluster);
            for (N node : cluster.nodes()) nextByNode.put(node, cluster);
        }
        claims = nextClaims;
        byNode = nextByNode;
        clusters = List.copyOf(nextClusters);
    }

    private Change<N, F> replace(Set<Cluster<N, F>> affected, List<Cluster<N, F>> components,
        Function<N, Set<F>> savedClaims, UnaryOperator<F> frequencyIdentity) {
        if (affected.isEmpty() && components.isEmpty()) return new Change<>(List.of(), List.of());
        int nodeCount = 0;
        for (var component : components) nodeCount += component.nodes()
            .size();
        Map<N, Set<F>> nextClaims = new Reference2ObjectOpenHashMap<>(nodeCount);
        List<Cluster<N, F>> added = new ObjectArrayList<>(components.size());
        for (var component : components) added.add(rebuild(component, savedClaims, frequencyIdentity, nextClaims));
        for (var cluster : affected) {
            for (N node : cluster.nodes()) {
                byNode.remove(node);
                claims.remove(node);
            }
        }
        claims.putAll(nextClaims);
        for (var cluster : added) {
            for (N node : cluster.nodes()) byNode.put(node, cluster);
        }
        List<Cluster<N, F>> nextClusters = new ObjectArrayList<>(clusters.size() + added.size());
        for (var cluster : clusters) {
            if (!affected.contains(cluster)) nextClusters.add(cluster);
        }
        nextClusters.addAll(added);
        clusters = List.copyOf(nextClusters);
        return new Change<>(List.copyOf(affected), List.copyOf(added));
    }

    private Cluster<N, F> rebuild(Cluster<N, F> component, Function<N, Set<F>> savedClaims,
        UnaryOperator<F> frequencyIdentity, Map<N, Set<F>> nextClaims) {
        Set<N> members = component.nodes();
        Set<F> frequencies = new ObjectOpenHashSet<>();
        for (N node : members) {
            Set<F> labels = claims.get(node);
            if (labels == null) labels = savedClaims.apply(node);
            if (labels.isEmpty()) continue;
            nextClaims.put(node, labels);
            frequencies.addAll(labels);
        }

        Set<F> identities = canonicalFrequencies(frequencies, frequencyIdentity);
        if (!component.blocked() && !component.limited() && identities.size() == 1) {
            // Keep individual aliases on existing nodes. Only uncontested clusters can extend a claim.
            if (frequencies.size() == 1) {
                Set<F> shared = Set.copyOf(frequencies);
                for (N node : members) nextClaims.put(node, shared);
            } else {
                for (N node : members) nextClaims.putIfAbsent(node, identities);
            }
        }
        return new Cluster<>(members, identities, component.blocked(), component.limited());
    }

    private static <F> Set<F> canonicalFrequencies(Set<F> frequencies, UnaryOperator<F> identity) {
        if (frequencies.isEmpty()) return Set.of();
        if (frequencies.size() == 1) return Set.of(
            identity.apply(
                frequencies.iterator()
                    .next()));
        Set<F> result = new ObjectOpenHashSet<>(frequencies.size());
        for (F frequency : frequencies) result.add(identity.apply(frequency));
        return Set.copyOf(result);
    }

    private static class Scan {

        private Scan parent = this;
        private boolean limited;

        private Scan root() {
            Scan root = this;
            while (root.parent != root) root = root.parent;
            Scan current = this;
            while (current.parent != current) {
                Scan next = current.parent;
                current.parent = root;
                current = next;
            }
            return root;
        }
    }

    public void link(Cluster<N, F> cluster, F frequency, UnaryOperator<F> frequencyIdentity) {
        if (cluster.limited() || cluster.blocked()
            || cluster.conflicted()
            || !cluster.frequencies()
                .isEmpty()
                && !cluster.frequencies()
                    .contains(frequencyIdentity.apply(frequency))) {
            throw WirelessFailures
                .argument("other_frequency", "This physical cluster is blocked or belongs to another frequency.");
        }
        Set<F> sharedClaim = Set.of(frequency);
        for (N node : cluster.nodes()) claims.put(node, sharedClaim);
    }

    public void unlink(Cluster<N, F> cluster, F frequency, UnaryOperator<F> frequencyIdentity) {
        F identity = frequencyIdentity.apply(frequency);
        for (N node : cluster.nodes()) {
            Set<F> previous = claims.get(node);
            if (previous == null) continue;
            if (previous.size() == 1) {
                if (frequencyIdentity.apply(
                    previous.iterator()
                        .next())
                    .equals(identity)) claims.remove(node);
                continue;
            }
            Set<F> remaining = new ObjectOpenHashSet<>(previous);
            remaining.removeIf(
                label -> frequencyIdentity.apply(label)
                    .equals(identity));
            if (remaining.isEmpty()) claims.remove(node);
            else claims.put(node, Set.copyOf(remaining));
        }
    }

    public boolean forget(Predicate<N> removed) {
        return claims.keySet()
            .removeIf(removed);
    }

    public void clear() {
        claims.clear();
        byNode.clear();
        clusters = List.of();
    }

    private static <N> Set<N> identitySet() {
        return new ReferenceOpenHashSet<>();
    }
}
