package com.science.gtnl.mixins.late.gregtech;

import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.science.gtnl.compat.waila.MachineOutputWaila;

import io.netty.buffer.ByteBuf;
import mcp.mobius.waila.network.Message0x02TENBTData;
import mcp.mobius.waila.network.WailaPacketHandler;

@Mixin(value = Message0x02TENBTData.class, remap = false)
public abstract class MixinMachineOutputPacket {

    @Unique
    private static final int GTNL_MAX_BYTES = 22 * 1024;

    @WrapOperation(
        method = "encodeInto",
        at = @At(
            value = "INVOKE",
            target = "Lmcp/mobius/waila/network/WailaPacketHandler;writeNBT(Lio/netty/buffer/ByteBuf;Lnet/minecraft/nbt/NBTTagCompound;)V"),
        require = 1)
    private void gtnl$limitMachinePreview(WailaPacketHandler handler, ByteBuf buffer, NBTTagCompound tag,
        Operation<Void> original) {
        int start = buffer.writerIndex();
        original.call(handler, buffer, tag);
        if (buffer.writerIndex() <= GTNL_MAX_BYTES || !MachineOutputWaila.hasPreview(tag)) return;

        // Retry only oversized machine packets, keeping the Waila header and other providers when possible.
        buffer.writerIndex(start);
        original.call(handler, buffer, MachineOutputWaila.withoutPreviews(tag));
        if (buffer.writerIndex() <= GTNL_MAX_BYTES) return;
        buffer.writerIndex(start);
        original.call(handler, buffer, MachineOutputWaila.progressOnly(tag));
    }
}
