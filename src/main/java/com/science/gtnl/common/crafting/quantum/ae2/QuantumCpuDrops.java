package com.science.gtnl.common.crafting.quantum.ae2;

import java.util.function.Consumer;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import com.glodblock.github.common.item.ItemFluidDrop;
import com.glodblock.github.common.item.ItemFluidPacket;
import com.reavaritia.common.items.MatterCluster;
import com.reavaritia.utils.item.ItemStackWrapper;
import com.science.gtnl.ScienceNotLeisure;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

public class QuantumCpuDrops {

    private static final int PACKET_CAPACITY = Integer.MAX_VALUE;

    private final Consumer<ItemStack> drop;
    private final Object2IntOpenHashMap<ItemStackWrapper> contents = new Object2IntOpenHashMap<>();
    private int size;

    public QuantumCpuDrops(Consumer<ItemStack> drop) {
        this.drop = drop;
    }

    public void add(@Nullable IAEStack<?> remainder) {
        if (remainder == null || remainder.getStackSize() <= 0) return;
        long amount = remainder.getStackSize();
        if (remainder instanceof IAEFluidStack fluid) {
            addFluid(fluid.getFluidStack(), amount);
        } else if (remainder instanceof IAEItemStack item) {
            ItemStack stack = item.getItemStack();
            FluidStack fluid = ItemFluidDrop.getFluidStack(stack);
            if (fluid != null) addFluid(fluid, amount);
            else addItem(stack, amount);
        } else {
            ScienceNotLeisure.LOG.warn("Cannot pack unsupported quantum CPU stack: {}", remainder);
        }
    }

    private void addFluid(FluidStack fluid, long amount) {
        // Identical full packets share one NBT entry even when the AE amount exceeds the integer range.
        long fullPackets = amount / PACKET_CAPACITY;
        if (fullPackets > 0) {
            addItem(ItemFluidPacket.newStack(new FluidStack(fluid, PACKET_CAPACITY)), fullPackets);
        }
        int tail = (int) (amount % PACKET_CAPACITY);
        if (tail > 0) addItem(ItemFluidPacket.newStack(new FluidStack(fluid, tail)), 1);
    }

    private void addItem(ItemStack stack, long amount) {
        // The cluster stores the count separately from its single-item NBT template.
        stack.stackSize = 1;
        ItemStackWrapper key = new ItemStackWrapper(stack);
        while (amount > 0) {
            int count = (int) Math.min(amount, MatterCluster.MAX_SUPER_CRITICAL_CAPACITY - size);
            contents.addTo(key, count);
            size += count;
            amount -= count;
            if (size == MatterCluster.MAX_SUPER_CRITICAL_CAPACITY) flush();
        }
    }

    public void flush() {
        if (size == 0) return;
        drop.accept(MatterCluster.makeReAvaritiaCluster(contents));
        contents.clear();
        size = 0;
    }
}
