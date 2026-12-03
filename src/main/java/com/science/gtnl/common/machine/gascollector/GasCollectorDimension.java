package com.science.gtnl.common.machine.gascollector;

import java.util.Objects;
import java.util.function.IntSupplier;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import gregtech.api.util.GTUtility;
import gtneioreplugin.plugin.block.ModBlocks;
import toxiceverglades.dimension.DimensionEverglades;

public enum GasCollectorDimension {

    OVERWORLD(() -> 0, 1, null),
    END(() -> 1, 3, "ED"),
    NETHER(() -> -1, 5, "Ne"),
    EVERGLADES(() -> DimensionEverglades.DIMID, 8, "Eg");

    private static final GasCollectorDimension[] DIMENSIONS = values();

    private final IntSupplier dimensionId;
    private final int defaultCircuit;
    private final String displayBlockId;
    private ItemStack dimensionMarker;

    private GasCollectorDimension(IntSupplier dimensionId, int defaultCircuit, String displayBlockId) {
        this.dimensionId = dimensionId;
        this.defaultCircuit = defaultCircuit;
        this.displayBlockId = displayBlockId;
    }

    @Nullable
    public static GasCollectorDimension fromDimensionId(int dimensionId) {
        for (GasCollectorDimension dimension : DIMENSIONS) {
            if (dimension.dimensionId.getAsInt() == dimensionId) return dimension;
        }
        return null;
    }

    public int getDefaultCircuit() {
        return defaultCircuit;
    }

    @Nullable
    public ItemStack getDimensionMarker(int amount) {
        if (displayBlockId == null) return null;
        if (dimensionMarker == null) {
            // Dimension display blocks are registered after machine classes can be loaded.
            Block block = Objects.requireNonNull(ModBlocks.getBlock(displayBlockId), displayBlockId);
            dimensionMarker = new ItemStack(block, 1);
        }
        return GTUtility.copyAmountUnsafe(amount, dimensionMarker);
    }
}
