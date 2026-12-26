package com.science.gtnl.client.projector;

import net.minecraft.client.Minecraft;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.packet.ProjectorActionPacket;
import com.science.gtnl.common.packet.ProjectorBuildPacket;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.config.MachineConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorBuildRequest {

    public static final long CONFIRM_MILLIS = 3000;
    public static final int CLEAR_PLAN = -2, CLEAR_HATCHES = -3;
    private static int armed = -1;
    private static long armedAt;

    private ProjectorBuildRequest() {}

    public static boolean canBuild() {
        return ProjectorClient.plan != null && canBuild(ProjectorClient.plan);
    }

    public static boolean canBuild(ProjectorPlan plan) {
        ProjectorCheck check = ProjectorClient.CHECK;
        return MachineConfig.projector.buildEnabled && check.isActive()
            && (check.buildable() || !check.covers(plan))
            && !ProjectorStructures.isCutOff(plan)
            && !StructureAnimations.ownActive();
    }

    public static boolean canDismantle() {
        ProjectorPlan plan = ProjectorClient.plan;
        return MachineConfig.projector.buildEnabled && plan != null
            && plan.isPlaced()
            && !StructureAnimations.ownActive();
    }

    public static boolean armed(int action) {
        return armed == action && Minecraft.getSystemTime() - armedAt < CONFIRM_MILLIS;
    }

    public static void reset() {
        armed = -1;
    }

    public static boolean confirm(int action) {
        if (armed(action)) {
            armed = -1;
            return true;
        }
        armed = action;
        armedAt = Minecraft.getSystemTime();
        return false;
    }

    public static void act(int action) {
        int location = ProjectorClient.activeSlot();
        if (location == Integer.MIN_VALUE) return;
        if (action == ProjectorActionPacket.CANCEL) armed = -1;
        else if (!confirm(action)) return;
        ScienceNotLeisure.network.sendToServer(new ProjectorActionPacket(location, action));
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
