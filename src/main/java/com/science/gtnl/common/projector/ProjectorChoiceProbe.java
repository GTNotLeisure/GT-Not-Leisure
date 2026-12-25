package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.ChannelDescription;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.BlocksToPlace;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongArrayList;

public class ProjectorChoiceProbe {

    public static final int MAX_OPTIONS = 64, MAX_CHANNEL_PROBE = 64, CHANNEL_PROBE_MISSES = 4;
    private static final int MAX_BASES = 16;

    private final ProjectorSimulation simulation;
    private final ProjectorSimulationWorld world;
    private final Map<IStructureElement<Object>, Kind> kinds = new IdentityHashMap<>();
    private final List<Kind> order = new ArrayList<>();
    private final AutoPlaceEnvironment placement;
    private Kind last;
    private boolean started, scanned;

    /** An element with the first position it was found at, and the first of every other block there. */
    private static class Kind {

        private final IStructureElement<Object> element;
        private final long any;
        private final List<Block> blocks = new ArrayList<>();
        private final IntArrayList metas = new IntArrayList();
        private final LongArrayList accepted = new LongArrayList(), refused = new LongArrayList();
        private Block lastBlock;
        private int lastMeta;
        private boolean empty;

        private Kind(IStructureElement<Object> element, long any) {
            this.element = element;
            this.any = any;
        }

        private boolean isNew(Block block, int meta) {
            if (block == lastBlock && meta == lastMeta) return false;
            lastBlock = block;
            lastMeta = meta;
            for (int i = 0; i < blocks.size(); i++) {
                if (blocks.get(i) == block && metas.getInt(i) == meta) return false;
            }
            if (blocks.size() >= MAX_BASES) return false;
            blocks.add(block);
            metas.add(meta);
            return true;
        }
    }

    public ProjectorChoiceProbe(ProjectorSimulation simulation) {
        this.simulation = simulation;
        this.world = simulation.world;
        placement = AutoPlaceEnvironment.fromLegacy(simulation.source, simulation.actor, message -> {});
    }

    public boolean findChoices(long deadline) {
        if (!started) {
            started = true;
            simulation.airSpots.clear();
            world.trackChanges(true);
        }
        if (!scanned) scanned = simulation.pass(simulation.spots.size(), this::scan, deadline);
        return scanned && simulation.pass(order.size(), this::find, deadline);
    }

    private boolean scan(int index) {
        IStructureElement<Object> element = simulation.spots.elements.get(index);
        long position = simulation.spots.positions.getLong(index);
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        if (last == null || last.element != element) {
            last = kinds.get(element);
            if (last == null) {
                last = new Kind(element, position);
                kinds.put(element, last);
                order.add(last);
            }
        }
        Block block = world.getBlock(x, y, z);
        if (block.isAir(world, x, y, z)) {
            simulation.airSpots.set(index);
            if (simulation.checks(element, x, y, z)) last.empty = true;
        } else if (last.isNew(block, world.getBlockMetadata(x, y, z))
            && !(world.getTileEntity(x, y, z) instanceof IGregTechTileEntity)) {
                // Where two pieces overlap, a block may stand that belongs to the other one.
                (simulation.checks(element, x, y, z) ? last.accepted : last.refused).add(position);
            }
        return false;
    }

    private boolean find(int index) {
        Kind kind = order.get(index);
        Choice choice = choiceOf(kind);
        if (choice != null) {
            simulation.choiceOfElement.put(kind.element, simulation.choices.size());
            simulation.choices.add(choice);
        }
        return true;
    }

    private Choice choiceOf(Kind kind) {
        IStructureElement<Object> element = kind.element;
        int x = ProjectorPlan.unpackA(kind.any), y = ProjectorPlan.unpackB(kind.any),
            z = ProjectorPlan.unpackC(kind.any);
        boolean air = kind.empty;
        ItemStack base = null;
        for (long position : kind.accepted.isEmpty() ? kind.refused : kind.accepted) {
            ItemStack item = itemAt(position);
            // An element may take one coil and casings in all other places.
            if (channelOf(element, item) != null) {
                base = item;
                break;
            }
            if (base == null) base = item;
        }
        String channel = channelOf(element, base);
        if (channel != null) return channelChoice(element, x, y, z, base, air, channel);
        List<ItemStack> blocks = new ArrayList<>();
        IntOpenHashSet seen = new IntOpenHashSet();
        if (base != null && seen.add(Choice.idOf(base))) blocks.add(base);
        for (ItemStack block : placeable(element, x, y, z, simulation.trigger)) {
            if (blocks.size() >= MAX_OPTIONS) break;
            if (seen.add(Choice.idOf(block))) blocks.add(block);
        }
        Choice display = ProjectorFluids.displayChoice(element, blocks);
        if (display != null) return display;
        if (blocks.size() < 2 && !(air && !blocks.isEmpty())) return null;
        return Choice.of(base, blocks, air, null, new int[0]);
    }

    private ItemStack itemAt(long position) {
        int x = ProjectorPlan.unpackA(position), y = ProjectorPlan.unpackB(position),
            z = ProjectorPlan.unpackC(position);
        return simulation.itemOf(world.getBlock(x, y, z), world.getBlockMetadata(x, y, z), x, y, z);
    }

    // Other machines share channels such as machine_casing, so read the tiers from this element alone.
    private Choice channelChoice(IStructureElement<Object> element, int x, int y, int z, ItemStack base, boolean air,
        String channel) {
        List<ItemStack> blocks = new ArrayList<>();
        IntArrayList tiers = new IntArrayList();
        IntOpenHashSet seen = new IntOpenHashSet();
        for (int tier = 1, misses = 0; tier <= MAX_CHANNEL_PROBE && misses < CHANNEL_PROBE_MISSES
            && blocks.size() < MAX_OPTIONS; tier++) {
            ItemStack probe = simulation.trigger.copy();
            ChannelDataAccessor.setChannelData(probe, channel, tier);
            boolean found = false;
            for (ItemStack block : placeable(element, x, y, z, probe)) {
                if (!seen.add(Choice.idOf(block))) continue;
                blocks.add(block);
                tiers.add(tier);
                found = true;
            }
            misses = found ? 0 : misses + 1;
        }
        return Choice.of(base, blocks, air, channel, tiers.toIntArray());
    }

    private List<ItemStack> placeable(IStructureElement<Object> element, int x, int y, int z, ItemStack probe) {
        List<ItemStack> blocks = new ArrayList<>();
        simulation.clearHatches();
        BlocksToPlace offered;
        try {
            offered = element.getBlocksToPlace(simulation.context(), world, x, y, z, probe, placement);
        } catch (RuntimeException e) {
            return blocks;
        }
        if (offered == null || offered.getStacks() == null) return blocks;
        for (ItemStack stack : offered.getStacks()) {
            if (stack == null || !(stack.getItem() instanceof ItemBlock) || ProjectorMachines.idOf(stack) > 0) continue;
            ItemStack single = stack.copy();
            single.stackSize = 1;
            blocks.add(single);
        }
        return blocks;
    }

    private String channelOf(IStructureElement<Object> element, ItemStack base) {
        try {
            for (String channel : element.getChannels()) {
                if (simulation.channels.contains(channel)) return channel;
            }
        } catch (RuntimeException e) {
            return null;
        }
        if (base == null) return null;
        for (Map.Entry<String, Integer> indicated : ChannelDescription.iterate(base)) {
            if (simulation.channels.contains(indicated.getKey())) return indicated.getKey();
        }
        return null;
    }
}
