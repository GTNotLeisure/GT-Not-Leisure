package com.science.gtnl.common.projector;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;

import com.science.gtnl.common.packet.StructureAnimationStartPacket;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.config.MachineConfig;

import it.unimi.dsi.fastutil.longs.LongArrays;

public class ProjectorBatches {

    public static final int BUFFER_SIZE = 8192;
    private static final int PARALLEL_THRESHOLD = 1 << 18, MAX_WORKERS = 4;

    private ProjectorBatches() {}

    public static int limit() {
        return MachineConfig.projector.structureBlockLimit;
    }

    public static boolean canAnimate(Box box, int size) {
        return size <= StructureAnimationStartPacket.MAX_CELLS && box.fits();
    }

    // A complete survey can be proved against the owner's records without running the controller a second time.
    public static boolean canVerifyHistory(ProjectorSite site, int found, World world, ProjectorLedger.Site key) {
        if (found < PARALLEL_THRESHOLD || site.copies() != 1 || found != site.total() || !site.structure.formed)
            return false;
        int controller = site.structure.indexOf(0, 0, 0);
        if (controller < 0 || site.facesWrong(world, controller)
            || ProjectorMachines.controllerId(world.getTileEntity(key.x(), key.y(), key.z())) != key.machine())
            return false;
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger == null) return false;
        int recorded = 0;
        for (ProjectorLedger.Build build : ledger.builds(key)) recorded += build.size();
        return recorded >= found;
    }

    // Split at chunk boundaries. Workers only sort disjoint ranges of packed coordinates.
    public static long[] sortedKeys(List<Cell> cells, Box box) {
        int size = cells.size(), minX = box.minX() >> 4, minZ = box.minZ() >> 4;
        int width = (box.maxX() >> 4) - minX + 1;
        int workers = Math.min(MAX_WORKERS, Math.min(width, 1 + size / PARALLEL_THRESHOLD));
        int[] ends = new int[workers];
        if (workers > 1) {
            for (Cell cell : cells) ends[((cell.x() >> 4) - minX) * workers / width]++;
            int offset = 0;
            for (int i = 0; i < workers; i++) {
                int count = ends[i];
                ends[i] = offset;
                offset += count;
            }
        }
        long[] keys = new long[size];
        for (int i = 0; i < size; i++) {
            Cell cell = cells.get(i);
            int column = (cell.x() >> 4) - minX;
            int slot = workers == 1 ? i : ends[column * workers / width]++;
            long chunk = (long) column << 10 | (cell.z() >> 4) - minZ;
            keys[slot] = (chunk << 16 | cell.y() << 8 | (cell.z() & 15) << 4 | cell.x() & 15) << 28 | i;
        }
        if (size < PARALLEL_THRESHOLD) Arrays.sort(keys);
        else if (workers == 1) LongArrays.radixSort(keys);
        else IntStream.range(0, workers)
            .parallel()
            .forEach(i -> LongArrays.radixSort(keys, i == 0 ? 0 : ends[i - 1], ends[i]));
        return keys;
    }

    // The buffer bounds live snapshots, not the number of blocks a tick can process.
    public static void publish(ProjectorSession session, World world, List<BlockSnapshot> changes) {
        if (changes.isEmpty()) return;
        long began = System.nanoTime();
        for (BlockSnapshot snapshot : changes) ProjectorBlocks.publish(world, snapshot);
        session.published(changes.size(), began);
        changes.clear();
    }
}
