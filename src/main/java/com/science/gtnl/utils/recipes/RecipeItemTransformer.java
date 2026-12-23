package com.science.gtnl.utils.recipes;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import gregtech.api.recipe.RecipeMetadataKey;
import gregtech.api.recipe.metadata.SimpleRecipeMetadataKey;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class RecipeItemTransformer {

    public static final RecipeMetadataKey<RecipeItemTransformer> METADATA_KEY = SimpleRecipeMetadataKey
        .create(RecipeItemTransformer.class, "gtnl_item_transformer");

    private final ItemStack input;
    private final UnaryOperator<ItemStack> outputFactory;
    private final int outputIndex;
    private final RecipeItemTransformer next;

    public RecipeItemTransformer(ItemStack input, UnaryOperator<ItemStack> outputFactory) {
        this(input, outputFactory, 0, null);
    }

    public RecipeItemTransformer(ItemStack input, UnaryOperator<ItemStack> outputFactory, int outputIndex,
        @Nullable RecipeItemTransformer next) {
        this.input = Objects.requireNonNull(input)
            .copy();
        this.outputFactory = Objects.requireNonNull(outputFactory);
        this.outputIndex = outputIndex;
        this.next = next;
    }

    @Nullable
    public Binding bind(GTRecipe recipe, ItemStack[] inputs, Predicate<ItemStack[]> acceptsInputs) {
        GTRecipe boundRecipe = recipe.copy();
        for (RecipeItemTransformer step = this; step != null; step = step.next) {
            inputs = step.bindOutput(boundRecipe, inputs, acceptsInputs);
            if (inputs == null) return null;
        }
        return new Binding(boundRecipe, inputs);
    }

    @Nullable
    private ItemStack[] bindOutput(GTRecipe recipe, ItemStack[] inputs, Predicate<ItemStack[]> acceptsInputs) {
        for (ItemStack candidate : inputs) {
            if (candidate == null || candidate.stackSize <= 0 || !matchesInput(candidate)) continue;

            ItemStack[] groupedInputs = collectInputs(inputs, candidate);
            if (!acceptsInputs.test(groupedInputs)) continue;

            ItemStack unit = candidate.copy();
            unit.stackSize = 1;
            ItemStack output = outputFactory.apply(unit);
            // The primary product is mandatory, but a tool may break on its last use.
            if (output == null || output.getItem() == null || output.stackSize <= 0) {
                if (outputIndex == 0) continue;
                recipe.mOutputs[outputIndex] = null;
            } else {
                recipe.mOutputs[outputIndex] = output.copy();
            }
            return groupedInputs;
        }
        return null;
    }

    private ItemStack[] collectInputs(ItemStack[] inputs, ItemStack selected) {
        List<ItemStack> grouped = null;
        for (int i = 0; i < inputs.length; i++) {
            ItemStack stack = inputs[i];
            if (stack == null
                || (stack != selected && matchesInput(stack) && !GTUtility.areStacksEqual(stack, selected, false))) {
                if (grouped == null) {
                    grouped = new ObjectArrayList<>(inputs.length);
                    for (int j = 0; j < i; j++) grouped.add(inputs[j]);
                }
            } else if (grouped != null) {
                grouped.add(stack);
            }
        }
        return grouped == null ? inputs : grouped.toArray(new ItemStack[0]);
    }

    private boolean matchesInput(ItemStack stack) {
        return GTUtility.areStacksEqual(input, stack, true);
    }

    public record Binding(GTRecipe recipe, ItemStack[] inputs) {}
}
