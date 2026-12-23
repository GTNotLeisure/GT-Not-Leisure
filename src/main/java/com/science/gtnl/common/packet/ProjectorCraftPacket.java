package com.science.gtnl.common.packet;

import net.minecraft.entity.player.EntityPlayerMP;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.common.projector.ProjectorBuilder;

import io.netty.buffer.ByteBuf;

public class ProjectorCraftPacket extends ServerboundPacket {

    private int location;
    private boolean full;

    public ProjectorCraftPacket() {}

    public ProjectorCraftPacket(int location, boolean full) {
        this.location = location;
        this.full = full;
    }

    @Override
    protected void read(ByteBuf buf) {
        location = buf.readInt();
        full = buf.readBoolean();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(location);
        buf.writeBoolean(full);
    }

    @Override
    public void handleServer(EntityPlayerMP player) {
        ServerThreadUtil.addScheduledTask(() -> ProjectorBuilder.requestOrder(player, location, full));
    }
}
