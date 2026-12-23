package com.science.gtnl.common.projector;

import java.util.ArrayDeque;
import java.util.Deque;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.common.projector.ProjectorServer.Budget;

import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

// GT's own update would walk through the whole site at once; only the machines that touch it need to know.
public class ProjectorNeighbours {

    private static final int BATCH = 64;
    private static final Deque<ProjectorNeighbours> WAITING = new ArrayDeque<>();

    private final int dimension;
    private final LongOpenHashSet changed, told = new LongOpenHashSet();
    private final LongIterator positions;

    private ProjectorNeighbours(int dimension, LongOpenHashSet changed) {
        this.dimension = dimension;
        this.changed = changed;
        positions = changed.iterator();
    }

    /** Tells the machines around these positions over the next ticks; the set must not change any more. */
    public static void tell(int dimension, LongOpenHashSet changed) {
        if (!changed.isEmpty()) WAITING.add(new ProjectorNeighbours(dimension, changed));
    }

    public static int running() {
        return WAITING.isEmpty() ? 0 : 1;
    }

    public static void tick(Budget budget) {
        if (WAITING.isEmpty()) return;
        long began = System.nanoTime(), deadline = began + budget.share();
        while (!WAITING.isEmpty() && System.nanoTime() < deadline) {
            boolean told = true;
            try {
                told = WAITING.peek()
                    .tell(deadline);
            } finally {
                if (told) WAITING.remove();
            }
        }
        budget.spend(System.nanoTime() - began);
    }

    public static void clear() {
        WAITING.clear();
    }

    private boolean tell(long deadline) {
        World world = DimensionManager.getWorld(dimension);
        if (world == null) return true;
        while (positions.hasNext()) {
            for (int i = 0; i < BATCH && positions.hasNext(); i++) tellAround(world, positions.nextLong());
            if (System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    private void tellAround(World world, long position) {
        int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
            z = CoordinatePacker.unpackZ(position);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            int nx = x + side.offsetX, ny = y + side.offsetY, nz = z + side.offsetZ;
            long neighbour = CoordinatePacker.pack(nx, ny, nz);
            if (changed.contains(neighbour) || !world.blockExists(nx, ny, nz)) continue;
            Block block = world.getBlock(nx, ny, nz);
            if (block == Blocks.air
                || !GregTechAPI.isMachineBlock(block, world.getBlockMetadata(nx, ny, nz))
                    && !(world.getTileEntity(nx, ny, nz) instanceof IGregTechTileEntity)
                || !told.add(neighbour)) continue;
            GregTechAPI.causeMachineUpdate(world, nx, ny, nz);
        }
    }
}
