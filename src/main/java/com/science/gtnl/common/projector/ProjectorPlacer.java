package com.science.gtnl.common.projector;

import static com.science.gtnl.common.projector.ProjectorBuilder.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.BlockFluidFinite;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.config.MachineConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorPlacer {

    private static final int INITIAL_CAPACITY = 1024, ASK_TICKS = 20;

    private final ProjectorBuilder job;
    private final ProjectorSite site;
    private final boolean fillOnly;
    private final ProjectorBlocks.Harvest harvest = new ProjectorBlocks.Harvest();
    private final int[] itemOf;
    private final Material[] materials;
    private final Material[] charged;
    private BlockSnapshot[] pending;
    private Material[] costs;
    private int chargedKinds;
    private Replacement[] replacements;
    private final List<BlockSnapshot> captured = new ArrayList<>(1), removed = new ArrayList<>(1);
    private final List<BlockSnapshot> cleared = new ArrayList<>();
    private final List<ItemStack> refunds = new ArrayList<>();
    private final FluidFill fill;
    private int size;
    private EntityPlayerMP player;
    private World world;
    private ProjectorSupply supply;

    private static class Material {

        private final ItemStack stack;
        private ProjectorLedger.Kind observed;
        private int needed, known, askedAt = -ASK_TICKS, count, paid;

        private Material(ItemStack stack, int needed) {
            this.stack = stack;
            this.needed = needed;
        }
    }

    private static class Replacement implements Consumer<ItemStack> {

        private BlockSnapshot original;
        private ItemStack drop;
        private List<ItemStack> extra;

        @Override
        public void accept(ItemStack stack) {
            if (drop == null) drop = stack;
            else {
                if (extra == null) extra = new ArrayList<>();
                extra.add(stack);
            }
        }
    }

    public ProjectorPlacer(ProjectorBuilder job, ProjectorArrangement arrangement) {
        this(job, arrangement, false);
    }

    public ProjectorPlacer(ProjectorBuilder job, ProjectorArrangement arrangement, boolean fillOnly) {
        this.job = job;
        this.fillOnly = fillOnly;
        site = job.site;
        itemOf = arrangement == null ? new int[0] : arrangement.itemOf;
        materials = new Material[arrangement == null ? 0 : arrangement.items.length];
        for (int i = 0; i < materials.length; i++)
            materials[i] = new Material(arrangement.items[i], arrangement.needs[i]);
        int capacity = Math.min(INITIAL_CAPACITY, job.cells.length);
        pending = new BlockSnapshot[capacity];
        costs = new Material[capacity];
        charged = new Material[materials.length];
        replacements = new Replacement[capacity];
        fill = job.fluidStart < job.cells.length ? new FluidFill() : null;
    }

    // GT walks every connected machine block once per placed casing, so its updates stay off until the job ends.
    public void place(EntityPlayerMP player, long nanos) {
        if (nanos <= 0 || job.hiding() && job.next >= job.fluidStart
            && job.turnsDone >= job.turns.length
            && job.clearsDone >= job.clears.length) return;
        long deadline = System.nanoTime() + nanos;
        this.player = player;
        world = player.worldObj;
        boolean updates = ProjectorMachineUpdates.pause();
        try {
            ProjectorLight.hold(world, false);
            int limit = MachineConfig.projector.placeBatchLimit;
            for (int processed = 0; (limit <= 0 || processed < limit) && !job.placedAll(); processed++) {
                if (System.nanoTime() >= deadline - job.reserve(size + cleared.size(), nanos) || !step(deadline)) break;
                if (size >= ProjectorBatches.BUFFER_SIZE) flush();
                if (cleared.size() >= ProjectorBatches.BUFFER_SIZE) publishClears();
            }
        } finally {
            try {
                publishClears();
                flush();
                returnDrops();
            } finally {
                ProjectorLight.release();
                ProjectorMachineUpdates.resume(updates);
                this.player = null;
                world = null;
                supply = null;
            }
        }
    }

    // Controllers and fluids wait for the animation to end.
    private boolean step(long deadline) {
        if (job.turnsDone < job.turns.length) {
            turn(job.turns[job.turnsDone++]);
            return true;
        }
        if (job.clearsDone < job.clears.length) return clear(job.clears[job.clearsDone++]);
        if (!cleared.isEmpty()) publishClears();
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
        if (player instanceof StationOperator operator) {
            Cell cell = job.cells[index];
            if (!operator.mayPlace(cell.x(), cell.z(), cell.stack())) {
                job.denyStationPlacement();
                return false;
            }
        }
        boolean fluid = index >= job.fluidStart;
        int outcome = placeSafely(index);
        if (outcome == OBSTRUCTED && first) {
            job.retry.add(index);
            return true;
        }
        if (fluid && outcome != PLACED && outcome != EXISTING) fill.block(job.cells[index]);
        settle(index, outcome);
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
        int x = site.x(cell), y = site.y(cell), z = site.z(cell);
        byte state = site.inspect(world, cell, false);
        if (state == ProjectorSite.CORRECT) return;
        if (state == ProjectorSite.UNLOADED) job.outcomes[UNLOADED]++;
        else if (!site.facesWrong(world, cell)) job.outcomes[FAILED]++;
        else if (!ProjectorBlocks.mayChange(player, x, y, z)) job.turnsDenied++;
        else if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)
            ProjectorBlocks.face(tile, site.facing);
        else if (!ProjectorContainers.face(world.getTileEntity(x, y, z), site.facing, player)) job.turnsDenied++;
    }

    private boolean clear(int cell) {
        int x = site.x(cell), y = site.y(cell), z = site.z(cell), outcome;
        try {
            byte state = site.inspect(world, cell, false);
            if (state == ProjectorSite.CORRECT) return true;
            if (state == ProjectorSite.UNLOADED) outcome = UNLOADED;
            else if (state != ProjectorSite.WRONG || !site.canClear(world, cell)) outcome = OCCUPIED;
            else outcome = harvest.clear(player, x, y, z, this::refund, cleared);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector build {} could not clear {} {} {}", job.id, x, y, z, e);
            outcome = FAILED;
        }
        if (outcome == CLEARED) {
            job.cleared++;
            job.changed.add(CoordinatePacker.pack(x, y, z));
            job.denied = 0;
        } else {
            job.outcomes[outcome == CONTENTS ? OCCUPIED : outcome]++;
            if (outcome == BLOCKED || outcome == REFUSED) job.denied++;
        }
        return job.denied < DENIED_LIMIT;
    }

    private void publishClears() {
        ProjectorBatches.publish(job, world, cleared);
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
        byte state = site.inspect(world, cell.cell(), false);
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
        if (fluid && !fill.canFill(cell)) return OBSTRUCTED;
        boolean grouped = !free && cell.layer() == StructurePlaceLayers.SOLID && !block.hasTileEntity(meta);
        if (!grouped && size > 0) {
            flush();
            state = site.inspect(world, cell.cell(), false);
            if (state == ProjectorSite.CORRECT) return EXISTING;
            if (state == ProjectorSite.UNLOADED) return UNLOADED;
        }
        Material material = free ? null : materials[itemOf[index]];
        if (material != null && !has(material)) return SHORT;
        ItemStack stack = ProjectorBlocks.single(cell.stack(), 1);
        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, ForgeDirection.UP.ordinal(), stack))
            return BLOCKED;
        if (world.getBlock(x, y, z) != Blocks.air && (fillOnly || player instanceof StationOperator
            || !site.canClear(world, cell.cell())
            || ProjectorBlocks.isProtected(world.getTileEntity(x, y, z)))) return OCCUPIED;
        Replacement replacement = state == ProjectorSite.WRONG ? new Replacement() : null;
        // Multi-block events expose their list to other mods, so only a single block uses the shared one.
        List<BlockSnapshot> snapshots = captured;
        snapshots.clear();
        boolean keep = false;
        try {
            if (replacement != null) {
                removed.clear();
                int cleared = harvest.replace(player, x, y, z, replacement, removed);
                if (cleared != CLEARED) return cleared;
                // Broken ice leaves water behind, which the new block replaces.
                if (removed.isEmpty() || !world.getBlock(x, y, z)
                    .isReplaceable(world, x, y, z)) return FAILED;
            }
            // Ignore entity collisions while retaining the block's own placement and support rules.
            if (!world.canPlaceEntityOnSide(block, x, y, z, true, ForgeDirection.UP.ordinal(), null, stack))
                return OBSTRUCTED;
            boolean placed = fluid ? setFluid(block, meta, cell) : setBlock(item, stack, meta, cell);
            if (!placed || world.getBlock(x, y, z) != block) return FAILED;
            // A custom ItemBlock can also write to neighboring cells outside the authorized plan.
            if (fillOnly || player instanceof StationOperator) {
                if (snapshots.isEmpty()) return REFUSED;
                for (BlockSnapshot snapshot : snapshots) if (snapshot.x != x || snapshot.y != y
                    || snapshot.z != z
                    || snapshot.getReplacedBlock() != Blocks.air) return REFUSED;
            }
            if (snapshots.size() > 1) snapshots = new ArrayList<>(snapshots);
            TileEntity placedTile = world.getTileEntity(x, y, z);
            int machine = site.structure.machines[site.local(cell.cell())];
            if (machine > 0) {
                if (!(placedTile instanceof IGregTechTileEntity tile) || tile.getMetaTileID() != machine) return FAILED;
                orient(cell, tile);
            } else if (site.structure.settings.machine() >= ProjectorContainers.FIRST_ID && site.isController(x, y, z)
                && !ProjectorContainers.dormant(site.structure.settings.machine(), block)) {
                    if (ProjectorMachines.controllerId(placedTile) != site.structure.settings.machine()) return FAILED;
                    if (!ProjectorContainers.face(placedTile, site.facing, player)) return REFUSED;
                }
            int placedMeta = world.getBlockMetadata(x, y, z);
            if (!fluid && site.structure.hasBlockOverride(site.local(cell.cell()))
                && ProjectorStructure.damageOf(world, block, placedMeta, x, y, z) != cell.stack()
                    .getItemDamage())
                return FAILED;
            if (!allowed(snapshots)) return REFUSED;
            if (world.getBlock(x, y, z) != block || world.getBlockMetadata(x, y, z) != placedMeta
                || placedTile != null && world.getTileEntity(x, y, z) != placedTile
                || placedTile instanceof IGregTechTileEntity tile && tile.getMetaTileID() != machine) return FAILED;
            if (fluid && !fill.contained(cell, false)) return OBSTRUCTED;
            if (grouped && isPlain(snapshots, replacement, x, y, z)) {
                if (replacement != null) replacement.original = removed.get(0);
                add(snapshots.get(0), material, replacement);
                keep = true;
                return PLACED;
            }
            flush();
            if (material != null && !takeOne(material)) return SHORT;
            keep = true;
            record(cell.stack(), x, y, z, null);
            if (replacement != null) {
                hand(replacement);
                for (BlockSnapshot old : removed) {
                    if (old.x != x || old.y != y || old.z != z) ProjectorBlocks.publish(world, old);
                }
            }
            for (BlockSnapshot snapshot : snapshots) ProjectorBlocks.publish(world, snapshot);
            return PLACED;
        } finally {
            if (!keep) {
                ProjectorBlocks.restore(world, snapshots);
                if (replacement != null) ProjectorBlocks.restore(world, removed);
            }
        }
    }

    private boolean setFluid(Block block, int meta, Cell cell) {
        int level = ProjectorFluids.usesZeroSourceLevel(block) ? 0 : meta, first = startCapture();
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
        if (snapshots.size() != 1 || replacement != null && removed.size() != 1 || world.getTileEntity(x, y, z) != null)
            return false;
        BlockSnapshot snapshot = snapshots.get(0);
        return snapshot.x == x && snapshot.y == y && snapshot.z == z;
    }

    private void orient(Cell cell, IGregTechTileEntity tile) {
        if (site.isController(cell.x(), cell.y(), cell.z())) ProjectorBlocks.face(tile, site.facing);
        else if (cell.front() >= 0) tile.setFrontFacing(ForgeDirection.getOrientation(cell.front()));
    }

    private void add(BlockSnapshot snapshot, Material material, Replacement replacement) {
        if (size == pending.length) {
            int capacity = Math.min(job.cells.length, size * 2);
            pending = Arrays.copyOf(pending, capacity);
            costs = Arrays.copyOf(costs, capacity);
            replacements = Arrays.copyOf(replacements, capacity);
        }
        replacements[size] = replacement;
        pending[size] = snapshot;
        costs[size++] = material;
        if (material.count++ == 0) charged[chargedKinds++] = material;
    }

    private void flush() {
        if (size == 0) return;
        long began = System.nanoTime();
        int end = size;
        size = 0;
        boolean fullyPaid = true;
        for (int i = 0; i < chargedKinds; i++) {
            if (!pay(charged[i])) fullyPaid = false;
        }
        chargedKinds = 0;
        if (!fullyPaid) restoreUnpaid(end);
        for (int i = 0; i < end; i++) {
            BlockSnapshot snapshot = pending[i];
            if (snapshot == null) continue;
            Material material = costs[i];
            material.observed = record(material.stack, snapshot.x, snapshot.y, snapshot.z, material.observed);
        }
        for (int i = 0; i < end; i++) {
            BlockSnapshot snapshot = pending[i];
            Replacement replacement = replacements[i];
            pending[i] = null;
            costs[i] = null;
            replacements[i] = null;
            if (snapshot == null) continue;
            if (replacement != null) hand(replacement);
            ProjectorBlocks.publish(world, replacement == null ? snapshot : replacement.original);
        }
        job.published(end, began);
    }

    private void restoreUnpaid(int end) {
        List<BlockSnapshot> unpaid = new ArrayList<>();
        for (int i = 0; i < end; i++) {
            if (costs[i].paid > 0) {
                costs[i].paid--;
                continue;
            }
            BlockSnapshot snapshot = pending[i];
            job.outcomes[PLACED]--;
            job.outcomes[SHORT]++;
            job.skipped.add(job.box.index(snapshot.x, snapshot.y, snapshot.z));
            if (replacements[i] != null) unpaid.add(replacements[i].original);
            unpaid.add(snapshot);
            pending[i] = null;
        }
        ProjectorBlocks.restore(world, unpaid);
    }

    // The supply already limits wireless extraction to the terminal's available charge.
    private boolean pay(Material material) {
        int count = material.count;
        material.count = 0;
        material.paid = 0;
        material.needed -= count;
        while (material.paid < count) {
            int taken = take(material, count - material.paid);
            if (taken == 0) break;
            material.paid += taken;
        }
        boolean complete = material.paid == count;
        material.known = complete ? material.known - count : 0;
        return complete;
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

    private ProjectorLedger.Kind record(ItemStack stack, int x, int y, int z, ProjectorLedger.Kind previous) {
        long position = CoordinatePacker.pack(x, y, z);
        job.changed.add(position);
        ProjectorLedger.Kind kind = ProjectorLedger.Kind
            .at(world, Item.getIdFromItem(stack.getItem()), stack.getItemDamage(), x, y, z, previous);
        job.record.add(position, kind);
        return kind;
    }

    private void hand(Replacement replacement) {
        job.cleared++;
        if (replacement.drop != null) refund(replacement.drop);
        if (replacement.extra != null) for (ItemStack stack : replacement.extra) refund(stack);
    }

    private void refund(ItemStack drop) {
        ProjectorBlocks.merge(refunds, drop);
        if (refunds.size() >= 16) returnDrops();
    }

    private void returnDrops() {
        for (ItemStack stack : refunds) {
            int limit = stack.getMaxStackSize();
            while (stack.stackSize > limit) ProjectorBlocks.give(player, stack.splitStack(limit));
            ProjectorBlocks.give(player, stack);
        }
        refunds.clear();
    }

    // A missing wall or support keeps the entire connected pool dry.
    private class FluidFill {

        private final Long2ObjectOpenHashMap<Block> sources = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet blocked = new LongOpenHashSet();
        private final LongArrayList open = new LongArrayList();
        private int indexed = job.fluidStart, checked = job.fluidStart;

        private Block source(Cell cell) {
            return ProjectorBlocks.source(
                ((ItemBlock) cell.stack()
                    .getItem()).field_150939_a);
        }

        private boolean ready(long deadline) {
            while (indexed < job.cells.length) {
                Cell cell = job.cells[indexed++];
                sources.put(CoordinatePacker.pack(cell.x(), cell.y(), cell.z()), source(cell));
                if (indexed % 256 == 0 && System.nanoTime() >= deadline) return false;
            }
            while (!open.isEmpty() || checked < job.cells.length) {
                if (System.nanoTime() >= deadline) return false;
                if (!open.isEmpty()) spread();
                else {
                    Cell cell = job.cells[checked++];
                    if (blocked.contains(CoordinatePacker.pack(cell.x(), cell.y(), cell.z()))) continue;
                    if (!world.blockExists(cell.x(), cell.y(), cell.z()) || !contained(cell, true)) block(cell);
                }
            }
            return true;
        }

        private void block(Cell cell) {
            long start = CoordinatePacker.pack(cell.x(), cell.y(), cell.z());
            if (blocked.add(start)) open.add(start);
        }

        private void spread() {
            long position = open.removeLong(open.size() - 1);
            int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
                z = CoordinatePacker.unpackZ(position);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                long next = CoordinatePacker.pack(x + side.offsetX, y + side.offsetY, z + side.offsetZ);
                if (sources.containsKey(next) && blocked.add(next)) open.add(next);
            }
        }

        private boolean canFill(Cell cell) {
            return !blocked.contains(CoordinatePacker.pack(cell.x(), cell.y(), cell.z())) && contained(cell, false);
        }

        private boolean contained(Cell cell, boolean planning) {
            Block source = source(cell);
            ForgeDirection flow = StructurePlaceLayers.rises(source) ? ForgeDirection.UP : ForgeDirection.DOWN;
            Block current = world.getBlock(cell.x(), cell.y(), cell.z());
            if (StructurePlaceLayers.of(current) == StructurePlaceLayers.FLUID
                && ProjectorBlocks.source(current) != source) return false;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                int x = cell.x() + side.offsetX, y = cell.y() + side.offsetY, z = cell.z() + side.offsetZ;
                if ((y < 0 || y > 255) && side == flow.getOpposite()) continue;
                if (!world.blockExists(x, y, z)) return false;
                Block planned = sources.get(CoordinatePacker.pack(x, y, z));
                if (planned != null && planned != source) return false;
                Block neighbour = world.getBlock(x, y, z);
                if (StructurePlaceLayers.of(neighbour) == StructurePlaceLayers.FLUID) {
                    if (ProjectorBlocks.source(neighbour) != source) return false;
                    int full = neighbour instanceof BlockFluidFinite finite ? finite.getMaxRenderHeightMeta() : 0;
                    if (world.getBlockMetadata(x, y, z) == full) continue;
                }
                if (side == flow.getOpposite() || planned != null && (planning || side != flow)) continue;
                if (!neighbour.getMaterial()
                    .blocksMovement() || neighbour.isReplaceable(world, x, y, z)) return false;
            }
            return true;
        }
    }
}
