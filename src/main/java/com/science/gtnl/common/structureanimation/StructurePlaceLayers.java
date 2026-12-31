package com.science.gtnl.common.structureanimation;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockLiquid;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraftforge.fluids.IFluidBlock;

// The server and every client must sort the same way, or clients uncover cells that are not placed yet.
public class StructurePlaceLayers {

    public static final byte SOLID = 0, FALLING = 1, FLUID = 2, RISING = 3, LAYERS = 4;

    private StructurePlaceLayers() {}

    public static byte of(Item item) {
        return item instanceof ItemBlock itemBlock ? of(itemBlock.field_150939_a) : SOLID;
    }

    public static byte of(Block block) {
        if (block instanceof BlockLiquid || block instanceof IFluidBlock) return FLUID;
        return block instanceof BlockFalling || block instanceof BlockBush ? FALLING : SOLID;
    }

    public static boolean rises(Block block) {
        return block instanceof IFluidBlock fluid && fluid.getFluid() != null
            && fluid.getFluid()
                .getDensity() <= 0;
    }

    public static byte placementLayer(Item item) {
        return item instanceof ItemBlock block && rises(block.field_150939_a) ? RISING : of(item);
    }

    // Code 0 is no block, and code c is item c - 1 of the start packet.
    public static byte[] ofKinds(int[] items) {
        byte[] layers = new byte[items.length + 1];
        for (int i = 0; i < items.length; i++) layers[i + 1] = placementLayer(Item.getItemById(items[i]));
        return layers;
    }

    public static int[] byLayer(int[] order, byte[] layerOf) {
        int[] next = new int[LAYERS + 1];
        for (int index : order) next[layerOf[index] + 1]++;
        if (next[SOLID + 1] == order.length) return order;
        for (int layer = 0; layer < LAYERS; layer++) next[layer + 1] += next[layer];
        int[] sorted = new int[order.length];
        for (int index : order) sorted[next[layerOf[index]]++] = index;
        return sorted;
    }

    // Start liquids at the floor and buoyant fluids at the ceiling after the shell has been placed.
    public static void orderFluids(int[] order, byte[] layerOf, int[] ys) {
        int from = order.length;
        while (from > 0 && layerOf[order[from - 1]] >= FLUID) from--;
        if (from == order.length) return;
        int[] fluids = Arrays.copyOfRange(order, from, order.length);
        long[] keys = new long[fluids.length];
        for (int i = 0; i < keys.length; i++) {
            int cell = fluids[i];
            int height = layerOf[cell] == RISING ? 511 - ys[cell] : ys[cell];
            keys[i] = (long) height << 32 | i;
        }
        Arrays.sort(keys);
        for (int i = 0; i < keys.length; i++) order[from + i] = fluids[(int) keys[i]];
    }

    public static int[] identity(int count) {
        int[] order = new int[count];
        for (int i = 0; i < count; i++) order[i] = i;
        return order;
    }
}
