package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.client.projector.ProjectorBuildRequest;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class ProjectorTaskPacket extends ClientboundPacket {

    public static final byte IDLE = 0, RUNNING = 1, ORDER = 2, BUILT = 3;
    private byte task;
    private long taskId;

    public ProjectorTaskPacket() {}

    public ProjectorTaskPacket(byte task, long taskId) {
        this.task = task;
        this.taskId = taskId;
    }

    @Override
    protected void read(ByteBuf buf) {
        task = buf.readByte();
        taskId = buf.readLong();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeByte(task);
        buf.writeLong(taskId);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        minecraft.func_152344_a(() -> ProjectorBuildRequest.task(task, taskId));
    }
}
