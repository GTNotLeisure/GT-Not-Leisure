package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.client.projector.ProjectorBuildRequest;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class ProjectorTaskPacket extends ClientboundPacket {

    public static final byte IDLE = 0, RUNNING = 1, ORDER = 2, BUILT = 3, STATION = 4;
    private byte task;
    private long taskId;
    private long[] orders = new long[0];

    public ProjectorTaskPacket() {}

    public ProjectorTaskPacket(byte task, long taskId) {
        this(task, taskId, new long[0]);
    }

    public ProjectorTaskPacket(byte task, long taskId, long[] orders) {
        this.orders = orders;
        this.task = task;
        this.taskId = taskId;
    }

    @Override
    protected void read(ByteBuf buf) {
        task = buf.readByte();
        taskId = buf.readLong();
        orders = new long[buf.readUnsignedByte()];
        for (int i = 0; i < orders.length; i++) orders[i] = buf.readLong();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeByte(task);
        buf.writeLong(taskId);
        buf.writeByte(orders.length);
        for (long id : orders) buf.writeLong(id);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        minecraft.func_152344_a(() -> ProjectorBuildRequest.task(task, taskId, orders));
    }
}
