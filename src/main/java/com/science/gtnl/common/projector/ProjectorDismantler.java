package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.compat.ae2.TerminalNetwork;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.common.projector.ProjectorBroadcast.Kinds;
import com.science.gtnl.common.projector.ProjectorBroadcast.Show;
import com.science.gtnl.common.projector.ProjectorBuilder.Cell;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.common.structureanimation.StructureRevealGroups;
import com.science.gtnl.config.MachineConfig;

import appeng.api.config.SecurityPermissions;
import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.threads.RunnableMachineUpdate;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

// Takes down a projected structure, or undoes the last build, re-checking every block right before it goes. A white
// shell covers the blocks while they go, and what they drop goes back to the player's ME network.
public class ProjectorDismantler {

    public static final int READY_TIMEOUT = 200, PIECE_GAP_TICKS = 8, HEARTBEAT_TICKS = 20, MAX_NEIGHBOUR_UPDATES = 64,
        MAX_JOINED_BLOCKS = 65_536;
    public static final int REMOVED = 0, CHANGED = 1, DENIED = 2, OUTCOMES = 3;
    private static final int MAX_DROP_STACKS = 8;
    private static final Map<UUID, Job> JOBS = new HashMap<>();

    public static class Job {

        public final int id, dimension;
        public final UUID owner;
        public final ProjectorLedger.Site site;
        public final boolean all;
        public final List<Cell> cells;
        public final ProjectorLedger.Build record, leftover = new ProjectorLedger.Build();
        public final List<ItemStack> held = new ArrayList<>();
        public final List<MTEMultiBlockBase> machines = new ArrayList<>();
        public final LongOpenHashSet removed = new LongOpenHashSet();
        public boolean pauseTold, ready;
        public final int[] outcomes = new int[OUTCOMES];
        public final List<UUID> viewers = new ArrayList<>();
        public int next, ticks, piece, gap, reported = -1, toNetwork, toPlayer;
        public int[] pieceEnds = new int[0];
        public Start header;
        public byte[] extra;

        public Job(int id, int dimension, UUID owner, ProjectorLedger.Site site, boolean all, List<Cell> cells,
            ProjectorLedger.Build record) {
            this.id = id;
            this.dimension = dimension;
            this.owner = owner;
            this.site = site;
            this.all = all;
            this.cells = cells;
            this.record = record;
        }

        public int processed() {
            return outcomes[REMOVED] + outcomes[CHANGED] + outcomes[DENIED];
        }

        // Under the white shell the pieces go one at a time: once a piece is gone the next waits a moment, for the
        // client to turn it white, and then goes as fast as the tick budget allows.
        public int allowed() {
            if (header == null || pieceEnds.length == 0) return cells.size();
            if (next >= pieceEnds[piece] && piece < pieceEnds.length - 1 && ++gap >= PIECE_GAP_TICKS) {
                gap = 0;
                piece++;
            }
            return pieceEnds[piece];
        }
    }

    private ProjectorDismantler() {}

    public static boolean busy(UUID id) {
        return JOBS.containsKey(id);
    }

    public static int running() {
        return JOBS.size();
    }

    // The server saves the world after it reports stopping, so what the jobs hold still reaches a player or the ground.
    public static void clear() {
        for (Job job : JOBS.values()) abortSafely(job, ProjectorServer.playerOf(job.owner));
        JOBS.clear();
    }

    // Undo takes back only the last build: the blocks it placed that are still as it left them.
    public static void undo(EntityPlayerMP player, int location) {
        if (!MachineConfig.projector.buildEnabled) {
            ProjectorServer.refuse(player, "disabled");
            return;
        }
        ItemStack projector = ProjectorServer.projectorAt(player, location);
        if (projector == null || !player.isEntityAlive()) return;
        UUID id = player.getUniqueID();
        if (ProjectorServer.busy(id)) {
            ProjectorServer.refuse(player, "busy");
            return;
        }
        if (!ProjectorServer.BUILDS.take(player)) return;
        ProjectorPlan plan = ProjectorPlan.read(projector);
        if (!plan.hasMachine() || !plan.isPlaced() || plan.dimension != player.dimension) {
            ProjectorServer.refuse(player, "not_placed");
            return;
        }
        ProjectorLedger ledger = ProjectorLedger.get();
        ProjectorLedger.Site site = ProjectorLedger.Site.of(id, plan);
        List<ProjectorLedger.Build> builds = ledger == null ? new ArrayList<>() : ledger.builds(site);
        if (builds.isEmpty()) {
            ProjectorServer.refuse(player, "dismantle_nothing");
            return;
        }
        ProjectorLedger.Build record = new ProjectorLedger.Build(), leftover = new ProjectorLedger.Build();
        List<Cell> cells = collect(player, builds.subList(builds.size() - 1, builds.size()), record, leftover);
        if (cells.isEmpty()) {
            ledger.replaceLast(site, leftover);
            ProjectorServer.refuse(player, leftover.size() > 0 ? "dismantle_far" : "dismantle_changed");
            return;
        }
        start(player, plan, site, false, topDown(cells, record, plan.buildStyle), leftover);
    }

    // A copy whose controller stands formed comes down by the machine's own structure check, which knows its real size
    // and tiers; any other copy comes down by the blocks the projection accepts. Either way it takes blocks whoever
    // placed them.
    public static void fromSite(EntityPlayerMP player, ProjectorBuilder.Preparation preparation) {
        ProjectorSite site = preparation.site;
        World world = player.worldObj;
        List<Cell> cells = new ArrayList<>(preparation.candidates.size());
        ProjectorLedger.Build record = new ProjectorLedger.Build();
        // Each copy already supplies unique positions. Only overlapping copies need a second set.
        LongOpenHashSet seen = site.copies() > 1 ? new LongOpenHashSet(preparation.candidates.size()) : null;
        ProjectorLedger.Site ledgerSite = ProjectorLedger.Site.of(player.getUniqueID(), preparation.plan);
        LongOpenHashSet[] checked = new LongOpenHashSet[site.copies()];
        for (int copy = 0; copy < checked.length; copy++) {
            LongOpenHashSet own = formedBlocks(world, site, copy, preparation.plan.machine);
            if (own == null) continue;
            checked[copy] = own;
            for (long position : own) {
                if (cells.size() >= ProjectorBuilder.MAX_CELLS) break;
                if (seen == null || seen.add(position)) addCell(
                    world,
                    CoordinatePacker.unpackX(position),
                    CoordinatePacker.unpackY(position),
                    CoordinatePacker.unpackZ(position),
                    cells,
                    record);
            }
        }
        LongOpenHashSet extra = new LongOpenHashSet();
        for (int n = 0; n < preparation.candidates.size(); n++) {
            int index = preparation.candidates.getInt(n);
            LongOpenHashSet own = checked[index / site.perCopy];
            int x = site.worldX[index], y = site.worldY[index], z = site.worldZ[index];
            long position = CoordinatePacker.pack(x, y, z);
            if (seen != null && !seen.add(position)) continue;
            if (own != null) {
                if (!own.contains(position)) extra.add(position);
                continue;
            }
            if (cells.size() >= ProjectorBuilder.MAX_CELLS) break;
            addCell(world, x, y, z, cells, record);
        }
        if (!extra.isEmpty()) includeRecordedPieces(world, ledgerSite, extra, cells, record);
        if (cells.isEmpty()) {
            ProjectorServer.refuse(player, "dismantle_none");
            return;
        }
        start(
            player,
            preparation.plan,
            ledgerSite,
            true,
            topDown(cells, record, preparation.plan.buildStyle),
            new ProjectorLedger.Build());
    }

    // A formed controller may skip locked upgrades. Only include those positions if the plan accepts them
    // and the owner's build record still matches the world.
    private static void includeRecordedPieces(World world, ProjectorLedger.Site ledgerSite, LongOpenHashSet extra,
        List<Cell> cells, ProjectorLedger.Build record) {
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger == null) return;
        List<ProjectorLedger.Build> builds = ledger.builds(ledgerSite);
        for (int b = builds.size() - 1; b >= 0 && !extra.isEmpty(); b--) {
            ProjectorLedger.Build build = builds.get(b);
            for (int i = 0; i < build.size(); i++) {
                if (cells.size() >= ProjectorBuilder.MAX_CELLS) return;
                int x = build.x.getInt(i), y = build.y.getInt(i), z = build.z.getInt(i);
                if (extra.remove(CoordinatePacker.pack(x, y, z)) && unchanged(world, build, i))
                    addCell(world, x, y, z, cells, record);
            }
        }
    }

    // The blocks of the copy's machine, or null when the projected machine does not stand formed at its controller.
    private static LongOpenHashSet formedBlocks(World world, ProjectorSite site, int copy, int machine) {
        int x = site.originX + site.offsets[copy * 3], y = site.originY + site.offsets[copy * 3 + 1],
            z = site.originZ + site.offsets[copy * 3 + 2];
        if (!world.blockExists(x, y, z) || !(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)
            || tile.getMetaTileID() != machine) return null;
        ProjectorCapture.Result capture = ProjectorCapture.of(world, x, y, z);
        return capture.formed() ? capture.blocks() : null;
    }

    private static void addCell(World world, int x, int y, int z, List<Cell> cells, ProjectorLedger.Build record) {
        Block block = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        Item item = Item.getItemFromBlock(block);
        if (item == null || block.isAir(world, x, y, z)) return;
        int damage = ProjectorStructure.damageOf(world, block, meta, x, y, z);
        TileEntity tile = block.hasTileEntity(meta) ? world.getTileEntity(x, y, z) : null;
        int machine = tile instanceof IGregTechTileEntity gt ? gt.getMetaTileID() : -1;
        byte front = tile instanceof IGregTechTileEntity gt ? (byte) gt.getFrontFacing()
            .ordinal() : -1;
        cells.add(new Cell(cells.size(), x, y, z, new ItemStack(item, 1, damage), front));
        record.add(x, y, z, Item.getIdFromItem(item), damage, Block.getIdFromBlock(block), meta, machine);
    }

    private static void start(EntityPlayerMP player, ProjectorPlan plan, ProjectorLedger.Site site, boolean all,
        Order order, ProjectorLedger.Build leftover) {
        Job job = new Job(
            ProjectorBuilder.nextJobId(),
            player.dimension,
            player.getUniqueID(),
            site,
            all,
            order.cells(),
            order.record());
        job.pieceEnds = order.pieceEnds();
        job.leftover.addAll(leftover);
        hold(job, player.worldObj);
        JOBS.put(player.getUniqueID(), job);
        announce(player, job, plan);
        HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "dismantling"));
    }

    // A machine being taken down stops at once and checks its structure again only once the job is over, so it neither
    // runs on half its blocks nor forms again while the job waits. GT does not save the check's countdown, so a restart
    // in between checks it as usual.
    private static void hold(Job job, World world) {
        for (int i = 0; i < job.cells.size(); i++) {
            if (job.record.machine.getInt(i) < 0) continue;
            Cell cell = job.cells.get(i);
            if (!(world.getTileEntity(cell.x(), cell.y(), cell.z()) instanceof IGregTechTileEntity tile)
                || !(tile.getMetaTileEntity() instanceof MTEMultiBlockBase machine)) continue;
            machine.mMachine = false;
            machine.setStructureUpdateTime(Integer.MAX_VALUE);
            job.machines.add(machine);
        }
    }

    private static void release(Job job) {
        for (MTEMultiBlockBase machine : job.machines) machine.setStructureUpdateTime(1);
        job.machines.clear();
    }

    // Newest builds first, each position once, and only blocks still exactly as the build left them. Blocks out of
    // reach or in unloaded chunks stay in the record for a later undo; changed ones leave it.
    private static List<Cell> collect(EntityPlayerMP player, List<ProjectorLedger.Build> builds,
        ProjectorLedger.Build kept, ProjectorLedger.Build leftover) {
        World world = player.worldObj;
        int range = MachineConfig.projector.buildRange;
        LongOpenHashSet seen = new LongOpenHashSet();
        List<Cell> cells = new ArrayList<>();
        for (int b = builds.size() - 1; b >= 0; b--) {
            ProjectorLedger.Build build = builds.get(b);
            for (int i = 0; i < build.size(); i++) {
                int x = build.x.getInt(i), y = build.y.getInt(i), z = build.z.getInt(i);
                if (!seen.add(CoordinatePacker.pack(x, y, z))) continue;
                Item item = Item.getItemById(build.item.getInt(i));
                boolean reachable = world.blockExists(x, y, z)
                    && (range <= 0 || ProjectorServer.distanceSq(player, x, y, z, x, y, z) <= (double) range * range);
                if (!reachable || item == null || cells.size() >= ProjectorBuilder.MAX_CELLS) {
                    leftover.addFrom(build, i);
                    continue;
                }
                if (!unchanged(world, build, i)) continue;
                byte front = world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                    ? (byte) tile.getFrontFacing()
                        .ordinal()
                    : -1;
                cells.add(new Cell(cells.size(), x, y, z, new ItemStack(item, 1, build.damage.getInt(i)), front));
                kept.addFrom(build, i);
            }
        }
        return cells;
    }

    public record Order(List<Cell> cells, ProjectorLedger.Build record, int[] pieceEnds) {}

    // The reverse of the reveal build's order: fluids, then falling blocks, then the rest, each from the top piece down
    // and each piece from its top, so the client can fade a piece once the reported count passes its last cell; empty
    // pieces get no turn on either side. The pieces are found from the cells in y, z, x order, as on the client. The
    // record follows the same order, as the job checks cell i against record entry i.
    private static Order topDown(List<Cell> cells, ProjectorLedger.Build record, StructureAnimationStyle style) {
        List<Cell> sorted = new ArrayList<>(cells.size());
        ProjectorLedger.Build sortedRecord = new ProjectorLedger.Build();
        if (cells.isEmpty()) return new Order(sorted, sortedRecord, new int[0]);
        if (style == StructureAnimationStyle.NONE) {
            // World height and layer have a fixed range. No reveal pieces need a coordinate sort.
            int[] next = new int[StructurePlaceLayers.LAYERS * 256 + 1];
            int[] keys = new int[cells.size()];
            for (int i = 0; i < keys.length; i++) {
                Cell cell = cells.get(i);
                int layer = StructurePlaceLayers.of(
                    cell.stack()
                        .getItem());
                keys[i] = layer * 256 + cell.y();
                next[keys[i] + 1]++;
            }
            for (int i = 1; i < next.length; i++) next[i] += next[i - 1];
            int[] order = new int[keys.length];
            for (int i = 0; i < keys.length; i++) order[next[keys[i]]++] = i;
            for (int k = order.length - 1; k >= 0; k--) {
                sorted.add(cells.get(order[k]));
                sortedRecord.addFrom(record, order[k]);
            }
            return new Order(sorted, sortedRecord, new int[0]);
        }
        int[] layout = StructurePlaceLayers.identity(cells.size());
        IntArrays.quickSort(layout, (left, right) -> {
            Cell a = cells.get(left), b = cells.get(right);
            int byY = Integer.compare(a.y(), b.y());
            if (byY != 0) return byY;
            int byZ = Integer.compare(a.z(), b.z());
            return byZ != 0 ? byZ : Integer.compare(a.x(), b.x());
        });
        byte[] layers = new byte[layout.length];
        for (int i = 0; i < layers.length; i++) layers[i] = StructurePlaceLayers.of(
            cells.get(layout[i])
                .stack()
                .getItem());
        List<Cell> laidOut = new ArrayList<>(cells.size());
        for (int index : layout) laidOut.add(cells.get(index));
        int[][] coordinates = ProjectorBroadcast.coordinates(laidOut);
        Box box = Box.of(coordinates[0], coordinates[1], coordinates[2]);
        int groups = StructureRevealGroups.dismantleGroups(box.sizeY());
        byte[] groupOf = StructureRevealGroups.assign(
            new StructureAnimationStyle.Site(
                0,
                box.minX(),
                box.minY(),
                box.minZ(),
                box.sizeX(),
                box.sizeY(),
                box.sizeZ(),
                coordinates[0],
                coordinates[1],
                coordinates[2],
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0),
            groups);
        int[] order = StructurePlaceLayers.byLayer(StructureRevealGroups.order(groupOf, groups), layers);
        int[] first = new int[groups];
        Arrays.fill(first, -1);
        for (int k = 0; k < order.length; k++) if (first[groupOf[order[k]]] < 0) first[groupOf[order[k]]] = k;
        IntArrayList pieceEnds = new IntArrayList(groups);
        for (int g = groups - 1, end = 0; g >= 0; g--) {
            if (first[g] < 0) continue;
            end = Math.max(end, order.length - first[g]);
            pieceEnds.add(end);
        }
        for (int k = order.length - 1; k >= 0; k--) {
            int index = layout[order[k]];
            Cell cell = cells.get(index);
            sorted.add(new Cell(sorted.size(), cell.x(), cell.y(), cell.z(), cell.stack(), cell.front()));
            sortedRecord.addFrom(record, index);
        }
        return new Order(sorted, sortedRecord, pieceEnds.toIntArray());
    }

    private static boolean unchanged(World world, ProjectorLedger.Build build, int i) {
        int x = build.x.getInt(i), y = build.y.getInt(i), z = build.z.getInt(i);
        if (!world.blockExists(x, y, z)) return false;
        Block block = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        if (Block.getIdFromBlock(block) != build.block.getInt(i) || meta != build.meta.getInt(i)) return false;
        if (!block.hasTileEntity(meta)) return build.machine.getInt(i) < 0;
        int machine = world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile ? tile.getMetaTileID() : -1;
        return machine == build.machine.getInt(i);
    }

    // Every style comes down under the white shell; a structure too big for the start packet, or a plan without an
    // animation, comes down without one.
    private static void announce(EntityPlayerMP player, Job job, ProjectorPlan plan) {
        if (plan.buildStyle == StructureAnimationStyle.NONE) return;
        StructureAnimationStyle style = StructureAnimationStyle.REVEAL;
        int[][] coordinates = ProjectorBroadcast.coordinates(job.cells);
        Box box = Box.of(coordinates[0], coordinates[1], coordinates[2]);
        Kinds kinds = box.fits() ? ProjectorBroadcast.kindsOf(job.cells, box) : null;
        if (kinds == null) return;
        Show show = ProjectorBroadcast.prepare(
            job.id,
            player,
            job.cells,
            coordinates,
            box,
            kinds,
            plan.x,
            plan.y,
            plan.z,
            plan.facing.getIndex(),
            style,
            true);
        job.header = show.header;
        job.extra = show.extra;
        job.viewers.addAll(show.viewers);
        job.ready = !job.viewers.contains(player.getUniqueID());
        ProjectorBroadcast.begin(show, player);
    }

    public static void tick(Budget budget) {
        if (JOBS.isEmpty()) return;
        Iterator<Map.Entry<UUID, Job>> iterator = JOBS.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Job job = iterator.next()
                .getValue();
            EntityPlayerMP owner = ProjectorServer.playerOf(job.owner);
            if (!ProjectorServer.present(owner, job.dimension)) {
                iterator.remove();
                abortSafely(job, owner);
                continue;
            }
            long share = budget.share(), began = System.nanoTime();
            try {
                job.ticks++;
                if (job.ticks % HEARTBEAT_TICKS == 0)
                    send(job, new StructureAnimationStatePacket(job.id, StructureAnimationStatePacket.PROGRESS, 0));
                // The blocks stay until the owner's client has covered them with the white shell, or gives no word.
                if (job.header != null && !job.ready && job.ticks < READY_TIMEOUT) continue;
                removeSome(owner, job, share);
                report(job);
                if (job.next < job.cells.size() || !job.held.isEmpty()) continue;
                finish(job, owner);
                iterator.remove();
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("Projector dismantle {} stopped", job.id, e);
                iterator.remove();
                abortSafely(job, owner);
                ProjectorServer.refuse(owner, "error");
            } finally {
                budget.spend(System.nanoTime() - began);
            }
        }
    }

    public static void ready(EntityPlayerMP player, int id) {
        Job job = JOBS.get(player.getUniqueID());
        if (job != null && job.id == id) job.ready = true;
    }

    public static boolean cancel(EntityPlayerMP player) {
        Job job = JOBS.remove(player.getUniqueID());
        if (job == null) return false;
        abortSafely(job, player);
        return true;
    }

    // The job has already left the table, so nothing thrown while giving back its items may reach the tick loop.
    private static void abortSafely(Job job, EntityPlayerMP owner) {
        try {
            abort(job, owner);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector dismantle {} could not hand back its items", job.id, e);
        }
    }

    // Whatever the job still holds goes to the player, or onto the site when the player is gone.
    private static void abort(Job job, EntityPlayerMP owner) {
        release(job);
        send(job, new StructureAnimationStatePacket(job.id, StructureAnimationStatePacket.ABORTED, 0));
        World world = DimensionManager.getWorld(job.dimension);
        Cell first = job.cells.get(0);
        for (ItemStack stack : job.held) {
            if (owner != null) ProjectorBlocks.give(owner, stack);
            else if (world != null) world
                .spawnEntityInWorld(new EntityItem(world, first.x() + 0.5, first.y() + 0.5, first.z() + 0.5, stack));
        }
        job.held.clear();
        updateNeighbours(job, world);
    }

    // GT walks every connected machine block after each removed casing; that waits until the job ends, when the
    // machines next to what came down get one update each.
    private static void removeSome(EntityPlayerMP owner, Job job, long budget) {
        long deadline = System.nanoTime() + budget;
        World world = owner.worldObj;
        if (!deliver(owner, job)) {
            if (!job.pauseTold)
                HotbarMessages.send(owner, new ChatComponentTranslation(ProjectorServer.LANG + "dismantle_paused"));
            job.pauseTold = true;
            return;
        }
        job.pauseTold = false;
        boolean updates = RunnableMachineUpdate.isCurrentThreadEnabled();
        RunnableMachineUpdate.setCurrentThreadEnabled(false);
        List<BlockSnapshot> changes = new ArrayList<>();
        try {
            int allowed = Math.min(job.allowed(), job.next + 8192);
            long writeDeadline = deadline - budget / 3;
            while (job.next < allowed && System.nanoTime() < writeDeadline) {
                int i = job.next++;
                Cell cell = job.cells.get(i);
                if (!unchanged(world, job.record, i)) {
                    job.outcomes[CHANGED]++;
                    if (ProjectorBuilder.isFluid(cell)) {
                        keepShell(job);
                        break;
                    }
                    continue;
                }
                int result = ProjectorBlocks.breakAsPlayer(
                    owner,
                    cell.x(),
                    cell.y(),
                    cell.z(),
                    false,
                    cell.stack(),
                    drop -> collectDrop(job.held, drop),
                    changes);
                if (result == ProjectorBuilder.CLEARED) {
                    job.outcomes[REMOVED]++;
                    job.removed.add(CoordinatePacker.pack(cell.x(), cell.y(), cell.z()));
                } else {
                    job.outcomes[DENIED]++;
                    job.leftover.addFrom(job.record, i);
                    if (ProjectorBuilder.isFluid(cell)) {
                        keepShell(job);
                        break;
                    }
                }
                if (job.held.size() >= MAX_DROP_STACKS && !deliver(owner, job)) return;
            }
            deliver(owner, job);
        } finally {
            try {
                for (BlockSnapshot snapshot : changes) ProjectorBlocks.publish(world, snapshot);
            } finally {
                RunnableMachineUpdate.setCurrentThreadEnabled(updates);
            }
        }
    }

    // A failed drain must never open the tank around the remaining sources.
    private static void keepShell(Job job) {
        job.outcomes[DENIED] += job.cells.size() - job.next;
        while (job.next < job.cells.size()) job.leftover.addFrom(job.record, job.next++);
    }

    private static void collectDrop(List<ItemStack> drops, ItemStack drop) {
        if (drop.isStackable()) {
            for (ItemStack stack : drops) {
                if (!stack.isItemEqual(drop) || !ItemStack.areItemStackTagsEqual(stack, drop)) continue;
                int moved = Math.min(drop.stackSize, stack.getMaxStackSize() - stack.stackSize);
                if (moved <= 0) continue;
                stack.stackSize += moved;
                drop.stackSize -= moved;
                if (drop.stackSize == 0) return;
            }
        }
        drops.add(drop);
    }

    // Resolve the terminal at delivery time. The player may have moved or changed equipment during the animation.
    private static boolean deliver(EntityPlayerMP owner, Job job) {
        if (job.held.isEmpty()) return true;
        TerminalNetwork network = TerminalNetwork.link(owner, SecurityPermissions.INJECT);
        for (int i = job.held.size() - 1; i >= 0; i--) {
            ItemStack drop = job.held.get(i);
            int size = drop.stackSize;
            ItemStack left = TerminalNetwork.inject(network, drop);
            if (left == null || left.stackSize < size) job.toNetwork++;
            if (left != null) {
                job.held.set(i, left);
                int before = left.stackSize;
                owner.inventory.addItemStackToInventory(left);
                if (left.stackSize < before) job.toPlayer++;
                if (left.stackSize > 0) continue;
            }
            job.held.remove(i);
        }
        return job.held.isEmpty();
    }

    // A machine next door hears of the loss through the casing or hatch it shared a face with; the update spreads from
    // there along its own blocks, so each joined group of machine blocks gets one update however many faces it shared.
    private static void updateNeighbours(Job job, World world) {
        if (world == null || job.removed.isEmpty()) return;
        LongOpenHashSet seen = new LongOpenHashSet();
        int sent = 0;
        LongIterator iterator = job.removed.iterator();
        while (iterator.hasNext() && sent < MAX_NEIGHBOUR_UPDATES) {
            long position = iterator.nextLong();
            int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
                z = CoordinatePacker.unpackZ(position);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                int nx = x + side.offsetX, ny = y + side.offsetY, nz = z + side.offsetZ;
                long neighbour = CoordinatePacker.pack(nx, ny, nz);
                if (job.removed.contains(neighbour) || seen.contains(neighbour) || !machineAt(world, nx, ny, nz))
                    continue;
                markJoined(world, neighbour, seen, job.removed);
                GregTechAPI.causeMachineUpdate(world, nx, ny, nz);
                sent++;
            }
        }
        job.removed.clear();
    }

    private static boolean machineAt(World world, int x, int y, int z) {
        return world.blockExists(x, y, z) && (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity
            || GregTechAPI.isMachineBlock(world.getBlock(x, y, z), world.getBlockMetadata(x, y, z)));
    }

    private static void markJoined(World world, long from, LongOpenHashSet seen, LongOpenHashSet removed) {
        LongArrayList open = new LongArrayList();
        open.add(from);
        seen.add(from);
        for (int visited = 0; !open.isEmpty() && visited < MAX_JOINED_BLOCKS; visited++) {
            long position = open.removeLong(open.size() - 1);
            int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
                z = CoordinatePacker.unpackZ(position);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                int nx = x + side.offsetX, ny = y + side.offsetY, nz = z + side.offsetZ;
                long next = CoordinatePacker.pack(nx, ny, nz);
                if (removed.contains(next) || seen.contains(next) || !machineAt(world, nx, ny, nz)) continue;
                seen.add(next);
                open.add(next);
            }
        }
    }

    private static void report(Job job) {
        int done = job.processed();
        if (job.header == null || done == job.reported) return;
        job.reported = done;
        send(job, new StructureAnimationStatePacket(job.id, StructureAnimationStatePacket.BUILT, done));
    }

    private static void finish(Job job, EntityPlayerMP owner) {
        release(job);
        send(job, new StructureAnimationStatePacket(job.id, StructureAnimationStatePacket.DONE, job.cells.size()));
        updateNeighbours(job, owner.worldObj);
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger != null) {
            if (!job.all) ledger.replaceLast(job.site, job.leftover);
            else if (job.outcomes[DENIED] == 0) ledger.forget(job.site);
        }
        if (owner.capabilities.isCreativeMode && job.toNetwork + job.toPlayer == 0) owner.addChatMessage(
            new ChatComponentTranslation(
                ProjectorServer.LANG + "dismantled_creative",
                job.outcomes[REMOVED],
                job.outcomes[CHANGED],
                job.outcomes[DENIED]));
        else owner.addChatMessage(
            new ChatComponentTranslation(
                ProjectorServer.LANG + "dismantled",
                job.outcomes[REMOVED],
                job.outcomes[CHANGED],
                job.outcomes[DENIED],
                job.toNetwork,
                job.toPlayer));
    }

    private static void send(Job job, StructureAnimationStatePacket packet) {
        if (job.header != null) ProjectorBroadcast.send(job.viewers, packet);
    }
}
