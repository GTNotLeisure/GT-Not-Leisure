package com.science.gtnl.common.projector;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

// Eight-block cubes keep sparse shells compact and adjacent positions share one lookup while being added.
public class ProjectorIndex {

    private final Long2ObjectOpenHashMap<int[]> cubes = new Long2ObjectOpenHashMap<>();
    private long lastKey = Long.MIN_VALUE;
    private int[] last;

    public void put(int x, int y, int z, int value) {
        long key = ProjectorPlan.pack(x >> 3, y >> 3, z >> 3);
        if (key != lastKey) {
            lastKey = key;
            last = cubes.computeIfAbsent(key, ignored -> new int[512]);
        }
        // One more than the number, so that 0 is a position without one.
        last[index(x, y, z)] = value + 1;
    }

    /**
     * The number at a position, or -1. Any thread may ask once nothing is added any more.
     */
    public int get(int x, int y, int z) {
        long key = ProjectorPlan.pack(x >> 3, y >> 3, z >> 3);
        int[] cube = key == lastKey ? last : cubes.get(key);
        return cube == null ? -1 : cube[index(x, y, z)] - 1;
    }

    private static int index(int x, int y, int z) {
        return (y & 7) << 6 | (z & 7) << 3 | x & 7;
    }
}
