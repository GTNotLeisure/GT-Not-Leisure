package com.science.gtnl.common.projector;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * A number for every position. The positions of a structure lie close together, so they are kept in cubes of 16 blocks,
 * which is much faster than hashing each of them.
 */
public class ProjectorIndex {

    private final Long2ObjectOpenHashMap<int[]> cubes = new Long2ObjectOpenHashMap<>();
    private int lastX = Integer.MIN_VALUE, lastY, lastZ;
    private int[] last;

    public void put(int x, int y, int z, int value) {
        int cubeX = x >> 4, cubeY = y >> 4, cubeZ = z >> 4;
        if (cubeX != lastX || cubeY != lastY || cubeZ != lastZ) {
            lastX = cubeX;
            lastY = cubeY;
            lastZ = cubeZ;
            last = cubes.computeIfAbsent(ProjectorPlan.pack(cubeX, cubeY, cubeZ), key -> new int[4096]);
        }
        // One more than the number, so that 0 is a position without one.
        last[ProjectorWalk.index(x, y, z)] = value + 1;
    }

    /**
     * The number at a position, or -1. Any thread may ask once nothing is added any more.
     */
    public int get(int x, int y, int z) {
        int[] cube = cubes.get(ProjectorPlan.pack(x >> 4, y >> 4, z >> 4));
        return cube == null ? -1 : cube[ProjectorWalk.index(x, y, z)] - 1;
    }
}
