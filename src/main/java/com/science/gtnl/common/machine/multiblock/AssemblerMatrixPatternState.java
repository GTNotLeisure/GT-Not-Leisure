package com.science.gtnl.common.machine.multiblock;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.github.bsideup.jabel.Desugar;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.api.mixinHelper.LargeInventoryCrafting;
import com.science.gtnl.common.item.items.DireCraftPattern;
import com.science.gtnl.utils.DireCraftingPatternDetails;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class AssemblerMatrixPatternState {

    private static final String INVALID_PATTERN_TAG = "InvalidPattern";

    private final Int2ObjectOpenHashMap<DireCraftingPatternDetails> patterns = new Int2ObjectOpenHashMap<>();
    private final Object2IntOpenHashMap<IAEItemStack> outputCounts = new Object2IntOpenHashMap<>();
    private int patternMultiply = 1;

    @Desugar
    public record AcceptedBatch(List<IAEItemStack> containerReturns, List<IAEItemStack> outputs) {}

    public Collection<DireCraftingPatternDetails> getPatterns() {
        return Collections.unmodifiableCollection(patterns.values());
    }

    public Set<IAEItemStack> getPossibleOutputs() {
        return Collections.unmodifiableSet(outputCounts.keySet());
    }

    public int getPatternMultiply() {
        return patternMultiply;
    }

    public void setPatternMultiply(int patternMultiply) {
        this.patternMultiply = Math.max(1, patternMultiply);
    }

    public void setPattern(int slot, DireCraftingPatternDetails details) {
        DireCraftingPatternDetails previous = details == null ? patterns.remove(slot) : patterns.put(slot, details);
        if (previous != null) {
            for (IAEItemStack output : previous.getCondensedAEOutputs()) {
                if (output != null && outputCounts.addTo(output, -1) == 1) outputCounts.removeInt(output);
            }
        }
        if (details != null) {
            for (IAEItemStack output : details.getCondensedAEOutputs()) {
                if (output != null) outputCounts.addTo(output, 1);
            }
        }
    }

    public static DireCraftingPatternDetails decodePattern(ItemStack stack, World world, int multiply) {
        if (world == null || stack == null || !(stack.getItem() instanceof ICraftingPatternItem patternItem)) {
            return null;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null) tag.removeTag(INVALID_PATTERN_TAG);

        if (patternItem instanceof DireCraftPattern direPatternItem) {
            return direPatternItem.getPatternForItem(stack, world, multiply);
        }
        ICraftingPatternDetails pattern = patternItem.getPatternForItem(stack, world);
        if (pattern != null && (pattern.isCraftable() || pattern instanceof DireCraftingPatternDetails)) {
            return new DireCraftingPatternDetails(pattern, multiply);
        }
        return null;
    }

    public AcceptedBatch prepareBatch(ICraftingPatternDetails patternDetails, InventoryCrafting table) {
        if (!(patternDetails instanceof DireCraftingPatternDetails direPattern)) {
            return null;
        }

        if (!(table instanceof LargeInventoryCrafting largeInventory)) {
            ScienceNotLeisure.LOG.error("Assembler Matrix received a crafting inventory without long batch metadata");
            return null;
        }
        long assemblerSize = largeInventory.getAssemblerSize();
        if (assemblerSize < 1) {
            ScienceNotLeisure.LOG.error("Assembler Matrix received an invalid crafting batch size: {}", assemblerSize);
            return null;
        }

        ObjectArrayList<IAEItemStack> batchInputs = new ObjectArrayList<>();
        ObjectArrayList<IAEItemStack> batchOutputs = new ObjectArrayList<>();
        IAEItemStack[] patternInputs = direPattern.getAEInputs();
        try {
            for (int slot = 0; slot < table.getSizeInventory(); slot++) {
                ItemStack stack = table.getStackInSlot(slot);
                if (stack != null) {
                    ItemStack containerItem = AssemblerMatrix.resolveContainerItem(stack);
                    if (containerItem != null) {
                        IAEItemStack patternInput = slot < patternInputs.length ? patternInputs[slot] : null;
                        long containerAmount = patternInput == null ? assemblerSize
                            : multiplyStackSize(patternInput.getStackSize(), assemblerSize);
                        batchInputs.add(
                            AEItemStack.create(containerItem)
                                .setStackSize(containerAmount));
                    }
                }
            }
            for (IAEItemStack output : direPattern.getCondensedAEOutputs()) {
                if (output == null) continue;
                batchOutputs.add(
                    output.copy()
                        .setStackSize(multiplyStackSize(output.getStackSize(), assemblerSize)));
            }
        } catch (ArithmeticException exception) {
            ScienceNotLeisure.LOG.error("Assembler Matrix stack overflowed after an accepted AE batch plan", exception);
            return null;
        }

        for (int slot = 0; slot < table.getSizeInventory(); slot++) {
            ItemStack stack = table.getStackInSlot(slot);
            if (stack != null) stack.stackSize = 1;
        }
        return new AcceptedBatch(batchInputs, batchOutputs);
    }

    public void clearPatternData() {
        patterns.clear();
        outputCounts.clear();
    }

    private static long multiplyStackSize(long stackSize, long multiplier) {
        if (stackSize <= 0 || multiplier <= 0) {
            throw new ArithmeticException("Assembler Matrix stack quantities must be positive");
        }
        return Math.multiplyExact(stackSize, multiplier);
    }
}
