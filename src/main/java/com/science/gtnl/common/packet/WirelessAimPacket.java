package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.gtnllib.network.ClientboundPacket;
import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.wireless.WirelessAimHud;
import com.science.gtnl.common.wireless.WirelessAim;
import com.science.gtnl.common.wireless.WirelessAim.Link;
import com.science.gtnl.common.wireless.WirelessAim.Report;
import com.science.gtnl.common.wireless.WirelessChannelManager.Address;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class WirelessAimPacket extends ClientboundPacket {

    private static final Link[] LINKS = Link.values();

    private int sequence;
    private Report report;

    public WirelessAimPacket() {}

    private WirelessAimPacket(int sequence, Report report) {
        this.sequence = sequence;
        this.report = report;
    }

    @Override
    protected void read(ByteBuf buf) {
        sequence = buf.readInt();
        Link link = LINKS[buf.readUnsignedByte() % LINKS.length];
        report = new Report(link, ByteBufUtils.readUTF8String(buf), ByteBufUtils.readUTF8String(buf));
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(sequence);
        buf.writeByte(
            report.link()
                .ordinal());
        ByteBufUtils.writeUTF8String(buf, report.state());
        ByteBufUtils.writeUTF8String(buf, report.name());
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        minecraft.func_152344_a(() -> WirelessAimHud.receive(sequence, report));
    }

    public static class Request extends ServerboundPacket {

        private int sequence, dimension, x, y, z, side;

        public Request() {}

        public Request(int sequence, Address target) {
            this.sequence = sequence;
            dimension = target.dimension();
            x = target.x();
            y = target.y();
            z = target.z();
            side = target.side()
                .ordinal();
        }

        @Override
        protected void read(ByteBuf buf) {
            sequence = buf.readInt();
            dimension = buf.readInt();
            x = buf.readInt();
            y = buf.readUnsignedByte();
            z = buf.readInt();
            side = buf.readUnsignedByte();
        }

        @Override
        protected void write(ByteBuf buf) {
            buf.writeInt(sequence);
            buf.writeInt(dimension);
            buf.writeInt(x);
            buf.writeByte(y);
            buf.writeInt(z);
            buf.writeByte(side);
        }

        @Override
        public void handleServer(EntityPlayerMP player) {
            ServerThreadUtil.addScheduledTask(() -> {
                Report report = WirelessAim
                    .report(player, new Address(dimension, x, y, z, ForgeDirection.getOrientation(side)));
                if (report != null) ScienceNotLeisure.network.sendTo(new WirelessAimPacket(sequence, report), player);
            });
        }
    }
}
