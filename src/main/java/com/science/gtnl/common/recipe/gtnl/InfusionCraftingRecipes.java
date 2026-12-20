package com.science.gtnl.common.recipe.gtnl;

import static thaumcraft.common.config.ConfigBlocks.blockCosmeticSolid;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.science.gtnl.api.IRecipePool;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.common.recipe.thaumcraft.MachineCraftingRecipe;
import com.science.gtnl.common.recipe.thaumcraft.MachineCraftingRecipe.Ingredient;
import com.science.gtnl.common.recipe.thaumcraft.TCRecipeTools;
import com.science.gtnl.utils.recipes.RecipeBuilder;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.TierEU;
import gregtech.api.objects.ItemData;
import gregtech.api.recipe.RecipeMetadataKey;
import gregtech.api.recipe.metadata.SimpleRecipeMetadataKey;
import gregtech.api.util.GTOreDictUnificator;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import thaumcraft.api.aspects.AspectList;

public class InfusionCraftingRecipes implements IRecipePool {

    private static final ItemId COSMETIC_SOLID_OUTPUT = ItemId.create(new ItemStack(blockCosmeticSolid));
    public static final RecipeMetadataKey<AspectList> INFUSION_ASPECTS = SimpleRecipeMetadataKey
        .create(AspectList.class, "gtnl_infusion_aspects");

    public static final RecipeMetadataKey<String> INFUSION_RESEARCH = SimpleRecipeMetadataKey
        .create(String.class, "gtnl_infusion_research");

    private static final Set<String> TIERED_GLASS_ORES = Arrays.stream(GTValues.VN)
        .map(tier -> "blockGlass" + tier)
        .collect(Collectors.toSet());
    private static final String PLAIN_PANE_ORE = "paneGlassColorless", ANY_PANE_ORE = "paneGlass";

    private final Map<OreSlot, List<Ingredient>> oreInputs = new HashMap<>();

    private List<MachineCraftingRecipe> convertRecipe(TCRecipeTools.InfusionCraftingRecipe recipe) {
        List<List<Ingredient>> slots = new ObjectArrayList<>();
        slots.add(List.of(recipe.getMachineCenter()));
        for (ItemStack component : recipe.getComponents()) {
            if (component == null) continue;
            Ingredient ingredient = TCRecipeTools.infusionComponent(component, recipe.getOutput());
            ItemStack stack = (ItemStack) ingredient.input();
            String name = stack.stackSize <= 0 || stack.hasTagCompound() ? null : findOreName(stack);
            if (name == null) {
                slots.add(List.of(ingredient));
            } else {
                OreSlot slot = new OreSlot(
                    name,
                    stack.stackSize,
                    TCRecipeTools.PRIMORDIAL_PEARL_RETURN_EXCLUSIONS.contains(ItemId.createNoCopy(recipe.getOutput())));
                slots.add(oreInputs.computeIfAbsent(slot, key -> convertOre(key, recipe.getOutput())));
            }
        }
        return MachineCraftingRecipe.variants(slots, recipe.getOutput(), recipe.getOutputTransformer());
    }

    private List<Ingredient> convertOre(OreSlot slot, ItemStack output) {
        List<Ingredient> candidates = new ObjectArrayList<>();
        for (ItemStack ore : OreDictionary.getOres(slot.name(), false)) {
            if (ore == null || ore.getItem() == null) continue;
            ItemStack stack = ore.copy();
            stack.stackSize = slot.amount();
            candidates.add(TCRecipeTools.infusionComponent(stack, output));
        }
        return Ingredient.oreAlternatives(slot.name(), candidates);
    }

    private record OreSlot(String name, int amount, boolean consumesPearls) {}

    private static String findOreName(ItemStack stack) {
        boolean plainPane = false;
        for (int oreId : OreDictionary.getOreIDs(stack)) {
            String oreName = OreDictionary.getOreName(oreId);
            if (TIERED_GLASS_ORES.contains(oreName)) return oreName;
            plainPane |= PLAIN_PANE_ORE.equals(oreName);
        }
        if (plainPane) return ANY_PANE_ORE;

        ItemData data = GTOreDictUnificator.getAssociation(stack);
        if (data == null || !data.hasValidPrefixMaterialData()) return null;
        String oreName = data.toString();
        return OreDictionary.getOres(oreName, false)
            .isEmpty() ? null : oreName;
    }

    @Override
    public void loadRecipes() {
        oreInputs.clear();
        TCRecipeTools.getInfusionCraftingRecipe();

        for (TCRecipeTools.InfusionCraftingRecipe recipe : TCRecipeTools.ICR) {
            if (TCRecipeTools.shouldSkipThaumcraftItem(
                recipe.getOutput()
                    .getItem()))
                continue;

            int duration = TCRecipeTools
                .computeAspectDuration(recipe.getInputAspects(), TCRecipeTools.INFUSION_DURATION_TICKS_PER_ASPECT);
            for (MachineCraftingRecipe crafting : convertRecipe(recipe)) {
                RecipeBuilder builder = crafting.builder()
                    .metadata(INFUSION_ASPECTS, TCRecipeTools.copyAspectList(recipe.getInputAspects()))
                    .metadata(INFUSION_RESEARCH, recipe.getResearch())
                    .duration(duration)
                    .eut(TierEU.RECIPE_LV);
                if (COSMETIC_SOLID_OUTPUT.equals(ItemId.createNoCopy(recipe.getOutput()))) builder.circuit(11);
                builder.addTo(GTNLRecipeMaps.IndustrialInfusionCraftingRecipes);
            }
        }
    }
}
