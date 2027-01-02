package com.science.gtnl.client.projector;

import static com.science.gtnl.common.projector.ProjectorSite.CORRECT;
import static com.science.gtnl.common.projector.ProjectorSite.MISSING;
import static com.science.gtnl.common.projector.ProjectorSite.UNKNOWN;
import static com.science.gtnl.common.projector.ProjectorSite.UNLOADED;
import static com.science.gtnl.common.projector.ProjectorSite.WRONG;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import net.minecraft.item.ItemStack;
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
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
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
    public int correct, missing, wrong, unloaded, kept;

    public final Materials materials = new Materials();

    public static class Materials {

        public int placed, missing, blocked, unloaded;
        private final Int2IntOpenHashMap needs = new Int2IntOpenHashMap();

        public int needed(int kind) {
            return needs.get(kind);
        }

        private void clear() {
            placed = missing = blocked = unloaded = 0;
            needs.clear();
        }

        private void change(ProjectorSite site, int cell, byte before, byte after) {
            if (before == after || !site.isBlock(cell)) return;
            ItemStack stack = site.structure.items[site.local(cell)];
            if (stack == null || StructurePlaceLayers.of(stack.getItem()) == StructurePlaceLayers.FLUID) return;
            int kind = Choice.idOf(stack);
            count(kind, before, -1);
            count(kind, after, 1);
        }

        private void count(int kind, byte state, int delta) {
            switch (state) {
                case CORRECT -> placed += delta;
                case UNLOADED -> unloaded += delta;
                case MISSING, WRONG -> {
                    if (state == WRONG) blocked += delta;
                    else missing += delta;
                    needs.addTo(kind, delta);
                }
            }
        }
    }

    private record Place(ProjectorPlan.Settings settings, int dimension, int x, int y, int z, ExtendedFacing facing,
        List<Integer> offsets) {}

    public boolean scanned, announced;
    private Place place;
    public int revision, wrongRevision;
    private World world;
    private ProjectorSite indexedSite;
    private Long2IntOpenHashMap byPosition;
    private final Long2ObjectOpenHashMap<IntArrayList> byChunk = new Long2ObjectOpenHashMap<>();
    private final BitSet shadowed = new BitSet();
    private final BitSet dirty = new BitSet();
    private final IntArrayList machineCells = new IntArrayList();
    private boolean[] keptCells = new boolean[0];
    private final BitSet hidden = new BitSet();
    private BitSet[] excluded = new BitSet[0];
    private int[] maskRevision = new int[0], lacks = new int[0];
    private int indexed;
    private final int[] xyz = new int[3], abc = new int[3];
    private final BitSet wrongCells = new BitSet();
    private final BitSet turns = new BitSet();
    private int projectionRevision;
    private final int[] checkedCounts = new int[3], checkedGaps = new int[3];
    private Boolean stackMatches;
    private int cursor, dirtyCursor, ticks, askTicks, askRevision, askCopy;

    public boolean isActive() {
        return structure != null;
    }

    public void clear() {
        if (indexedSite == null) return;
        suspend();
        releaseIndex();
        status = new byte[0];
        keptCells = new boolean[0];
        excluded = new BitSet[0];
        maskRevision = lacks = new int[0];
    }

    private void releaseIndex() {
        indexedSite = null;
        indexed = 0;
        byPosition = null;
        byChunk.clear();
        machineCells.clear();
        shadowed.clear();
    }

    // World observations expire immediately on movement. Relative indices can survive until the next scan.
    void suspend() {
        if (structure == null) return;
        structure = null;
        site = null;
        world = null;
        dirty.clear();
        hidden.clear();
        wrongCells.clear();
        turns.clear();
        materials.clear();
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
        if (scanned && cursor == status.length && dirty.isEmpty()) return;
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
            if (cursor == indexed) index(indexed++);
            evaluate(cursor);
            if (++cursor % CELLS_PER_CLOCK == 0 && System.nanoTime() >= deadline) return;
        }
    }

    // Must match what ProjectorBlocks.breakAsPlayer leaves in the way.
    private boolean keeps(int cell) {
        int x = site.x(cell), y = site.y(cell), z = site.z(cell);
        return ProjectorBlocks.isProtected(world.getTileEntity(x, y, z))
            || ProjectorBlocks.isUnbreakable(world, world.getBlock(x, y, z), x, y, z);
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
            if (controller < 0 || status[controller] != CORRECT || lacks[copy] == 0) continue;
            ScienceNotLeisure.network.sendToServer(new ProjectorHiddenPacket(x, y, z));
            return;
        }
    }

    public void hide(int x, int y, int z, long[] positions) {
        if (structure == null || !site.isController(x, y, z)) return;
        for (long position : positions) {
            int cell = indexAt(
                CoordinatePacker.unpackX(position),
                CoordinatePacker.unpackY(position),
                CoordinatePacker.unpackZ(position));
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
        if (structure == null || structure.isEmpty()) return -1;
        if (site.copies() == 1) return localCell(x, y, z, 0);
        int index = byPosition.get(CoordinatePacker.pack(x - originX, y - originY, z - originZ));
        if (index >= 0) return site.isBlock(index) ? index : -1;
        // A player can click a projection before the first scan has reached that cell.
        if (indexed < status.length) {
            for (int i = 0; i < site.offsets.length; i += 3) {
                int local = localCell(x, y, z, i);
                if (local >= 0) return i / 3 * site.perCopy + local;
            }
        }
        return -1;
    }

    private int localCell(int x, int y, int z, int offset) {
        xyz[0] = x - originX - site.offsets[offset];
        xyz[1] = y - originY - site.offsets[offset + 1];
        xyz[2] = z - originZ - site.offsets[offset + 2];
        facing.getOffsetABC(xyz, abc);
        return structure.indexOf(abc[0], abc[1], abc[2]);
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

    public boolean maskChanged(int copy, int since) {
        return since == -1 || maskRevision[copy] - since > 0;
    }

    /** The mesh only reads this mask and keeps its own copy. */
    public BitSet excludedFromProjection(int copy) {
        return excluded[copy];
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
        int cell = site.copies() == 1 ? localCell(x, y, z, 0) : -1;
        if (cell < 0 && byPosition != null)
            cell = byPosition.get(CoordinatePacker.pack(x - originX, y - originY, z - originZ));
        if (cell >= 0) queue(cell);
    }

    public void chunkReceived(int chunkX, int chunkZ) {
        if (structure == null) return;
        int x = (chunkX << 4) - originX, z = (chunkZ << 4) - originZ;
        for (int cx = x >> 4; cx <= (x + 15) >> 4; cx++) for (int cz = z >> 4; cz <= (z + 15) >> 4; cz++) {
            IntArrayList cells = byChunk.get(ChunkCoordIntPair.chunkXZ2Int(cx, cz));
            if (cells == null) continue;
            for (int i = 0; i < cells.size(); i++) {
                int cell = cells.getInt(i);
                if (site.x(cell) >> 4 == chunkX && site.z(cell) >> 4 == chunkZ) queue(cell);
            }
        }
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
            && (plan.isStacked() ? matchesStack(plan) : site.copies() == 1);
    }

    // The preview and material list can both ask every frame. Rebuild offsets only when the stack or site changes.
    private boolean matchesStack(ProjectorPlan plan) {
        if (stackMatches == null || !Arrays.equals(plan.stackCount, checkedCounts)
            || !Arrays.equals(plan.stackGap, checkedGaps)) {
            System.arraycopy(plan.stackCount, 0, checkedCounts, 0, 3);
            System.arraycopy(plan.stackGap, 0, checkedGaps, 0, 3);
            stackMatches = Arrays
                .equals(ProjectorClient.shownOffsets(plan, structure, structure.worldBounds(facing)), site.offsets);
        }
        return stackMatches;
    }

    private void rebuild(World current, ProjectorStructure target, ExtendedFacing targetFacing, int x, int y, int z,
        int[] offsets) {
        boolean translating = indexedSite != null && indexedSite.structure == target
            && indexedSite.facing == targetFacing
            && Arrays.equals(indexedSite.offsets, offsets);
        suspend();
        world = current;
        structure = target;
        facing = targetFacing;
        originX = x;
        originY = y;
        originZ = z;
        site = new ProjectorSite(target, targetFacing, x, y, z, offsets);
        stackMatches = null;
        if (translating) {
            Arrays.fill(status, 0, indexed, UNKNOWN);
            Arrays.fill(keptCells, 0, indexed, false);
            for (BitSet mask : excluded) mask.clear();
            Arrays.fill(lacks, 0);
        } else {
            releaseIndex();
            int total = site.total();
            status = new byte[total];
            keptCells = new boolean[total];
            // A single copy already has a coordinate index for all blocks, including optional choices.
            int extra = site.copies() == 1 ? target.emptyCells.length : total;
            if (extra > 0) {
                byPosition = new Long2IntOpenHashMap(extra);
                byPosition.defaultReturnValue(-1);
            }
            excluded = new BitSet[site.copies()];
            for (int copy = 0; copy < excluded.length; copy++) excluded[copy] = new BitSet();
            maskRevision = new int[site.copies()];
            lacks = new int[site.copies()];
        }
        indexedSite = site;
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
        Arrays.fill(maskRevision, ++projectionRevision);
        wrongRevision++;
    }

    // Relative positions and chunk buckets stay valid when the controller moves.
    private void index(int cell) {
        if (site.isShadowed(cell)) {
            shadowed.set(cell);
            return;
        }
        if (site.isBlock(cell) && structure.machines[site.local(cell)] > 0) machineCells.add(cell);
        int x = site.x(cell) - originX, y = site.y(cell) - originY, z = site.z(cell) - originZ;
        if (site.copies() > 1 || !site.isBlock(cell)) byPosition.put(CoordinatePacker.pack(x, y, z), cell);
        byChunk.computeIfAbsent(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4), k -> new IntArrayList())
            .add(cell);
    }

    private void evaluate(int cell) {
        boolean covered = shadowed.get(cell);
        byte next = covered ? CORRECT : site.inspect(world, cell, false);
        boolean turn = next == WRONG && site.facesWrong(world, cell);
        boolean keep = next == WRONG && !turn && keeps(cell);
        if (!hidden.isEmpty()) {
            if (next == CORRECT) hidden.clear(cell);
            else if (hidden.get(cell) && (keep || next == MISSING)) {
                next = CORRECT;
                keep = false;
            } else if (site.isController(site.x(cell), site.y(cell), site.z(cell))) showHidden(cell / site.perCopy);
        }
        byte previous = status[cell];
        boolean turned = turns.get(cell);
        if (next == previous && turn == turned && keep == keptCells[cell]) return;
        int copy = cell < site.perCopy ? 0 : cell / site.perCopy;
        if (previous == MISSING || keptCells[cell]) lacks[copy]--;
        if (next == MISSING || keep) lacks[copy]++;
        if (keep != keptCells[cell]) {
            keptCells[cell] = keep;
            kept += keep ? 1 : -1;
            revision++;
        }
        if (next == previous && turn == turned) return;
        // An existing controller that needs turning costs no material, even while marked wrong.
        if (!covered) materials.change(site, cell, turned ? CORRECT : previous, turn ? CORRECT : next);
        if (turn != turned) {
            turns.set(cell, turn);
            if (next == previous) {
                revision++;
                return;
            }
        }
        count(previous, -1);
        count(next, 1);
        if (previous == WRONG || next == WRONG) {
            wrongCells.set(cell, next == WRONG);
            wrongRevision++;
        }
        // Unknown cells stay visible during the first scan, just like missing blocks.
        boolean hide = next != MISSING && next != UNKNOWN;
        int local = site.local(cell);
        if (local < structure.size && excluded[copy].get(local) != hide) {
            excluded[copy].set(local, hide);
            maskRevision[copy] = ++projectionRevision;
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
