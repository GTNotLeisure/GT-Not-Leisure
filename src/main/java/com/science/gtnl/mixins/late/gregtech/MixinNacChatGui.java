package com.science.gtnl.mixins.late.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.science.gtnl.client.nac.NacChatPanel;
import com.science.gtnl.common.nac.NacChatSync;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.NacChatConfig;

import gregtech.common.gui.modularui.multiblock.MTENanochipAssemblyComplexGui;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.multi.nanochip.MTENanochipAssemblyComplex;

@Mixin(value = MTENanochipAssemblyComplexGui.class, remap = false)
public abstract class MixinNacChatGui extends MTEMultiBlockBaseGui<MTENanochipAssemblyComplex> {

    public MixinNacChatGui(MTENanochipAssemblyComplex machine) {
        super(machine);
    }

    @Inject(method = "registerSyncValues", at = @At("TAIL"))
    private void gtnl$registerChat(PanelSyncManager sync, CallbackInfo ci) {
        if (!NacChatConfig.enabled) return;
        sync.syncValue("gtnlNacChat", new NacChatSync(multiblock.getBaseMetaTileEntity()));
    }

    @Inject(method = "createTalkTextField", at = @At("RETURN"), cancellable = true)
    private void gtnl$createChat(ModularPanel parent, PanelSyncManager sync, CallbackInfoReturnable<IWidget> cir) {
        if (NacChatConfig.enabled && sync.isClient() && ClientConfig.enableNacChat) cir.setReturnValue(
            NacChatPanel.entry(parent, cir.getReturnValue(), sync.findSyncHandler("gtnlNacChat", NacChatSync.class)));
    }
}
