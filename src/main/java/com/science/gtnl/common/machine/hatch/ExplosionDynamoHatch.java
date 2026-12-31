package com.science.gtnl.common.machine.hatch;

import java.util.ArrayList;
import java.util.Comparator;

import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class ExplosionDynamoHatch extends MTEHatchDynamo {

    private static final int RADIUS = 10;
    private static final Comparator<BaseMetaTileEntity> ABSORPTION_ORDER = Comparator
        .comparingInt((BaseMetaTileEntity tile) -> tile.xCoord)
        .thenComparingInt(tile -> tile.yCoord)
        .thenComparingInt(tile -> tile.zCoord);

    public ExplosionDynamoHatch(int aID, String aName, String aNameRegional, int aTier) {
        super(aID, aName, aNameRegional, aTier);
    }

    public ExplosionDynamoHatch(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, aDescription, aTextures);
    }

    @Override
    public String getLocalNameKey() {
        if (!hasOwnLocalName()) return super.getLocalNameKey();
        return "gtnl.hatch.explosion_dynamo.name";
    }

    @Override
    public String getLocalName() {
        if (!hasOwnLocalName()) return super.getLocalName();
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("gtnl.hatch.explosion_dynamo.tooltip.0") };
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new ExplosionDynamoHatch(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public long maxEUStore() {
        return Long.MAX_VALUE;
    }

    @Override
    public long maxAmperesOut() {
        return 64;
    }

    public static boolean absorbAround(World world, double cx, double cy, double cz, float size) {
        return absorbNearby(world, cx, cy, cz, size * 20480, true);
    }

    public static boolean absorbFirst(World world, double cx, double cy, double cz, double energyAtCentre) {
        return absorbNearby(world, cx, cy, cz, energyAtCentre, false);
    }

    private static boolean absorbNearby(World world, double cx, double cy, double cz, double energyAtCentre,
        boolean perColumn) {
        int x = MathHelper.floor_double(cx);
        int z = MathHelper.floor_double(cz);
        var candidates = new ArrayList<BaseMetaTileEntity>();
        for (int chunkX = (x - RADIUS) >> 4; chunkX <= (x + RADIUS) >> 4; chunkX++) {
            for (int chunkZ = (z - RADIUS) >> 4; chunkZ <= (z + RADIUS) >> 4; chunkZ++) {
                if (!world.blockExists(chunkX << 4, 64, chunkZ << 4)) continue;
                var chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
                for (Object entry : chunk.chunkTileEntityMap.values()) {
                    if (entry instanceof BaseMetaTileEntity tile && !tile.isInvalid()
                        && tile.getMetaTileEntity() instanceof ExplosionDynamoHatch
                        && distanceSquared(tile, cx, cy, cz) <= RADIUS * RADIUS) {
                        candidates.add(tile);
                    }
                }
            }
        }

        // Chunk iteration is unordered. The area hook accepts one hatch per (x, y) in ascending z order.
        candidates.sort(ABSORPTION_ORDER);
        BaseMetaTileEntity last = null;
        for (var tile : candidates) {
            if (last != null && last.xCoord == tile.xCoord && last.yCoord == tile.yCoord) continue;
            if (!absorbExplosion(world, tile.xCoord, tile.yCoord, tile.zCoord, cx, cy, cz, energyAtCentre)) continue;
            if (!perColumn) return true;
            last = tile;
        }
        return last != null;
    }

    private static double distanceSquared(BaseMetaTileEntity tile, double cx, double cy, double cz) {
        double dx = tile.xCoord + 0.5 - cx;
        double dy = tile.yCoord + 0.5 - cy;
        double dz = tile.zCoord + 0.5 - cz;
        return dx * dx + dy * dy + dz * dz;
    }

    public static boolean absorbExplosion(World world, int x, int y, int z, double cx, double cy, double cz,
        double energyAtCentre) {
        if (!world.blockExists(x, y, z)) return false;
        if (!(world.getTileEntity(x, y, z) instanceof BaseMetaTileEntity te)
            || !(te.getMetaTileEntity() instanceof ExplosionDynamoHatch machine)) return false;

        double squared = distanceSquared(te, cx, cy, cz);
        if (squared > RADIUS * RADIUS) return false;
        double energy = energyAtCentre * (1.0 - 0.05 * Math.sqrt(squared));
        if (!Double.isFinite(energy) || energy < 1 || energy >= Long.MAX_VALUE) return false;
        long addedEU = (long) energy;
        long stored = machine.getEUVar();
        if (stored > machine.maxEUStore() - addedEU) return false;
        machine.setEUVar(stored + addedEU);
        return true;
    }
}
