package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.client.projector.ProjectorClient;
import com.science.gtnl.common.projector.ProjectorCapture;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class ProjectorHiddenResultPacket extends ClientboundPacket {

    private int x, y, z;
    private long[] positions = new long[0];

    public ProjectorHiddenResultPacket() {}

    public ProjectorHiddenResultPacket(int x, int y, int z, long[] positions) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.positions = positions;
    }

    @Override
    protected void read(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        int size = buf.readInt();
        if (size < 0 || size > ProjectorCapture.MAX_HIDDEN || size * 8 > buf.readableBytes())
            throw new IllegalArgumentException("Invalid projector result");
        positions = new long[size];
        for (int i = 0; i < size; i++) positions[i] = buf.readLong();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeInt(positions.length);
        for (long position : positions) buf.writeLong(position);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        runInWorld(minecraft, () -> ProjectorClient.CHECK.hide(x, y, z, positions));
    }
}
