package com.science.gtnl.common.projector;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.command.IEntitySelector;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.IProgressUpdate;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.chunk.storage.IChunkLoader;
import net.minecraft.world.storage.IPlayerFileData;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraft.world.storage.WorldInfo;

import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorSimulationWorld extends World {

    private static final WorldSettings SETTINGS = new WorldSettings(
        1L,
        WorldSettings.GameType.SURVIVAL,
        false,
        false,
        WorldType.FLAT);

    public int placed;
    public boolean outOfHeight;
    public final ProjectorWalk walk = new ProjectorWalk(this);
    private boolean changed;
    private LongOpenHashSet touched;
    private Chunk last;
    private Long2ObjectLinkedOpenHashMap<Kept> kept;
    private Long2ObjectOpenHashMap<Kept> convertedFluids;

    private record Kept(Block block, int meta) {}

    public ProjectorSimulationWorld() {
        super(new EmptySaveHandler(), "GTNLProjectorSimulation", SETTINGS, new WorldProviderSurface(), new Profiler());
        provider.setDimension(Integer.MAX_VALUE);
        provider.hasNoSky = true;
        chunkProvider = createChunkProvider();
        calculateInitialSkylight();
        calculateInitialWeatherBody();
    }

    public boolean consumeChanged() {
        boolean result = changed;
        changed = false;
        return result;
    }

    @Override
    public Chunk getChunkFromChunkCoords(int x, int z) {
        // Two threads may read a finished structure at once.
        Chunk chunk = last;
        if (chunk == null || chunk.xPosition != x || chunk.zPosition != z)
            last = chunk = chunkProvider.provideChunk(x, z);
        return chunk;
    }

    // Other mods add checks to the game's own version, which a world of one owner does not need.
    @Override
    public Block getBlock(int x, int y, int z) {
        ExtendedBlockStorage storage = storageAt(x, y, z);
        return storage == null ? Blocks.air : storage.getBlockByExtId(x & 15, y & 15, z & 15);
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        ExtendedBlockStorage storage = storageAt(x, y, z);
        return storage == null ? 0 : storage.getExtBlockMetadata(x & 15, y & 15, z & 15);
    }

    private ExtendedBlockStorage storageAt(int x, int y, int z) {
        return y < 0 || y >= 256 ? null : getChunkFromChunkCoords(x >> 4, z >> 4).getBlockStorageArray()[y >> 4];
    }

    /**
     * From now on {@link #isTouched} is only true for positions where a block changes, before that for all.
     */
    public void trackChanges(boolean track) {
        touched = track ? new LongOpenHashSet() : null;
    }

    public boolean isTouched(long position) {
        return touched == null || touched.contains(position);
    }

    /**
     * Puts every block back that a structure check replaces. Some machines do that with parts of their structure once
     * it is complete, and those are not what has to be built. What a check adds to empty places, such as water, stays.
     */
    public void keepingBlocks(Runnable check) {
        convertedFluids = null;
        Long2ObjectLinkedOpenHashMap<Kept> changes = kept = new Long2ObjectLinkedOpenHashMap<>();
        try {
            check.run();
        } finally {
            kept = null;
            restore(changes);
        }
    }

    private void restore(Long2ObjectLinkedOpenHashMap<Kept> changes) {
        for (Long2ObjectMap.Entry<Kept> change : changes.long2ObjectEntrySet()) {
            long position = change.getLongKey();
            int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
                z = ProjectorPlan.unpackC(position);
            Kept original = change.getValue();
            if (StructurePlaceLayers.of(original.block) == StructurePlaceLayers.FLUID) {
                Block replacement = getBlock(x, y, z);
                if (replacement != Blocks.air && StructurePlaceLayers.of(replacement) != StructurePlaceLayers.FLUID) {
                    if (convertedFluids == null) convertedFluids = new Long2ObjectOpenHashMap<>();
                    convertedFluids.put(position, new Kept(replacement, getBlockMetadata(x, y, z)));
                }
            }
            setBlock(x, y, z, original.block, original.meta, 2);
        }
    }

    // A machine can turn water into another block, such as a portal, during its structure check.
    public boolean convertedFluid(int x, int y, int z, Block block, int meta) {
        if (convertedFluids == null) return false;
        Kept result = convertedFluids.get(ProjectorPlan.pack(x, y, z));
        return result != null && result.block == block && result.meta == meta;
    }

    public List<Chunk> chunks() {
        return new ArrayList<>(((ChunkStore) chunkProvider).loaded.values());
    }

    @Override
    public boolean blockExists(int x, int y, int z) {
        if (y >= 0 && y < 256) return true;
        outOfHeight = true;
        return false;
    }

    @Override
    public boolean setBlock(int x, int y, int z, Block block, int meta, int flags) {
        if (y < 0 || y >= 256) {
            outOfHeight = true;
            return false;
        }
        Block before = getBlock(x, y, z);
        boolean wasAir = before == Blocks.air;
        if (kept != null && !wasAir) {
            int metaBefore = getBlockMetadata(x, y, z);
            if (!before.hasTileEntity(metaBefore))
                kept.putIfAbsent(ProjectorPlan.pack(x, y, z), new Kept(before, metaBefore));
        }
        // Items place the flowing kind, but some machines accept only still lava.
        boolean result = super.setBlock(x, y, z, ProjectorBlocks.source(block), meta, flags);
        if (result) {
            changed = true;
            walk.changed(x, y, z);
            if (wasAir != (block == Blocks.air)) placed += wasAir ? 1 : -1;
            if (touched != null) touched.add(ProjectorPlan.pack(x, y, z));
        }
        return result;
    }

    @Override
    public void playSoundEffect(double x, double y, double z, String sound, float volume, float pitch) {}

    // Deliver block callbacks in vanilla order without broadcasting updates to other mods' world trackers.
    @Override
    public void notifyBlocksOfNeighborChange(int x, int y, int z, Block block) {
        notifyBlockOfNeighborChange(x - 1, y, z, block);
        notifyBlockOfNeighborChange(x + 1, y, z, block);
        notifyBlockOfNeighborChange(x, y - 1, z, block);
        notifyBlockOfNeighborChange(x, y + 1, z, block);
        notifyBlockOfNeighborChange(x, y, z - 1, block);
        notifyBlockOfNeighborChange(x, y, z + 1, block);
    }

    @Override
    public void notifyBlockOfNeighborChange(int x, int y, int z, Block block) {
        getBlock(x, y, z).onNeighborBlockChange(this, x, y, z, block);
    }

    @Override
    public boolean setBlockMetadataWithNotify(int x, int y, int z, int meta, int flags) {
        boolean result = super.setBlockMetadataWithNotify(x, y, z, meta, flags);
        if (result) {
            changed = true;
            walk.changed(x, y, z);
        }
        return result;
    }

    /**
     * Copies the wanted blocks of one cube without telling their neighbours, because they stood like this before.
     */
    public void copyBlocks(ProjectorSimulationWorld from, int cubeX, int cubeY, int cubeZ, byte[] wanted) {
        ExtendedBlockStorage source = from.getChunkFromChunkCoords(cubeX, cubeZ)
            .getBlockStorageArray()[cubeY];
        if (source == null) return;
        ExtendedBlockStorage[] storages = getChunkFromChunkCoords(cubeX, cubeZ).getBlockStorageArray();
        if (storages[cubeY] == null) storages[cubeY] = new ExtendedBlockStorage(cubeY << 4, false);
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            if (wanted[ProjectorWalk.index(x, y, z)] == 0) continue;
            Block block = source.getBlockByExtId(x, y, z);
            if (block == Blocks.air) continue;
            storages[cubeY].func_150818_a(x, y, z, block);
            storages[cubeY].setExtBlockMetadata(x, y, z, source.getExtBlockMetadata(x, y, z));
            placed++;
        }
    }

    @Override
    protected IChunkProvider createChunkProvider() {
        return new ChunkStore(this);
    }

    @Override
    protected boolean chunkExists(int x, int z) {
        return true;
    }

    @Override
    public boolean spawnEntityInWorld(Entity entity) {
        return false;
    }

    // Items look for entities in the way before every block they place.
    @Override
    public List<Entity> getEntitiesWithinAABBExcludingEntity(Entity except, AxisAlignedBB box,
        IEntitySelector selector) {
        return new ArrayList<>(0);
    }

    @Override
    public void updateEntities() {}

    public void dropRemovedTileEntities() {
        loadedTileEntityList.removeIf(tile -> ((TileEntity) tile).isInvalid());
    }

    @Override
    public void markBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2) {}

    @Override
    protected int func_152379_p() {
        return 0;
    }

    @Override
    public Entity getEntityByID(int id) {
        return null;
    }

    @Override
    public boolean updateLightByType(EnumSkyBlock type, int x, int y, int z) {
        return true;
    }

    public static class ChunkStore implements IChunkProvider {

        private final World world;
        // Keep a full 1024-block scan line resident across consecutive StructureLib passes.
        private static final int CACHE_SIDE = 64;
        private final Chunk[] recent = new Chunk[CACHE_SIDE * CACHE_SIDE];
        private final Long2ObjectOpenHashMap<Chunk> loaded = new Long2ObjectOpenHashMap<>();

        public ChunkStore(World world) {
            this.world = world;
        }

        @Override
        public Chunk loadChunk(int x, int z) {
            return provideChunk(x, z);
        }

        @Override
        public Chunk provideChunk(int x, int z) {
            int index = (x & (CACHE_SIDE - 1)) * CACHE_SIDE + (z & (CACHE_SIDE - 1));
            Chunk chunk = recent[index];
            if (chunk != null && chunk.xPosition == x && chunk.zPosition == z) return chunk;
            long key = ChunkCoordIntPair.chunkXZ2Int(x, z);
            chunk = loaded.get(key);
            if (chunk == null) {
                chunk = new Chunk(world, x, z);
                // Chunk.removeTileEntity does nothing on unloaded chunks, so replaced machines would keep theirs.
                chunk.isChunkLoaded = true;
                loaded.put(key, chunk);
            }
            recent[index] = chunk;
            return chunk;
        }

        @Override
        public boolean chunkExists(int x, int z) {
            return true;
        }

        @Override
        public void populate(IChunkProvider provider, int x, int z) {}

        @Override
        public boolean saveChunks(boolean all, IProgressUpdate progress) {
            return false;
        }

        @Override
        public boolean unloadQueuedChunks() {
            return false;
        }

        @Override
        public boolean canSave() {
            return false;
        }

        @Override
        public String makeString() {
            return "GTNLProjectorSimulation";
        }

        @Override
        public List<BiomeGenBase.SpawnListEntry> getPossibleCreatures(EnumCreatureType type, int x, int y, int z) {
            return null;
        }

        @Override
        public ChunkPosition func_147416_a(World world, String structure, int x, int y, int z) {
            return null;
        }

        @Override
        public int getLoadedChunkCount() {
            return loaded.size();
        }

        @Override
        public void recreateStructures(int x, int z) {}

        @Override
        public void saveExtraData() {}
    }

    public static class EmptySaveHandler implements ISaveHandler, IPlayerFileData, IChunkLoader {

        @Override
        public WorldInfo loadWorldInfo() {
            return null;
        }

        @Override
        public void checkSessionLock() {}

        @Override
        public IChunkLoader getChunkLoader(WorldProvider provider) {
            return this;
        }

        @Override
        public IPlayerFileData getSaveHandler() {
            return this;
        }

        @Override
        public void saveWorldInfoWithPlayer(WorldInfo info, NBTTagCompound player) {}

        @Override
        public void saveWorldInfo(WorldInfo info) {}

        @Override
        public File getWorldDirectory() {
            return null;
        }

        @Override
        public File getMapFileFromName(String name) {
            return null;
        }

        @Override
        public String getWorldDirectoryName() {
            return null;
        }

        @Override
        public Chunk loadChunk(World world, int x, int z) {
            return null;
        }

        @Override
        public void saveChunk(World world, Chunk chunk) {}

        @Override
        public void saveExtraChunkData(World world, Chunk chunk) {}

        @Override
        public void chunkTick() {}

        @Override
        public void saveExtraData() {}

        @Override
        public void flush() {}

        @Override
        public void writePlayerData(EntityPlayer player) {}

        @Override
        public NBTTagCompound readPlayerData(EntityPlayer player) {
            return null;
        }

        @Override
        public String[] getAvailablePlayerDat() {
            return new String[0];
        }
    }
}
