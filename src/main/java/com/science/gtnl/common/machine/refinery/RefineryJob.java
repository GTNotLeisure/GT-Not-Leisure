package com.science.gtnl.common.machine.refinery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTUtility.FluidId;
import gregtech.api.util.GTUtility.ItemId;
import gregtech.api.util.ItemEjectionHelper;

public class RefineryJob {

    private final int parallel;
    private final int duration;
    private final long power;
    private final long[] consumed;
    private final Map<ItemId, Long> items;
    private final Map<FluidId, Long> fluids;
    private final Map<ItemId, Long> residue;
    private int progress;
    private long nextDelivery;
    private List<MachineOutput<ItemStack>> itemView;
    private List<MachineOutput<FluidStack>> fluidView;

    public RefineryJob(int parallel, int duration, long power, long[] consumed, Map<ItemId, Long> items,
        Map<FluidId, Long> fluids, Map<ItemId, Long> residue) {
        this.parallel = parallel;
        this.duration = duration;
        this.power = power;
        this.consumed = consumed;
        this.items = items;
        this.fluids = fluids;
        this.residue = residue;
    }

    public int parallel() {
        return parallel;
    }

    public int duration() {
        return duration;
    }

    public int progress() {
        return progress;
    }

    public long power() {
        return power;
    }

    public long consumed(int inlet) {
        return consumed[inlet];
    }

    public boolean complete() {
        return progress >= duration;
    }

    public boolean advance() {
        return !complete() && ++progress == duration;
    }

    public List<MachineOutput<ItemStack>> itemView() {
        if (itemView == null) {
            var result = new ArrayList<MachineOutput<ItemStack>>();
            items.forEach((key, n) -> result.add(new MachineOutput<>(key.getItemStack(), n)));
            residue.forEach((key, n) -> result.add(new MachineOutput<>(key.getItemStack(), n)));
            itemView = List.copyOf(result);
        }
        return itemView;
    }

    public List<MachineOutput<FluidStack>> fluidView() {
        if (fluidView == null) {
            var result = new ArrayList<MachineOutput<FluidStack>>();
            fluids.forEach((key, n) -> result.add(new MachineOutput<>(key.getFluidStack(), n)));
            fluidView = List.copyOf(result);
        }
        return fluidView;
    }

    public boolean store(RefineryStorage storage) {
        if (!complete() || residue.isEmpty()) return false;
        boolean changed = false;
        var it = residue.entrySet()
            .iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!storage.accepts(entry.getKey())) {
                // A filter change must not trap a finished product behind an unrelated full buffer.
                items.merge(entry.getKey(), entry.getValue(), Math::addExact);
                it.remove();
                changed = true;
                continue;
            }
            long left = storage.deposit(entry.getKey(), entry.getValue());
            if (left == entry.getValue()) continue;
            if (left == 0) it.remove();
            else entry.setValue(left);
            changed = true;
        }
        if (changed) itemView = null;
        return changed;
    }

    public boolean ready(long tick) {
        return complete() && tick >= nextDelivery;
    }

    public boolean settled() {
        return complete() && items.isEmpty() && fluids.isEmpty() && residue.isEmpty();
    }

    // Keep one transaction per output type and worker visit. A successful chunk can continue next tick.
    public boolean deliver(MTEMultiBlockBase machine, long tick) {
        if (!ready(tick)) return false;
        boolean changed = eject(machine, items);
        if (changed) itemView = null;
        if (!fluids.isEmpty()) {
            var transaction = new FluidEjectionHelper(machine.getOutputHatches(), true);
            if (transfer(
                fluids,
                (key, count) -> transaction.ejectStack(key.getFluidStack(count)),
                transaction::commit)) {
                fluidView = null;
                changed = true;
            }
        }
        nextDelivery = tick + (changed ? 1 : 20);
        return changed;
    }

    public static boolean eject(MTEMultiBlockBase machine, Map<ItemId, Long> items) {
        if (items.isEmpty()) return false;
        var transaction = new ItemEjectionHelper(machine.getOutputBusses(), true);
        return transfer(items, (key, count) -> transaction.ejectStack(key.getItemStack(count)), transaction::commit);
    }

    // The ejection helper only simulates until commit. Keep the original balances intact until then.
    public static <K> boolean transfer(Map<K, Long> pending, ToIntBiFunction<K, Integer> insert, Runnable commit) {
        Map<K, Long> balances = null;
        for (var entry : pending.entrySet()) {
            long amount = entry.getValue();
            int part = (int) Math.min(Integer.MAX_VALUE, amount);
            int accepted = insert.applyAsInt(entry.getKey(), part);
            if (accepted < 0 || accepted > part) throw new IllegalStateException("Invalid refinery output amount");
            if (accepted == 0) continue;
            if (balances == null) balances = new LinkedHashMap<>();
            balances.put(entry.getKey(), amount - accepted);
        }
        if (balances == null) return false;
        commit.run();
        balances.forEach((key, left) -> {
            if (left == 0) pending.remove(key);
            else pending.put(key, left);
        });
        return true;
    }

    public static <K> NBTTagList write(Map<K, ? extends Number> values, Function<K, NBTTagCompound> encode) {
        NBTTagList list = new NBTTagList();
        values.forEach((key, amount) -> {
            var entry = encode.apply(key);
            entry.setLong("Quantity", amount.longValue());
            list.appendTag(entry);
        });
        return list;
    }

    public static <K> Map<K, Long> read(NBTTagCompound tag, String name, Function<NBTTagCompound, K> decode) {
        var values = new LinkedHashMap<K, Long>();
        var list = tag.getTagList(name, 10);
        for (int index = 0; index < list.tagCount(); index++) {
            var entry = list.getCompoundTagAt(index);
            long amount = entry.getLong("Quantity");
            if (amount > 0) values.put(decode.apply(entry), amount);
        }
        return values;
    }

    public NBTTagCompound save() {
        var tag = new NBTTagCompound();
        tag.setInteger("Parallel", parallel);
        tag.setInteger("Duration", duration);
        tag.setInteger("Progress", progress);
        tag.setLong("Power", power);
        for (int i = 0; i < consumed.length; i++) tag.setLong("Inlet" + i, consumed[i]);
        tag.setTag("Items", write(items, ItemId::writeToNBT));
        tag.setTag("Fluids", write(fluids, FluidId::writeToNBT));
        tag.setTag("Residue", write(residue, ItemId::writeToNBT));
        return tag;
    }

    public static RefineryJob load(NBTTagCompound tag) {
        var consumed = new long[RefineryProcess.INLETS];
        for (int i = 0; i < consumed.length; i++) consumed[i] = tag.getLong("Inlet" + i);
        var job = new RefineryJob(
            tag.getInteger("Parallel"),
            tag.getInteger("Duration"),
            tag.getLong("Power"),
            consumed,
            read(tag, "Items", ItemId::create),
            read(tag, "Fluids", FluidId::create),
            read(tag, "Residue", ItemId::create));
        job.progress = tag.getInteger("Progress");
        return job;
    }
}
