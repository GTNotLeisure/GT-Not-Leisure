package com.science.gtnl.common.projector;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorSite {

    public static final byte UNKNOWN = 0, CORRECT = 1, MISSING = 2, WRONG = 3, UNLOADED = 4;

    public final ProjectorStructure structure;
    public final ExtendedFacing facing;
    public final int originX, originY, originZ;
    public final int[] offsets;
    public final int perCopy;
    public final int[] worldX, worldY, worldZ;
    private final boolean[] shadowed;
    private final LongOpenHashSet controllers;

    public ProjectorSite(ProjectorStructure structure, ExtendedFacing facing, int x, int y, int z, int[] offsets) {
        this.structure = structure;
        this.facing = facing;
        this.offsets = offsets;
        originX = x;
        originY = y;
        originZ = z;
        perCopy = structure.size + structure.emptyCells.length;
        int total = perCopy * copies();
        worldX = new int[total];
        worldY = new int[total];
        worldZ = new int[total];
        int[] relative = new int[3], offset = new int[3];
        for (int cell = 0; cell < perCopy; cell++) {
            if (cell < structure.size) {
                relative[0] = structure.a[cell];
                relative[1] = structure.b[cell];
                relative[2] = structure.c[cell];
            } else {
                long packed = structure.emptyCells[cell - structure.size];
                relative[0] = ProjectorPlan.unpackA(packed);
                relative[1] = ProjectorPlan.unpackB(packed);
                relative[2] = ProjectorPlan.unpackC(packed);
            }
            facing.getWorldOffset(relative, offset);
            for (int copy = 0; copy < copies(); copy++) {
                int index = copy * perCopy + cell;
                worldX[index] = x + offsets[copy * 3] + offset[0];
                worldY[index] = y + offsets[copy * 3 + 1] + offset[1];
                worldZ[index] = z + offsets[copy * 3 + 2] + offset[2];
            }
        }
        shadowed = copies() > 1 ? findShadowed() : null;
        controllers = copies() > 1 ? new LongOpenHashSet(copies()) : null;
        if (controllers != null) {
            for (int i = 0; i < offsets.length; i += 3)
                controllers.add(ProjectorPlan.pack(offsets[i], offsets[i + 1], offsets[i + 2]));
        }
    }

    private boolean[] findShadowed() {
        boolean[] lost = new boolean[total()];
        LongOpenHashSet blocks = new LongOpenHashSet(structure.size * copies());
        for (int index = 0; index < total(); index++) {
            if (isBlock(index) && !blocks.add(CoordinatePacker.pack(worldX[index], worldY[index], worldZ[index])))
                lost[index] = true;
        }
        for (int index = 0; index < total(); index++) {
            if (!isBlock(index) && blocks.contains(CoordinatePacker.pack(worldX[index], worldY[index], worldZ[index])))
                lost[index] = true;
        }
        return lost;
    }

    public boolean isShadowed(int index) {
        return shadowed != null && shadowed[index];
    }

    public int total() {
        return worldX.length;
    }

    public int copies() {
        return offsets.length / 3;
    }

    public int local(int cell) {
        return cell % perCopy;
    }

    public boolean isBlock(int cell) {
        return local(cell) < structure.size;
    }

    public boolean isController(int x, int y, int z) {
        if (controllers == null) return x == originX && y == originY && z == originZ;
        return controllers.contains(ProjectorPlan.pack(x - originX, y - originY, z - originZ));
    }

    // Must not load chunks from disk just for this check, so missing ones count as unloaded.
    public byte compute(World world, int index) {
        int x = worldX[index], y = worldY[index], z = worldZ[index], cell = local(index);
        if (isShadowed(index)) return CORRECT;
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
            boolean free = block.isAir(world, x, y, z) || block.isReplaceable(world, x, y, z);
            Choice choice = structure.choiceAt(cell);
            if (choice == null || free) return CORRECT;
            return matches(world, cell, block, meta, x, y, z) ? CORRECT : WRONG;
        }
        if (matches(world, cell, block, meta, x, y, z)) return facesWrong(world, index) ? WRONG : CORRECT;
        return block.isAir(world, x, y, z) || block.isReplaceable(world, x, y, z) ? MISSING : WRONG;
    }

    public boolean facesWrong(World world, int index) {
        int x = worldX[index], y = worldY[index], z = worldZ[index];
        if (!isController(x, y, z) || !(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)) return false;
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
        int x = worldX[index], y = worldY[index], z = worldZ[index], cell = local(index);
        if (y < 0 || y > 255 || !world.blockExists(x, y, z)) return false;
        Block block = world.getBlock(x, y, z);
        if (block.isAir(world, x, y, z)) return false;
        if (structure.blocks[cell] == Blocks.air) {
            if (structure.choiceAt(cell) == null && structure.slotAt(cell) == null) return false;
            if (block.isReplaceable(world, x, y, z)) return false;
        }
        return matches(world, cell, block, world.getBlockMetadata(x, y, z), x, y, z, true);
    }

    private boolean matches(World world, int cell, Block block, int meta, int x, int y, int z) {
        return matches(world, cell, block, meta, x, y, z, false);
    }

    private boolean matches(World world, int cell, Block block, int meta, int x, int y, int z, boolean anyTier) {
        int expected = structure.machines[cell];
        Block source = ProjectorBlocks.source(structure.blocks[cell]);
        if (source == Blocks.water || source == Blocks.lava) return block == source && meta == 0;
        if (expected <= 0 && block == structure.blocks[cell]
            && (meta == structure.metas[cell] || structure.metas[cell] == ProjectorStructure.ANY_META)) return true;
        Choice choice = structure.choiceAt(cell);
        if (expected <= 0 && choice != null
            && (anyTier || choice.channel() == null)
            && choice.accepts(Item.getItemFromBlock(block), ProjectorStructure.damageOf(world, block, meta, x, y, z)))
            return true;
        if (!(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)) return false;
        int actual = tile.getMetaTileID();
        if (actual == expected) return true;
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
        if (simulated < 0) return -1;
        ForgeDirection front = ForgeDirection.getOrientation(simulated);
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
