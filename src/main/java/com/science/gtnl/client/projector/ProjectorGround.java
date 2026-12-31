package com.science.gtnl.client.projector;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraftforge.common.IPlantable;

import com.science.gtnl.common.projector.ProjectorPlan;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

@SideOnly(Side.CLIENT)
public class ProjectorGround {

    private static final int UNLOADED = Integer.MIN_VALUE, WALL = UNLOADED + 1, NONE = -1;
    private static final int MAX_COLUMNS = 1 << 16, OPEN_SKY = ProjectorPlan.MAX_Y + 1, HEAD = 1, ABOVE_FLOOR = 2;
    private static final double FULL_SIDE = 0.99, STANDING_MARGIN = 0.01;

    public int highest, lowest;
    public boolean unloaded;
    private final Long2IntOpenHashMap heights = new Long2IntOpenHashMap();
    private World world;
    private final int[] columns = new int[ProjectorPlan.MAX_Y + 2];
    private int unknown;
    private int floor = NONE, level, roof = OPEN_SKY;
    private boolean surveyed, grounded;
    private int fromX, fromZ, toX, toZ;

    public ProjectorGround() {
        heights.defaultReturnValue(UNLOADED);
    }

    public void clear() {
        heights.clear();
        world = null;
        surveyed = false;
    }

    public void invalidate(int x, int z) {
        heights.remove(ChunkCoordIntPair.chunkXZ2Int(x, z));
        if (x >= fromX && x <= toX && z >= fromZ && z <= toZ) surveyed = false;
    }

    public void invalidateChunk(int chunkX, int chunkZ) {
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) invalidate(chunkX << 4 | dx, chunkZ << 4 | dz);
        }
    }

    public void survey(World current, EntityPlayer player, int minX, int minZ, int maxX, int maxZ, int fallback) {
        findStorey(current, player);
        if (!surveyed || minX != fromX || minZ != fromZ || maxX != toX || maxZ != toZ) measure(minX, minZ, maxX, maxZ);
        if (!grounded) highest = lowest = floor == NONE ? fallback : floor;
    }

    private void measure(int minX, int minZ, int maxX, int maxZ) {
        if (heights.size() > Math.max(MAX_COLUMNS, 2 * (maxX - minX + 1) * (maxZ - minZ + 1))) {
            heights.clear();
            surveyed = false;
        }
        int left = Math.max(fromX, minX), right = Math.min(toX, maxX);
        int near = Math.max(fromZ, minZ), far = Math.min(toZ, maxZ);
        if (!surveyed || left > right || near > far) {
            Arrays.fill(columns, 0);
            unknown = 0;
            count(minX, minZ, maxX, maxZ, 1);
        } else {
            // Moving the footprint by one block only changes its leading and trailing strips.
            count(fromX, fromZ, left - 1, toZ, -1);
            count(right + 1, fromZ, toX, toZ, -1);
            count(left, fromZ, right, near - 1, -1);
            count(left, far + 1, right, toZ, -1);
            count(minX, minZ, left - 1, maxZ, 1);
            count(right + 1, minZ, maxX, maxZ, 1);
            count(left, minZ, right, near - 1, 1);
            count(left, far + 1, right, maxZ, 1);
        }
        fromX = minX;
        fromZ = minZ;
        toX = maxX;
        toZ = maxZ;
        surveyed = true;
        unloaded = unknown != 0;
        highest = ProjectorPlan.MAX_Y;
        lowest = NONE;
        while (highest > NONE && columns[highest + 1] == 0) highest--;
        while (lowest < highest && columns[lowest + 1] == 0) lowest++;
        grounded = highest > NONE;
    }

    private void count(int minX, int minZ, int maxX, int maxZ, int delta) {
        if (minZ > maxZ) return;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            int value = delta > 0 ? height(x, z) : heights.get(ChunkCoordIntPair.chunkXZ2Int(x, z));
            if (value == UNLOADED) unknown += delta;
            else if (value != WALL) columns[value + 1] += delta;
        }
    }

    private void findStorey(World current, EntityPlayer player) {
        int x = MathHelper.floor_double(player.posX), z = MathHelper.floor_double(player.posZ);
        int feet = Math.max(0, MathHelper.floor_double(player.boundingBox.minY + STANDING_MARGIN));
        int below = NONE, above = OPEN_SKY;
        Chunk chunk = current.getChunkFromChunkCoords(x >> 4, z >> 4);
        if (isLoaded(chunk)) {
            int top = topOf(chunk);
            for (int y = feet + HEAD + 1; y <= top && above == OPEN_SKY; y++) {
                if (isRoof(current, chunk.getBlock(x & 15, y, z & 15), x, y, z)) above = y;
            }
            if (above != OPEN_SKY) below = groundBelow(current, chunk, x, feet, z);
        }
        int start = above == OPEN_SKY ? OPEN_SKY : below == NONE ? feet + HEAD : below + ABOVE_FLOOR;
        if (current == world && above == roof && below == floor && start == level) return;
        heights.clear();
        surveyed = false;
        world = current;
        floor = below;
        roof = above;
        level = start;
    }

    private int height(int x, int z) {
        long key = ChunkCoordIntPair.chunkXZ2Int(x, z);
        int cached = heights.get(key);
        if (cached != UNLOADED) return cached;
        Chunk chunk = world.getChunkFromChunkCoords(x >> 4, z >> 4);
        if (!isLoaded(chunk)) return UNLOADED;
        int height = scan(chunk, x, z);
        heights.put(key, height);
        return height;
    }

    private int scan(Chunk chunk, int x, int z) {
        if (roof == OPEN_SKY) return groundBelow(world, chunk, x, topOf(chunk), z);
        int y = level;
        if (!isGround(world, chunk.getBlock(x & 15, y, z & 15), x, y, z)) return groundBelow(world, chunk, x, y, z);
        while (++y < roof && isGround(world, chunk.getBlock(x & 15, y, z & 15), x, y, z)) {}
        return y >= roof || y >= chunk.getHeightValue(x & 15, z & 15) ? WALL : y - 1;
    }

    private static int groundBelow(World world, Chunk chunk, int x, int from, int z) {
        int y = Math.min(from, ProjectorPlan.MAX_Y);
        while (y >= 0 && !isGround(world, chunk.getBlock(x & 15, y, z & 15), x, y, z)) y--;
        return y < 0 ? NONE : y;
    }

    // The client hands out an EmptyChunk, not null, for every column it has not received.
    private static boolean isLoaded(Chunk chunk) {
        return !(chunk instanceof EmptyChunk) && chunk.isChunkLoaded;
    }

    private static int topOf(Chunk chunk) {
        return Math.min(ProjectorPlan.MAX_Y, chunk.getTopFilledSegment() + 15);
    }

    private static boolean isRoof(World world, Block block, int x, int y, int z) {
        if (!isGround(world, block, x, y, z)) return false;
        AxisAlignedBB box = block.getCollisionBoundingBoxFromPool(world, x, y, z);
        return box != null && box.maxX - box.minX > FULL_SIDE && box.maxZ - box.minZ > FULL_SIDE;
    }

    private static boolean isGround(World world, Block block, int x, int y, int z) {
        if (block == Blocks.air || block == Blocks.snow_layer) return false;
        Material material = block.getMaterial();
        return material.isSolid() && !material.isLiquid()
            && !block.isReplaceable(world, x, y, z)
            && !block.isLeaves(world, x, y, z)
            && !block.isWood(world, x, y, z)
            && !(block instanceof IPlantable);
    }
}
