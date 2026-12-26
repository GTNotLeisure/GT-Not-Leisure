package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.PlaceResult;
import com.gtnewhorizon.structurelib.structure.IStructureWalker;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;

/**
 * Every round of a machine's own construct method walks its whole structure from the first block. Here a round goes on
 * where the last one stopped, passes the blocks that stand already, and ends once it has done enough.
 */
public class ProjectorWalk {

    // Costs in parts of a placed block. They are counted, not timed, so both sides end a round at the same block.
    private static final int PASS = 1, VISIT = 5, PLACE = 32, WORTH = 2, PASSES = 1 << 17;

    private record Place(ExtendedFacing facing, int x, int y, int z, int a, int b, int c, int length) {}

    private static class Piece {

        private final IStructureElement<?>[] elements;
        private final IntArrayList open = new IntArrayList();
        private final LongArrayList openAt = new LongArrayList();
        private final int[] at = new int[3];
        private int next;

        private Piece(IStructureElement<?>[] elements, Place place) {
            this.elements = elements;
            at[0] = -place.a;
            at[1] = -place.b;
            at[2] = -place.c;
        }
    }

    private static class Cube {

        private static final int KINDS = 64, UNKNOWN = KINDS;

        private final Object owner;
        private final byte[] kindAt;
        private IStructureElement<?>[] kinds;
        private int count = 1;

        private Cube(Object owner) {
            this.owner = owner;
            kindAt = new byte[4096];
            kinds = new IStructureElement<?>[8];
        }

        private Cube(Object owner, Cube other) {
            this.owner = owner;
            kindAt = other.kindAt.clone();
            kinds = other.kinds.clone();
            count = other.count;
        }

        private boolean holds(int index, IStructureElement<?> element) {
            int kind = kindAt[index];
            return kind != 0 && kind != UNKNOWN && kinds[kind] == element;
        }

        private void put(int index, IStructureElement<?> element) {
            int kind = 1;
            while (kind < count && kinds[kind] != element) kind++;
            if (kind == count && kind < KINDS) {
                if (kind == kinds.length) kinds = Arrays.copyOf(kinds, kind * 2);
                kinds[kind] = element;
                count++;
            }
            kindAt[index] = (byte) kind;
        }
    }

    public static class Spots {

        public final LongArrayList positions;
        public final ArrayList<IStructureElement<Object>> elements;
        private final ProjectorIndex index = new ProjectorIndex();

        private Spots() {
            positions = new LongArrayList();
            elements = new ArrayList<>();
        }

        private Spots(Spots other) {
            positions = other.positions.clone();
            elements = new ArrayList<>(other.elements);
            for (int spot = 0; spot < size(); spot++) {
                long position = positions.getLong(spot);
                index.put(
                    ProjectorPlan.unpackA(position),
                    ProjectorPlan.unpackB(position),
                    ProjectorPlan.unpackC(position),
                    spot);
            }
        }

        public int size() {
            return elements.size();
        }

        public IStructureElement<Object> at(int x, int y, int z) {
            int spot = index.get(x, y, z);
            return spot < 0 ? null : elements.get(spot);
        }

        public IStructureElement<Object> at(long position) {
            return at(
                ProjectorPlan.unpackA(position),
                ProjectorPlan.unpackB(position),
                ProjectorPlan.unpackC(position));
        }
    }

    public Spots spots = new Spots();
    // A shared cube needs an ownership token, never a reference to the old simulation world.
    private final Object owner = new Object();
    private final ProjectorSimulationWorld world;
    private final Map<Place, Piece> pieces = new HashMap<>();
    private Long2ObjectOpenHashMap<Cube> standing = new Long2ObjectOpenHashMap<>(), toCopy;
    private Cube lastCube;
    private int lastX = Integer.MIN_VALUE, lastY, lastZ;
    private int most;
    private long budget, overhead, progress;
    private int passed;
    private boolean walking, ended, settled, advanced, disturbed, borrowed;
    // Some machines build new elements for every round, so theirs always starts from the first block.
    private boolean rebuilt;
    private boolean measuring;
    private int lowest, highest;
    private ProjectorSimulationWorld copied;
    private LongIterator copying;

    public ProjectorWalk(ProjectorSimulationWorld world) {
        this.world = world;
    }

    public void begin(int blocks, int maxBlocks) {
        budget = (long) blocks * PLACE;
        most = maxBlocks;
        overhead = progress = passed = 0;
        walking = true;
        ended = settled = advanced = false;
        if (disturbed) pieces.clear();
        disturbed = false;
    }

    public void finish() {
        walking = measuring = false;
    }

    public boolean isWalking() {
        return walking;
    }

    public boolean isUnfinished(boolean placed) {
        return ended && (placed || settled || advanced);
    }

    public void beginMeasuring(int y) {
        walking = measuring = true;
        lowest = highest = y;
    }

    public int fittingHeight(int y) {
        if (highest - lowest > 255) return -1;
        return Math.max(y - lowest, Math.min(y, y + 255 - highest));
    }

    public <T> IStructureWalker<T> trackPlacement(IStructureWalker<T> walker) {
        return (element, world, x, y, z, a, b, c) -> {
            if (passes(element, x, y, z)) return true;
            if (!visits(element, x, y, z) || !walker.visit(element, world, x, y, z, a, b, c)) return false;
            visited(element, x, y, z, world.getBlock(x, y, z) == Blocks.air ? PlaceResult.SKIP : PlaceResult.ACCEPT);
            return true;
        };
    }

    public <T> boolean iterate(IStructureElement<T>[] all, ExtendedFacing facing, int x, int y, int z, int a, int b,
        int c, IStructureWalker<T> walker) {
        if (measuring) return measure(all, facing, y, a, b, c);
        Place place = new Place(facing, x, y, z, a, b, c, all.length);
        Piece piece = pieces.get(place);
        if (piece == null || piece.elements != all) {
            rebuilt |= piece != null;
            piece = new Piece(all, place);
            pieces.put(place, piece);
        }
        int[] at = new int[3], offset = new int[3];
        for (int i = 0; i < piece.open.size(); i++) {
            long packed = piece.openAt.getLong(i);
            at[0] = ProjectorPlan.unpackA(packed);
            at[1] = ProjectorPlan.unpackB(packed);
            at[2] = ProjectorPlan.unpackC(packed);
            facing.getWorldOffset(at, offset);
            if (!visit(walker, all[piece.open.getInt(i)], x + offset[0], y + offset[1], z + offset[2], at))
                return false;
        }
        at = piece.at;
        for (; piece.next < all.length; piece.next++) {
            IStructureElement<T> element = all[piece.next];
            if (element.isNavigating()) {
                at[0] = (element.resetA() ? -a : at[0]) + element.getStepA();
                at[1] = (element.resetB() ? -b : at[1]) + element.getStepB();
                at[2] = (element.resetC() ? -c : at[2]) + element.getStepC();
                continue;
            }
            facing.getWorldOffset(at, offset);
            int wx = x + offset[0], wy = y + offset[1], wz = z + offset[2];
            if (!visit(walker, element, wx, wy, wz, at)) return false;
            if (!stands(element, wx, wy, wz)) {
                piece.open.add(piece.next);
                piece.openAt.add(ProjectorPlan.pack(at[0], at[1], at[2]));
            }
            at[0]++;
        }
        return true;
    }

    // The blocks between two steps lie in one line, so its ends say enough.
    private boolean measure(IStructureElement<?>[] all, ExtendedFacing facing, int y, int a, int b, int c) {
        int[] at = { -a, -b, -c }, offset = new int[3];
        boolean inLine = false;
        for (IStructureElement<?> element : all) {
            if (!element.isNavigating()) {
                if (!inLine) reach(at, offset, facing, y);
                inLine = true;
                at[0]++;
                continue;
            }
            endLine(inLine, at, offset, facing, y);
            inLine = false;
            at[0] = (element.resetA() ? -a : at[0]) + element.getStepA();
            at[1] = (element.resetB() ? -b : at[1]) + element.getStepB();
            at[2] = (element.resetC() ? -c : at[2]) + element.getStepC();
        }
        endLine(inLine, at, offset, facing, y);
        return true;
    }

    private void endLine(boolean inLine, int[] at, int[] offset, ExtendedFacing facing, int y) {
        if (!inLine) return;
        at[0]--;
        reach(at, offset, facing, y);
        at[0]++;
    }

    private void reach(int[] at, int[] offset, ExtendedFacing facing, int y) {
        facing.getWorldOffset(at, offset);
        lowest = Math.min(lowest, y + offset[1]);
        highest = Math.max(highest, y + offset[1]);
    }

    private <T> boolean visit(IStructureWalker<T> walker, IStructureElement<T> element, int x, int y, int z, int[] at) {
        return world.blockExists(x, y, z) ? walker.visit(element, world, x, y, z, at[0], at[1], at[2])
            : walker.blockNotLoaded(element, world, x, y, z, at[0], at[1], at[2]);
    }

    private boolean stands(IStructureElement<?> element, int x, int y, int z) {
        Cube cube = cube(x >> 4, y >> 4, z >> 4);
        return cube != null && cube.holds(index(x, y, z), element);
    }

    public boolean passes(IStructureElement<?> element, int x, int y, int z) {
        if (ended || !stands(element, x, y, z)) return false;
        if (!rebuilt && ++passed > PASSES) {
            ended = advanced = true;
            return false;
        }
        overhead += PASS;
        return true;
    }

    @SuppressWarnings("unchecked")
    public boolean visits(IStructureElement<?> element, int x, int y, int z) {
        if (world.placed >= most) return false;
        // The last blocks below the limit belong to one round, or the limit would cut elsewhere.
        ended |= progress >= Math.max(budget, WORTH * overhead)
            && world.placed < most - ProjectorSimulation.LEAST_BUDGET;
        if (ended) return false;
        overhead += VISIT;
        remember(x, y, z, (IStructureElement<Object>) element);
        return true;
    }

    private void remember(int x, int y, int z, IStructureElement<Object> element) {
        int spot = spots.index.get(x, y, z);
        if (spot >= 0 && spots.elements.get(spot) == element) return;
        if (borrowed) spots = new Spots(spots);
        borrowed = false;
        if (spot >= 0) {
            spots.elements.set(spot, element);
            return;
        }
        spots.index.put(x, y, z, spots.size());
        spots.positions.add(ProjectorPlan.pack(x, y, z));
        spots.elements.add(element);
    }

    public void visited(IStructureElement<?> element, int x, int y, int z, PlaceResult result) {
        boolean placed = result == PlaceResult.ACCEPT;
        if (placed) progress += PLACE;
        else if (result != PlaceResult.SKIP) return;
        Block block = world.getBlock(x, y, z);
        // Some blocks break as soon as they are placed. A hatch registers with the machine on every visit, and later
        // hatches depend on that.
        if (placed && block == Blocks.air || block.hasTileEntity(world.getBlockMetadata(x, y, z))) return;
        Cube cube = ownCube(x >> 4, y >> 4, z >> 4);
        int index = index(x, y, z);
        // Some machines build new elements for every round, so only the first one at a block is progress.
        if (cube.kindAt[index] == 0) {
            settled = true;
            overhead -= VISIT;
            progress += VISIT;
        }
        cube.put(index, element);
    }

    public void changed(int x, int y, int z) {
        Cube cube = cube(x >> 4, y >> 4, z >> 4);
        if (cube == null || cube.kindAt[index(x, y, z)] == 0) return;
        ownCube(x >> 4, y >> 4, z >> 4).kindAt[index(x, y, z)] = 0;
        disturbed = true;
    }

    public void finishPieces() {
        pieces.clear();
    }

    public void resume(ProjectorWalk from) {
        spots = from.spots;
        borrowed = true;
        rebuilt = from.rebuilt;
        copied = from.world;
        toCopy = from.standing;
        copying = toCopy.keySet()
            .iterator();
    }

    public boolean copyNext() {
        if (copying == null || !copying.hasNext()) {
            copied = null;
            toCopy = null;
            copying = null;
            return false;
        }
        long key = copying.nextLong();
        Cube cube = toCopy.get(key);
        standing.put(key, cube);
        world.copyBlocks(
            copied,
            ProjectorPlan.unpackA(key),
            ProjectorPlan.unpackB(key),
            ProjectorPlan.unpackC(key),
            cube.kindAt);
        return true;
    }

    // Another simulation may still be copying from here, so nothing is emptied.
    public void forget() {
        spots = new Spots();
        standing = new Long2ObjectOpenHashMap<>();
        pieces.clear();
        lastCube = null;
        lastX = Integer.MIN_VALUE;
    }

    private Cube cube(int x, int y, int z) {
        if (x != lastX || y != lastY || z != lastZ) {
            lastX = x;
            lastY = y;
            lastZ = z;
            lastCube = standing.get(ProjectorPlan.pack(x, y, z));
        }
        return lastCube;
    }

    // A cube copied from an earlier walk stays shared with it until one of the two changes.
    private Cube ownCube(int x, int y, int z) {
        Cube cube = cube(x, y, z);
        if (cube != null && cube.owner == owner) return cube;
        lastCube = cube == null ? new Cube(owner) : new Cube(owner, cube);
        standing.put(ProjectorPlan.pack(x, y, z), lastCube);
        return lastCube;
    }

    public static int index(int x, int y, int z) {
        return (x & 15) << 8 | (y & 15) << 4 | z & 15;
    }
}
