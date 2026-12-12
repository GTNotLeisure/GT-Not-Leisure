package com.science.gtnl.utils.machine;

import java.util.List;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;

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
        return collect(
            addItems(new Object2LongLinkedOpenCustomHashMap<>(ItemId.STACK_ITEM_META_NBT_STRATEGY), stacks),
            stack -> GTUtility.copyAmountUnsafe(1, stack));
    }

    public static List<MachineOutput<FluidStack>> fluids(FluidStack[] stacks) {
        if (stacks == null || stacks.length == 0) return List.of();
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
        for (FluidStack stack : stacks) {
            if (stack == null) continue;
            long amount = fluidAmount(stack);
            if (amount > 0) {
                totals.addTo(FluidId.createNoCopy(stack.getFluid(), null, stack.tag), amount);
            }
        }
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

        private final Object2LongLinkedOpenCustomHashMap<ItemStack> items = new Object2LongLinkedOpenCustomHashMap<>(
            ItemId.STACK_ITEM_META_NBT_STRATEGY);
        private final Object2LongLinkedOpenHashMap<FluidId> fluids = new Object2LongLinkedOpenHashMap<>();

        public Batch add(ItemStack[] itemStacks, FluidStack[] fluidStacks) {
            if (itemStacks != null) addItems(items, itemStacks);
            if (fluidStacks != null) addFluids(fluids, fluidStacks);
            return this;
        }

        public void addItem(ItemStack stack, long amount) {
            if (amount > 0) items.addTo(stack, amount);
        }

        public void addFluid(FluidStack stack, long amount) {
            if (amount > 0) fluids.addTo(FluidId.createNoCopy(stack.getFluid(), null, stack.tag), amount);
        }

        @Override
        public List<MachineOutput<ItemStack>> itemTotals() {
            return collect(items, stack -> GTUtility.copyAmountUnsafe(1, stack));
        }

        @Override
        public List<MachineOutput<FluidStack>> fluidTotals() {
            return collect(fluids, FluidId::getFluidStack);
        }

        private static long scale(long amount, int numerator, int denominator) {
            return amount / denominator * numerator + amount % denominator * numerator / denominator;
        }

        public ItemStack[] itemStacks(int numerator, int denominator) {
            List<ItemStack> result = new ObjectArrayList<>(items.size());
            Object2LongMaps.fastForEach(
                items,
                entry -> GTNLParallelHelper
                    .addItemsLong(result, entry.getKey(), scale(entry.getLongValue(), numerator, denominator)));
            return result.toArray(new ItemStack[0]);
        }

        public FluidStack[] fluidStacks(int numerator, int denominator) {
            List<FluidStack> result = new ObjectArrayList<>(fluids.size());
            Object2LongMaps.fastForEach(
                fluids,
                entry -> GTNLParallelHelper.addFluidsLong(
                    result,
                    entry.getKey()
                        .getFluidStack(),
                    scale(entry.getLongValue(), numerator, denominator)));
            return result.toArray(new FluidStack[0]);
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
