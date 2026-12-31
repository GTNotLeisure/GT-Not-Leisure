package com.science.gtnl.mixins.late.structureLib;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureWalker;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.common.projector.ProjectorSimulationWorld;

@Mixin(value = StructureUtility.class, remap = false)
public abstract class MixinStructureUtility {

    @Inject(method = "iterateV2", at = @At("HEAD"), cancellable = true)
    private static <T> void gtnl$walkOn(IStructureElement<T>[] elements, World world, ExtendedFacing facing, int x,
        int y, int z, int a, int b, int c, IStructureWalker<T> walker, String type,
        CallbackInfoReturnable<Boolean> cir) {
        if (!(world instanceof ProjectorSimulationWorld simulated) || !simulated.walk.isWalking()) return;
        if ("survivalBuild".equals(type))
            cir.setReturnValue(simulated.walk.iterate(elements, facing, x, y, z, a, b, c, walker));
        else if ("placeBlock".equals(type)) cir.setReturnValue(
            simulated.walk.iterate(elements, facing, x, y, z, a, b, c, simulated.walk.trackPlacement(walker)));
        // Checking the growing prefix after every round is quadratic. The finished simulation gets a full check.
        else if (simulated.placed > 250_000) cir.setReturnValue(false);
    }
}
