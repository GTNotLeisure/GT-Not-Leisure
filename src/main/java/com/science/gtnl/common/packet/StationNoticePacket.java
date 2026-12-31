package com.science.gtnl.common.packet;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.common.projector.ProjectorMachines;

import appeng.api.AEApi;
import appeng.client.render.notification.Notification;
import appeng.client.render.notification.NotificationManager;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class StationNoticePacket extends ClientboundPacket {

    private int machine;
    private long task;
    private String result;

    public StationNoticePacket() {}

    public StationNoticePacket(NBTTagCompound receipt) {
        machine = receipt.getInteger("Machine");
        task = receipt.getLong("Task");
        result = receipt.getString("Result");
    }

    @Override
    protected void read(ByteBuf buf) {
        machine = buf.readInt();
        task = buf.readLong();
        result = ByteBufUtils.readUTF8String(buf);
    }

    @Override
    protected void write(ByteBuf buf) {
        buf.writeInt(machine);
        buf.writeLong(task);
        ByteBufUtils.writeUTF8String(buf, result);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        minecraft.func_152344_a(() -> {
            ItemStack icon = ProjectorMachines.stackOf(machine);
            if (icon == null) return;
            String status = StatCollector
                .translateToLocal("gtnl.projector.station.status." + result.toLowerCase(Locale.ROOT));
            NotificationManager.getGuiNotification()
                .queueNotification(
                    new Notification(
                        AEApi.instance()
                            .storage()
                            .createItemStack(icon),
                        icon.getDisplayName(),
                        status + " #" + task));
        });
    }
}
