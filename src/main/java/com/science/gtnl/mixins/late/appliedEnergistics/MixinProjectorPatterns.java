package com.science.gtnl.mixins.late.appliedEnergistics;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.science.gtnl.common.projector.ProjectorCraftService;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.me.cache.CraftingGridCache;

@Mixin(value = CraftingGridCache.class, remap = false)
public abstract class MixinProjectorPatterns implements ICraftingProviderHelper {

    @Shadow
    @Final
    protected IGrid grid;

    @Inject(
        method = "updatePatterns()V",
        at = @At(value = "INVOKE", target = "Lappeng/me/cache/CraftingGridCache;setPatternsFromCraftingMethods()V"),
        require = 1)
    private void gtnl$provideProjectorPatterns(CallbackInfo ci) {
        ProjectorCraftService.provideCrafting(grid, this);
    }
}
