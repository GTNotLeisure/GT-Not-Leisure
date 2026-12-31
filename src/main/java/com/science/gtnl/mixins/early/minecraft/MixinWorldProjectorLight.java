package com.science.gtnl.mixins.early.minecraft;

import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.projector.ProjectorLight;

@Mixin(World.class)
public abstract class MixinWorldProjectorLight {

    @Inject(method = "updateLightByType", at = @At("HEAD"), cancellable = true)
    private void gtnl$takeProjectorLight(EnumSkyBlock type, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        if (ProjectorLight.take((World) (Object) this, type, x, y, z)) cir.setReturnValue(true);
    }
}
