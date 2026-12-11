package com.science.gtnl.mixins.late.gregtech;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants.NBT;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.science.gtnl.common.nac.NacChatServer;
import com.science.gtnl.common.nac.NacChatTerminal;

import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.common.tileentities.machines.multi.nanochip.MTENanochipAssemblyComplex;

@Mixin(value = MTENanochipAssemblyComplex.class, remap = false)
public abstract class MixinNacChatTerminal extends MTEExtendedPowerMultiBlockBase<MTENanochipAssemblyComplex>
    implements NacChatTerminal {

    @Unique
    private UUID gtnl$chatId;

    protected MixinNacChatTerminal(String name) {
        super(name);
    }

    @Override
    public UUID gtnl$terminalId() {
        if (gtnl$chatId == null) {
            gtnl$chatId = UUID.randomUUID();
            getBaseMetaTileEntity().markDirty();
        }
        return gtnl$chatId;
    }

    @Override
    public void onBlockDestroyed() {
        if (gtnl$chatId != null && getBaseMetaTileEntity().isServerSide())
            NacChatServer.removeTerminal(getBaseMetaTileEntity(), gtnl$chatId);
        super.onBlockDestroyed();
    }

    @Inject(method = "loadNBTData", at = @At("RETURN"))
    private void gtnl$loadChatId(NBTTagCompound data, CallbackInfo ci) {
        if (data.hasKey("gtnlChatIdMost", NBT.TAG_LONG) && data.hasKey("gtnlChatIdLeast", NBT.TAG_LONG))
            gtnl$chatId = new UUID(data.getLong("gtnlChatIdMost"), data.getLong("gtnlChatIdLeast"));
    }

    @Inject(method = "saveNBTData", at = @At("RETURN"))
    private void gtnl$saveChatId(NBTTagCompound data, CallbackInfo ci) {
        if (gtnl$chatId == null) return;
        data.setLong("gtnlChatIdMost", gtnl$chatId.getMostSignificantBits());
        data.setLong("gtnlChatIdLeast", gtnl$chatId.getLeastSignificantBits());
    }
}
