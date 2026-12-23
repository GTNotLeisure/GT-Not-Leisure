package com.science.gtnl.common.recipe.gtnl;

import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import java.util.Arrays;

import net.minecraft.item.ItemStack;

import com.science.gtnl.api.IRecipePool;
import com.science.gtnl.common.material.GTNLMaterials;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.recipes.RecipeBuilder;

import bartworks.system.material.Werkstoff;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility;

public class SteamExtractinatorRecipes implements IRecipePool {

    public RecipeMap<?> SER = GTNLRecipeMaps.SteamExtractinatorRecipes;

    @Override
    public void loadRecipes() {

        addSluice(
            GTNLMaterials.GravelSluice,
            crushed(Materials.Iron, 8, 100),
            crushed(Materials.Copper, 8, 100),
            crushed(Materials.Tin, 8, 100),
            new Drop(Materials.Clay.getDust(8), 100),
            crushed(Materials.Salt, 8, 75),
            crushed(Materials.Coal, 8, 75));

        addSluice(
            GTNLMaterials.SandSluice,
            crushed(Materials.Gold, 8, 75),
            crushed(Materials.Redstone, 8, 100),
            crushed(Materials.Zinc, 8, 100),
            crushed(Materials.Ruby, 8, 50),
            crushed(Materials.Sulfur, 8, 75));

        addSluice(
            GTNLMaterials.ObsidianSluice,
            crushed(Materials.Silver, 8, 100),
            new Drop(Materials.Diamond.getGems(8), 50),
            new Drop(Materials.Emerald.getGems(8), 50),
            crushed(Materials.Gypsum, 1, 100),
            crushed(Materials.Calcite, 1, 100));

        RecipeBuilder.builder()
            .fluidInputs(GTNLMaterials.GemSluice.getFluidOrGas(4000))
            .itemOutputs(
                GTOreDictUnificator.get(OrePrefixes.gemExquisite, Materials.Diamond, 1),
                GTOreDictUnificator.get(OrePrefixes.gemExquisite, Materials.Emerald, 1),
                GTOreDictUnificator.get(OrePrefixes.gemExquisite, Materials.Ruby, 1),
                GTOreDictUnificator.get(OrePrefixes.gemExquisite, Materials.Salt, 1))
            .outputChances(1000, 1000, 1000, 2000)
            .duration(5 * SECONDS)
            .eut(TierEU.RECIPE_LV)
            .addTo(SER);

        addSluice(
            GTNLMaterials.TwilightSluice,
            crushed(Materials.Galena, 8, 100),
            crushed(Materials.Lead, 8, 100),
            crushed(Materials.Cryolite, 8, 50),
            crushed(Materials.Garnierite, 8, 75));

        addSluice(
            GTNLMaterials.SoulSandSluice,
            crushed(Materials.Tetrahedrite, 8, 100),
            crushed(Materials.Copper, 8, 75),
            crushed(Materials.Stibnite, 8, 100),
            crushed(Materials.Saltpeter, 4, 50),
            crushed(Materials.Coal, 4, 50),
            crushed(Materials.Sulfur, 4, 75));

        addSluice(
            GTNLMaterials.NetherrackSluice,
            crushed(Materials.Wulfenite, 8, 75),
            crushed(Materials.Molybdenite, 8, 100),
            crushed(Materials.Molybdenum, 4, 50),
            crushed(Materials.Powellite, 4, 25),
            crushed(Materials.Sulfur, 8, 100),
            crushed(Materials.Redstone, 4, 50));

        addSluice(
            GTNLMaterials.GlowstoneSluice,
            crushed(Materials.Beryllium, 8, 100),
            crushed(Materials.Emerald, 8, 50),
            crushed(Materials.Thorium, 4, 100),
            crushed(Materials.Gold, 4, 25),
            crushed(Materials.Redstone, 4, 50),
            crushed(Materials.NetherQuartz, 8, 75));
    }

    private record Drop(ItemStack stack, int percent) {}

    private static Drop crushed(Materials material, int amount, int percent) {
        return new Drop(GTOreDictUnificator.get(OrePrefixes.crushed, material, amount), percent);
    }

    private void addSluice(Werkstoff sluice, Drop... drops) {
        ItemStack[] outputs = new ItemStack[drops.length];
        int[] chances = new int[drops.length];
        int count = 0;
        for (Drop drop : drops) {
            if (!GTUtility.isStackValid(drop.stack())) continue;
            outputs[count] = drop.stack();
            chances[count] = drop.percent() * 100;
            count++;
        }
        if (count == 0) return;
        if (count < drops.length) {
            outputs = Arrays.copyOf(outputs, count);
            chances = Arrays.copyOf(chances, count);
        }

        RecipeBuilder.builder()
            .fluidInputs(sluice.getFluidOrGas(4000))
            .itemOutputs(outputs, chances)
            .duration(5 * SECONDS)
            .eut(300)
            .addTo(SER);
    }
}
