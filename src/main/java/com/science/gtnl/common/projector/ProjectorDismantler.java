package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.BlockSnapshot;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import appeng.api.config.SecurityPermissions;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorDismantler extends ProjectorSession {

    public static final int READY_TIMEOUT = 200, PIECE_GAP_TICKS = 8, BATCH_LIMIT = 8192, DELIVER_ITEMS = 1024,
        DELIVER_KINDS = 8, RETRY_TICKS = 10, REPORT_TICKS = 5, DENIED_LIMIT = 256, LIGHT_TICKS = 40;
    public static final int REMOVED = 0, CHANGED = 1, DENIED = 2, OUTCOMES = 3;

    public final Cell[] cells;
    public final int[] outcomes = new int[OUTCOMES];
    public int next;
    private final ProjectorLedger.Site ledgerSite;
    private final boolean undo, cutOff;
    private final ProjectorLedger.Build record, leftover;
    private final int[] pieceEnds;
    private final List<MTEMultiBlockBase> machines = new ArrayList<>();
    private final List<TileEntity> frozen = new ArrayList<>();
    private final List<ItemStack> held = new ArrayList<>();
    private final LongOpenHashSet removed = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<ProjectorLedger.Kind> gone;
    // What the machines put back, such as rings they had turned into an animation; nobody was told of these yet.
    private final List<BlockSnapshot> returned = new ArrayList<>();
    private final ProjectorLedger.Build returnedRecord = new ProjectorLedger.Build();
    private ProjectorNetwork.Link network;
    private int nextReturned, recalled, heldItems, networkTick = -1, retryTick, denied, piece, pause, reported = -1,
        toNetwork, toPlayer;
    private boolean ready, paused, keepsShell;

    public ProjectorDismantler(EntityPlayerMP player, ProjectorPreparation preparation,
        ProjectorArrangement arrangement) {
        super(player, preparation.projector, arrangement.box, arrangement.show);
        cells = arrangement.cells;
        record = arrangement.record;
        pieceEnds = arrangement.pieceEnds;
        leftover = preparation.leftover;
        undo = preparation.kind == ProjectorPreparation.Kind.UNDO;
        cutOff = preparation.cutOff;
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
        HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "dismantling"));
    }

    // The machine must neither run on half its blocks nor form again meanwhile. GT does not save this countdown.
    private void hold(EntityPlayerMP player) {
        World world = player.worldObj;
        for (int i = 0; i < cells.length; i++) {
            if (record.kind(i)
                .machine() >= 0) hold(player, world, cells[i].x(), cells[i].y(), cells[i].z());
        }
        // The controller may be older than the build that is undone.
        if (undo) hold(player, world, ledgerSite.x(), ledgerSite.y(), ledgerSite.z());
    }

    // A ticking controller may fill its water in again while the walls come down.
    private void hold(EntityPlayerMP player, World world, int x, int y, int z) {
        if (!world.blockExists(x, y, z) || !(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity base)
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
        if (ticks % HEARTBEAT_TICKS == 0) {
            admitViewers(player);
            send(StructureAnimationStatePacket.PROGRESS, 0);
        }
        if (show != null && !ready && ticks < READY_TIMEOUT) return null;
        if (nanos > 0) remove(player, nanos);
        if (ticks % LIGHT_TICKS == 0) ProjectorLight.settle(dimension, box);
        report(player);
        if (denied >= DENIED_LIMIT) return End.DENIED;
        return next < cells.length || recalled < machines.size()
            || nextReturned < returned.size()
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

    private int allowed() {
        if (show == null || pieceEnds.length == 0) return cells.length;
        if (next >= pieceEnds[piece] && piece < pieceEnds.length - 1 && ++pause >= PIECE_GAP_TICKS) {
            pause = 0;
            piece++;
        }
        return pieceEnds[piece];
    }

    // GT walks every connected machine block after each removed casing, so that waits until the job ends.
    private void remove(EntityPlayerMP player, long nanos) {
        if (paused && (ticks < retryTick || !deliver(player))) return;
        long deadline = System.nanoTime() + nanos - nanos / 3;
        World world = player.worldObj;
        List<BlockSnapshot> changes = new ArrayList<>();
        boolean updates = ProjectorMachineUpdates.pause();
        ProjectorLight.hold(world, true);
        try {
            int allowed = allowed();
            for (int taken = 0; taken < BATCH_LIMIT && denied < DENIED_LIMIT && System.nanoTime() < deadline; taken++) {
                if (nextReturned < returned.size()) takeReturned(player, returned.get(nextReturned++), changes);
                else if (next < allowed) takeSafely(player, cells[next], record, next++, changes);
                else if (next == cells.length && recalled < machines.size())
                    recall(world, machines.get(recalled++), changes);
                else break;
                if ((heldItems >= DELIVER_ITEMS || held.size() >= DELIVER_KINDS) && !deliver(player)) return;
            }
            deliver(player);
        } finally {
            try {
                for (BlockSnapshot snapshot : changes) ProjectorBlocks.publish(world, snapshot);
            } finally {
                ProjectorLight.release();
                ProjectorMachineUpdates.resume(updates);
            }
        }
    }

    private void takeReturned(EntityPlayerMP player, BlockSnapshot snapshot, List<BlockSnapshot> changes) {
        World world = player.worldObj;
        long position = CoordinatePacker.pack(snapshot.x, snapshot.y, snapshot.z);
        changes.add(snapshot);
        ProjectorLedger.Kind kind = ProjectorPreparation.kindAt(world, position);
        if (kind == null || gone.remove(position) == null && undo) return;
        int i = returnedRecord.size();
        returnedRecord.add(position, kind);
        takeSafely(player, ProjectorPreparation.cellOf(world, i, position, kind), returnedRecord, i, changes);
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
            // A second copy of a block that was taken before.
            if (removed.contains(CoordinatePacker.pack(x, y, z))) world.setBlock(x, y, z, Blocks.air, 0, 2);
            (world.isAirBlock(x, y, z) ? changes : returned).add(snapshot);
        }
    }

    private void takeSafely(EntityPlayerMP player, Cell cell, ProjectorLedger.Build from, int i,
        List<BlockSnapshot> changes) {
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
        if (!cell.isFluid()) return;
        keepsShell = true;
        recalled = machines.size();
        outcomes[DENIED] += cells.length - next;
        keepRest();
    }

    private int take(EntityPlayerMP player, Cell cell, ProjectorLedger.Build from, int i, List<BlockSnapshot> changes) {
        World world = player.worldObj;
        int x = cell.x(), y = cell.y(), z = cell.z();
        ProjectorLedger.State state = from.state(world, i);
        if (state == ProjectorLedger.State.UNLOADED) return DENIED;
        // A fluid that began to flow is still the one the structure held.
        if (state == ProjectorLedger.State.CHANGED
            && !(cell.isFluid() && StructurePlaceLayers.of(world.getBlock(x, y, z)) == StructurePlaceLayers.FLUID))
            return changed(from, i);
        List<BlockSnapshot> placed = from.kind(i)
            .machine() < 0 ? changes : new ArrayList<>();
        int result;
        try {
            result = ProjectorBlocks.breakAsPlayer(player, x, y, z, false, cell.stack(), this::keep, placed);
        } finally {
            if (placed != changes) sort(world, placed, changes);
        }
        // Such as the block that draws the animation, which only its machine can remove.
        if (result == ProjectorBuilder.OCCUPIED) return changed(from, i);
        if (result == ProjectorBuilder.CLEARED) {
            removed.add(CoordinatePacker.pack(x, y, z));
            denied = 0;
            return REMOVED;
        }
        if (result == ProjectorBuilder.BLOCKED || result == ProjectorBuilder.REFUSED) denied++;
        return DENIED;
    }

    private int changed(ProjectorLedger.Build from, int i) {
        if (!removed.contains(from.position(i))) gone.put(from.position(i), from.kind(i));
        return CHANGED;
    }

    private void keepRest() {
        while (next < cells.length) leftover.addFrom(record, next++);
    }

    private void keepReturned() {
        World world = DimensionManager.getWorld(dimension);
        boolean updates = ProjectorMachineUpdates.pause();
        try {
            while (world != null && nextReturned < returned.size()) {
                BlockSnapshot snapshot = returned.get(nextReturned++);
                long position = CoordinatePacker.pack(snapshot.x, snapshot.y, snapshot.z);
                ProjectorLedger.Kind kind = ProjectorPreparation.kindAt(world, position);
                if (kind != null && (gone.remove(position) != null || !undo)) leftover.add(position, kind);
                ProjectorBlocks.publish(world, snapshot);
            }
        } finally {
            ProjectorMachineUpdates.resume(updates);
        }
    }

    // Drops of one kind share a stack of any size, so the network is asked once for all of them.
    private void keep(ItemStack drop) {
        heldItems += drop.stackSize;
        for (ItemStack stack : held) {
            if (!stack.isItemEqual(drop) || !ItemStack.areItemStackTagsEqual(stack, drop)) continue;
            stack.stackSize += drop.stackSize;
            return;
        }
        held.add(drop);
    }

    private boolean deliver(EntityPlayerMP player) {
        if (held.isEmpty()) {
            paused = false;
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
        send(
            end == End.DONE ? StructureAnimationStatePacket.DONE : StructureAnimationStatePacket.ABORTED,
            end == End.DONE ? cells.length : 0);
        ProjectorNeighbours.tell(dimension, removed);
        network = null;
        handBack(player);
        keepRest();
        keepReturned();
        // These come back with the controller, which was not taken yet.
        if (undo && end != End.DONE && !controllerTaken) gone.forEach(leftover::add);
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger != null) {
            if (undo) ledger.replaceLast(ledgerSite, leftover);
            else if (end == End.DONE && outcomes[DENIED] == 0 && !cutOff) ledger.forget(ledgerSite);
            else if (controllerTaken) ledger.keep(ledgerSite, leftover);
        }
        if (player != null) tell(player, end);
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
        if (processed() > 0) player.addChatMessage(
            player.capabilities.isCreativeMode && toNetwork + toPlayer == 0
                ? new ChatComponentTranslation(
                    ProjectorServer.LANG + "dismantled_creative",
                    outcomes[REMOVED],
                    gone.size(),
                    outcomes[DENIED])
                : new ChatComponentTranslation(
                    ProjectorServer.LANG + "dismantled",
                    outcomes[REMOVED],
                    gone.size(),
                    outcomes[DENIED],
                    toNetwork,
                    toPlayer));
        if (keepsShell) ProjectorServer.refuse(player, "dismantle_fluid");
        if (cutOff) ProjectorServer.refuse(player, "dismantle_cut_off", ProjectorBuilder.MAX_CELLS);
        switch (end) {
            case CANCELLED -> ProjectorServer.refuse(player, "dismantle_cancelled");
            case LEFT -> ProjectorServer.refuse(player, "dismantle_left");
            case DENIED -> ProjectorServer.refuse(player, "dismantle_denied");
            case ERROR -> ProjectorServer.refuse(player, "error");
            default -> {}
        }
    }
}
