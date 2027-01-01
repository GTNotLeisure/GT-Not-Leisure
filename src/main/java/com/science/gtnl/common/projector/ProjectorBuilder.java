package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorTaskPacket;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorBuilder extends ProjectorSession {

    public static final int MAX_CELLS = ProjectorSimulation.MAX_BLOCKS, MAX_SIDE = 1024, MAX_VOLUME = 128 * 1024 * 1024,
        RELEASE_TICKS = 4, LEFT_CHUNKS_PER_TICK = 2, BUILT_TICKS = 5, LEDGER_TICKS = 200, DENIED_LIMIT = 256;
    public static final int PLACED = 0, EXISTING = 1, SHORT = 2, BLOCKED = 3, REFUSED = 4, FAILED = 5, OCCUPIED = 6,
        UNLOADED = 7, OBSTRUCTED = 8, OUTCOMES = 9;
    public static final int CLEARED = -1, CONTENTS = -2;
    private static final List<Curtain> CURTAINS = new ArrayList<>();
    private static final List<Curtain> LEFT_OPEN = new ArrayList<>();

    public final ProjectorSite site;
    public final Cell[] cells;
    public final int fluidStart;
    public final int[] clears, turns, outcomes = new int[OUTCOMES];
    public final IntArrayList skipped = new IntArrayList(), retry = new IntArrayList(),
        controllers = new IntArrayList();
    public final LongOpenHashSet changed = new LongOpenHashSet();
    public int next, retried, controllersPlaced, turnsDone, turnsDenied, clearsDone, cleared, settled, denied;
    public final ProjectorLedger.Build record;
    private final ProjectorLedger.Site ledgerSite;
    private final ProjectorPlacer placer;
    private final Curtain curtain;
    private final boolean coversAll, ordered;
    private final int lacking;
    private String deniedReason;
    private int reportedBuilt = -1, reportedSent = -1, recorded;

    private static class Curtain {

        private final int dimension;
        private final Box box;
        private final LongOpenHashSet targets, held = new LongOpenHashSet();
        private List<LongArrayList> chunks;
        private int opened;

        private Curtain(int dimension, Box box, LongOpenHashSet targets) {
            this.dimension = dimension;
            this.box = box;
            this.targets = targets;
        }

        private boolean holds(WorldServer world, int x, int y, int z) {
            if (dimension != world.provider.dimensionId || !box.contains(x, y, z)) return false;
            long position = CoordinatePacker.pack(x, y, z);
            if (!targets.contains(position)) return false;
            held.add(position);
            return true;
        }

        private boolean isOpen() {
            return chunks != null && opened >= chunks.size();
        }

        private void close() {
            CURTAINS.remove(this);
            if (chunks != null) return;
            Long2ObjectLinkedOpenHashMap<LongArrayList> byChunk = new Long2ObjectLinkedOpenHashMap<>();
            LongIterator positions = held.iterator();
            while (positions.hasNext()) {
                long position = positions.nextLong();
                byChunk.computeIfAbsent(
                    ChunkCoordIntPair
                        .chunkXZ2Int(CoordinatePacker.unpackX(position) >> 4, CoordinatePacker.unpackZ(position) >> 4),
                    key -> new LongArrayList())
                    .add(position);
            }
            chunks = new ArrayList<>(byChunk.values());
        }

        // Marking every block would compare each one with all those marked before it in its chunk.
        private void show(WorldServer world, LongArrayList chunk) {
            int sections = 0;
            for (int i = 0; i < chunk.size(); i++) sections |= 1 << (CoordinatePacker.unpackY(chunk.getLong(i)) >> 4);
            long first = chunk.getLong(0);
            ProjectorLight.sendWithLight(
                world,
                CoordinatePacker.unpackX(first) >> 4,
                CoordinatePacker.unpackZ(first) >> 4,
                sections);
            for (int i = 0; i < chunk.size(); i++) {
                long position = chunk.getLong(i);
                int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
                    z = CoordinatePacker.unpackZ(position);
                if (world.getTileEntity(x, y, z) != null) world.markBlockForUpdate(x, y, z);
            }
        }

        private void open(int count) {
            WorldServer world = DimensionManager.getWorld(dimension);
            for (int end = Math.min(chunks.size(), opened + count); opened < end; opened++) {
                if (world == null) continue;
                show(world, chunks.get(opened));
            }
        }
    }

    public ProjectorBuilder(EntityPlayerMP player, ProjectorPreparation preparation, ProjectorArrangement arrangement) {
        super(player, preparation.projector, arrangement == null ? null : arrangement.box, showOf(arrangement));
        site = preparation.site;
        coversAll = preparation.coversAll();
        ordered = preparation.kind == ProjectorPreparation.Kind.ORDERED_BUILD;
        lacking = preparation.lacking();
        outcomes[UNLOADED] = preparation.unloaded();
        cells = arrangement == null ? new Cell[0] : arrangement.cells;
        fluidStart = arrangement == null ? 0 : arrangement.fluidStart;
        clears = preparation.clears.toIntArray();
        turns = preparation.turns.toIntArray();
        ledgerSite = ProjectorLedger.Site.of(owner, preparation.plan);
        long task = player instanceof StationOperator ? ProjectorServer.taskId(projector) : 0;
        record = cells.length == 0 ? new ProjectorLedger.Build()
            : ProjectorLedger.begin(ledgerSite, task, cells.length);
        record.ensureCapacity(record.size() + cells.length);
        changed.ensureCapacity(cells.length + clears.length);
        placer = new ProjectorPlacer(this, arrangement, preparation.kind == ProjectorPreparation.Kind.QUICK_BUILD);
        curtain = show == null ? null : new Curtain(dimension, box, arrangement.positions);
    }

    @Override
    public void begin(EntityPlayerMP player) {
        super.begin(player);
        if (curtain != null) CURTAINS.add(curtain);
    }

    public static void request(EntityPlayerMP player, int location) {
        ProjectorPreparation.request(player, location, ProjectorPreparation.Kind.BUILD);
    }

    public static void request(EntityPlayerMP player, int location, boolean ordered) {
        ProjectorPreparation.request(
            player,
            location,
            ordered ? ProjectorPreparation.Kind.ORDERED_BUILD : ProjectorPreparation.Kind.BUILD);
    }

    public static void requestOrder(EntityPlayerMP player, int location, boolean full) {
        ProjectorPreparation
            .request(player, location, full ? ProjectorPreparation.Kind.FULL_ORDER : ProjectorPreparation.Kind.ORDER);
    }

    public static void requestDismantle(EntityPlayerMP player, int location) {
        ProjectorPreparation.request(player, location, ProjectorPreparation.Kind.DISMANTLE);
    }

    public static boolean canRequest(UUID id) {
        return !ProjectorServer.busy(id) && ProjectorServer.BUILDS.ready(id);
    }

    public static boolean cancel(EntityPlayerMP player) {
        return ProjectorPreparation.cancel(player.getUniqueID()) | ProjectorSession.cancel(player);
    }

    private static ProjectorBroadcast.Show showOf(ProjectorArrangement arrangement) {
        return arrangement == null ? null : arrangement.show;
    }

    // Bound the footprint before requesting tickets, even when only a few of the planned blocks are missing.
    public static boolean fits(ProjectorStructure structure, int[] single, int[] offsets) {
        int[] all = offsets.length == 3 ? single : ProjectorPlan.stackedBounds(single, offsets);
        long sizeX = all[3] - all[0] + 1, sizeY = all[4] - all[1] + 1, sizeZ = all[5] - all[2] + 1;
        long cells = ((long) structure.size + structure.emptyCells.length) * (offsets.length / 3);
        return cells <= ProjectorBatches.limit() && sizeX <= MAX_SIDE
            && sizeY <= 256
            && sizeZ <= MAX_SIDE
            && sizeX * sizeY * sizeZ <= MAX_VOLUME;
    }

    public static boolean holdUpdate(WorldServer world, int x, int y, int z) {
        if (CURTAINS.isEmpty()) return false;
        for (Curtain curtain : CURTAINS) if (curtain.holds(world, x, y, z)) return true;
        return false;
    }

    // A build that ended early still hides placed blocks from the clients, so the rest must be sent here.
    public static void openCurtains() {
        for (int i = LEFT_OPEN.size() - 1; i >= 0; i--) {
            Curtain curtain = LEFT_OPEN.get(i);
            curtain.open(LEFT_CHUNKS_PER_TICK);
            if (curtain.isOpen()) LEFT_OPEN.remove(i);
        }
    }

    public static void clearCurtains() {
        CURTAINS.clear();
        LEFT_OPEN.clear();
    }

    public boolean hiding() {
        return show != null && ticks < show.placingTick;
    }

    public boolean placedAll() {
        return turnsDone >= turns.length && clearsDone >= clears.length
            && next >= cells.length
            && retried >= retry.size()
            && controllersPlaced >= controllers.size();
    }

    void denyStationPlacement() {
        deniedReason = "station_su_denied";
    }

    @Override
    protected End work(EntityPlayerMP player, long nanos) {
        boolean beat = ticks % HEARTBEAT_TICKS == 0, hiding = hiding(), open = !hiding && isOpen();
        if (beat) admitViewers(player);
        if (ticks % LEDGER_TICKS == 0 && record.size() != recorded) {
            recorded = record.size();
            ProjectorLedger.touch();
        }
        // Uses open from before the curtain moves: blocks marked in this tick reach the players in the next one.
        int sent = open ? next : 0;
        if (!hiding && show != null) {
            if (ticks == show.placingTick) send(StructureAnimationStatePacket.PLACING, 0);
            if (!curtain.isOpen()) {
                curtain.close();
                curtain.open((curtain.chunks.size() + RELEASE_TICKS - 1) / RELEASE_TICKS);
            }
        }
        if (!(player instanceof StationOperator)) reportBuilt(player);
        if (!placedAll()) {
            if (ordered && nanos > 0) {
                String error = ProjectorOrders.buildAccess(projector, player);
                if (error != null) {
                    deniedReason = error;
                    return End.DENIED;
                }
            }
            placer.place(player, nanos);
            if (deniedReason != null) return End.DENIED;
            if (denied >= DENIED_LIMIT) {
                deniedReason = "denied";
                return End.DENIED;
            }
            if (!hiding && placedAll()) ProjectorLight.settle(dimension, box);
        } else if (ProjectorLight.settle(dimension, box) && open) return End.DONE;
        if (hiding && (placedAll() || beat && next >= fluidStart)) ProjectorLight.settle(dimension, box);
        if (beat || sent != reportedSent) send(StructureAnimationStatePacket.PROGRESS, sent);
        reportedSent = sent;
        return null;
    }

    private boolean isOpen() {
        return curtain == null || curtain.isOpen();
    }

    @Override
    protected void catchUp(EntityPlayerMP viewer) {
        if (ticks > show.placingTick) ScienceNotLeisure.network
            .sendTo(new StructureAnimationStatePacket(id, StructureAnimationStatePacket.PLACING, 0), viewer);
        if (viewer.getUniqueID()
            .equals(owner)) reportedBuilt = -1;
    }

    private void reportBuilt(EntityPlayerMP player) {
        if (cells.length == 0 || settled == reportedBuilt || ticks % BUILT_TICKS != 0 && !placedAll()) return;
        reportedBuilt = settled;
        if (show == null) HotbarMessages
            .send(player, new ChatComponentTranslation(ProjectorServer.LANG + "progress", settled, cells.length));
        else ScienceNotLeisure.network
            .sendTo(new StructureAnimationStatePacket(id, StructureAnimationStatePacket.BUILT, settled), player);
    }

    @Override
    protected void finish(EntityPlayerMP player, End end) {
        if (curtain != null) {
            curtain.close();
            if (!curtain.isOpen()) LEFT_OPEN.add(curtain);
        }
        if (cells.length > 0) ProjectorLedger.end(ledgerSite, record);
        updateControllers();
        send(
            new StructureAnimationStatePacket(
                id,
                end == End.DONE ? StructureAnimationStatePacket.DONE : StructureAnimationStatePacket.ABORTED,
                next,
                end == End.DONE ? skipped.toIntArray() : new int[0]));
        boolean failed = hasFailures();
        boolean complete = end == End.DONE && coversAll
            && turnsDenied == 0
            && !failed
            && cells.length == outcomes[PLACED] + outcomes[EXISTING];
        if (ordered) ProjectorOrders.buildEnded(this, end, complete, deniedReason);
        if (complete) ProjectorFormation.watch(owner, dimension, site);
        if (player == null || player instanceof StationOperator) return;
        if (complete && outcomes[PLACED] > 0) ScienceNotLeisure.network
            .sendTo(new ProjectorTaskPacket(ProjectorTaskPacket.BUILT, ProjectorServer.taskId(projector)), player);
        IChatComponent summary = result(complete);
        if (settled > 0 || failed) player.addChatMessage(summary);
        if (turnsDenied > 0) ProjectorServer.refuse(player, "turn_denied");
        switch (end) {
            case DONE -> HotbarMessages.send(
                player,
                cells.length == 0 && lacking == 0 && !failed
                    ? new ChatComponentTranslation(ProjectorServer.LANG + "cleared", cleared, 0)
                    : summary);
            case CANCELLED -> ProjectorServer.refuse(player, "cancelled", outcomes[PLACED]);
            case DENIED -> ProjectorServer.refuse(player, deniedReason);
            case ERROR -> ProjectorServer.refuse(player, "error");
            case LEFT -> ProjectorServer.refuse(player, "left");
        }
    }

    private boolean hasFailures() {
        for (int i = SHORT; i < OUTCOMES; i++) if (outcomes[i] > 0) return true;
        return false;
    }

    private IChatComponent result(boolean complete) {
        IChatComponent placed = new ChatComponentTranslation(ProjectorServer.LANG + "placed", outcomes[PLACED]);
        IChatComponent line = ProjectorServer.counted(placed, "placed.short", lacking + outcomes[SHORT]);
        line = ProjectorServer.counted(line, "placed.denied", outcomes[BLOCKED]);
        line = ProjectorServer.counted(line, "placed.protected", outcomes[REFUSED]);
        line = ProjectorServer.counted(line, "placed.failed", outcomes[FAILED]);
        line = ProjectorServer.counted(line, "placed.occupied", outcomes[OCCUPIED]);
        line = ProjectorServer.counted(line, "placed.unloaded", outcomes[UNLOADED]);
        line = ProjectorServer.counted(line, "placed.obstructed", outcomes[OBSTRUCTED]);
        line = ProjectorServer.counted(line, "placed.cleared", cleared);
        line.getChatStyle()
            .setColor(complete ? EnumChatFormatting.GREEN : EnumChatFormatting.YELLOW);
        return line;
    }

    private void updateControllers() {
        World world = DimensionManager.getWorld(dimension);
        if (world == null) return;
        for (int copy = 0; copy < site.copies(); copy++) {
            int x = site.originX + site.offsets[copy * 3], y = site.originY + site.offsets[copy * 3 + 1],
                z = site.originZ + site.offsets[copy * 3 + 2];
            if (!world.blockExists(x, y, z)) continue;
            // One in each tick, as a check of the whole structure cannot be split.
            if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                && tile.getMetaTileID() == site.structure.settings.machine()
                && tile.getMetaTileEntity() instanceof MTEMultiBlockBase machine) {
                machine.setStructureUpdateTime(copy + 1);
                if (machine.mStartUpCheck > 0) machine.mStartUpCheck += copy;
            }
        }
        ProjectorNeighbours.tell(dimension, changed);
    }
}
