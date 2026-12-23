package com.science.gtnl.common.projector;

import static com.science.gtnl.common.projector.ProjectorBuilder.*;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.world.BlockEvent;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorPlacer {

    private static final int BATCH_LIMIT = 8192, ASK_TICKS = 20;

    private final ProjectorBuilder job;
    private final ProjectorSite site;
    private final int[] itemOf;
    private final Material[] materials;
    private final BlockSnapshot[] pending;
    private final Material[] costs;
    private final Replacement[] replacements;
    private final List<BlockSnapshot> captured = new ArrayList<>(1);
    private final FluidFill fill;
    private int size;
    private EntityPlayerMP player;
    private World world;
    private ProjectorSupply supply;

    private static class Material {

        private final ItemStack stack;
        private int needed, known, askedAt = -ASK_TICKS, count, paid;

        private Material(ItemStack stack, int needed) {
            this.stack = stack;
            this.needed = needed;
        }
    }

    private static class Replacement {

        private final List<BlockSnapshot> removed = new ArrayList<>(1);
        private final List<ItemStack> drops = new ArrayList<>(1);
    }

    public ProjectorPlacer(ProjectorBuilder job, ProjectorArrangement arrangement) {
        this.job = job;
        site = job.site;
        itemOf = arrangement == null ? new int[0] : arrangement.itemOf;
        materials = new Material[arrangement == null ? 0 : arrangement.items.length];
        for (int i = 0; i < materials.length; i++)
            materials[i] = new Material(arrangement.items[i], arrangement.needs[i]);
        int capacity = Math.min(BATCH_LIMIT, job.cells.length);
        pending = new BlockSnapshot[capacity];
        costs = new Material[capacity];
        replacements = new Replacement[capacity];
        fill = job.fluidStart < job.cells.length ? new FluidFill() : null;
    }

    // GT walks every connected machine block once per placed casing, so its updates stay off until the job ends.
    public void place(EntityPlayerMP player, long nanos) {
        if (nanos <= 0 || job.hiding() && job.next >= job.fluidStart
            && job.turnsDone >= job.turns.length
            && job.clearsDone >= job.clears.length) return;
        long deadline = System.nanoTime() + nanos, writeDeadline = deadline - nanos / 3;
        this.player = player;
        world = player.worldObj;
        boolean updates = ProjectorMachineUpdates.pause();
        ProjectorLight.hold(world, false);
        try {
            while (!job.placedAll() && System.nanoTime() < (size == 0 ? deadline : writeDeadline)) {
                if (!step(deadline)) break;
            }
        } finally {
            try {
                flush();
            } finally {
                ProjectorLight.release();
                ProjectorMachineUpdates.resume(updates);
                this.player = null;
                world = null;
                supply = null;
            }
        }
    }

    // Controllers and fluids wait for the animation to end; a player standing in the site may be gone by then.
    private boolean step(long deadline) {
        if (job.turnsDone < job.turns.length) {
            turn(job.turns[job.turnsDone++]);
            return true;
        }
        if (job.clearsDone < job.clears.length) return clear(job.clears[job.clearsDone++]);
        boolean first = job.next < job.fluidStart;
        int index;
        if (first) {
            index = job.next++;
            Cell cell = job.cells[index];
            if (site.isController(cell.x(), cell.y(), cell.z())) {
                job.controllers.add(index);
                return true;
            }
        } else if (job.hiding()) return false;
        else if (job.retried < job.retry.size()) index = job.retry.getInt(job.retried++);
        else if (job.controllersPlaced < job.controllers.size())
            index = job.controllers.getInt(job.controllersPlaced++);
        else {
            flush();
            if (!fill.ready(deadline)) return false;
            index = job.next++;
        }
        boolean fluid = index >= job.fluidStart;
        int outcome = fluid && !fill.canFill(job.cells[index]) ? OBSTRUCTED : placeSafely(index);
        if (outcome == OBSTRUCTED && first) {
            job.retry.add(index);
            return true;
        }
        if (fluid && outcome != PLACED && outcome != EXISTING) fill.block(job.cells[index]);
        settle(index, outcome);
        if (size > 0 && size == pending.length) flush();
        return job.denied < DENIED_LIMIT;
    }

    private void settle(int index, int outcome) {
        Cell cell = job.cells[index];
        job.settled++;
        job.outcomes[outcome]++;
        if (outcome == PLACED) job.denied = 0;
        else if (outcome == REFUSED || outcome == BLOCKED) job.denied++;
        if (outcome != PLACED) {
            materials[itemOf[index]].needed--;
            job.skipped.add(job.box.index(cell.x(), cell.y(), cell.z()));
        }
    }

    private void turn(int cell) {
        int x = site.worldX[cell], y = site.worldY[cell], z = site.worldZ[cell];
        if (!world.blockExists(x, y, z) || !site.facesWrong(world, cell)) return;
        if (!ProjectorBlocks.mayChange(player, x, y, z)) job.turnsDenied++;
        else if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)
            ProjectorBlocks.face(tile, site.facing);
    }

    private boolean clear(int cell) {
        int x = site.worldX[cell], y = site.worldY[cell], z = site.worldZ[cell], outcome;
        try {
            outcome = site.compute(world, cell) == ProjectorSite.WRONG ? ProjectorBlocks.clear(player, x, y, z)
                : EXISTING;
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector build {} could not clear {} {} {}", job.id, x, y, z, e);
            return true;
        }
        if (outcome == CLEARED) {
            job.cleared++;
            job.changed.add(CoordinatePacker.pack(x, y, z));
            job.denied = 0;
        } else if (outcome == BLOCKED || outcome == REFUSED) job.denied++;
        return job.denied < DENIED_LIMIT;
    }

    private int placeSafely(int index) {
        try {
            return place(index);
        } catch (RuntimeException e) {
            Cell cell = job.cells[index];
            ScienceNotLeisure.LOG.warn(
                "Projector build {} could not place {} at {} {} {}",
                job.id,
                cell.stack(),
                cell.x(),
                cell.y(),
                cell.z(),
                e);
            return FAILED;
        }
    }

    private ProjectorSupply supply() {
        if (supply == null) supply = ProjectorSupply.of(player, job.projector);
        return supply;
    }

    // Every question searches the whole network; paying finds a shortage in any case.
    private boolean has(Material material) {
        if (job.ticks != material.askedAt
            && (material.count >= material.known || job.ticks - material.askedAt >= ASK_TICKS)) {
            material.askedAt = job.ticks;
            material.known = supply().available(material.stack, Math.max(1, material.needed));
        }
        return material.count < material.known;
    }

    private int place(int index) {
        Cell cell = job.cells[index];
        int x = cell.x(), y = cell.y(), z = cell.z();
        byte state = site.compute(world, cell.cell());
        if (state == ProjectorSite.CORRECT) return EXISTING;
        if (state == ProjectorSite.UNLOADED) return UNLOADED;
        if (world.captureBlockSnapshots || world.restoringBlockSnapshots) return FAILED;
        ItemBlock item = (ItemBlock) cell.stack()
            .getItem();
        int meta = item.getMetadata(
            cell.stack()
                .getItemDamage());
        Block block = ProjectorBlocks.source(item.field_150939_a);
        boolean fluid = cell.isFluid(), free = player.capabilities.isCreativeMode || fluid;
        boolean grouped = !free && cell.layer() == StructurePlaceLayers.SOLID && !block.hasTileEntity(meta);
        if (!grouped && size > 0) {
            flush();
            state = site.compute(world, cell.cell());
            if (state == ProjectorSite.CORRECT) return EXISTING;
            if (state == ProjectorSite.UNLOADED) return UNLOADED;
        }
        Material material = free ? null : materials[itemOf[index]];
        if (material != null && !has(material)) return SHORT;
        ItemStack stack = ProjectorBlocks.single(cell.stack(), 1);
        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, ForgeDirection.UP.ordinal(), stack))
            return BLOCKED;
        if (!world.isAirBlock(x, y, z) && ProjectorBlocks.isProtected(world.getTileEntity(x, y, z))) return OCCUPIED;
        Replacement replacement = state == ProjectorSite.WRONG ? new Replacement() : null;
        // Multi-block events expose their list to other mods, so only a single block uses the shared one.
        List<BlockSnapshot> snapshots = captured;
        snapshots.clear();
        boolean keep = false;
        try {
            if (replacement != null) {
                int cleared = ProjectorBlocks
                    .breakAsPlayer(player, x, y, z, true, null, replacement.drops::add, replacement.removed);
                if (cleared != CLEARED) return cleared;
                // Broken ice leaves water behind, which the new block replaces.
                if (replacement.removed.isEmpty() || !world.getBlock(x, y, z)
                    .isReplaceable(world, x, y, z)) return FAILED;
            }
            if (!world.canPlaceEntityOnSide(block, x, y, z, false, ForgeDirection.UP.ordinal(), null, stack))
                return OBSTRUCTED;
            boolean placed = fluid ? setFluid(block, meta, cell) : setBlock(item, stack, meta, cell);
            if (!placed || world.getBlock(x, y, z) != block) return FAILED;
            if (snapshots.size() > 1) snapshots = new ArrayList<>(snapshots);
            if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile) {
                if (tile.getMetaTileID() != stack.getItemDamage()) return FAILED;
                orient(cell, tile);
            }
            if (!allowed(snapshots)) return REFUSED;
            if (world.getBlock(x, y, z) != block) return FAILED;
            if (fluid && !fill.contained(cell, false)) return OBSTRUCTED;
            if (grouped && isPlain(snapshots, replacement, x, y, z)) {
                add(snapshots.get(0), material, replacement);
                keep = true;
                return PLACED;
            }
            flush();
            if (material != null && !takeOne(material)) return SHORT;
            keep = true;
            record(cell.stack(), x, y, z);
            if (replacement != null) {
                hand(replacement);
                for (BlockSnapshot removed : replacement.removed) {
                    if (removed.x != x || removed.y != y || removed.z != z) ProjectorBlocks.publish(world, removed);
                }
            }
            for (BlockSnapshot snapshot : snapshots) ProjectorBlocks.publish(world, snapshot);
            return PLACED;
        } finally {
            if (!keep) {
                ProjectorBlocks.restore(world, snapshots);
                if (replacement != null) ProjectorBlocks.restore(world, replacement.removed);
            }
        }
    }

    private boolean setFluid(Block block, int meta, Cell cell) {
        int level = block == Blocks.water || block == Blocks.lava ? 0 : meta, first = startCapture();
        try {
            return world.setBlock(cell.x(), cell.y(), cell.z(), block, level, 2);
        } finally {
            ProjectorBlocks.finishCapture(world, first, captured);
        }
    }

    private boolean setBlock(ItemBlock item, ItemStack stack, int meta, Cell cell) {
        int first = startCapture();
        try {
            return item.placeBlockAt(
                stack,
                player,
                world,
                cell.x(),
                cell.y(),
                cell.z(),
                ForgeDirection.UP.ordinal(),
                0.5f,
                0.5f,
                0.5f,
                meta);
        } finally {
            ProjectorBlocks.finishCapture(world, first, captured);
        }
    }

    private int startCapture() {
        int first = world.capturedBlockSnapshots.size();
        world.captureBlockSnapshots = true;
        return first;
    }

    private boolean allowed(List<BlockSnapshot> snapshots) {
        if (snapshots.isEmpty()) return true;
        BlockEvent.PlaceEvent event = snapshots.size() > 1
            ? ForgeEventFactory.onPlayerMultiBlockPlace(player, snapshots, ForgeDirection.UP)
            : ForgeEventFactory.onPlayerBlockPlace(player, snapshots.get(0), ForgeDirection.UP);
        return !event.isCanceled();
    }

    private boolean isPlain(List<BlockSnapshot> snapshots, Replacement replacement, int x, int y, int z) {
        if (snapshots.size() != 1 || replacement != null && replacement.removed.size() != 1
            || world.getTileEntity(x, y, z) != null) return false;
        BlockSnapshot snapshot = snapshots.get(0);
        return snapshot.x == x && snapshot.y == y && snapshot.z == z;
    }

    private void orient(Cell cell, IGregTechTileEntity tile) {
        if (site.isController(cell.x(), cell.y(), cell.z())) ProjectorBlocks.face(tile, site.facing);
        else if (cell.front() >= 0) tile.setFrontFacing(ForgeDirection.getOrientation(cell.front()));
    }

    private void add(BlockSnapshot snapshot, Material material, Replacement replacement) {
        replacements[size] = replacement;
        pending[size] = snapshot;
        costs[size++] = material;
        material.count++;
    }

    private void flush() {
        if (size == 0) return;
        int end = size;
        size = 0;
        for (Material material : materials) if (material.count > 0) pay(material);
        List<BlockSnapshot> unpaid = null;
        for (int i = 0; i < end; i++) {
            if (costs[i].paid > 0) {
                costs[i].paid--;
                continue;
            }
            if (unpaid == null) unpaid = new ArrayList<>();
            BlockSnapshot snapshot = pending[i];
            job.outcomes[PLACED]--;
            job.outcomes[SHORT]++;
            job.skipped.add(job.box.index(snapshot.x, snapshot.y, snapshot.z));
            if (replacements[i] != null) unpaid.addAll(replacements[i].removed);
            unpaid.add(snapshot);
            pending[i] = null;
        }
        if (unpaid != null) ProjectorBlocks.restore(world, unpaid);
        for (int i = 0; i < end; i++) {
            BlockSnapshot snapshot = pending[i];
            if (snapshot != null) record(costs[i].stack, snapshot.x, snapshot.y, snapshot.z);
        }
        for (int i = 0; i < end; i++) {
            BlockSnapshot snapshot = pending[i];
            Replacement replacement = replacements[i];
            pending[i] = null;
            costs[i] = null;
            replacements[i] = null;
            if (snapshot == null) continue;
            if (replacement != null) hand(replacement);
            ProjectorBlocks.publish(world, replacement == null ? snapshot : replacement.removed.get(0));
        }
    }

    // A wireless terminal can afford a smaller request even when it refuses a full stack.
    private void pay(Material material) {
        int count = material.count, request = count;
        material.count = 0;
        material.needed -= count;
        while (material.paid < count) {
            int taken = take(material, request);
            if (taken > 0) {
                material.paid += taken;
                request = Math.min(request, count - material.paid);
            } else if (request == 1) break;
            else request /= 2;
        }
        material.known = material.paid < count ? 0 : material.known - count;
    }

    private boolean takeOne(Material material) {
        boolean taken = take(material, 1) > 0;
        if (taken) material.needed--;
        material.known = taken ? material.known - 1 : 0;
        return taken;
    }

    private int take(Material material, int count) {
        try {
            return supply().take(material.stack, count);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector build {} could not take {}", job.id, material.stack, e);
            return 0;
        }
    }

    private void record(ItemStack stack, int x, int y, int z) {
        job.changed.add(CoordinatePacker.pack(x, y, z));
        job.record.add(
            CoordinatePacker.pack(x, y, z),
            ProjectorLedger.Kind.at(world, Item.getIdFromItem(stack.getItem()), stack.getItemDamage(), x, y, z));
    }

    private void hand(Replacement replacement) {
        job.cleared++;
        for (ItemStack drop : replacement.drops) ProjectorBlocks.give(player, drop);
    }

    // Every source needs a floor and walls, and one that lacks them keeps its whole pool dry. Open tops are fine.
    private class FluidFill {

        private final Long2ObjectOpenHashMap<Block> sources = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet blocked = new LongOpenHashSet();
        private int checked = job.fluidStart;

        private FluidFill() {
            for (int i = checked; i < job.cells.length; i++) {
                Cell cell = job.cells[i];
                sources.put(CoordinatePacker.pack(cell.x(), cell.y(), cell.z()), source(cell));
            }
        }

        private Block source(Cell cell) {
            return ProjectorBlocks.source(
                ((ItemBlock) cell.stack()
                    .getItem()).field_150939_a);
        }

        private boolean ready(long deadline) {
            while (checked < job.cells.length) {
                if (System.nanoTime() >= deadline) return false;
                Cell cell = job.cells[checked++];
                if (!contained(cell, true)) block(cell);
            }
            return true;
        }

        private void block(Cell cell) {
            LongArrayList open = new LongArrayList();
            long start = CoordinatePacker.pack(cell.x(), cell.y(), cell.z());
            if (blocked.add(start)) open.add(start);
            while (!open.isEmpty()) {
                long position = open.removeLong(open.size() - 1);
                int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
                    z = CoordinatePacker.unpackZ(position);
                for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                    long next = CoordinatePacker.pack(x + side.offsetX, y + side.offsetY, z + side.offsetZ);
                    if (sources.containsKey(next) && blocked.add(next)) open.add(next);
                }
            }
        }

        private boolean canFill(Cell cell) {
            return !blocked.contains(CoordinatePacker.pack(cell.x(), cell.y(), cell.z())) && contained(cell, false);
        }

        private boolean contained(Cell cell, boolean planning) {
            Block source = source(cell);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                int x = cell.x() + side.offsetX, y = cell.y() + side.offsetY, z = cell.z() + side.offsetZ;
                if (!world.blockExists(x, y, z)) return false;
                Block planned = sources.get(CoordinatePacker.pack(x, y, z));
                if (planned != null && planned != source) return false;
                Block neighbour = world.getBlock(x, y, z);
                if (StructurePlaceLayers.of(neighbour) == StructurePlaceLayers.FLUID) {
                    if (ProjectorBlocks.source(neighbour) != source) return false;
                    if (world.getBlockMetadata(x, y, z) == 0) continue;
                }
                if (side == ForgeDirection.UP || planned != null && (planning || side != ForgeDirection.DOWN)) continue;
                if (!neighbour.getMaterial()
                    .blocksMovement() || neighbour.isReplaceable(world, x, y, z)) return false;
            }
            return true;
        }
    }
}
