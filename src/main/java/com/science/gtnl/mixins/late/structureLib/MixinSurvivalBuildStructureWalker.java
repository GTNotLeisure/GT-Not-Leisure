package com.science.gtnl.mixins.late.structureLib;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.PlaceResult;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.science.gtnl.common.projector.ProjectorSimulationWorld;

@Mixin(targets = "com.gtnewhorizon.structurelib.structure.SurvivalBuildStructureWalker", remap = false)
public abstract class MixinSurvivalBuildStructureWalker {

    @Shadow
    private int built;

    @Inject(method = "visit", at = @At("HEAD"), cancellable = true)
    private void gtnl$passStanding(IStructureElement<?> element, World world, int x, int y, int z, int a, int b, int c,
        CallbackInfoReturnable<Boolean> cir) {
        if (!(world instanceof ProjectorSimulationWorld simulated) || !simulated.walk.isWalking()) return;
        if (simulated.walk.passes(element, x, y, z)) {
            cir.setReturnValue(true);
        } else if (!simulated.walk.visits(element, x, y, z)) {
            // GT checks the whole structure after a round that says it placed something.
            built = 0;
            cir.setReturnValue(false);
        }
    }

    @ModifyExpressionValue(
        method = "visit",
        at = @At(
            value = "INVOKE",
            target = "Lcom/gtnewhorizon/structurelib/structure/IStructureElement;survivalPlaceBlock(Ljava/lang/Object;Lnet/minecraft/world/World;IIILnet/minecraft/item/ItemStack;Lcom/gtnewhorizon/structurelib/structure/AutoPlaceEnvironment;)Lcom/gtnewhorizon/structurelib/structure/IStructureElement$PlaceResult;"))
    private PlaceResult gtnl$rememberStanding(PlaceResult result, IStructureElement<?> element, World world, int x,
        int y, int z) {
        if (world instanceof ProjectorSimulationWorld simulated && simulated.walk.isWalking())
            simulated.walk.visited(element, x, y, z, result);
        return result;
    }
}
