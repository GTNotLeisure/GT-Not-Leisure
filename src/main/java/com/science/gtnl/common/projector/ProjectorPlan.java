package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.util.Constants;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;

import gregtech.api.GregTechAPI;

public class ProjectorPlan {

    public static final String TAG = "Plan";
    public static final int MAX_MASTER = 64, MAX_CHANNELS = 32, MAX_CHANNEL_NAME = 64, MAX_CHANNEL_VALUE = 1024,
        MAX_HATCHES = 1024, MAX_ROLES = 256, MAX_ROLE_KEY = 512, MAX_CELL_CHOICES = 1024, MAX_HATCH_TIER = 14,
        DEFAULT_HATCH_TIER = 1, MAX_OFFSET = 64, MAX_CHOICES = 256, MAX_CHOICE_KEY = 256, MAX_STACK = 16,
        MAX_STACK_GAP = 64, MAX_COPIES = 64, FORMAT_VERSION = 2, KIND_ROLES_VERSION = 2, MAX_Y = 255;
    public static final int CASING = 0;
    public static final String AIR = "air";

    public enum State {
        IDLE,
        FOLLOW,
        LOCKED,
        ANCHORED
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
            // Work in half blocks so odd spans keep the side of the pivot targeted by the player.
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

    public record Settings(int machine, int master, Map<String, Integer> channels, Map<String, List<Integer>> hatches,
        Map<String, String> choices, Map<Long, String> cellChoices) {}

    public int machine;
    public int master = 1;
    private final TreeMap<String, Integer> channels = new TreeMap<>();
    public int hatchTier = DEFAULT_HATCH_TIER;
    // For each hatch role, the hatch chosen for its spots in rank order; 0 keeps the spot's default.
    private final TreeMap<String, List<Integer>> hatches = new TreeMap<>();
    private final TreeMap<String, String> choices = new TreeMap<>();
    private final TreeMap<Long, String> cellChoices = new TreeMap<>();
    public ExtendedFacing facing = ExtendedFacing.DEFAULT;
    public State state = State.IDLE;
    public int dimension, x, y, z;
    public boolean groundSnap = true, centerPivot;
    public final ChunkSnap[] chunkSnap = { ChunkSnap.OFF, ChunkSnap.OFF, ChunkSnap.OFF };
    private static final String[] SNAP_KEYS = { "ChunkSnapX", "ChunkSnapY", "ChunkSnapZ" };
    public int offsetX, verticalOffset, offsetZ;
    public Display display = Display.DIFFERENCE;
    public StructureAnimationStyle buildStyle = StructureAnimationStyle.REVEAL;
    // Copies along world X, Y and Z; a negative count stacks towards the negative side, and -1 means the same as 1.
    public final int[] stackCount = { 1, 1, 1 };
    public final int[] stackGap = new int[3];
    private Settings settings;

    // A machine id may move to another machine between versions; the class name finds it again, or drops the plan's
    // machine rather than show a different one.
    public static String machineClass(int id) {
        if (id <= 0 || id >= GregTechAPI.METATILEENTITIES.length || GregTechAPI.METATILEENTITIES[id] == null) return "";
        return GregTechAPI.METATILEENTITIES[id].getClass()
            .getName();
    }

    private static int remap(int id, String wanted) {
        if (wanted.isEmpty() || wanted.equals(machineClass(id))) return id;
        for (int other = 1; other < GregTechAPI.METATILEENTITIES.length; other++) {
            if (wanted.equals(machineClass(other))) return other;
        }
        return 0;
    }

    public boolean hasMachine() {
        return machine > 0;
    }

    public boolean isPlaced() {
        return state == State.LOCKED || state == State.ANCHORED;
    }

    public Settings settings() {
        Settings last = settings;
        // Collection edits invalidate the snapshot at the write site. Preview queries only check scalar inputs.
        if (last != null && last.machine() == machine && last.master() == master) return last;
        return settings = new Settings(
            machine,
            master,
            Collections.unmodifiableMap(new TreeMap<>(channels)),
            frozenHatches(),
            Collections.unmodifiableMap(new TreeMap<>(choices)),
            Collections.unmodifiableMap(new TreeMap<>(cellChoices)));
    }

    public void selectMachine(int id) {
        if (machine == id) return;
        settings = null;
        machine = id;
        master = 1;
        channels.clear();
        hatches.clear();
        choices.clear();
        cellChoices.clear();
        clearStack();
    }

    private Map<String, List<Integer>> frozenHatches() {
        TreeMap<String, List<Integer>> copy = new TreeMap<>();
        for (Map.Entry<String, List<Integer>> entry : hatches.entrySet())
            copy.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<>(entry.getValue())));
        return Collections.unmodifiableMap(copy);
    }

    public Map<String, List<Integer>> hatches() {
        return settings().hatches();
    }

    public int hatchAt(String role, int rank) {
        List<Integer> ids = role == null ? null : hatches.get(role);
        return ids == null || rank < 0 || rank >= ids.size() ? CASING : ids.get(rank);
    }

    public boolean hasHatch(String role, int rank) {
        return hatchAt(role, rank) != CASING;
    }

    public void setHatch(String role, int rank, int id) {
        if (role == null || role.isEmpty() || role.length() > MAX_ROLE_KEY || rank < 0) return;
        if (hatchAt(role, rank) == Math.max(CASING, id)) return;
        settings = null;
        List<Integer> ids = hatches.get(role);
        if (id <= CASING) {
            if (ids == null || rank >= ids.size()) return;
            ids.set(rank, CASING);
        } else {
            if (ids == null) {
                if (hatches.size() >= MAX_ROLES) return;
                ids = new ArrayList<>();
                hatches.put(role, ids);
            }
            if (rank >= ids.size() && hatchCount() - ids.size() + rank + 1 > MAX_HATCHES) return;
            while (ids.size() <= rank) ids.add(CASING);
            ids.set(rank, id);
        }
        while (!ids.isEmpty() && ids.get(ids.size() - 1) == CASING) ids.remove(ids.size() - 1);
        if (ids.isEmpty()) hatches.remove(role);
    }

    public void clearHatches() {
        settings = null;
        hatches.clear();
    }

    // Drops hatches this game no longer has, such as those of a removed mod.
    public void dropUnknownHatches() {
        for (Map.Entry<String, List<Integer>> entry : new ArrayList<>(hatches.entrySet())) {
            List<Integer> ids = entry.getValue();
            for (int rank = ids.size() - 1; rank >= 0; rank--) {
                int id = ids.get(rank);
                if (id >= GregTechAPI.METATILEENTITIES.length || GregTechAPI.METATILEENTITIES[id] == null)
                    setHatch(entry.getKey(), rank, CASING);
            }
        }
    }

    private int hatchCount() {
        int count = 0;
        for (List<Integer> ids : hatches.values()) count += ids.size();
        return count;
    }

    public static String blockKey(ItemStack stack) {
        if (stack == null) return AIR;
        Object name = Item.itemRegistry.getNameForObject(stack.getItem());
        return name + "@" + stack.getItemDamage();
    }

    public String chosenBlock(Choice choice) {
        return choices.getOrDefault(choice.key(), blockKey(choice.base()));
    }

    public void chooseBlock(Choice choice, String blockKey) {
        if (blockKey.equals(blockKey(choice.base()))) clearChoice(choice.key());
        else if (!blockKey.equals(choices.put(choice.key(), blockKey))) settings = null;
    }

    public void clearChoice(String group) {
        if (choices.remove(group) != null) settings = null;
    }

    public void chooseCell(long position, String blockKey) {
        if (blockKey == null) {
            if (cellChoices.remove(position) != null) settings = null;
        } else if (!blockKey.equals(cellChoices.put(position, blockKey))) settings = null;
    }

    public int channel(String name) {
        return channels.getOrDefault(name, 0);
    }

    public void clearChannels() {
        channels.clear();
        settings = null;
    }

    public void setChannel(String channel, int value) {
        if (channel(channel) == value) return;
        settings = null;
        if (value == 0) channels.remove(channel);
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

    // World offsets of every copy, three per copy, the first copy at no offset. The bounds are those of one copy.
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
        selectMachine(0);
        offsetX = offsetZ = 0;
        for (int axis = 0; axis < 3; axis++) chunkSnap[axis] = ChunkSnap.OFF;
        state = State.IDLE;
    }

    public static int clampY(int y) {
        return MathHelper.clamp_int(y, 0, MAX_Y);
    }

    // Reads only the state, so a caller can pick a projector without reading every plan.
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
        copy.readFromNBT(writeToNBT());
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

    public static ProjectorPlan read(ItemStack stack) {
        ProjectorPlan plan = new ProjectorPlan();
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag != null && tag.hasKey(TAG, Constants.NBT.TAG_COMPOUND)) plan.readFromNBT(tag.getCompoundTag(TAG));
        return plan;
    }

    public void write(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        tag.setTag(TAG, writeToNBT());
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Machine", machine);
        tag.setInteger("Version", FORMAT_VERSION);
        String machineClass = machineClass(machine);
        if (!machineClass.isEmpty()) tag.setString("MachineClass", machineClass);
        tag.setInteger("Master", master);
        NBTTagCompound channelTag = new NBTTagCompound();
        for (Map.Entry<String, Integer> entry : channels.entrySet())
            channelTag.setInteger(entry.getKey(), entry.getValue());
        tag.setTag("Channels", channelTag);
        tag.setInteger("HatchTier", hatchTier);
        NBTTagList roleList = new NBTTagList();
        for (Map.Entry<String, List<Integer>> entry : hatches.entrySet()) {
            NBTTagCompound roleTag = new NBTTagCompound();
            roleTag.setString("Role", entry.getKey());
            int[] ids = new int[entry.getValue()
                .size()];
            for (int rank = 0; rank < ids.length; rank++) ids[rank] = entry.getValue()
                .get(rank);
            roleTag.setIntArray("Ids", ids);
            roleList.appendTag(roleTag);
        }
        tag.setTag("HatchRoles", roleList);
        NBTTagList choiceList = new NBTTagList();
        for (Map.Entry<String, String> entry : choices.entrySet()) {
            if (choiceList.tagCount() >= MAX_CHOICES) break;
            NBTTagCompound choiceTag = new NBTTagCompound();
            choiceTag.setString("Group", entry.getKey());
            choiceTag.setString("Block", entry.getValue());
            choiceList.appendTag(choiceTag);
        }
        tag.setTag("Choices", choiceList);
        NBTTagList cellChoiceList = new NBTTagList();
        for (Map.Entry<Long, String> entry : cellChoices.entrySet()) {
            if (cellChoiceList.tagCount() >= MAX_CELL_CHOICES) break;
            NBTTagCompound cellTag = new NBTTagCompound();
            cellTag.setLong("Pos", entry.getKey());
            cellTag.setString("Block", entry.getValue());
            cellChoiceList.appendTag(cellTag);
        }
        tag.setTag("CellChoices", cellChoiceList);
        tag.setInteger("Facing", facing.getIndex());
        tag.setString("State", state.name());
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
        for (Object key : channelTag.func_150296_c()) {
            String name = (String) key;
            if (channels.size() >= MAX_CHANNELS || name.isEmpty() || name.length() > MAX_CHANNEL_NAME) continue;
            setChannel(name, MathHelper.clamp_int(channelTag.getInteger(name), 0, MAX_CHANNEL_VALUE));
        }
        hatchTier = tag.hasKey("HatchTier") ? MathHelper.clamp_int(tag.getInteger("HatchTier"), 0, MAX_HATCH_TIER)
            : DEFAULT_HATCH_TIER;
        hatches.clear();
        NBTTagList roleList = tag.getTagList("HatchRoles", Constants.NBT.TAG_COMPOUND);
        // Older plans named roles by a hash of hatch ids, which no spot carries any more.
        for (int i = 0; tag.getInteger("Version") >= KIND_ROLES_VERSION && i < roleList.tagCount(); i++) {
            NBTTagCompound roleTag = roleList.getCompoundTagAt(i);
            String role = roleTag.getString("Role");
            int[] ids = roleTag.getIntArray("Ids");
            for (int rank = ids.length - 1; rank >= 0; rank--) setHatch(role, rank, ids[rank]);
        }
        choices.clear();
        NBTTagList choiceList = tag.getTagList("Choices", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < choiceList.tagCount() && choices.size() < MAX_CHOICES; i++) {
            NBTTagCompound choiceTag = choiceList.getCompoundTagAt(i);
            String group = choiceTag.getString("Group"), block = choiceTag.getString("Block");
            if (group.isEmpty() || block.isEmpty()
                || group.length() > MAX_CHOICE_KEY
                || block.length() > MAX_CHOICE_KEY) continue;
            choices.put(group, block);
        }
        cellChoices.clear();
        NBTTagList cellChoiceList = tag.getTagList("CellChoices", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < cellChoiceList.tagCount() && cellChoices.size() < MAX_CELL_CHOICES; i++) {
            NBTTagCompound cellTag = cellChoiceList.getCompoundTagAt(i);
            String block = cellTag.getString("Block");
            if (block.isEmpty() || block.length() > MAX_CHOICE_KEY) continue;
            cellChoices.put(cellTag.getLong("Pos"), block);
        }
        facing = ExtendedFacing.byIndex(tag.getInteger("Facing"));
        state = parse(State.class, tag.getString("State"), State.IDLE);
        dimension = tag.getInteger("Dim");
        x = tag.getInteger("X");
        y = clampY(tag.getInteger("Y"));
        z = tag.getInteger("Z");
        groundSnap = !tag.hasKey("Ground") || tag.getBoolean("Ground");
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
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String name, E fallback) {
        for (E value : type.getEnumConstants()) {
            if (value.name()
                .equals(name)) return value;
        }
        return fallback;
    }
}
