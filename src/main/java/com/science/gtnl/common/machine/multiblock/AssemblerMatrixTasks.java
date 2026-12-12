package com.science.gtnl.common.machine.multiblock;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import appeng.api.storage.data.IAEItemStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

// Work accepted from AE: the CPU already took the inputs, so every stack here must reach AE storage.
public class AssemblerMatrixTasks {

    public static final String BATCH_TAG = "CACHED_OUTPUT_ITEMS";
    public static final String PENDING_TAG = "OUTPUT_ITEMS";
    public static final String RETURNS_TAG = "INPUT_ITEMS";

    private final Deque<IAEItemStack> pending = new ArrayDeque<>();
    // Container items and completed products only need delivery, never another paid crafting cycle.
    private final Deque<IAEItemStack> returns = new ArrayDeque<>();
    private final List<IAEItemStack> batch = new ObjectArrayList<>();

    public void accept(Collection<IAEItemStack> containerReturns, Collection<IAEItemStack> outputs) {
        addAll(this.returns, containerReturns);
        addAll(this.pending, outputs);
    }

    public boolean hasPending() {
        return !this.pending.isEmpty();
    }

    public boolean hasReturns() {
        return !this.returns.isEmpty();
    }

    public boolean sendReturns(UnaryOperator<IAEItemStack> insert) {
        boolean changed = false;
        for (int i = this.returns.size(); i > 0; i--) {
            IAEItemStack stack = this.returns.getFirst();
            long amount = stack.getStackSize();
            IAEItemStack leftover = insert.apply(stack);
            this.returns.removeFirst();
            if (leftover == null || leftover.getStackSize() < amount) changed = true;
            if (leftover != null && leftover.getStackSize() > 0) this.returns.add(leftover);
        }
        return changed;
    }

    public long takeBatch(long parallel) {
        long taken = 0;
        while (!this.pending.isEmpty() && taken < parallel) {
            IAEItemStack stack = this.pending.removeFirst();
            long amount = Math.min(stack.getStackSize(), parallel - taken);
            if (amount == stack.getStackSize()) {
                this.batch.add(stack);
            } else {
                this.batch.add(
                    stack.copy()
                        .setStackSize(amount));
                this.pending.add(stack.setStackSize(stack.getStackSize() - amount));
            }
            taken += amount;
        }
        return taken;
    }

    public boolean hasBatch() {
        return !this.batch.isEmpty();
    }

    public void finishBatch() {
        this.returns.addAll(this.batch);
        this.batch.clear();
    }

    public void requeueBatch() {
        addAll(this.pending, this.batch);
        this.batch.clear();
    }

    public List<IAEItemStack> batchView() {
        return Collections.unmodifiableList(this.batch);
    }

    // Client-side display copy of the server batch; the server never calls this.
    public void mirrorBatch(List<IAEItemStack> stacks) {
        this.batch.clear();
        addAll(this.batch, stacks);
    }

    public void writeToNBT(NBTTagCompound root) {
        root.setTag(BATCH_TAG, write(this.batch));
        root.setTag(PENDING_TAG, write(this.pending));
        root.setTag(RETURNS_TAG, write(this.returns));
    }

    public void readFromNBT(NBTTagCompound root, Function<NBTTagCompound, IAEItemStack> reader) {
        this.batch.clear();
        this.pending.clear();
        this.returns.clear();
        read(root, BATCH_TAG, reader, this.batch);
        read(root, PENDING_TAG, reader, this.pending);
        read(root, RETURNS_TAG, reader, this.returns);
    }

    private static void addAll(Collection<IAEItemStack> target, Collection<IAEItemStack> stacks) {
        for (IAEItemStack stack : stacks) {
            if (stack != null && stack.getStackSize() > 0) target.add(stack);
        }
    }

    private static NBTTagList write(Collection<IAEItemStack> stacks) {
        NBTTagList list = new NBTTagList();
        for (IAEItemStack stack : stacks) {
            NBTTagCompound tag = new NBTTagCompound();
            stack.writeToNBT(tag);
            list.appendTag(tag);
        }
        return list;
    }

    private static void read(NBTTagCompound root, String key, Function<NBTTagCompound, IAEItemStack> reader,
        Collection<IAEItemStack> target) {
        NBTTagList list = root.getTagList(key, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            IAEItemStack stack = reader.apply(list.getCompoundTagAt(i));
            if (stack != null && stack.getStackSize() > 0) target.add(stack);
        }
    }
}
