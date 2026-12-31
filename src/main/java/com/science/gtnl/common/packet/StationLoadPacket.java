package com.science.gtnl.common.packet;

import java.lang.ref.WeakReference;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.gtnllib.network.ClientboundPacket;
import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.StationSnapshot;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class StationLoadPacket extends ClientboundPacket {

    private static WeakReference<TileEntityProjectorStation> current = new WeakReference<>(null);
    private static long requested, received;
    private static int serial;
    private static NBTTagCompound cached;

    private int sequence, running, waiting, blocked;

    public StationLoadPacket() {}

    // Waila only requests NBT for the port. All shell blocks share the same short-lived result.
    @SideOnly(Side.CLIENT)
    public static NBTTagCompound query(TileEntityProjectorStation station) {
        long now = station.getWorldObj()
            .getTotalWorldTime();
        if (current.get() != station) {
            current = new WeakReference<>(station);
            requested = now - 10;
            cached = null;
        }
        if (now - requested >= 10) {
            requested = now;
            ScienceNotLeisure.network.sendToServer(new Request(station, ++serial));
        }
        return now - received <= 20 ? cached : null;
    }

    @Override
    protected void read(ByteBuf buf) {
        sequence = buf.readInt();
        running = buf.readByte();
        waiting = buf.readUnsignedByte();
        blocked = buf.readUnsignedByte();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(sequence);
        buf.writeByte(running);
        buf.writeByte(waiting);
        buf.writeByte(blocked);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        minecraft.func_152344_a(() -> {
            TileEntityProjectorStation tile = current.get();
            if (serial != sequence || tile == null || tile.getWorldObj() != minecraft.theWorld) return;
            received = minecraft.theWorld.getTotalWorldTime();
            cached = null;
            if (running < 0) return;
            cached = new NBTTagCompound();
            cached.setInteger("Running", running);
            cached.setInteger("Waiting", waiting);
            cached.setInteger("Blocked", blocked);
        });
    }

    public static class Request extends ServerboundPacket {

        private int sequence, x, y, z;

        public Request() {}

        private Request(TileEntityProjectorStation tile, int sequence) {
            this.sequence = sequence;
            x = tile.xCoord;
            y = tile.yCoord;
            z = tile.zCoord;
        }

        @Override
        protected void read(ByteBuf buf) {
            sequence = buf.readInt();
            x = buf.readInt();
            y = buf.readUnsignedByte();
            z = buf.readInt();
        }

        @Override
        protected void write(ByteBuf buf) {
            buf.writeInt(sequence);
            buf.writeInt(x);
            buf.writeByte(y);
            buf.writeInt(z);
        }

        @Override
        public void handleServer(EntityPlayerMP player) {
            ServerThreadUtil.addScheduledTask(() -> {
                if (!ProjectorServer.STATION_LOAD.pass(player.getUniqueID()) || player.getDistanceSq(x, y, z) > 256
                    || !player.worldObj.blockExists(x, y, z)) return;
                NBTTagCompound tag = new NBTTagCompound();
                if (player.worldObj.getTileEntity(x, y, z) instanceof TileEntityProjectorStation tile
                    && tile.canUse(player)
                    && BlockLoader.projectorStation.isComplete(tile)) StationSnapshot.describeLoad(tile, player, tag);
                StationLoadPacket reply = new StationLoadPacket();
                reply.sequence = sequence;
                reply.running = tag.hasKey("Running") ? tag.getInteger("Running") : -1;
                reply.waiting = tag.getInteger("Waiting");
                reply.blocked = tag.getInteger("Blocked");
                ScienceNotLeisure.network.sendTo(reply, player);
            });
        }
    }
}
