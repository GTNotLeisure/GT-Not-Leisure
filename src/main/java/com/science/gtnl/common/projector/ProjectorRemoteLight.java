package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;

import it.unimi.dsi.fastutil.longs.LongArrayList;

// The server sends the light of a site it works on, so a client that works it out as well only loses frames.
public class ProjectorRemoteLight {

    private static final int LASTS_TICKS = 60, MOST_LEFT = 1 << 20, CHECKED_PER_TICK = 4096;
    private static final List<Site> SITES = new ArrayList<>();
    private static final LongArrayList LEFT = new LongArrayList();
    private static int ticks;

    private record Site(int dimension, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int since) {

        private boolean isSame(Site other) {
            return dimension == other.dimension && minChunkX == other.minChunkX
                && minChunkZ == other.minChunkZ
                && maxChunkX == other.maxChunkX
                && maxChunkZ == other.maxChunkZ;
        }

        private boolean holds(int chunkX, int chunkZ) {
            return chunkX >= minChunkX && chunkX <= maxChunkX && chunkZ >= minChunkZ && chunkZ <= maxChunkZ;
        }
    }

    private ProjectorRemoteLight() {}

    /** Leaves the light of these chunks to the server for a moment; it asks again as long as it works there. */
    public static void leave(int dimension, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        Site site = new Site(dimension, minChunkX, minChunkZ, maxChunkX, maxChunkZ, ticks);
        SITES.removeIf(site::isSame);
        SITES.add(site);
    }

    public static boolean take(World world, EnumSkyBlock type, int x, int y, int z) {
        for (int i = 0; i < SITES.size(); i++) {
            Site site = SITES.get(i);
            if (site.dimension != world.provider.dimensionId || !site.holds(x >> 4, z >> 4)) continue;
            ProjectorLight.brighten(world, type, x, y, z);
            long position = CoordinatePacker.pack(x, y, z);
            int size = LEFT.size();
            // Both kinds of light of a block follow each other.
            if (size < MOST_LEFT && (size == 0 || LEFT.getLong(size - 1) != position)) LEFT.add(position);
            return true;
        }
        return false;
    }

    /** Once the server is done, checks what was left to it, as another player may have placed a lamp meanwhile. */
    public static void tick(World world) {
        ticks++;
        if (!SITES.isEmpty()) {
            SITES.removeIf(site -> ticks - site.since >= LASTS_TICKS);
            return;
        }
        for (int i = 0; i < CHECKED_PER_TICK && !LEFT.isEmpty(); i++) {
            long position = LEFT.removeLong(LEFT.size() - 1);
            world.func_147451_t(
                CoordinatePacker.unpackX(position),
                CoordinatePacker.unpackY(position),
                CoordinatePacker.unpackZ(position));
        }
        if (LEFT.isEmpty()) LEFT.trim();
    }

    public static void clear() {
        SITES.clear();
        LEFT.clear();
        LEFT.trim();
    }
}
