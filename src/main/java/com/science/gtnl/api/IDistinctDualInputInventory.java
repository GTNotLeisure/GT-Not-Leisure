package com.science.gtnl.api;

import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;

/**
 * Each input array contains only non-null, identity-distinct stacks in consumption order.
 * The caller owns the array, but changes to stack amounts must reach the inventory.
 */
public interface IDistinctDualInputInventory extends IDualInputInventoryWithPattern {
}
