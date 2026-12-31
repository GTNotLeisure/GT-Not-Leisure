package com.science.gtnl.mixins.late.gregtech;

import java.util.List;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.science.gtnl.common.projector.ProjectorSimulationWorld;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.structure.error.StructureError;

@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class MixinMTEMultiBlockBaseSimulated {

    @WrapOperation(
        method = "checkStructure",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;Ljava/util/List;)V"))
    private void gtnl$keepSimulatedBlocks(MTEMultiBlockBase machine, IGregTechTileEntity base, ItemStack stack,
        List<StructureError> errors, Operation<Void> original) {
        if (base.getWorld() instanceof ProjectorSimulationWorld simulated)
            simulated.keepingBlocks(() -> original.call(machine, base, stack, errors));
        else original.call(machine, base, stack, errors);
    }
}
