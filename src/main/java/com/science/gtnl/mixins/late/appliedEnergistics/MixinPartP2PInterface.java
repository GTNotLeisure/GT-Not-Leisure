package com.science.gtnl.mixins.late.appliedEnergistics;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.science.gtnl.api.mixinHelper.IDualityInterface;
import com.science.gtnl.common.gui.GTNLGuiHandler;
import com.science.gtnl.common.me.ISuperInterfaceHost;

import appeng.core.sync.GuiBridge;
import appeng.helpers.DualityInterface;
import appeng.parts.p2p.PartP2PInterface;
import appeng.parts.p2p.PartP2PTunnel;

@Mixin(value = PartP2PInterface.class, remap = false)
public abstract class MixinPartP2PInterface {

    @Shadow
    public abstract DualityInterface getInterfaceDuality();

    @ModifyConstant(method = "unshareInventory", constant = @Constant(intValue = 9))
    private int gtnl$detachedStorageSize(int original) {
        return this instanceof ISuperInterfaceHost ? ((IDualityInterface) getInterfaceDuality()).getStorageSlots()
            : original;
    }

    @Inject(method = "copyContents", at = @At("RETURN"))
    private void gtnl$movePendingDeliveries(PartP2PTunnel<?> from, CallbackInfo ci) {
        if (!(this instanceof ISuperInterfaceHost) || !(from instanceof ISuperInterfaceHost previous)) return;
        var source = (IDualityInterface) previous.getInterfaceDuality();
        var waiting = source.getWaitingToSend();
        if (waiting != null) {
            ((IDualityInterface) getInterfaceDuality()).setWaitingToSend(waiting);
            source.setWaitingToSend(null);
            getInterfaceDuality().notifyNeighbors();
        }
    }

    @WrapOperation(
        method = "onPartActivate",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/util/Platform;openGUI(Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/tileentity/TileEntity;Lnet/minecraftforge/common/util/ForgeDirection;Lappeng/core/sync/GuiBridge;)V"))
    private void gtnl$openInterfaceGui(EntityPlayer player, TileEntity tile, ForgeDirection side, GuiBridge gui,
        Operation<Void> original) {
        if (this instanceof ISuperInterfaceHost host) {
            if (gui.hasPermissions(tile, tile.xCoord, tile.yCoord, tile.zCoord, side, player)) {
                GTNLGuiHandler.openGui(player, host.getInterfaceGui(), side, tile);
            }
        } else {
            original.call(player, tile, side, gui);
        }
    }
}
