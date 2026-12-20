package com.science.gtnl.common.recipe.gtnl;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.science.gtnl.api.IRecipePool;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.common.recipe.thaumcraft.MachineCraftingRecipe;
import com.science.gtnl.common.recipe.thaumcraft.MachineCraftingRecipe.Ingredient;
import com.science.gtnl.common.recipe.thaumcraft.TCRecipeTools;
import com.science.gtnl.utils.recipes.RecipeBuilder;
import com.science.gtnl.utils.recipes.RecipeInputConflictResolver;

import ggfab.GGItemList;
import ggfab.items.SingleUseTool;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMetadataKey;
import gregtech.api.recipe.metadata.SimpleRecipeMetadataKey;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import thaumcraft.api.aspects.AspectList;

public class ShapedArcaneCraftingRecipes implements IRecipePool {

    public static final RecipeMetadataKey<AspectList> ARCANE_VIS = SimpleRecipeMetadataKey
        .create(AspectList.class, "gtnl_arcane_vis");
    public static final RecipeMetadataKey<String> ARCANE_RESEARCH = SimpleRecipeMetadataKey
        .create(String.class, "gtnl_arcane_research");

    private static final Map<String, GGItemList> SINGLE_USE_TOOLS = createSingleUseToolMap();
    private final Map<String, List<Ingredient>> oreInputs = new HashMap<>();

    private static Map<String, GGItemList> createSingleUseToolMap() {
        Map<String, GGItemList> tools = new HashMap<>();
        for (SingleUseTool tool : SingleUseTool.values()) tools.put(tool.toolDictName.name(), tool.tool);
        tools.put("craftingToolSoftHammer", SingleUseTool.SoftMallet.tool);
        tools.put("craftingSoftHammer", SingleUseTool.SoftMallet.tool);
        return Map.copyOf(tools);
    }

    public static ItemStack getSingleUseTool(String oreName) {
        GGItemList tool = SINGLE_USE_TOOLS.get(oreName);
        return tool == null ? null : tool.get(1);
    }

    @Override
    public void loadRecipes() {
        oreInputs.clear();
        TCRecipeTools.getShapedArcaneCraftingRecipe();
        TCRecipeTools.getShapelessArcaneCraftingRecipe();

        List<PendingRecipe> pending = new ObjectArrayList<>();

        for (TCRecipeTools.ShapedArcaneCraftingRecipe recipe : TCRecipeTools.ShapedAR) {
            collectRecipe(
                pending,
                Arrays.asList(recipe.getInputItems()),
                recipe.getOutput(),
                recipe.getInputAspects(),
                recipe.getResearch());
        }

        for (TCRecipeTools.ShapelessArcaneCraftingRecipe recipe : TCRecipeTools.ShaplessAR) {
            collectRecipe(
                pending,
                recipe.getInputItems(),
                recipe.getOutput(),
                recipe.getInputAspects(),
                recipe.getResearch());
        }

        RecipeInputConflictResolver resolver = new RecipeInputConflictResolver("ShapedArcaneCrafting", false);
        for (PendingRecipe recipe : pending) {
            resolver.add(
                recipe.crafting()
                    .inputs(),
                recipe.crafting()
                    .outputs());
        }
        RecipeInputConflictResolver.Result result = resolver.resolve();

        for (int i = 0; i < pending.size(); i++) {
            if (result.isDuplicate(i)) continue;
            registerRecipe(pending.get(i), result.circuit(i));
        }
    }

    private void collectRecipe(List<PendingRecipe> pending, Iterable<?> inputItems, ItemStack recipeOutput,
        AspectList aspects, String research) {
        if (TCRecipeTools.shouldSkipThaumcraftItem(recipeOutput.getItem())) return;

        List<List<Ingredient>> slots = new ObjectArrayList<>();
        for (Object input : inputItems) {
            if (input == null) continue;
            List<Ingredient> alternatives = convertInput(input);
            if (alternatives.isEmpty()) return;
            slots.add(alternatives);
        }

        for (MachineCraftingRecipe crafting : MachineCraftingRecipe.variants(slots, recipeOutput, null)) {
            pending.add(new PendingRecipe(crafting, aspects, research));
        }
    }

    private void registerRecipe(PendingRecipe recipe, int circuit) {
        RecipeBuilder builder = recipe.crafting()
            .builder()
            .metadata(ARCANE_VIS, TCRecipeTools.copyAspectList(recipe.aspects()))
            .metadata(ARCANE_RESEARCH, recipe.research())
            .duration(
                TCRecipeTools.computeAspectDuration(recipe.aspects(), TCRecipeTools.ARCANE_DURATION_TICKS_PER_ASPECT))
            .eut(TierEU.RECIPE_LV);
        if (circuit > 0) builder.circuit(circuit);
        builder.addTo(GTNLRecipeMaps.IndustrialShapedArcaneCraftingRecipes);
    }

    private List<Ingredient> convertInput(Object input) {
        if (input instanceof ItemStack stack) {
            return stack.getItem() == null ? List.of() : List.of(normalizeInput(stack));
        }
        if (!(input instanceof List<?>candidates) || candidates.isEmpty()) return List.of();

        String oreName = findOreDictionaryName(input);
        if (oreName == null) return convertAlternatives(candidates, null);

        ItemStack tool = getSingleUseTool(oreName);
        if (tool != null) return List.of(new Ingredient(tool));
        return oreInputs.computeIfAbsent(oreName, name -> convertAlternatives(candidates, name));
    }

    private List<Ingredient> convertAlternatives(List<?> candidates, String oreName) {
        List<Ingredient> alternatives = new ObjectArrayList<>();
        Set<ItemId> seen = new HashSet<>();
        for (Object candidate : candidates) {
            if (!(candidate instanceof ItemStack stack) || stack.getItem() == null) continue;
            Ingredient normalized = oreName == null ? normalizeInput(stack) : normalizeOreCandidate(stack);
            if (seen.add(ItemId.createNoCopy((ItemStack) normalized.input()))) alternatives.add(normalized);
        }
        return oreName == null ? alternatives : Ingredient.oreAlternatives(oreName, alternatives);
    }

    private Ingredient normalizeOreCandidate(ItemStack stack) {
        // Ore registrations do not prescribe an ingredient quantity.
        if (stack.stackSize == 0) {
            stack = stack.copy();
            stack.stackSize = 1;
        }
        return TCRecipeTools.arcaneInput(stack);
    }

    private Ingredient normalizeInput(ItemStack stack) {
        if (stack.stackSize != 0) {
            for (int oreId : OreDictionary.getOreIDs(stack)) {
                ItemStack tool = getSingleUseTool(OreDictionary.getOreName(oreId));
                if (tool != null) return new Ingredient(tool);
            }
        }
        return TCRecipeTools.arcaneInput(stack);
    }

    public static String findOreDictionaryName(Object input) {
        if (!(input instanceof Iterable<?>candidates)) return null;

        // Thaumcraft stores Forge's live list in place of the original ore name. Match that
        // exact list, not a shared ore tag that could broaden an explicit set of alternatives.
        for (Object candidate : candidates) {
            if (!(candidate instanceof ItemStack stack) || stack.getItem() == null) continue;

            for (int oreId : OreDictionary.getOreIDs(stack)) {
                String oreName = OreDictionary.getOreName(oreId);
                if (OreDictionary.getOres(oreName, false) == input) {
                    return oreName;
                }
            }
            return null;
        }
        return null;
    }

    private record PendingRecipe(MachineCraftingRecipe crafting, AspectList aspects, String research) {}
}
