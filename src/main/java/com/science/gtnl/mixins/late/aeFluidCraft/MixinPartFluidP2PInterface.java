package com.science.gtnl.mixins.late.aeFluidCraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

import com.glodblock.github.common.parts.PartFluidP2PInterface;
import com.glodblock.github.util.DualityFluidInterface;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.science.gtnl.common.me.dual.IDualInterfaceHost;
import com.science.gtnl.common.me.dual.SuperDualInterfaceSlots;
import com.science.gtnl.common.me.dual.SuperDualityFluidInterface;

import appeng.helpers.IInterfaceHost;
import appeng.me.helpers.AENetworkProxy;

@Mixin(value = PartFluidP2PInterface.class, remap = false)
public abstract class MixinPartFluidP2PInterface {

    @Shadow
    public abstract DualityFluidInterface getDualityFluid();

    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "NEW",
            target = "(Lappeng/me/helpers/AENetworkProxy;Lappeng/helpers/IInterfaceHost;)Lcom/glodblock/github/util/DualityFluidInterface;"))
    private DualityFluidInterface gtnl$createFluidDuality(AENetworkProxy proxy, IInterfaceHost host,
        Operation<DualityFluidInterface> original) {
        return host instanceof IDualInterfaceHost
            ? new SuperDualityFluidInterface(proxy, host, SuperDualInterfaceSlots.FLUID_SLOT_COUNT)
            : original.call(proxy, host);
    }

    @ModifyConstant(method = { "<init>", "setConfig", "setFluidInv" }, constant = @Constant(intValue = 6))
    private int gtnl$fluidSlots(int original) {
        return getDualityFluid().getInternalFluid()
            .getSlots();
    }
}
