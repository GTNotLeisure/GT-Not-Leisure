package com.science.gtnl.common.packet;

import java.nio.charset.StandardCharsets;

import net.minecraft.entity.player.EntityPlayerMP;

import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.common.nac.NacChatServer;

import io.netty.buffer.ByteBuf;

public class NacChatRequestPacket extends ServerboundPacket {

    private long nonce;
    private int turn;
    private int model;
    private int effort;
    private boolean observe;
    private String text;

    public NacChatRequestPacket() {}

    public NacChatRequestPacket(long nonce, int model, int effort, boolean observe, String text) {
        this(nonce, model, effort, observe, text, 0);
    }

    public NacChatRequestPacket(long nonce, int model, int effort, boolean observe, String text, int turn) {
        this.nonce = nonce;
        this.turn = turn;
        this.model = model;
        this.effort = effort;
        this.observe = observe;
        this.text = text;
    }

    @Override
    protected void read(ByteBuf buf) {
        if (buf.readableBytes() < 11 || buf.readableBytes() > 4111) return;
        nonce = buf.readLong();
        model = buf.readByte();
        effort = buf.readByte();
        int flags = buf.readUnsignedByte();
        if (flags > 3) return;
        observe = (flags & 1) != 0;
        if ((flags & 2) != 0) {
            if (buf.readableBytes() < 4) return;
            turn = buf.readInt();
        }
        String decoded = buf.toString(buf.readerIndex(), buf.readableBytes(), StandardCharsets.UTF_8);
        buf.skipBytes(buf.readableBytes());
        if (decoded.length() <= 1024) text = decoded;
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeLong(nonce)
            .writeByte(model)
            .writeByte(effort)
            .writeByte((observe ? 1 : 0) | (turn != 0 ? 2 : 0));
        if (turn != 0) buf.writeInt(turn);
        buf.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void handleServer(EntityPlayerMP sender) {
        if (text != null) NacChatServer.receive(sender, nonce, model, text, turn);
    }
}
