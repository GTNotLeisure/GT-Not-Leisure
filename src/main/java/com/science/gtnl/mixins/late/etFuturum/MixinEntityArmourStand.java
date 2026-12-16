package com.science.gtnl.mixins.late.etFuturum;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import ganymedes01.etfuturum.entities.EntityArmourStand;

/**
 * <a href="https://github.com/GTNewHorizons/Et-Futurum-Requiem/pull/158">GTNewHorizons/Et-Futurum-Requiem#158</a>
 */
@Deprecated
@Mixin(value = EntityArmourStand.class, remap = false)
public abstract class MixinEntityArmourStand extends EntityLiving {

    public MixinEntityArmourStand(World p_i1595_1_) {
        super(p_i1595_1_);
    }

    @Inject(
        method = "interact(Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/util/Vec3;)Z",
        at = @At(value = "HEAD"),
        cancellable = true)
    private void gtnl$quickSwap(EntityPlayer player, Vec3 hitPos, CallbackInfoReturnable<Boolean> cir) {
        if (!worldObj.isRemote) {
            if (player.isSneaking()) {
                for (int slot = 1; slot <= 4; slot++) {
                    ItemStack standArmor = getEquipmentInSlot(slot);
                    if (standArmor != null && standArmor.getItem() != null
                        && (standArmor.stackSize != 1 || !standArmor.getItem()
                            .isValidArmor(standArmor, 4 - slot, player))) {
                        continue;
                    }
                    this.setCurrentItemOrArmor(slot, player.getEquipmentInSlot(slot));
                    player.setCurrentItemOrArmor(slot, standArmor);
                }
                cir.setReturnValue(true);
                cir.cancel();
            }
        }
    }
}
