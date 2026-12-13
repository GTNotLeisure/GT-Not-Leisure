package com.science.gtnl.utils.machine;

import java.util.List;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTUtility;
import gregtech.api.util.GTUtility.FluidId;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public record MachineOutput<T> (T stack, long amount) {

    private static final Cache<ItemStack[], Snapshot<ItemStack>> ITEM_SNAPSHOTS = snapshotCache();
    private static final Cache<FluidStack[], Snapshot<FluidStack>> FLUID_SNAPSHOTS = snapshotCache();

    private record Snapshot<T> (long tick, List<MachineOutput<T>> outputs) {}

    private static <T> Cache<T[], Snapshot<T>> snapshotCache() {
        return CacheBuilder.newBuilder()
            .weakKeys()
            .maximumSize(128)
            .build();
    }

    /** Controllers with native long amounts can expose their outputs without creating split stacks. */
    public interface Source {

        List<MachineOutput<ItemStack>> itemTotals();

        List<MachineOutput<FluidStack>> fluidTotals();
    }

    public static List<MachineOutput<ItemStack>> itemSnapshot(MTEMultiBlockBase machine) {
        if (machine instanceof Source source) return source.itemTotals();
        return snapshot(
            machine.mOutputItems,
            machine.getBaseMetaTileEntity()
                .getTimer(),
            ITEM_SNAPSHOTS,
            MachineOutput::items);
    }

    public static List<MachineOutput<FluidStack>> fluidSnapshot(MTEMultiBlockBase machine) {
        if (machine instanceof Source source) return source.fluidTotals();
        return snapshot(
            machine.mOutputFluids,
            machine.getBaseMetaTileEntity()
                .getTimer(),
            FLUID_SNAPSHOTS,
            MachineOutput::fluids);
    }

    private static <T> List<MachineOutput<T>> snapshot(T[] stacks, long tick, Cache<T[], Snapshot<T>> cache,
        Function<T[], List<MachineOutput<T>>> aggregate) {
        if (stacks == null || stacks.length == 0) return List.of();
        Snapshot<T> current = cache.getIfPresent(stacks);
        if (current == null || current.tick() != tick) {
            current = new Snapshot<>(tick, aggregate.apply(stacks));
            cache.put(stacks, current);
        }
        return current.outputs();
    }

    public static boolean supports(Object controller) {
        return controller instanceof Source || controller.getClass()
            .getName()
            .startsWith("com.science.gtnl.");
    }

    public static List<MachineOutput<ItemStack>> items(ItemStack[] stacks) {
        if (stacks == null || stacks.length == 0) return List.of();
        if (stacks.length == 1) {
            ItemStack stack = stacks[0];
            if (stack == null || stack.stackSize <= 0) return List.of();
            return List.of(new MachineOutput<>(GTUtility.copyAmountUnsafe(1, stack), stack.stackSize));
        }
        return collect(
            addItems(new Object2LongLinkedOpenCustomHashMap<>(ItemId.STACK_ITEM_META_NBT_STRATEGY), stacks),
            stack -> GTUtility.copyAmountUnsafe(1, stack));
    }

    public static List<MachineOutput<FluidStack>> fluids(FluidStack[] stacks) {
        if (stacks == null || stacks.length == 0) return List.of();
        if (stacks.length == 1) {
            FluidStack stack = stacks[0];
            if (stack == null) return List.of();
            long amount = fluidAmount(stack);
            if (amount <= 0) return List.of();
            return List.of(
                new MachineOutput<>(
                    FluidId.createNoCopy(stack.getFluid(), null, stack.tag)
                        .getFluidStack(),
                    amount));
        }
        return collect(addFluids(new Object2LongLinkedOpenHashMap<>(), stacks), FluidId::getFluidStack);
    }

    private static Object2LongMap<ItemStack> addItems(Object2LongLinkedOpenCustomHashMap<ItemStack> totals,
        ItemStack[] stacks) {
        for (ItemStack stack : stacks) {
            if (stack != null && stack.stackSize > 0) totals.addTo(stack, stack.stackSize);
        }
        return totals;
    }

    private static Object2LongMap<FluidId> addFluids(Object2LongLinkedOpenHashMap<FluidId> totals,
        FluidStack[] stacks) {
        // GT emits consecutive int-sized chunks for a single large fluid output.
        FluidId current = null;
        long sum = 0;
        for (FluidStack stack : stacks) {
            if (stack == null) continue;
            long amount = fluidAmount(stack);
            if (amount <= 0) continue;
            if (current == null || !current.matches(stack)) {
                if (current != null) totals.addTo(current, sum);
                current = FluidId.createNoCopy(stack.getFluid(), null, stack.tag);
                sum = 0;
            }
            sum += amount;
        }
        if (current != null) totals.addTo(current, sum);
        return totals;
    }

    private static long fluidAmount(FluidStack stack) {
        // Newer GT5 versions persist extended quantities separately from the Forge amount.
        if (stack.getClass() != FluidStack.class) {
            NBTTagCompound tag = stack.writeToNBT(new NBTTagCompound());
            if (tag.hasKey("amountLong")) return tag.getLong("amountLong");
        }
        return stack.amount;
    }

    /** Collect complete recipe runs before rounding bonuses and splitting into GregTech stacks. */
    public static class Batch implements Source {

        private Object2LongLinkedOpenCustomHashMap<ItemStack> items;
        private Object2LongLinkedOpenHashMap<FluidId> fluids;

        private Object2LongLinkedOpenCustomHashMap<ItemStack> itemMap() {
            if (items == null) items = new Object2LongLinkedOpenCustomHashMap<>(ItemId.STACK_ITEM_META_NBT_STRATEGY);
            return items;
        }

        private Object2LongLinkedOpenHashMap<FluidId> fluidMap() {
            if (fluids == null) fluids = new Object2LongLinkedOpenHashMap<>();
            return fluids;
        }

        public Batch add(ItemStack[] itemStacks, FluidStack[] fluidStacks) {
            if (itemStacks != null && itemStacks.length > 0) addItems(itemMap(), itemStacks);
            if (fluidStacks != null && fluidStacks.length > 0) addFluids(fluidMap(), fluidStacks);
            return this;
        }

        public void add(Batch other) {
            if (other.items != null) Object2LongMaps
                .fastForEach(other.items, entry -> itemMap().addTo(entry.getKey(), entry.getLongValue()));
            if (other.fluids != null) Object2LongMaps
                .fastForEach(other.fluids, entry -> fluidMap().addTo(entry.getKey(), entry.getLongValue()));
        }

        public void addItem(ItemStack stack, long amount) {
            if (amount > 0) itemMap().addTo(stack, amount);
        }

        public void addFluid(FluidStack stack, long amount) {
            if (amount > 0) fluidMap().addTo(FluidId.createNoCopy(stack.getFluid(), null, stack.tag), amount);
        }

        @Override
        public List<MachineOutput<ItemStack>> itemTotals() {
            if (items == null) return List.of();
            return collect(items, stack -> GTUtility.copyAmountUnsafe(1, stack));
        }

        @Override
        public List<MachineOutput<FluidStack>> fluidTotals() {
            if (fluids == null) return List.of();
            return collect(fluids, FluidId::getFluidStack);
        }

        private static long scale(long amount, int numerator, int denominator) {
            if (denominator == 1) return amount * numerator;
            return amount / denominator * numerator + amount % denominator * numerator / denominator;
        }

        private static int stackCount(Object2LongMap<?> totals, int numerator, int denominator) {
            long count = 0;
            for (var amounts = totals.values()
                .iterator(); amounts.hasNext();) {
                long amount = scale(amounts.nextLong(), numerator, denominator);
                if (amount > 0) count += 1 + (amount - 1) / Integer.MAX_VALUE;
            }
            return Math.toIntExact(count);
        }

        public ItemStack[] itemStacks(int numerator, int denominator) {
            if (items == null) return new ItemStack[0];
            ItemStack[] result = new ItemStack[stackCount(items, numerator, denominator)];
            int index = 0;
            for (var entry : Object2LongMaps.fastIterable(items)) {
                long amount = scale(entry.getLongValue(), numerator, denominator);
                while (amount > 0) {
                    int size = (int) Math.min(amount, Integer.MAX_VALUE);
                    result[index++] = GTUtility.copyAmountUnsafe(size, entry.getKey());
                    amount -= size;
                }
            }
            return result;
        }

        public FluidStack[] fluidStacks(int numerator, int denominator) {
            if (fluids == null) return new FluidStack[0];
            FluidStack[] result = new FluidStack[stackCount(fluids, numerator, denominator)];
            int index = 0;
            for (var entry : Object2LongMaps.fastIterable(fluids)) {
                long amount = scale(entry.getLongValue(), numerator, denominator);
                while (amount > 0) {
                    int size = (int) Math.min(amount, Integer.MAX_VALUE);
                    result[index++] = entry.getKey()
                        .getFluidStack(size);
                    amount -= size;
                }
            }
            return result;
        }
    }

    private static <K, T> List<MachineOutput<T>> collect(Object2LongMap<K> totals, Function<K, T> unit) {
        List<MachineOutput<T>> outputs = new ObjectArrayList<>(totals.size());
        Object2LongMaps.fastForEach(
            totals,
            entry -> outputs.add(new MachineOutput<>(unit.apply(entry.getKey()), entry.getLongValue())));
        return List.copyOf(outputs);
    }
}
