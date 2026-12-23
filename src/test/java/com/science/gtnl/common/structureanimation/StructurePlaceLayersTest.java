package com.science.gtnl.common.structureanimation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

public class StructurePlaceLayersTest {

    private static final byte S = StructurePlaceLayers.SOLID, F = StructurePlaceLayers.FALLING,
        W = StructurePlaceLayers.FLUID;

    @Test
    void layerOrder() {
        byte[] layers = { W, S, F, S, W, F };
        int[] order = StructurePlaceLayers.byLayer(new int[] { 5, 4, 3, 2, 1, 0 }, layers);
        assertArrayEquals(new int[] { 3, 1, 5, 2, 4, 0 }, order, "solid, falling, fluid, each in the given order");
    }

    @Test
    void fluidsUpwards() {
        byte[] layers = { S, W, W, W };
        int[] order = { 0, 1, 2, 3 };
        StructurePlaceLayers.fluidsUpwards(order, layers, new int[] { 9, 7, 5, 7 });
        assertArrayEquals(new int[] { 0, 2, 1, 3 }, order, "fluids fill from the bottom");
    }
}
