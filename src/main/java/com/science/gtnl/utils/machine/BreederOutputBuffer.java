package com.science.gtnl.utils.machine;

import java.util.ArrayDeque;
import java.util.Deque;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ItemEjectionHelper;

public class BreederOutputBuffer {

    private final MTEMultiBlockBase machine;
    private final Deque<ItemStack> pending = new ArrayDeque<>();

    public BreederOutputBuffer(MTEMultiBlockBase machine) {
        this.machine = machine;
    }

    public boolean isEmpty() {
        return pending.isEmpty();
    }

    public long count() {
        long count = 0;
        for (ItemStack stack : pending) count += stack.stackSize;
        return count;
    }

    public void add(ItemStack stack) {
        if (stack != null && stack.stackSize > 0) pending.add(stack.copy());
    }

    public void deliver(ItemStack[] outputs) {
        if (outputs.length == 0) return;
        // Bee breeding still needs the original offspring for the seed bank after ejection.
        for (ItemStack stack : outputs) add(stack);
        flush();
        machine.markDirty();
    }

    public void retry() {
        if (flush()) onExtracted();
    }

    private boolean flush() {
        if (pending.isEmpty()) return false;
        ItemEjectionHelper ejection = new ItemEjectionHelper(machine.getOutputBusses(), true);
        boolean changed = false;
        for (ItemStack stack : pending) changed |= ejection.ejectStack(stack) > 0;
        if (changed) {
            ejection.commit();
            pending.removeIf(stack -> stack.stackSize == 0);
        }
        return changed;
    }

    public ItemStack peek() {
        return pending.peekFirst();
    }

    public ItemStack take(int limit) {
        ItemStack first = peek();
        if (first == null || limit <= 0) return null;
        int amount = Math.min(limit, first.getMaxStackSize());
        ItemStack taken = first.stackSize <= amount ? pending.removeFirst() : first.splitStack(amount);
        onExtracted();
        return taken;
    }

    private void onExtracted() {
        machine.markDirty();
        if (pending.isEmpty()) machine.scheduleRecipeCheckImmediate();
    }

    public NBTTagList save() {
        return GTUtility.saveItemList(pending);
    }

    public void load(NBTTagList list) {
        pending.clear();
        pending.addAll(GTUtility.loadItemList(list));
    }
}
