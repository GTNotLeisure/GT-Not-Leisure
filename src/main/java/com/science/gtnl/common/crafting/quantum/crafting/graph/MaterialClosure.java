package com.science.gtnl.common.crafting.quantum.crafting.graph;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingCalculation;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectSets;

public class MaterialClosure {

    private final AEKey output;
    private final ObjectSet<AEKey> keys;
    private final ObjectSet<AEKey> fuzzyKeys;
    private final Map<AEKey, List<IPatternDetails>> substitutingPatterns;

    MaterialClosure(AEKey output, Collection<AEKey> keys, Collection<AEKey> fuzzyKeys,
        Map<AEKey, List<IPatternDetails>> substitutingPatterns) {
        this.output = output;
        this.keys = ObjectSets.unmodifiable(new ObjectOpenHashSet<>(keys));
        this.fuzzyKeys = ObjectSets.unmodifiable(new ObjectOpenHashSet<>(fuzzyKeys));
        this.substitutingPatterns = Map.copyOf(substitutingPatterns);
    }

    // QuantumPattern.Shape reuses an instance only while its ordered input variants are unchanged.
    public boolean matchesVariants(CraftingCalculation calculation) {
        if (this.substitutingPatterns.isEmpty()) return true;
        for (var entry : this.substitutingPatterns.entrySet()) {
            var current = calculation.getCraftingFor(entry.getKey());
            var previous = entry.getValue();
            if (current.size() != previous.size()) return false;
            for (int i = 0; i < previous.size(); i++) {
                if (current.get(i) != previous.get(i)) return false;
            }
        }
        return true;
    }

    public AEKey output() {
        return this.output;
    }

    public ObjectSet<AEKey> keys() {
        return this.keys;
    }

    public Set<AEKey> fuzzyKeysOf(Collection<AEKey> wanted) {
        if (this.fuzzyKeys.isEmpty()) return Set.of();
        var result = new ObjectOpenHashSet<AEKey>();
        for (var key : wanted) {
            if (this.fuzzyKeys.contains(key)) result.add(key);
        }
        return ObjectSets.unmodifiable(result);
    }
}
