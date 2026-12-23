package com.science.gtnl.common.gui.recipe;

import java.util.List;

import javax.annotation.ParametersAreNonnullByDefault;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.common.recipe.gtnl.CrucibleCraftingRecipes;
import com.science.gtnl.common.recipe.gtnl.InfusionCraftingRecipes;
import com.science.gtnl.common.recipe.gtnl.ShapedArcaneCraftingRecipes;
import com.science.gtnl.common.recipe.thaumcraft.TCRecipeTools;

import codechicken.nei.PositionedStack;
import gregtech.api.recipe.BasicUIPropertiesBuilder;
import gregtech.api.recipe.NEIRecipePropertiesBuilder;
import gregtech.api.util.MethodsReturnNonnullByDefault;
import gregtech.nei.GTNEIDefaultHandler;
import thaumcraft.api.aspects.AspectList;

@ParametersAreNonnullByDefault
@MethodsReturnNonnullByDefault
public class IndustrialInfusionCraftingRecipesFrontend extends GTNLRecipeFrontend {

    private static final int SLOT_PITCH = 18;
    private static final int CRAFTING_TOP = 12;
    private static final int NEI_WINDOW_OFFSET_X = -5;
    private static final int NEI_WINDOW_OFFSET_Y = -11;
    private static final int SLOT_INSET = 1;
    private final int itemRowCount;

    public IndustrialInfusionCraftingRecipesFrontend(BasicUIPropertiesBuilder uiPropertiesBuilder,
        NEIRecipePropertiesBuilder neiPropertiesBuilder) {
        super(uiPropertiesBuilder, neiPropertiesBuilder);
        this.itemRowCount = getItemRowCount();
    }

    @Override
    protected NEIRecipePropertiesBuilder modifyNEIProperties(NEIRecipePropertiesBuilder neiPropertiesBuilder) {
        int itemAreaHeight = itemTop() + getItemRowCount() * SLOT_PITCH;
        int aspectAreaHeight = isCrucible() ? 40 : (isArcane() ? 1 : 2) * SLOT_PITCH + 4;
        return neiPropertiesBuilder.recipeBackgroundSize(size(170, itemAreaHeight + aspectAreaHeight));
    }

    private boolean isCrucible() {
        return uiProperties.maxItemInputs == 2;
    }

    private boolean isArcane() {
        return uiProperties.maxItemInputs == 9 || uiProperties.maxItemInputs == 10;
    }

    private int itemTop() {
        return isCrucible() ? 8 : CRAFTING_TOP;
    }

    private int columns() {
        return isArcane() ? 3 : 4;
    }

    private int getItemRowCount() {
        int items = Math.max(uiProperties.maxItemInputs, uiProperties.maxItemOutputs);
        return (items + columns() - 1) / columns();
    }

    @Nullable
    @Override
    protected Slot progressOffset() {
        return isCrucible() ? new Slot(15, 10) : null;
    }

    @Override
    protected List<Slot> itemInputSlots(int itemInputCount) {
        return grid(itemInputCount, isArcane() ? 15 : 6, itemTop(), columns());
    }

    @Override
    protected List<Slot> itemOutputSlots(int itemOutputCount) {
        if (isCrucible()) return grid(itemOutputCount, 125, 45, 5);
        return grid(itemOutputCount, isArcane() ? 107 : 98, itemTop(), columns());
    }

    @Override
    protected Slot specialItemSlot() {
        return new Slot(125, 75);
    }

    @Override
    protected Slot logoSlot() {
        if (isCrucible()) return super.logoSlot();
        int x = uiProperties.progressBarPos.x + (uiProperties.progressBarSize.width - SLOT_PITCH) / 2;
        return new Slot(x, uiProperties.progressBarPos.y + uiProperties.progressBarSize.height);
    }

    @Override
    public void prepareRecipe(GTNEIDefaultHandler.CachedDefaultRecipe neiCachedRecipe) {
        super.prepareRecipe(neiCachedRecipe);

        AspectList aspects = neiCachedRecipe.mRecipe.getMetadata(ShapedArcaneCraftingRecipes.ARCANE_VIS);
        if (aspects == null) aspects = neiCachedRecipe.mRecipe.getMetadata(InfusionCraftingRecipes.INFUSION_ASPECTS);
        if (aspects == null) aspects = neiCachedRecipe.mRecipe.getMetadata(CrucibleCraftingRecipes.CRUCIBLE_ASPECTS);
        if (aspects == null || aspects.size() == 0) return;

        int aspectXOrigin = isCrucible() ? 5 : 6 + NEI_WINDOW_OFFSET_X + SLOT_INSET;
        int aspectYOrigin = itemTop() + itemRowCount * SLOT_PITCH
            + (isCrucible() ? 4 : NEI_WINDOW_OFFSET_Y + SLOT_INSET);
        ItemStack[] aspectStacks = TCRecipeTools.createAspectDisplayStacks(aspects);
        int columns = isCrucible() ? 10 : 9;
        int spacing = isCrucible() ? 16 : SLOT_PITCH;
        for (int i = 0; i < aspectStacks.length; i++) {
            ItemStack stack = aspectStacks[i];
            if (stack == null) continue;

            neiCachedRecipe.mInputs.add(
                new PositionedStack(
                    stack,
                    aspectXOrigin + (i % columns) * spacing,
                    aspectYOrigin + (i / columns) * spacing,
                    false));
        }
    }
}
