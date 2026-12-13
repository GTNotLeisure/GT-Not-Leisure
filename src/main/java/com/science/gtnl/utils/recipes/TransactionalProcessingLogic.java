package com.science.gtnl.utils.recipes;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;

public class TransactionalProcessingLogic extends GTNLProcessingLogic {

    private int[] inputAmounts = new int[0];

    protected boolean requiresInputRollback() {
        return true;
    }

    @Override
    public CalculationResult validateAndCalculateRecipe(@NotNull GTRecipe recipe) {
        if (!requiresInputRollback()) return super.validateAndCalculateRecipe(recipe);

        ItemStack[] items = inputItems;
        FluidStack[] fluids = inputFluids;
        int size = items.length + fluids.length;
        if (inputAmounts.length < size) inputAmounts = new int[size];
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null) inputAmounts[i] = items[i].stackSize;
        }
        for (int i = 0; i < fluids.length; i++) {
            if (fluids[i] != null) inputAmounts[items.length + i] = fluids[i].amount;
        }
        SingleRecipeCheck previousLock = recipeLockableMachine == null ? null
            : recipeLockableMachine.getSingleRecipeCheck();
        boolean committed = false;
        try {
            CalculationResult result = super.validateAndCalculateRecipe(recipe);
            committed = result.checkRecipeResult.wasSuccessful();
            return committed ? result : CalculationResult.ofFailure(result.checkRecipeResult);
        } finally {
            if (!committed) {
                for (int i = 0; i < items.length; i++) {
                    if (items[i] != null) items[i].stackSize = inputAmounts[i];
                }
                for (int i = 0; i < fluids.length; i++) {
                    if (fluids[i] != null) fluids[i].amount = inputAmounts[items.length + i];
                }
                if (recipeLockableMachine != null) recipeLockableMachine.setSingleRecipeCheck(previousLock);
            }
        }
    }
}
