package com.science.gtnl.mixins.late.relocation;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.block.blocks.BlockProjectorStation;

import codechicken.lib.vec.BlockCoord;
import scala.collection.Iterator;
import scala.collection.immutable.Set;

@Pseudo
@Mixin(targets = "mrtjp.relocation.MovementManager2$", remap = false)
public abstract class MixinMovementManager {

    // The relocation manager only checks the destination of each row before writing moving blocks.
    @Inject(method = "tryStartMove", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtnl$checkSources(World world, Set<BlockCoord> blocks, int direction, double speed,
        @Coerce Object callback, CallbackInfoReturnable<Boolean> result) {
        Iterator<BlockCoord> positions = blocks.iterator();
        while (positions.hasNext()) {
            BlockCoord pos = positions.next();
            if (world.getBlock(pos.x, pos.y, pos.z) instanceof BlockProjectorStation) {
                result.setReturnValue(false);
                return;
            }
        }
    }
}
