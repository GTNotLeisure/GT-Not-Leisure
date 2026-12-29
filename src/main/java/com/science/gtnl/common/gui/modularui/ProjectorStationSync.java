package com.science.gtnl.common.gui.modularui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;

import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.SyncHandler;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.StationControls.Action;
import com.science.gtnl.common.projector.StationSnapshot;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorStationSync extends SyncHandler<ProjectorStationSync> {

    private static final int FULL = 0, PATCH = 1, CANCEL = 2, DELEGATE = 3, DELEGATE_SU = 4, MANAGE = 5, WATCH = 6,
        RESYNC = 7;
    private static final long READ_LIMIT = 8L * 1024 * 1024;

    private final TileEntityProjectorStation station;
    private NBTTagCompound snapshot = new NBTTagCompound();
    private long nextSync;
    private int location, watchId, revision;
    private boolean watching, awaitingFull;

    public ProjectorStationSync(int location) {
        this(null);
        this.location = location;
    }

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
        if (station == null && !watching) return;
        long now = viewer.worldObj.getTotalWorldTime();
        if (!init && now < nextSync) return;
        nextSync = now + 20;
        if (station != null && (!station.canUse(viewer) || !BlockLoader.projectorStation.isComplete(station))) {
            viewer.closeScreen();
            return;
        }

        NBTTagCompound next = station == null ? StationSnapshot.remote(viewer, ProjectorServer.projectorAt(viewer, location))
            : StationSnapshot.capture(station, viewer);
        // Even a denied subscription needs an initial reply. A late response can belong to an earlier window.
        if (station == null) next.setInteger("Watch", watchId);
        if (init || snapshot.hasNoTags() || !next.func_150296_c()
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
        int next = ++revision;
        syncToClient(id, buffer -> {
            buffer.writeInt(watchId);
            buffer.writeInt(next);
            buffer.writeBytes(CompressedStreamTools.compress(data));
        });
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void readOnClient(int id, PacketBuffer buffer) throws IOException {
        int window = buffer.readInt();
        int incoming = buffer.readInt();
        if (window != watchId || station == null && !watching || incoming <= revision) return;
        // A delta is valid only against the exact snapshot it was computed from.
        if (id == PATCH && awaitingFull) return;
        if (id == PATCH && incoming != revision + 1) {
            awaitingFull = true;
            syncToServer(RESYNC, request -> request.writeInt(watchId));
            return;
        }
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
        revision = incoming;
        awaitingFull = false;
    }

    @SideOnly(Side.CLIENT)
    public void cancel(long task) {
        syncToServer(CANCEL, buffer -> buffer.writeLong(task));
    }

    @SideOnly(Side.CLIENT)
    public void delegate(long task, boolean loadStation) {
        syncToServer(loadStation ? DELEGATE_SU : DELEGATE, buffer -> buffer.writeLong(task));
    }

    @SideOnly(Side.CLIENT)
    public void watch(boolean active) {
        if (watching == active) return;
        watching = active;
        if (active) watchId++;
        revision = 0;
        awaitingFull = false;
        snapshot = new NBTTagCompound();
        syncToServer(WATCH, buffer -> buffer.writeInt(active ? watchId : -watchId));
    }

    @SideOnly(Side.CLIENT)
    public void manage(Action action, long[] tasks, String target) {
        syncToServer(MANAGE, buffer -> {
            buffer.writeByte(action.ordinal());
            buffer.writeByte(tasks.length);
            for (long task : tasks) buffer.writeLong(task);
            buffer.writeBytes(target.getBytes(StandardCharsets.US_ASCII));
        });
    }

    private boolean manage(EntityPlayerMP viewer, PacketBuffer buffer) {
        if (buffer.readableBytes() < 2) return false;
        int code = buffer.readUnsignedByte(), count = buffer.readUnsignedByte();
        int length = buffer.readableBytes() - count * Long.BYTES;
        if (code >= Action.values().length || count == 0 || count > 32 || length < 0 || length > 64) return false;
        Action action = Action.values()[code];
        if (count > 1 && action != Action.PAUSE && action != Action.RESUME && action != Action.CANCEL) return false;
        LongOpenHashSet ids = new LongOpenHashSet(count);
        for (int i = 0; i < count; i++) if (!ids.add(buffer.readLong())) return false;
        byte[] bytes = new byte[length];
        buffer.readBytes(bytes);
        return StationSnapshot.manage(station, viewer, ids.toLongArray(), action, new String(bytes, StandardCharsets.US_ASCII));
    }

    @Override
    public void readOnServer(int id, PacketBuffer buffer) {
        PanelSyncManager manager = getSyncManager();
        if (!(manager.getPlayer() instanceof EntityPlayerMP viewer) || viewer.openContainer != manager.getContainer()) return;
        if (id == RESYNC) {
            if (buffer.readableBytes() == Integer.BYTES && buffer.readInt() == watchId) snapshot = new NBTTagCompound();
            return;
        }
        if (station == null) {
            if (id == WATCH && buffer.readableBytes() == Integer.BYTES) {
                int requested = buffer.readInt();
                int window = Math.abs(requested);
                // A close belongs to one subscription and may arrive before its matching open.
                if (window < watchId || window == watchId && (!watching || requested > 0)) return;
                watchId = window;
                watching = requested > 0;
                revision = 0;
                snapshot = new NBTTagCompound();
                nextSync = 0;
            }
            return;
        }
        if (id == MANAGE) {
            if (!manage(viewer, buffer)) ProjectorServer.refuse(viewer, "order_stale");
            nextSync = 0;
            return;
        }
        if (id != CANCEL && id != DELEGATE && id != DELEGATE_SU || buffer.readableBytes() != Long.BYTES) return;
        long task = buffer.readLong();
        if (id == DELEGATE || id == DELEGATE_SU) {
            if (!StationSnapshot.delegate(station, viewer, task, id == DELEGATE_SU))
                ProjectorServer.refuse(viewer, id == DELEGATE_SU ? "station_su_refused" : "station_refused");
        } else if (!StationSnapshot.cancel(station, viewer, task)) ProjectorServer.refuse(viewer, "order_stale");
        nextSync = 0;
    }
}
