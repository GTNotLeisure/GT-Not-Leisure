package com.science.gtnl.common.projector;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;

import gregtech.api.GregTechAPI;
import it.unimi.dsi.fastutil.ints.Int2ObjectRBTreeMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectRBTreeMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntRBTreeMap;

public class ProjectorPlan {

    public static final String TAG = "Plan";
    public static final int MAX_MASTER = 64, MAX_CHANNELS = 32, MAX_CHANNEL_NAME = 64, MAX_CHANNEL_VALUE = 1024,
        MAX_HATCH_TIER = 14, DEFAULT_HATCH_TIER = 1, MAX_OFFSET = 64, MAX_CHOICES = 256, MAX_CHOICE_KEY = 256,
        MAX_STACK = 16, MAX_STACK_GAP = 64, MAX_COPIES = 64, MAX_Y = 255;
    // An item whose compressed tag passes 32 KB kicks every player it is sent to.
    public static final int MAX_BYTES = 30_000, MAX_HATCHES = 8192, MAX_CELL_CHOICES = 2048;
    public static final int CASING = 0;
    public static final String AIR = "air";

    public enum State {
        IDLE,
        FOLLOW,
        LOCKED
    }

    public enum ChunkSnap {

        OFF,
        EDGE,
        BOUNDARY_CENTER,
        CHUNK_CENTER;

        public int align(int origin, int min, int max) {
            if (this == OFF) return origin;
            if (this == EDGE) {
                int low = nearestEdge(origin + min) - min;
                int high = nearestEdge(origin + max + 1) - max - 1;
                return Math.abs(low - origin) <= Math.abs(high - origin) ? low : high;
            }
            // Half blocks, so an odd span stays on the side of the pivot the player aims at.
            int center = 2 * origin + min + max + 1;
            int shift = this == CHUNK_CENTER ? 16 : 0;
            int delta = Math.floorDiv(center - shift + 16, 32) * 32 + shift - center;
            return origin + delta / 2;
        }

        private static int nearestEdge(int coordinate) {
            return Math.floorDiv(coordinate + 8, 16) * 16;
        }
    }

    public enum Display {
        BOX,
        DIFFERENCE,
        BLOCKS
    }

    public record Settings(int machine, int master, int hatchTier, Map<String, Integer> channels, Long2IntMap hatches,
        Map<String, String> choices, Map<Long, String> cellChoices) {}

    public int machine;
    public int master = 1;
    private final Object2IntRBTreeMap<String> channels = new Object2IntRBTreeMap<>();
    public int hatchTier = DEFAULT_HATCH_TIER;
    // Keyed by controller-relative position (see pack), so entries survive a new length or facing.
    private final Long2IntOpenHashMap hatches = new Long2IntOpenHashMap();
    private final TreeMap<String, String> choices = new TreeMap<>();
    private final Long2ObjectRBTreeMap<String> cellChoices = new Long2ObjectRBTreeMap<>();
    public ExtendedFacing facing = ExtendedFacing.DEFAULT;
    public State state = State.IDLE;
    public int dimension, x, y, z;
    public boolean groundSnap, centerPivot;
    public final ChunkSnap[] chunkSnap = { ChunkSnap.OFF, ChunkSnap.OFF, ChunkSnap.OFF };
    private static final String[] SNAP_KEYS = { "ChunkSnapX", "ChunkSnapY", "ChunkSnapZ" };
    public int offsetX, verticalOffset, offsetZ;
    public Display display = Display.DIFFERENCE;
    public StructureAnimationStyle buildStyle = StructureAnimationStyle.REVEAL;
    public final int[] stackCount = { 1, 1, 1 };
    public final int[] stackGap = new int[3];
    private Settings settings;
    private QuickSite quickSite;
    private static Object2IntOpenHashMap<String> machinesByClass;

    private record QuickSite(int machine, int dimension, int x, int y, int z, ExtendedFacing facing) {}

    // Machine ids can change between versions; the saved class name finds the machine again.
    public static String machineClass(int id) {
        if (id >= ProjectorContainers.FIRST_ID) return ProjectorContainers.className(id);
        if (id <= 0 || id >= GregTechAPI.METATILEENTITIES.length || GregTechAPI.METATILEENTITIES[id] == null) return "";
        return GregTechAPI.METATILEENTITIES[id].getClass()
            .getName();
    }

    private static int remap(int id, String wanted) {
        if (id >= ProjectorContainers.FIRST_ID && !wanted.isEmpty()) return ProjectorContainers.idOf(wanted);
        return wanted.isEmpty() || wanted.equals(machineClass(id)) ? id : machinesByClass().getOrDefault(wanted, 0);
    }

    private static synchronized Object2IntOpenHashMap<String> machinesByClass() {
        if (machinesByClass == null) {
            Object2IntOpenHashMap<String> found = new Object2IntOpenHashMap<>();
            for (int id = 1; id < GregTechAPI.METATILEENTITIES.length; id++) {
                if (GregTechAPI.METATILEENTITIES[id] != null) found.putIfAbsent(machineClass(id), id);
            }
            machinesByClass = found;
        }
        return machinesByClass;
    }

    public boolean hasMachine() {
        return machine > 0;
    }

    public boolean isPlaced() {
        return state == State.LOCKED;
    }

    // A quick binding belongs to this placement, never to the reusable machine design.
    public void setQuick(boolean enabled) {
        quickSite = enabled && hasMachine() && isPlaced() && !isStacked()
            ? new QuickSite(machine, dimension, x, y, z, facing)
            : null;
    }

    public boolean isQuick() {
        return quickSite != null && isPlaced()
            && !isStacked()
            && quickSite.machine == machine
            && quickSite.dimension == dimension
            && quickSite.x == x
            && quickSite.y == y
            && quickSite.z == z
            && quickSite.facing == facing;
    }

    public boolean matchesController(World world) {
        if (!isPlaced() || dimension != world.provider.dimensionId || !world.blockExists(x, y, z)) return false;
        TileEntity controller = world.getTileEntity(x, y, z);
        if (!hasMachine() || ProjectorMachines.controllerId(controller) != machine) return false;
        ExtendedFacing actual = ProjectorMachines.controllerFacing(controller);
        return actual == facing || actual.getDuplicate() == facing;
    }

    public Settings settings() {
        Settings last = settings;
        // Every edit of a collection must set settings to null, as only the plain fields are compared here.
        if (last != null && last.machine() == machine && last.master() == master && last.hatchTier() == hatchTier)
            return last;
        return settings = new Settings(
            machine,
            master,
            hatchTier,
            Collections.unmodifiableMap(channels.clone()),
            Long2IntMaps.unmodifiable(new Long2IntOpenHashMap(hatches)),
            Collections.unmodifiableMap(new TreeMap<>(choices)),
            Collections.unmodifiableMap(cellChoices.clone()));
    }

    public void selectMachine(int id) {
        if (machine == id) return;
        machine = id;
        clearDesign();
    }

    public void clearDesign() {
        settings = null;
        master = 1;
        hatchTier = DEFAULT_HATCH_TIER;
        channels.clear();
        hatches.clear();
        choices.clear();
        cellChoices.clear();
        clearStack();
    }

    public boolean hasDesign() {
        return master != 1 || hatchTier != DEFAULT_HATCH_TIER
            || isStacked()
            || !channels.isEmpty()
            || !hatches.isEmpty()
            || !choices.isEmpty()
            || !cellChoices.isEmpty();
    }

    public void useDesign(ProjectorPlan other) {
        restoreSettings(other.settings());
        for (int axis = 0; axis < 3; axis++) {
            stackCount[axis] = other.stackCount[axis];
            stackGap[axis] = other.stackGap[axis];
        }
    }

    public void restoreSettings(Settings snapshot) {
        if (snapshot == settings && machine == snapshot.machine()
            && master == snapshot.master()
            && hatchTier == snapshot.hatchTier()) return;
        machine = snapshot.machine();
        master = snapshot.master();
        hatchTier = snapshot.hatchTier();
        channels.clear();
        channels.putAll(snapshot.channels());
        hatches.clear();
        hatches.putAll(snapshot.hatches());
        choices.clear();
        choices.putAll(snapshot.choices());
        cellChoices.clear();
        cellChoices.putAll(snapshot.cellChoices());
        settings = snapshot;
    }

    public void usePlacement(ProjectorPlan other) {
        quickSite = other.isQuick() ? other.quickSite : null;
        state = other.state;
        facing = other.facing;
        dimension = other.dimension;
        x = other.x;
        y = other.y;
        z = other.z;
    }

    public void merge(ProjectorPlan before, ProjectorPlan read) {
        Map<String, Integer> channelsNow = channels.clone();
        channelsNow.putAll(read.channels);
        for (String name : channelsNow.keySet())
            if (channel(name) == before.channel(name)) setChannel(name, read.channel(name));
        Long2IntOpenHashMap hatchesNow = new Long2IntOpenHashMap(hatches);
        hatchesNow.putAll(read.hatches);
        for (long position : hatchesNow.keySet())
            if (hatchAt(position) == before.hatchAt(position)) setHatch(position, read.hatchAt(position));
    }

    public int hatchAt(long position) {
        return hatches.get(position);
    }

    public boolean hasHatch(long position) {
        return hatchAt(position) != CASING;
    }

    public boolean canSetHatch(long position) {
        return fits(position) && (hatches.size() < MAX_HATCHES || hatches.containsKey(position));
    }

    public boolean setHatch(long position, int id) {
        if (id <= CASING) {
            if (hatches.remove(position) != CASING) settings = null;
            return true;
        }
        if (hatches.get(position) == id) return true;
        if (!canSetHatch(position)) return false;
        hatches.put(position, id);
        settings = null;
        return true;
    }

    public void clearHatches() {
        settings = null;
        hatches.clear();
    }

    public void dropUnknownHatches() {
        if (hatches.values()
            .removeIf((int id) -> ProjectorMachines.prototype(id) == null)) settings = null;
    }

    public static String blockKey(ItemStack stack) {
        if (stack == null) return AIR;
        Object name = Item.itemRegistry.getNameForObject(stack.getItem());
        return name + "@" + stack.getItemDamage();
    }

    public String chosenBlock(Choice choice) {
        String selected = choices.get(choice.key());
        return selected == null ? blockKey(choice.base()) : selected;
    }

    public boolean chooseBlock(Choice choice, String blockKey) {
        if (machine < ProjectorContainers.FIRST_ID && !choice.air() && blockKey.equals(blockKey(choice.base()))) {
            clearChoice(choice.key());
            return true;
        }
        if (choices.size() >= MAX_CHOICES && !choices.containsKey(choice.key())) return false;
        if (!blockKey.equals(choices.put(choice.key(), blockKey))) settings = null;
        return true;
    }

    public void clearChoice(String group) {
        if (choices.remove(group) != null) settings = null;
    }

    public boolean chooseCell(long position, String blockKey) {
        if (blockKey == null) {
            if (cellChoices.remove(position) != null) settings = null;
            return true;
        }
        if (!fits(position) || cellChoices.size() >= MAX_CELL_CHOICES && !cellChoices.containsKey(position))
            return false;
        if (!blockKey.equals(cellChoices.put(position, blockKey))) settings = null;
        return true;
    }

    public int channel(String name) {
        return channels.getInt(name);
    }

    public void clearChannels() {
        channels.clear();
        settings = null;
    }

    public void setChannel(String channel, int value) {
        if (channel(channel) == value) return;
        settings = null;
        if (value == 0) channels.removeInt(channel);
        else channels.put(channel, value);
    }

    public static int copiesOf(int count) {
        return Math.max(1, Math.abs(count));
    }

    public static int copies(int[] counts) {
        return copiesOf(counts[0]) * copiesOf(counts[1]) * copiesOf(counts[2]);
    }

    public int copies() {
        return copies(stackCount);
    }

    public boolean isStacked() {
        return copies() > 1;
    }

    public boolean setStack(int axis, int count, int gap) {
        int[] counts = stackCount.clone();
        counts[axis] = MathHelper.clamp_int(count, -MAX_STACK, MAX_STACK);
        if (Math.abs(counts[axis]) <= 1) counts[axis] = 1;
        if (copies(counts) > MAX_COPIES) return false;
        stackCount[axis] = counts[axis];
        stackGap[axis] = MathHelper.clamp_int(gap, -MAX_STACK_GAP, MAX_STACK_GAP);
        return true;
    }

    public void clearStack() {
        for (int axis = 0; axis < 3; axis++) {
            stackCount[axis] = 1;
            stackGap[axis] = 0;
        }
    }

    public int[] stackOffsets(int[] bounds) {
        int nx = copiesOf(stackCount[0]), ny = copiesOf(stackCount[1]), nz = copiesOf(stackCount[2]);
        int[] step = new int[3];
        for (int axis = 0; axis < 3; axis++) step[axis] = Integer.signum(stackCount[axis])
            * Math.max(1, bounds[axis + 3] - bounds[axis] + 1 + stackGap[axis]);
        int[] offsets = new int[nx * ny * nz * 3];
        int i = 0;
        for (int iy = 0; iy < ny; iy++) {
            for (int iz = 0; iz < nz; iz++) {
                for (int ix = 0; ix < nx; ix++) {
                    offsets[i++] = ix * step[0];
                    offsets[i++] = iy * step[1];
                    offsets[i++] = iz * step[2];
                }
            }
        }
        return offsets;
    }

    public static int[] stackedBounds(int[] bounds, int[] offsets) {
        int[] all = { Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
            Integer.MIN_VALUE };
        for (int i = 0; i < offsets.length; i += 3) {
            for (int axis = 0; axis < 3; axis++) {
                all[axis] = Math.min(all[axis], bounds[axis] + offsets[i + axis]);
                all[axis + 3] = Math.max(all[axis + 3], bounds[axis + 3] + offsets[i + axis]);
            }
        }
        return all;
    }

    public void clear() {
        machine = 0;
        quickSite = null;
        clearDesign();
        offsetX = offsetZ = 0;
        for (int axis = 0; axis < 3; axis++) chunkSnap[axis] = ChunkSnap.OFF;
        state = State.IDLE;
    }

    public void clearOffsets() {
        offsetX = verticalOffset = offsetZ = 0;
    }

    public void setCoordinate(int axis, int value) {
        chunkSnap[axis] = ChunkSnap.OFF;
        switch (axis) {
            case 0 -> x = value;
            case 1 -> y = clampY(value);
            case 2 -> z = value;
        }
    }

    public static int clampY(int y) {
        return MathHelper.clamp_int(y, 0, MAX_Y);
    }

    public static boolean isIdle(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null || parse(
            State.class,
            tag.getCompoundTag(TAG)
                .getString("State"),
            State.IDLE) == State.IDLE;
    }

    public void toggleGroundSnap() {
        groundSnap = !groundSnap;
        if (groundSnap) verticalOffset = Math.max(0, verticalOffset);
    }

    public static <E extends Enum<E>> E next(E value) {
        return cycle(value, 1);
    }

    public static <E extends Enum<E>> E cycle(E value, int step) {
        E[] values = value.getDeclaringClass()
            .getEnumConstants();
        return values[Math.floorMod(value.ordinal() + step, values.length)];
    }

    public ProjectorPlan copy() {
        ProjectorPlan copy = new ProjectorPlan();
        copy.useDesign(this);
        copy.usePlacement(this);
        copy.groundSnap = groundSnap;
        copy.centerPivot = centerPivot;
        System.arraycopy(chunkSnap, 0, copy.chunkSnap, 0, chunkSnap.length);
        copy.offsetX = offsetX;
        copy.verticalOffset = verticalOffset;
        copy.offsetZ = offsetZ;
        copy.display = display;
        copy.buildStyle = buildStyle;
        // Settings hold immutable snapshots. Placement-only edits can share them until the design changes.
        copy.settings = settings;
        return copy;
    }

    public static long pack(int a, int b, int c) {
        return ((long) (a & 0x1FFFFF) << 42) | ((long) (b & 0x1FFFFF) << 21) | (c & 0x1FFFFF);
    }

    public static int unpackA(long packed) {
        return (int) (packed << 1 >> 43);
    }

    public static int unpackB(long packed) {
        return (int) (packed << 22 >> 43);
    }

    public static int unpackC(long packed) {
        return (int) (packed << 43 >> 43);
    }

    private static int shrink(long position) {
        return unpackA(position) << 21 | (unpackB(position) & 0x3FF) << 11 | unpackC(position) & 0x7FF;
    }

    private static long widen(int small) {
        return pack(small >> 21, small << 11 >> 22, small << 21 >> 21);
    }

    private static boolean fits(long position) {
        return widen(shrink(position)) == position;
    }

    private static int[] sorted(IntArrayList cells) {
        int[] values = cells.toIntArray();
        Arrays.sort(values);
        return values;
    }

    public static ProjectorPlan read(ItemStack stack) {
        ProjectorPlan plan = new ProjectorPlan();
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag != null && tag.hasKey(TAG, Constants.NBT.TAG_COMPOUND)) plan.readFromNBT(tag.getCompoundTag(TAG));
        return plan;
    }

    public boolean write(ItemStack stack) {
        NBTTagCompound plan = writeToNBT();
        try {
            if (CompressedStreamTools.compress(plan).length > MAX_BYTES) return false;
        } catch (IOException e) {
            return false;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        tag.setTag(TAG, plan);
        return true;
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Machine", machine);
        String machineClass = machineClass(machine);
        if (!machineClass.isEmpty()) tag.setString("MachineClass", machineClass);
        tag.setInteger("Master", master);
        NBTTagCompound channelTag = new NBTTagCompound();
        for (var entry : channels.object2IntEntrySet()) channelTag.setInteger(entry.getKey(), entry.getIntValue());
        tag.setTag("Channels", channelTag);
        tag.setInteger("HatchTier", hatchTier);
        Int2ObjectRBTreeMap<IntArrayList> byHatch = new Int2ObjectRBTreeMap<>();
        for (Long2IntMap.Entry entry : hatches.long2IntEntrySet())
            byHatch.computeIfAbsent(entry.getIntValue(), id -> new IntArrayList())
                .add(shrink(entry.getLongKey()));
        NBTTagList hatchList = new NBTTagList();
        for (var entry : byHatch.int2ObjectEntrySet()) {
            NBTTagCompound hatchTag = new NBTTagCompound();
            hatchTag.setInteger("Id", entry.getIntKey());
            hatchTag.setIntArray("Cells", sorted(entry.getValue()));
            hatchList.appendTag(hatchTag);
        }
        tag.setTag("Hatches", hatchList);
        NBTTagList choiceList = new NBTTagList();
        for (Map.Entry<String, String> entry : choices.entrySet()) {
            NBTTagCompound choiceTag = new NBTTagCompound();
            choiceTag.setString("Group", entry.getKey());
            choiceTag.setString("Block", entry.getValue());
            choiceList.appendTag(choiceTag);
        }
        tag.setTag("Choices", choiceList);
        TreeMap<String, IntArrayList> byBlock = new TreeMap<>();
        for (var entry : cellChoices.long2ObjectEntrySet())
            byBlock.computeIfAbsent(entry.getValue(), block -> new IntArrayList())
                .add(shrink(entry.getLongKey()));
        NBTTagList cellChoiceList = new NBTTagList();
        for (Map.Entry<String, IntArrayList> entry : byBlock.entrySet()) {
            NBTTagCompound cellTag = new NBTTagCompound();
            cellTag.setString("Block", entry.getKey());
            cellTag.setIntArray("Cells", sorted(entry.getValue()));
            cellChoiceList.appendTag(cellTag);
        }
        tag.setTag("CellChoices", cellChoiceList);
        tag.setInteger("Facing", facing.getIndex());
        tag.setString("State", state.name());
        if (isQuick()) tag.setBoolean("Quick", true);
        tag.setInteger("Dim", dimension);
        tag.setInteger("X", x);
        tag.setInteger("Y", y);
        tag.setInteger("Z", z);
        tag.setBoolean("Ground", groundSnap);
        for (int axis = 0; axis < 3; axis++) {
            if (chunkSnap[axis] != ChunkSnap.OFF) tag.setString(SNAP_KEYS[axis], chunkSnap[axis].name());
        }
        tag.setBoolean("Center", centerPivot);
        if (offsetX != 0) tag.setInteger("OffsetX", offsetX);
        if (offsetZ != 0) tag.setInteger("OffsetZ", offsetZ);
        tag.setInteger("Offset", verticalOffset);
        tag.setString("Display", display.name());
        tag.setString("BuildStyle", buildStyle.name());
        tag.setIntArray("StackCount", stackCount.clone());
        tag.setIntArray("StackGap", stackGap.clone());
        return tag;
    }

    public void readFromNBT(NBTTagCompound tag) {
        settings = null;
        machine = Math.max(0, tag.getInteger("Machine"));
        if (tag.hasKey("MachineClass")) machine = remap(machine, tag.getString("MachineClass"));
        master = MathHelper.clamp_int(tag.getInteger("Master"), 1, MAX_MASTER);
        channels.clear();
        NBTTagCompound channelTag = tag.getCompoundTag("Channels");
        int channelsLeft = MAX_CHANNELS;
        for (Object key : channelTag.func_150296_c()) {
            if (channelsLeft-- == 0) break;
            String name = (String) key;
            if (name.isEmpty() || name.length() > MAX_CHANNEL_NAME) continue;
            setChannel(name, MathHelper.clamp_int(channelTag.getInteger(name), 0, MAX_CHANNEL_VALUE));
        }
        hatchTier = tag.hasKey("HatchTier") ? MathHelper.clamp_int(tag.getInteger("HatchTier"), 0, MAX_HATCH_TIER)
            : DEFAULT_HATCH_TIER;
        hatches.clear();
        NBTTagList hatchList = tag.getTagList("Hatches", Constants.NBT.TAG_COMPOUND);
        for (int i = 0, left = 2 * MAX_HATCHES; i < hatchList.tagCount() && left > 0; i++, left--) {
            NBTTagCompound hatchTag = hatchList.getCompoundTagAt(i);
            int id = hatchTag.getInteger("Id");
            int[] cells = hatchTag.getIntArray("Cells");
            for (int cell = 0; cell < cells.length && left > 0; cell++, left--) setHatch(widen(cells[cell]), id);
        }
        choices.clear();
        NBTTagList choiceList = tag.getTagList("Choices", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < choiceList.tagCount() && i < MAX_CHOICES; i++) {
            NBTTagCompound choiceTag = choiceList.getCompoundTagAt(i);
            String group = choiceTag.getString("Group"), block = choiceTag.getString("Block");
            if (group.isEmpty() || block.isEmpty()
                || group.length() > MAX_CHOICE_KEY
                || block.length() > MAX_CHOICE_KEY) continue;
            choices.put(group, block);
        }
        cellChoices.clear();
        NBTTagList cellChoiceList = tag.getTagList("CellChoices", Constants.NBT.TAG_COMPOUND);
        for (int i = 0, left = 2 * MAX_CELL_CHOICES; i < cellChoiceList.tagCount() && left > 0; i++, left--) {
            NBTTagCompound cellTag = cellChoiceList.getCompoundTagAt(i);
            String block = cellTag.getString("Block");
            if (block.isEmpty() || block.length() > MAX_CHOICE_KEY) continue;
            int[] cells = cellTag.getIntArray("Cells");
            for (int cell = 0; cell < cells.length && left > 0; cell++, left--) chooseCell(widen(cells[cell]), block);
        }
        facing = ExtendedFacing.byIndex(tag.getInteger("Facing"));
        state = parse(State.class, tag.getString("State"), State.IDLE);
        dimension = tag.getInteger("Dim");
        x = tag.getInteger("X");
        y = clampY(tag.getInteger("Y"));
        z = tag.getInteger("Z");
        groundSnap = tag.getBoolean("Ground");
        for (int axis = 0; axis < 3; axis++) {
            chunkSnap[axis] = tag.hasKey(SNAP_KEYS[axis])
                ? parse(ChunkSnap.class, tag.getString(SNAP_KEYS[axis]), ChunkSnap.OFF)
                : ChunkSnap.OFF;
        }
        centerPivot = tag.getBoolean("Center");
        offsetX = MathHelper.clamp_int(tag.getInteger("OffsetX"), -MAX_OFFSET, MAX_OFFSET);
        offsetZ = MathHelper.clamp_int(tag.getInteger("OffsetZ"), -MAX_OFFSET, MAX_OFFSET);
        verticalOffset = MathHelper.clamp_int(tag.getInteger("Offset"), -MAX_OFFSET, MAX_OFFSET);
        display = parse(Display.class, tag.getString("Display"), Display.DIFFERENCE);
        buildStyle = parse(StructureAnimationStyle.class, tag.getString("BuildStyle"), StructureAnimationStyle.REVEAL);
        clearStack();
        int[] counts = tag.getIntArray("StackCount"), gaps = tag.getIntArray("StackGap");
        for (int axis = 0; axis < 3; axis++) {
            if (!setStack(axis, axis < counts.length ? counts[axis] : 1, axis < gaps.length ? gaps[axis] : 0)) {
                clearStack();
                break;
            }
        }
        setQuick(tag.getBoolean("Quick"));
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String name, E fallback) {
        for (E value : type.getEnumConstants()) {
            if (value.name()
                .equals(name)) return value;
        }
        return fallback;
    }
}
