package com.science.gtnl.common.machine.refinery;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import gregtech.api.enums.OrePrefixes;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility.ItemId;

public class RefineryRoutes {

    private static volatile RefineryRoutes current;
    private final Map<ItemId, List<Route>> routes = new LinkedHashMap<>();
    private final Map<ItemId, Integer> order = new HashMap<>();
    private final int centrifugeSize;
    private final int electrolyzerSize;

    public record Route(GTRecipe recipe, int stage, int size, int power, int ticks) {

        public boolean available(RefineryProcess process, long voltage) {
            return process.enabled(stage) && recipe.mEnabled && recipe.mEUt <= voltage;
        }

        private boolean preferableTo(Route other, long amount) {
            long left = amount % size;
            long otherLeft = amount % other.size;
            if (left != otherLeft) return left < otherLeft;
            if (power * ticks != other.power * other.ticks) return power * ticks < other.power * other.ticks;
            return recipe.mEUt < other.recipe.mEUt;
        }
    }

    // GT's getAllRecipes flattens and copies every category. Only do that when building the index.
    private static int count(RecipeMap<?> map) {
        int size = 0;
        for (var group : map.getBackend()
            .getRecipeCategoryMap()
            .values()) size += group.size();
        return size;
    }

    public static RefineryRoutes get() {
        var spin = RecipeMaps.centrifugeNonCellRecipes;
        var cell = RecipeMaps.electrolyzerNonCellRecipes;
        var snapshot = current;
        if (snapshot == null || snapshot.centrifugeSize != count(spin) || snapshot.electrolyzerSize != count(cell)) {
            current = snapshot = new RefineryRoutes(spin.getAllRecipes(), cell.getAllRecipes());
        }
        return snapshot;
    }

    public RefineryRoutes(Collection<GTRecipe> spin, Collection<GTRecipe> cell) {
        centrifugeSize = spin.size();
        electrolyzerSize = cell.size();
        collect(spin, RefineryProcess.CENTRIFUGE, 3, 80);
        collect(cell, RefineryProcess.ELECTROLYZER, 4, 100);
        Set<ItemId> path = new HashSet<>();
        for (ItemId key : routes.keySet()) visit(key, path);
        routes.values()
            .removeIf(List::isEmpty);
    }

    private void collect(Collection<GTRecipe> recipes, int stage, int power, int ticks) {
        for (GTRecipe r : recipes) {
            if (r.mFakeRecipe || !r.mEnabled
                || r.mNeedsEmptyOutput
                || r.mSpecialItems != null
                || r.mSpecialValue != 0
                || r.mEUt < 0
                || r.mInputs.length != 1
                || r.getInputChance(0) != 10000
                || r.mFluidInputs.length != 0
                || !hasProduct(r)) continue;
            ItemStack input = r.mInputs[0];
            if (input == null || input.getItem() == null || input.stackSize <= 0 || !dust(input)) continue;
            routes.computeIfAbsent(ItemId.create(input), ignored -> new ArrayList<>())
                .add(new Route(r, stage, input.stackSize, power, ticks));
        }
    }

    private static boolean hasProduct(GTRecipe recipe) {
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            var stack = recipe.mOutputs[i];
            if (stack != null && stack.getItem() != null && stack.stackSize > 0 && recipe.getOutputChance(i) > 0)
                return true;
        }
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            var stack = recipe.mFluidOutputs[i];
            if (stack != null && stack.getFluid() != null && stack.amount > 0 && recipe.getFluidOutputChance(i) > 0)
                return true;
        }
        return false;
    }

    private static boolean dust(ItemStack stack) {
        var data = GTOreDictUnificator.getAssociation(stack);
        if (data != null && data.mPrefix != null) return data.mPrefix == OrePrefixes.dust;
        for (int id : OreDictionary.getOreIDs(stack)) {
            if (OrePrefixes.getOrePrefix(OreDictionary.getOreName(id)) == OrePrefixes.dust) return true;
        }
        return false;
    }

    // Remove a recipe as a whole if any output leads back to an ancestor.
    private void visit(ItemId key, Set<ItemId> path) {
        if (order.containsKey(key)) return;
        path.add(key);
        var iterator = routes.get(key)
            .iterator();
        while (iterator.hasNext()) {
            for (ItemStack output : iterator.next().recipe.mOutputs) {
                if (output == null || output.getItem() == null || output.stackSize <= 0) continue;
                ItemId child = ItemId.createNoCopy(output);
                if (!routes.containsKey(child)) continue;
                if (path.contains(child)) {
                    iterator.remove();
                    break;
                }
                visit(child, path);
            }
        }
        path.remove(key);
        order.put(key, -order.size());
    }

    public int rank(ItemId key) {
        return order.get(key);
    }

    public Route select(ItemId key, RefineryProcess process, long voltage, long amount) {
        List<Route> options = routes.get(key);
        if (options == null) return null;
        Route best = null;
        for (Route route : options) {
            if (!route.available(process, voltage)) continue;
            if (best == null || route.preferableTo(best, amount)) best = route;
        }
        return best;
    }
}
