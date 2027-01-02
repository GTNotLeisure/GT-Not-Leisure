package com.science.gtnl.common.packet;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorDismantler;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPreparation;
import com.science.gtnl.common.projector.ProjectorServer;

import cpw.mods.fml.common.network.ByteBufUtils;
import io.netty.buffer.ByteBuf;

public class ProjectorActionPacket extends ServerboundPacket {

    public static final int UNDO = 0, DISMANTLE = 1, CANCEL = 2, QUICK_BUILD = 3;

    private int location, action;
    private long taskId;
    private NBTTagCompound confirmed;

    public ProjectorActionPacket() {}

    public ProjectorActionPacket(int location, int action, ItemStack projector) {
        taskId = ProjectorServer.taskId(projector);
        if (action != CANCEL) confirmed = (NBTTagCompound) projector.getTagCompound()
            .getCompoundTag(ProjectorPlan.TAG)
            .copy();
        this.location = location;
        this.action = action;
    }

    @Override
    protected void read(ByteBuf buf) {
        location = buf.readInt();
        action = buf.readByte();
        taskId = buf.readLong();
        if (action != CANCEL) confirmed = ByteBufUtils.readTag(buf);
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(location);
        buf.writeByte(action);
        buf.writeLong(taskId);
        if (action != CANCEL) ByteBufUtils.writeTag(buf, confirmed);
    }

    @Override
    public void handleServer(EntityPlayerMP player) {
        ServerThreadUtil.addScheduledTask(() -> {
            if (action == CANCEL) {
                ProjectorServer.cancel(player, location, taskId);
                return;
            }
            if (action != UNDO && action != DISMANTLE && action != QUICK_BUILD) return;
            ProjectorServer.writePlans(player);
            ItemStack tool = ProjectorServer.projectorAt(player, location);
            if (tool == null || !tool.hasTagCompound()
                || ProjectorServer.taskId(tool) != taskId
                || !tool.getTagCompound()
                    .getCompoundTag(ProjectorPlan.TAG)
                    .equals(confirmed)) {
                ProjectorServer.refuse(player, "plan_changed");
                return;
            }
            if (action == QUICK_BUILD)
                ProjectorPreparation.request(player, location, ProjectorPreparation.Kind.QUICK_BUILD);
            else if (action == UNDO) ProjectorDismantler.undo(player, location);
            else ProjectorBuilder.requestDismantle(player, location);
        });
    }
}
