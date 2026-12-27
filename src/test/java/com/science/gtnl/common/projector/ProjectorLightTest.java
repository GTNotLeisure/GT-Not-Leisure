package com.science.gtnl.common.projector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.DimensionManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.science.gtnl.common.projector.ProjectorServer.Budget;

import sun.misc.Unsafe;

public class ProjectorLightTest {

    private static final int WAITING = 0, BUSY = 1, PLACES = 4, TILE_CHUNKS = 8, STUCK_SECONDS = 10;

    private static class Provider extends WorldProvider {

        private Provider(int dimension) {
            dimensionId = dimension;
        }

        @Override
        public String getDimensionName() {
            return "Test " + dimensionId;
        }
    }

    private static class Site {

        private final WorldServer world;
        private final Map<Long, Chunk> chunks = new HashMap<>();

        private Site(int dimension, int tiles) throws ReflectiveOperationException {
            Field unsafe = Unsafe.class.getDeclaredField("theUnsafe");
            unsafe.setAccessible(true);
            world = (WorldServer) ((Unsafe) unsafe.get(null)).allocateInstance(WorldServer.class);
            set("provider", new Provider(dimension));
            set(
                "chunkProvider",
                Proxy.newProxyInstance(
                    IChunkProvider.class.getClassLoader(),
                    new Class<?>[] { IChunkProvider.class },
                    (proxy, method, arguments) -> {
                        Chunk chunk = chunks.get(ChunkCoordIntPair.chunkXZ2Int((int) arguments[0], (int) arguments[1]));
                        return method.getReturnType() == boolean.class ? chunk != null : chunk;
                    }));
            for (int tile = 0; tile < tiles; tile++) {
                int chunkX = tile * TILE_CHUNKS + TILE_CHUNKS / 2, chunkZ = TILE_CHUNKS / 2;
                Chunk chunk = new Chunk(world, chunkX, chunkZ);
                chunk.isChunkLoaded = true;
                chunk.getBlockStorageArray()[0] = new ExtendedBlockStorage(0, true);
                chunks.put(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ), chunk);
            }
            worlds().put(dimension, world);
        }

        private void set(String name, Object value) throws ReflectiveOperationException {
            Field field = World.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(world, value);
        }

        private void build() {
            ProjectorLight.hold(world, false);
            for (Chunk chunk : chunks.values())
                ProjectorLight.take(world, EnumSkyBlock.Sky, chunk.xPosition << 4, 1, chunk.zPosition << 4);
            ProjectorLight.release();
        }

        private long lit() {
            return chunks.values()
                .stream()
                .filter(chunk -> chunk.getSavedLightValue(EnumSkyBlock.Sky, 8, 8, 8) == 15)
                .count();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, WorldServer> worlds() throws ReflectiveOperationException {
        Field field = DimensionManager.class.getDeclaredField("worlds");
        field.setAccessible(true);
        return (Map<Integer, WorldServer>) field.get(null);
    }

    private static Site[] fillPlaces() throws ReflectiveOperationException {
        Site waiting = new Site(WAITING, 1), busy = new Site(BUSY, PLACES + 1);
        busy.build();
        ProjectorLight.settle(BUSY, null);
        ProjectorLight.tick(new Budget(TimeUnit.SECONDS.toNanos(1), 1));
        waiting.build();
        assertEquals(0, waiting.lit() + busy.lit(), "no light is worked out before the server stops");
        return new Site[] { waiting, busy };
    }

    private static void stopServer() throws InterruptedException {
        Thread server = new Thread(ProjectorLight::stopping, "Stopping server");
        server.setDaemon(true);
        server.start();
        server.join(TimeUnit.SECONDS.toMillis(STUCK_SECONDS));
        assertFalse(
            server.isAlive(),
            () -> "the server is stuck while stopping, at " + Arrays.toString(server.getStackTrace()));
    }

    @AfterEach
    void unloadWorlds() throws ReflectiveOperationException {
        worlds().clear();
    }

    @Test
    void stopsWhileAnotherWorldHoldsEveryPlace() throws ReflectiveOperationException, InterruptedException {
        Site[] sites = fillPlaces();
        stopServer();
        assertEquals(1, sites[0].lit(), "the waiting world is lit before the last save");
        assertEquals(PLACES + 1, sites[1].lit(), "the busy world is lit before the last save");
        assertEquals(0, ProjectorLight.running(), "nothing is left to work out");
    }

    @Test
    void stopsAfterTheBusyWorldWasUnloaded() throws ReflectiveOperationException, InterruptedException {
        Site[] sites = fillPlaces();
        worlds().remove(BUSY);
        stopServer();
        assertEquals(1, sites[0].lit(), "the waiting world is lit before the last save");
        assertEquals(0, ProjectorLight.running(), "nothing is left to work out");
    }
}
