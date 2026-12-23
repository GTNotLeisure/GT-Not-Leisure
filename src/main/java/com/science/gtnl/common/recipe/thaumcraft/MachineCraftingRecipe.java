package com.science.gtnl.common.recipe.thaumcraft;

import java.util.List;
import java.util.function.UnaryOperator;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.utils.recipes.RecipeBuilder;
import com.science.gtnl.utils.recipes.RecipeItemTransformer;

import gregtech.api.objects.OreDictItemStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public record MachineCraftingRecipe(Object[] inputs, ItemStack[] outputs, RecipeItemTransformer transformer) {

    public record Ingredient(Object input, ItemStack remainder, UnaryOperator<ItemStack> remainderFactory) {

        public Ingredient(Object input) {
            this(input, null, null);
        }

        public static Ingredient resolve(ItemStack input, boolean arcane) {
            if (input.stackSize <= 0) return new Ingredient(input);

            boolean wildcard = input.getItemDamage() == OreDictionary.WILDCARD_VALUE;
            ItemStack sample = input;
            if (wildcard && input.isItemStackDamageable()) {
                sample = input.copy();
                sample.setItemDamage(0);
            }
            // Hooks can mutate their argument, including its NBT.
            ItemStack unit = sample.copy();
            unit.stackSize = 1;
            ItemStack returned = getRemainder(unit, arcane);
            if (returned == null) return new Ingredient(input);
            if (returned.stackSize == 1 && sample.isItemEqual(returned)
                && ItemStack.areItemStackTagsEqual(sample, returned)) {
                ItemStack reusable = input.copy();
                reusable.stackSize = 0;
                return new Ingredient(reusable);
            }

            int amount = input.stackSize;
            // A worn tool or a partially drained container must keep the actual input's state.
            boolean dynamic = wildcard || sample.getItem() == returned.getItem()
                || sample.hasTagCompound()
                || returned.hasTagCompound()
                || sample.isItemStackDamageable();
            return new Ingredient(
                input,
                scale(returned, amount),
                dynamic ? actual -> scale(getRemainder(actual, arcane), amount) : null);
        }

        private static ItemStack getRemainder(ItemStack unit, boolean arcane) {
            Item item = unit.getItem();
            try {
                // Only the workbench checks hasContainerItem before asking for the remainder.
                if (arcane && !item.hasContainerItem(unit)) return null;
                ItemStack stack = item.getContainerItem(unit);
                if (stack == null || stack.getItem() == null || stack.stackSize <= 0) return null;
                if (stack.isItemStackDamageable() && stack.getItemDamage() > stack.getMaxDamage()) return null;
                return stack.copy();
            } catch (RuntimeException exception) {
                ScienceNotLeisure.LOG.warn("Could not determine the crafting remainder for {}", item, exception);
                return null;
            }
        }

        private static ItemStack scale(ItemStack remainder, int amount) {
            if (remainder != null) remainder.stackSize = Math.multiplyExact(remainder.stackSize, amount);
            return remainder;
        }

        public static List<Ingredient> oreAlternatives(String name, List<Ingredient> candidates) {
            if (candidates.isEmpty()) return List.of();
            Ingredient first = candidates.get(0);
            int amount = ((ItemStack) first.input).stackSize;
            // One ore slot can only describe a single cost and a single fixed return.
            for (Ingredient candidate : candidates) {
                if (candidate.remainderFactory != null || ((ItemStack) candidate.input).stackSize != amount
                    || !ItemStack.areItemStacksEqual(first.remainder, candidate.remainder)) return candidates;
            }
            return List.of(new Ingredient(new OreDictItemStack(name, amount), first.remainder, null));
        }
    }

    public static List<MachineCraftingRecipe> variants(List<List<Ingredient>> slots, ItemStack output,
        RecipeItemTransformer transformer) {
        Ingredient[] selected = new Ingredient[slots.size()];
        int firstChoice = 0;
        while (firstChoice < slots.size() && slots.get(firstChoice)
            .size() == 1) {
            selected[firstChoice] = slots.get(firstChoice)
                .get(0);
            firstChoice++;
        }
        if (firstChoice == slots.size()) return List.of(assemble(selected, output, transformer));
        List<MachineCraftingRecipe> recipes = new ObjectArrayList<>();
        expand(slots, selected, firstChoice, output, transformer, recipes);
        return recipes;
    }

    private static void expand(List<List<Ingredient>> slots, Ingredient[] selected, int index, ItemStack output,
        RecipeItemTransformer transformer, List<MachineCraftingRecipe> recipes) {
        if (index == selected.length) {
            recipes.add(assemble(selected, output, transformer));
            return;
        }
        List<Ingredient> alternatives = slots.get(index);
        int start = 0;
        // Machine inputs are unordered. Repeated ore slots only need combinations, not permutations.
        if (alternatives.size() > 1) {
            for (int previous = index - 1; previous >= 0; previous--) {
                if (slots.get(previous) == alternatives) {
                    start = alternatives.indexOf(selected[previous]);
                    break;
                }
            }
        }
        for (int i = start; i < alternatives.size(); i++) {
            selected[index] = alternatives.get(i);
            expand(slots, selected, index + 1, output, transformer, recipes);
        }
    }

    private static MachineCraftingRecipe assemble(Ingredient[] selected, ItemStack output,
        RecipeItemTransformer transformer) {
        Object[] inputs = new Object[selected.length];
        List<ItemStack> outputs = new ObjectArrayList<>(2);
        outputs.add(output.copy());
        for (int i = 0; i < selected.length; i++) {
            Ingredient ingredient = selected[i];
            inputs[i] = ingredient.input instanceof ItemStack stack ? stack.copy() : ingredient.input;
            if (ingredient.remainder != null && ingredient.remainderFactory == null) {
                addReturn(outputs, ingredient.remainder);
            }
        }
        // Keep dynamic slots separate from the main product and all merged container stacks.
        for (Ingredient ingredient : selected) {
            if (ingredient.remainderFactory == null) continue;
            transformer = new RecipeItemTransformer(
                (ItemStack) ingredient.input,
                ingredient.remainderFactory,
                outputs.size(),
                transformer);
            outputs.add(ingredient.remainder.copy());
        }
        return new MachineCraftingRecipe(inputs, outputs.toArray(new ItemStack[0]), transformer);
    }

    private static void addReturn(List<ItemStack> outputs, ItemStack returned) {
        for (int i = 1; i < outputs.size(); i++) {
            ItemStack existing = outputs.get(i);
            if (existing.isItemEqual(returned) && ItemStack.areItemStackTagsEqual(existing, returned)
                && returned.stackSize <= existing.getMaxStackSize() - existing.stackSize) {
                existing.stackSize += returned.stackSize;
                return;
            }
        }
        outputs.add(returned.copy());
    }

    public RecipeBuilder builder() {
        RecipeBuilder builder = RecipeBuilder.builder()
            .ignoreCollision()
            .clearInvalid()
            .itemInputs(inputs)
            .itemOutputs(outputs);
        if (transformer != null) builder.metadata(RecipeItemTransformer.METADATA_KEY, transformer);
        return builder;
    }
}
