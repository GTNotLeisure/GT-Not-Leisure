package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.DimensionManager;

import com.cleanroommc.modularui.factory.GuiFactories;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.wireless.WirelessCardInventory;
import com.science.gtnl.common.wireless.WirelessCardInventory.CardSlot;
import com.science.gtnl.config.MachineConfig;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerChangedDimensionEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

@EventBusSubscriber(phase = Phase.PRE)
public class ProjectorServer {

    public static final String LANG = "gtnl.projector.build.";
    public static final int BUILD_COOLDOWN_TICKS = 40, READ_COOLDOWN_TICKS = 100, QUOTE_COOLDOWN_TICKS = 20,
        PLAN_COOLDOWN_TICKS = 4, HIDDEN_COOLDOWN_TICKS = 20;
    public static final long BUSY_TICK_NANOS = 45_000_000;
    public static final int LEAST_SHARE = 5;
    public static final Cooldown BUILDS = new Cooldown(BUILD_COOLDOWN_TICKS), READS = new Cooldown(READ_COOLDOWN_TICKS),
        QUOTES = new Cooldown(QUOTE_COOLDOWN_TICKS), PLANS = new Cooldown(PLAN_COOLDOWN_TICKS),
        HIDDEN = new Cooldown(HIDDEN_COOLDOWN_TICKS);
    private static final Map<UUID, Map<ItemStack, NBTTagCompound>> LATE_PLANS = new HashMap<>();

    public static class Cooldown {

        private final Map<UUID, Integer> last = new HashMap<>();
        private final int ticks;

        public Cooldown(int ticks) {
            this.ticks = ticks;
        }

        public boolean ready(UUID id) {
            Integer before = last.get(id);
            return before == null || now() - before >= ticks;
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
                .removeIf(before -> now - before >= ticks);
        }

        public void clear() {
            last.clear();
        }
    }

    public static class Budget {

        private long remaining;
        private int sharing;

        public Budget(long nanos, int sharing) {
            remaining = nanos;
            this.sharing = sharing;
        }

        public long share() {
            return Math.max(0, remaining) / Math.max(1, sharing--);
        }

        public void spend(long nanos) {
            remaining -= nanos;
        }
    }

    private ProjectorServer() {}

    @SubscribeEvent
    public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        BUILDS.prune();
        READS.prune();
        QUOTES.prune();
        PLANS.prune();
        HIDDEN.prune();
        if (!LATE_PLANS.isEmpty()) guarded(share -> writeDuePlans(), null);
        int running = ProjectorPreparation.running() + ProjectorSession.running()
            + ProjectorReading.running()
            + ProjectorNeighbours.running()
            + ProjectorLight.running();
        if (running > 0) {
            Budget budget = new Budget(tickNanos(), running);
            // Mostly waits for other threads, so what it leaves of its share goes to the rest.
            guarded(ProjectorLight::tick, budget);
            guarded(ProjectorPreparation::tick, budget);
            guarded(ProjectorSession::tick, budget);
            guarded(ProjectorReading::tick, budget);
            guarded(ProjectorNeighbours::tick, budget);
        }
        guarded(share -> ProjectorOrders.tick(), null);
        guarded(share -> ProjectorChunks.tick(), null);
        guarded(share -> ProjectorBuilder.openCurtains(), null);
        guarded(share -> ProjectorLight.send(), null);
    }

    private static void guarded(Consumer<Budget> work, Budget budget) {
        try {
            work.accept(budget);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.error("Projector work failed", e);
        }
    }

    private static long tickNanos() {
        long most = MachineConfig.projector.placeBudgetMillis * 1_000_000L;
        MinecraftServer server = MinecraftServer.getServer();
        long left = BUSY_TICK_NANOS - server.tickTimeArray[server.getTickCounter() % server.tickTimeArray.length];
        return Math.max(most / LEAST_SHARE, Math.min(most, left));
    }

    @SubscribeEvent
    public static void loggedOut(PlayerLoggedOutEvent event) {
        if (!(event.player instanceof EntityPlayerMP player)) return;
        ProjectorPreparation.cancel(player.getUniqueID());
        ProjectorSession.left(player);
        writePlans(player);
    }

    @SubscribeEvent
    public static void changedDimension(PlayerChangedDimensionEvent event) {
        ProjectorSession.forgetViewer(event.player.getUniqueID());
    }

    // Must run before the last save, so what a job still holds is saved with its player or the world.
    public static void stopping() {
        for (UUID id : new ArrayList<>(LATE_PLANS.keySet())) {
            EntityPlayerMP player = playerOf(id);
            if (player != null) writePlans(player);
        }
        LATE_PLANS.clear();
        ProjectorPreparation.clear();
        ProjectorSession.clear();
        ProjectorLight.stopping();
        ProjectorBuilder.clearCurtains();
        ProjectorNeighbours.clear();
        ProjectorChunks.clear();
        ProjectorOrders.stopping();
        ProjectorReading.clear();
        ProjectorSimulation.clearShared();
        BUILDS.clear();
        READS.clear();
        QUOTES.clear();
        PLANS.clear();
        HIDDEN.clear();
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
        double dx = Math.max(0, Math.max(minX - entity.posX, entity.posX - maxX - 1));
        double dy = Math.max(0, Math.max(minY - entity.posY, entity.posY - maxY - 1));
        double dz = Math.max(0, Math.max(minZ - entity.posZ, entity.posZ - maxZ - 1));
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
