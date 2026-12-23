package com.science.gtnl.common.packet;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.gtnllib.network.ClientboundPacket;
import com.gtnllib.network.ServerboundPacket;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.SigmaTrackInput;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Kind;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Settings;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaBECFabryPerotResonator;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.Action;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.Edit;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaSupply;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry.TargetPoint;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import io.netty.buffer.ByteBuf;

public class SigmaTrackPacket extends ServerboundPacket {

    private static final Action[] ACTIONS = Action.values();
    private int x, y, z, action, selected, axis, value, revision, second, third;

    public SigmaTrackPacket() {}

    public SigmaTrackPacket(IGregTechTileEntity tile, Edit edit) {
        x = tile.getXCoord();
        y = tile.getYCoord();
        z = tile.getZCoord();
        action = edit.action()
            .ordinal();
        selected = edit.index();
        axis = edit.axis();
        value = edit.value();
        revision = edit.revision();
        second = edit.y();
        third = edit.z();
    }

    @Override
    protected void read(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        action = buf.readUnsignedByte();
        selected = buf.readByte();
        axis = buf.readByte();
        value = buf.readInt();
        revision = buf.readInt();
        second = buf.readInt();
        third = buf.readInt();
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(x)
            .writeInt(y)
            .writeInt(z)
            .writeByte(action)
            .writeByte(selected)
            .writeByte(axis)
            .writeInt(value)
            .writeInt(revision)
            .writeInt(second)
            .writeInt(third);
    }

    @Override
    public void handleServer(EntityPlayerMP player) {
        ServerThreadUtil.addScheduledTask(() -> {
            if (action >= ACTIONS.length || player.isDead
                || player.getDistanceSq(x, y, z) > 4096
                || !player.worldObj.blockExists(x, y, z)
                || !(player.worldObj.getTileEntity(x, y, z) instanceof BaseMetaTileEntity tile)
                || !(tile.getMetaTileEntity() instanceof SigmaBECFabryPerotResonator machine)
                || !machine.isProjecting()
                || !tile.playerOwnsThis(player, false)
                || !machine.isAccessAllowed(player)
                || !player.canPlayerEdit(x, y, z, 1, player.getHeldItem())) return;
            var track = machine.calibration();
            if (!MagneticTrack.inside(SigmaCalibration.eye(player, tile, machine.getExtendedFacing()))) return;
            if (ACTIONS[action] == Action.STOCK) {
                if (selected < 0 || selected >= Kind.values().length) return;
                if (!machine.requestStock(player)) return;
                var costs = SigmaSupply.materials(Kind.values()[selected]);
                var supply = new SigmaSupply(player);
                Stock stock = new Stock();
                stock.kind = selected;
                stock.first = supply.available(costs.get(0));
                if (costs.size() > 1) stock.second = supply.available(costs.get(1));
                ScienceNotLeisure.network.sendTo(stock, player);
                return;
            }
            if (revision != track.revision()) return;
            if (ACTIONS[action] == Action.REFRESH) {
                if (selected < 0 || selected > 100 || axis < -1 || axis > 2 || value < -1 || value > 5) return;
                machine.refresh(player, new Settings(selected, axis, value, second == 1));
                return;
            }
            if (ACTIONS[action] == Action.CLEAR) {
                machine.refresh(player, null);
                return;
            }
            if (ACTIONS[action] == Action.RESTOCK) {
                if (!player.capabilities.isCreativeMode || !machine.requestStock(player)) return;
                for (Kind kind : Kind.values()) {
                    for (var item : SigmaSupply.materials(kind)) {
                        item.stackSize = item.getMaxStackSize();
                        if (!player.inventory.hasItemStack(item)) player.inventory.addItemStackToInventory(item);
                    }
                }
                return;
            }
            Edit edit = new Edit(ACTIONS[action], selected, axis, value, revision, second, third);
            if (track.edit(player, tile, machine.getExtendedFacing(), edit)) machine.changed();
        });
    }

    public static void send(SigmaBECFabryPerotResonator machine) {
        var tile = machine.getBaseMetaTileEntity();
        Snapshot packet = new Snapshot();
        packet.x = tile.getXCoord();
        packet.y = tile.getYCoord();
        packet.z = tile.getZCoord();
        packet.dimension = tile.getWorld().provider.dimensionId;
        packet.formed = machine.mMachine;
        packet.projectionEnabled = machine.isProjectionEnabled();
        if (packet.formed) packet.track = machine.calibration()
            .save();
        ScienceNotLeisure.network
            .sendToAllAround(packet, new TargetPoint(packet.dimension, packet.x, packet.y, packet.z, 192));
    }

    public static class Stock extends ClientboundPacket {

        private int kind;
        private long first, second;

        @Override
        protected void read(ByteBuf buf) {
            kind = buf.readByte();
            first = buf.readLong();
            second = buf.readLong();
        }

        @Override
        protected void write(ByteBuf buf) {
            buf.writeByte(kind)
                .writeLong(first)
                .writeLong(second);
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void handleClient(Minecraft minecraft) {
            minecraft.func_152344_a(() -> SigmaTrackInput.stock(kind, first, second));
        }
    }

    public static class Snapshot extends ClientboundPacket {

        private int x, y, z, dimension;
        private boolean formed;
        private boolean projectionEnabled;
        private NBTTagCompound track;

        @Override
        protected void read(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            dimension = buf.readInt();
            formed = buf.readBoolean();
            projectionEnabled = buf.readBoolean();
            if (formed) track = ByteBufUtils.readTag(buf);
        }

        @Override
        protected void write(ByteBuf buf) {
            buf.writeInt(x)
                .writeInt(y)
                .writeInt(z)
                .writeInt(dimension)
                .writeBoolean(formed)
                .writeBoolean(projectionEnabled);
            if (formed) ByteBufUtils.writeTag(buf, track);
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void handleClient(Minecraft minecraft) {
            minecraft.func_152344_a(() -> {
                var world = minecraft.theWorld;
                if (world != null && world.provider.dimensionId == dimension
                    && world.blockExists(x, y, z)
                    && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                    && tile.getMetaTileEntity() instanceof SigmaBECFabryPerotResonator machine)
                    machine.acceptSnapshot(formed, projectionEnabled, track);
            });
        }
    }
}
