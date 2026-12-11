package com.science.gtnl.mixins.late.gregtech;

import org.spongepowered.asm.mixin.Mixin;

import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusInput;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusOutput;

@Mixin(value = HatchElement.class, remap = false)
public abstract class MixinHatchElement implements IHatchElement<MTEMultiBlockBase> {

    @Override
    public boolean matchesHatch(IMetaTileEntity hatch) {
        if ((Object) this == HatchElement.InputBus && hatch instanceof MTEHatchSteamBusInput) return false;
        if ((Object) this == HatchElement.OutputBus && hatch instanceof MTEHatchSteamBusOutput) return false;
        return IHatchElement.super.matchesHatch(hatch);
    }
}
