package com.science.gtnl.common.projector;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.server.management.PlayerManager;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.common.projector.ProjectorServer.Budget;

import it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

// The game would light a half-built site again in every tick, so its light is worked out in one go instead.
public class ProjectorLight {

    private static final int TILE_BITS = 3, IN_TILE = (1 << TILE_BITS) - 1, MOST_WORKING = 4, SENT_PER_TICK = 16,
        MOST_REPEATS = 3, MOST_LATE = 4096, FULL = 15;
    private static final EnumSkyBlock[] TYPES = EnumSkyBlock.values();
    private static final Map<Integer, ProjectorLight> WORLDS = new HashMap<>();
    private static World holding;
    private static ProjectorLight holder;
    private static boolean removing, replaying;
    private static int lastX, lastZ, working;

    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();
    private final Long2IntLinkedOpenHashMap unsent = new Long2IntLinkedOpenHashMap();

    // Fixed squares of chunks, so an older result can never replace a newer one.
    private static class Tile {

        private final int x, z;
        // One bit for each chunk.
        private long dirty, captured;
        private boolean held, wanted, awaited, retried;
        private int repeats;
        private ProjectorLightRegion region;
        private CompletableFuture<Void> work;
        private final LongArrayList late = new LongArrayList();

        private Tile(int x, int z) {
            this.x = x;
            this.z = z;
        }

        private void start(World world) {
            int minX = IN_TILE, minZ = IN_TILE, maxX = 0, maxZ = 0;
            for (long left = dirty; left != 0; left &= left - 1) {
                int chunk = Long.numberOfTrailingZeros(left), chunkX = chunk & IN_TILE, chunkZ = chunk >> TILE_BITS;
                minX = Math.min(minX, chunkX);
                minZ = Math.min(minZ, chunkZ);
                maxX = Math.max(maxX, chunkX);
                maxZ = Math.max(maxZ, chunkZ);
            }
            int baseX = x << TILE_BITS, baseZ = z << TILE_BITS;
            region = new ProjectorLightRegion(world, baseX + minX, baseZ + minZ, baseX + maxX, baseZ + maxZ);
            captured = dirty;
            awaited = held;
            dirty = 0;
            held = wanted = false;
            working++;
        }

        private void mark(int chunkX, int chunkZ) {
            dirty |= bit(chunkX, chunkZ);
            if (region != null) region.invalidate(chunkX, chunkZ);
        }

        private void markAround(int chunkX, int chunkZ) {
            for (int chunk = 0; chunk < 9; chunk++) {
                int aroundX = chunkX - 1 + chunk % 3, aroundZ = chunkZ - 1 + chunk / 3;
                if (aroundX >> TILE_BITS == x && aroundZ >> TILE_BITS == z) mark(aroundX, aroundZ);
            }
        }

        private boolean isIn(Box box) {
            int minX = x << TILE_BITS, minZ = z << TILE_BITS;
            return box.reaches(minX, minZ, minX | IN_TILE, minZ | IN_TILE);
        }

        private void stop() {
            region = null;
            work = null;
            awaited = false;
            late.clear();
            working--;
        }
    }

    private static ProjectorLight of(int dimension) {
        return WORLDS.computeIfAbsent(dimension, key -> new ProjectorLight());
    }

    public static void hold(World world, boolean isRemoving) {
        holding = world;
        holder = of(world.provider.dimensionId);
        removing = isRemoving;
        lastX = lastZ = Integer.MIN_VALUE;
    }

    public static void release() {
        holding = null;
        holder = null;
    }

    /** Called for every light update of the game; true leaves it to this class. */
    public static boolean take(World world, EnumSkyBlock type, int x, int y, int z) {
        if (world.isRemote) return ProjectorRemoteLight.take(world, type, x, y, z);
        if (world == holding) {
            holder.mark(x >> 4, z >> 4);
            if (removing) brighten(world, type, x, y, z);
            return true;
        }
        if (working > 0 && !replaying) {
            ProjectorLight light = WORLDS.get(world.provider.dimensionId);
            if (light != null) light.changedLate(type, x, y, z);
        }
        return false;
    }

    // Light reaches into the chunks around.
    private void mark(int chunkX, int chunkZ) {
        if (chunkX == lastX && chunkZ == lastZ) return;
        lastX = chunkX;
        lastZ = chunkZ;
        for (int x = chunkX - 1; x <= chunkX + 1; x++) for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
            int tileX = x >> TILE_BITS, tileZ = z >> TILE_BITS;
            Tile tile = tiles
                .computeIfAbsent(ChunkCoordIntPair.chunkXZ2Int(tileX, tileZ), key -> new Tile(tileX, tileZ));
            tile.mark(x, z);
            tile.held = true;
        }
    }

    private static long bit(int chunkX, int chunkZ) {
        return 1L << ((chunkZ & IN_TILE) << TILE_BITS | chunkX & IN_TILE);
    }

    // The game lights this change itself, but a result that was begun before it does not know of it.
    private void changedLate(EnumSkyBlock type, int x, int y, int z) {
        for (Tile tile : tiles.values()) {
            if (tile.region == null || !tile.region.contains(x, y, z)) continue;
            if (tile.late.size() >= MOST_LATE) {
                tile.markAround(x >> 4, z >> 4);
                tile.wanted = true;
                tile.held |= tile.awaited;
                continue;
            }
            tile.late.add(CoordinatePacker.pack(x, y, z));
            tile.late.add(type.ordinal());
        }
    }

    // The faces that come free would be drawn black until the light is worked out.
    public static void brighten(World world, EnumSkyBlock type, int x, int y, int z) {
        if (y < 0 || y > 255) return;
        Chunk chunk = world.getChunkFromBlockCoords(x, z);
        if (chunk.getBlockStorageArray()[y >> 4] == null || chunk.func_150808_b(x & 15, y, z & 15) >= FULL) return;
        int current = chunk.getSavedLightValue(type, x & 15, y, z & 15);
        if (current == FULL) return;
        int best = current;
        if (type == EnumSkyBlock.Sky && chunk.canBlockSeeTheSky(x & 15, y, z & 15)) best = FULL;
        else for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (best == FULL - 1) break;
            best = Math
                .max(best, world.getSavedLightValue(type, x + side.offsetX, y + side.offsetY, z + side.offsetZ) - 1);
        }
        if (best > current) chunk.setLightValue(type, x & 15, y, z & 15, best);
    }

    /** Has the light in and around the box, or everywhere without one, worked out; true once nothing is left to do. */
    public static boolean settle(int dimension, Box box) {
        ProjectorLight light = WORLDS.get(dimension);
        if (light == null) return true;
        boolean settled = true;
        for (Tile tile : light.tiles.values()) {
            if (!tile.held && !tile.awaited || box != null && !tile.isIn(box)) continue;
            tile.wanted |= tile.held;
            settled = false;
        }
        return settled;
    }

    /** One share of the time while there is light to work out. */
    public static int running() {
        if (working > 0) return 1;
        for (ProjectorLight light : WORLDS.values()) for (Tile tile : light.tiles.values()) if (tile.wanted) return 1;
        return 0;
    }

    public static void tick(Budget budget) {
        if (WORLDS.isEmpty()) return;
        advanceWorlds(System.nanoTime() + (running() > 0 ? budget.share() : 0));
    }

    private static void advanceWorlds(long deadline) {
        Iterator<Map.Entry<Integer, ProjectorLight>> worlds = WORLDS.entrySet()
            .iterator();
        while (worlds.hasNext()) {
            Map.Entry<Integer, ProjectorLight> entry = worlds.next();
            World world = DimensionManager.getWorld(entry.getKey());
            ProjectorLight light = entry.getValue();
            if (world == null) {
                for (Tile tile : light.tiles.values()) if (tile.region != null) tile.stop();
                worlds.remove();
                continue;
            }
            light.advance(world, deadline);
            if (light.tiles.isEmpty() && light.unsent.isEmpty()) worlds.remove();
        }
    }

    private void advance(World world, long deadline) {
        Iterator<Tile> iterator = tiles.values()
            .iterator();
        while (iterator.hasNext()) {
            Tile tile = iterator.next();
            if (System.nanoTime() >= deadline) break;
            if (tile.region == null && tile.wanted && working < MOST_WORKING) tile.start(world);
            if (tile.region != null && (tile.work == null || tile.work.isDone())) try {
                advance(world, tile, deadline);
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("Could not light the chunks around {} {}", tile.x, tile.z, e);
                if (!tile.retried) {
                    tile.dirty |= tile.captured;
                    tile.held |= tile.awaited;
                    tile.wanted = tile.retried = true;
                }
                tile.stop();
            }
            if (tile.region == null && tile.dirty == 0) iterator.remove();
        }
    }

    private void advance(World world, Tile tile, long deadline) {
        if (tile.work == null) {
            if (tile.region.capture(deadline)) tile.work = CompletableFuture.runAsync(tile.region::solve);
            return;
        }
        tile.work.join();
        checkChanges(tile);
        tile.region
            .apply((x, z, sections) -> unsent.merge(ChunkCoordIntPair.chunkXZ2Int(x, z), sections, (a, b) -> a | b));
        replay(world, tile);
        tile.retried = false;
        tile.stop();
    }

    // Random light checks and the two sky/block requests for a single change are common during construction.
    private void checkChanges(Tile tile) {
        int kept = 0;
        boolean changed = false;
        for (int i = 0; i < tile.late.size(); i += 2) {
            long position = tile.late.getLong(i);
            if (i == 0 || tile.late.getLong(i - 2) != position) {
                int x = CoordinatePacker.unpackX(position), z = CoordinatePacker.unpackZ(position);
                changed = tile.region.changed(x, CoordinatePacker.unpackY(position), z);
                if (changed && tile.repeats < MOST_REPEATS) tile.markAround(x >> 4, z >> 4);
            }
            if (!changed) continue;
            tile.late.set(kept++, position);
            tile.late.set(kept++, tile.late.getLong(i + 1));
        }
        tile.late.size(kept);
        if (kept == 0 || tile.repeats >= MOST_REPEATS) {
            tile.repeats = 0;
            return;
        }
        tile.repeats++;
        tile.wanted = true;
        tile.held |= tile.awaited;
    }

    // A lamp that keeps blinking nearby would have the same chunks worked out again for ever.
    private void replay(World world, Tile tile) {
        if (tile.late.isEmpty()) return;
        replaying = true;
        try {
            for (int i = 0; i < tile.late.size(); i += 2) {
                long position = tile.late.getLong(i);
                int x = CoordinatePacker.unpackX(position), z = CoordinatePacker.unpackZ(position);
                world
                    .updateLightByType(TYPES[(int) tile.late.getLong(i + 1)], x, CoordinatePacker.unpackY(position), z);
            }
        } finally {
            replaying = false;
        }
    }

    // The clients never learn of changed light by themselves.
    public static void send() {
        if (WORLDS.isEmpty()) return;
        int left = SENT_PER_TICK;
        long deadline = System.nanoTime() + 2_000_000L;
        for (Map.Entry<Integer, ProjectorLight> entry : WORLDS.entrySet()) {
            WorldServer world = DimensionManager.getWorld(entry.getKey());
            if (world == null) continue;
            var chunks = entry.getValue().unsent.long2IntEntrySet()
                .fastIterator();
            while (left > 0 && chunks.hasNext()) {
                var chunk = chunks.next();
                int x = (int) chunk.getLongKey(), z = (int) (chunk.getLongKey() >> 32), sections = chunk.getIntValue();
                if (ProjectorSession.covers(entry.getKey(), x, z)) continue;
                chunks.remove();
                if (send(world, x, z, sections)) {
                    left--;
                    if (System.nanoTime() >= deadline) return;
                }
            }
        }
    }

    /** Sends these sections of a chunk along with those whose light changed. */
    public static void sendWithLight(WorldServer world, int x, int z, int sections) {
        ProjectorLight light = WORLDS.get(world.provider.dimensionId);
        send(
            world,
            x,
            z,
            light == null ? sections : sections | light.unsent.remove(ChunkCoordIntPair.chunkXZ2Int(x, z)));
    }

    private static boolean send(WorldServer world, int x, int z, int sections) {
        if (!world.getChunkProvider()
            .chunkExists(x, z)) return false;
        PlayerManager watchers = world.getPlayerManager();
        S21PacketChunkData packet = null;
        for (Object entry : world.playerEntities) {
            if (!(entry instanceof EntityPlayerMP player) || !watchers.isPlayerWatchingChunk(player, x, z)) continue;
            if (packet == null) packet = new S21PacketChunkData(world.getChunkFromChunkCoords(x, z), false, sections);
            player.playerNetServerHandler.sendPacket(packet);
        }
        return packet != null;
    }

    // Must run before the last save, as nothing else would ever correct this light.
    public static void stopping() {
        // Why: all worlds share the places for work, so finishing one world alone could wait for another one for ever.
        while (WORLDS.values()
            .stream()
            .anyMatch(light -> !light.tiles.isEmpty())) {
            for (ProjectorLight light : WORLDS.values()) for (Tile tile : light.tiles.values()) {
                tile.wanted = tile.dirty != 0;
                if (tile.work != null) tile.work.exceptionally(e -> null)
                    .join();
            }
            advanceWorlds(Long.MAX_VALUE);
        }
        WORLDS.clear();
        working = 0;
    }
}
