package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.common.machine.multiblock.PortalToAlfheimExplosion.EXPLOSION;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import com.brandon3055.draconicevolution.common.utils.handlers.IProcess;

public class PortalToAlfheimExplosionTrace implements IProcess {

    private static final int ENTITY_SCAN_HEIGHT = 16;

    private final World world;
    private final int xCoord;
    private final int yCoord;
    private final int zCoord;
    private final float power;
    private boolean isDead = false;

    public PortalToAlfheimExplosionTrace(World world, int x, int y, int z, float power) {
        this.world = world;
        this.xCoord = x;
        this.yCoord = y;
        this.zCoord = z;
        this.power = power;
    }

    @Override
    public void updateProcess() {
        trace(true);
        trace(false);
        isDead = true;
    }

    private void trace(boolean down) {
        int step = down ? -1 : 1;
        float liquidResistance = down ? 5 : 10;
        float energy = power * 20;
        int emptyLayers = 0;
        for (int y = down ? yCoord : yCoord + 1; (down ? y > 0 : y < 255) && energy > 0; y += step) {
            Block block = world.getBlock(xCoord, y, zCoord);
            // Only reuse a negative query. Damage and block changes can move or spawn entities.
            if (emptyLayers == 0 && block == Blocks.air && noEntitiesAhead(y, down)) {
                emptyLayers = ENTITY_SCAN_HEIGHT;
            }
            boolean hit = emptyLayers == 0 && damageEntities(y);

            energy -= block instanceof BlockLiquid ? liquidResistance : block.getExplosionResistance(null);
            // An attack can place a block in previously empty air on the upward pass.
            boolean remove = energy >= 0 && (block != Blocks.air || !down && hit);
            if (remove) {
                world.setBlockToAir(xCoord, y, zCoord);
                emptyLayers = 0;
            } else if (emptyLayers > 0) {
                emptyLayers--;
            }
            energy -= 0.5F + 0.1F * Math.abs(y - yCoord);

            if (down && world.rand.nextInt(20) == 0 && remove) {
                world.setBlock(xCoord, y, zCoord, world.rand.nextInt(3) > 0 ? Blocks.fire : Blocks.flowing_lava);
            }
        }
    }

    private boolean noEntitiesAhead(int y, boolean down) {
        int bottom = down ? y + 1 - ENTITY_SCAN_HEIGHT : y;
        var bounds = AxisAlignedBB
            .getBoundingBox(xCoord, bottom, zCoord, xCoord + 1, bottom + ENTITY_SCAN_HEIGHT, zCoord + 1);
        return world.getEntitiesWithinAABB(Entity.class, bounds)
            .isEmpty();
    }

    private boolean damageEntities(int y) {
        var bounds = AxisAlignedBB.getBoundingBox(xCoord, y, zCoord, xCoord + 1, y + 1, zCoord + 1);
        var entities = world.getEntitiesWithinAABB(Entity.class, bounds);
        for (Entity entity : entities) {
            entity.attackEntityFrom(EXPLOSION, power * 100);
            if (entity instanceof EntityPlayer player) {
                player.setHealth(0.0F);
                player.onDeath(EXPLOSION);
            }
        }
        return !entities.isEmpty();
    }

    @Override
    public boolean isDead() {
        return isDead;
    }
}
