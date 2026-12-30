package com.science.gtnl.common.recipe;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import gregtech.api.objects.GTItemStack;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.api.util.GTUtility;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/** An ordered lookup scoped to a single scanner inventory pass. */
public class AssemblyLineResearch {

    public interface Scanner {

        Stream<? extends RecipeAssemblyLine> gtnl$researchCandidates(ItemStack input,
            Stream<RecipeAssemblyLine> original);
    }

    private final List<? extends RecipeAssemblyLine> recipes;
    private final Set<Item> wildcardItems = new ReferenceOpenHashSet<>();
    private Map<ItemStack, List<RecipeAssemblyLine>> byInput;
    private ItemStack firstInput;

    public AssemblyLineResearch(List<? extends RecipeAssemblyLine> recipes) {
        this.recipes = recipes;
    }

    private List<? extends RecipeAssemblyLine> candidates(ItemStack input) {
        // Small scans often finish on their first input. Build the index only on the next distinct slot.
        if (byInput == null) {
            if (firstInput == null || firstInput == input) {
                firstInput = input;
                return recipes;
            }
            byInput = new Object2ObjectOpenCustomHashMap<>(recipes.size(), GTItemStack.ITEMSTACK_HASH_STRATEGY2);
            for (RecipeAssemblyLine recipe : recipes) {
                ItemStack research = recipe.mResearchItem;
                if (research == null) continue;
                if (Items.feather.getDamage(research) == OreDictionary.WILDCARD_VALUE)
                    wildcardItems.add(research.getItem());
                else byInput.computeIfAbsent(research, key -> new ObjectArrayList<>(1))
                    .add(recipe);
            }
        }
        // An earlier wildcard can take precedence over a later exact match.
        if (Items.feather.getDamage(input) == OreDictionary.WILDCARD_VALUE || wildcardItems.contains(input.getItem()))
            return recipes;
        return byInput.getOrDefault(input, List.of());
    }

    public Stream<? extends RecipeAssemblyLine> matching(ItemStack input, Predicate<ItemStack> acceptsOutput) {
        return candidates(input).stream()
            .filter(
                recipe -> recipe.mOutput != null && GTUtility.areStacksEqual(recipe.mResearchItem, input, true)
                    && recipe.mResearchItem.stackSize <= input.stackSize
                    && acceptsOutput.test(recipe.mOutput));
    }

    public static boolean isRegistered(RecipeMap<?> map, ItemStack input) {
        for (var category : map.getBackend()
            .getRecipeCategoryMap()
            .values()) {
            for (GTRecipe recipe : category) {
                if (recipe.mInputs.length > 0 && GTUtility.areStacksEqual(recipe.mInputs[0], input, true)) return true;
            }
        }
        return false;
    }
}
