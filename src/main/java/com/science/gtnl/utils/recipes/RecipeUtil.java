package com.science.gtnl.utils.recipes;

import java.util.List;
import java.util.Objects;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.science.gtnl.ScienceNotLeisure;

import gregtech.api.enums.ItemList;
import gregtech.api.objects.GTItemStack;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class RecipeUtil {

    private static final ObjectArrayList<ItemStack> mEmptyItems = new ObjectArrayList<>();

    static {
        mEmptyItems.add(ItemList.Cell_Empty.get(1));
        mEmptyItems.add(new ItemStack(Items.bowl));
        mEmptyItems.add(new ItemStack(Items.bucket));
        mEmptyItems.add(new ItemStack(Items.glass_bottle));
    }

    public static synchronized void copyAllRecipes(RecipeMap<?> fromMap, RecipeMap<?> toMap) {
        for (GTRecipe recipe : fromMap.getAllRecipes()) {
            if (recipe != null) {
                GTRecipe copiedRecipe = recipe.copy();
                if (copiedRecipe != null) {
                    copiedRecipe.setNeiDesc(recipe.getNeiDesc());
                    toMap.add(copiedRecipe);
                }
            }
        }
    }

    public static synchronized void removeMatchingRecipes(RecipeMap<?> sourceMap, RecipeMap<?> targetMap) {
        var keys = new ObjectOpenHashSet<RecipeKey>();
        for (GTRecipe recipe : sourceMap.getAllRecipes()) keys.add(new RecipeKey(recipe));
        if (keys.isEmpty()) return;
        var backend = targetMap.getBackend();
        for (GTRecipe recipe : targetMap.getAllRecipes()) {
            if (keys.contains(new RecipeKey(recipe))) backend.removeRecipe(recipe);
        }
    }

    // Keys are local to one conversion. Keep stack order, input/output boundaries, counts and tags.
    private record RecipeKey(GTRecipe recipe) {

        @Override
        public boolean equals(Object other) {
            return other instanceof RecipeKey key && recipesAreEquivalent(recipe, key.recipe);
        }

        @Override
        public int hashCode() {
            int result = itemHash(recipe.mInputs);
            result = 31 * result + itemHash(recipe.mOutputs);
            result = 31 * result + fluidHash(recipe.mFluidInputs);
            return 31 * result + fluidHash(recipe.mFluidOutputs);
        }

        private static int itemHash(ItemStack[] items) {
            if (items == null) return 0;
            int hash = 1;
            for (ItemStack item : items) {
                int key = GTItemStack.ITEMSTACK_HASH_STRATEGY_NBT_SENSITIVE.hashCode(item);
                hash = 31 * hash + key;
                hash = 31 * hash + (item == null ? 0 : item.stackSize);
            }
            return hash;
        }

        private static int fluidHash(FluidStack[] fluids) {
            if (fluids == null) return 0;
            int hash = 1;
            for (FluidStack fluid : fluids) {
                hash = 31 * hash + fluid.getFluidID();
                hash = 31 * hash + fluid.amount;
                hash = 31 * hash + Objects.hashCode(fluid.tag);
            }
            return hash;
        }
    }

    public static boolean recipesAreEquivalent(GTRecipe r1, GTRecipe r2) {
        return itemsMatch(r1.mInputs, r2.mInputs) && itemsMatch(r1.mOutputs, r2.mOutputs)
            && fluidsMatch(r1.mFluidInputs, r2.mFluidInputs)
            && fluidsMatch(r1.mFluidOutputs, r2.mFluidOutputs);
    }

    public static boolean itemsMatch(ItemStack[] a, ItemStack[] b) {
        if (a == null || b == null) return a == b;
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (!ItemStack.areItemStacksEqual(a[i], b[i])) return false;
        }
        return true;
    }

    public static boolean fluidsMatch(FluidStack[] a, FluidStack[] b) {
        if (a == null || b == null) return a == b;
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (!a[i].isFluidEqual(b[i]) || a[i].amount != b[i].amount) return false;
        }
        return true;
    }

    public static synchronized void generateRecipesNotUsingCells(RecipeMap<?> aInputs, RecipeMap<?> aOutputs,
        boolean specialItem) {
        generateRecipesNotUsingCells(aInputs, aOutputs, specialItem, 0);
    }

    public static synchronized void generateRecipesBioLab(RecipeMap<?> aInputs, RecipeMap<?> aOutputs,
        boolean specialItem, double chanceMultiplier) {
        generateCellFreeRecipes(aInputs, aOutputs, specialItem, chanceMultiplier, true);
    }

    public static synchronized void generateRecipesNotUsingCells(RecipeMap<?> aInputs, RecipeMap<?> aOutputs,
        boolean specialItem, double chanceMultiplier) {
        generateCellFreeRecipes(aInputs, aOutputs, specialItem, chanceMultiplier, false);
    }

    private static void generateCellFreeRecipes(RecipeMap<?> source, RecipeMap<?> target, boolean specialItem,
        double chanceMultiplier, boolean bioLab) {
        var recipes = source.getAllRecipes();
        var unique = new Object2ObjectLinkedOpenHashMap<RecipeKey, GTRecipe>(recipes.size());
        int invalid = 0;
        for (GTRecipe recipe : recipes) {
            if (recipe == null) {
                invalid++;
                continue;
            }
            var inputs = new ObjectArrayList<ItemStack>(recipe.mInputs.length + 2);
            var outputs = new ObjectArrayList<ItemStack>(recipe.mOutputs.length);
            var fluidInputs = new ObjectArrayList<FluidStack>(recipe.mFluidInputs.length);
            var fluidOutputs = new ObjectArrayList<FluidStack>(recipe.mFluidOutputs.length);

            if (bioLab && recipe.mInputs.length >= 4
                && GTUtility.areStacksEqual(recipe.mInputs[2], recipe.mInputs[3])) {
                inputs.add(GTUtility.getIntegratedCircuit(1));
            }
            if (!convertContainers(recipe.mInputs, inputs, fluidInputs)
                || !convertContainers(recipe.mOutputs, outputs, fluidOutputs)) {
                invalid++;
                continue;
            }
            if (specialItem && recipe.mSpecialItems instanceof ItemStack module) {
                inputs.add(GTUtility.copyAmountUnsafe(0, module));
            }
            fluidInputs.addElements(fluidInputs.size(), recipe.mFluidInputs);
            fluidOutputs.addElements(fluidOutputs.size(), recipe.mFluidOutputs);

            ItemStack[] itemsIn = inputs.toArray(new ItemStack[inputs.size()]);
            ItemStack[] itemsOut = outputs.toArray(new ItemStack[outputs.size()]);
            GTRecipe converted = new GTRecipe(
                false,
                itemsIn,
                itemsOut,
                specialItem ? null : recipe.mSpecialItems,
                scaleChances(recipe.mInputChances, chanceMultiplier),
                scaleChances(recipe.mOutputChances, chanceMultiplier),
                scaleChances(recipe.mFluidInputChances, chanceMultiplier),
                scaleChances(recipe.mFluidOutputChances, chanceMultiplier),
                fluidInputs.toArray(new FluidStack[fluidInputs.size()]),
                fluidOutputs.toArray(new FluidStack[fluidOutputs.size()]),
                recipe.mDuration,
                recipe.mEUt,
                recipe.mSpecialValue);
            if (bioLab) converted.isNBTSensitive = true;
            if (recipe.owners != null) converted.owners = new ObjectArrayList<>(recipe.owners);
            unique.merge(new RecipeKey(converted), converted, (first, next) -> next.mEUt < first.mEUt ? next : first);
        }

        for (GTRecipe recipe : unique.values()) target.add(recipe);
        ScienceNotLeisure.LOG.info(
            "Generated {} recipes for {} from {} entries ({} invalid).",
            unique.size(),
            target.unlocalizedName,
            recipes.size(),
            invalid);
    }

    private static boolean convertContainers(ItemStack[] stacks, List<ItemStack> items, List<FluidStack> fluids) {
        for (ItemStack stack : stacks) {
            if (stack == null) return false;
            FluidStack fluid = GTUtility.getFluidForFilledItem(stack, true);
            if (fluid != null) {
                fluid.amount *= stack.stackSize;
                fluids.add(fluid);
            } else if (!isEmptyCell(stack)) {
                // The GTRecipe constructor may unify or update its item stacks.
                items.add(stack.copy());
            }
        }
        return true;
    }

    private static int[] scaleChances(int[] chances, double multiplier) {
        if (chances == null) {
            return null;
        }

        int[] result = new int[chances.length];

        if (multiplier <= 0) {
            System.arraycopy(chances, 0, result, 0, chances.length);
            return result;
        }

        for (int i = 0; i < chances.length; i++) {
            result[i] = Math.min((int) (chances[i] * multiplier), 10000);
        }

        return result;
    }

    private static boolean isEmptyCell(ItemStack stack) {
        for (ItemStack empty : mEmptyItems) {
            if (GTUtility.areStacksEqual(empty, stack)) return true;
        }
        return false;
    }

    public static boolean isValidForSpaceStation(int dimId) {
        return DimensionManager.getProvider(dimId)
            .getClass()
            .getName()
            .endsWith("Space")
            || DimensionManager.getProvider(dimId)
                .getClass()
                .getName()
                .endsWith("SS")
            || DimensionManager.getProvider(dimId)
                .getClass()
                .getName()
                .contains("SpaceStation")
            || DimensionManager.getProvider(dimId)
                .getClass()
                .getName()
                .contains("WorldProvider");
    }

    public static boolean isValidForMothership(int dimId) {
        return DimensionManager.getProvider(dimId)
            .getClass()
            .getName()
            .contains("Mothership");
    }

    @NotNull
    public static final CheckRecipeResult NOT_IN_SPACE_STATION = SimpleCheckRecipeResult
        .ofFailure("gtnl.not_in_space_station");
}
