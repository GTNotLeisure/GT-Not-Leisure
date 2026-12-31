package com.science.gtnl.utils.machine.bee;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.science.gtnl.utils.machine.bee.BeeBreedingHelper.BreedingStep;
import com.science.gtnl.utils.machine.bee.BeeBreedingHelper.MutationData;

import lombok.Getter;

public class BeeBreedingPlanner {

    private static final double MIN_CHANCE_FOR_COST = 0.01D;

    private static volatile MutationIndex index;

    private BeeBreedingPlanner() {}

    // The helper publishes a new immutable list whenever its catalog changes.
    private static MutationIndex mutations() {
        var source = BeeBreedingHelper.getAllMutations();
        MutationIndex current = index;
        if (current == null || current.source() != source) {
            current = MutationIndex.build(source);
            index = current;
        }
        return current;
    }

    private record MutationIndex(List<MutationData> source, Map<String, List<MutationData>> byParent,
        Map<String, List<MutationData>> byResult) {

        private static MutationIndex build(List<MutationData> source) {
            Map<String, List<MutationData>> byParent = new HashMap<>();
            Map<String, List<MutationData>> byResult = new HashMap<>();
            for (var mutation : source) {
                byParent.computeIfAbsent(mutation.parent1, ignored -> new ArrayList<>())
                    .add(mutation);
                if (!mutation.parent1.equals(mutation.parent2))
                    byParent.computeIfAbsent(mutation.parent2, ignored -> new ArrayList<>())
                        .add(mutation);
                if (!mutation.parent1.isEmpty() && !mutation.parent2.isEmpty()
                    && !mutation.parent1.equals(mutation.result)
                    && !mutation.parent2.equals(mutation.result)) {
                    byResult.computeIfAbsent(mutation.result, ignored -> new ArrayList<>())
                        .add(mutation);
                }
            }
            var order = Comparator.comparing((MutationData mutation) -> mutation.parent1)
                .thenComparing(mutation -> mutation.parent2)
                .thenComparingDouble(mutation -> -mutation.chance);
            for (var alternatives : byResult.values()) alternatives.sort(order);
            return new MutationIndex(source, byParent, byResult);
        }
    }

    public static List<String> findReachableSpecies(Set<String> unlockedSpecies) {
        if (unlockedSpecies == null || unlockedSpecies.isEmpty()) return Collections.emptyList();
        var dependents = mutations().byParent();
        Set<String> reachable = new HashSet<>(unlockedSpecies);
        ArrayDeque<String> ready = new ArrayDeque<>(unlockedSpecies);
        List<String> result = new ArrayList<>();
        while (!ready.isEmpty()) {
            String parent = ready.removeFirst();
            for (var mutation : dependents.getOrDefault(parent, List.of())) {
                if (reachable.contains(mutation.parent1) && reachable.contains(mutation.parent2)
                    && reachable.add(mutation.result)) {
                    ready.addLast(mutation.result);
                    result.add(mutation.result);
                }
            }
        }
        Collections.sort(result);
        return result;
    }

    public static Plan plan(String targetUID, Set<String> unlockedSpecies) {
        if (targetUID == null || targetUID.isEmpty()) return Plan.empty("");

        Set<String> unlocked = unlockedSpecies == null ? Collections.emptySet() : new HashSet<>(unlockedSpecies);
        if (!unlocked.isEmpty()) unlocked.remove(targetUID);
        Candidate candidate = resolve(targetUID, unlocked, new HashSet<>(), new HashMap<>(), mutations().byResult());
        if (candidate == null) {
            return new Plan(
                targetUID,
                Collections.emptyList(),
                Collections.singleton(targetUID),
                Double.POSITIVE_INFINITY);
        }
        return new Plan(
            targetUID,
            new ArrayList<>(candidate.stepsByResult.values()),
            candidate.missingSpecies,
            candidate.expectedAttempts());
    }

    private static Candidate resolve(String species, Set<String> unlocked, Set<String> visiting,
        Map<String, Candidate> memo, Map<String, List<MutationData>> byResult) {
        if (unlocked.contains(species)) return Candidate.EMPTY;

        Candidate cached = memo.get(species);
        if (cached != null && Collections.disjoint(cached.stepsByResult.keySet(), visiting)) return cached;
        if (!visiting.add(species)) return null;

        List<MutationData> mutations = byResult.getOrDefault(species, List.of());
        Candidate best = null;
        for (MutationData mutation : mutations) {
            Candidate parent1 = resolve(mutation.parent1, unlocked, visiting, memo, byResult);
            Candidate parent2 = mutation.parent1.equals(mutation.parent2) ? parent1
                : resolve(mutation.parent2, unlocked, visiting, memo, byResult);
            if (parent1 == null || parent2 == null) continue;

            Candidate candidate = Candidate.combine(
                parent1,
                parent2,
                new BreedingStep(mutation.parent1, mutation.parent2, species, mutation.chance, mutation.foundations));
            if (best == null || compare(candidate, best) < 0) {
                best = candidate;
            }
        }

        visiting.remove(species);
        if (best == null) {
            best = Candidate.missing(species);
        }
        if (best.missingSpecies.isEmpty() || mutations.isEmpty()) memo.put(species, best);
        return best;
    }

    private static int compare(Candidate left, Candidate right) {
        int missing = Integer.compare(left.missingSpecies.size(), right.missingSpecies.size());
        if (missing != 0) return missing;

        int attempts = Double.compare(left.expectedAttempts(), right.expectedAttempts());
        if (attempts != 0) return attempts;

        int stepCount = Integer.compare(left.stepsByResult.size(), right.stepsByResult.size());
        if (stepCount != 0) return stepCount;
        return left.signature()
            .compareTo(right.signature());
    }

    private static class Candidate {

        private static final Candidate EMPTY = new Candidate(new LinkedHashMap<>(), new LinkedHashSet<>());

        private final LinkedHashMap<String, BreedingStep> stepsByResult;
        private final LinkedHashSet<String> missingSpecies;
        private final double expectedAttempts;

        private Candidate(LinkedHashMap<String, BreedingStep> stepsByResult, LinkedHashSet<String> missingSpecies) {
            this.stepsByResult = stepsByResult;
            this.missingSpecies = missingSpecies;
            double attempts = 0.0D;
            for (BreedingStep step : stepsByResult.values()) {
                attempts += 100.0D / Math.max(MIN_CHANCE_FOR_COST, step.chance);
            }
            expectedAttempts = attempts;
        }

        private static Candidate missing(String species) {
            LinkedHashSet<String> missing = new LinkedHashSet<>();
            missing.add(species);
            return new Candidate(new LinkedHashMap<>(), missing);
        }

        private static Candidate combine(Candidate parent1, Candidate parent2, BreedingStep resultStep) {
            LinkedHashMap<String, BreedingStep> steps = new LinkedHashMap<>();
            steps.putAll(parent1.stepsByResult);
            if (parent1 != parent2) steps.putAll(parent2.stepsByResult);
            steps.put(resultStep.result, resultStep);

            LinkedHashSet<String> missing = new LinkedHashSet<>(parent1.missingSpecies);
            if (parent1 != parent2) missing.addAll(parent2.missingSpecies);
            return new Candidate(steps, missing);
        }

        private double expectedAttempts() {
            return expectedAttempts;
        }

        private String signature() {
            StringBuilder signature = new StringBuilder();
            for (BreedingStep step : stepsByResult.values()) {
                signature.append(step.parent1)
                    .append('+')
                    .append(step.parent2)
                    .append('>')
                    .append(step.result)
                    .append(';');
            }
            return signature.toString();
        }
    }

    public static class Plan {

        @Getter
        private final String targetUID;
        @Getter
        private final List<BreedingStep> steps;
        @Getter
        private final Set<String> missingSpecies;
        @Getter
        private final double expectedAttempts;

        private Plan(String targetUID, List<BreedingStep> steps, Set<String> missingSpecies, double expectedAttempts) {
            this.targetUID = targetUID;
            this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
            this.missingSpecies = Collections.unmodifiableSet(new LinkedHashSet<>(missingSpecies));
            this.expectedAttempts = expectedAttempts;
        }

        public static Plan empty(String targetUID) {
            return new Plan(targetUID, Collections.emptyList(), Collections.emptySet(), 0.0D);
        }

        public String getFirstMissingSpecies() {
            return missingSpecies.isEmpty() ? ""
                : missingSpecies.iterator()
                    .next();
        }

        public List<BreedingStep> getReadySteps(Set<String> unlockedSpecies, int limit) {
            if (limit <= 0) return Collections.emptyList();
            List<BreedingStep> ready = new ArrayList<>();
            for (BreedingStep step : steps) {
                if (unlockedSpecies.contains(step.result) && !step.result.equals(targetUID)) continue;
                if (unlockedSpecies.contains(step.parent1) && unlockedSpecies.contains(step.parent2)) {
                    ready.add(step);
                    if (ready.size() >= limit) break;
                }
            }
            return ready;
        }
    }
}
