package com.science.gtnl.mixins.late.appliedEnergistics;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.llamalad7.mixinextras.sugar.Local;
import com.science.gtnl.common.me.SuperInterfaceTunnel;

import appeng.api.config.TunnelType;
import appeng.parts.p2p.PartP2PTunnelME;
import appeng.parts.p2p.PartP2PTunnelNormal;

@Mixin(value = PartP2PTunnelNormal.class, remap = false)
public abstract class MixinPartP2PTunnelNormal {

    @ModifyVariable(
        method = "onPartActivate",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/definitions/IDefinitions;parts()Lappeng/api/definitions/IParts;"),
        ordinal = 1)
    private ItemStack gtnl$selectInterfaceTunnel(ItemStack original, @Local TunnelType type,
        @Local(ordinal = 0) ItemStack held) {
        return type == TunnelType.ME_INTERFACE && (Object) this instanceof PartP2PTunnelME
            ? SuperInterfaceTunnel.resolve(held, original)
            : original;
    }
}
