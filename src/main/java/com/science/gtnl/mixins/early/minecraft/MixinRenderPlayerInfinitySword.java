package com.science.gtnl.mixins.early.minecraft;

import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderPlayer;

import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.reavaritia.common.items.InfinitySword;
import com.science.gtnl.config.ReAvaritiaConfig;

@Mixin(RenderPlayer.class)
public class MixinRenderPlayerInfinitySword {

    private static final long ROTATION_PERIOD_NANOS = 200_000_000L;

    @Inject(method = "rotateCorpse(Lnet/minecraft/client/entity/AbstractClientPlayer;FFF)V", at = @At("HEAD"))
    public void gtnl$rotateInfinitySwordPlayer(AbstractClientPlayer player, float age, float yaw, float partialTicks,
        CallbackInfo ci) {
        if (!ReAvaritiaConfig.infinity_sword.enableSpecialRender || !InfinitySword.isHoldingInfinitySword(player))
            return;

        // The renderer has already translated to this player's position and owns the matrix scope.
        double phase = (System.nanoTime() % ROTATION_PERIOD_NANOS) / (double) ROTATION_PERIOD_NANOS;
        GL11.glRotatef((float) (phase * 360.0D), 0.0F, 1.0F, 0.0F);
    }
}
