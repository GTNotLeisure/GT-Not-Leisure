package com.science.gtnl.common.projector;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorSite {

    public static final byte UNKNOWN = 0, CORRECT = 1, MISSING = 2, WRONG = 3, UNLOADED = 4;

    public final ProjectorStructure structure;
    public final ExtendedFacing facing;
    public final int originX, originY, originZ;
    public final int[] offsets;
    public final int perCopy;
    private final Axis axisX, axisY, axisZ;
    private final int[] relativeOffsets;
    private final boolean overlap;
    private final byte[] fronts;
    private final LongOpenHashSet controllers;
    private static final int PAGE_BITS = 10, PAGE_SIZE = 1 << PAGE_BITS;
    private int[][] obstructions;

    // ExtendedFacing only permutes and reverses the three StructureLib axes.
    private record Axis(int[] values, int component, int sign) {

        private static Axis of(ProjectorStructure structure, int axis) {
            int component = Math.abs(axis);
            int[] values = component == 1 ? structure.a : component == 2 ? structure.b : structure.c;
            return new Axis(values, component, Integer.signum(axis));
        }

        private int at(int local, long[] empty) {
            if (local < values.length) return sign * values[local];
            long packed = empty[local - values.length];
            return sign * (component == 1 ? ProjectorPlan.unpackA(packed)
                : component == 2 ? ProjectorPlan.unpackB(packed) : ProjectorPlan.unpackC(packed));
        }
    }

    public ProjectorSite(ProjectorStructure structure, ExtendedFacing facing, int x, int y, int z, int[] offsets) {
        this.structure = structure;
        this.facing = facing;
        this.offsets = offsets;
        originX = x;
        originY = y;
        originZ = z;
        perCopy = structure.size + structure.emptyCells.length;
        int[] axes = new int[3];
        facing.getWorldOffset(new int[] { 1, 2, 3 }, axes);
        axisX = Axis.of(structure, axes[0]);
        axisY = Axis.of(structure, axes[1]);
        axisZ = Axis.of(structure, axes[2]);
        fronts = new byte[ForgeDirection.VALID_DIRECTIONS.length];
        for (ForgeDirection front : ForgeDirection.VALID_DIRECTIONS) fronts[front.ordinal()] = rotate(front);
        controllers = copies() > 1 ? new LongOpenHashSet(copies()) : null;
        relativeOffsets = copies() > 1 ? new int[offsets.length] : null;
        boolean intersects = false;
        if (controllers != null) {
            int[] xyz = new int[3], abc = new int[3];
            for (int i = 0; i < offsets.length; i += 3) {
                System.arraycopy(offsets, i, xyz, 0, 3);
                controllers.add(ProjectorPlan.pack(xyz[0], xyz[1], xyz[2]));
                facing.getOffsetABC(xyz, abc);
                System.arraycopy(abc, 0, relativeOffsets, i, 3);
                for (int j = 0; j < i && !intersects; j += 3) {
                    intersects = Math.abs(abc[0] - relativeOffsets[j]) <= structure.maxA - structure.minA
                        && Math.abs(abc[1] - relativeOffsets[j + 1]) <= structure.maxB - structure.minB
                        && Math.abs(abc[2] - relativeOffsets[j + 2]) <= structure.maxC - structure.minC;
                }
            }
        }
        overlap = intersects;
    }

    public int x(int index) {
        if (index < perCopy) return originX + offsets[0] + axisX.at(index, structure.emptyCells);
        return originX + offsets[index / perCopy * 3] + axisX.at(index % perCopy, structure.emptyCells);
    }

    public int y(int index) {
        if (index < perCopy) return originY + offsets[1] + axisY.at(index, structure.emptyCells);
        return originY + offsets[index / perCopy * 3 + 1] + axisY.at(index % perCopy, structure.emptyCells);
    }

    public int z(int index) {
        if (index < perCopy) return originZ + offsets[2] + axisZ.at(index, structure.emptyCells);
        return originZ + offsets[index / perCopy * 3 + 2] + axisZ.at(index % perCopy, structure.emptyCells);
    }

    public boolean isShadowed(int index) {
        if (relativeOffsets == null) return false;
        int cell = local(index), own = index / perCopy * 3;
        boolean block = cell < structure.size && structure.blocks[cell] != Blocks.air;
        if (block && !overlap) return false;
        // A controller wins over a casing, and a casing wins over air even beyond another copy's occupied bounds.
        long point = cell < structure.size ? structure.positionOf(cell) : structure.emptyCells[cell - structure.size];
        if (block) {
            if (point == 0) return false;
            if (isController(x(index), y(index), z(index))) return true;
            if (own == 0) return false;
        }
        int a = ProjectorPlan.unpackA(point) + relativeOffsets[own],
            b = ProjectorPlan.unpackB(point) + relativeOffsets[own + 1],
            c = ProjectorPlan.unpackC(point) + relativeOffsets[own + 2];
        int end = block ? own : relativeOffsets.length;
        for (int i = 0; i < end; i += 3) {
            if (i == own) continue;
            int da = a - relativeOffsets[i], db = b - relativeOffsets[i + 1], dc = c - relativeOffsets[i + 2];
            if (!block && i < own && structure.expectsAir(da, db, dc)) return true;
            if (da < structure.minA || da > structure.maxA
                || db < structure.minB
                || db > structure.maxB
                || dc < structure.minC
                || dc > structure.maxC) continue;
            int other = structure.indexOf(da, db, dc);
            if (other >= 0 && (structure.blocks[other] != Blocks.air || !block && i < own)) return true;
        }
        return false;
    }

    public int total() {
        return perCopy * copies();
    }

    public int copies() {
        return offsets.length / 3;
    }

    public int local(int cell) {
        return cell < perCopy ? cell : cell % perCopy;
    }

    public boolean isBlock(int cell) {
        return local(cell) < structure.size;
    }

    public boolean isController(int x, int y, int z) {
        if (controllers == null)
            return x == originX + offsets[0] && y == originY + offsets[1] && z == originZ + offsets[2];
        return controllers.contains(ProjectorPlan.pack(x - originX, y - originY, z - originZ));
    }

    // Must not load chunks from disk just for this check, so missing ones count as unloaded.
    public byte compute(World world, int index) {
        return isShadowed(index) ? CORRECT : inspect(world, index, false);
    }

    public byte inspect(World world, int index, boolean remember) {
        int x = x(index), y = y(index), z = z(index), cell = local(index);
        if (y < 0 || y > 255
            || !world.getChunkProvider()
                .chunkExists(x >> 4, z >> 4))
            return UNLOADED;
        Chunk chunk = world.getChunkFromChunkCoords(x >> 4, z >> 4);
        if (chunk instanceof EmptyChunk || !chunk.isChunkLoaded) return UNLOADED;
        Block block = chunk.getBlock(x & 15, y, z & 15);
        if (cell >= structure.size) return block.isAir(world, x, y, z) ? CORRECT : WRONG;
        if (block == Blocks.air) return structure.blocks[cell] == Blocks.air ? CORRECT : MISSING;
        int meta = chunk.getBlockMetadata(x & 15, y, z & 15);
        if (structure.blocks[cell] == Blocks.air) {
            Choice choice = structure.choiceAt(cell);
            if (ProjectorFluids.isDisplay(choice))
                return ProjectorFluids.matches(choice, block, world.getTileEntity(x, y, z)) ? CORRECT : WRONG;
            if (choice == null || block.isAir(world, x, y, z)) return CORRECT;
            if (structure.hasBlockOverride(cell)) return WRONG;
            if (block.isReplaceable(world, x, y, z)) return CORRECT;
            return matches(world, cell, block, meta, x, y, z) ? CORRECT : WRONG;
        }
        if (matches(world, cell, block, meta, x, y, z)) return facesWrong(world, index) ? WRONG : CORRECT;
        if (!block.isAir(world, x, y, z) && !block.isReplaceable(world, x, y, z)) return WRONG;
        if (remember) rememberObstruction(index, block, meta);
        return MISSING;
    }

    // A placement may wait for a long animation. It must not break a later occupant of this cell.
    public void rememberObstruction(World world, int index) {
        int x = x(index), y = y(index), z = z(index);
        rememberObstruction(index, world.getBlock(x, y, z), world.getBlockMetadata(x, y, z));
    }

    private void rememberObstruction(int index, Block block, int meta) {
        // Pages avoid rehashing a dense replacement and leave unaffected areas unallocated.
        if (obstructions == null) obstructions = new int[(total() + PAGE_SIZE - 1) >> PAGE_BITS][];
        int page = index >> PAGE_BITS;
        if (obstructions[page] == null) obstructions[page] = new int[PAGE_SIZE];
        obstructions[page][index & (PAGE_SIZE - 1)] = 1 + blockState(block, meta);
    }

    public boolean canClear(World world, int index) {
        if (obstructions == null) return false;
        int[] page = obstructions[index >> PAGE_BITS];
        if (page == null) return false;
        int expected = page[index & (PAGE_SIZE - 1)] - 1;
        if (expected < 0) return false;
        int x = x(index), y = y(index), z = z(index);
        return expected == blockState(world.getBlock(x, y, z), world.getBlockMetadata(x, y, z));
    }

    private static int blockState(Block block, int meta) {
        return Block.getIdFromBlock(block) << 16 | meta & 0xFFFF;
    }

    public boolean facesWrong(World world, int index) {
        int x = x(index), y = y(index), z = z(index);
        if (!isController(x, y, z)) return false;
        TileEntity controller = world.getTileEntity(x, y, z);
        if (!(controller instanceof IGregTechTileEntity tile)) {
            return structure.settings.machine() >= ProjectorContainers.FIRST_ID
                && ProjectorContainers.directional(controller)
                && ProjectorMachines.controllerId(controller) == structure.settings.machine()
                && !sameTurn(ProjectorContainers.facing(controller), facing);
        }
        if (tile.getMetaTileID() != structure.machines[local(index)]) return false;
        if (tile.getFrontFacing() != facing.getDirection()) return true;
        return tile.getMetaTileEntity() instanceof IAlignment alignment
            && !sameTurn(alignment.getExtendedFacing(), facing);
    }

    // Two rotation and flip pairs can stand for the same turn, so comparing the facings is not enough.
    private static boolean sameTurn(ExtendedFacing left, ExtendedFacing right) {
        if (left == right) return true;
        int[] probe = { 1, 2, 3 }, first = new int[3], second = new int[3];
        left.getWorldOffset(probe, first);
        right.getWorldOffset(probe, second);
        return Arrays.equals(first, second);
    }

    // Only takes blocks the structure accepts here, so a misplaced projection never removes the terrain.
    public boolean holdsStructure(World world, int index) {
        if (isShadowed(index) || !isBlock(index)) return false;
        int x = x(index), y = y(index), z = z(index);
        if (y < 0 || y > 255 || !world.blockExists(x, y, z)) return false;
        return holdsStructure(world, index, world.getBlock(x, y, z), world.getBlockMetadata(x, y, z));
    }

    public boolean holdsStructure(World world, int index, Block block, int meta) {
        int x = x(index), y = y(index), z = z(index), cell = local(index);
        if (block.isAir(world, x, y, z)) return false;
        if (structure.blocks[cell] == Blocks.air) {
            Choice choice = structure.choiceAt(cell);
            if (ProjectorFluids.isDisplay(choice))
                return ProjectorFluids.matches(choice, block, world.getTileEntity(x, y, z));
            if (choice == null && structure.slotAt(cell) == null) return false;
            if (block.isReplaceable(world, x, y, z)) return false;
        }
        return matches(world, cell, block, meta, x, y, z, true);
    }

    private boolean matches(World world, int cell, Block block, int meta, int x, int y, int z) {
        return matches(world, cell, block, meta, x, y, z, false);
    }

    private boolean matches(World world, int cell, Block block, int meta, int x, int y, int z, boolean anyTier) {
        int expected = structure.machines[cell];
        Block source = ProjectorBlocks.source(structure.blocks[cell]);
        if (StructurePlaceLayers.of(source) == StructurePlaceLayers.FLUID) {
            // Only the controller may release converted fluids during dismantling.
            if (anyTier) return !block.hasTileEntity(meta) && ProjectorBlocks.source(block) == source;
            if (block != source) return structure.world
                .convertedFluid(structure.xs[cell], structure.ys[cell], structure.zs[cell], block, meta);
            if (ProjectorFluids.usesZeroSourceLevel(source)) return meta == 0;
        }
        if (!anyTier && structure.hasBlockOverride(cell) && structure.items[cell] != null) {
            if (block == source) return ProjectorStructure.damageOf(world, block, meta, x, y, z)
                == structure.items[cell].getItemDamage();
            if (ProjectorBlocks.convertedBeacon(world, x, y, z, source, block)) return true;
            // A casing choice does not revoke a hatch that is valid at this position.
            HatchSlot slot = structure.slotAt(cell);
            return slot != null && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                && slot.accepts(tile.getMetaTileID());
        }
        if (expected <= 0 && block == structure.blocks[cell]
            && (meta == structure.metas[cell] || structure.metas[cell] == ProjectorStructure.ANY_META)) return true;
        if (ProjectorBlocks.convertedBeacon(world, x, y, z, source, block)) return true;
        if (structure.settings.machine() >= ProjectorContainers.FIRST_ID
            && ProjectorContainers.accepts(structure.settings.machine(), source, block, anyTier)) return true;
        Choice choice = structure.choiceAt(cell);
        if (expected <= 0 && choice != null
            && (anyTier || choice.channel() == null)
            && choice.accepts(Item.getItemFromBlock(block), ProjectorStructure.damageOf(world, block, meta, x, y, z)))
            return true;
        if (!(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)) return false;
        int actual = tile.getMetaTileID();
        if (expected > 0 && actual == expected) return true;
        HatchSlot slot = structure.slotAt(cell);
        return slot != null && slot.accepts(actual);
    }

    // A place that may be empty or not is up to the player.
    public boolean mayBeHidden(int index) {
        if (!isBlock(index)) return false;
        Choice choice = structure.choiceAt(local(index));
        return (choice == null || !choice.air()) && structure.slotAt(local(index)) == null;
    }

    public byte frontOf(int index) {
        int simulated = structure.frontOf(local(index));
        return simulated < 0 || simulated >= fronts.length ? -1 : fronts[simulated];
    }

    private byte rotate(ForgeDirection front) {
        if (structure.canonical == facing) return (byte) front.ordinal();
        int[] relative = new int[3], world = new int[3];
        structure.canonical.getOffsetABC(new int[] { front.offsetX, front.offsetY, front.offsetZ }, relative);
        facing.getWorldOffset(relative, world);
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            if (direction.offsetX == world[0] && direction.offsetY == world[1] && direction.offsetZ == world[2])
                return (byte) direction.ordinal();
        }
        return -1;
    }
}
