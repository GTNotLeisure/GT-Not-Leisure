package com.science.gtnl.common.crafting.quantum.crafting.graph;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.common.crafting.quantum.api.stacks.AEKey;
import com.science.gtnl.common.crafting.quantum.api.stacks.KeyAmounts;

public class CraftingGraphEdge {

    private final AEKey inputKey;
    private final long amountPerCraft;
    private final @Nullable CraftingGraphNode producer;
    private long nativeAmountPerCraft;
    private long returnedPerCraft;
    private long extractionUnit = 1;
    private int ordinal = -1;
    private boolean cycleCut;
    private long seedDemand;
    private long seedRequired;
    private long seedAllocated;
    private long seedMissing;
    private long reserveDemand;

    public CraftingGraphEdge(AEKey inputKey, long amountPerCraft, @Nullable CraftingGraphNode producer) {
        this.inputKey = inputKey;
        this.amountPerCraft = amountPerCraft;
        this.nativeAmountPerCraft = amountPerCraft;
        this.producer = producer;
    }

    public AEKey inputKey() {
        return inputKey;
    }

    public long amountPerCraft() {
        return amountPerCraft;
    }

    void configureNativeFlow(long amount, long returned, long unit) {
        this.nativeAmountPerCraft = amount;
        this.returnedPerCraft = Math.min(returned, amount);
        this.extractionUnit = unit;
    }

    long netInputPerCraft() {
        return nativeAmountPerCraft - returnedPerCraft;
    }

    long reusedForCrafts(long crafts) {
        if (crafts <= 1 || returnedPerCraft == 0) return 0;
        long reusable = KeyAmounts.multiply(inputKey, returnedPerCraft, crafts - 1);
        return reusable - reusable % extractionUnit;
    }

    long requiredForCrafts(long crafts) {
        if (crafts <= 0) return 0;
        long needed = KeyAmounts.add(
            inputKey,
            nativeAmountPerCraft,
            KeyAmounts.multiply(inputKey, nativeAmountPerCraft - returnedPerCraft, crafts - 1));
        long remainder = needed % extractionUnit;
        return remainder == 0 ? needed : KeyAmounts.add(inputKey, needed, extractionUnit - remainder);
    }

    public @Nullable CraftingGraphNode producer() {
        return producer;
    }

    int ordinal() {
        return ordinal;
    }

    void assignOrdinal(int ordinal) {
        this.ordinal = ordinal;
    }

    public boolean cycleCut() {
        return cycleCut;
    }

    public long seedDemand() {
        return seedDemand;
    }

    public void markCycleCut(long seedDemand) {
        this.cycleCut = true;
        this.seedDemand = seedDemand;
        this.seedRequired = seedDemand;
    }

    public long seedRequired() {
        return seedRequired;
    }

    public long seedAllocated() {
        return seedAllocated;
    }

    public long seedMissing() {
        return seedMissing;
    }

    public long reserveDemand() {
        return reserveDemand;
    }

    public void recordSeedResult(long allocated, long missing) {
        this.seedAllocated = allocated;
        this.seedMissing = missing;
    }

    public void setReserveDemand(long reserveDemand) {
        this.reserveDemand = reserveDemand;
    }

    public void resetPlanning() {
        this.cycleCut = false;
        this.seedDemand = 0;
        this.seedRequired = 0;
        this.seedAllocated = 0;
        this.seedMissing = 0;
        this.reserveDemand = 0;
    }
}
