package com.science.gtnl.common.projector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldServer;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.Ticket;
import net.minecraftforge.common.ForgeChunkManager.Type;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.compat.serverutilities.StationChunks;

import it.unimi.dsi.fastutil.longs.LongArrayList;

// Forge copies its whole table for each ticket change. Hold loaded chunks while the job has time left.
public class ProjectorChunks {

    public static final int HOLDS_PER_TICK = 8, LOADS_PER_TICK = 32, LOAD_TICKS = 200;
    private static final int MAX_PENDING_LOADS = 8;
    private static final Map<UUID, ProjectorChunks> HOLDING = new HashMap<>();
    private static final Deque<Ticket> RELEASING = new ArrayDeque<>();
    private static Iterator<ChunkCoordIntPair> releasing;

    private final LongArrayList chunks = new LongArrayList();
    private final List<Ticket> tickets = new ArrayList<>();
    private Box area;
    private Box site;
    private int dimension, cursor, loading, waited, onLastTicket;
    private boolean ticketLimit;

    public static void register() {
        StationChunks.register(ProjectorOrders::save);
        ForgeChunkManager.setForcedChunkLoadingCallback(
            ScienceNotLeisure.instance,
            (tickets, world) -> { for (Ticket ticket : tickets) ForgeChunkManager.releaseTicket(ticket); });
    }

    boolean reserve(EntityPlayerMP owner, Box bounds) {
        dimension = owner.dimension;
        for (Map.Entry<UUID, ProjectorChunks> entry : HOLDING.entrySet()) {
            if (entry.getKey()
                .equals(owner.getUniqueID())) continue;
            ProjectorChunks job = entry.getValue();
            Box other = job.site;
            if (other != null && job.dimension == dimension
                && other.minX() <= bounds.maxX()
                && other.maxX() >= bounds.minX()
                && other.minY() <= bounds.maxY()
                && other.maxY() >= bounds.minY()
                && other.minZ() <= bounds.maxZ()
                && other.maxZ() >= bounds.minZ()) return false;
        }
        site = bounds;
        hold(owner);
        add(bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
        return true;
    }

    public void add(int minX, int minZ, int maxX, int maxZ) {
        area = new Box(minX, 0, minZ, maxX - minX + 1, 256, maxZ - minZ + 1);
        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++)
                chunks.add(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ));
        }
    }

    // Forge generates new chunks inline, but completes queued reads on a later server tick.
    public boolean load(EntityPlayerMP owner, long deadline) {
        if (cursor == 0 && site == null) hold(owner);
        WorldServer world = (WorldServer) owner.worldObj;
        ChunkProviderServer provider = world.theChunkProviderServer;
        if (loading > 0) waited++;
        int started = 0;
        long reserve = 0;
        while (cursor < chunks.size() && started < LOADS_PER_TICK && loading < MAX_PENDING_LOADS) {
            long began = System.nanoTime();
            if (began >= deadline - reserve) break;
            long packed = chunks.getLong(cursor++);
            int chunkX = (int) packed, chunkZ = (int) (packed >> 32);
            boolean pinned = owner instanceof StationOperator operator && operator.holds(chunkX, chunkZ);
            Ticket ticket = pinned ? null : ticketIn(world);
            if (ticket != null) {
                ForgeChunkManager.forceChunk(ticket, new ChunkCoordIntPair(chunkX, chunkZ));
                onLastTicket++;
            }
            if (!provider.chunkExists(chunkX, chunkZ)) {
                started++;
                loading++;
                provider.loadChunk(chunkX, chunkZ, this::loaded);
            }
            // Include the cost of copying Forge's ticket table in the estimate for the next chunk.
            reserve = Math.max(reserve, System.nanoTime() - began);
        }
        return cursor == chunks.size() && loading == 0;
    }

    private void loaded() {
        loading--;
        waited = 0;
    }

    boolean timedOut() {
        return waited >= LOAD_TICKS;
    }

    private void hold(EntityPlayerMP owner) {
        dimension = owner.dimension;
        ProjectorChunks before = HOLDING.put(owner.getUniqueID(), this);
        if (before != null && before != this) RELEASING.addAll(before.tickets);
    }

    private Ticket ticketIn(WorldServer world) {
        // Only this job adds chunks, and Forge's getChunkList makes a full copy.
        if (!tickets.isEmpty()) {
            Ticket last = tickets.get(tickets.size() - 1);
            if (last.getChunkListDepth() <= 0 || onLastTicket < last.getChunkListDepth()) return last;
        }
        if (ticketLimit) return null;
        Ticket ticket = ForgeChunkManager.requestTicket(ScienceNotLeisure.instance, world, Type.NORMAL);
        if (ticket != null) {
            tickets.add(ticket);
            onLastTicket = 0;
        } else ticketLimit = true;
        return ticket;
    }

    public static void tick() {
        if (!HOLDING.isEmpty()) HOLDING.entrySet()
            .removeIf(entry -> {
                ProjectorChunks job = entry.getValue();
                if (ProjectorServer.busy(entry.getKey()) || !ProjectorLight.settle(job.dimension, job.area))
                    return false;
                RELEASING.addAll(job.tickets);
                return true;
            });
        if (RELEASING.isEmpty()) return;
        long deadline = System.nanoTime() + 1_000_000L;
        for (int left = HOLDS_PER_TICK; left > 0 && !RELEASING.isEmpty(); left--) {
            if (left < HOLDS_PER_TICK && System.nanoTime() >= deadline) break;
            Ticket ticket = RELEASING.peek();
            boolean loaded = DimensionManager.getWorld(ticket.world.provider.dimensionId) == ticket.world;
            if (loaded && releasing == null) releasing = ticket.getChunkList()
                .iterator();
            if (loaded && releasing.hasNext()) {
                ForgeChunkManager.unforceChunk(ticket, releasing.next());
                continue;
            }
            if (loaded) ForgeChunkManager.releaseTicket(ticket);
            RELEASING.poll();
            releasing = null;
        }
    }

    // Forge drops its own tables with the worlds, so the tickets must not be released here.
    public static void clear() {
        StationChunks.clear();
        HOLDING.clear();
        RELEASING.clear();
        releasing = null;
    }
}
