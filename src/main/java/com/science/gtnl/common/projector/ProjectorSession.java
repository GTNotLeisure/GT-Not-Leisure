package com.science.gtnl.common.projector;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorLightPacket;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.projector.ProjectorBroadcast.Box;
import com.science.gtnl.common.projector.ProjectorBroadcast.Show;
import com.science.gtnl.common.projector.ProjectorServer.Budget;

public abstract class ProjectorSession {

    public enum End {
        DONE,
        CANCELLED,
        DENIED,
        ERROR,
        LEFT
    }

    public static final int HEARTBEAT_TICKS = 20;
    private static final Map<UUID, ProjectorSession> RUNNING = new LinkedHashMap<>();
    private static int nextId;

    public final int id, dimension;
    public final UUID owner;
    // A copy from the start, so moving the projector to another slot does not cut the job off its network.
    public final ItemStack projector;
    public final Box box;
    public final Show show;
    public int ticks;
    private final Set<UUID> arriving = new HashSet<>();

    private final StationOperator operator;
    private long publishNanos;

    // Reserve the observed cost of settling this batch without carrying unpublished changes across ticks.
    protected long reserve(int count, long budget) {
        if (count == 0) return 0;
        return publishNanos == 0 ? budget / 3 : Math.min(budget * 3 / 4, publishNanos * count);
    }

    protected void published(int count, long start) {
        if (count == 0) return;
        long cost = (System.nanoTime() - start) / count;
        publishNanos = publishNanos == 0 ? cost : (publishNanos * 3 + cost) / 4;
    }

    protected ProjectorSession(EntityPlayerMP player, ItemStack projector, Box box, Show show) {
        operator = player instanceof StationOperator station ? station : null;
        id = ++nextId;
        dimension = player.dimension;
        owner = player.getUniqueID();
        this.projector = projector;
        this.box = box;
        this.show = show;
    }

    /** Uses at most the given time and returns how the job ended, or null while it goes on. */
    protected abstract End work(EntityPlayerMP player, long nanos);

    /** Hands everything back and reports the result; the player is null once they are offline. */
    protected abstract void finish(EntityPlayerMP player, End end);

    /** Brings a client that only now got the animation to where the job stands. */
    protected abstract void catchUp(EntityPlayerMP viewer);

    public void begin(EntityPlayerMP player) {
        if (show != null) show.open(id, player, box);
        RUNNING.put(owner, this);
    }

    private EntityPlayerMP actor() {
        return operator == null ? ProjectorServer.playerOf(owner) : operator;
    }

    public static ProjectorSession of(UUID id) {
        return RUNNING.get(id);
    }

    public static boolean covers(int dimension, int chunkX, int chunkZ) {
        for (ProjectorSession session : RUNNING.values()) if (session.box != null && session.dimension == dimension
            && session.box.reaches(chunkX, chunkZ, chunkX, chunkZ)) return true;
        return false;
    }

    public static int running() {
        return RUNNING.size();
    }

    public static void tick(Budget budget) {
        if (RUNNING.isEmpty()) return;
        Iterator<ProjectorSession> iterator = RUNNING.values()
            .iterator();
        while (iterator.hasNext()) {
            ProjectorSession session = iterator.next();
            EntityPlayerMP player = session.actor();
            End end = End.LEFT;
            if (ProjectorServer.present(player, session.dimension)) {
                long share = budget.share();
                try {
                    if (session.ticks++ % HEARTBEAT_TICKS == 0) session.tellLight();
                    end = session.work(player, share);
                } catch (RuntimeException e) {
                    ScienceNotLeisure.LOG.warn("Projector job {} stopped", session.id, e);
                    end = End.ERROR;
                }
            }
            if (end == null) continue;
            iterator.remove();
            session.close(player, end);
        }
    }

    private void tellLight() {
        if (box == null) return;
        ScienceNotLeisure.network.sendToDimension(
            new ProjectorLightPacket(
                dimension,
                (box.minX() >> 4) - 1,
                (box.minZ() >> 4) - 1,
                (box.maxX() >> 4) + 1,
                (box.maxZ() >> 4) + 1),
            dimension);
    }

    private void close(EntityPlayerMP player, End end) {
        try {
            finish(player, end);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector job {} could not end cleanly", id, e);
        }
        ProjectorLight.settle(dimension, null);
    }

    public static boolean cancel(EntityPlayerMP player) {
        return end(player, End.CANCELLED);
    }

    // Must run before the player's data is saved, so what the job still holds stays with them.
    public static void left(EntityPlayerMP player) {
        ProjectorSession session = of(player.getUniqueID());
        if (session != null && session.operator == null) end(player, End.LEFT);
        forgetViewer(player.getUniqueID());
    }

    private static boolean end(EntityPlayerMP player, End end) {
        ProjectorSession session = RUNNING.remove(player.getUniqueID());
        if (session == null) return false;
        session.close(session.operator == null ? player : session.operator, end);
        return true;
    }

    public static void forgetViewer(UUID id) {
        for (ProjectorSession session : RUNNING.values()) {
            session.arriving.remove(id);
            if (session.show != null) session.show.viewers.remove(id);
        }
    }

    public static void clear() {
        for (ProjectorSession session : RUNNING.values()) session.close(session.actor(), End.LEFT);
        RUNNING.clear();
    }

    // Only at the second beat: at the first, the client may still be changing worlds and would lose it.
    protected void admitViewers(EntityPlayerMP player) {
        if (show == null) return;
        for (Object entry : player.worldObj.playerEntities) {
            if (!(entry instanceof EntityPlayerMP other) || show.viewers.contains(other.getUniqueID())
                || other != player && !box.inView(other)
                || arriving.add(other.getUniqueID())) continue;
            show.show(other, other == player, ticks);
            catchUp(other);
        }
    }

    protected void send(int state, int processed) {
        send(new StructureAnimationStatePacket(id, state, processed));
    }

    protected void send(StructureAnimationStatePacket packet) {
        if (show != null) show.send(packet);
    }
}
