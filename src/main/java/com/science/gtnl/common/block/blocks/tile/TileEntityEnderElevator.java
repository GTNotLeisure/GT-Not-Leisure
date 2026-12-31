package com.science.gtnl.common.block.blocks.tile;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;

import com.gtnewhorizon.gtnhlib.blockpos.BlockPos;
import com.science.gtnl.common.block.blocks.BlockEnderElevator;

import lombok.Getter;

public class TileEntityEnderElevator extends TileEntity {

    private static final int RANGE = 64;

    @Getter
    private Block disguiseBlock = null;
    @Getter
    private int disguiseMeta = 0;

    private int cacheX, cacheY, cacheZ;
    private boolean hasCache = false;

    public int cooldown = 0;
    public static int MAX_COOLDOWN = 5;

    @Override
    public void writeToNBT(NBTTagCompound compound) {
        super.writeToNBT(compound);
        if (disguiseBlock != null) {
            compound.setInteger("disguiseId", Block.getIdFromBlock(disguiseBlock));
            compound.setInteger("disguiseMeta", disguiseMeta);
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        super.readFromNBT(compound);
        if (compound.hasKey("disguiseId")) {
            this.disguiseBlock = Block.getBlockById(compound.getInteger("disguiseId"));
            this.disguiseMeta = compound.getInteger("disguiseMeta");
        } else {
            disguiseBlock = null;
            disguiseMeta = 0;
        }
    }

    @Override
    public Packet getDescriptionPacket() {
        NBTTagCompound nbt = new NBTTagCompound();
        writeToNBT(nbt);
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, nbt);
    }

    @Override
    public void updateEntity() {
        if (cooldown > 0) {
            cooldown--;
        }
    }

    public boolean isReady() {
        return cooldown <= 0;
    }

    public void startCooldown() {
        this.cooldown = MAX_COOLDOWN;
        this.markDirty();
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt) {
        readFromNBT(pkt.func_148857_g());
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    public void setDisguise(Block block, int meta) {
        this.disguiseBlock = block;
        this.disguiseMeta = meta;
        markDirty();
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    public void clearDisguise() {
        this.disguiseBlock = null;
        markDirty();
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    public BlockPos findTarget(boolean up, int color, int currentY) {
        if (hasCache && (up ? cacheY > currentY : cacheY < currentY) && isValid(cacheX, cacheY, cacheZ, color)) {
            return new BlockPos(cacheX, cacheY, cacheZ);
        }
        hasCache = false;
        if (up ? currentY >= 255 : currentY <= 0) return null;

        // All elevator variants have a tile. Chunk maps have no defined iteration order.
        int step = up ? 1 : -1;
        int minX = xCoord - RANGE, maxX = xCoord + RANGE;
        int minZ = zCoord - RANGE, maxZ = zCoord + RANGE;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                var chunk = worldObj.getChunkFromChunkCoords(cx, cz);
                for (Object entry : chunk.chunkTileEntityMap.values()) {
                    if (!(entry instanceof TileEntityEnderElevator tile) || tile.isInvalid()) continue;
                    int x = tile.xCoord, y = tile.yCoord, z = tile.zCoord;
                    if (x < minX || x > maxX || z < minZ || z > maxZ || y < 0 || y >= 256) continue;
                    if ((y - currentY) * step <= 0 || !precedesTarget(x, y, z, step)) continue;
                    if (!isValid(x, y, z, color)) continue;
                    cacheX = x;
                    cacheY = y;
                    cacheZ = z;
                    hasCache = true;
                }
            }
            if (hasCache && cacheY == currentY + step) break;
        }
        return hasCache ? new BlockPos(cacheX, cacheY, cacheZ) : null;
    }

    private boolean precedesTarget(int x, int y, int z, int step) {
        if (!hasCache) return true;
        if (y != cacheY) return (y - cacheY) * step < 0;
        return x < cacheX || x == cacheX && z < cacheZ;
    }

    private boolean isValid(int x, int y, int z, int color) {
        Block b = worldObj.getBlock(x, y, z);
        if (!(b instanceof BlockEnderElevator) || worldObj.getBlockMetadata(x, y, z) != color) {
            return false;
        }

        return isSafeToStand(x, y + 1, z) && isSafeToStand(x, y + 2, z);
    }

    private boolean isSafeToStand(int x, int y, int z) {
        Block block = worldObj.getBlock(x, y, z);
        return block.isAir(worldObj, x, y, z) || !block.getMaterial()
            .isSolid();
    }
}
