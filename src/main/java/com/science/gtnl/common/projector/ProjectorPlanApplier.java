package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import com.gtnewhorizon.gtnhlib.util.map.ItemStackMap;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.Material;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntLists;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap;

public class ProjectorPlanApplier {

    private final ProjectorSimulation simulation;
    private final ProjectorSimulationWorld world;
    private final int[] relative = new int[3];
    private Map<IStructureElement<Object>, Replacement> replacements;
    private LongOpenHashSet selectedCells;
    private Map.Entry<Long, String>[] cellChoices;
    private Long2IntOpenHashMap hatches;
    private long[] hatchSpots;
    private LongArrayList optional, cells;
    private List<List<Chunk>> rows;
    private int merged;
    private Kind last;
    private final Map<IStructureElement<Object>, Kind> kinds = new IdentityHashMap<>();
    private ItemStackMap<Tally> totals;
    private final Map<Block, Int2ObjectOpenHashMap<Tally>> tallies = new IdentityHashMap<>();
    private ProjectorStructure structure;

    // A selected air position has a replacement with no stack. Unknown keys have no replacement.
    private record Replacement(ItemStack stack) {

        private static Replacement resolve(Choice choice, String key) {
            if (key == null) return null;
            if (ProjectorPlan.AIR.equals(key)) return choice.air() ? new Replacement(null) : null;
            ItemStack stack = choice.find(key);
            return stack == null ? null : new Replacement(stack);
        }
    }

    private static class Kind {

        private final IStructureElement<Object> element;
        private final int slot, choice;
        private final boolean overridden;
        // Zero is untested, positive accepts all metadata, negative requires an exact match.
        private final Reference2ByteOpenHashMap<Block> anyMeta = new Reference2ByteOpenHashMap<>(2);

        private Kind(IStructureElement<Object> element, int slot, int choice, boolean overridden) {
            this.element = element;
            this.slot = slot;
            this.choice = choice;
            this.overridden = overridden;
        }
    }

    public ProjectorPlanApplier(ProjectorSimulation simulation) {
        this.simulation = simulation;
        this.world = simulation.world;
    }

    public boolean applyChoices(long deadline) {
        Map<String, String> selected = simulation.settings.choices();
        if (selected.isEmpty()) return true;
        if (replacements == null) {
            replacements = new IdentityHashMap<>();
            simulation.choiceOfElement.forEach((element, index) -> {
                Choice choice = simulation.choices.get(index);
                if (choice.channel() != null) return;
                Replacement replacement = Replacement.resolve(choice, selected.get(choice.key()));
                if (replacement != null) replacements.put(element, replacement);
            });
        }
        return replacements.isEmpty() || simulation.pass(simulation.spots.size(), this::applyChoice, deadline);
    }

    private boolean applyChoice(int index) {
        Replacement replacement = replacements.get(simulation.spots.elements.get(index));
        if (replacement == null) return false;
        replace(replacement.stack(), simulation.spots.positions.getLong(index));
        return true;
    }

    @SuppressWarnings("unchecked")
    public boolean applyCellChoices(long deadline) {
        if (simulation.settings.cellChoices()
            .isEmpty()) return true;
        if (cellChoices == null) {
            cellChoices = simulation.settings.cellChoices()
                .entrySet()
                .toArray(new Map.Entry[0]);
            selectedCells = new LongOpenHashSet(cellChoices.length);
        }
        return simulation.pass(cellChoices.length, index -> {
            Map.Entry<Long, String> entry = cellChoices[index];
            long position = toWorld(entry.getKey());
            Choice choice = simulation.choiceFor(simulation.spots.at(position));
            if (choice != null) {
                Replacement replacement = Replacement.resolve(choice, entry.getValue());
                if (replacement != null && replace(replacement.stack(), position)) selectedCells.add(position);
            }
            return true;
        }, deadline);
    }

    private boolean replace(ItemStack target, long position) {
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        Block current = world.getBlock(x, y, z);
        if (current == Blocks.air && target == null) return true;
        int meta = world.getBlockMetadata(x, y, z);
        if (current.hasTileEntity(meta)) {
            if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity) return false;
        } else if (target != null && !target.hasTagCompound()
            && Block.getBlockFromItem(target.getItem()) == current
            && ProjectorStructure.damageOf(world, current, meta, x, y, z) == target.getItemDamage()) {
                // An explicit choice can pin the default variant without rebuilding it or notifying its neighbours.
                return true;
            }
        if (current != Blocks.air) world.setBlockToAir(x, y, z);
        if (target == null ? world.getBlock(x, y, z) == Blocks.air
            : simulation.place(target, x, y, z) && world.getBlock(x, y, z) != Blocks.air) return true;
        simulation.failure = "gtnl.projector.failure.choice";
        return false;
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
        IStructureElement<Object> element = simulation.spots.at(position);
        int slot = simulation.slotOfElement.getOrDefault(element, -1);
        int id = hatches.get(position);
        if (slot < 0 || !simulation.hatchSlots.get(slot)
            .accepts(id)) return false;
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        world.setBlockToAir(x, y, z);
        simulation.placeMachine(id, x, y, z);
        // The check gives the hatch the texture of its casing. Nothing else does that for a machine that is not
        // checked.
        if (simulation.isTooBig()) simulation.checks(element, x, y, z);
        return true;
    }

    private long toWorld(long cell) {
        simulation.canonical.getWorldOffset(
            new int[] { ProjectorPlan.unpackA(cell), ProjectorPlan.unpackB(cell), ProjectorPlan.unpackC(cell) },
            relative);
        return ProjectorPlan.pack(
            relative[0] + ProjectorSimulation.CONTROLLER_X,
            relative[1] + simulation.controllerY,
            relative[2] + ProjectorSimulation.CONTROLLER_Z);
    }

    public ProjectorStructure collect(long deadline) {
        if (structure == null) {
            if (optional == null) {
                simulation.emptyCells.clear();
                optional = new LongArrayList();
                Arrays.fill(simulation.bounds, 0, 3, Integer.MAX_VALUE);
                Arrays.fill(simulation.bounds, 3, 6, Integer.MIN_VALUE);
            }
            if (rows == null) {
                if (!simulation.pass(simulation.spots.size(), this::findEmpty, deadline)) return null;
                optional.sort(null);
                rows = rows(world.chunks());
                cells = new LongArrayList(world.placed + optional.size());
            }
            if (!simulation.pass(rows.size() * 16, this::findBlocks, deadline)) return null;
            mergeUntil(Long.MAX_VALUE);
            finishBounds();
            totals = new ItemStackMap<>(false);
            structure = new ProjectorStructure(simulation, cells.size());
        }
        if (!simulation.pass(cells.size(), this::read, deadline)) return null;
        world.dropRemovedTileEntities();
        List<Material> materials = new ArrayList<>();
        for (Tally tally : totals.values())
            materials.add(new Material(tally.stack, IntLists.unmodifiable(tally.cells)));
        materials.sort((first, second) -> Integer.compare(second.count(), first.count()));
        structure.materials = materials;
        return structure;
    }

    private boolean findEmpty(int index) {
        long position = simulation.spots.positions.getLong(index);
        if (!simulation.airSpots.get(index) && !world.isTouched(position)) return false;
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        if (!world.isAirBlock(x, y, z)) return false;
        IStructureElement<Object> element = simulation.spots.elements.get(index);
        boolean empty = simulation.checks(element, x, y, z);
        if (empty && simulation.choiceFor(element) == null) {
            simulation.emptyCells.add(simulation.relativePosition(x, y, z));
        } else if (empty) {
            optional.add(position);
        } else if (simulation.slotOfElement.getOrDefault(element, -1) >= 0) {
            optional.add(position);
        }
        return false;
    }

    private static List<List<Chunk>> rows(List<Chunk> chunks) {
        chunks.sort(Comparator.comparingLong(chunk -> ProjectorPlan.pack(chunk.xPosition, 0, chunk.zPosition)));
        List<List<Chunk>> rows = new ArrayList<>();
        for (Chunk chunk : chunks) {
            if (rows.isEmpty() || rows.get(rows.size() - 1)
                .get(0).xPosition != chunk.xPosition) rows.add(new ArrayList<>());
            rows.get(rows.size() - 1)
                .add(chunk);
        }
        return rows;
    }

    // One plane of blocks with the same x, from low to high packed positions, so that nothing has to be sorted.
    private boolean findBlocks(int plane) {
        List<Chunk> row = rows.get(plane >> 4);
        int x = plane & 15;
        for (int cube = 0; cube < 16; cube++) {
            boolean empty = true;
            for (int i = 0; empty && i < row.size(); i++) empty = isEmpty(row.get(i), cube);
            if (empty) continue;
            for (int y = 0; y < 16; y++) {
                for (int i = 0; i < row.size(); i++) {
                    Chunk chunk = row.get(i);
                    if (isEmpty(chunk, cube)) continue;
                    ExtendedBlockStorage storage = chunk.getBlockStorageArray()[cube];
                    long first = ProjectorPlan.pack(chunk.xPosition << 4 | x, cube << 4 | y, chunk.zPosition << 4);
                    for (int z = 0; z < 16; z++) {
                        if (storage.getBlockByExtId(x, y, z) == Blocks.air) continue;
                        mergeUntil(first | z);
                        cells.add(first | z);
                        include(chunk.xPosition << 4 | x, cube << 4 | y, chunk.zPosition << 4 | z);
                    }
                }
            }
        }
        return true;
    }

    private static boolean isEmpty(Chunk chunk, int cube) {
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[cube];
        return storage == null || storage.isEmpty();
    }

    private void mergeUntil(long position) {
        while (merged < optional.size() && optional.getLong(merged) < position) {
            long cell = optional.getLong(merged++);
            cells.add(cell);
            include(ProjectorPlan.unpackA(cell), ProjectorPlan.unpackB(cell), ProjectorPlan.unpackC(cell));
        }
    }

    private void include(int x, int y, int z) {
        int[] bounds = simulation.bounds;
        bounds[0] = Math.min(bounds[0], x);
        bounds[1] = Math.min(bounds[1], y);
        bounds[2] = Math.min(bounds[2], z);
        bounds[3] = Math.max(bounds[3], x);
        bounds[4] = Math.max(bounds[4], y);
        bounds[5] = Math.max(bounds[5], z);
    }

    // ExtendedFacing only permutes and reverses axes, so two opposite corners give all six limits.
    private void finishBounds() {
        int[] bounds = simulation.bounds;
        if (cells.isEmpty()) {
            Arrays.fill(bounds, 0);
            return;
        }
        int[] first = new int[3];
        simulation.relative(bounds[0], bounds[1], bounds[2], first);
        simulation.relative(bounds[3], bounds[4], bounds[5], relative);
        for (int axis = 0; axis < 3; axis++) {
            bounds[axis] = Math.min(first[axis], relative[axis]);
            bounds[axis + 3] = Math.max(first[axis], relative[axis]);
        }
    }

    private boolean read(int index) {
        long cell = cells.getLong(index);
        int x = ProjectorPlan.unpackA(cell), y = ProjectorPlan.unpackB(cell), z = ProjectorPlan.unpackC(cell);
        simulation.relative(x, y, z, relative);
        Block block = world.getBlock(x, y, z);
        Kind kind = kindOf(simulation.spots.at(x, y, z));
        // A machine check can paint its tank even before the machine has all its hatches.
        if (kind != null && kind.choice >= 0
            && ProjectorFluids.isDisplay(simulation.choices.get(kind.choice))
            && ProjectorFluids.isDisplay(block, world.getTileEntity(x, y, z))) {
            world.setBlock(x, y, z, Blocks.air, 0, 2);
            block = Blocks.air;
        }
        if (simulation.settings.machine() >= ProjectorContainers.FIRST_ID) {
            Block material = ProjectorContainers.survivalBlock(simulation.settings.machine(), block);
            if (material != block) {
                world.setBlock(x, y, z, material, 0, 2);
                block = material;
            }
        }
        int meta = world.getBlockMetadata(x, y, z), id = 0, front = -1;
        boolean hasTile = block.hasTileEntity(meta);
        if (hasTile && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile) {
            id = tile.getMetaTileID();
            if (id > 0) front = tile.getFrontFacing()
                .ordinal();
        }
        Tally tally = id > 0 || block == Blocks.air ? null
            : tallies.computeIfAbsent(block, key -> new Int2ObjectOpenHashMap<>())
                .get(ProjectorStructure.damageOf(world, block, meta, x, y, z));
        ItemStack item = tally != null ? tally.stack
            : id > 0 ? ProjectorMachines.stackOf(id)
                : block == Blocks.air ? null : simulation.itemOf(block, meta, x, y, z);
        if (tally == null && item != null && StructurePlaceLayers.of(item.getItem()) != StructurePlaceLayers.FLUID) {
            tally = totals.computeIfAbsent(item, Tally::new);
            item = tally.stack;
            if (id == 0) tallies.get(block)
                .put(item.getItemDamage(), tally);
        }
        if (tally != null) tally.cells.add(index);
        int shownMeta = meta;
        boolean probed = false;
        if (kind != null && block != Blocks.air && !hasTile) {
            byte any = kind.anyMeta.getByte(block);
            if (any == 0) {
                any = (byte) (acceptsAnyMeta(kind, x, y, z, meta) ? 1 : -1);
                kind.anyMeta.put(block, any);
                probed = true;
            }
            if (any > 0) shownMeta = ProjectorStructure.ANY_META;
        }
        boolean overridden = kind != null && kind.choice >= 0
            && (kind.overridden || selectedCells != null && selectedCells.contains(cell));
        structure.stand(index, x, y, z);
        structure.set(
            index,
            relative[0],
            relative[1],
            relative[2],
            block,
            shownMeta,
            meta,
            id,
            front,
            kind == null ? -1 : kind.slot,
            kind == null ? -1 : kind.choice,
            item,
            overridden);
        return probed;
    }

    private Kind kindOf(IStructureElement<Object> element) {
        if (element == null) return null;
        if (last == null || last.element != element) last = kinds.computeIfAbsent(
            element,
            key -> new Kind(
                key,
                simulation.slotOfElement.getOrDefault(key, -1),
                simulation.choiceOfElement.getOrDefault(key, -1),
                replacements != null && replacements.containsKey(key)));
        return last;
    }

    private boolean acceptsAnyMeta(Kind kind, int x, int y, int z, int meta) {
        boolean any = true;
        for (int other = 0; any && other < 16; other++) {
            if (other == meta) continue;
            world.setBlockMetadataWithNotify(x, y, z, other, 2);
            any = simulation.checks(kind.element, x, y, z);
        }
        world.setBlockMetadataWithNotify(x, y, z, meta, 2);
        return any;
    }

    private static class Tally {

        private final ItemStack stack;
        private final IntArrayList cells = new IntArrayList();

        private Tally(ItemStack stack) {
            this.stack = stack;
        }
    }
}
