package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.DimensionManager;

import com.cleanroommc.modularui.factory.GuiFactories;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.packet.ProjectorTaskPacket;
import com.science.gtnl.common.wireless.WirelessCardInventory;
import com.science.gtnl.common.wireless.WirelessCardInventory.CardSlot;
import com.science.gtnl.config.MachineConfig;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerChangedDimensionEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerRespawnEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

@EventBusSubscriber(phase = Phase.PRE)
public class ProjectorServer {

    public static final String LANG = "gtnl.projector.build.";
    public static final int BUILD_COOLDOWN_TICKS = 40, READ_COOLDOWN_TICKS = 100, QUOTE_COOLDOWN_TICKS = 20,
        PLAN_COOLDOWN_TICKS = 4, HIDDEN_COOLDOWN_TICKS = 20;
    public static final long BUSY_TICK_NANOS = 45_000_000;
    private static final long TICK_NANOS = 50_000_000L, SLOW_SLICE = 1_000_000L, RECOVERY = 2_000_000L;
    private static final int SLOW_INTERVAL = 4;
    private static long tickStart, load, overrun;
    private static int slowTicks, turn;
    public static final Cooldown BUILDS = new Cooldown(BUILD_COOLDOWN_TICKS), READS = new Cooldown(READ_COOLDOWN_TICKS),
        QUOTES = new Cooldown(QUOTE_COOLDOWN_TICKS), PLANS = new Cooldown(PLAN_COOLDOWN_TICKS),
        HIDDEN = new Cooldown(HIDDEN_COOLDOWN_TICKS), STATION_LOAD = new Cooldown(5);
    private static final Map<UUID, Map<ItemStack, NBTTagCompound>> LATE_PLANS = new HashMap<>();
    private static final String TASK_TAG = "ProjectorTask";
    private static final Map<UUID, Task> TASKS = new HashMap<>();

    private record Task(byte state, long id) {}

    public static class Cooldown {

        private final Object2IntOpenHashMap<UUID> last = new Object2IntOpenHashMap<>();
        private final int ticks;

        public Cooldown(int ticks) {
            this.ticks = ticks;
        }

        public boolean ready(UUID id) {
            int now = now();
            return now - last.getOrDefault(id, now - ticks) >= ticks;
        }

        public boolean pass(UUID id) {
            if (!ready(id)) return false;
            last.put(id, now());
            return true;
        }

        public boolean take(EntityPlayerMP player) {
            if (pass(player.getUniqueID())) return true;
            refuse(player, "too_soon");
            return false;
        }

        public void prune() {
            if (last.isEmpty()) return;
            int now = now();
            last.values()
                .removeIf((int before) -> now - before >= ticks);
        }

        public void clear() {
            last.clear();
        }
    }

    public static class Budget {

        private final long deadline, slice;
        private final int sharing, selected;
        private int index;

        public Budget(long nanos, int sharing) {
            deadline = System.nanoTime() + nanos;
            slice = nanos;
            this.sharing = sharing;
            // Small slices are more useful to one job at a time. Rotate even when a server never reaches 20 TPS.
            selected = nanos > 0 && nanos <= sharing * SLOW_SLICE ? Math.floorMod(turn++, sharing) : -1;
        }

        public long share() {
            int job = index++;
            if (job >= sharing || selected >= 0 && job != selected) return 0;
            // Earlier jobs still send heartbeats. Do not let them consume a later job's entire slow slice.
            if (selected >= 0) return slice;
            return Math.max(0, deadline - System.nanoTime()) / (sharing - job);
        }
    }

    private ProjectorServer() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beginTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            tickStart = System.nanoTime();
            StationSnapshot.clearProcessors();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        BUILDS.prune();
        READS.prune();
        QUOTES.prune();
        PLANS.prune();
        HIDDEN.prune();
        STATION_LOAD.prune();
        if (!LATE_PLANS.isEmpty()) guarded(share -> writeDuePlans(), null);
        int running = ProjectorPreparation.running() + ProjectorSession.running()
            + ProjectorReading.running()
            + ProjectorNeighbours.running()
            + ProjectorLight.running()
            + ProjectorQuote.running()
            + ProjectorOrders.running();
        if (running > 0) {
            Budget budget = new Budget(tickNanos(), running);
            // Starting a session during preparation must not spend a second slot from the same budget.
            guarded(ProjectorSession::tick, budget);
            guarded(ProjectorPreparation::tick, budget);
            guarded(ProjectorReading::tick, budget);
            guarded(ProjectorNeighbours::tick, budget);
            guarded(ProjectorQuote::tick, budget);
            guarded(ProjectorOrders::tick, budget);
            // A session waiting for light leaves almost its entire slice for sampling and publishing.
            guarded(ProjectorLight::tick, budget);
        } else {
            load = overrun = 0;
            slowTicks = turn = 0;
        }
        guarded(share -> ProjectorChunks.tick(), null);
        guarded(share -> ProjectorFormation.tick(), null);
        guarded(share -> ProjectorBuilder.openCurtains(), null);
        guarded(share -> ProjectorLight.send(), null);
        if (!TASKS.isEmpty()) syncTasks();
        // Repay a long callback from subsequent spare time. Keep it separate from sustained background load.
        if (running > 0) {
            long elapsed = System.nanoTime() - tickStart;
            overrun = Math.max(0, Math.min(TICK_NANOS, overrun + elapsed - TICK_NANOS));
        }
    }

    private static void guarded(Consumer<Budget> work, Budget budget) {
        try {
            work.accept(budget);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.error("Projector work failed", e);
        }
    }

    private static long tickNanos() {
        // FML END handlers run after the vanilla tick sample. Include the handlers before us in the load.
        long elapsed = System.nanoTime() - tickStart;
        // Recover a quarter of the observed headroom after a spike, never ahead of the current tick.
        long recovery = Math.max(RECOVERY, (load - elapsed) / 4);
        load = Math.max(elapsed, load - recovery);
        if (load >= TICK_NANOS - SLOW_SLICE) {
            load = TICK_NANOS;
            if (++slowTicks < SLOW_INTERVAL) return 0;
            slowTicks = 0;
            return SLOW_SLICE;
        }
        slowTicks = 0;
        long available = Math.max(SLOW_SLICE, BUSY_TICK_NANOS - load - overrun);
        int limit = MachineConfig.projector.placeBudgetMillis;
        return limit > 0 ? Math.min(available, limit * 1_000_000L) : available;
    }

    @SubscribeEvent
    public static void loggedIn(PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP player) {
            TASKS.put(player.getUniqueID(), null);
            ProjectorOrders.playerJoined(player);
        }
    }

    public static void watchTask(UUID id) {
        TASKS.put(id, null);
    }

    public static long taskId(ItemStack projector) {
        return projector == null || !projector.hasTagCompound() ? 0
            : projector.getTagCompound()
                .getLong(TASK_TAG);
    }

    static void setTaskId(ItemStack tool, long id) {
        tool.getTagCompound()
            .setLong(TASK_TAG, id);
    }

    static long newTaskId() {
        return ThreadLocalRandom.current()
            .nextLong(1, Long.MAX_VALUE);
    }

    public static void startTask(EntityPlayerMP player, ItemStack projector, ItemStack snapshot) {
        long id = newTaskId();
        setTaskId(projector, id);
        setTaskId(snapshot, id);
        WirelessCardInventory.sync(player, projector);
        watchTask(player.getUniqueID());
    }

    public static ItemStack workingTool(UUID owner) {
        ProjectorSession session = ProjectorSession.of(owner);
        return session != null ? session.projector : ProjectorPreparation.tool(owner);
    }

    public static void cancel(EntityPlayerMP player, int location, long task) {
        UUID owner = player.getUniqueID();
        ItemStack projector = projectorAt(player, location);
        ItemStack running = workingTool(owner);
        if (projector != null && taskId(projector) == task) {
            if (ProjectorOrders.reclaiming(owner, task)) return;
            if (running != null && taskId(running) == task && ProjectorBuilder.cancel(player)) return;
            if (ProjectorOrders.cancel(player, task, true)) return;
        }
        refuse(player, busy(owner) || ProjectorOrders.has(owner) ? "other_tool" : "nothing_running");
    }

    // Orders can outlive a session or a logout. Only look up a player when their state changes.
    private static void syncTasks() {
        TASKS.entrySet()
            .removeIf(entry -> {
                UUID id = entry.getKey();
                ItemStack running = workingTool(id);
                long task = running == null ? ProjectorOrders.taskId(id) : taskId(running);
                byte state = task != 0 ? ProjectorTaskPacket.ORDER : ProjectorTaskPacket.IDLE;
                if (running != null) state = ProjectorOrders.stationBuilding(id, running) ? ProjectorTaskPacket.STATION
                    : ProjectorTaskPacket.RUNNING;
                Task previous = entry.getValue();
                if (previous == null || previous.state() != state || previous.id() != task) {
                    EntityPlayerMP player = playerOf(id);
                    if (player == null) return true;
                    ScienceNotLeisure.network
                        .sendTo(new ProjectorTaskPacket(state, task, ProjectorOrders.tasks(id)), player);
                    entry.setValue(new Task(state, task));
                }
                return state == ProjectorTaskPacket.IDLE;
            });
    }

    @SubscribeEvent
    public static void loggedOut(PlayerLoggedOutEvent event) {
        if (!(event.player instanceof EntityPlayerMP player)) return;
        TASKS.remove(player.getUniqueID());
        ProjectorQuote.cancel(player.getUniqueID());
        ProjectorPreparation.left(player.getUniqueID());
        ProjectorSession.left(player);
        writePlans(player);
    }

    @SubscribeEvent
    public static void changedDimension(PlayerChangedDimensionEvent event) {
        if (event.player instanceof EntityPlayerMP player) refreshWorld(player);
    }

    @SubscribeEvent
    public static void respawn(PlayerRespawnEvent event) {
        if (event.player instanceof EntityPlayerMP player) refreshWorld(player);
    }

    private static void refreshWorld(EntityPlayerMP player) {
        UUID owner = player.getUniqueID();
        TASKS.put(owner, null);
        ProjectorQuote.cancel(owner);
        ProjectorSession.forgetViewer(owner);
    }

    // Must run before the last save, so what a job still holds is saved with its player or the world.
    public static void stopping() {
        for (UUID id : new ArrayList<>(LATE_PLANS.keySet())) {
            EntityPlayerMP player = playerOf(id);
            if (player != null) writePlans(player);
        }
        load = overrun = 0;
        slowTicks = turn = 0;
        LATE_PLANS.clear();
        ProjectorPreparation.clear();
        ProjectorSession.clear();
        ProjectorLight.stopping();
        ProjectorBuilder.clearCurtains();
        ProjectorNeighbours.clear();
        ProjectorFormation.clear();
        ProjectorChunks.clear();
        StationSnapshot.clearProcessors();
        ProjectorOrders.stopping();
        TASKS.clear();
        ProjectorReading.clear();
        ProjectorSimulation.clearShared();
        BUILDS.clear();
        READS.clear();
        QUOTES.clear();
        ProjectorQuote.clear();
        PLANS.clear();
        HIDDEN.clear();
        STATION_LOAD.clear();
    }

    public static boolean busy(UUID id) {
        return ProjectorPreparation.contains(id) || ProjectorSession.of(id) != null;
    }

    public static ItemStack projectorAt(EntityPlayer player, int location) {
        CardSlot slot = WirelessCardInventory.resolve(player, location);
        if (slot == null) return null;
        ItemStack stack = slot.inventory()
            .getStackInSlot(slot.index());
        return stack != null && stack.getItem() instanceof MultiblockProjector ? stack : null;
    }

    public static void applyPlan(EntityPlayerMP player, int location, NBTTagCompound tag) {
        ItemStack stack = projectorAt(player, location);
        if (stack == null) return;
        UUID id = player.getUniqueID();
        LATE_PLANS.computeIfAbsent(id, key -> new IdentityHashMap<>())
            .put(stack, tag);
        if (PLANS.pass(id)) writePlans(player);
    }

    private static void writeDuePlans() {
        for (UUID id : new ArrayList<>(LATE_PLANS.keySet())) {
            if (!PLANS.pass(id)) continue;
            EntityPlayerMP player = playerOf(id);
            if (player == null) LATE_PLANS.remove(id);
            else writePlans(player);
        }
    }

    // Call this before reading a projector's plan: newer edits may still wait here.
    public static void writePlans(EntityPlayerMP player) {
        Map<ItemStack, NBTTagCompound> late = LATE_PLANS.remove(player.getUniqueID());
        if (late == null) return;
        late.forEach((stack, tag) -> {
            try {
                writePlan(player, stack, tag);
            } catch (RuntimeException e) {
                // A tampered client can send tags of the wrong type, which would crash the server on logout.
                ScienceNotLeisure.LOG.warn("Dropped a broken projector plan from {}", player.getCommandSenderName(), e);
            }
        });
    }

    private static void writePlan(EntityPlayerMP player, ItemStack stack, NBTTagCompound tag) {
        ProjectorPlan plan = new ProjectorPlan();
        plan.readFromNBT(tag);
        if (plan.hasMachine() && !ProjectorMachines.isSupported(plan.machine)) plan.clear();
        plan.dropUnknownHatches();
        if (!plan.write(stack)) player.addChatMessage(new ChatComponentTranslation("gtnl.projector.plan_too_big"));
        WirelessCardInventory.sync(player, stack);
    }

    public static void openGui(EntityPlayerMP player, int location) {
        if (projectorAt(player, location) == null) return;
        writePlans(player);
        var factory = GuiFactories.playerInventory();
        if (location < 0) factory.openFromBaubles(player, -location - 1);
        else if (location == 0) factory.openFromMainHand(player);
        else factory.openFromPlayerInventory(player, location - 1);
    }

    public static void refuse(EntityPlayerMP player, String reason, Object... args) {
        player.addChatMessage(new ChatComponentTranslation(LANG + reason, args));
    }

    public static IChatComponent counted(IChatComponent line, String key, int count) {
        return count == 0 ? line
            : new ChatComponentTranslation(
                "gtnl.projector.joined",
                line,
                new ChatComponentTranslation(LANG + key, count));
    }

    public static EntityPlayerMP playerOf(UUID id) {
        for (Object entry : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (entry instanceof EntityPlayerMP player && player.getUniqueID()
                .equals(id)) return player;
        }
        return null;
    }

    public static boolean present(EntityPlayerMP player, int dimension) {
        return player != null && player.isEntityAlive() && player.dimension == dimension;
    }

    public static double distanceSq(Entity entity, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return distanceSq(entity.posX, entity.posY, entity.posZ, minX, minY, minZ, maxX, maxY, maxZ);
    }

    static double distanceSq(double x, double y, double z, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        double dx = Math.max(0, Math.max(minX - x, x - maxX - 1));
        double dy = Math.max(0, Math.max(minY - y, y - maxY - 1));
        double dz = Math.max(0, Math.max(minZ - z, z - maxZ - 1));
        return dx * dx + dy * dy + dz * dz;
    }

    public static <T extends WorldSavedData> T savedData(Class<T> type, String name, Function<String, T> create) {
        World world = DimensionManager.getWorld(0);
        if (world == null) return null;
        T data = type.cast(world.mapStorage.loadData(type, name));
        if (data == null) {
            data = create.apply(name);
            world.mapStorage.setData(name, data);
        }
        return data;
    }

    private static int now() {
        return MinecraftServer.getServer()
            .getTickCounter();
    }
}
