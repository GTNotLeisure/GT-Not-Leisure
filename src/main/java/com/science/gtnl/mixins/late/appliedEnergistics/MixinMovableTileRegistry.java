package com.science.gtnl.mixins.late.appliedEnergistics;

import net.minecraft.tileentity.TileEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;

import appeng.core.features.registries.MovableTileRegistry;

@Mixin(value = MovableTileRegistry.class, remap = false)
public abstract class MixinMovableTileRegistry {

    // CachedPlane detaches whitelisted AEBaseTiles before consulting the block blacklist.
    @Inject(method = "askToMove", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtnl$keepStationPort(TileEntity tile, CallbackInfoReturnable<Boolean> result) {
        if (tile instanceof TileEntityProjectorStation) result.setReturnValue(false);
    }
}
