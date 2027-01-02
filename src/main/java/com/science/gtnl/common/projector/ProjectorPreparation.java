package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.projector.ProjectorArrangement.Material;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.common.projector.ProjectorBroadcast.Viewpoint;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.config.MachineConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorPreparation {

    public enum Kind {

        BUILD,
        QUICK_BUILD,
        ORDERED_BUILD,
        ORDER,
        FULL_ORDER,
        DISMANTLE,
        UNDO;

        public boolean builds() {
            return this == BUILD || this == QUICK_BUILD || this == ORDERED_BUILD;
        }
    }

    public enum Stage {
        WAITING,
        SIMULATING,
        LOADING,
        SCANNING,
        SUPPLYING,
        ORDERING,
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
    public final LongArrayList pools = new LongArrayList();
    public final ProjectorLedger.Build record = new ProjectorLedger.Build(), leftover = new ProjectorLedger.Build();
    private ProjectorLedger.Build undone;
    private List<ProjectorLedger.Build> newer;

    private final ProjectorChunks chunks = new ProjectorChunks();
    private final Int2IntLinkedOpenHashMap wanted = new Int2IntLinkedOpenHashMap();
    private final Map<ItemStack, Material> palette = new IdentityHashMap<>();
    private final Int2ObjectOpenHashMap<Material> kinds = new Int2ObjectOpenHashMap<>();
    private final LongArrayList positions = new LongArrayList();
    private Long2ObjectOpenHashMap<ProjectorLedger.Kind> accepted;
    private final LongOpenHashSet hidden = new LongOpenHashSet();
    private LongOpenHashSet[] formed;
    private LongIterator captured;
    private LongOpenHashSet spares;
    private final StationOperator operator;
    private Stage stage = Stage.WAITING;
    private ProjectorSimulation simulation;
    private CompletableFuture<ProjectorArrangement> arranging;
    private List<ItemStack> requirements;
    private ProjectorOrders.Request order;
    private final Int2IntOpenHashMap available = new Int2IntOpenHashMap();
    private final List<ItemStack> missing = new ArrayList<>();
    private final ProjectorSupply.Estimate estimate = new ProjectorSupply.Estimate(0);
    private int admitted, lacking;
    private Box area;
    private int cursor, checked, sorted, collected, recordedBuild, recordedCell, unloaded, ticks, idle;
    private int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE,
        maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
    private boolean ended, unsafeFluid;
    // Blocks of the undone build that are not where it put them.
    public final Long2ObjectOpenHashMap<ProjectorLedger.Kind> gone = new Long2ObjectOpenHashMap<>();

    private ProjectorPreparation(EntityPlayerMP player, Kind kind, ProjectorPlan plan, ItemStack projector,
        int location) {
        operator = player instanceof StationOperator station ? station : null;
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

    public static ItemStack tool(UUID owner) {
        ProjectorPreparation preparation = WAITING.get(owner);
        return preparation == null ? null : preparation.projector;
    }

    public static int running() {
        return WAITING.size();
    }

    public static boolean cancel(UUID id) {
        ProjectorPreparation preparation = WAITING.remove(id);
        if (preparation == null) return false;
        if (preparation.kind == Kind.ORDERED_BUILD || preparation.operator != null)
            ProjectorOrders.preparationEnded(preparation, true, "cancelled", 0);
        return true;
    }

    static void left(UUID id) {
        ProjectorPreparation preparation = WAITING.get(id);
        if (preparation != null && preparation.operator == null) WAITING.remove(id);
    }

    static void delegate(StationOperator operator, ProjectorPlan plan, ItemStack tool) {
        ProjectorPreparation preparation = new ProjectorPreparation(operator, Kind.ORDERED_BUILD, plan, tool, 0);
        WAITING.put(preparation.owner, preparation);
    }

    static void reclaim(StationOperator operator, ProjectorPlan plan, ItemStack tool, ProjectorLedger.Build build) {
        ProjectorPreparation job = new ProjectorPreparation(operator, Kind.UNDO, plan, tool, 0);
        job.undone = build;
        List<ProjectorLedger.Build> history = ProjectorLedger.get()
            .builds(ProjectorLedger.Site.of(job.owner, plan));
        job.newer = new ArrayList<>(history.subList(history.indexOf(build) + 1, history.size()));
        WAITING.put(job.owner, job);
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
        if (kind == Kind.QUICK_BUILD && (location != player.inventory.currentItem + 1 || !plan.isQuick()
            || !plan.matchesController(player.worldObj))) {
            ProjectorServer.refuse(player, "plan_changed");
            return;
        }
        if (ProjectorOrders.resume(player, projector, kind)) return;
        // Named by its real slot, so an order finds the projector after the player holds something else.
        int slot = location == 0 ? player.inventory.currentItem + 1 : location;
        ProjectorPreparation preparation = new ProjectorPreparation(player, kind, plan, projector.copy(), slot);
        if (kind == Kind.UNDO && !preparation.findLastBuild(player)) return;
        if (kind != Kind.ORDERED_BUILD || ProjectorServer.taskId(projector) == 0)
            ProjectorServer.startTask(player, projector, preparation.projector);
        WAITING.put(id, preparation);
        HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "preparing"));
    }

    public static void tick(Budget budget) {
        if (WAITING.isEmpty()) return;
        Iterator<Map.Entry<UUID, ProjectorPreparation>> iterator = WAITING.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, ProjectorPreparation> entry = iterator.next();
            ProjectorPreparation preparation = entry.getValue();
            EntityPlayerMP player = preparation.operator == null ? ProjectorServer.playerOf(entry.getKey())
                : preparation.operator;
            if (!ProjectorServer.present(player, preparation.dimension)) {
                iterator.remove();
                continue;
            }
            if (++preparation.ticks % HEARTBEAT_TICKS == 0 && preparation.operator == null)
                HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "preparing"));
            long share = budget.share();
            if (share <= 0) continue;
            try {
                String error = preparation.operator == null ? null
                    : ProjectorOrders.buildAccess(preparation.projector, player);
                if (error == null) preparation.advance(player, share);
                else preparation.end(player, error);
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("Projector preparation for {} failed", player.getCommandSenderName(), e);
                preparation.end(player, "error");
            }
            if (preparation.ended) iterator.remove();
        }
    }

    private void end(EntityPlayerMP player, String reason, Object... args) {
        ended = true;
        if (kind == Kind.ORDERED_BUILD || operator != null) ProjectorOrders.preparationEnded(this, false, reason, args);
        if (operator == null) ProjectorServer.refuse(player, reason, args);
    }

    private void advance(EntityPlayerMP player, long nanos) {
        long deadline = System.nanoTime() + nanos;
        boolean progressed = false;
        Stage before;
        do {
            before = stage;
            progressed |= step(player, deadline);
            // A whole machine check cannot yield. Give it a fresh slice, and never spin on pending work.
        } while (!ended && stage != before
            && stage != Stage.CAPTURING
            && stage != Stage.ARRANGING
            && System.nanoTime() < deadline);
        if (progressed) idle = 0;
        else if (++idle > STALL_TICKS && !ended) end(player, "stalled");
    }

    private boolean step(EntityPlayerMP player, long deadline) {
        switch (stage) {
            case WAITING -> {
                if (kind == Kind.UNDO) {
                    // A newer build on this site owns its coordinates even if its casing looks identical.
                    while (newer != null && recordedBuild < newer.size()) {
                        ProjectorLedger.Build build = newer.get(recordedBuild);
                        while (recordedCell < build.size()) {
                            hidden.add(build.position(recordedCell++));
                            if (recordedCell % SCAN_BATCH == 0 && System.nanoTime() >= deadline) return true;
                        }
                        recordedCell = 0;
                        recordedBuild++;
                    }
                    while (cursor < undone.size()) {
                        include(undone.x(cursor), undone.y(cursor), undone.z(cursor));
                        if (++cursor % SCAN_BATCH == 0 && System.nanoTime() >= deadline) return true;
                    }
                    int range = MachineConfig.projector.buildRange;
                    if (range > 0 && ProjectorServer.distanceSq(player, minX, minY, minZ, maxX, maxY, maxZ)
                        > (double) range * range) {
                        end(player, "too_far", range);
                        return true;
                    }
                    if (!reserve(player, minX, minY, minZ, maxX, maxY, maxZ)) return true;
                    record.ensureCapacity(undone.size());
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
                if (chunks.load(player, deadline)) stage = kind == Kind.UNDO ? Stage.COLLECTING : Stage.SCANNING;
                else if (chunks.timedOut()) end(player, "stalled");
                return true;
            }
            case SCANNING -> {
                // Stacked copies can overlap. Resolve all their hidden positions before counting any materials.
                if (kind.builds() || kind == Kind.ORDER && site.copies() > 1) {
                    while (checked < site.copies()) {
                        findHidden(player.worldObj, checked++);
                        if (System.nanoTime() >= deadline) return true;
                    }
                }
                int size = site.total();
                do {
                    int end = Math.min(size, cursor + SCAN_BATCH);
                    while (cursor < end) {
                        scan(player.worldObj, cursor++);
                        if (ended) return true;
                    }
                } while (cursor < size && System.nanoTime() < deadline);
                if (cursor >= size) scanned(player);
                return true;
            }
            case SUPPLYING -> {
                supply(player, deadline);
                return true;
            }
            case ORDERING -> {
                order(player, null, deadline);
                return true;
            }
            case CAPTURING -> {
                capture(player.worldObj, deadline);
                return true;
            }
            case COLLECTING -> {
                if (kind == Kind.UNDO ? collectUndone(player, deadline) : collect(player, deadline)) collected(player);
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
        if (kind == Kind.FULL_ORDER) {
            site = new ProjectorSite(structure, plan.facing, plan.x, plan.y, plan.z, offsets);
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
        site = new ProjectorSite(structure, plan.facing, plan.x, plan.y, plan.z, offsets);
        if (kind == Kind.DISMANTLE) accepted = new Long2ObjectOpenHashMap<>(structure.size * site.copies());
        if (kind == Kind.ORDER) chunks.add(startX, startZ, endX, endZ);
        else if (!reserve(player, startX, plan.y + bounds[1], startZ, endX, plan.y + bounds[4], endZ)) return;
        stage = Stage.LOADING;
    }

    private boolean reserve(EntityPlayerMP player, int x, int y, int z, int endX, int endY, int endZ) {
        Box bounds = new Box(x, y, z, endX - x + 1, endY - y + 1, endZ - z + 1);
        if (chunks.reserve(player, bounds)) return true;
        end(player, "site_busy");
        return false;
    }

    private void scan(World world, int cell) {
        if (site.isShadowed(cell)) return;
        if (kind == Kind.DISMANTLE) {
            if (!site.isBlock(cell)) return;
            int x = site.x(cell), y = site.y(cell), z = site.z(cell);
            int local = site.local(cell);
            Block expected = site.structure.blocks[local];
            boolean pool = StructurePlaceLayers.of(expected) == StructurePlaceLayers.FLUID
                || expected == Blocks.air && ProjectorFluids.isDisplay(site.structure.choiceAt(local));
            if (pool) pools.add(CoordinatePacker.pack(x, y, z));
            if (!world.blockExists(x, y, z)) return;
            Block block = world.getBlock(x, y, z);
            int meta = world.getBlockMetadata(x, y, z);
            if (!site.holdsStructure(world, cell, block, meta)) {
                if (pool && StructurePlaceLayers.of(block) == StructurePlaceLayers.FLUID) unsafeFluid = true;
                return;
            }
            long position = CoordinatePacker.pack(x, y, z);
            ProjectorLedger.Kind observed = ProjectorLedger.Kind.fromBlock(world, block, meta, x, y, z);
            if (observed == null) {
                if (pool) unsafeFluid = true;
                return;
            }
            candidates.add(cell);
            accepted.put(position, record.intern(observed));
            return;
        }
        ItemStack stack = site.isBlock(cell) ? site.structure.items[site.local(cell)] : null;
        boolean placeable = stack != null && stack.getItem() instanceof ItemBlock;
        if (kind == Kind.FULL_ORDER) {
            if (placeable) count(stack);
            return;
        }
        if (kind == Kind.QUICK_BUILD) {
            int x = site.x(cell), y = site.y(cell), z = site.z(cell);
            Chunk chunk = ProjectorSite.loadedChunk(world, x, y, z);
            if (chunk == null) unloaded++;
            else if (placeable && site.structure.blocks[site.local(cell)] != Blocks.air
                && !site.isController(x, y, z)
                && chunk.getBlock(x & 15, y, z & 15) == Blocks.air
                && !isHidden(world, cell)) candidate(cell, stack);
            return;
        }
        byte state = site.inspect(world, cell, kind.builds() && operator == null);
        if (state == ProjectorSite.UNLOADED) {
            unloaded++;
            return;
        }
        if (operator != null && (state == ProjectorSite.WRONG || state == ProjectorSite.MISSING
            && world.getBlock(site.x(cell), site.y(cell), site.z(cell)) != Blocks.air)) {
            end(operator, "station_obstructed");
            return;
        }
        if (!placeable) {
            if (state == ProjectorSite.WRONG && kind.builds()
                && (!site.isBlock(cell) || site.structure.blocks[site.local(cell)] == Blocks.air)) {
                if (site.isBlock(cell) && ProjectorFluids.isDisplay(site.structure.choiceAt(site.local(cell)))
                    && StructurePlaceLayers.of(world.getBlock(site.x(cell), site.y(cell), site.z(cell)))
                        == StructurePlaceLayers.FLUID)
                    return;
                site.rememberObstruction(world, cell);
                clears.add(cell);
            }
            return;
        }
        switch (state) {
            case ProjectorSite.MISSING -> {
                if (isHidden(world, cell)) return;
                if (operator != null && !operator.mayPlace(site.x(cell), site.z(cell), stack)) {
                    end(operator, "station_su_denied");
                    return;
                }
                candidate(cell, stack);
            }
            case ProjectorSite.WRONG -> {
                if (site.facesWrong(world, cell)) turns.add(cell);
                else if (!isHidden(world, cell)) {
                    if (kind.builds()) site.rememberObstruction(world, cell);
                    candidate(cell, stack);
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

    private boolean isHidden(World world, int cell) {
        // A single-machine shortage query needs the extra GT check only at the first possible discrepancy.
        if (checked == 0) {
            if (!site.mayBeHidden(cell)) return false;
            findHidden(world, checked++);
        }
        return !hidden.isEmpty() && hidden.contains(CoordinatePacker.pack(site.x(cell), site.y(cell), site.z(cell)))
            && site.mayBeHidden(cell);
    }

    private void candidate(int cell, ItemStack stack) {
        candidates.add(cell);
        count(stack);
        include(site.x(cell), site.y(cell), site.z(cell));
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
        Material material = palette.computeIfAbsent(stack, Material::new);
        if (wanted.addTo(material.key(), 1) == 0) kinds.put(material.key(), material);
    }

    private void scanned(EntityPlayerMP player) {
        if (kind == Kind.ORDERED_BUILD && unloaded > 0) {
            end(player, "order_unloaded", unloaded);
            return;
        }
        switch (kind) {
            case DISMANTLE -> {
                if (unsafeFluid) {
                    end(player, "dismantle_fluid");
                    return;
                }
                if (ProjectorBatches
                    .canVerifyHistory(site, candidates.size(), player.worldObj, ProjectorLedger.Site.of(owner, plan)))
                    spares = new LongOpenHashSet(candidates.size());
                else formed = new LongOpenHashSet[site.copies()];
                positions.ensureCapacity(candidates.size());
                record.ensureCapacity(candidates.size());
                cursor = 0;
                stage = Stage.CAPTURING;
            }
            case ORDER, FULL_ORDER -> {
                requirements = needs();
                if (requirements.isEmpty()) end(player, "nothing");
                else {
                    order = new ProjectorOrders.Request(location, projector, plan, requirements, false, site);
                    stage = Stage.ORDERING;
                }
            }
            default -> {
                area = candidates.isEmpty() ? null
                    : new Box(minX, minY, minZ, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
                if (candidates.size() + clears.size() > ProjectorBatches.limit()) {
                    end(player, "too_big");
                    return;
                }
                requirements = needs();
                if (operator != null) ProjectorOrders.surveyed(this, requirements);
                cursor = 0;
                stage = Stage.SUPPLYING;
            }
        }
    }

    private List<ItemStack> needs() {
        List<ItemStack> needs = new ArrayList<>(wanted.size());
        for (Int2IntLinkedOpenHashMap.Entry entry : wanted.int2IntEntrySet()) needs.add(
            ProjectorBlocks.single(
                kinds.get(entry.getIntKey())
                    .stack(),
                entry.getIntValue()));
        return needs;
    }

    ItemStack shortage() {
        return requirements.get(cursor - 1);
    }

    private void supply(EntityPlayerMP player, long deadline) {
        ProjectorSupply supply = ProjectorSupply.of(player, projector);
        while (cursor < requirements.size()) {
            ItemStack need = requirements.get(cursor++);
            int count = supply.available(need, need.stackSize, estimate);
            available.put(Choice.idOf(need), count);
            admitted += count;
            if (count < need.stackSize) {
                if (operator != null) {
                    end(player, "station_short");
                    return;
                }
                lacking += need.stackSize - count;
                missing.add(ProjectorBlocks.single(need, need.stackSize - count));
            }
            if (cursor < requirements.size() && System.nanoTime() >= deadline) return;
        }
        if (operator == null) tell(player);
        // An ordered build must not order again if the network cannot craft a material.
        if (!missing.isEmpty() && kind == Kind.BUILD) {
            order = new ProjectorOrders.Request(location, projector, plan, requirements, true, site);
            stage = Stage.ORDERING;
            if (System.nanoTime() < deadline) order(player, supply, deadline);
        } else arrangeBuild(player);
    }

    private void order(EntityPlayerMP player, ProjectorSupply supply, long deadline) {
        if (!order.advance(player, supply, deadline)) return;
        if (!kind.builds() || order.accepted()) ended = true;
        else arrangeBuild(player);
    }

    private void arrangeBuild(EntityPlayerMP player) {
        if (admitted == 0) {
            ended = true;
            if (clears.isEmpty() && turns.isEmpty()) {
                if (unloaded > 0) end(player, "placed.unloaded", unloaded);
                else end(player, missing.isEmpty() ? "nothing" : "no_materials");
            } else new ProjectorBuilder(player, this, null).begin(player);
            return;
        }
        StructureAnimationStyle style = operator == null ? plan.buildStyle : StructureAnimationStyle.NONE;
        arrange(() -> ProjectorArrangement.ofBuild(site, candidates, area, available, palette, style, viewpoint));
    }

    public int lacking() {
        return lacking;
    }

    public int unloaded() {
        return unloaded;
    }

    public boolean coversAll() {
        return missing.isEmpty() && unloaded == 0;
    }

    private void tell(EntityPlayerMP player) {
        if (missing.isEmpty()) return;
        ChatComponentTranslation title = new ChatComponentTranslation(
            ProjectorServer.LANG + "short_title",
            missing.size());
        title.getChatStyle()
            .setColor(EnumChatFormatting.YELLOW);
        player.addChatMessage(title);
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
    }

    // Each check is a machine's full one, so a tick does one copy.
    private void capture(World world, long deadline) {
        if (formed == null) {
            // Every position must still match a recorded block. On a gap, use the normal StructureLib survey.
            while (sorted < candidates.size()) {
                int cell = candidates.getInt(sorted++);
                spares.add(CoordinatePacker.pack(site.x(cell), site.y(cell), site.z(cell)));
                if (sorted % SCAN_BATCH == 0 && System.nanoTime() >= deadline) return;
            }
            if (!addRecordedSpares(world, deadline)) return;
            spares = null;
            if (positions.size() == candidates.size()) {
                stage = Stage.COLLECTING;
                return;
            }
            positions.clear();
            sorted = recordedCell = recordedBuild = 0;
            formed = new LongOpenHashSet[site.copies()];
            return;
        }
        if (captured == null && cursor < formed.length) {
            LongOpenHashSet blocks = formedBlocks(world, cursor);
            formed[cursor++] = blocks;
            if (blocks != null) captured = blocks.iterator();
            if (System.nanoTime() >= deadline) return;
        }
        // A formed machine can include extra pieces outside the selected plan.
        while (captured != null && captured.hasNext()) {
            long position = captured.nextLong();
            if (!accepted.containsKey(position)) accepted.put(position, kindAt(world, position));
            positions.add(position);
            if (positions.size() % SCAN_BATCH == 0 && System.nanoTime() >= deadline) return;
        }
        captured = null;
        if (cursor < formed.length) return;
        while (sorted < candidates.size()) {
            int cell = candidates.getInt(sorted++);
            long position = CoordinatePacker.pack(site.x(cell), site.y(cell), site.z(cell));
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
        if (!world.blockExists(x, y, z) || ProjectorMachines.controllerId(world.getTileEntity(x, y, z)) != plan.machine)
            return new LongOpenHashSet();
        ProjectorCapture.Result capture = ProjectorCapture.of(world, x, y, z, accepted.keySet(), site.structure.size);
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

    private boolean collect(EntityPlayerMP player, long deadline) {
        while (collected < positions.size()) {
            long position = positions.getLong(collected++);
            // Keep the identity seen when the block was accepted, even if collection takes several ticks.
            // Positions can overlap. Claim each once without rehashing a shrinking multi-million-cell map.
            ProjectorLedger.Kind observed = accepted.replace(position, null);
            if (observed != null) {
                if (found.size() >= ProjectorBatches.limit()) {
                    end(player, "dismantle_too_big", ProjectorBatches.limit());
                    return false;
                }
                found.add(cellOf(player.worldObj, found.size(), position, observed, kinds));
                record.add(position, observed);
            }
            if (collected % COLLECT_BATCH == 0 && System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    // Null where there is nothing to take.
    public static ProjectorLedger.Kind kindAt(World world, long position) {
        int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
            z = CoordinatePacker.unpackZ(position);
        return !world.blockExists(x, y, z) ? null
            : ProjectorLedger.Kind.fromBlock(world, world.getBlock(x, y, z), world.getBlockMetadata(x, y, z), x, y, z);
    }

    public static Cell cellOf(World world, int index, long position, ProjectorLedger.Kind kind,
        Int2ObjectOpenHashMap<Material> stacks) {
        int x = CoordinatePacker.unpackX(position), y = CoordinatePacker.unpackY(position),
            z = CoordinatePacker.unpackZ(position);
        byte front = kind.machine() >= 0 && world.blockExists(x, y, z)
            && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                ? (byte) tile.getFrontFacing()
                    .ordinal()
                : -1;
        int key = kind.item() << 16 | kind.damage() & 0xFFFF;
        Material material = stacks.get(key);
        if (material == null) {
            material = new Material(new ItemStack(Item.getItemById(kind.item()), 1, kind.damage()));
            stacks.put(key, material);
        }
        return new Cell(index, x, y, z, material, front);
    }

    ProjectorLedger.Build sourceBuild() {
        return undone;
    }

    private boolean findLastBuild(EntityPlayerMP player) {
        ProjectorLedger ledger = ProjectorLedger.get();
        undone = ledger == null ? null : ledger.last(ProjectorLedger.Site.of(owner, plan));
        if (undone == null || undone.size() == 0) {
            ProjectorServer.refuse(player, "dismantle_nothing");
            return false;
        }
        if (undone.size() > ProjectorBatches.limit()) {
            ProjectorServer.refuse(player, "dismantle_too_big", ProjectorBatches.limit());
            return false;
        }
        return true;
    }

    private boolean collectUndone(EntityPlayerMP player, long deadline) {
        World world = player.worldObj;
        while (collected < undone.size()) {
            int i = collected++;
            if (operator != null && hidden.contains(undone.position(i))) {
                if (collected % COLLECT_BATCH == 0 && System.nanoTime() >= deadline) return false;
                continue;
            }
            if (StructurePlaceLayers.of(
                Block.getBlockById(
                    undone.kind(i)
                        .block()))
                == StructurePlaceLayers.FLUID) pools.add(undone.position(i));
            switch (undone.state(world, i)) {
                case SAME -> {
                    found.add(cellOf(world, found.size(), undone.position(i), undone.kind(i), kinds));
                    record.addFrom(undone, i);
                }
                case UNLOADED -> leftover.addFrom(undone, i);
                case CHANGED -> {
                    if (StructurePlaceLayers.of(world.getBlock(undone.x(i), undone.y(i), undone.z(i)))
                        == StructurePlaceLayers.FLUID) {
                        end(player, "dismantle_fluid");
                        return false;
                    }
                    gone.put(undone.position(i), undone.kind(i));
                }
            }
            if (collected % COLLECT_BATCH == 0 && System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    private void collected(EntityPlayerMP player) {
        accepted = null;
        formed = null;
        spares = null;
        if (!found.isEmpty()) {
            ProjectorPlan removal = operator == null ? plan : plan.copy();
            if (operator != null) removal.buildStyle = StructureAnimationStyle.NONE;
            arrange(() -> ProjectorArrangement.ofDismantle(found, record, removal, viewpoint));
            return;
        }
        if (kind == Kind.DISMANTLE) {
            end(player, candidates.isEmpty() ? "dismantle_none" : "dismantle_no_controller");
            return;
        }
        ProjectorLedger ledger = ProjectorLedger.get();
        if (ledger != null) ledger.replace(ProjectorLedger.Site.of(owner, plan), undone, leftover);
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
