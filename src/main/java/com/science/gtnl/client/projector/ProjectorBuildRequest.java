package com.science.gtnl.client.projector;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.packet.ProjectorActionPacket;
import com.science.gtnl.common.packet.ProjectorBuildPacket;
import com.science.gtnl.common.packet.ProjectorTaskPacket;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.MachineConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.structure.error.StructureError;

@SideOnly(Side.CLIENT)
public class ProjectorBuildRequest {

    public static final long CONFIRM_MILLIS = 3000;
    public static final int CLEAR_PLAN = -2, CLEAR_HATCHES = -3;
    private static int armed = -1;
    private static long armedAt;
    private static ItemStack armedTool;
    private static byte task;
    private static long taskId;
    private static long[] orders = new long[0];
    private static ProjectorPlan.Settings requested;

    private ProjectorBuildRequest() {}

    public static boolean canBuild() {
        return ProjectorClient.plan != null && canBuild(ProjectorClient.plan);
    }

    public static void task(byte state, long id, long... active) {
        if (state == ProjectorTaskPacket.BUILT) {
            rememberBuilt(id);
            return;
        }
        if (state == ProjectorTaskPacket.IDLE) requested = null;
        orders = active;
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
        long id = ProjectorServer.taskId(ProjectorServer.projectorAt(Minecraft.getMinecraft().thePlayer, slot));
        if (id == taskId) return null;
        for (long order : orders) if (id == order) return null;
        return "other_tool";
    }

    public static String taskStatus() {
        return switch (task) {
            case ProjectorTaskPacket.ORDER -> "order";
            case ProjectorTaskPacket.RUNNING, ProjectorTaskPacket.STATION -> "running";
            default -> null;
        };
    }

    public static String commonBlocked(ProjectorPlan plan) {
        return commonBlocked(plan, false);
    }

    private static String commonBlocked(ProjectorPlan plan, boolean delegate) {
        if (!MachineConfig.projector.buildEnabled) return "disabled";
        if (plan == null || !plan.hasMachine()
            || !plan.isPlaced()
            || plan.dimension != Minecraft.getMinecraft().thePlayer.dimension) return "not_placed";
        if (task == ProjectorTaskPacket.STATION && delegate) return null;
        return task == ProjectorTaskPacket.RUNNING || task == ProjectorTaskPacket.STATION
            || StructureAnimations.ownActive() ? "running" : null;
    }

    public static String structureBlocked(ProjectorPlan plan, boolean build) {
        return structureBlocked(plan, build, false);
    }

    private static String structureBlocked(ProjectorPlan plan, boolean build, boolean delegate) {
        String common = commonBlocked(plan, delegate);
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
        return blocked(plan, false);
    }

    static String blocked(ProjectorPlan plan, boolean delegate) {
        String reason = structureBlocked(plan, true, delegate);
        if (reason != null) return reason;
        ProjectorCheck check = ProjectorClient.CHECK;
        // Only the station can survey chunks outside the client's view distance.
        if (delegate && (!check.isActive() || !check.scanned || check.unloaded > 0)) return null;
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

    // The locked controller already includes the displacement. Only the next following projection uses these offsets.
    static ProjectorPlan forBuild(ProjectorPlan plan) {
        if (!ClientConfig.projector.resetOffsetsOnBuild
            || plan.offsetX == 0 && plan.verticalOffset == 0 && plan.offsetZ == 0) return plan;
        ProjectorPlan next = plan.copy();
        next.clearOffsets();
        return next;
    }

    private static boolean prepare(int location) {
        ProjectorPlan plan = ProjectorClient.plan;
        ProjectorPlan next = forBuild(plan);
        if (next != plan) {
            if (!ProjectorClient.send(location, next)) return false;
            ProjectorHistory.open(location, plan)
                .record(next);
        }
        requested = next.settings();
        return true;
    }

    public static void quickBuild() {
        String reason = blocked(ProjectorClient.plan);
        if (reason == null && !ProjectorClient.CHECK.covers(ProjectorClient.plan)) reason = "checking";
        if (reason == null && ProjectorClient.CHECK.scanned && ProjectorClient.CHECK.missing == 0) reason = "kept";
        if (reason != null) {
            ProjectorInput.hint(ProjectorHud.LANG + "blocked." + reason);
            return;
        }
        ItemStack tool = activeTool();
        int location = ProjectorClient.activeSlot();
        if (tool == null || !tool.hasTagCompound() || !prepare(location)) return;
        ScienceNotLeisure.network
            .sendToServer(new ProjectorActionPacket(location, ProjectorActionPacket.QUICK_BUILD, tool));
    }

    public static void send(int location) {
        if (location == 0) location = ProjectorClient.activeSlot();
        if (location == Integer.MIN_VALUE || location != ProjectorClient.activeSlot() || !canBuild()) return;
        if (!prepare(location)) return;
        ScienceNotLeisure.network.sendToServer(new ProjectorBuildPacket(location));
    }

    private static void rememberBuilt(long id) {
        if (requested == null || id == 0) return;
        // A long-running build may finish after the player switches tools or edits the design.
        for (ItemStack stack : ProjectorClient.carried(Minecraft.getMinecraft().thePlayer)) {
            if (ProjectorServer.taskId(stack) != id) continue;
            ProjectorPlan plan = ProjectorPlan.read(stack);
            if (requested.equals(plan.settings())) ProjectorDesigns.get()
                .built(plan);
            break;
        }
        requested = null;
    }

    public static void unformed(int machine, int count, List<StructureError> errors, int total) {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null || !ProjectorMachines.isSupported(machine)) return;
        IChatComponent title = new ChatComponentTranslation(
            ProjectorServer.LANG + (count > 1 ? "unformed_many" : "unformed"),
            ProjectorMachines.stackOf(machine)
                .getDisplayName(),
            count);
        title.getChatStyle()
            .setColor(EnumChatFormatting.YELLOW);
        player.addChatMessage(title);
        for (StructureError error : errors) {
            for (String line : reasonOf(error).split("\n")) player.addChatMessage(new ChatComponentText("  " + line));
        }
        if (total > errors.size()) player.addChatMessage(
            new ChatComponentTranslation(ProjectorServer.LANG + "unformed_more", total - errors.size()));
    }

    private static String reasonOf(StructureError error) {
        try {
            return error.getDisplayString();
        } catch (RuntimeException | LinkageError e) {
            return error.getId()
                .name();
        }
    }
}
