package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import com.gtnewhorizon.structurelib.ChannelDescription;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElement.BlocksToPlace;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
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
    private VariantWorld variants;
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
        if (simulation.machine == null) {
            Choice display = ProjectorContainers.displayChoice(simulation.settings.machine(), world.getBlock(x, y, z));
            if (display != null) return display;
        }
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
        if (simulation.machine == null && !blocks.isEmpty()) {
            // Keep the original group's key even if a client lists fewer creative variants than the server accepts.
            int offered = blocks.size();
            expandVariants(element, x, y, z, blocks, seen);
            if (blocks.size() > offered) {
                Choice original = Choice.of(base, blocks.subList(0, offered), air, null, new int[0]);
                return new Choice(original.key(), base, List.copyOf(blocks), air, null, new int[0], seen);
            }
        }
        if (blocks.size() < 2 && !(air && !blocks.isEmpty())) return null;
        return Choice.of(base, blocks, air, null, new int[0]);
    }

    // ofBlockAnyMeta only lists its default stack. Test subtypes once per element, never once per cell.
    private void expandVariants(IStructureElement<Object> element, int x, int y, int z, List<ItemStack> blocks,
        IntOpenHashSet seen) {
        int offered = blocks.size();
        IntOpenHashSet expanded = new IntOpenHashSet();
        for (int i = 0; i < offered && blocks.size() < MAX_OPTIONS; i++) {
            ItemStack stack = blocks.get(i);
            if (!(stack.getItem() instanceof ItemBlock item) || !item.getHasSubtypes()
                || stack.hasTagCompound()
                || !expanded.add(Item.getIdFromItem(item))) continue;
            List<ItemStack> subtypes = subtypes(item);
            if (subtypes.isEmpty()) continue;
            Block block = Block.getBlockFromItem(item);
            if (variants == null) variants = new VariantWorld(world);
            variants.x = x;
            variants.y = y;
            variants.z = z;
            variants.block = block;
            for (ItemStack variant : subtypes) {
                if (blocks.size() >= MAX_OPTIONS) break;
                if (variant.getItem() != item || variant.hasTagCompound() || seen.contains(Choice.idOf(variant)))
                    continue;
                int damage = variant.getItemDamage();
                try {
                    if (damage < 0 || damage >= 16 || item.getMetadata(damage) != damage) continue;
                    variants.meta = damage;
                    if (!element.check(simulation.context(), variants, x, y, z)) continue;
                    if (ProjectorStructure.damageOf(variants, block, damage, x, y, z) != damage) continue;
                } catch (RuntimeException ignored) {
                    continue;
                }
                seen.add(Choice.idOf(variant));
                blocks.add(new ItemStack(item, 1, damage));
            }
        }
    }

    private static List<ItemStack> subtypes(Item item) {
        List<ItemStack> variants = new ArrayList<>();
        if (FMLCommonHandler.instance()
            .getSide()
            .isClient()) {
            listSubtypes(item, variants);
        } else {
            for (int meta = 0; meta < 16; meta++) variants.add(new ItemStack(item, 1, meta));
        }
        return variants;
    }

    @SideOnly(Side.CLIENT)
    private static void listSubtypes(Item item, List<ItemStack> variants) {
        try {
            item.getSubItems(item, item.getCreativeTab(), variants);
        } catch (RuntimeException ignored) {
            // A broken creative tab must not discard the stacks supplied by the structure itself.
            variants.clear();
        }
    }

    // Only the queried position may change. Do not trigger callbacks on the simulated structure.
    private static class VariantWorld extends ProjectorSimulationWorld {

        private final ProjectorSimulationWorld source;
        private Block block;
        private int x, y, z, meta;

        private VariantWorld(ProjectorSimulationWorld source) {
            this.source = source;
        }

        private boolean probing(int x, int y, int z) {
            return this.x == x && this.y == y && this.z == z;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return probing(x, y, z) ? block : source.getBlock(x, y, z);
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            return probing(x, y, z) ? meta : source.getBlockMetadata(x, y, z);
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return probing(x, y, z) ? null : source.getTileEntity(x, y, z);
        }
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
            if (offered == null) return blocks;
            if (offered.getStacks() == null) {
                if (probe == simulation.trigger && simulation.slotOfElement.getOrDefault(element, -1) < 0)
                    return ProjectorItemSource.matchingBlocks(offered.getPredicate(), MAX_OPTIONS);
                return blocks;
            }
        } catch (RuntimeException e) {
            return blocks;
        }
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
