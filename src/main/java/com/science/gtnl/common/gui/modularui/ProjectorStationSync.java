package com.science.gtnl.common.gui.modularui;

import java.io.IOException;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;

import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.SyncHandler;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.StationSnapshot;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class ProjectorStationSync extends SyncHandler<ProjectorStationSync> {

    private static final int FULL = 0, PATCH = 1, CANCEL = 2, DELEGATE = 3, DELEGATE_SU = 4;
    private static final long READ_LIMIT = 8L * 1024 * 1024;

    private final TileEntityProjectorStation station;
    private NBTTagCompound snapshot = new NBTTagCompound();
    private long nextSync;

    public ProjectorStationSync(TileEntityProjectorStation station) {
        this.station = station;
        allowC2S();
    }

    public NBTTagCompound snapshot() {
        return snapshot;
    }

    @Override
    public void detectAndSendChanges(boolean init) {
        PanelSyncManager manager = getSyncManager();
        if (!(manager.getPlayer() instanceof EntityPlayerMP viewer) || viewer.openContainer != manager.getContainer())
            return;
        long now = viewer.worldObj.getTotalWorldTime();
        if (!init && now < nextSync) return;
        nextSync = now + 20;
        if (!station.canUse(viewer) || !BlockLoader.projectorStation.isComplete(station)) {
            viewer.closeScreen();
            return;
        }

        NBTTagCompound next = StationSnapshot.capture(station, viewer);
        if (init || !next.func_150296_c()
            .containsAll(snapshot.func_150296_c())) {
            send(FULL, next);
        } else {
            NBTTagCompound patch = new NBTTagCompound();
            for (String key : next.func_150296_c()) {
                if (!next.getTag(key)
                    .equals(snapshot.getTag(key))) patch.setTag(key, next.getTag(key));
            }
            if (patch.hasNoTags()) return;
            send(PATCH, patch);
        }
        snapshot = next;
    }

    private void send(int id, NBTTagCompound data) {
        // MUI frames the payload with a VarInt, avoiding the vanilla NBT packet's signed short length.
        syncToClient(id, buffer -> buffer.writeBytes(CompressedStreamTools.compress(data)));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void readOnClient(int id, PacketBuffer buffer) throws IOException {
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        NBTTagCompound next = CompressedStreamTools.func_152457_a(bytes, new NBTSizeTracker(READ_LIMIT));
        if (id == PATCH) {
            // The GUI treats snapshots as read-only, so unchanged lists can be shared across revisions.
            for (String key : snapshot.func_150296_c()) {
                if (!next.hasKey(key)) next.setTag(key, snapshot.getTag(key));
            }
        }
        snapshot = next;
    }

    @SideOnly(Side.CLIENT)
    public void cancel(long task) {
        syncToServer(CANCEL, buffer -> buffer.writeLong(task));
    }

    @SideOnly(Side.CLIENT)
    public void delegate(long task, boolean loadStation) {
        syncToServer(loadStation ? DELEGATE_SU : DELEGATE, buffer -> buffer.writeLong(task));
    }

    @Override
    public void readOnServer(int id, PacketBuffer buffer) {
        PanelSyncManager manager = getSyncManager();
        if (id != CANCEL && id != DELEGATE && id != DELEGATE_SU || buffer.readableBytes() != Long.BYTES
            || !(manager.getPlayer() instanceof EntityPlayerMP viewer)
            || viewer.openContainer != manager.getContainer()) return;
        long task = buffer.readLong();
        if (id == DELEGATE || id == DELEGATE_SU) {
            if (!StationSnapshot.delegate(station, viewer, task, id == DELEGATE_SU))
                ProjectorServer.refuse(viewer, id == DELEGATE_SU ? "station_su_refused" : "station_refused");
        } else if (!StationSnapshot.cancel(station, viewer, task)) ProjectorServer.refuse(viewer, "order_stale");
        nextSync = 0;
    }
}
