package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EntityDiggingFX;
import net.minecraft.world.World;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.common.network.NetworkRegistry.TargetPoint;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class ProjectorStationBreakPacket extends ClientboundPacket {

    private int x, y, z;

    public ProjectorStationBreakPacket() {}

    private ProjectorStationBreakPacket(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static void send(World world, int x, int y, int z) {
        ScienceNotLeisure.network.sendToAllAround(
            new ProjectorStationBreakPacket(x, y, z),
            new TargetPoint(world.provider.dimensionId, x + 0.5, y + 1.5, z + 0.5, 32));
    }

    @Override
    protected void read(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readUnsignedByte();
        z = buf.readInt();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeByte(y);
        buf.writeInt(z);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        runInWorld(minecraft, () -> spawnFragments(minecraft));
    }

    @SideOnly(Side.CLIENT)
    private void spawnFragments(Minecraft minecraft) {
        World world = minecraft.theWorld;
        int fragments = switch (minecraft.gameSettings.particleSetting) {
            case 0 -> 8;
            case 1 -> 4;
            default -> 1;
        };
        for (int i = 0; i < 27; i++) {
            double cx = x + i % 3 - 0.5, cy = y + i / 9 + 0.5, cz = z + i / 3 % 3 - 0.5;
            for (int j = 0; j < fragments; j++) {
                double dx = world.rand.nextDouble() - 0.5;
                double dy = world.rand.nextDouble() - 0.5;
                double dz = world.rand.nextDouble() - 0.5;
                minecraft.effectRenderer.addEffect(
                    new EntityDiggingFX(world, cx + dx, cy + dy, cz + dz, dx, dy, dz, BlockLoader.projectorStation, 0));
            }
        }
    }
}
