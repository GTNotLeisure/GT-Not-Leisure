package com.science.gtnl.client.projector;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.packet.ProjectorActionPacket;
import com.science.gtnl.common.packet.ProjectorBuildPacket;
import com.science.gtnl.common.packet.ProjectorTaskPacket;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.config.MachineConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorBuildRequest {

    public static final long CONFIRM_MILLIS = 3000;
    public static final int CLEAR_PLAN = -2, CLEAR_HATCHES = -3;
    private static int armed = -1;
    private static long armedAt;
    private static ItemStack armedTool;
    private static byte task;
    private static long taskId;

    private ProjectorBuildRequest() {}

    public static boolean canBuild() {
        return ProjectorClient.plan != null && canBuild(ProjectorClient.plan);
    }

    public static void task(byte state, long id) {
        task = state;
        taskId = id;
        reset();
    }

    public static boolean canCancel() {
        return cancelBlocked() == null;
    }

    public static String cancelBlocked() {
        if (task == ProjectorTaskPacket.IDLE) return "idle";
        int slot = ProjectorClient.activeSlot();
        if (slot == Integer.MIN_VALUE) return "other_tool";
        return ProjectorServer.taskId(ProjectorServer.projectorAt(Minecraft.getMinecraft().thePlayer, slot)) == taskId
            ? null
            : "other_tool";
    }

    public static String taskStatus() {
        return task == ProjectorTaskPacket.ORDER ? "order" : task == ProjectorTaskPacket.RUNNING ? "running" : null;
    }

    public static String commonBlocked(ProjectorPlan plan) {
        if (!MachineConfig.projector.buildEnabled) return "disabled";
        if (plan == null || !plan.hasMachine()
            || !plan.isPlaced()
            || plan.dimension != Minecraft.getMinecraft().thePlayer.dimension) return "not_placed";
        return task == ProjectorTaskPacket.RUNNING || StructureAnimations.ownActive() ? "running" : null;
    }

    public static String structureBlocked(ProjectorPlan plan, boolean build) {
        String common = commonBlocked(plan);
        if (common != null) return common;
        ProjectorStructure structure = ProjectorStructures.get(plan.settings());
        if (structure == null) return "checking";
        if (structure.isTooBig()) return "too_big";
        if (!structure.limit.isEmpty()) return "limit";
        if (!structure.failure.isEmpty() || structure.isEmpty()) return "failed";
        if (plan == ProjectorClient.plan && structure == ProjectorClient.structure && ProjectorClient.placed) {
            if (ProjectorClient.stackShrunk()) return "too_big";
            if (build && (ProjectorClient.tooHigh || ProjectorClient.tooLow)) return "height";
        } else {
            int[] single = structure.worldBounds(plan.facing);
            int[] offsets = plan.stackOffsets(single);
            if (!ProjectorBuilder.fits(structure, single, offsets)) return "too_big";
            int[] bounds = offsets.length == 3 ? single : ProjectorPlan.stackedBounds(single, offsets);
            if (build && (plan.y + bounds[1] < 0 || plan.y + bounds[4] > ProjectorPlan.MAX_Y)) return "height";
        }
        return null;
    }

    public static String blocked(ProjectorPlan plan) {
        String reason = structureBlocked(plan, true);
        if (reason != null) return reason;
        ProjectorCheck check = ProjectorClient.CHECK;
        if (!check.isActive()) return "checking";
        if (check.buildable() || !check.covers(plan)) return null;
        if (!check.scanned) return "checking";
        if (check.missing > 0 || check.wrong > 0) return "kept";
        return check.unloaded > 0 ? "unloaded" : "complete";
    }

    public static boolean canBuild(ProjectorPlan plan) {
        return blocked(plan) == null;
    }

    public static boolean canDismantle() {
        return structureBlocked(ProjectorClient.plan, false) == null;
    }

    private static ItemStack activeTool() {
        int slot = ProjectorClient.activeSlot();
        return slot == Integer.MIN_VALUE ? null : ProjectorServer.projectorAt(Minecraft.getMinecraft().thePlayer, slot);
    }

    public static boolean armed(int action) {
        return armed == action && Minecraft.getSystemTime() - armedAt < CONFIRM_MILLIS
            && (action < 0 || armedTool != null && armedTool == activeTool());
    }

    public static void reset() {
        armed = -1;
        armedTool = null;
    }

    public static boolean confirm(int action) {
        if (armed(action)) {
            reset();
            return true;
        }
        armed = action;
        armedTool = action < 0 ? null : activeTool();
        armedAt = Minecraft.getSystemTime();
        return false;
    }

    public static void act(int action) {
        int location = ProjectorClient.activeSlot();
        if (location == Integer.MIN_VALUE) return;
        if (action == ProjectorActionPacket.CANCEL) {
            if (!canCancel()) return;
            reset();
        } else {
            if (action == ProjectorActionPacket.UNDO ? commonBlocked(ProjectorClient.plan) != null : !canDismantle())
                return;
            if (!confirm(action)) return;
        }
        ItemStack tool = activeTool();
        if (tool == null || !tool.hasTagCompound()) return;
        ScienceNotLeisure.network.sendToServer(new ProjectorActionPacket(location, action, tool));
    }

    public static void send() {
        send(ProjectorClient.activeSlot());
    }

    public static void send(int location) {
        if (location == 0) location = ProjectorClient.activeSlot();
        if (location == Integer.MIN_VALUE || location != ProjectorClient.activeSlot() || !canBuild()) return;
        ScienceNotLeisure.network.sendToServer(new ProjectorBuildPacket(location));
    }
}
