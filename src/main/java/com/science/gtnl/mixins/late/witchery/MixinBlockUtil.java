package com.science.gtnl.mixins.late.witchery;

import net.minecraft.block.Block;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.block.blocks.BlockProjectorStation;

@Pseudo
@Mixin(targets = "com.emoniph.witchery.util.BlockUtil", remap = false)
public abstract class MixinBlockUtil {

    @Inject(
        method = "isImmovableBlock(Lnet/minecraft/block/Block;)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private static void gtnl$keepStation(Block block, CallbackInfoReturnable<Boolean> result) {
        if (block instanceof BlockProjectorStation) result.setReturnValue(true);
    }
}
