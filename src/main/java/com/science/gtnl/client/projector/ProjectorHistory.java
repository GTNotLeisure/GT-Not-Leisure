package com.science.gtnl.client.projector;

import java.util.ArrayDeque;

import net.minecraft.client.Minecraft;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.ChunkSnap;
import com.science.gtnl.common.projector.ProjectorPlan.State;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorHistory {

    private static final int LIMIT = 100;
    private static final long REPEAT_NANOS = 600_000_000L;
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
        active = null;
    }

    // The network uses zero for the current hand, even when switching between two projectors.
    public static ProjectorHistory open(int location, ProjectorPlan plan) {
        int slot = location == 0 ? Minecraft.getMinecraft().thePlayer.inventory.currentItem + 1 : location;
        Pose pose = new Pose(plan);
        if (active == null || active.slot != slot || !active.current.pose.equals(pose))
            active = new ProjectorHistory(slot, pose);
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

    public void recordMove(ProjectorPlan plan, int axis, int step) {
        Pose next = new Pose(plan);
        if (next.equals(current.pose)) return;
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

    // A zero step denotes live text input. A pause while typing does not end the edit.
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
        if (from.isEmpty() || plan.state == State.ANCHORED) return false;
        (forward ? undo : redo).addLast(current);
        current = from.removeLast();
        current.pose.apply(plan);
        lastAxis = -1;
        return true;
    }

    private record Frame(Pose pose, Point origin) {}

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

    // Only placement data belongs here. Material choices and hatches can contain thousands of entries.
    private record Pose(int machine, State state, int dimension, ExtendedFacing facing, Point position, Point offset,
        boolean ground, boolean pivot, ChunkSnap snapX, ChunkSnap snapY, ChunkSnap snapZ, Point count, Point gap) {

        private Pose(ProjectorPlan plan) {
            this(
                plan.machine,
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
