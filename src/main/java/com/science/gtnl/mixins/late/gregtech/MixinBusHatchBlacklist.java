package com.science.gtnl.mixins.late.gregtech;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.science.gtnl.common.machine.hatch.BreelSteamInputBus;
import com.science.gtnl.common.machine.hatch.BreelSteamOutputBus;

import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

@Mixin(targets = { "gregtech.api.enums.HatchElement$4", "gregtech.api.enums.HatchElement$6" }, remap = false)
public abstract class MixinBusHatchBlacklist {

    @ModifyReturnValue(method = "mteBlacklist", at = @At("RETURN"), require = 1)
    private List<Class<? extends IMetaTileEntity>> gtnl$excludeSteamVariant(
        List<Class<? extends IMetaTileEntity>> original) {
        Class<? extends IMetaTileEntity> variant;
        if ((Object) this == HatchElement.InputBus) variant = BreelSteamInputBus.class;
        else if ((Object) this == HatchElement.OutputBus) variant = BreelSteamOutputBus.class;
        else return original;
        if (original.contains(variant)) return original;
        return ImmutableList.<Class<? extends IMetaTileEntity>>builder()
            .addAll(original)
            .add(variant)
            .build();
    }
}
