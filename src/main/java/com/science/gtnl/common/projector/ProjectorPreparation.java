package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.common.projector.ProjectorBroadcast.Viewpoint;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.config.MachineConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorPreparation {

    public enum Kind {

        BUILD,
        ORDERED_BUILD,
        ORDER,
        FULL_ORDER,
        DISMANTLE,
        UNDO;

        public boolean builds() {
            return this == BUILD || this == ORDERED_BUILD;
        }
    }

    public enum Stage {
        WAITING,
        SIMULATING,
        LOADING,
        SCANNING,
        CAPTURING,
        COLLECTING,
        ARRANGING
    }

    public static final int HEARTBEAT_TICKS = 20, STALL_TICKS = 200, SHOWN_SHORTAGES = 8, SCAN_BATCH = 256,
        COLLECT_BATCH = 64;
    private static final Map<UUID, ProjectorPreparation> WAITING = new LinkedHashMap<>();

    public final Kind kind;
    public final UUID owner;
    public final ProjectorPlan plan;
    public final ItemStack projector;
    public final int location, dimension;
    public final Viewpoint viewpoint;
    public ProjectorSite site;
    public final IntArrayList candidates = new IntArrayList(), clears = new IntArrayList(), turns = new IntArrayList();
    public final List<Cell> found = new ArrayList<>();
    public final ProjectorLedger.Build record = new ProjectorLedger.Build(), leftover = new ProjectorLedger.Build();
    private ProjectorLedger.Build undone;
    private final ProjectorChunks chunks = new ProjectorChunks();
    private final Int2IntLinkedOpenHashMap wanted = new Int2IntLinkedOpenHashMap();
    private final Int2ObjectOpenHashMap<ItemStack> kinds = new Int2ObjectOpenHashMap<>();
    private final LongArrayList positions = new LongArrayList();
    private final LongOpenHashSet accepted = new LongOpenHashSet(), hidden = new LongOpenHashSet();
    private LongOpenHashSet[] formed;
    private LongOpenHashSet seen, spares;
    private Stage stage = Stage.WAITING;
    private ProjectorSimulation simulation;
    private CompletableFuture<ProjectorArrangement> arranging;
    private int cursor, checked, sorted, collected, recordedBuild, recordedCell, existing, occupied, unloaded, ticks,
        idle;
    private int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE,
        maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
    private boolean ended;
    public boolean cutOff;
    // Blocks of the undone build that are not where it put them.
    public final Long2ObjectOpenHashMap<ProjectorLedger.Kind> gone = new Long2ObjectOpenHashMap<>();

    private ProjectorPreparation(EntityPlayerMP player, Kind kind, ProjectorPlan plan, ItemStack projector,
        int location) {
        this.kind = kind;
        owner = player.getUniqueID();
        this.plan = plan;
        this.projector = projector;
        this.location = location;
        dimension = player.dimension;
        viewpoint = Viewpoint.of(player);
    }

    public static boolean contains(UUID id) {
        return WAITING.containsKey(id);
    }

    public static int running() {
        return WAITING.isEmpty() ? 0 : 1;
    }

    public static boolean cancel(UUID id) {
        return WAITING.remove(id) != null;
    }

    public static void clear() {
        WAITING.clear();
    }

    public static void request(EntityPlayerMP player, int location, Kind kind) {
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
        ProjectorServer.writePlans(player);
        ProjectorPlan plan = ProjectorPlan.read(projector);
        boolean simulates = kind != Kind.UNDO;
        if (!plan.hasMachine() || simulates && !ProjectorMachines.isSupported(plan.machine)
            || !plan.isPlaced()
            || plan.dimension != player.dimension
            || simulates && !ProjectorMachines.validFacings(plan.machine)
                .test(plan.facing)) {
            ProjectorServer.refuse(player, "not_placed");
            return;
        }
        // Named by its real slot, so an order finds the projector after the player holds something else.
        int slot = location == 0 ? player.inventory.currentItem + 1 : location;
        ProjectorPreparation preparation = new ProjectorPreparation(player, kind, plan, projector.copy(), slot);
        if (kind == Kind.UNDO && !preparation.findLastBuild(player)) return;
        WAITING.put(id, preparation);
        HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "preparing"));
    }

    public static void tick(Budget budget) {
        if (WAITING.isEmpty()) return;
        long began = System.nanoTime(), share = budget.share();
        boolean working = false;
        Iterator<Map.Entry<UUID, ProjectorPreparation>> iterator = WAITING.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, ProjectorPreparation> entry = iterator.next();
            ProjectorPreparation preparation = entry.getValue();
            EntityPlayerMP player = ProjectorServer.playerOf(entry.getKey());
            if (!ProjectorServer.present(player, preparation.dimension)) {
                iterator.remove();
                continue;
            }
            if (++preparation.ticks % HEARTBEAT_TICKS == 0)
                HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "preparing"));
            boolean arranging = preparation.stage == Stage.ARRANGING;
            if (working && !arranging) continue;
            working |= !arranging;
            try {
                preparation.advance(player, share);
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("Projector preparation for {} failed", player.getCommandSenderName(), e);
                preparation.end(player, "error");
            }
            if (preparation.ended) iterator.remove();
        }
        budget.spend(System.nanoTime() - began);
    }

    private void end(EntityPlayerMP player, String reason, Object... args) {
        ended = true;
        ProjectorServer.refuse(player, reason, args);
    }

    private void advance(EntityPlayerMP player, long nanos) {
        Stage before = stage;
        boolean progressed = step(player, System.nanoTime() + nanos);
        if (progressed || stage != before) idle = 0;
        else if (++idle > STALL_TICKS && !ended) end(player, "stalled");
    }

    private boolean step(EntityPlayerMP player, long deadline) {
        switch (stage) {
            case WAITING -> {
                if (kind == Kind.UNDO) {
                    stage = Stage.LOADING;
                    return true;
                }
                ProjectorStructure known = ProjectorSimulation.shared(plan.settings());
                if (known != null) simulated(player, known);
                else {
                    simulation = new ProjectorSimulation(plan.settings(), ProjectorSimulation.ROUND_BUDGET);
                    stage = Stage.SIMULATING;
                }
                return true;
            }
            case SIMULATING -> {
                int progress = simulation.progress;
                if (!simulation.step(Math.max(1, deadline - System.nanoTime()))) return simulation.progress != progress;
                ProjectorStructure structure = simulation.result();
                simulation = null;
                ProjectorSimulation.share(structure);
                simulated(player, structure);
                return true;
            }
            case LOADING -> {
                if (chunks.load(player)) stage = kind == Kind.UNDO ? Stage.COLLECTING : Stage.SCANNING;
                return true;
            }
            case SCANNING -> {
                while (kind != Kind.DISMANTLE && kind != Kind.FULL_ORDER && checked < site.copies()) {
                    findHidden(player.worldObj, checked++);
                    if (System.nanoTime() >= deadline) return true;
                }
                int size = site.total();
                do {
                    int end = Math.min(size, cursor + SCAN_BATCH);
                    while (cursor < end) scan(player.worldObj, cursor++);
                } while (cursor < size && System.nanoTime() < deadline);
                if (cursor >= size) scanned(player);
                return true;
            }
            case CAPTURING -> {
                capture(player.worldObj, deadline);
                return true;
            }
            case COLLECTING -> {
                if (kind == Kind.UNDO ? collectUndone(player, deadline) : collect(player.worldObj, deadline))
                    collected(player);
                return true;
            }
            default -> {
                if (arranging.isDone()) start(player);
                return true;
            }
        }
    }

    private void simulated(EntityPlayerMP player, ProjectorStructure structure) {
        if (!structure.failure.isEmpty() || structure.isEmpty()) {
            end(player, "failed");
            return;
        }
        // A structure cut off at a limit would leave out blocks without anyone noticing.
        if (!structure.limit.isEmpty()) {
            end(player, structure.isTooBig() ? "too_big" : "incomplete");
            return;
        }
        int[] single = structure.worldBounds(plan.facing), offsets = plan.stackOffsets(single);
        if (!ProjectorBuilder.fits(structure, single, offsets)) {
            end(player, "too_big");
            return;
        }
        site = new ProjectorSite(structure, plan.facing, plan.x, plan.y, plan.z, offsets);
        if (kind == Kind.FULL_ORDER) {
            stage = Stage.SCANNING;
            return;
        }
        int[] bounds = ProjectorPlan.stackedBounds(single, offsets);
        if (kind.builds() && (plan.y + bounds[1] < 0 || plan.y + bounds[4] > 255)) {
            end(player, "outside_world");
            return;
        }
        int range = MachineConfig.projector.buildRange, startX = plan.x + bounds[0], startZ = plan.z + bounds[2],
            endX = plan.x + bounds[3], endZ = plan.z + bounds[5];
        if (range > 0
            && ProjectorServer.distanceSq(player, startX, plan.y + bounds[1], startZ, endX, plan.y + bounds[4], endZ)
                > (double) range * range) {
            end(player, "too_far", range);
            return;
        }
        chunks.add(startX, startZ, endX, endZ);
        stage = Stage.LOADING;
    }

    private void scan(World world, int cell) {
        if (site.isShadowed(cell)) return;
        if (kind == Kind.DISMANTLE) {
            if (!site.holdsStructure(world, cell)) return;
            candidates.add(cell);
            accepted.add(CoordinatePacker.pack(site.worldX[cell], site.worldY[cell], site.worldZ[cell]));
            return;
        }
        ItemStack stack = site.isBlock(cell) ? site.structure.items[site.local(cell)] : null;
        boolean placeable = stack != null && stack.getItem() instanceof ItemBlock;
        if (kind == Kind.FULL_ORDER) {
            if (placeable) count(stack);
            return;
        }
        byte state = site.compute(world, cell);
        if (!placeable) {
            if (state == ProjectorSite.WRONG) clears.add(cell);
            return;
        }
        switch (state) {
            case ProjectorSite.CORRECT -> existing++;
            case ProjectorSite.UNLOADED -> unloaded++;
            case ProjectorSite.MISSING -> {
                if (isHidden(cell)) existing++;
                else candidate(cell, stack);
            }
            case ProjectorSite.WRONG -> {
                if (site.facesWrong(world, cell)) turns.add(cell);
                else if (isHidden(cell)) existing++;
                else {
                    candidate(cell, stack);
                    occupied++;
                }
            }
            default -> {}
        }
    }

    // Blocks that a machine hides are still in it, and it would delete any that are built in their place.
    private void findHidden(World world, int copy) {
        int x = site.originX + site.offsets[copy * 3], y = site.originY + site.offsets[copy * 3 + 1],
            z = site.originZ + site.offsets[copy * 3 + 2];
        if (world.blockExists(x, y, z) && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
            && tile.getMetaTileID() == plan.machine) hidden.addAll(ProjectorCapture.hidden(world, x, y, z));
    }

    private boolean isHidden(int cell) {
        return hidden.contains(CoordinatePacker.pack(site.worldX[cell], site.worldY[cell], site.worldZ[cell]))
            && site.mayBeHidden(cell);
    }

    private void candidate(int cell, ItemStack stack) {
        candidates.add(cell);
        count(stack);
        include(site.worldX[cell], site.worldY[cell], site.worldZ[cell]);
    }

    private void include(int x, int y, int z) {
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        minZ = Math.min(minZ, z);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        maxZ = Math.max(maxZ, z);
    }

    private void count(ItemStack stack) {
        int id = Choice.idOf(stack);
        if (wanted.addTo(id, 1) == 0) kinds.put(id, stack);
    }

    private void scanned(EntityPlayerMP player) {
        switch (kind) {
            case DISMANTLE -> {
                formed = new LongOpenHashSet[site.copies()];
                if (formed.length > 1) seen = new LongOpenHashSet(candidates.size());
                cursor = 0;
                stage = Stage.CAPTURING;
            }
            case ORDER, FULL_ORDER -> {
                ended = true;
                List<ItemStack> needs = needs();
                if (needs.isEmpty()) ProjectorServer.refuse(player, "nothing");
                else ProjectorOrders.place(player, location, projector, plan, needs, false);
            }
            default -> supply(player);
        }
    }

    private List<ItemStack> needs() {
        List<ItemStack> needs = new ArrayList<>(wanted.size());
        for (Int2IntLinkedOpenHashMap.Entry entry : wanted.int2IntEntrySet())
            needs.add(ProjectorBlocks.single(kinds.get(entry.getIntKey()), entry.getIntValue()));
        return needs;
    }

    private void supply(EntityPlayerMP player) {
        Box area = candidates.isEmpty() ? null
            : new Box(minX, minY, minZ, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        if (area != null && (candidates.size() > ProjectorBuilder.MAX_CELLS || !area.fits())) {
            end(player, "too_big");
            return;
        }
        ProjectorSupply supply = ProjectorSupply.of(player, projector);
        Int2IntOpenHashMap available = new Int2IntOpenHashMap();
        List<ItemStack> needs = needs(), missing = new ArrayList<>();
        int admitted = 0, lacking = 0;
        for (ItemStack need : needs) {
            int count = Math.min(need.stackSize, supply.available(need, need.stackSize));
            available.put(Choice.idOf(need), count);
            admitted += count;
            if (count == need.stackSize) continue;
            lacking += need.stackSize - count;
            missing.add(ProjectorBlocks.single(need, need.stackSize - count));
        }
        tell(player, admitted, lacking, missing);
        // A build that an order started must not order again, or it could wait forever for what AE cannot make.
        if (!missing.isEmpty() && kind == Kind.BUILD
            && ProjectorOrders.place(player, location, projector, plan, needs, true)) {
            ended = true;
            return;
        }
        if (admitted == 0) {
            ended = true;
            if (clears.isEmpty() && turns.isEmpty())
                ProjectorServer.refuse(player, missing.isEmpty() ? "nothing" : "no_materials");
            else new ProjectorBuilder(player, this, null).begin(player);
            return;
        }
        arrange(() -> ProjectorArrangement.ofBuild(site, candidates, area, available, plan.buildStyle, viewpoint));
    }

    private void tell(EntityPlayerMP player, int admitted, int lacking, List<ItemStack> missing) {
        player.addChatMessage(
            new ChatComponentTranslation(
                ProjectorServer.LANG + "summary",
                admitted,
                existing,
                lacking,
                occupied + clears.size(),
                unloaded));
        if (missing.isEmpty()) return;
        for (int i = 0; i < missing.size() && i < SHOWN_SHORTAGES; i++) {
            ItemStack stack = missing.get(i);
            player.addChatMessage(
                new ChatComponentTranslation(
                    ProjectorServer.LANG + "short_item",
                    stack.func_151000_E(),
                    stack.stackSize));
        }
        if (missing.size() > SHOWN_SHORTAGES) player.addChatMessage(
            new ChatComponentTranslation(ProjectorServer.LANG + "short_more", missing.size() - SHOWN_SHORTAGES));
        player.addChatMessage(new ChatComponentTranslation(ProjectorServer.LANG + "short_note"));
    }

    // Each check is a machine's full one, so a tick does one copy.
    private void capture(World world, long deadline) {
        if (cursor < formed.length) {
            LongOpenHashSet blocks = formedBlocks(world, cursor);
            formed[cursor++] = blocks;
            if (blocks != null) positions.addAll(blocks);
            return;
        }
        while (sorted < candidates.size()) {
            int cell = candidates.getInt(sorted++);
            long position = CoordinatePacker.pack(site.worldX[cell], site.worldY[cell], site.worldZ[cell]);
            LongOpenHashSet own = formed[cell / site.perCopy];
            if (own == null) positions.add(position);
            else if (!own.contains(position)) spare(position);
            if (sorted % SCAN_BATCH == 0 && System.nanoTime() >= deadline) return;
        }
        if (spares == null || addRecordedSpares(world, deadline)) stage = Stage.COLLECTING;
    }

    // Null stands for a machine that is there but not formed, whose blocks can only be told by their kind.
    private LongOpenHashSet formedBlocks(World world, int copy) {
        int x = site.originX + site.offsets[copy * 3], y = site.originY + site.offsets[copy * 3 + 1],
            z = site.originZ + site.offsets[copy * 3 + 2];
        // Without its controller the projection may be off by a block and cover the machine next to it.
        if (!world.blockExists(x, y, z) || !(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)
            || tile.getMetaTileID() != plan.machine) return new LongOpenHashSet();
        ProjectorCapture.Result capture = ProjectorCapture.of(world, x, y, z, accepted);
        return capture.formed() ? capture.blocks() : null;
    }

    private void spare(long position) {
        if (spares == null) spares = new LongOpenHashSet();
        spares.add(position);
    }

    // A formed controller may skip locked upgrades; only the player's own record tells which of those are theirs.
    private boolean addRecordedSpares(World world, long deadline) {
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger == null) return true;
        List<ProjectorLedger.Build> builds = ledger.builds(ProjectorLedger.Site.of(owner, plan));
        while (recordedBuild < builds.size() && !spares.isEmpty()) {
            ProjectorLedger.Build build = builds.get(builds.size() - 1 - recordedBuild);
            while (recordedCell < build.size()) {
                int cell = recordedCell++;
                long position = build.position(cell);
                if (spares.remove(position) && build.state(world, cell) == ProjectorLedger.State.SAME)
                    positions.add(position);
                if (recordedCell % SCAN_BATCH == 0 && System.nanoTime() >= deadline) return false;
            }
            recordedCell = 0;
            recordedBuild++;
        }
        return true;
    }

    private boolean collect(World world, long deadline) {
        while (collected < positions.size() && found.size() < ProjectorBuilder.MAX_CELLS) {
            long position = positions.getLong(collected++);
            if (seen == null || seen.add(position)) take(world, position);
            if (collected % COLLECT_BATCH == 0 && System.nanoTime() >= deadline) return false;
        }
        cutOff = collected < positions.size();
        return true;
    }

    private void take(World world, long position) {
        ProjectorLedger.Kind kind = kindAt(world, position);
        if (kind == null) return;
        found.add(cellOf(world, found.size(), position, kind));
        record.add(position, kind);
    }

    // Null where there is nothing to take.
    public static ProjectorLedger.Kind kindAt(World world, long position) {
        int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
            z = CoordinatePacker.unpackZ(position);
        Block block = world.getBlock(x, y, z);
        Item item = Item.getItemFromBlock(block);
        if (item == null || block.isAir(world, x, y, z)) return null;
        int damage = ProjectorStructure.damageOf(world, block, world.getBlockMetadata(x, y, z), x, y, z);
        return ProjectorLedger.Kind.at(world, Item.getIdFromItem(item), damage, x, y, z);
    }

    public static Cell cellOf(World world, int index, long position, ProjectorLedger.Kind kind) {
        int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
            z = CoordinatePacker.unpackZ(position);
        byte front = world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile ? (byte) tile.getFrontFacing()
            .ordinal() : -1;
        return new Cell(index, x, y, z, new ItemStack(Item.getItemById(kind.item()), 1, kind.damage()), front);
    }

    private boolean findLastBuild(EntityPlayerMP player) {
        ProjectorLedger ledger = ProjectorLedger.get();
        undone = ledger == null ? null : ledger.last(ProjectorLedger.Site.of(owner, plan));
        if (undone == null || undone.size() == 0) {
            ProjectorServer.refuse(player, "dismantle_nothing");
            return false;
        }
        for (int i = 0; i < undone.size(); i++) include(undone.x(i), undone.y(i), undone.z(i));
        int range = MachineConfig.projector.buildRange;
        if (range > 0
            && ProjectorServer.distanceSq(player, minX, minY, minZ, maxX, maxY, maxZ) > (double) range * range) {
            ProjectorServer.refuse(player, "too_far", range);
            return false;
        }
        chunks.add(minX, minZ, maxX, maxZ);
        return true;
    }

    private boolean collectUndone(EntityPlayerMP player, long deadline) {
        World world = player.worldObj;
        while (collected < undone.size()) {
            int i = collected++;
            switch (undone.state(world, i)) {
                case SAME -> {
                    found.add(cellOf(world, found.size(), undone.position(i), undone.kind(i)));
                    record.addFrom(undone, i);
                }
                case UNLOADED -> leftover.addFrom(undone, i);
                default -> gone.put(undone.position(i), undone.kind(i));
            }
            if (collected % COLLECT_BATCH == 0 && System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    private void collected(EntityPlayerMP player) {
        if (!found.isEmpty()) {
            arrange(() -> ProjectorArrangement.ofDismantle(found, record, plan, viewpoint));
            return;
        }
        if (kind == Kind.DISMANTLE) {
            end(player, candidates.isEmpty() ? "dismantle_none" : "dismantle_no_controller");
            return;
        }
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger != null) ledger.replaceLast(ProjectorLedger.Site.of(owner, plan), leftover);
        end(player, leftover.size() > 0 ? "dismantle_far" : "dismantle_changed");
    }

    private void arrange(Supplier<ProjectorArrangement> work) {
        arranging = CompletableFuture.supplyAsync(work);
        stage = Stage.ARRANGING;
    }

    private void start(EntityPlayerMP player) {
        ended = true;
        ProjectorArrangement arrangement = arranging.join();
        ProjectorSession session = kind.builds() ? new ProjectorBuilder(player, this, arrangement)
            : new ProjectorDismantler(player, this, arrangement);
        session.begin(player);
    }
}
