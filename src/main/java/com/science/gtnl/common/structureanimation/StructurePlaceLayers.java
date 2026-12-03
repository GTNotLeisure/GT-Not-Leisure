package com.science.gtnl.common.structureanimation;

import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockLiquid;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraftforge.fluids.IFluidBlock;

// A build places plain blocks first, then blocks that fall, then fluids, so nothing falls or flows before what holds
// it is there; a dismantle goes the other way. The server and every client sort the same way.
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

    // The layer of each code of a start packet's kinds; code 0 is no block, and code c is item c - 1.
    public static byte[] ofKinds(int[] items) {
        byte[] layers = new byte[items.length + 1];
        for (int i = 0; i < items.length; i++) layers[i + 1] = of(Item.getItemById(items[i]));
        return layers;
    }

    // The given order regrouped by layer, keeping the order within each layer.
    public static int[] byLayer(int[] order, byte[] layerOf) {
        int[] next = new int[LAYERS + 1];
        for (int index : order) next[layerOf[index] + 1]++;
        for (int layer = 0; layer < LAYERS; layer++) next[layer + 1] += next[layer];
        int[] sorted = new int[order.length];
        for (int index : order) sorted[next[layerOf[index]]++] = index;
        return sorted;
    }

    public static int[] identity(int count) {
        int[] order = new int[count];
        for (int i = 0; i < count; i++) order[i] = i;
        return order;
    }
}
