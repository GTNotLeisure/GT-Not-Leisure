package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.BlockSnapshot;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.projector.ProjectorArrangement.Material;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.config.MachineConfig;

import appeng.api.config.SecurityPermissions;
import gregtech.GTMod;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

public class ProjectorDismantler extends ProjectorSession {

    public static final int READY_TIMEOUT = 200, DELIVER_ITEMS = 1024, DELIVER_KINDS = 8, RETRY_TICKS = 10,
        REPORT_TICKS = 5, DENIED_LIMIT = 256, LIGHT_TICKS = 40;
    public static final int REMOVED = 0, CHANGED = 1, DENIED = 2, OUTCOMES = 3;

    public final Cell[] cells;
    public final int[] outcomes = new int[OUTCOMES];
    public int next;
    private final ProjectorLedger.Site ledgerSite;
    private final boolean undo;
    private final ProjectorLedger.Build record, leftover, source;
    private final boolean delegated;
    private String interruption;
    private final BitSet processedCells = new BitSet();
    private final int[] machineCells;
    private final LongArrayList pools;
    private int poolCursor, occupied;
    private final List<MTEMultiBlockBase> machines = new ArrayList<>();
    private final List<TileEntity> frozen = new ArrayList<>();
    private final List<ItemStack> held = new ArrayList<>();
    private final Int2ObjectOpenHashMap<Material> returnedStacks = new Int2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<ProjectorLedger.Kind> removed = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<ProjectorLedger.Kind> gone;
    // What the machines put back, such as rings they had turned into an animation; nobody was told of these yet.
    private final List<BlockSnapshot> returned = new ArrayList<>(), notifications = new ArrayList<>();
    private final ProjectorLedger.Build returnedRecord = new ProjectorLedger.Build();
    private ProjectorNetwork.Link network;
    private int nextReturned, recalled, heldItems, networkTick = -1, retryTick, denied, reported = -1, toNetwork,
        toPlayer;
    private boolean ready, paused, keepsShell;

    public ProjectorDismantler(EntityPlayerMP player, ProjectorPreparation preparation,
        ProjectorArrangement arrangement) {
        super(player, preparation.projector, arrangement.box, arrangement.show);
        cells = arrangement.cells;
        removed.ensureCapacity(cells.length);
        delegated = player instanceof StationOperator;
        source = preparation.sourceBuild();
        record = arrangement.record;
        leftover = preparation.leftover;
        undo = preparation.kind == ProjectorPreparation.Kind.UNDO;
        machineCells = arrangement.machines;
        pools = preparation.pools;
        gone = preparation.gone;
        ledgerSite = ProjectorLedger.Site.of(owner, preparation.plan);
    }

    public static void undo(EntityPlayerMP player, int location) {
        ProjectorPreparation.request(player, location, ProjectorPreparation.Kind.UNDO);
    }

    public static void ready(EntityPlayerMP player, int id) {
        if (ProjectorSession.of(player.getUniqueID()) instanceof ProjectorDismantler job && job.id == id)
            job.ready = true;
    }

    @Override
    public void begin(EntityPlayerMP player) {
        super.begin(player);
        hold(player);
        if (!delegated) HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "dismantling"));
    }

    // The machine must neither run on half its blocks nor form again meanwhile. GT does not save this countdown.
    private void hold(EntityPlayerMP player) {
        World world = player.worldObj;
        for (int i : machineCells) {
            Cell cell = cells[i];
            hold(
                player,
                world,
                cell.x(),
                cell.y(),
                cell.z(),
                record.kind(cell.cell())
                    .machine());
        }
        // The controller may be older than the build that is undone.
        if (undo) hold(player, world, ledgerSite.x(), ledgerSite.y(), ledgerSite.z(), ledgerSite.machine());
    }

    // A ticking controller may fill its water in again while the walls come down.
    private void hold(EntityPlayerMP player, World world, int x, int y, int z, int expected) {
        if (!world.blockExists(x, y, z) || !(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity base)
            || base.getMetaTileID() != expected
            || !(base.getMetaTileEntity() instanceof MTEMultiBlockBase machine)
            || machines.contains(machine)
            || !ProjectorBlocks.mayChange(player, x, y, z)) return;
        machine.mMachine = false;
        machine.setStructureUpdateTime(Integer.MAX_VALUE);
        machines.add(machine);
        if (base instanceof TileEntity tile && world.loadedTileEntityList.remove(tile)) frozen.add(tile);
    }

    private boolean unfreeze() {
        World world = DimensionManager.getWorld(dimension);
        boolean taken = false;
        for (TileEntity tile : frozen) {
            if (world == null || !world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)) continue;
            if (world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile) world.addTileEntity(tile);
            else taken = true;
        }
        frozen.clear();
        return taken;
    }

    @Override
    protected End work(EntityPlayerMP player, long nanos) {
        if (delegated) {
            interruption = ProjectorOrders.buildAccess(projector, player);
            if (interruption != null) return End.DENIED;
        } else if (ticks % HEARTBEAT_TICKS == 0) {
            admitViewers(player);
            send(StructureAnimationStatePacket.PROGRESS, 0);
        }
        if (show != null && !ready && ticks < READY_TIMEOUT) return null;
        if (nanos > 0) remove(player, nanos);
        if (ticks % LIGHT_TICKS == 0) ProjectorLight.settle(dimension, box);
        if (!delegated && !keepsShell) report(player);
        if (denied >= DENIED_LIMIT) return End.DENIED;
        return !keepsShell && (next < cells.length || recalled < machines.size() || nextReturned < returned.size())
            || !held.isEmpty()
            || !ProjectorLight.settle(dimension, box) ? null : End.DONE;
    }

    @Override
    protected void catchUp(EntityPlayerMP viewer) {
        ScienceNotLeisure.network
            .sendTo(new StructureAnimationStatePacket(id, StructureAnimationStatePacket.BUILT, next), viewer);
    }

    private int processed() {
        return outcomes[REMOVED] + outcomes[CHANGED] + outcomes[DENIED];
    }

    private void report(EntityPlayerMP player) {
        int done = next + nextReturned;
        if (done == reported || ticks % REPORT_TICKS != 0 && next < cells.length && show == null) return;
        reported = done;
        if (show == null) HotbarMessages.send(
            player,
            new ChatComponentTranslation(ProjectorServer.LANG + "removing", done, cells.length + returned.size()));
        else send(StructureAnimationStatePacket.BUILT, next);
    }

    // GT walks every connected machine block after each removed casing, so that waits until the job ends.
    private void remove(EntityPlayerMP player, long nanos) {
        long deadline = System.nanoTime() + nanos;
        if (paused && (ticks < retryTick || !deliver(player))) return;
        World world = player.worldObj;
        List<BlockSnapshot> changes = notifications;
        var updateManager = GTMod.proxy.getRunnableUpdateManager();
        boolean updates = updateManager.isCurrentThreadEnabled();
        updateManager.setCurrentThreadEnabled(false);
        try {
            ProjectorLight.hold(world, true);
            int limit = MachineConfig.projector.dismantleBatchLimit;
            for (int taken = 0; !keepsShell && (limit <= 0 || taken < limit) && denied < DENIED_LIMIT; taken++) {
                if (System.nanoTime() >= deadline - reserve(changes.size(), nanos)) break;
                if (nextReturned < returned.size()) takeReturned(player, nextReturned++, changes);
                else if (next < cells.length) {
                    if (poolCursor < pools.size() && !cells[next].isFluid() && !drained(world, deadline)) break;
                    Cell cell = cells[next++];
                    takeSafely(player, cell, record, changes);
                    processedCells.set(cell.cell());
                } else if (recalled < machines.size()) recall(world, machines.get(recalled++), changes);
                else break;
                if (changes.size() >= ProjectorBatches.BUFFER_SIZE) ProjectorBatches.publish(this, world, changes);
                if ((heldItems >= DELIVER_ITEMS || held.size() >= DELIVER_KINDS) && !deliver(player)) return;
            }
            deliver(player);
        } finally {
            try {
                ProjectorBatches.publish(this, world, changes);
            } finally {
                ProjectorLight.release();
                updateManager.setCurrentThreadEnabled(updates);
            }
        }
    }

    // The animation and material delivery can leave time for an empty cell to refill.
    private boolean drained(World world, long deadline) {
        while (poolCursor < pools.size()) {
            long position = pools.getLong(poolCursor++);
            int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
                z = CoordinatePacker.unpackZ(position);
            if (!world.blockExists(x, y, z)
                || StructurePlaceLayers.of(world.getBlock(x, y, z)) == StructurePlaceLayers.FLUID) {
                keepShell();
                return false;
            }
            if ((poolCursor & 255) == 0 && System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    private void takeReturned(EntityPlayerMP player, int index, List<BlockSnapshot> changes) {
        long position = returnedRecord.position(index);
        changes.add(returned.get(index));
        ProjectorLedger.Kind expected = gone.remove(position);
        if (undo && !returnedRecord.kind(index)
            .equals(expected)) return;
        Cell cell = ProjectorPreparation
            .cellOf(player.worldObj, index, position, returnedRecord.kind(index), returnedStacks);
        takeSafely(player, cell, returnedRecord, changes);
    }

    // A controller that stays puts its blocks back only once its own check has failed.
    private void recall(World world, MTEMultiBlockBase machine, List<BlockSnapshot> changes) {
        IGregTechTileEntity base = machine.getBaseMetaTileEntity();
        if (base == null || base.isDead() || world.captureBlockSnapshots) return;
        List<BlockSnapshot> placed = new ArrayList<>();
        int first = world.capturedBlockSnapshots.size();
        world.captureBlockSnapshots = true;
        try {
            machine.checkStructure(true, base);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector dismantle {} could not check {}", id, machine, e);
        } finally {
            ProjectorBlocks.finishCapture(world, first, placed);
            sort(world, placed, changes);
        }
    }

    private void sort(World world, List<BlockSnapshot> placed, List<BlockSnapshot> changes) {
        for (BlockSnapshot snapshot : placed) {
            int x = snapshot.x, y = snapshot.y, z = snapshot.z;
            long position = CoordinatePacker.pack(x, y, z);
            ProjectorLedger.Kind kind = ProjectorPreparation.kindAt(world, position);
            ProjectorLedger.Kind taken = removed.get(position);
            if (taken != null) {
                // A controller can restore a second copy of a casing that was already returned to the player.
                if (taken.equals(kind) && snapshot.getReplacedBlock() == Blocks.air
                    && !world.getBlock(x, y, z)
                        .hasTileEntity(kind.meta()))
                    world.setBlock(x, y, z, Blocks.air, 0, 2);
                changes.add(snapshot);
            } else if (kind == null) changes.add(snapshot);
            else {
                returnedRecord.add(position, kind);
                returned.add(snapshot);
            }
        }
    }

    private void takeSafely(EntityPlayerMP player, Cell cell, ProjectorLedger.Build from, List<BlockSnapshot> changes) {
        int i = cell.cell();
        int outcome;
        try {
            outcome = take(player, cell, from, i, changes);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG
                .warn("Projector dismantle {} could not remove {} {} {}", id, cell.x(), cell.y(), cell.z(), e);
            outcome = DENIED;
        }
        outcomes[outcome]++;
        if (outcome != DENIED) return;
        leftover.addFrom(from, i);
        // The rest of the structure keeps a fluid that stays from flowing out.
        if (!cell.isFluid() && (!player.worldObj.blockExists(cell.x(), cell.y(), cell.z())
            || StructurePlaceLayers.of(player.worldObj.getBlock(cell.x(), cell.y(), cell.z()))
                != StructurePlaceLayers.FLUID))
            return;
        keepShell();
    }

    private void keepShell() {
        keepsShell = true;
        outcomes[DENIED] += cells.length - next;
    }

    private int take(EntityPlayerMP player, Cell cell, ProjectorLedger.Build from, int i, List<BlockSnapshot> changes) {
        World world = player.worldObj;
        int x = cell.x(), y = cell.y(), z = cell.z();
        ProjectorLedger.State state = from.state(world, i);
        if (state == ProjectorLedger.State.UNLOADED) return DENIED;
        if (state == ProjectorLedger.State.CHANGED) {
            if (StructurePlaceLayers.of(world.getBlock(x, y, z)) == StructurePlaceLayers.FLUID) return DENIED;
            return changed(from, i);
        }
        List<BlockSnapshot> placed = from.kind(i)
            .machine() < 0 ? changes : new ArrayList<>();
        int result;
        try {
            result = ProjectorBlocks.dismantle(player, x, y, z, cell.stack(), this::keep, placed);
        } finally {
            if (placed != changes) sort(world, placed, changes);
        }
        // Such as the block that draws the animation, which only its machine can remove.
        if (result == ProjectorBuilder.CONTENTS) occupied++;
        if (result == ProjectorBuilder.OCCUPIED) return cell.isFluid() ? DENIED : changed(from, i);
        if (result == ProjectorBuilder.CLEARED) {
            removed.put(from.position(i), from.kind(i));
            denied = 0;
            return REMOVED;
        }
        if (result == ProjectorBuilder.BLOCKED || result == ProjectorBuilder.REFUSED) denied++;
        return DENIED;
    }

    private int changed(ProjectorLedger.Build from, int i) {
        if (!removed.containsKey(from.position(i))) gone.put(from.position(i), from.kind(i));
        return CHANGED;
    }

    private ProjectorLedger.Build remainder() {
        if (next == cells.length) return leftover;
        record.discard(processedCells);
        record.addAll(leftover);
        return record;
    }

    private void keepReturned() {
        World world = DimensionManager.getWorld(dimension);
        var updateManager = GTMod.proxy.getRunnableUpdateManager();
        boolean updates = updateManager.isCurrentThreadEnabled();
        updateManager.setCurrentThreadEnabled(false);
        try {
            while (world != null && nextReturned < returned.size()) {
                int index = nextReturned++;
                BlockSnapshot snapshot = returned.get(index);
                if (returnedRecord.kind(index)
                    .equals(gone.remove(returnedRecord.position(index))) || !undo)
                    leftover.addFrom(returnedRecord, index);
                ProjectorBlocks.publish(world, snapshot);
            }
        } finally {
            updateManager.setCurrentThreadEnabled(updates);
        }
    }

    // Drops of one kind share a stack of any size, so the network is asked once for all of them.
    private void keep(ItemStack drop) {
        heldItems += drop.stackSize;
        ProjectorBlocks.merge(held, drop);
    }

    private boolean deliver(EntityPlayerMP player) {
        if (held.isEmpty()) {
            paused = false;
            return true;
        }
        if (delegated) {
            ProjectorOrders.recovered(this, held);
            held.clear();
            heldItems = 0;
            return true;
        }
        if (networkTick != ticks) {
            networkTick = ticks;
            network = ProjectorNetwork.of(player, projector, SecurityPermissions.INJECT);
        }
        heldItems = 0;
        for (int i = held.size() - 1; i >= 0; i--) {
            ItemStack drop = held.get(i);
            int size = drop.stackSize;
            ItemStack left = network == null ? drop : ProjectorNetwork.inject(network, drop);
            int over = left == null ? 0 : left.stackSize;
            toNetwork += size - over;
            if (over > 0) putAway(player, left);
            if (left == null || left.stackSize <= 0) held.remove(i);
            else {
                held.set(i, left);
                heldItems += left.stackSize;
            }
        }
        boolean stuck = !held.isEmpty();
        if (stuck) {
            retryTick = ticks + RETRY_TICKS;
            if (!paused)
                HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "dismantle_paused"));
        }
        paused = stuck;
        return !stuck;
    }

    private void putAway(EntityPlayerMP player, ItemStack left) {
        while (left.stackSize > 0) {
            ItemStack part = left.splitStack(Math.min(left.stackSize, left.getMaxStackSize()));
            int size = part.stackSize;
            player.inventory.addItemStackToInventory(part);
            toPlayer += size - part.stackSize;
            if (part.stackSize <= 0) continue;
            left.stackSize += part.stackSize;
            return;
        }
    }

    @Override
    protected void finish(EntityPlayerMP player, End end) {
        boolean controllerTaken = unfreeze();
        for (MTEMultiBlockBase machine : machines) machine.setStructureUpdateTime(1);
        boolean completed = end == End.DONE && !keepsShell;
        send(
            completed ? StructureAnimationStatePacket.DONE : StructureAnimationStatePacket.ABORTED,
            completed ? cells.length : 0);
        ProjectorNeighbours.tell(dimension, removed.keySet());
        network = null;
        if (delegated) deliver(player);
        else handBack(player);
        keepReturned();
        // These come back with the controller, which was not taken yet.
        if (undo && end != End.DONE && !controllerTaken) gone.forEach(leftover::add);
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger != null) {
            if (undo) ledger.replace(ledgerSite, source, remainder());
            else if (end == End.DONE && outcomes[DENIED] == 0) ledger.forget(ledgerSite);
            else if (controllerTaken && ledger.last(ledgerSite) == null) ledger.keep(ledgerSite, remainder());
        }
        if (delegated) ProjectorOrders
            .reclaimEnded(this, end == End.LEFT ? "station_wait" : interruption, completed && leftover.size() == 0);
        else if (player != null) tell(player, end);
    }

    private void handBack(EntityPlayerMP player) {
        World world = DimensionManager.getWorld(dimension);
        for (ItemStack stack : held) {
            while (stack.stackSize > 0) {
                ItemStack part = stack.splitStack(Math.min(stack.stackSize, stack.getMaxStackSize()));
                if (player != null) ProjectorBlocks.give(player, part);
                else if (world != null) world.spawnEntityInWorld(
                    new EntityItem(world, cells[0].x() + 0.5, cells[0].y() + 0.5, cells[0].z() + 0.5, part));
            }
        }
        held.clear();
    }

    private void tell(EntityPlayerMP player, End end) {
        if (processed() > 0) {
            IChatComponent line = new ChatComponentTranslation(ProjectorServer.LANG + "removed", outcomes[REMOVED]);
            line = ProjectorServer.counted(line, "removed.network", toNetwork);
            line = ProjectorServer.counted(line, "removed.player", toPlayer);
            line = ProjectorServer.counted(line, "removed.changed", gone.size());
            line = ProjectorServer.counted(line, "removed.denied", outcomes[DENIED]);
            player.addChatMessage(line);
        }
        if (occupied > 0) ProjectorServer.refuse(player, "dismantle_contents", occupied);
        if (keepsShell) ProjectorServer.refuse(player, "dismantle_fluid");
        switch (end) {
            case CANCELLED -> ProjectorServer.refuse(player, "dismantle_cancelled");
            case LEFT -> ProjectorServer.refuse(player, "dismantle_left");
            case DENIED -> ProjectorServer.refuse(player, "dismantle_denied");
            case ERROR -> ProjectorServer.refuse(player, "error");
            default -> {}
        }
    }
}
