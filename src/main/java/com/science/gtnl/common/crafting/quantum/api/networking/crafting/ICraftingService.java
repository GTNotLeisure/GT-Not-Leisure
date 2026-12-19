package com.science.gtnl.common.crafting.quantum.api.networking.crafting;

import java.util.Collection;
import java.util.Comparator;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.common.crafting.quantum.api.crafting.IPatternDetails;
import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.crafting.CraftingExecutionCache;
import com.science.gtnl.common.crafting.quantum.crafting.graph.CraftingGraph;

public interface ICraftingService {

    /** A request with local patterns or providers has no shared network revision. */
    long UNCACHED_REVISION = Long.MIN_VALUE;

    /** Supplies the execution platform's task order; an unspecified order preserves the replay's stable order. */
    public default Comparator<IPatternDetails> getCpuTaskComparator() {
        return (first, second) -> 0;
    }

    /** Random-access ObjectLists are reusable snapshots and must remain stable for the calculation. */
    public Collection<IPatternDetails> getCraftingFor(AEKey whatToCraft);

    /** Partial route changes require a known tie with the highest registered priority. */
    default boolean hasTopPriority(AEKey output, IPatternDetails candidate) {
        return false;
    }

    public @Nullable AEKey getFuzzyCraftable(AEKey whatToCraft, Predicate<AEKey> filter);

    public boolean canEmitFor(AEKey what);

    public default long getRecursiveIngredientReserveAmount() {
        return 1;
    }

    public @Nullable default CraftingExecutionCache getExecutionCache() {
        return null;
    }

    /** Only return a shared revision if it describes all producers and emitters visible to this request. */
    public default long getGraphCacheRevision() {
        return UNCACHED_REVISION;
    }

    public @Nullable default CraftingGraph takeCachedGraph(AEKey output) {
        return null;
    }

    public @Nullable default CraftingGraph peekCachedGraph(AEKey output) {
        return null;
    }

    public default void putCachedGraph(AEKey output, CraftingGraph graph) {}
}
