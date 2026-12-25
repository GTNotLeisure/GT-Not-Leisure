package com.science.gtnl.client.projector;

import static com.science.gtnl.common.projector.ProjectorSite.CORRECT;
import static com.science.gtnl.common.projector.ProjectorSite.MISSING;
import static com.science.gtnl.common.projector.ProjectorSite.UNKNOWN;
import static com.science.gtnl.common.projector.ProjectorSite.UNLOADED;
import static com.science.gtnl.common.projector.ProjectorSite.WRONG;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;

import com.google.common.primitives.Ints;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorHiddenPacket;
import com.science.gtnl.common.projector.ProjectorBlocks;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorSite;
import com.science.gtnl.common.projector.ProjectorStructure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

@SideOnly(Side.CLIENT)
public class ProjectorCheck {

    private static final int CELLS_PER_TICK = 16384, CELLS_PER_CLOCK = 128, RECHECK_TICKS = 20, FULL_SCAN_TICKS = 600,
        ASK_TICKS = 25;
    private static final long NANOS_PER_TICK = 2_000_000L;

    public ProjectorStructure structure;
    public ProjectorSite site;
    public ExtendedFacing facing;
    public int originX, originY, originZ;
    public byte[] status = new byte[0];
    public int[] worldX = new int[0], worldY = new int[0], worldZ = new int[0];
    public int correct, missing, wrong, unloaded, kept;

    private record Place(ProjectorPlan.Settings settings, int dimension, int x, int y, int z, ExtendedFacing facing,
        List<Integer> offsets) {}

    public boolean scanned, announced;
    private Place place;
    public int revision, wrongRevision;
    private World world;
    private final Long2IntOpenHashMap byPosition = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<IntArrayList> byChunk = new Long2ObjectOpenHashMap<>();
    private final BitSet dirty = new BitSet();
    private final IntArrayList machineCells = new IntArrayList();
    private boolean[] keptCells = new boolean[0];
    private final BitSet hidden = new BitSet();
    private final BitSet excluded = new BitSet();
    private final BitSet wrongCells = new BitSet();
    private int projectionRevision;
    private int cursor, dirtyCursor, ticks, askTicks, askRevision, askCopy;

    public ProjectorCheck() {
        byPosition.defaultReturnValue(-1);
    }

    public boolean isActive() {
        return structure != null;
    }

    public void clear() {
        if (structure == null) return;
        structure = null;
        site = null;
        worldX = worldY = worldZ = new int[0];
        world = null;
        status = new byte[0];
        keptCells = new boolean[0];
        byPosition.clear();
        byChunk.clear();
        dirty.clear();
        hidden.clear();
        excluded.clear();
        wrongCells.clear();
        machineCells.clear();
        correct = missing = wrong = unloaded = kept = 0;
        scanned = false;
    }

    public void update(World current, ProjectorStructure target, ExtendedFacing targetFacing, int x, int y, int z,
        int[] offsets) {
        if (target != structure || targetFacing != facing
            || current != world
            || x != originX
            || y != originY
            || z != originZ
            || !Arrays.equals(offsets, site.offsets)) rebuild(current, target, targetFacing, x, y, z, offsets);
        if (scanned && ++ticks % RECHECK_TICKS == 0) recheck();
        int share = cursor < status.length ? 2 : 1;
        long now = System.nanoTime();
        int used = evaluateQueued(CELLS_PER_TICK / share, now + NANOS_PER_TICK / share);
        scan(CELLS_PER_TICK - used, now + NANOS_PER_TICK);
        if (cursor >= status.length) scanned = true;
    }

    // Keep scanned as it is here: the old results stay valid until their own cell is checked again.
    private void recheck() {
        if (ticks % FULL_SCAN_TICKS == 0 && cursor >= status.length) {
            cursor = 0;
            return;
        }
        // The id of a GT machine comes with its tile entity data, later than the block change that queued the cell.
        for (int i = 0; i < machineCells.size(); i++) {
            int cell = machineCells.getInt(i);
            if (status[cell] != CORRECT) dirty.set(cell);
        }
    }

    private int evaluateQueued(int limit, long deadline) {
        int done = 0;
        while (done < limit) {
            int cell = dirty.nextSetBit(dirtyCursor);
            if (cell < 0) {
                if (dirtyCursor == 0) return done;
                dirtyCursor = 0;
                continue;
            }
            dirty.clear(cell);
            dirtyCursor = cell + 1;
            evaluate(cell);
            if (++done % CELLS_PER_CLOCK == 0 && System.nanoTime() >= deadline) return done;
        }
        return done;
    }

    private void scan(int limit, long deadline) {
        int end = Math.min(status.length, cursor + limit);
        while (cursor < end) {
            evaluate(cursor);
            if (++cursor % CELLS_PER_CLOCK == 0 && System.nanoTime() >= deadline) return;
        }
    }

    // Must match what ProjectorBlocks.breakAsPlayer leaves in the way.
    private boolean keeps(int cell) {
        int x = worldX[cell], y = worldY[cell], z = worldZ[cell];
        return !site.facesWrong(world, cell) && (ProjectorBlocks.isProtected(world.getTileEntity(x, y, z))
            || ProjectorBlocks.isUnbreakable(world, world.getBlock(x, y, z), x, y, z));
    }

    // Only the server knows which blocks a formed machine has turned into an animation.
    public void askHidden() {
        if (!scanned || missing == 0 && kept == 0) return;
        if (askRevision != revision) {
            askRevision = revision;
            askTicks = askCopy = 0;
        }
        if (askCopy >= copies() || ++askTicks % ASK_TICKS != 0) return;
        while (askCopy < copies()) {
            int copy = askCopy++, x = originX + site.offsets[copy * 3], y = originY + site.offsets[copy * 3 + 1],
                z = originZ + site.offsets[copy * 3 + 2], controller = indexAt(x, y, z);
            if (controller < 0 || status[controller] != CORRECT || !lacksBlocks(copy)) continue;
            ScienceNotLeisure.network.sendToServer(new ProjectorHiddenPacket(x, y, z));
            return;
        }
    }

    private boolean lacksBlocks(int copy) {
        for (int cell = copy * site.perCopy, end = cell + site.perCopy; cell < end; cell++)
            if (status[cell] == MISSING || keptCells[cell]) return true;
        return false;
    }

    public void hide(int x, int y, int z, long[] positions) {
        if (structure == null || !site.isController(x, y, z)) return;
        for (long position : positions) {
            int cell = byPosition.get(position);
            if (cell < 0 || status[cell] != MISSING && !keptCells[cell] || !site.mayBeHidden(cell)) continue;
            hidden.set(cell);
            queue(cell);
        }
    }

    public boolean buildable() {
        return missing > 0 || wrong > kept;
    }

    public boolean isComplete() {
        return scanned && status.length > 0 && missing == 0 && wrong == 0 && unloaded == 0;
    }

    // Indices count every copy; the structure cell of one is site.local(index).
    public int indexAt(int x, int y, int z) {
        int index = byPosition.get(CoordinatePacker.pack(x, y, z));
        return structure != null && index >= 0 && site.isBlock(index) ? index : -1;
    }

    public int copies() {
        return site == null ? 1 : site.copies();
    }

    public int projectionRevision() {
        return projectionRevision;
    }

    public int nextWrongCell(int from) {
        return wrongCells.nextSetBit(from);
    }

    public BitSet excludedFromProjection(int copy) {
        int first = copy * site.perCopy;
        return excluded.get(first, first + structure.size);
    }

    public int firstCellAlong(Vec3 start, Vec3 direction, double length) {
        if (structure == null) return -1;
        int x = MathHelper.floor_double(start.xCoord), y = MathHelper.floor_double(start.yCoord),
            z = MathHelper.floor_double(start.zCoord);
        int stepX = direction.xCoord > 0 ? 1 : -1, stepY = direction.yCoord > 0 ? 1 : -1,
            stepZ = direction.zCoord > 0 ? 1 : -1;
        double deltaX = Math.abs(1 / direction.xCoord), deltaY = Math.abs(1 / direction.yCoord),
            deltaZ = Math.abs(1 / direction.zCoord);
        double nextX = boundary(start.xCoord, x, direction.xCoord, deltaX),
            nextY = boundary(start.yCoord, y, direction.yCoord, deltaY),
            nextZ = boundary(start.zCoord, z, direction.zCoord, deltaZ);
        while (true) {
            double distance;
            if (nextX <= nextY && nextX <= nextZ) {
                distance = nextX;
                x += stepX;
                nextX += deltaX;
            } else if (nextY <= nextZ) {
                distance = nextY;
                y += stepY;
                nextY += deltaY;
            } else {
                distance = nextZ;
                z += stepZ;
                nextZ += deltaZ;
            }
            if (distance > length) return -1;
            int index = indexAt(x, y, z);
            if (index >= 0) return index;
        }
    }

    private static double boundary(double start, int block, double direction, double delta) {
        if (direction == 0) return Double.POSITIVE_INFINITY;
        return (direction > 0 ? block + 1 - start : start - block) * delta;
    }

    public void blockChanged(World changed, int x, int y, int z) {
        if (changed != world || structure == null) return;
        int cell = byPosition.get(CoordinatePacker.pack(x, y, z));
        if (cell >= 0) queue(cell);
    }

    public void chunkReceived(int chunkX, int chunkZ) {
        IntArrayList cells = byChunk.get(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ));
        if (cells == null) return;
        for (int i = 0; i < cells.size(); i++) queue(cells.getInt(i));
    }

    private void queue(int cell) {
        if (scanned || cell < cursor) dirty.set(cell);
    }

    public boolean covers(ProjectorPlan plan) {
        return structure != null && plan.isPlaced()
            && plan.dimension == world.provider.dimensionId
            && plan.x == originX
            && plan.y == originY
            && plan.z == originZ
            && plan.facing == facing
            && ProjectorStructures.get(plan.settings()) == structure
            && (plan.isStacked()
                ? Arrays
                    .equals(ProjectorClient.shownOffsets(plan, structure, structure.worldBounds(facing)), site.offsets)
                : site.copies() == 1);
    }

    private void rebuild(World current, ProjectorStructure target, ExtendedFacing targetFacing, int x, int y, int z,
        int[] offsets) {
        clear();
        world = current;
        structure = target;
        facing = targetFacing;
        originX = x;
        originY = y;
        originZ = z;
        site = new ProjectorSite(target, targetFacing, x, y, z, offsets);
        int total = site.total();
        status = new byte[total];
        keptCells = new boolean[total];
        worldX = site.worldX;
        worldY = site.worldY;
        worldZ = site.worldZ;
        byPosition.ensureCapacity(total);
        for (int cell = 0; cell < total; cell++) {
            if (site.isShadowed(cell)) continue;
            if (site.isBlock(cell) && target.machines[site.local(cell)] > 0) machineCells.add(cell);
            byPosition.put(CoordinatePacker.pack(worldX[cell], worldY[cell], worldZ[cell]), cell);
            byChunk
                .computeIfAbsent(
                    ChunkCoordIntPair.chunkXZ2Int(worldX[cell] >> 4, worldZ[cell] >> 4),
                    k -> new IntArrayList())
                .add(cell);
        }
        cursor = dirtyCursor = ticks = 0;
        // Taking the projector in hand again checks the same place anew, which must not be announced twice.
        Place next = new Place(
            target.settings,
            current.provider.dimensionId,
            x,
            y,
            z,
            targetFacing,
            Ints.asList(offsets));
        announced &= next.equals(place);
        place = next;
        revision++;
        projectionRevision++;
        wrongRevision++;
    }

    private void evaluate(int cell) {
        byte next = site.compute(world, cell);
        boolean keep = next == WRONG && keeps(cell);
        if (!hidden.isEmpty()) {
            if (next == CORRECT) hidden.clear(cell);
            else if (hidden.get(cell) && (keep || next == MISSING)) {
                next = CORRECT;
                keep = false;
            } else if (site.isController(worldX[cell], worldY[cell], worldZ[cell])) showHidden(cell / site.perCopy);
        }
        if (keep != keptCells[cell]) {
            keptCells[cell] = keep;
            kept += keep ? 1 : -1;
            revision++;
        }
        byte previous = status[cell];
        if (next == previous) return;
        count(previous, -1);
        count(next, 1);
        if (previous == WRONG || next == WRONG) {
            wrongCells.set(cell, next == WRONG);
            wrongRevision++;
        }
        // Unknown cells stay visible during the first scan, just like missing blocks.
        boolean hide = next != MISSING && next != UNKNOWN;
        if (excluded.get(cell) != hide && site.isBlock(cell)) {
            excluded.set(cell, hide);
            projectionRevision++;
        }
        status[cell] = next;
        revision++;
    }

    private void showHidden(int copy) {
        int end = (copy + 1) * site.perCopy;
        for (int cell = hidden.nextSetBit(copy * site.perCopy); cell >= 0
            && cell < end; cell = hidden.nextSetBit(cell + 1)) queue(cell);
        hidden.clear(copy * site.perCopy, end);
    }

    private void count(byte state, int delta) {
        switch (state) {
            case CORRECT -> correct += delta;
            case MISSING -> missing += delta;
            case WRONG -> wrong += delta;
            case UNLOADED -> unloaded += delta;
            default -> {}
        }
    }

}
