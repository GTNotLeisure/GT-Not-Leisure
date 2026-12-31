package com.science.gtnl.client.projector;

import java.util.ArrayDeque;

import net.minecraft.client.Minecraft;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.ChunkSnap;
import com.science.gtnl.common.projector.ProjectorPlan.Settings;
import com.science.gtnl.common.projector.ProjectorPlan.State;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

@SideOnly(Side.CLIENT)
public class ProjectorHistory {

    private static final int LIMIT = 100;
    private static final long REPEAT_NANOS = 600_000_000L;
    private static final Int2ObjectOpenHashMap<ProjectorHistory> histories = new Int2ObjectOpenHashMap<>();
    private static ProjectorHistory active;

    private final int slot;
    private final ArrayDeque<Frame> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private Frame current;
    private int lastAxis = -1, lastStep;
    private long lastMove;

    private ProjectorHistory(int slot, Pose pose) {
        this.slot = slot;
        current = new Frame(pose, pose.position);
    }

    public static void clear() {
        histories.clear();
        active = null;
    }

    public static void forget(int slot) {
        if (histories.remove(slot) == active) active = null;
    }

    // Location 0 is whatever is held, so the hotbar slot has to tell two held projectors apart.
    public static ProjectorHistory open(int location, ProjectorPlan plan) {
        int slot = location == 0 ? Minecraft.getMinecraft().thePlayer.inventory.currentItem + 1 : location;
        Pose pose = new Pose(plan);
        if (active == null || active.slot != slot) {
            active = histories.get(slot);
            if (active != null) active.lastAxis = -1;
        }
        if (active == null || !active.current.pose.equals(pose)) {
            active = new ProjectorHistory(slot, pose);
            histories.put(slot, active);
        } else
            if (active.current.pose.settings != pose.settings) active.current = new Frame(pose, active.current.origin);
        return active;
    }

    public void reset(ProjectorPlan plan) {
        undo.clear();
        redo.clear();
        Pose pose = new Pose(plan);
        current = new Frame(pose, pose.position);
        lastAxis = -1;
    }

    public void record(ProjectorPlan plan) {
        recordMove(plan, -1, 0);
    }

    public void recordDesign(ProjectorPlan plan) {
        if (plan.settings() != current.pose.settings) {
            record(plan);
        } else if (current.sameKind != ClientConfig.projector.sameKind
            || current.sameCasing != ClientConfig.projector.sameCasing) {
                current = new Frame(current.pose, current.origin);
            }
    }

    public void recordMove(ProjectorPlan plan, int axis, int step) {
        Pose next = new Pose(plan);
        if (next.equals(current.pose)) {
            if (next.settings != current.pose.settings) current = new Frame(next, current.origin);
            return;
        }
        Point origin = current.origin;
        Point before = current.pose.position;
        Point after = next.position;
        Point reference = new Point(
            before.x == after.x ? origin.x : after.x,
            before.y == after.y ? origin.y : after.y,
            before.z == after.z ? origin.z : after.z);
        remember(next, reference, axis, step);
    }

    public void recordSnap(ProjectorPlan plan, int[] origin) {
        Pose next = new Pose(plan);
        if (!next.equals(current.pose)) remember(next, new Point(origin), -1, 0);
    }

    // Step 0 stands for live text input, which stays one edit however long the typing pauses.
    public static void finishTyping() {
        if (active != null && active.lastStep == 0) active.lastAxis = -1;
    }

    private void remember(Pose next, Point origin, int axis, int step) {
        long now = System.nanoTime();
        boolean repeat = axis >= 0 && lastAxis == axis
            && lastStep == step
            && (step == 0 || now - lastMove <= REPEAT_NANOS);
        if (repeat && next.equals(undo.getLast().pose)) {
            current = undo.removeLast();
            lastAxis = -1;
            return;
        }
        if (!repeat) {
            if (undo.size() == LIMIT) undo.removeFirst();
            undo.addLast(current);
        }
        redo.clear();
        current = new Frame(next, origin);
        lastMove = now;
        lastAxis = axis;
        lastStep = step;
    }

    public void origin(int[] target) {
        current.origin.write(target);
    }

    public boolean restore(ProjectorPlan plan, boolean forward) {
        ArrayDeque<Frame> from = forward ? redo : undo;
        if (from.isEmpty()) return false;
        (forward ? undo : redo).addLast(current);
        current = from.removeLast();
        current.pose.apply(plan);
        lastAxis = -1;
        return true;
    }

    public boolean restoreEditor(ProjectorPlan plan, boolean forward) {
        Frame before = current;
        if (!restore(plan, forward)) return false;
        if (before.pose.settings != current.pose.settings) {
            if (before.sameKind != current.sameKind) ClientConfig.projector.sameKind = current.sameKind;
            if (before.sameCasing != current.sameCasing) ClientConfig.projector.sameCasing = current.sameCasing;
        }
        return true;
    }

    private record Frame(Pose pose, Point origin, boolean sameKind, boolean sameCasing) {

        private Frame(Pose pose, Point origin) {
            this(pose, origin, ClientConfig.projector.sameKind, ClientConfig.projector.sameCasing);
        }
    }

    private record Point(int x, int y, int z) {

        private Point(int[] values) {
            this(values[0], values[1], values[2]);
        }

        private void write(int[] values) {
            values[0] = x;
            values[1] = y;
            values[2] = z;
        }
    }

    // Consecutive placement edits share one immutable design snapshot.
    private record Pose(Settings settings, State state, int dimension, ExtendedFacing facing, Point position,
        Point offset, boolean ground, boolean pivot, ChunkSnap snapX, ChunkSnap snapY, ChunkSnap snapZ, Point count,
        Point gap) {

        private Pose(ProjectorPlan plan) {
            this(
                plan.settings(),
                plan.state,
                plan.dimension,
                plan.facing,
                new Point(plan.x, plan.y, plan.z),
                new Point(plan.offsetX, plan.verticalOffset, plan.offsetZ),
                plan.groundSnap,
                plan.centerPivot,
                plan.chunkSnap[0],
                plan.chunkSnap[1],
                plan.chunkSnap[2],
                new Point(plan.stackCount),
                new Point(plan.stackGap));
        }

        private void apply(ProjectorPlan plan) {
            plan.restoreSettings(settings);
            plan.state = state;
            plan.dimension = dimension;
            plan.facing = facing;
            plan.x = position.x;
            plan.y = position.y;
            plan.z = position.z;
            plan.offsetX = offset.x;
            plan.verticalOffset = offset.y;
            plan.offsetZ = offset.z;
            plan.groundSnap = ground;
            plan.centerPivot = pivot;
            plan.chunkSnap[0] = snapX;
            plan.chunkSnap[1] = snapY;
            plan.chunkSnap[2] = snapZ;
            count.write(plan.stackCount);
            gap.write(plan.stackGap);
        }
    }
}
