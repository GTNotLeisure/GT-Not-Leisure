package com.science.gtnl.mixins.late.aeFluidCraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

import com.glodblock.github.inventory.AEFluidInventory;
import com.glodblock.github.util.DualityFluidInterface;

@Mixin(value = DualityFluidInterface.class, remap = false)
public abstract class MixinDualityFluidInterface {

    @Shadow
    public abstract AEFluidInventory getInternalFluid();

    @ModifyConstant(
        method = { "readConfig", "updateStorage", "injectCraftedItems", "addDrops" },
        constant = @Constant(intValue = 6))
    private int gtnl$fluidSlots(int original) {
        return getInternalFluid().getSlots();
    }
}
