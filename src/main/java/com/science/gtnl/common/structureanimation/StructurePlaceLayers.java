package com.science.gtnl.common.structureanimation;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockLiquid;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraftforge.fluids.IFluidBlock;

// The server and every client must sort the same way, or clients uncover cells that are not placed yet.
public class StructurePlaceLayers {

    public static final byte SOLID = 0, FALLING = 1, FLUID = 2, LAYERS = 3;

    private StructurePlaceLayers() {}

    public static byte of(Item item) {
        return item instanceof ItemBlock itemBlock ? of(itemBlock.field_150939_a) : SOLID;
    }

    public static byte of(Block block) {
        if (block instanceof BlockLiquid || block instanceof IFluidBlock) return FLUID;
        return block instanceof BlockFalling ? FALLING : SOLID;
    }

    // Code 0 is no block, and code c is item c - 1 of the start packet.
    public static byte[] ofKinds(int[] items) {
        byte[] layers = new byte[items.length + 1];
        for (int i = 0; i < items.length; i++) layers[i + 1] = of(Item.getItemById(items[i]));
        return layers;
    }

    public static int[] byLayer(int[] order, byte[] layerOf) {
        int[] next = new int[LAYERS + 1];
        for (int index : order) next[layerOf[index] + 1]++;
        for (int layer = 0; layer < LAYERS; layer++) next[layer + 1] += next[layer];
        int[] sorted = new int[order.length];
        for (int index : order) sorted[next[layerOf[index]]++] = index;
        return sorted;
    }

    // Needs an order from byLayer, which has the fluids at its end.
    public static void fluidsUpwards(int[] order, byte[] layerOf, int[] ys) {
        int from = order.length;
        while (from > 0 && layerOf[order[from - 1]] == FLUID) from--;
        int[] fluids = Arrays.copyOfRange(order, from, order.length);
        long[] keys = new long[fluids.length];
        for (int i = 0; i < keys.length; i++) keys[i] = (long) ys[fluids[i]] << 32 | i;
        Arrays.sort(keys);
        for (int i = 0; i < keys.length; i++) order[from + i] = fluids[(int) keys[i]];
    }

    public static int[] identity(int count) {
        int[] order = new int[count];
        for (int i = 0; i < count; i++) order[i] = i;
        return order;
    }
}
