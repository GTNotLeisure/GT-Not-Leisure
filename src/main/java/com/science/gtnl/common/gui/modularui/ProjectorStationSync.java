package com.science.gtnl.common.gui.modularui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.common.util.Constants;

import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.SyncHandler;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.StationControls.Action;
import com.science.gtnl.common.projector.StationSnapshot;
import com.science.gtnl.common.projector.StationSnapshot.Connection;
import com.science.gtnl.common.projector.StationSnapshot.Deployment;
import com.science.gtnl.common.projector.StationTimings;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

public class ProjectorStationSync extends SyncHandler<ProjectorStationSync> {

    private static final int FULL = 0, PATCH = 1, CANCEL = 2, DELEGATE = 3, DELEGATE_SU = 4, MANAGE = 5, WATCH = 6,
        RESYNC = 7, AVAILABLE = 8, TIMINGS = 9, DEPLOY = 10, HOSTS = 11;
    private static final long READ_LIMIT = 8L * 1024 * 1024;
    private static final String REMOVED = "RemovedKeys";

    private static final int TIMING_BURST = 16;

    private record TimingKey(long task, int page) {}

    private final TileEntityProjectorStation station;
    private NBTTagCompound snapshot = new NBTTagCompound();
    private long nextSync, dockId, network, nextTiming, advertised, deployedAt;
    private int timingBudget;
    private final Map<TimingKey, CompletableFuture<NBTTagCompound>> requests = new HashMap<>();
    private int location, watchId, revision;
    private int hostPage = -1;
    private boolean watching, awaitingFull;
    private CompletableFuture<Deployment> deploying;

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
        long now = viewer.worldObj.getTotalWorldTime();
        if (!init && now < nextSync) return;
        nextSync = now + 20;
        if (station != null && (!station.canUse(viewer) || !BlockLoader.projectorStation.isComplete(station))) {
            viewer.closeScreen();
            return;
        }

        NBTTagCompound next;
        if (station == null) {
            Connection current = remote(viewer);
            boolean online = current != null;
            long cabinet = online ? current.id() : 0;
            if (init || advertised != cabinet) {
                advertised = cabinet;
                syncToClient(AVAILABLE, buffer -> buffer.writeLong(cabinet));
            }
            if (!watching) {
                network = online ? current.network() : 0;
                return;
            }
            next = new NBTTagCompound();
            if (online) {
                next = current.snapshot(hostPage);
                next.setBoolean("Remote", true);
            }
            next.setInteger("Watch", watchId);
        } else next = StationSnapshot.capture(station, viewer, hostPage);
        if (next.hasKey("HostPage")) hostPage = next.getInteger("HostPage");
        if (init || snapshot.hasNoTags()
            || next.getLong("DockId") != snapshot.getLong("DockId")
            || next.getBoolean("Allowed") != snapshot.getBoolean("Allowed")
            || next.getBoolean("Admin") != snapshot.getBoolean("Admin")) {
            send(FULL, next);
        } else {
            NBTTagCompound patch = new NBTTagCompound();
            for (String key : next.func_150296_c()) {
                if (!next.getTag(key)
                    .equals(snapshot.getTag(key))) patch.setTag(key, next.getTag(key));
            }
            NBTTagList removed = null;
            for (String key : snapshot.func_150296_c()) {
                if (next.hasKey(key)) continue;
                if (removed == null) removed = new NBTTagList();
                removed.appendTag(new NBTTagString(key));
            }
            if (removed != null) patch.setTag(REMOVED, removed);
            if (patch.hasNoTags()) return;
            send(PATCH, patch);
        }
        snapshot = next;
    }

    public boolean available() {
        return advertised != 0;
    }

    @SideOnly(Side.CLIENT)
    public boolean canFocusDeployment() {
        return deployedAt != 0 && deployedAt == advertised;
    }

    @SideOnly(Side.CLIENT)
    public CompletableFuture<Deployment> deploy(boolean loadStation) {
        if (deploying != null) return deploying;
        deploying = new CompletableFuture<>();
        syncToServer(DEPLOY, buffer -> {
            buffer.writeLong(advertised);
            buffer.writeBoolean(loadStation);
        });
        return deploying;
    }

    private Connection remote(EntityPlayerMP viewer) {
        if (watching && dockId == 0) return null;
        Connection current = StationSnapshot.connect(viewer, ProjectorServer.projectorAt(viewer, location), dockId);
        return current == null || dockId != 0 && current.network() != network ? null : current;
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
        if (id == AVAILABLE) {
            advertised = buffer.readLong();
            return;
        }
        if (id == DEPLOY) {
            deployedAt = buffer.readLong();
            long task = buffer.readLong();
            String reason = task == 0 ? buffer.readStringFromBuffer(64) : "";
            deploying.complete(new Deployment(task, reason));
            deploying = null;
            return;
        }
        int window = buffer.readInt();
        if (id == TIMINGS) {
            if (window != watchId || station == null && !watching) return;
            TimingKey key = new TimingKey(buffer.readLong(), buffer.readUnsignedByte());
            CompletableFuture<NBTTagCompound> request = requests.remove(key);
            if (request != null) request.complete(buffer.isReadable() ? buffer.readNBTTagCompoundFromBuffer() : null);
            return;
        }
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
            if (next.hasKey(REMOVED)) {
                NBTTagList removed = next.getTagList(REMOVED, Constants.NBT.TAG_STRING);
                for (int i = 0; i < removed.tagCount(); i++) next.removeTag(removed.getStringTagAt(i));
                next.removeTag(REMOVED);
            }
        }
        if (!next.getBoolean("Allowed") || snapshot.getBoolean("Admin") && !next.getBoolean("Admin")) requests.clear();
        snapshot = next;
        revision = incoming;
        awaitingFull = false;
    }

    @SideOnly(Side.CLIENT)
    public CompletableFuture<NBTTagCompound> requestTimings(long task, int page) {
        if (page < 0 || page >= StationTimings.MAX_ROWS / StationTimings.PAGE_SIZE)
            return CompletableFuture.completedFuture(new NBTTagCompound());
        TimingKey key = new TimingKey(task, page);
        CompletableFuture<NBTTagCompound> current = requests.get(key);
        if (current != null) return current;
        // Multiple windows may need the same page. Only retain requests while they are in flight.
        if (requests.size() >= TIMING_BURST) return CompletableFuture.completedFuture(null);
        CompletableFuture<NBTTagCompound> result = new CompletableFuture<>();
        requests.put(key, result);
        syncToServer(TIMINGS, buffer -> {
            if (station == null) buffer.writeInt(watchId);
            buffer.writeLong(task);
            buffer.writeByte(page);
        });
        return result;
    }

    @SideOnly(Side.CLIENT)
    public void cancel(long task) {
        manage(Action.CANCEL, new long[] { task }, "");
    }

    @SideOnly(Side.CLIENT)
    public void delegate(long task, boolean loadStation) {
        syncToServer(loadStation ? DELEGATE_SU : DELEGATE, buffer -> {
            if (station == null) buffer.writeInt(watchId);
            buffer.writeLong(task);
        });
    }

    @SideOnly(Side.CLIENT)
    public void hostPage(int page) {
        if (page < 0 && hostPage < 0) return;
        hostPage = page;
        syncToServer(HOSTS, buffer -> {
            if (station == null) buffer.writeInt(watchId);
            buffer.writeInt(page);
        });
    }

    @SideOnly(Side.CLIENT)
    public void watch(boolean active) {
        if (watching == active) return;
        watching = active;
        hostPage = -1;
        requests.clear();
        if (active) watchId++;
        revision = 0;
        awaitingFull = false;
        snapshot = new NBTTagCompound();
        syncToServer(WATCH, buffer -> {
            buffer.writeInt(active ? watchId : -watchId);
            if (active) buffer.writeLong(advertised);
        });
    }

    @SideOnly(Side.CLIENT)
    public void manage(Action action, long[] tasks, String target) {
        syncToServer(MANAGE, buffer -> {
            if (station == null) buffer.writeInt(watchId);
            buffer.writeByte(action.ordinal());
            if (action == Action.CANCEL) buffer.writeBoolean(ClientConfig.projector.reclaimOnCancel);
            buffer.writeByte(tasks.length);
            for (long task : tasks) buffer.writeLong(task);
            buffer.writeBytes(target.getBytes(StandardCharsets.US_ASCII));
        });
    }

    private boolean manage(Connection current, PacketBuffer buffer) {
        if (buffer.readableBytes() < 2) return false;
        int code = buffer.readUnsignedByte();
        if (code >= Action.values().length) return false;
        Action action = Action.values()[code];
        boolean reclaim = action == Action.CANCEL && buffer.readBoolean();
        if (!buffer.isReadable()) return false;
        int count = buffer.readUnsignedByte();
        int length = buffer.readableBytes() - count * Long.BYTES;
        if (count == 0 || count > 32 || length < 0 || length > 64) return false;
        if (count > 1 && action != Action.PAUSE && action != Action.RESUME && action != Action.CANCEL) return false;
        LongOpenHashSet ids = new LongOpenHashSet(count);
        for (int i = 0; i < count; i++) if (!ids.add(buffer.readLong())) return false;
        byte[] bytes = new byte[length];
        buffer.readBytes(bytes);
        boolean applied = current
            .manage(ids.toLongArray(), action, new String(bytes, StandardCharsets.US_ASCII), reclaim);
        return applied || count > 1;
    }

    private void sendTimings(long task, int page, NBTTagCompound detail) {
        syncToClient(TIMINGS, reply -> {
            reply.writeInt(watchId);
            reply.writeLong(task);
            reply.writeByte(page);
            if (detail != null) reply.writeNBTTagCompoundToBuffer(detail);
        });
    }

    @Override
    public void readOnServer(int id, PacketBuffer buffer) {
        PanelSyncManager manager = getSyncManager();
        if (!(manager.getPlayer() instanceof EntityPlayerMP viewer) || viewer.openContainer != manager.getContainer())
            return;
        if (id == RESYNC) {
            if (buffer.readableBytes() == Integer.BYTES && buffer.readInt() == watchId) snapshot = new NBTTagCompound();
            return;
        }
        if (id == TIMINGS && buffer.readableBytes() != Long.BYTES + 1 + (station == null ? Integer.BYTES : 0)) return;
        if (station == null) {
            if (id == DEPLOY) {
                if (buffer.readableBytes() != Long.BYTES + 1) return;
                long expected = buffer.readLong();
                Deployment result = expected == 0 || expected != advertised ? Deployment.refused("station_refused")
                    : StationSnapshot.deploy(viewer, location, expected, buffer.readBoolean());
                syncToClient(DEPLOY, reply -> {
                    reply.writeLong(expected);
                    reply.writeLong(result.task());
                    if (result.task() == 0) reply.writeStringToBuffer(result.reason());
                });
                nextSync = 0;
                return;
            }
            if (id == WATCH && buffer.readableBytes() >= Integer.BYTES) {
                int requested = buffer.readInt();
                if (buffer.readableBytes() != (requested > 0 ? Long.BYTES : 0)) return;
                int window = Math.abs(requested);
                // A close belongs to one subscription and may arrive before its matching open.
                if (window < watchId || window == watchId && (!watching || requested > 0)) return;
                watchId = window;
                watching = requested > 0;
                hostPage = -1;
                dockId = watching && buffer.readLong() == advertised ? advertised : 0;
                revision = 0;
                snapshot = new NBTTagCompound();
                nextSync = 0;
                return;
            }
            if (!watching || dockId == 0 || buffer.readableBytes() < Integer.BYTES || buffer.readInt() != watchId)
                return;
        }
        if (id == HOSTS && buffer.readableBytes() == Integer.BYTES) {
            int requested = buffer.readInt();
            if (requested < -1 || requested == hostPage) return;
            hostPage = requested;
            nextSync = 0;
            return;
        }
        if (id == TIMINGS) {
            long task = buffer.readLong();
            int page = buffer.readUnsignedByte();
            if (page >= StationTimings.MAX_ROWS / StationTimings.PAGE_SIZE) return;
            long now = viewer.worldObj.getTotalWorldTime();
            // Allow concurrent reports while bounding the number of grid lookups per viewer.
            if (now >= nextTiming) {
                timingBudget = TIMING_BURST;
                nextTiming = now + 20;
            }
            NBTTagCompound detail = null;
            if (timingBudget > 0) {
                timingBudget--;
                Connection current = station == null ? remote(viewer) : StationSnapshot.local(station, viewer);
                detail = current == null ? new NBTTagCompound() : current.timings(task, page);
            }
            sendTimings(task, page, detail);
            return;
        }
        if (id != MANAGE && id != CANCEL && id != DELEGATE && id != DELEGATE_SU) return;
        if (id != MANAGE && buffer.readableBytes() != Long.BYTES) return;
        Connection current = station == null ? remote(viewer) : StationSnapshot.local(station, viewer);
        if (current == null) {
            nextSync = 0;
            ProjectorServer.refuse(viewer, "order_stale");
            return;
        }
        if (id == MANAGE) {
            if (!manage(current, buffer)) ProjectorServer.refuse(viewer, "order_stale");
            nextSync = 0;
            return;
        }
        long task = buffer.readLong();
        if (id == DELEGATE || id == DELEGATE_SU) {
            if (!current.delegate(task, id == DELEGATE_SU))
                ProjectorServer.refuse(viewer, id == DELEGATE_SU ? "station_su_refused" : "station_refused");
        } else if (!current.manage(new long[] { task }, Action.CANCEL, "", true))
            ProjectorServer.refuse(viewer, "order_stale");
        nextSync = 0;
    }
}
