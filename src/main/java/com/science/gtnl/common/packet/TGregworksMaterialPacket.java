package com.science.gtnl.common.packet;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.compat.tinkersconstruct.TGregworksMaterialSync;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.Mods;
import io.netty.buffer.ByteBuf;

public class TGregworksMaterialPacket extends ClientboundPacket {

    private final Map<String, Integer> ids = new HashMap<>();

    public TGregworksMaterialPacket() {}

    public TGregworksMaterialPacket(Map<String, Integer> ids) {
        this.ids.putAll(ids);
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeShort(ids.size());
        ids.forEach((name, id) -> {
            ByteBufUtils.writeUTF8String(buf, name);
            buf.writeShort(id);
        });
    }

    @Override
    protected void read(ByteBuf buf) {
        int count = buf.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            String name = ByteBufUtils.readUTF8String(buf);
            int id = buf.readShort();
            if (id <= 0 || ids.put(name, id) != null) {
                ids.clear();
                return;
            }
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        if (ids.isEmpty() || !Mods.TinkersGregworks.isModLoaded()) return;
        var handler = minecraft.getNetHandler();
        if (handler == null || handler.getNetworkManager()
            .isLocalChannel()) return;
        minecraft.func_152344_a(() -> {
            if (minecraft.getNetHandler() == handler && handler.getNetworkManager()
                .isChannelOpen()) {
                TGregworksMaterialSync.apply(handler.getNetworkManager(), ids);
            }
        });
    }
}
