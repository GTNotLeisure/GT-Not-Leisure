package com.science.gtnl.common.nac;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import com.science.gtnl.common.nac.NacProviderConfig.ListMode;
import com.science.gtnl.config.NacChatConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.ints.Int2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class NacBlockSurvey {

    public record Snapshot(List<NacObservation> details, String histogram, int types, long total,
        List<String> countPages) {}

    private final EntityPlayer player;
    private final IGregTechTileEntity controller;
    private final WorldServer world;
    private final int cx, cy, cz;
    private final int radius = Math.max(0, Math.min(65536, NacChatConfig.radius));
    private final long radiusSquared = (long) radius * radius;
    private final boolean whitelist;
    private final LongOpenHashSet listed = new LongOpenHashSet();
    private final LongArrayList grants = new LongArrayList();
    private int loadedChunkIndex = -1;
    private boolean loadedChunksStarted;
    private Chunk currentChunk;
    private final Int2LongLinkedOpenHashMap counts = new Int2LongLinkedOpenHashMap();
    private final List<NacObservation> details = new ArrayList<>();
    private int target, row;
    private long total;

    public NacBlockSurvey(EntityPlayer player, IGregTechTileEntity controller, NacProviderConfig config) {
        this.player = player;
        this.controller = controller;
        world = (WorldServer) player.worldObj;
        cx = controller.getXCoord();
        cy = controller.getYCoord();
        cz = controller.getZCoord();
        whitelist = config.readListMode == ListMode.WHITELIST;
        for (var grant : config.readGrants) {
            // Shared results require a grant for everyone and respect every exclusion.
            if (grant.dimension != world.provider.dimensionId || whitelist && grant.player != null
                || grant.y < 0
                || grant.y >= world.getHeight()
                || !inside(grant.x, grant.y, grant.z)) continue;
            long position = position(grant.x, grant.y, grant.z);
            if (listed.add(position) && whitelist) grants.add(position);
        }
    }

    private static long position(int x, int y, int z) {
        return ((long) x & 0x3ffffff) << 38 | ((long) z & 0x3ffffff) << 12 | y;
    }

    private boolean inside(int x, int y, int z) {
        long dx = (long) x - cx, dy = (long) y - cy, dz = (long) z - cz;
        return Math.abs(dx) <= radius && Math.abs(dz) <= radius && dx * dx + dy * dy + dz * dz <= radiusSquared;
    }

    public boolean advance(long deadline) {
        if (whitelist) {
            while (target < grants.size() && System.nanoTime() < deadline) scanGrant(target++);
            return target == grants.size();
        }
        while (System.nanoTime() < deadline) {
            if (currentChunk == null) {
                List<Chunk> loaded = world.theChunkProviderServer.loadedChunks;
                if (!loadedChunksStarted) {
                    loadedChunkIndex = loaded.size() - 1;
                    loadedChunksStarted = true;
                }
                loadedChunkIndex = Math.min(loadedChunkIndex, loaded.size() - 1);
                if (loadedChunkIndex < 0) return true;
                Chunk candidate = loaded.get(loadedChunkIndex--);
                if (candidate != null && candidate.isChunkLoaded) {
                    int x = candidate.xPosition << 4;
                    int z = candidate.zPosition << 4;
                    int closestX = Math.max(x, Math.min(cx, x + 15));
                    int closestZ = Math.max(z, Math.min(cz, z + 15));
                    if (inside(closestX, cy, closestZ)) currentChunk = candidate;
                }
                continue;
            }
            if (!currentChunk.isChunkLoaded || scanRows(currentChunk)) {
                currentChunk = null;
                row = 0;
            }
        }
        return false;
    }

    private void scanGrant(int index) {
        long position = grants.getLong(index);
        int x = (int) (position >> 38), y = (int) (position & 4095), z = (int) (position << 26 >> 38);
        Chunk chunk = loaded(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4));
        if (chunk != null) count(chunk, x & 15, y, z & 15, chunk.getBlock(x & 15, y, z & 15));
    }

    private Chunk loaded(long key) {
        Chunk chunk = (Chunk) world.theChunkProviderServer.loadedChunkHashMap.getValueByKey(key);
        return chunk != null && chunk.isChunkLoaded ? chunk : null;
    }

    private boolean scanRows(Chunk chunk) {
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        int baseX = chunk.xPosition << 4, baseZ = chunk.zPosition << 4;
        int end = Math.min(sections.length << 8, row + 8);
        while (row < end) {
            int section = row >> 8;
            ExtendedBlockStorage storage = sections[section];
            if (storage == null || storage.isEmpty()
                || (section << 4) > cy + radius
                || (section << 4) + 15 < cy - radius) {
                row = (section + 1) << 8;
                continue;
            }
            int y = row >> 4, z = row++ & 15;
            long dy = (long) y - cy, dz = (long) baseZ + z - cz;
            long remaining = radiusSquared - dy * dy - dz * dz;
            if (remaining < 0) continue;
            int reach = (int) Math.sqrt(remaining);
            int maxX = Math.min(15, cx + reach - baseX);
            for (int x = Math.max(0, cx - reach - baseX); x <= maxX; x++) {
                Block block = storage.getBlockByExtId(x, y & 15, z);
                if (block != Blocks.air && (listed.isEmpty() || !listed.contains(position(baseX + x, y, baseZ + z))))
                    count(chunk, x, y, z, block);
            }
        }
        return row >= sections.length << 8;
    }

    private void count(Chunk chunk, int x, int y, int z, Block block) {
        if (block == null || block == Blocks.air) return;
        int meta = chunk.getBlockMetadata(x, y, z);
        if (!chunk.chunkTileEntityMap.isEmpty() && block.hasTileEntity(meta)) {
            TileEntity tile = chunk.chunkTileEntityMap.get(new ChunkPosition(x, y, z));
            if (tile != null && (tile.isInvalid()
                || tile instanceof IGregTechTileEntity gt && !NacObservation.canShareMachine(gt, player))) return;
            meta = NacObservation.displayMetadata(tile, meta);
            if (tile != null && details.size() < 32 && NacObservation.supports(tile)) NacObservation
                .read(details, player, controller, (chunk.xPosition << 4) + x, y, (chunk.zPosition << 4) + z);
        }
        counts.addTo(Block.getIdFromBlock(block) << 16 | meta & 65535, 1L);
        total++;
    }

    public Snapshot snapshot(int characterBudget) {
        StringBuilder table = new StringBuilder();
        StringBuilder page = new StringBuilder();
        List<String> pages = new ArrayList<>();
        int written = 0;
        int displayBytes = 0;
        for (var entries = counts.int2LongEntrySet()
            .fastIterator(); entries.hasNext();) {
            var entry = entries.next();
            int key = entry.getIntKey();
            String id = Block.blockRegistry.getNameForObject(Block.getBlockById(key >>> 16));
            String line = "[@" + id + "#" + (key & 65535) + "] " + entry.getLongValue() + "\n";
            boolean includeInPrompt = table.length() + line.length() <= characterBudget;
            if (includeInPrompt) {
                table.append(line);
                written++;
            }
            if (displayBytes < 24000) {
                if (page.length() >= 1800) {
                    pages.add(page.toString());
                    page.setLength(0);
                }
                int start = page.length();
                page.append(key)
                    .append('=')
                    .append(entry.getLongValue())
                    .append('\n');
                displayBytes += page.length() - start;
            } else if (!includeInPrompt) break;
        }
        String scope = "Read-only block census within " + radius
            + " blocks of the NAC, loaded chunks and permitted positions only. "
            + "Air excluded. "
            + total
            + " blocks, "
            + counts.size()
            + " ID/meta variants. "
            + written
            + " types listed. Use these counts directly; preserve each [@registry:name#meta] marker for localization.\n";
        if (!page.isEmpty()) pages.add(page.toString());
        return new Snapshot(List.copyOf(details), scope + table, counts.size(), total, List.copyOf(pages));
    }
}
