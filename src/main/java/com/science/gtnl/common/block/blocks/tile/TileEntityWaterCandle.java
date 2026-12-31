package com.science.gtnl.common.block.blocks.tile;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.PotionEffect;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

import com.science.gtnl.loader.EffectLoader;

public class TileEntityWaterCandle extends TileEntity {

    @Override
    public void updateEntity() {
        if (worldObj.isRemote || worldObj.playerEntities.isEmpty()) return;

        AxisAlignedBB bounds = AxisAlignedBB
            .getBoundingBox(xCoord - 64, yCoord - 64, zCoord - 64, xCoord + 64, yCoord + 64, zCoord + 64);
        for (Object entity : worldObj.playerEntities) {
            if (entity instanceof EntityPlayer player && player.addedToChunk
                && !player.isDead
                && player.dimension == worldObj.provider.dimensionId
                && player.boundingBox.intersectsWith(bounds)
                && player.getDistance(xCoord, yCoord, zCoord) <= 64.0D) {
                player.addPotionEffect(new PotionEffect(EffectLoader.battle.id, 20, 2));
            }
        }
    }
}
