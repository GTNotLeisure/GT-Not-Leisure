package com.science.gtnl.utils.machine;

import java.util.List;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.gtnewhorizon.gtnhlib.util.data.ItemId;

import gregtech.api.util.GTUtility;
import gregtech.api.util.GTUtility.FluidId;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public record MachineOutput<T> (T stack, long amount) {

    public static boolean supports(Object controller) {
        return controller.getClass()
            .getName()
            .startsWith("com.science.gtnl.");
    }

    public static List<MachineOutput<ItemStack>> items(ItemStack[] stacks) {
        if (stacks == null || stacks.length == 0) return List.of();
        Object2LongLinkedOpenCustomHashMap<ItemStack> totals = new Object2LongLinkedOpenCustomHashMap<>(
            ItemId.STACK_ITEM_META_NBT_STRATEGY);
        for (ItemStack stack : stacks) {
            if (stack != null && stack.stackSize > 0) totals.addTo(stack, stack.stackSize);
        }
        return collect(totals, stack -> GTUtility.copyAmountUnsafe(1, stack));
    }

    public static List<MachineOutput<FluidStack>> fluids(FluidStack[] stacks) {
        if (stacks == null || stacks.length == 0) return List.of();
        Object2LongLinkedOpenHashMap<FluidId> totals = new Object2LongLinkedOpenHashMap<>();
        for (FluidStack stack : stacks) {
            if (stack != null && stack.amount > 0) {
                totals.addTo(FluidId.createNoCopy(stack.getFluid(), null, stack.tag), stack.amount);
            }
        }
        return collect(totals, FluidId::getFluidStack);
    }

    private static <K, T> List<MachineOutput<T>> collect(Object2LongMap<K> totals, Function<K, T> unit) {
        List<MachineOutput<T>> outputs = new ObjectArrayList<>(totals.size());
        Object2LongMaps.fastForEach(
            totals,
            entry -> outputs.add(new MachineOutput<>(unit.apply(entry.getKey()), entry.getLongValue())));
        return outputs;
    }
}
