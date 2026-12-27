package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

import gregtech.api.enums.HatchElement;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorStructure {

    // Both id lists must be sorted, as accepts uses a binary search.
    public record HatchSlot(int[] candidates, int[] accepted, ItemStack casing, String role, int hint) {

        public static HatchSlot of(int[] candidates, int[] accepted, ItemStack casing, int hint) {
            TreeSet<String> kinds = new TreeSet<>();
            for (int id : accepted) {
                HatchElement kind = ProjectorMachines.kindOf(id);
                kinds.add(
                    kind != null ? kind.name()
                        : ProjectorMachines.prototype(id)
                            .getClass()
                            .getSimpleName());
            }
            return new HatchSlot(candidates, accepted, casing, String.join(",", kinds), hint);
        }

        public boolean accepts(int machine) {
            return Arrays.binarySearch(accepted, machine) >= 0;
        }

        /** The editable subset excludes special-purpose hatches that a machine can still read from an old build. */
        public boolean offers(int machine) {
            return machine == ProjectorPlan.CASING ? casing != null : Arrays.binarySearch(candidates, machine) >= 0;
        }
    }

    /**
     * One thing the machine's own check complains about; {@code hatch} names a hatch of which it lacks {@code count}.
     */
    public record Problem(String text, long position, List<String> expected, String hatch, int count) {}

    public record Material(ItemStack stack, IntList cells) {

        public int count() {
            return cells.size();
        }
    }

    public record Choice(String key, ItemStack base, List<ItemStack> blocks, boolean air, String channel, int[] tiers,
        IntOpenHashSet accepted) {

        public static Choice of(ItemStack base, List<ItemStack> blocks, boolean air, String channel, int[] tiers) {
            IntOpenHashSet accepted = new IntOpenHashSet();
            List<String> keys = new ArrayList<>();
            for (ItemStack block : blocks) {
                accepted.add(idOf(block));
                keys.add(ProjectorPlan.blockKey(block));
            }
            if (air) keys.add(ProjectorPlan.AIR);
            Collections.sort(keys);
            String key = ProjectorPlan.blockKey(base) + "#" + Integer.toHexString(keys.hashCode());
            return new Choice(key, base, Collections.unmodifiableList(blocks), air, channel, tiers, accepted);
        }

        public int tierOf(ItemStack block) {
            if (block == null) return 0;
            int id = idOf(block);
            for (int i = 0; i < blocks.size() && i < tiers.length; i++) {
                if (idOf(blocks.get(i)) == id) return tiers[i];
            }
            return 0;
        }

        public static int idOf(Item item, int damage) {
            return Item.getIdFromItem(item) << 16 | damage & 0xFFFF;
        }

        public static int idOf(ItemStack stack) {
            return idOf(stack.getItem(), stack.getItemDamage());
        }

        public boolean accepts(Item item, int damage) {
            return item != null && accepted.contains(idOf(item, damage));
        }

        public ItemStack find(String blockKey) {
            for (ItemStack block : blocks) {
                if (ProjectorPlan.blockKey(block)
                    .equals(blockKey)) return block;
            }
            return null;
        }
    }

    public static final int ANY_META = -1;

    public final ProjectorPlan.Settings settings;
    public final ExtendedFacing canonical;
    public final int size;
    public final int[] a, b, c;
    public final int[] xs, ys, zs;
    public final Block[] blocks;
    public final int[] metas;
    public final int[] machines;
    public final int[] slots;
    public final int[] choiceOf;
    public final ItemStack[] items;
    public final List<HatchSlot> hatchSlots;
    public final List<Choice> choices;
    public final long[] emptyCells;
    public List<Material> materials = Collections.emptyList();
    public final List<String> channels;
    public final boolean formed, checked;
    public final List<Problem> problems;
    public final long[] errorPositions;
    public final String limit;
    public final String failure;
    public final int rounds;
    public long nanos;
    public final int minA, minB, minC, maxA, maxB, maxC;
    public final ProjectorSimulationWorld world;
    public final int originX, originY, originZ;
    private final ProjectorIndex index = new ProjectorIndex();
    private final byte[] fronts;
    private final int[] choiceCounts;
    private final int[] firstCells;
    private final BitSet blockOverrides = new BitSet();
    private int[] renderMetas;
    private volatile LongOpenHashSet airPositions;
    private final IntArrayList slotCells = new IntArrayList();

    public ProjectorStructure(ProjectorSimulation simulation, int size) {
        settings = simulation.settings;
        canonical = simulation.canonical;
        this.size = size;
        a = new int[size];
        b = new int[size];
        c = new int[size];
        xs = new int[size];
        ys = new int[size];
        zs = new int[size];
        blocks = new Block[size];
        metas = new int[size];
        machines = new int[size];
        slots = new int[size];
        choiceOf = new int[size];
        items = new ItemStack[size];
        fronts = new byte[size];
        hatchSlots = simulation.hatchSlots;
        choices = simulation.choices;
        choiceCounts = new int[choices.size() + 1];
        firstCells = new int[choices.size()];
        Arrays.fill(firstCells, -1);
        emptyCells = simulation.emptyCells.toLongArray();
        channels = Collections.unmodifiableList(simulation.channels);
        formed = simulation.formed;
        checked = simulation.checked;
        problems = Collections.unmodifiableList(simulation.problems);
        errorPositions = simulation.errorPositions.toLongArray();
        limit = simulation.limit;
        failure = simulation.failure;
        rounds = simulation.rounds;
        world = simulation.world;
        originX = ProjectorSimulation.CONTROLLER_X;
        originY = simulation.controllerY;
        originZ = ProjectorSimulation.CONTROLLER_Z;
        int[] bounds = simulation.bounds;
        minA = bounds[0];
        minB = bounds[1];
        minC = bounds[2];
        maxA = bounds[3];
        maxB = bounds[4];
        maxC = bounds[5];
    }

    public void stand(int cell, int x, int y, int z) {
        xs[cell] = x;
        ys[cell] = y;
        zs[cell] = z;
    }

    public void set(int cell, int cellA, int cellB, int cellC, Block block, int meta, int machine, int front, int slot,
        int choice, ItemStack item) {
        set(cell, cellA, cellB, cellC, block, meta, machine, front, slot, choice, item, false);
    }

    public void set(int cell, int cellA, int cellB, int cellC, Block block, int meta, int machine, int front, int slot,
        int choice, ItemStack item, boolean overridden) {
        int display = meta == ANY_META ? world.getBlockMetadata(xs[cell], ys[cell], zs[cell]) : meta;
        set(cell, cellA, cellB, cellC, block, meta, display, machine, front, slot, choice, item, overridden);
    }

    public void set(int cell, int cellA, int cellB, int cellC, Block block, int meta, int display, int machine,
        int front, int slot, int choice, ItemStack item, boolean overridden) {
        a[cell] = cellA;
        b[cell] = cellB;
        c[cell] = cellC;
        if (choice >= 0 && firstCells[choice] < 0) firstCells[choice] = cell;
        boolean editable = choice >= 0 && choices.get(choice)
            .channel() == null;
        if (slot >= 0 || editable) slotCells.add(cell);
        if (overridden && editable && machine == 0) blockOverrides.set(cell);
        blocks[cell] = block;
        metas[cell] = meta;
        if (renderMetas == null && meta != display) renderMetas = metas.clone();
        if (renderMetas != null) renderMetas[cell] = display;
        machines[cell] = machine;
        fronts[cell] = (byte) front;
        slots[cell] = slot;
        choiceOf[cell] = choice;
        choiceCounts[choice + 1]++;
        items[cell] = item;
        index.put(cellA, cellB, cellC, cell);
    }

    /** Actual display metadata, including positions where the structure accepts any damage value. */
    public int[] renderMetadata() {
        return renderMetas == null ? metas : renderMetas;
    }

    public Choice choiceAt(int cell) {
        return cell < 0 || cell >= size || choiceOf[cell] < 0 ? null : choices.get(choiceOf[cell]);
    }

    public boolean hasBlockOverride(int cell) {
        return cell >= 0 && blockOverrides.get(cell);
    }

    public int firstCellOf(int choice) {
        return firstCells[choice];
    }

    public int groupOfChannel(String channel) {
        int best = -1, bestCount = 0;
        for (int group = 0; group < choices.size(); group++) {
            Choice choice = choices.get(group);
            if (!channel.equals(choice.channel()) || choice.blocks()
                .isEmpty()) continue;
            int count = countOf(group);
            if (count > bestCount) {
                best = group;
                bestCount = count;
            }
        }
        return best;
    }

    public int countChannel(String channel) {
        int count = 0;
        for (int group = 0; group < choices.size(); group++) {
            if (channel.equals(
                choices.get(group)
                    .channel()))
                count += countOf(group);
        }
        return count;
    }

    public int countOf(int choice) {
        return choiceCounts[choice + 1];
    }

    public Material material(int kind) {
        for (Material material : materials) {
            if (Choice.idOf(material.stack()) == kind) return material;
        }
        return null;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public boolean isTooBig() {
        return limit.equals(ProjectorSimulation.TOO_BIG) || limit.equals(ProjectorSimulation.CUT_OFF);
    }

    /** Only stacked plans need the reverse lookup. Each orientation shares the same local coordinates. */
    public boolean expectsAir(int cellA, int cellB, int cellC) {
        if (emptyCells.length == 0) return false;
        LongOpenHashSet positions = airPositions;
        if (positions == null) airPositions = positions = new LongOpenHashSet(emptyCells);
        return positions.contains(ProjectorPlan.pack(cellA, cellB, cellC));
    }

    public int indexOf(int cellA, int cellB, int cellC) {
        return index.get(cellA, cellB, cellC);
    }

    public int indexOf(long position) {
        return indexOf(
            ProjectorPlan.unpackA(position),
            ProjectorPlan.unpackB(position),
            ProjectorPlan.unpackC(position));
    }

    public long positionOf(int cell) {
        return ProjectorPlan.pack(a[cell], b[cell], c[cell]);
    }

    public HatchSlot slotAt(int cell) {
        return cell < 0 || cell >= size || slots[cell] < 0 ? null : hatchSlots.get(slots[cell]);
    }

    public int slotCells() {
        return slotCells.size();
    }

    public int slotCell(int index) {
        return slotCells.getInt(index);
    }

    public int[] worldBounds(ExtendedFacing facing) {
        int[] first = new int[3], last = new int[3];
        facing.getWorldOffset(new int[] { minA, minB, minC }, first);
        facing.getWorldOffset(new int[] { maxA, maxB, maxC }, last);
        int[] bounds = new int[6];
        for (int axis = 0; axis < 3; axis++) {
            bounds[axis] = Math.min(first[axis], last[axis]);
            bounds[axis + 3] = Math.max(first[axis], last[axis]);
        }
        return bounds;
    }

    public int frontOf(int cell) {
        return cell < 0 || cell >= size ? -1 : fronts[cell];
    }

    public static int damageOf(World world, Block block, int meta, int x, int y, int z) {
        try {
            return block.getDamageValue(world, x, y, z);
        } catch (RuntimeException e) {
            return block.damageDropped(meta);
        }
    }
}
