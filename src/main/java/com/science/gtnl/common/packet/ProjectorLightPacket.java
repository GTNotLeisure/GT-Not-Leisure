package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.common.projector.ProjectorRemoteLight;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class ProjectorLightPacket extends ClientboundPacket {

    private int dimension, minChunkX, minChunkZ, maxChunkX, maxChunkZ;

    public ProjectorLightPacket() {}

    public ProjectorLightPacket(int dimension, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        this.dimension = dimension;
        this.minChunkX = minChunkX;
        this.minChunkZ = minChunkZ;
        this.maxChunkX = maxChunkX;
        this.maxChunkZ = maxChunkZ;
    }

    @Override
    protected void read(ByteBuf buf) {
        dimension = buf.readInt();
        minChunkX = buf.readInt();
        minChunkZ = buf.readInt();
        maxChunkX = buf.readInt();
        maxChunkZ = buf.readInt();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(dimension);
        buf.writeInt(minChunkX);
        buf.writeInt(minChunkZ);
        buf.writeInt(maxChunkX);
        buf.writeInt(maxChunkZ);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        runInWorld(minecraft, () -> ProjectorRemoteLight.leave(dimension, minChunkX, minChunkZ, maxChunkX, maxChunkZ));
    }
}
