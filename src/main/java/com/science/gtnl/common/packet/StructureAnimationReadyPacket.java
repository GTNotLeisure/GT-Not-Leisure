package com.science.gtnl.common.packet;

import net.minecraft.entity.player.EntityPlayerMP;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.common.projector.ProjectorDismantler;

import io.netty.buffer.ByteBuf;

public class StructureAnimationReadyPacket extends ServerboundPacket {

    private int job;

    public StructureAnimationReadyPacket() {}

    public StructureAnimationReadyPacket(int job) {
        this.job = job;
    }

    @Override
    protected void read(ByteBuf buf) {
        job = buf.readInt();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(job);
    }

    @Override
    public void handleServer(EntityPlayerMP player) {
        ServerThreadUtil.addScheduledTask(() -> ProjectorDismantler.ready(player, job));
    }
}
