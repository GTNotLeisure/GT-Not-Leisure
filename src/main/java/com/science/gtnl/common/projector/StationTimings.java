package com.science.gtnl.common.projector;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;

import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import appeng.api.networking.crafting.CraftingItemList;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import it.unimi.dsi.fastutil.ints.IntArrayList;

public class StationTimings {

    public static final int PAGE_SIZE = 32, STRIDE = 4, WAITING = -1, STOPPED = -2;
    public static final int MAX_ROWS = 2048;
    public static final String DATA = "MaterialTimes";
    private static final int PROBES = 16;

    // Item and metadata, requested count, submission number, observed latency in ticks.
    private final IntArrayList rows = new IntArrayList();
    private int first = -1, cursor, pending, omitted;
    private long submitted;

    void begin(IAEItemStack[] inputs, int round, long now) {
        first = rows.size();
        submitted = now;
        cursor = 0;
        pending = Math.min(inputs.length, MAX_ROWS - first / STRIDE);
        omitted += inputs.length - pending;
        rows.ensureCapacity(first + pending * STRIDE);
        for (int i = 0; i < pending; i++) {
            IAEItemStack input = inputs[i];
            rows.add(Choice.idOf(input.getItem(), input.getItemDamage()));
            rows.add((int) input.getStackSize());
            rows.add(round);
            rows.add(WAITING);
        }
    }

    // STORAGE is an indexed lookup. PENDING would traverse every recipe on the CPU.
    void observe(ICraftingCPU cpu, IAEItemStack[] inputs, long now) {
        if (pending == 0 || !(cpu instanceof CraftingCPUCluster cluster)) return;
        int length = (rows.size() - first) / STRIDE;
        for (int left = Math.min(length, PROBES); left > 0 && pending > 0; left--) {
            int index = cursor++;
            if (cursor == length) cursor = 0;
            int offset = first + index * STRIDE;
            if (rows.getInt(offset + 3) != WAITING) continue;
            if (index >= inputs.length) continue;
            IAEItemStack input = inputs[index];
            if (Choice.idOf(input.getItem(), input.getItemDamage()) != rows.getInt(offset)) continue;
            if (cluster.getStackAmount(input, CraftingItemList.STORAGE) < input.getStackSize()) continue;
            rows.set(offset + 3, elapsed(now));
            pending--;
        }
    }

    private int elapsed(long now) {
        return (int) Math.min(Integer.MAX_VALUE - 3, Math.max(0, now - submitted));
    }

    // A transfer between observations proves an upper bound, not the time each ingredient was produced.
    void finish(boolean delivered, long now) {
        if (first < 0) return;
        int result = delivered ? -3 - elapsed(now) : STOPPED;
        for (int i = first + 3; pending > 0 && i < rows.size(); i += STRIDE) {
            if (rows.getInt(i) == WAITING) rows.set(i, result);
        }
        first = -1;
        pending = 0;
    }

    void describe(NBTTagCompound row) {
        if (!rows.isEmpty()) row.setInteger("TimedItems", rows.size() / STRIDE);
        if (omitted != 0) row.setInteger("OmittedItems", omitted);
    }

    void write(NBTTagCompound tag) {
        if (rows.isEmpty()) return;
        tag.setIntArray(DATA, rows.toIntArray());
        if (first >= 0) {
            tag.setInteger("TimingStart", first);
            tag.setLong("SubmittedAt", submitted);
        }
    }

    void read(NBTTagCompound tag) {
        int[] saved = tag.getIntArray(DATA);
        int length = Math.min(saved.length / STRIDE, MAX_ROWS) * STRIDE;
        rows.addElements(0, saved, 0, length);
        omitted = tag.getInteger("OmittedItems");
        if (!tag.hasKey("TimingStart")) return;
        first = tag.getInteger("TimingStart");
        if (first < 0 || first > length || first % STRIDE != 0) {
            first = -1;
            return;
        }
        submitted = tag.getLong("SubmittedAt");
        for (int i = first + 3; i < length; i += STRIDE) if (rows.getInt(i) == WAITING) pending++;
    }

    NBTTagCompound page(long task, int page) {
        return page(task, page, rows.elements(), rows.size());
    }

    static NBTTagCompound page(long task, int page, int[] data, int length) {
        if (page < 0 || page >= MAX_ROWS / PAGE_SIZE) return new NBTTagCompound();
        int offset = page * PAGE_SIZE * STRIDE;
        int count = Math.min(length / STRIDE, MAX_ROWS);
        if (offset >= count * STRIDE) return new NBTTagCompound();
        NBTTagCompound detail = new NBTTagCompound();
        detail.setLong("Task", task);
        detail.setInteger("Page", page);
        detail.setInteger("Count", count);
        detail
            .setIntArray(DATA, Arrays.copyOfRange(data, offset, Math.min(count * STRIDE, offset + PAGE_SIZE * STRIDE)));
        return detail;
    }
}
