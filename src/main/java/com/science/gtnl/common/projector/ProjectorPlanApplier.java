package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;

import com.gtnewhorizon.gtnhlib.util.map.ItemStackMap;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.Material;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

public class ProjectorPlanApplier {

    private final ProjectorSimulation simulation;
    private final ProjectorSimulationWorld world;
    private final Map<IStructureElement<Object>, Boolean> anyMeta = new IdentityHashMap<>();
    private final int[] relative = new int[3];
    private Map.Entry<Long, String>[] cellChoices;
    private Long2IntOpenHashMap hatches;
    private long[] hatchSpots;
    private LongArrayList optional;
    private long[] cells;
    private boolean measured;
    private ItemStackMap<Tally> totals;
    private ProjectorStructure structure;

    public ProjectorPlanApplier(ProjectorSimulation simulation) {
        this.simulation = simulation;
        this.world = simulation.world;
    }

    public boolean applyChoices(long deadline) {
        return simulation.settings.choices()
            .isEmpty() || simulation.pass(simulation.spots.length, this::applyChoice, deadline);
    }

    private boolean applyChoice(int index) {
        Choice choice = simulation.choiceFor(simulation.spotElements.get(index));
        String key = choice == null ? null
            : simulation.settings.choices()
                .get(choice.key());
        if (key == null) return false;
        replace(choice, key, simulation.spots[index]);
        return true;
    }

    @SuppressWarnings("unchecked")
    public boolean applyCellChoices(long deadline) {
        if (cellChoices == null) cellChoices = simulation.settings.cellChoices()
            .entrySet()
            .toArray(new Map.Entry[0]);
        return simulation.pass(cellChoices.length, index -> {
            Map.Entry<Long, String> entry = cellChoices[index];
            long position = toWorld(entry.getKey());
            Choice choice = simulation.choiceFor(simulation.elements.get(position));
            if (choice != null) replace(choice, entry.getValue(), position);
            return true;
        }, deadline);
    }

    private void replace(Choice choice, String key, long position) {
        ItemStack target = choice.find(key);
        if (target == null && !(choice.air() && ProjectorPlan.AIR.equals(key))) return;
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity) return;
        world.setBlockToAir(x, y, z);
        if (target != null) simulation.place(target, x, y, z);
    }

    public boolean applyHatches(long deadline) {
        if (hatches == null) {
            hatches = new Long2IntOpenHashMap();
            for (Long2IntMap.Entry entry : simulation.settings.hatches()
                .long2IntEntrySet()) hatches.put(toWorld(entry.getLongKey()), entry.getIntValue());
            hatchSpots = hatches.keySet()
                .toLongArray();
            Arrays.sort(hatchSpots);
        }
        return simulation.pass(hatchSpots.length, this::applyHatch, deadline);
    }

    private boolean applyHatch(int index) {
        long position = hatchSpots[index];
        IStructureElement<Object> element = simulation.elements.get(position);
        Integer slot = element == null ? null : simulation.slotOfElement.get(element);
        int id = hatches.get(position);
        if (slot == null || slot < 0
            || !simulation.hatchSlots.get(slot)
                .accepts(id))
            return false;
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        world.setBlockToAir(x, y, z);
        simulation.placeMachine(id, x, y, z);
        return true;
    }

    private long toWorld(long cell) {
        simulation.canonical.getWorldOffset(
            new int[] { ProjectorPlan.unpackA(cell), ProjectorPlan.unpackB(cell), ProjectorPlan.unpackC(cell) },
            relative);
        return ProjectorPlan.pack(
            relative[0] + ProjectorSimulation.CONTROLLER_X,
            relative[1] + ProjectorSimulation.CONTROLLER_Y,
            relative[2] + ProjectorSimulation.CONTROLLER_Z);
    }

    public ProjectorStructure collect(long deadline) {
        if (cells == null) {
            if (optional == null) {
                world.dropRemovedTileEntities();
                simulation.emptyCells.clear();
                optional = new LongArrayList();
            }
            if (!simulation.pass(simulation.spots.length, this::findEmpty, deadline)) return null;
            optional.addAll(world.positions);
            cells = optional.toLongArray();
            Arrays.sort(cells);
            int[] bounds = simulation.bounds;
            Arrays.fill(bounds, 0, 3, Integer.MAX_VALUE);
            Arrays.fill(bounds, 3, 6, Integer.MIN_VALUE);
        }
        if (!measured) {
            if (!simulation.pass(cells.length, this::measure, deadline)) return null;
            if (cells.length == 0) Arrays.fill(simulation.bounds, 0);
            measured = true;
            totals = new ItemStackMap<>(false);
            structure = new ProjectorStructure(simulation, cells.length);
        }
        if (!simulation.pass(cells.length, this::read, deadline)) return null;
        List<Material> materials = new ArrayList<>();
        for (Tally tally : totals.values()) materials.add(new Material(tally.stack, tally.count));
        materials.sort((first, second) -> Integer.compare(second.count(), first.count()));
        structure.materials = materials;
        return structure;
    }

    private boolean findEmpty(int index) {
        long position = simulation.spots[index];
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        if (!world.isAirBlock(x, y, z)) return false;
        IStructureElement<Object> element = simulation.spotElements.get(index);
        boolean empty = simulation.checks(element, x, y, z);
        if (empty && simulation.choiceFor(element) == null) {
            simulation.emptyCells.add(simulation.relativePosition(x, y, z));
        } else if (empty) {
            optional.add(position);
        } else {
            Integer slot = simulation.slotOfElement.get(element);
            if (slot != null && slot >= 0) optional.add(position);
        }
        return false;
    }

    private boolean measure(int index) {
        long cell = cells[index];
        simulation
            .relative(ProjectorPlan.unpackA(cell), ProjectorPlan.unpackB(cell), ProjectorPlan.unpackC(cell), relative);
        int[] bounds = simulation.bounds;
        for (int axis = 0; axis < 3; axis++) {
            bounds[axis] = Math.min(bounds[axis], relative[axis]);
            bounds[axis + 3] = Math.max(bounds[axis + 3], relative[axis]);
        }
        return false;
    }

    private boolean read(int index) {
        long cell = cells[index];
        int x = ProjectorPlan.unpackA(cell), y = ProjectorPlan.unpackB(cell), z = ProjectorPlan.unpackC(cell);
        simulation.relative(x, y, z, relative);
        Block block = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z), id = 0, front = -1;
        if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile) {
            id = tile.getMetaTileID();
            if (id > 0) front = tile.getFrontFacing()
                .ordinal();
        }
        IStructureElement<Object> element = simulation.elements.get(cell);
        Integer slot = element == null ? null : simulation.slotOfElement.get(element);
        Integer choice = element == null ? null : simulation.choiceOfElement.get(element);
        ItemStack item = id > 0 ? ProjectorMachines.stackOf(id)
            : block == Blocks.air ? null : simulation.itemOf(block, meta, x, y, z);
        if (item != null && StructurePlaceLayers.of(item.getItem()) != StructurePlaceLayers.FLUID) {
            Tally tally = totals.computeIfAbsent(item, Tally::new);
            tally.count++;
            item = tally.stack;
        }
        int known = anyMeta.size();
        int shownMeta = id == 0 && element != null && block != Blocks.air && acceptsAnyMeta(element, x, y, z)
            ? ProjectorStructure.ANY_META
            : meta;
        structure.set(
            index,
            relative[0],
            relative[1],
            relative[2],
            block,
            shownMeta,
            id,
            front,
            slot == null ? -1 : slot,
            choice == null ? -1 : choice,
            item);
        return anyMeta.size() != known;
    }

    private boolean acceptsAnyMeta(IStructureElement<Object> element, int x, int y, int z) {
        Boolean known = anyMeta.get(element);
        if (known != null) return known;
        int meta = world.getBlockMetadata(x, y, z);
        boolean any = world.getTileEntity(x, y, z) == null;
        for (int other = 0; any && other < 16; other++) {
            if (other == meta) continue;
            world.setBlockMetadataWithNotify(x, y, z, other, 2);
            any = simulation.checks(element, x, y, z);
        }
        world.setBlockMetadataWithNotify(x, y, z, meta, 2);
        anyMeta.put(element, any);
        return any;
    }

    private static class Tally {

        private final ItemStack stack;
        private int count;

        private Tally(ItemStack stack) {
            this.stack = stack;
        }
    }
}
