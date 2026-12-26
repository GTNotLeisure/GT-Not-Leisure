package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.utils.HotbarMessages;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.wireless.WirelessCardInventory;
import com.science.gtnl.config.MachineConfig;
import com.science.gtnl.utils.enums.GTNLStructureChannels;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.misc.GTStructureChannels;
import it.unimi.dsi.fastutil.ints.Int2IntRBTreeMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import it.unimi.dsi.fastutil.objects.Object2IntRBTreeMap;

public class ProjectorReading {

    public static final int MAX_SIZE_VALUE = 16, MAX_LONG_SIZE_VALUE = 100, MISSES_TO_STOP = 2, HEARTBEAT_TICKS = 40,
        FALLBACK_RANGE = 64;
    private static final Map<UUID, Reading> READINGS = new HashMap<>();

    public enum Stage {
        WAITING,
        KINDS,
        SIZES,
        HATCHES
    }

    public static class Reading {

        public final UUID owner;
        public final int location, dimension, x, y, z, machine;
        public final ExtendedFacing facing;
        public final ProjectorPlan before;
        public final Object2IntRBTreeMap<String> channels = new Object2IntRBTreeMap<>();
        public final Map<String, Int2IntRBTreeMap> kinds = new HashMap<>();
        public final List<String> sizes = new ArrayList<>();
        public Stage stage = Stage.WAITING;
        public LongOpenHashSet blocks;
        public ProjectorPlan read;
        public ProjectorSimulation simulation;
        public ProjectorPlan.Settings wanted;
        public ProjectorSite site;
        public int cell, coverage, bad, hatches, ticks;
        public int sizeIndex, value = 1, bestValue, bestSize = -1, bestCoverage = -1, bestScore = Integer.MIN_VALUE,
            misses;
        public boolean bestValid, ambiguous, uncertain, unread;

        public Reading(UUID owner, int location, int dimension, int x, int y, int z, int machine, ExtendedFacing facing,
            ProjectorPlan before) {
            this.owner = owner;
            this.location = location;
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.machine = machine;
            this.facing = facing;
            this.before = before;
        }
    }

    private ProjectorReading() {}

    public static void clear() {
        READINGS.clear();
    }

    public static int running() {
        return READINGS.size();
    }

    public static void request(EntityPlayerMP player, int location, int x, int y, int z) {
        ItemStack stack = ProjectorServer.projectorAt(player, location);
        if (stack == null) return;
        ProjectorServer.writePlans(player);
        READINGS.remove(player.getUniqueID());
        World world = player.worldObj;
        int range = MachineConfig.projector.buildRange > 0 ? MachineConfig.projector.buildRange : FALLBACK_RANGE;
        if (ProjectorServer.distanceSq(player, x, y, z, x, y, z) > (double) range * range) {
            ProjectorServer.refuse(player, "too_far", range);
            return;
        }
        if (!world.blockExists(x, y, z)) return;
        TileEntity controller = world.getTileEntity(x, y, z);
        int id = ProjectorMachines.controllerId(controller);
        if (id == 0) return;
        Reading reading = new Reading(
            player.getUniqueID(),
            location,
            player.dimension,
            x,
            y,
            z,
            id,
            ProjectorMachines.controllerFacing(controller),
            ProjectorPlan.read(stack));
        READINGS.put(reading.owner, reading);
        HotbarMessages.send(player, new ChatComponentTranslation(ProjectorServer.LANG + "reading"));
    }

    public static void tick(Budget budget) {
        if (READINGS.isEmpty()) return;
        Iterator<Reading> iterator = READINGS.values()
            .iterator();
        while (iterator.hasNext()) {
            Reading reading = iterator.next();
            EntityPlayerMP owner = ProjectorServer.playerOf(reading.owner);
            if (!ProjectorServer.present(owner, reading.dimension)) {
                iterator.remove();
                continue;
            }
            long share = budget.share();
            if (share <= 0) continue;
            boolean done = false;
            try {
                if (++reading.ticks % HEARTBEAT_TICKS == 0)
                    HotbarMessages.send(owner, new ChatComponentTranslation(ProjectorServer.LANG + "reading"));
                done = advance(owner, reading, System.nanoTime() + share);
            } catch (RuntimeException e) {
                done = true;
                ScienceNotLeisure.LOG.warn("Projector reading for {} failed", owner.getCommandSenderName(), e);
                ProjectorServer.refuse(owner, "read_failed");
            }
            if (done) iterator.remove();
        }
    }

    private static boolean advance(EntityPlayerMP owner, Reading reading, long deadline) {
        World world = owner.worldObj;
        if (reading.stage == Stage.WAITING) {
            // This runs the machine's structure check twice in one tick, so a player gets one every few seconds.
            if (!ProjectorServer.READS.pass(reading.owner)) return false;
            if (!stillStands(world, reading)) {
                ProjectorServer.refuse(owner, "read_failed");
                return true;
            }
            reading.blocks = ProjectorCapture.of(world, reading.x, reading.y, reading.z, LongSets.EMPTY_SET)
                .blocks();
            reading.stage = Stage.KINDS;
        }
        while (System.nanoTime() < deadline) {
            if (reading.site == null) {
                ProjectorStructure structure = structure(reading, deadline);
                if (structure == null) return false;
                reading.site = new ProjectorSite(
                    structure,
                    reading.facing,
                    reading.x,
                    reading.y,
                    reading.z,
                    new int[3]);
                reading.cell = 0;
                continue;
            }
            if (!scan(world, reading, deadline)) return false;
            ProjectorStructure structure = reading.site.structure;
            reading.site = null;
            switch (reading.stage) {
                case KINDS -> settleKinds(reading, structure);
                case SIZES -> settleSize(reading, structure);
                default -> {
                    write(owner, reading);
                    return true;
                }
            }
            if (reading.stage != Stage.HATCHES && reading.sizeIndex >= reading.sizes.size()) startHatches(reading);
        }
        return false;
    }

    private static ProjectorStructure structure(Reading reading, long deadline) {
        ProjectorPlan plan = new ProjectorPlan();
        plan.selectMachine(reading.machine);
        for (var entry : reading.channels.object2IntEntrySet()) plan.setChannel(entry.getKey(), entry.getIntValue());
        if (reading.stage == Stage.SIZES) plan.setChannel(reading.sizes.get(reading.sizeIndex), reading.value);
        ProjectorPlan.Settings settings = plan.settings();
        ProjectorStructure known = ProjectorSimulation.shared(settings);
        if (known != null) return known;
        if (reading.simulation == null || !settings.equals(reading.wanted)) {
            reading.simulation = new ProjectorSimulation(settings, ProjectorSimulation.ROUND_BUDGET);
            reading.wanted = settings;
        }
        if (!reading.simulation.step(Math.max(1, deadline - System.nanoTime()))) return null;
        ProjectorStructure result = reading.simulation.result();
        ProjectorSimulation.share(result);
        reading.simulation = null;
        return result;
    }

    private static boolean scan(World world, Reading reading, long deadline) {
        ProjectorSite site = reading.site;
        while (reading.cell < site.structure.size) {
            int cell = reading.cell++;
            switch (reading.stage) {
                case KINDS -> readKind(world, reading, site, cell);
                case SIZES -> compare(world, reading, site, cell);
                default -> readHatch(world, reading, site, cell);
            }
            if ((reading.cell & ProjectorSimulation.CLOCK_MASK) == 0 && System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    private static void readKind(World world, Reading reading, ProjectorSite site, int cell) {
        Choice choice = site.structure.choiceAt(cell);
        if (choice == null || choice.channel() == null) return;
        int wx = site.x(cell), wy = site.y(cell), wz = site.z(cell);
        if (!world.blockExists(wx, wy, wz)) return;
        Block block = world.getBlock(wx, wy, wz);
        Item item = Item.getItemFromBlock(block);
        if (item == null) return;
        int damage = ProjectorStructure.damageOf(world, block, world.getBlockMetadata(wx, wy, wz), wx, wy, wz);
        int tier = choice.tierOf(new ItemStack(item, 1, damage));
        if (tier > 0) reading.kinds.computeIfAbsent(choice.channel(), key -> new Int2IntRBTreeMap())
            .addTo(tier, 1);
    }

    private static void settleKinds(Reading reading, ProjectorStructure structure) {
        Set<String> governed = new HashSet<>();
        for (Choice choice : structure.choices) {
            if (choice.channel() == null || choice.tiers().length == 0 || !governed.add(choice.channel())) continue;
            Int2IntRBTreeMap tiers = reading.kinds.get(choice.channel());
            if (tiers == null) continue;
            reading.uncertain |= tiers.size() > 1;
            reading.channels.put(
                choice.channel(),
                Collections.max(tiers.int2IntEntrySet(), Comparator.comparingInt(entry -> entry.getIntValue()))
                    .getIntKey());
        }
        for (String channel : structure.channels) {
            if (!governed.contains(channel) && !channel.equals(GTStructureChannels.HATCH.get())
                && !channel.equals(GTNLStructureChannels.STRUCTURE_RENDER.get())) reading.sizes.add(channel);
        }
        reading.stage = Stage.SIZES;
    }

    private static void compare(World world, Reading reading, ProjectorSite site, int cell) {
        byte state = site.compute(world, cell);
        if (state == ProjectorSite.MISSING || state == ProjectorSite.WRONG) reading.bad++;
        else if (state == ProjectorSite.CORRECT
            && reading.blocks.contains(CoordinatePacker.pack(site.x(cell), site.y(cell), site.z(cell))))
            reading.coverage++;
    }

    private static void settleSize(Reading reading, ProjectorStructure structure) {
        int coverage = reading.coverage, bad = reading.bad;
        reading.coverage = 0;
        reading.bad = 0;
        boolean valid = bad == 0 && structure.failure.isEmpty() && !structure.isEmpty();
        if (valid && (!reading.bestValid || coverage > reading.bestCoverage)) {
            reading.bestSize = structure.size;
            reading.ambiguous = false;
            reading.bestValid = true;
            reading.bestCoverage = coverage;
            reading.bestValue = reading.value;
        } else if (valid && coverage == reading.bestCoverage && structure.size != reading.bestSize) {
            // Machines clamp values past their largest size, so an equal structure is not a second answer.
            reading.ambiguous = true;
        } else if (!reading.bestValid && coverage - bad > reading.bestScore) {
            reading.bestScore = coverage - bad;
            reading.bestValue = reading.value;
        }
        reading.misses = valid ? 0 : reading.misses + 1;
        int last = structure.size < reading.blocks.size() ? MAX_LONG_SIZE_VALUE : MAX_SIZE_VALUE;
        if (reading.value < last && !(reading.bestValid && reading.misses >= MISSES_TO_STOP)) {
            reading.value++;
            return;
        }
        reading.unread |= !reading.bestValid;
        reading.uncertain |= reading.ambiguous;
        reading.channels.put(reading.sizes.get(reading.sizeIndex), reading.bestValue);
        reading.sizeIndex++;
        reading.value = 1;
        reading.misses = 0;
        reading.bestValue = 0;
        reading.bestSize = -1;
        reading.bestCoverage = -1;
        reading.bestScore = Integer.MIN_VALUE;
        reading.bestValid = false;
        reading.ambiguous = false;
    }

    private static void startHatches(Reading reading) {
        reading.stage = Stage.HATCHES;
        reading.read = reading.before.copy();
        reading.read.clearChannels();
        reading.read.clearHatches();
        for (var entry : reading.channels.object2IntEntrySet())
            reading.read.setChannel(entry.getKey(), entry.getIntValue());
    }

    private static void readHatch(World world, Reading reading, ProjectorSite site, int cell) {
        ProjectorStructure.HatchSlot slot = site.structure.slotAt(cell);
        if (slot == null) return;
        int wx = site.x(cell), wy = site.y(cell), wz = site.z(cell);
        if (!world.blockExists(wx, wy, wz) || !(world.getTileEntity(wx, wy, wz) instanceof IGregTechTileEntity tile))
            return;
        int id = tile.getMetaTileID();
        if (slot.accepts(id) && reading.read.setHatch(site.structure.positionOf(cell), id)) reading.hatches++;
    }

    private static void write(EntityPlayerMP owner, Reading reading) {
        ItemStack stack = ProjectorServer.projectorAt(owner, reading.location);
        if (stack == null) return;
        ProjectorServer.writePlans(owner);
        ProjectorPlan plan = ProjectorPlan.read(stack);
        if (plan.machine != reading.machine || plan.dimension != reading.dimension
            || plan.x != reading.x
            || plan.y != reading.y
            || plan.z != reading.z) return;
        plan.merge(reading.before, reading.read);
        if (!stillStands(owner.worldObj, reading) || !plan.write(stack)) {
            ProjectorServer.refuse(owner, "read_failed");
            return;
        }
        WirelessCardInventory.sync(owner, stack);
        owner.addChatMessage(
            new ChatComponentTranslation(
                ProjectorServer.LANG
                    + (reading.unread ? "read_unmatched" : reading.uncertain ? "read_uncertain" : "read_done"),
                describe(reading.channels),
                reading.hatches));
    }

    private static boolean stillStands(World world, Reading reading) {
        if (!world.blockExists(reading.x, reading.y, reading.z)) return false;
        TileEntity tile = world.getTileEntity(reading.x, reading.y, reading.z);
        return ProjectorMachines.controllerId(tile) == reading.machine
            && ProjectorMachines.controllerFacing(tile) == reading.facing;
    }

    private static IChatComponent describe(Object2IntRBTreeMap<String> channels) {
        IChatComponent listed = null;
        for (var entry : channels.object2IntEntrySet()) {
            String key = "gtnl.projector.channel." + entry.getKey();
            IChatComponent part = StatCollector.canTranslate(key) ? new ChatComponentTranslation(key)
                : new ChatComponentText(entry.getKey());
            part.appendText(" " + entry.getIntValue());
            listed = listed == null ? part : new ChatComponentTranslation("gtnl.projector.gui.list", listed, part);
        }
        return listed == null ? new ChatComponentTranslation(ProjectorServer.LANG + "read_none") : listed;
    }
}
