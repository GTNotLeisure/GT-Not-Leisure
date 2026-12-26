package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.common.projector.ProjectorBroadcast.Show;
import com.science.gtnl.common.projector.ProjectorBroadcast.Viewpoint;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.common.structureanimation.StructureRevealGroups;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

// Runs on a worker thread, so nothing in this class may touch the world.
public class ProjectorArrangement {

    /** Resolve mod-specific damage and fluid properties on the server before dispatching the sort. */
    public record Material(ItemStack stack, int key, byte priority) {

        public Material(ItemStack stack) {
            this(stack, Choice.idOf(stack), StructurePlaceLayers.placementLayer(stack.getItem()));
        }
    }

    public record Cell(int cell, int x, int y, int z, Material material, byte front) {

        public ItemStack stack() {
            return material.stack();
        }

        public byte layer() {
            return isFluid() ? StructurePlaceLayers.FLUID : material.priority();
        }

        public boolean isFluid() {
            return material.priority() >= StructurePlaceLayers.FLUID;
        }
    }

    public final Cell[] cells;
    public final Box box;
    public final Show show;
    public ItemStack[] items;
    public int[] itemOf, needs;
    public int fluidStart;
    public LongOpenHashSet positions;
    public ProjectorLedger.Build record;
    public int[] machines = new int[0];

    private ProjectorArrangement(Cell[] cells, Box box, Show show) {
        this.cells = cells;
        this.box = box;
        this.show = show;
    }

    // Sorted by y, z, x: the client splits the cells into pieces in that order, and lower cells get material first.
    public static ProjectorArrangement ofBuild(ProjectorSite site, IntArrayList candidates, Box area,
        Int2IntOpenHashMap available, Map<ItemStack, Material> palette, StructureAnimationStyle style,
        Viewpoint viewpoint) {
        ItemStack[] items = site.structure.items;
        int admitted = available.values()
            .intStream()
            .sum();
        boolean complete = admitted == candidates.size();
        if (!ProjectorBatches.canAnimate(area, admitted)) style = StructureAnimationStyle.NONE;
        // A complete, unanimated job only needs the final chunk order.
        int[] priority = complete && style == StructureAnimationStyle.NONE ? null : sorted(site, candidates, area);
        List<Cell> sorted = new ArrayList<>(admitted);
        for (int i = 0; i < candidates.size(); i++) {
            int cell = priority == null ? candidates.getInt(i) : priority[i];
            Material material = palette.get(items[site.local(cell)]);
            if (!complete && available.addTo(material.key(), -1) <= 0) continue;
            sorted.add(new Cell(cell, site.x(cell), site.y(cell), site.z(cell), material, site.frontOf(cell)));
        }
        Box box = complete ? area : Box.of(sorted);
        Show show = style == StructureAnimationStyle.NONE || sorted.isEmpty() ? null
            : Show.of(
                style,
                sorted,
                box,
                viewpoint,
                site.originX,
                site.originY,
                site.originZ,
                site.facing.getIndex(),
                false);
        int[] order = show == null ? byChunk(sorted, box)
            : show.order != null ? show.order : StructurePlaceLayers.identity(sorted.size());
        byte[] layers = layers(sorted);
        order = StructurePlaceLayers.byLayer(order, layers);
        if (order.length > 0 && layers[order[order.length - 1]] >= StructurePlaceLayers.FLUID) {
            int[] heights = show == null ? new int[order.length] : show.site.ys();
            if (show == null) for (int i = 0; i < heights.length; i++) heights[i] = sorted.get(i)
                .y();
            StructurePlaceLayers.orderFluids(order, layers, heights);
        }
        Cell[] cells = new Cell[order.length];
        for (int i = 0; i < order.length; i++) cells[i] = sorted.get(order[i]);
        ProjectorArrangement result = new ProjectorArrangement(cells, box, show);
        result.fluidStart = cells.length;
        while (result.fluidStart > 0 && cells[result.fluidStart - 1].isFluid()) result.fluidStart--;
        result.countItems();
        if (show != null) {
            result.positions = new LongOpenHashSet(cells.length);
            for (Cell cell : cells) result.positions.add(CoordinatePacker.pack(cell.x(), cell.y(), cell.z()));
        }
        return result;
    }

    private void countItems() {
        Int2IntOpenHashMap codes = new Int2IntOpenHashMap();
        codes.defaultReturnValue(-1);
        List<ItemStack> kinds = new ArrayList<>();
        IntArrayList counts = new IntArrayList();
        itemOf = new int[cells.length];
        for (int i = 0; i < cells.length; i++) {
            int id = cells[i].material()
                .key(), code = codes.get(id);
            if (code < 0) {
                code = kinds.size();
                codes.put(id, code);
                kinds.add(cells[i].stack());
                counts.add(0);
            }
            itemOf[i] = code;
            counts.set(code, counts.getInt(code) + 1);
        }
        items = kinds.toArray(new ItemStack[0]);
        needs = counts.toIntArray();
    }

    public static ProjectorArrangement ofDismantle(List<Cell> found, ProjectorLedger.Build record, ProjectorPlan plan,
        Viewpoint viewpoint) {
        Box box = Box.of(found);
        Show show = plan.buildStyle == StructureAnimationStyle.NONE || !ProjectorBatches.canAnimate(box, found.size())
            ? null
            : Show.of(
                StructureAnimationStyle.REVEAL,
                found,
                box,
                viewpoint,
                plan.x,
                plan.y,
                plan.z,
                plan.facing.getIndex(),
                true);
        int[] order;
        if (show == null) order = StructurePlaceLayers.byLayer(byChunk(found, box), layers(found));
        else {
            // The same y, z, x order as on the client, which must arrive at the same pieces.
            int[] layout = byPosition(found, box);
            List<Cell> laidOut = new ArrayList<>(layout.length);
            for (int index : layout) laidOut.add(found.get(index));
            int groups = StructureRevealGroups.dismantleGroups(box.sizeY());
            byte[] groupOf = StructureRevealGroups.assign(site(laidOut, box), groups);
            order = StructurePlaceLayers.byLayer(StructureRevealGroups.order(groupOf, groups), layers(laidOut));
            for (int k = 0; k < order.length; k++) order[k] = layout[order[k]];
        }
        Cell[] cells = new Cell[order.length];
        IntArrayList machines = new IntArrayList();
        int controllers = 0;
        // Each cell retains its index in the survey. Only the removal order changes.
        for (int k = 0; k < order.length; k++) {
            int index = order[order.length - 1 - k];
            cells[k] = found.get(index);
            int machine = record.kind(index)
                .machine();
            if (machine < 0) continue;
            machines.add(k);
            // Some controllers release tools from their hatches on removal. Keep those hatches alive until then.
            if (machine == plan.machine) {
                int first = machines.getInt(controllers++);
                cells[k] = cells[first];
                cells[first] = found.get(index);
            }
        }
        ProjectorArrangement result = new ProjectorArrangement(cells, box, show);
        result.record = record;
        result.machines = machines.toIntArray();
        return result;
    }

    private static StructureAnimationStyle.Site site(List<Cell> cells, Box box) {
        int[][] coordinates = ProjectorBroadcast.coordinates(cells);
        return new StructureAnimationStyle.Site(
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
            0);
    }

    private static byte[] layers(List<Cell> cells) {
        byte[] layers = new byte[cells.size()];
        for (int i = 0; i < layers.length; i++) layers[i] = cells.get(i)
            .material()
            .priority();
        return layers;
    }

    private static int[] sorted(ProjectorSite site, IntArrayList cells, Box box) {
        long[] keys = new long[cells.size()];
        for (int i = 0; i < keys.length; i++) {
            int cell = cells.getInt(i);
            keys[i] = (long) box.index(site.x(cell), site.y(cell), site.z(cell)) << 32 | cell;
        }
        return indices(keys);
    }

    private static int[] byPosition(List<Cell> cells, Box box) {
        long[] keys = new long[cells.size()];
        for (int i = 0; i < keys.length; i++) {
            Cell cell = cells.get(i);
            keys[i] = (long) box.index(cell.x(), cell.y(), cell.z()) << 32 | i;
        }
        return indices(keys);
    }

    // Keep a chunk's changes together so the same sections do not have to be sent in every tick.
    private static int[] byChunk(List<Cell> cells, Box box) {
        long[] keys = ProjectorBatches.sortedKeys(cells, box);
        int[] order = new int[keys.length];
        for (int i = 0; i < order.length; i++) order[i] = (int) keys[i] & 0xFFFFFFF;
        return order;
    }

    private static int[] indices(long[] keys) {
        Arrays.sort(keys);
        int[] order = new int[keys.length];
        for (int i = 0; i < order.length; i++) order[i] = (int) keys[i];
        return order;
    }
}
