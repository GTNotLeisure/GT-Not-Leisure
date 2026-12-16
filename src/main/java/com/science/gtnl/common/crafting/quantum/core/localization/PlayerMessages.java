package com.science.gtnl.common.crafting.quantum.core.localization;

public enum PlayerMessages {

    CraftingNoPlan,
    CraftingLocalPlanningLimit,
    CraftingNoNetOutput,
    CraftingTooLong,
    CraftingMissingIngredient,
    CraftingBoundaryExtractionFailed,
    CraftingNoPatternCandidates,
    CraftingRecursiveMissingSuppressed,
    CraftingMissingSuppressed,
    CraftingNoInputCandidate,
    CraftingGridOutputMismatch,
    CraftingGridSearchLimit,
    CraftingGridInsufficientStock,
    CraftingZeroAssemblerBatch,
    CraftingCraftingEventFailed,
    CraftingRecipeEmptyOutput,
    CraftingAmountOverflow,
    CraftingPlanUnbalanced,
    CraftingReplayLimit,
    CraftingRecipeStalled,
    CraftingShortageResolutionLimit;

    public String getTranslationKey() {
        return "gtnl.quantum_crafting.message." + name();
    }
}
