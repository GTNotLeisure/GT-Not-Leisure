package com.science.gtnl.mixins.late.gregtech;

import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElement.PlaceResult;
import com.science.gtnl.common.projector.ProjectorSimulationWorld;

@Mixin(targets = "gregtech.api.util.HatchElementBuilder$2", remap = false)
public abstract class MixinHatchElementSimulated {

    @Inject(
        method = "survivalPlaceBlock(Ljava/lang/Object;Lnet/minecraft/world/World;IIILnet/minecraft/item/ItemStack;Lcom/gtnewhorizon/structurelib/structure/AutoPlaceEnvironment;)Lcom/gtnewhorizon/structurelib/structure/IStructureElement$PlaceResult;",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/util/HatchElementBuilder$2;getHatchItemTypeName()Ljava/lang/String;"),
        cancellable = true)
    private void gtnl$skipRejectionMessage(Object context, World world, int x, int y, int z, ItemStack trigger,
        AutoPlaceEnvironment environment, CallbackInfoReturnable<PlaceResult> cir) {
        if (world instanceof ProjectorSimulationWorld) cir.setReturnValue(PlaceResult.REJECT);
    }
}
