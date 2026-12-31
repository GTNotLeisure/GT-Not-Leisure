package com.science.gtnl.common.projector;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.BlocksToPlace;
import com.gtnewhorizon.structurelib.structure.IStructureElementChain;
import com.gtnewhorizon.structurelib.structure.IStructureElementNoPlacement;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;

import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.util.HatchElementBuilder;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

public class ProjectorHatchProbe {

    private enum Trial {
        OFFERED,
        OTHERS,
        ANY,
        ALL,
        EMPTY
    }

    private final ProjectorSimulation simulation;
    private final ProjectorSimulationWorld world;
    private final AutoPlaceEnvironment placement;
    private final LongArrayList tierSpots = new LongArrayList();
    private final IntArrayList slotSpots = new IntArrayList();
    private final Reference2IntOpenHashMap<IStructureElement<?>> allowedFaces = new Reference2IntOpenHashMap<>();
    private final Int2ObjectOpenHashMap<int[]> automatic = new Int2ObjectOpenHashMap<>();
    private int hint;
    private int spot, atX, atY, atZ;
    private Trial trial;
    private int[] ids, original;
    private int tried;
    private IntArrayList offered, passed;
    private ItemStack casing;
    private Block block;
    private int meta, machineId;
    private ForgeDirection front;

    public ProjectorHatchProbe(ProjectorSimulation simulation) {
        this.simulation = simulation;
        this.world = simulation.world;
        placement = AutoPlaceEnvironment.fromLegacy(simulation.source, simulation.actor, message -> {});
    }

    public boolean findSlots(long deadline) {
        while (spot < simulation.spots.size()) {
            IStructureElement<Object> element = simulation.spots.elements.get(spot);
            if (trial == null) {
                // A probed non-hatch has slot -1.
                int slot = simulation.slotOfElement.getOrDefault(element, -2);
                if (slot != -2) {
                    if (slot >= 0) slotSpots.add(spot);
                    if ((++spot & ProjectorSimulation.CLOCK_MASK) == 0 && System.nanoTime() >= deadline) return false;
                    continue;
                }
                begin(element, simulation.spots.positions.getLong(spot));
            }
            if (trial != null && !tryHatches(element, deadline)) return false;
            int slot = settle(element);
            simulation.slotOfElement.put(element, slot);
            if (slot >= 0) slotSpots.add(spot);
            trial = null;
            spot++;
            if (System.nanoTime() >= deadline) return false;
        }
        return true;
    }

    private void begin(IStructureElement<Object> element, long position) {
        atX = ProjectorPlan.unpackA(position);
        atY = ProjectorPlan.unpackB(position);
        atZ = ProjectorPlan.unpackC(position);
        offered = new IntArrayList();
        passed = new IntArrayList();
        casing = null;
        tried = 0;
        original = null;
        HatchElementBuilder<?> builder = builderOf(element, Collections.newSetFromMap(new IdentityHashMap<>()));
        hint = builder == null ? 0 : builder.getHint();
        if (builder != null && !builder.getDisallowedDirection()
            .isEmpty()) {
            int mask = 0;
            // HatchElementBuilder uses ABC directions, with the vertical axis reversed before rotation.
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (builder.getDisallowedDirection()
                    .contains(side)) continue;
                mask |= simulation.canonical.getWorldDirection(side.offsetY == 0 ? side : side.getOpposite()).flag;
            }
            if (mask != 0) allowedFaces.put(element, mask);
        }
        // Hatch filters only accept kinds the machine still lacks, and earlier probes registered hatches with it.
        simulation.clearHatches();
        BlocksToPlace blocks;
        try {
            blocks = element.getBlocksToPlace(simulation.machine, world, atX, atY, atZ, simulation.trigger, placement);
        } catch (RuntimeException e) {
            return;
        }
        if (blocks == null) {
            if (!world.isAirBlock(atX, atY, atZ) || simulation.checks(element, atX, atY, atZ)) return;
            trial = Trial.EMPTY;
            ids = ProjectorMachines.hatches();
            return;
        }
        Predicate<ItemStack> predicate = blocks.getPredicate();
        for (int id : ProjectorMachines.hatches()) {
            if (accepts(predicate, ProjectorMachines.stackOf(id))) offered.add(id);
        }
        if (blocks.getStacks() != null) {
            for (ItemStack stack : blocks.getStacks()) {
                if (stack != null && !ProjectorMachines.isHatch(ProjectorMachines.idOf(stack))) {
                    casing = stack.copy();
                    break;
                }
            }
        }
        block = world.getBlock(atX, atY, atZ);
        meta = world.getBlockMetadata(atX, atY, atZ);
        TileEntity tile = world.getTileEntity(atX, atY, atZ);
        machineId = tile instanceof IGregTechTileEntity machine ? machine.getMetaTileID() : 0;
        front = tile instanceof IGregTechTileEntity machine ? machine.getFrontFacing() : null;
        if (offered.isEmpty()) {
            if (block == Blocks.air || tile != null) return;
            trial = Trial.ANY;
            ids = ProjectorMachines.probeHatches(ProjectorPlan.DEFAULT_HATCH_TIER);
        } else if (tile == null || tile instanceof IGregTechTileEntity) {
            trial = Trial.OFFERED;
            ids = offered.toIntArray();
            if (builder != null && simulation.trigger.stackSize < ProjectorPlan.MAX_MASTER) addManualTiers(element);
        }
    }

    // A series may start above the survival trigger tier. Keep the original roles and automatic choices,
    // but let the builder and the element check decide which implementations can fill those roles.
    private void addManualTiers(IStructureElement<Object> element) {
        Set<Object> roles = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int id : ids) roles.add(role(id));
        Predicate<ItemStack> filter = null;
        IntArrayList extra = new IntArrayList();
        int next = 0;
        for (int id : ProjectorMachines.hatches()) {
            if (next < ids.length && ids[next] == id) {
                next++;
                continue;
            }
            if (ProjectorMachines.tier(id) <= simulation.trigger.stackSize || !roles.contains(role(id))) continue;
            if (filter == null) {
                filter = manualFilter(element);
                if (filter == null) return;
            }
            if (accepts(filter, ProjectorMachines.stackOf(id))) extra.add(id);
        }
        if (extra.isEmpty()) return;
        original = ids;
        extra.addAll(offered);
        ids = extra.toIntArray();
        Arrays.sort(ids);
    }

    private static Object role(int id) {
        HatchElement kind = ProjectorMachines.kindOf(id);
        return kind != null ? kind
            : ProjectorMachines.prototype(id)
                .getClass();
    }

    private Predicate<ItemStack> manualFilter(IStructureElement<Object> element) {
        ItemStack trigger = simulation.trigger;
        ItemStack probe = trigger.copy();
        // Pin inherited subchannels (e.g. glass tier) before varying the master count.
        for (String channel : simulation.channels) {
            ChannelDataAccessor.setChannelData(probe, channel, ChannelDataAccessor.getChannelData(trigger, channel));
        }
        probe.stackSize = ProjectorPlan.MAX_MASTER;
        try {
            BlocksToPlace blocks = element.getBlocksToPlace(simulation.machine, world, atX, atY, atZ, probe, placement);
            return blocks == null ? null : blocks.getPredicate();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean tryHatches(IStructureElement<Object> element, long deadline) {
        while (tried < ids.length || othersNext(element)) {
            int id = ids[tried++];
            if (trial == Trial.EMPTY) {
                simulation.placeMachine(id, atX, atY, atZ);
                simulation.clearHatches();
                if (simulation.checks(element, atX, atY, atZ)) passed.add(id);
                world.setBlockToAir(atX, atY, atZ);
            } else {
                world.setBlockToAir(atX, atY, atZ);
                simulation.placeMachine(id, atX, atY, atZ);
                simulation.clearHatches();
                if (simulation.checks(element, atX, atY, atZ)) {
                    if (trial == Trial.ANY || trial == Trial.OTHERS) {
                        passed.clear();
                        trial = Trial.ALL;
                        ids = ProjectorMachines.hatches();
                        tried = 0;
                    } else passed.add(id);
                }
            }
            if (System.nanoTime() >= deadline) return false;
        }
        if (trial == Trial.EMPTY) return true;
        world.setBlockToAir(atX, atY, atZ);
        if (machineId > 0) {
            simulation.placeMachine(machineId, atX, atY, atZ);
            if (world.getTileEntity(atX, atY, atZ) instanceof IGregTechTileEntity restored)
                restored.setFrontFacing(front);
        } else if (block != Blocks.air) world.setBlock(atX, atY, atZ, block, meta, 2);
        return true;
    }

    private boolean othersNext(IStructureElement<?> element) {
        if (trial != Trial.OFFERED || !takesUnnamed(element)) return false;
        trial = Trial.OTHERS;
        tried = 0;
        ids = Arrays.stream(ProjectorMachines.probeHatches(ProjectorPlan.DEFAULT_HATCH_TIER))
            .filter(id -> !offered.contains(id))
            .toArray();
        return ids.length > 0;
    }

    // GT's old hatch adders cannot place anything, so they do not name the hatches they take either.
    private static boolean takesUnnamed(IStructureElement<?> element) {
        if (!(element instanceof IStructureElementChain<?>chain))
            return element instanceof IStructureElementNoPlacement;
        for (IStructureElement<?> child : chain.fallbacks()) if (takesUnnamed(child)) return true;
        return false;
    }

    private int settle(IStructureElement<Object> element) {
        // Adders that keep their hatch in a field of their own refuse every later one; keep the filter's list then.
        IntArrayList accepted = passed.isEmpty() ? offered : passed;
        if (accepted.isEmpty()) return -1;
        List<String> spotKinds = simulation.describe(element);
        IntArrayList allowed = new IntArrayList(accepted.size());
        for (int id : accepted) {
            if (ProjectorMachines.allowedAt(id, spotKinds, simulation.machine)) allowed.add(id);
        }
        if (allowed.isEmpty()) return -1;
        if (original != null && trial != Trial.ALL) {
            int[] defaults = allowed.intStream()
                .filter(id -> Arrays.binarySearch(original, id) >= 0)
                .toArray();
            if (defaults.length == 0) return -1;
            automatic.put(simulation.hatchSlots.size(), defaults);
        }
        simulation.hatchSlots.add(HatchSlot.of(allowed.toIntArray(), accepted.toIntArray(), casing, hint));
        return simulation.hatchSlots.size() - 1;
    }

    public int allowedFaces(int x, int y, int z) {
        return allowedFaces.getOrDefault(simulation.spots.at(x, y, z), -1);
    }

    private static HatchElementBuilder<?> builderOf(IStructureElement<?> element, Set<IStructureElement<?>> visited) {
        if (!visited.add(element)) return null;
        if (element instanceof IStructureElementChain<?>chain) {
            for (IStructureElement<?> child : chain.fallbacks()) {
                HatchElementBuilder<?> found = builderOf(child, visited);
                if (found != null) return found;
            }
            return null;
        }
        for (Field field : element.getClass()
            .getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            Class<?> type = field.getType();
            if (type != HatchElementBuilder.class && !IStructureElement.class.isAssignableFrom(type)) continue;
            try {
                field.setAccessible(true);
                Object value = field.get(element);
                if (value instanceof HatchElementBuilder<?>builder) return builder;
                if (value instanceof IStructureElement<?>nested) {
                    HatchElementBuilder<?> found = builderOf(nested, visited);
                    if (found != null) return found;
                }
            } catch (IllegalAccessException ignored) {}
        }
        return null;
    }

    public boolean fillHatchOnlySpots(long deadline) {
        return simulation.pass(slotSpots.size(), this::fillSpot, deadline);
    }

    private boolean fillSpot(int index) {
        int spot = slotSpots.getInt(index);
        IStructureElement<Object> element = simulation.spots.elements.get(spot);
        int slot = simulation.slotOfElement.getInt(element);
        long position = simulation.spots.positions.getLong(spot);
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        if (!world.isAirBlock(x, y, z) || simulation.checks(element, x, y, z)) return false;
        simulation.placeMachine(preferred(slot, simulation.settings.hatchTier()), x, y, z);
        return true;
    }

    private int preferred(int slot, int tier) {
        int[] candidates = automatic.getOrDefault(
            slot,
            simulation.hatchSlots.get(slot)
                .candidates());
        int best = candidates[0];
        for (int id : candidates) if (ProjectorMachines.compareHatches(id, best, tier) < 0) best = id;
        return best;
    }

    public boolean replaceHatchesWithCasings(long deadline) {
        return simulation.pass(slotSpots.size(), this::showCasing, deadline);
    }

    private boolean showCasing(int index) {
        int spot = slotSpots.getInt(index);
        int slot = simulation.slotOfElement.getInt(simulation.spots.elements.get(spot));
        HatchSlot kind = simulation.hatchSlots.get(slot);
        long position = simulation.spots.positions.getLong(spot);
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        if (!(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)
            || !ProjectorMachines.isHatch(tile.getMetaTileID())) return false;
        if (kind.casing() == null) {
            int chosen = simulation.settings.hatches()
                .get(simulation.relativePosition(x, y, z));
            if (!kind.accepts(chosen)) tierSpots.add(position);
            return false;
        }
        world.setBlockToAir(x, y, z);
        simulation.place(kind.casing(), x, y, z);
        return true;
    }

    public boolean placeTier(int tier) {
        boolean changed = false;
        int[] wanted = new int[simulation.hatchSlots.size()];
        for (long position : tierSpots) {
            int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
                z = ProjectorPlan.unpackC(position);
            int slot = simulation.slotOfElement.getInt(simulation.spots.at(x, y, z));
            if (wanted[slot] == 0) wanted[slot] = preferred(slot, tier);
            if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                && tile.getMetaTileID() == wanted[slot]) continue;
            world.setBlockToAir(x, y, z);
            simulation.placeMachine(wanted[slot], x, y, z);
            changed = true;
        }
        return changed;
    }

    private static boolean accepts(Predicate<ItemStack> predicate, ItemStack stack) {
        try {
            return stack != null && predicate.test(stack);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
