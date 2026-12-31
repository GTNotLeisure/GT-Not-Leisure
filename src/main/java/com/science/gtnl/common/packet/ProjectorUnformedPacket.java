package com.science.gtnl.common.packet;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.network.PacketBuffer;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.client.projector.ProjectorBuildRequest;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import io.netty.buffer.ByteBuf;

public class ProjectorUnformedPacket extends ClientboundPacket {

    public static final int SHOWN = 4;
    private int machine, count, total;
    private List<StructureError> errors = new ArrayList<>();

    public ProjectorUnformedPacket() {}

    public ProjectorUnformedPacket(int machine, int count, List<StructureError> errors) {
        this.machine = machine;
        this.count = count;
        total = errors.size();
        this.errors = errors.subList(0, Math.min(SHOWN, total));
    }

    public List<StructureError> errors() {
        return errors;
    }

    public int total() {
        return total;
    }

    @Override
    protected void read(ByteBuf buf) {
        machine = buf.readInt();
        count = buf.readInt();
        total = buf.readInt();
        PacketBuffer buffer = new PacketBuffer(buf);
        try {
            for (int i = 0; i < Math.min(SHOWN, total); i++) errors.add(StructureErrorRegistry.deserialize(buffer));
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid structure error", e);
        }
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(machine);
        buf.writeInt(count);
        buf.writeInt(total);
        PacketBuffer buffer = new PacketBuffer(buf);
        try {
            for (StructureError error : errors) StructureErrorRegistry.serialize(buffer, error);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid structure error", e);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        minecraft.func_152344_a(() -> ProjectorBuildRequest.unformed(machine, count, errors, total));
    }
}
