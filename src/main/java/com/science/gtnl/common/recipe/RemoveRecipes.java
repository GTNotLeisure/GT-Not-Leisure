package com.science.gtnl.common.recipe;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.config.DebugConfig;

import bartworks.API.recipe.BartWorksRecipeMaps;
import bartworks.system.material.WerkstoffLoader;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.recipe.RecipeMapBackend;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class RemoveRecipes {

    public static void removeRecipes() {
        bufferMap = new HashMap<>();
        final long timeStart = System.currentTimeMillis();

        ItemStack europium = GTOreDictUnificator.get(OrePrefixes.dust, Materials.Europium, 1);
        ItemStack scrapSeed = ItemList.Netherite_Scrap_Seed.get(1);
        removeMatching("Alloy Blast Smelter", RecipeMaps.alloyBlastSmelterRecipes.getBackend(), inputs(europium));
        removeMatching(
            "Autoclave",
            RecipeMaps.autoclaveRecipes.getBackend(),
            outputs(
                ItemList.Circuit_Wafer_Bioware.get(1),
                scrapSeed,
                GTOreDictUnificator.get(OrePrefixes.shard, Materials.Prismarine, 1)));
        removeMatching(
            "Forming Press",
            RecipeMaps.formingPressRecipes.getBackend(),
            outputs(ItemList.Optical_Cpu_Containment_Housing.get(1)));
        removeMatching(
            "Blast Furnace",
            RecipeMaps.blastFurnaceRecipes.getBackend(),
            outputs(GTOreDictUnificator.get(OrePrefixes.ingot, Materials.Europium, 1)));
        removeMatching(
            "Vacuum Furnace",
            RecipeMaps.vacuumFurnaceRecipes.getBackend(),
            outputs(
                WerkstoffLoader.PTMetallicPowder.get(OrePrefixes.dust, 1),
                europium,
                GTOreDictUnificator.get(OrePrefixes.dust, Materials.Promethium, 1)));
        removeMatching(
            "Chemical Plant",
            RecipeMaps.chemicalPlantRecipes.getBackend(),
            outputs(ItemList.Prismarine_Precipitate.get(1)));
        removeMatching(
            "Vacuum Freezer",
            RecipeMaps.vacuumFreezerRecipes.getBackend(),
            fluidOutputs(Materials.NetherSemiFluid.getFluid(1), Materials.PrismaticAcid.getFluid(1)));
        removeMatching(
            "Chemical Bath",
            RecipeMaps.chemicalBathRecipes.getBackend(),
            outputs(scrapSeed).or(inputs(ItemList.Hot_Netherite_Scrap.get(1))));

        var waste = fluidOutputs(Materials.RichNetherWaste.getFluid(1));
        removeMatching("Mixer", RecipeMaps.mixerRecipes.getBackend(), waste);
        removeMatching("Multiblock Mixer", RecipeMaps.mixerNonCellRecipes.getBackend(), waste);

        var circuits = outputs(
            ItemList.Circuit_Crystalprocessor.get(1),
            ItemList.Circuit_Crystalcomputer.get(1),
            ItemList.Circuit_Ultimatecrystalcomputer.get(1),
            ItemList.Circuit_Crystalmainframe.get(1),
            ItemList.Circuit_Bioprocessor.get(1),
            ItemList.Circuit_Biowarecomputer.get(1),
            ItemList.Circuit_OpticalProcessor.get(1),
            ItemList.Circuit_Neuroprocessor.get(1),
            ItemList.Circuit_Wetwarecomputer.get(1),
            ItemList.Circuit_Wetwaresupercomputer.get(1));
        removeMatching("Circuit Assembler", RecipeMaps.circuitAssemblerRecipes.getBackend(), circuits);
        removeMatching("Circuit Assembly Line", BartWorksRecipeMaps.circuitAssemblyLineRecipes.getBackend(), circuits);

        removeRecipeByOutputDelayed(ItemList.Machine_EV_LightningRod.get(1));
        removeRecipeByOutputDelayed(ItemList.Machine_IV_LightningRod.get(1));

        flushBuffer();
        bufferMap = null;
        final long timeToLoad = System.currentTimeMillis() - timeStart;
        ScienceNotLeisure.LOG.info("Recipes removal took {} ms.", timeToLoad);
    }

    private static void removeMatching(String name, RecipeMapBackend backend, Predicate<GTRecipe> matches) {
        var removed = new ObjectOpenHashSet<GTRecipe>();
        for (var recipe : backend.getAllRecipes()) {
            if (matches.test(recipe)) removed.add(recipe);
        }
        // Even an empty removal rebuilds all GT lookup structures.
        if (!removed.isEmpty()) backend.removeRecipes(removed);
        if (DebugConfig.enableDebugMode) ScienceNotLeisure.LOG.info("Removed {} recipes from {}", removed.size(), name);
    }

    private static Predicate<GTRecipe> inputs(ItemStack... targets) {
        return recipe -> matchesItem(recipe.mInputs, targets);
    }

    private static Predicate<GTRecipe> outputs(ItemStack... targets) {
        return recipe -> matchesItem(recipe.mOutputs, targets);
    }

    private static boolean matchesItem(ItemStack[] stacks, ItemStack[] targets) {
        for (var stack : stacks) {
            if (stack == null) continue;
            for (var target : targets) {
                if (stack.isItemEqual(target)) return true;
            }
        }
        return false;
    }

    private static Predicate<GTRecipe> fluidOutputs(FluidStack... targets) {
        return recipe -> {
            for (var stack : recipe.mFluidOutputs) {
                if (stack == null) continue;
                for (var target : targets) {
                    if (stack.isFluidEqual(target)) return true;
                }
            }
            return false;
        };
    }

    public static void removeRecipeByOutputDelayed(Object aOutput) {
        if (aOutput == null) return;
        addToBuffer(getItemsHashed(aOutput, false), r -> true);
    }

    public static void removeRecipeShapelessDelayed(Object aOutput, Object... aRecipe) {
        if (aOutput == null) return;
        List<Object> aRecipeList = new ObjectArrayList<>(Arrays.asList(aRecipe));
        addToBuffer(getItemsHashed(aOutput, false), r -> {
            if (!(r instanceof ShapelessOreRecipe) && !(r instanceof ShapelessRecipes)) return false;
            if (aRecipeList.isEmpty()) return true;
            @SuppressWarnings("unchecked")
            List<Object> recipe = new ObjectArrayList<>(aRecipeList);
            List<?> rInputs = (r instanceof ShapelessOreRecipe ? ((ShapelessOreRecipe) r).getInput()
                : ((ShapelessRecipes) r).recipeItems);
            for (Object rInput : rInputs) {
                HashSet<ItemId> rInputHashed;
                HashSet<ItemId> rInputHashedNoWildcard;
                try {
                    rInputHashed = getItemsHashed(rInput, true);
                    rInputHashedNoWildcard = getItemsHashed(rInput, false);
                } catch (Exception ex) {
                    return false;
                }
                boolean found = false;
                for (Iterator<Object> iterator = recipe.iterator(); iterator.hasNext();) {
                    Object o = iterator.next();
                    for (ItemId id : getItemsHashed(o, false)) {
                        if (rInputHashed.contains(id)) {
                            found = true;
                            iterator.remove();
                            break;
                        }
                    }
                    if (!found) {
                        for (ItemId id : getItemsHashed(o, true)) {
                            if (rInputHashedNoWildcard.contains(id)) {
                                found = true;
                                iterator.remove();
                                break;
                            }
                        }
                    }
                    if (found) break;
                }
                if (!found) return false;
            }
            return recipe.isEmpty();
        });
    }

    public static HashMap<ItemId, List<Function<IRecipe, Boolean>>> bufferMap;

    public static void addToBuffer(HashSet<ItemId> outputs, Function<IRecipe, Boolean> whenToRemove) {
        for (ItemId output : outputs) {
            bufferMap.computeIfAbsent(output, o -> new ObjectArrayList<>())
                .add(whenToRemove);
        }
    }

    public static HashSet<ItemId> getItemsHashed(Object item, boolean includeWildcardVariants) {
        HashSet<ItemId> hashedItems = new HashSet<>();
        if (item instanceof ItemStack stack) {
            addStackKeys(hashedItems, stack, includeWildcardVariants);
        } else if (item instanceof String oreName) {
            for (var stack : OreDictionary.getOres(oreName)) {
                hashedItems.add(ItemId.createNoCopy(stack));
                if (includeWildcardVariants) hashedItems.add(ItemId.createAsWildcard(stack));
            }
        } else if (item instanceof List<?>stacks) {
            for (Object stack : stacks) addStackKeys(hashedItems, (ItemStack) stack, includeWildcardVariants);
        } else throw new IllegalArgumentException("Invalid input " + item);
        return hashedItems;
    }

    private static void addStackKeys(HashSet<ItemId> keys, ItemStack stack, boolean includeWildcard) {
        keys.add(ItemId.createWithoutNBT(stack));
        if (includeWildcard) keys.add(ItemId.createAsWildcardWithoutNBT(stack));
    }

    private static boolean matchesRemoval(ItemId key, IRecipe recipe) {
        var rules = bufferMap.get(key);
        if (rules == null) return false;
        for (var rule : rules) {
            if (rule.apply(recipe)) return true;
        }
        return false;
    }

    public static void flushBuffer() {
        final List<IRecipe> list = (List<IRecipe>) CraftingManager.getInstance()
            .getRecipeList();
        int i = list.size();
        list.removeIf(r -> {
            ItemStack output = r.getRecipeOutput();
            if (output == null) return false;
            if (output.getItem() == null) {
                ScienceNotLeisure.LOG.warn("Someone is adding recipes with null items!");
                return true;
            }
            var key = ItemId.createWithoutNBT(output);
            if (matchesRemoval(key, r)) return true;
            return key.getItemMeta() != OreDictionary.WILDCARD_VALUE
                && matchesRemoval(ItemId.createAsWildcardWithoutNBT(output), r);
        });
        ScienceNotLeisure.LOG.info("Removed {} recipes!", i - list.size());
    }

}
