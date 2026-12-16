package com.science.gtnl.common.crafting.quantum.crafting.graph;

import com.science.gtnl.common.crafting.quantum.api.stacks.KeyCounter;

public final class LocalBoundaryChanged extends RuntimeException {

    private final CraftingGraphNode consumer;
    private final KeyCounter demands;

    public LocalBoundaryChanged(CraftingGraphNode consumer, KeyCounter demands) {
        super("Local crafting boundary changed for " + consumer.getWhat(), null, false, false);
        this.consumer = consumer;
        this.demands = demands;
    }

    public CraftingGraphNode consumer() {
        return consumer;
    }

    public KeyCounter demands() {
        return demands;
    }
}
