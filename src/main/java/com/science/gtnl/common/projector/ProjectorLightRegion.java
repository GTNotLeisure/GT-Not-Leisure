package com.science.gtnl.common.projector;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.util.ForgeDirection;

import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

// The server samples the chunks. The worker propagates only the captured opacity and emission values.
public class ProjectorLightRegion {

    private static final int BRIGHTEST = 15, SECTIONS = 16, ASK_WORLD = -1, UNKNOWN = -2, CLOCK_CELLS = 64;
    private static final byte WALL = (byte) (BRIGHTEST << 4), AIR = 1 << 4;
    private static final byte[] DARK = new byte[2048];

    // Finds the blocks whose light depends on their place; only the server thread may ask those.
    private static class NoPlace implements IBlockAccess {

        private Block block;
        private boolean asked;

        @Override
        public Block getBlock(int x, int y, int z) {
            asked |= (x | y | z) != 0;
            return block;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            asked = true;
            return null;
        }

        @Override
        public int getLightBrightnessForSkyBlocks(int x, int y, int z, int least) {
            asked = true;
            return 0;
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            asked = true;
            return 0;
        }

        @Override
        public int isBlockProvidingPowerTo(int x, int y, int z, int side) {
            asked = true;
            return 0;
        }

        @Override
        public boolean isAirBlock(int x, int y, int z) {
            asked = true;
            return false;
        }

        @Override
        public BiomeGenBase getBiomeGenForCoords(int x, int z) {
            asked = true;
            return BiomeGenBase.plains;
        }

        @Override
        public int getHeight() {
            return SECTIONS << 4;
        }

        @Override
        public boolean extendedLevelsInChunkCache() {
            return false;
        }

        @Override
        public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean otherwise) {
            asked = true;
            return otherwise;
        }
    }

    private final World world;
    private final boolean hasSky;
    // One chunk more than asked for on every side, as light from there reaches in.
    private final int minX, minZ, width, depth, sections, sizeX, sizeY, sizeZ, stepZ;
    private final Chunk[] chunks;
    private final int[] heights, present;
    private final boolean[] stale;
    private final Reference2IntOpenHashMap<Block> known = new Reference2IntOpenHashMap<>();
    // Four bits of opacity and four of light, in columns with a wall at both ends.
    private final byte[] cells;
    private final IntArrayList placed = new IntArrayList();
    private final Int2ByteOpenHashMap lamps = new Int2ByteOpenHashMap();
    private final IntArrayList[] levels = new IntArrayList[BRIGHTEST + 1];
    private final byte[][] sky, block;
    private final NoPlace nowhere = new NoPlace();
    private int cursor, asked;

    public ProjectorLightRegion(World world, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        this.world = world;
        known.defaultReturnValue(UNKNOWN);
        hasSky = !world.provider.hasNoSky;
        width = maxChunkX - minChunkX + 3;
        depth = maxChunkZ - minChunkZ + 3;
        minX = minChunkX - 1 << 4;
        minZ = minChunkZ - 1 << 4;
        chunks = new Chunk[width * depth];
        present = new int[chunks.length];
        stale = new boolean[chunks.length];
        int top = 0;
        for (int i = 0; i < chunks.length; i++) {
            int x = (minX >> 4) + i % width, z = (minZ >> 4) + i / width;
            if (!world.getChunkProvider()
                .chunkExists(x, z)) {
                present[i] = -1;
                continue;
            }
            chunks[i] = world.getChunkFromChunkCoords(x, z);
            top = Math.max(top, chunks[i].getTopFilledSegment() >> 4);
        }
        sections = Math.min(SECTIONS, top + 2);
        sizeX = width << 4;
        sizeZ = depth << 4;
        sizeY = (sections << 4) + 2;
        stepZ = sizeY * sizeX;
        heights = new int[sizeX * sizeZ];
        cells = new byte[stepZ * sizeZ];
        Arrays.fill(cells, AIR);
        sky = new byte[chunks.length * sections][];
        block = new byte[chunks.length * sections][];
        for (int level = 0; level < levels.length; level++) levels[level] = new IntArrayList();
    }

    // A block change after sampling belongs to the next pass, even if this one is still being solved.
    public void invalidate(int chunkX, int chunkZ) {
        int x = chunkX - (minX >> 4), z = chunkZ - (minZ >> 4);
        if (x >= 0 && z >= 0 && x < width && z < depth) stale[z * width + x] = true;
    }

    public boolean capture(long deadline) {
        while (cursor < chunks.length * sections) {
            int i = cursor / sections, section = cursor++ % sections;
            Chunk chunk = chunks[i];
            if (chunk == null || !chunk.isChunkLoaded) {
                present[i] = -1;
                cursor = (i + 1) * sections;
                continue;
            }
            int x = i % width << 4, z = i / width << 4;
            if (section == 0) {
                for (int row = 0; row < 16; row++)
                    System.arraycopy(chunk.heightMap, row << 4, heights, (z + row) * sizeX + x, 16);
            }
            ExtendedBlockStorage storage = chunk.getBlockStorageArray()[section];
            if (storage == null) continue;
            present[i] |= 1 << section;
            if (!storage.isEmpty()) read(storage, x, section << 4, z);
            if (System.nanoTime() >= deadline) return false;
        }
        return askWorld(deadline);
    }

    private void read(ExtendedBlockStorage storage, int x, int y, int z) {
        Block last = Blocks.air;
        int light = 1;
        for (int i = 0; i < 4096; i++) {
            Block found = storage.getBlockByExtId(i & 15, i >> 8, i >> 4 & 15);
            if (found != last) {
                last = found;
                light = known.getInt(found);
                if (light == UNKNOWN) {
                    light = lightOf(found, nowhere);
                    known.put(found, light);
                }
            }
            if (light == 1) continue;
            int cell = column(x + (i & 15), z + (i >> 4 & 15)) + y + (i >> 8) + 1;
            if (light == ASK_WORLD) placed.add(cell);
            else put(cell, light & BRIGHTEST, light >> 4);
        }
    }

    private static int lightOf(Block block, NoPlace nowhere) {
        nowhere.block = block;
        nowhere.asked = false;
        try {
            int opacity = block.getLightOpacity(nowhere, 0, 0, 0), light = block.getLightValue(nowhere, 0, 0, 0);
            return nowhere.asked ? ASK_WORLD : limit(opacity, 1) | limit(light, 0) << 4;
        } catch (RuntimeException e) {
            return ASK_WORLD;
        }
    }

    private static int limit(int light, int least) {
        return Math.max(least, Math.min(BRIGHTEST, light));
    }

    private void put(int cell, int opacity, int emission) {
        cells[cell] = (byte) (opacity << 4);
        if (emission != 0) lamps.put(cell, (byte) emission);
    }

    private int lightAt(Block block, int x, int y, int z) {
        try {
            return limit(block.getLightOpacity(world, x, y, z), 1) | limit(block.getLightValue(world, x, y, z), 0) << 4;
        } catch (RuntimeException e) {
            // A tile can disappear before its block finishes updating.
            return limit(block.getLightOpacity(), 1) | limit(block.getLightValue(), 0) << 4;
        }
    }

    public boolean contains(int x, int y, int z) {
        return y >= 0 && y < SECTIONS << 4 && x > minX && z > minZ && x < minX + sizeX - 1 && z < minZ + sizeZ - 1;
    }

    // Called on the server after the worker finishes. The low nibble now holds propagated light, not emission.
    public boolean changed(int x, int y, int z) {
        int localX = x - minX, localZ = z - minZ;
        int index = (localZ >> 4) * width + (localX >> 4);
        Chunk chunk = chunks[index];
        if (!world.getChunkProvider()
            .chunkExists(x >> 4, z >> 4)) return present[index] != -1;
        if (present[index] == -1 || !chunk.isChunkLoaded || world.getChunkFromChunkCoords(x >> 4, z >> 4) != chunk)
            return true;
        int start = column(localX, localZ);
        if (hasSky && heights[start / sizeY] != chunk.getHeightValue(x & 15, z & 15)) return true;
        int cell = start + y + 1;
        int sampled = y >= sizeY - 2 ? 1 : (cells[cell] >> 4 & BRIGHTEST) | lamps.get(cell) << 4;
        return sampled != lightAt(chunk.getBlock(x & 15, y, z & 15), x, y, z);
    }

    private boolean askWorld(long deadline) {
        while (asked < placed.size()) {
            int cell = placed.getInt(asked++), x = cell / sizeY % sizeX, z = cell / stepZ, y = cell % sizeY - 1;
            if (!isOpen(x, z)) continue;
            int index = (z >> 4) * width + (x >> 4);
            Chunk chunk = chunks[index];
            if (!chunk.isChunkLoaded) {
                present[index] = -1;
                continue;
            }
            int light = lightAt(chunk.getBlock(x & 15, y, z & 15), minX + x, y, minZ + z);
            put(cell, light & BRIGHTEST, light >> 4);
            if (asked % CLOCK_CELLS == 0 && System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    public void solve() {
        for (int z = 0; z < sizeZ; z++) for (int x = 0; x < sizeX; x++) {
            int start = column(x, z);
            if (!isOpen(x, z)) Arrays.fill(cells, start, start + sizeY, WALL);
            else cells[start] = cells[start + sizeY - 1] = WALL;
        }
        if (hasSky) {
            for (int z = 0; z < sizeZ; z++) for (int x = 0; x < sizeX; x++) if (isOpen(x, z)) openSky(x, z);
            spread();
            collect(sky, true);
            if (!lamps.isEmpty()) for (int cell = 0; cell < cells.length; cell++) cells[cell] &= WALL;
        }
        var sources = lamps.int2ByteEntrySet()
            .fastIterator();
        while (sources.hasNext()) {
            var source = sources.next();
            int cell = source.getIntKey();
            if (isOpen(cell / sizeY % sizeX, cell / stepZ)) raise(cell, source.getByteValue());
        }
        spread();
        collect(block, false);
    }

    private int column(int x, int z) {
        return (z * sizeX + x) * sizeY;
    }

    // The outermost cells are too far away to matter, so they are walls like the chunks that are not loaded.
    private boolean isOpen(int x, int z) {
        return x > 0 && z > 0 && x < sizeX - 1 && z < sizeZ - 1 && present[(z >> 4) * width + (x >> 4)] != -1;
    }

    // Only the open cells beside or above a covered one have anything to pass on.
    private void openSky(int x, int z) {
        int start = column(x, z), own = start / sizeY, open = heights[own], tallest = Math
            .max(Math.max(heights[own - 1], heights[own + 1]), Math.max(heights[own - sizeX], heights[own + sizeX]));
        for (int y = open; y < sizeY - 2; y++) {
            cells[start + y + 1] |= BRIGHTEST;
            if (y < tallest || y == open && cells[start + y] != WALL) levels[BRIGHTEST].add(start + y + 1);
        }
    }

    private void spread() {
        for (int level = BRIGHTEST; level > 1; level--) {
            IntArrayList queue = levels[level];
            for (int i = 0; i < queue.size(); i++) {
                int cell = queue.getInt(i);
                if ((cells[cell] & BRIGHTEST) != level) continue;
                lighten(cell - 1, level);
                lighten(cell + 1, level);
                lighten(cell - sizeY, level);
                lighten(cell + sizeY, level);
                lighten(cell - stepZ, level);
                lighten(cell + stepZ, level);
            }
            queue.clear();
        }
        levels[1].clear();
    }

    private void lighten(int cell, int from) {
        raise(cell, from - (cells[cell] >> 4 & BRIGHTEST));
    }

    private void raise(int cell, int light) {
        if (light <= (cells[cell] & BRIGHTEST)) return;
        cells[cell] = (byte) (cells[cell] & WALL | light);
        levels[light].add(cell);
    }

    // Leaves out the sections that hold nothing but plain daylight or darkness and do not exist yet.
    private void collect(byte[][] result, boolean isSky) {
        for (int z = 1; z < depth - 1; z++) for (int x = 1; x < width - 1; x++) {
            int mask = present[z * width + x];
            if (mask == -1) continue;
            for (int section = 0; section < sections; section++) {
                boolean plain = (mask & 1 << section) == 0;
                int index = section * present.length + z * width + x;
                // With no emitters in the sampled region even existing sections must lose their old light.
                if (!isSky && lamps.isEmpty()) {
                    if (!plain) result[index] = DARK;
                    continue;
                }
                byte[] light = new byte[2048];
                for (int column = 0; column < 256; column++) {
                    int start = column((x << 4) + (column & 15), (z << 4) + (column >> 4)) + (section << 4) + 1,
                        height = heights[start / sizeY] - (section << 4);
                    for (int y = 0; y < 16; y++) {
                        int value = cells[start + y] & BRIGHTEST;
                        light[(y << 8 | column) >> 1] |= (byte) (value << (column & 1) * 4);
                        plain &= value == (isSky && y >= height ? BRIGHTEST : 0);
                    }
                }
                if (!plain) result[index] = light;
            }
        }
    }

    /** Tells for every chunk which of its sections got other light. */
    public void apply(SectionConsumer changed) {
        for (int i = 0; i < chunks.length; i++) {
            Chunk chunk = chunks[i];
            if (chunk == null || !chunk.isChunkLoaded
                || stale[i]
                || !world.getChunkProvider()
                    .chunkExists(chunk.xPosition, chunk.zPosition)
                || world.getChunkFromChunkCoords(chunk.xPosition, chunk.zPosition) != chunk) continue;
            int mask = 0;
            for (int section = 0; section < sections; section++) {
                int index = section * chunks.length + i;
                if (write(chunk, section, EnumSkyBlock.Sky, sky[index])
                    | write(chunk, section, EnumSkyBlock.Block, block[index])) mask |= 1 << section;
            }
            if (mask == 0) continue;
            chunk.setChunkModified();
            changed.accept(chunk.xPosition, chunk.zPosition, mask);
        }
    }

    private static boolean write(Chunk chunk, int section, EnumSkyBlock type, byte[] light) {
        if (light == null) return false;
        // Setting any light makes the missing section.
        if (chunk.getBlockStorageArray()[section] == null)
            chunk.setLightValue(type, 0, section << 4, 0, light[0] & BRIGHTEST);
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[section];
        NibbleArray before = type == EnumSkyBlock.Sky ? storage.getSkylightArray() : storage.getBlocklightArray();
        if (before == null || Arrays.equals(before.data, light)) return false;
        System.arraycopy(light, 0, before.data, 0, light.length);
        return true;
    }

    public interface SectionConsumer {

        /** The mask has one bit for each section, from the bottom up. */
        void accept(int chunkX, int chunkZ, int sections);
    }
}
