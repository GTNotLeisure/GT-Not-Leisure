package com.science.gtnl.common.nac;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import com.gtnewhorizon.gtnhlib.config.ConfigurationManager;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.nac.NacProviderConfig.Route;
import com.science.gtnl.common.nac.NacTerminalData.Address;
import com.science.gtnl.config.ConfigRegistry;
import com.science.gtnl.config.NacChatConfig;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

@EventBusSubscriber(phase = Phase.PRE)
public class NacChatServer {

    private record Catalog(NacProviderConfig config, List<Route> routes) {}

    private static final int SESSION_LIMIT = 256;
    private static int turnSequence;

    private static final Map<Address, NacSession> sessions = new HashMap<>();
    private static final Map<UUID, Long> lastRequest = new HashMap<>();
    private static Catalog catalog;
    private static CompletableFuture<Catalog> loading;
    private static ThreadPoolExecutor workers;
    private static long nextReload;
    private static int revision;
    private static long surveySlice, surveyDeadline;
    private static volatile Thread serverThread;

    static NacSession session(Address terminal, boolean create) {
        NacSession session = sessions.get(terminal);
        if (session == null && create && sessions.size() < SESSION_LIMIT) {
            session = new NacSession();
            sessions.put(terminal, session);
        }
        return session;
    }

    static void reset(Address terminal) {
        NacSession session = sessions.remove(terminal);
        if (session != null) session.cancel();
    }

    static int nextTurn() {
        if (++turnSequence == 0) ++turnSequence;
        return turnSequence;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || workers == null) return;
        applyCatalog();
        long scanning = sessions.values()
            .stream()
            .filter(NacSession::isScanning)
            .count();
        surveySlice = Math.min(500_000L, 2_000_000L / Math.max(1, scanning));
        surveyDeadline = System.nanoTime() + 2_000_000L;
        for (NacSession session : sessions.values()) session.tick();
    }

    static boolean onServerThread() {
        return Thread.currentThread() == serverThread;
    }

    static void preferencesChanged(Address terminal) {
        for (NacChatSync window : windows.values()) window.refreshPreferences(terminal);
    }

    public static void removeTerminal(IGregTechTileEntity tile, UUID id) {
        Address terminal = Address.of(tile, id);
        reset(terminal);
        NacTerminalData.get(tile.getWorld())
            .remove(terminal);
    }

    private static final Map<EntityPlayer, NacChatSync> windows = new ConcurrentHashMap<>();

    static long surveySliceNanos() {
        return Math.max(0, Math.min(surveySlice, surveyDeadline - System.nanoTime()));
    }

    public static void bind(EntityPlayer player, NacChatSync window) {
        windows.put(player, window);
    }

    public static void unbind(EntityPlayer player, NacChatSync window) {
        windows.remove(player, window);
    }

    public static void receive(EntityPlayer player, long nonce, int model, String text, int turn) {
        NacChatSync window = windows.get(player);
        if (window != null) window.receive(nonce, model, text, turn);
    }

    public static void start() {
        stop();
        try {
            if (!NacChatConfig.enabled) return;
            serverThread = Thread.currentThread();
            workers = new ThreadPoolExecutor(0, 4, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "GTNL NAC chat");
                thread.setDaemon(true);
                return thread;
            });
            loadCatalog();
        } catch (Exception e) {
            ScienceNotLeisure.LOG.warn("NAC chat configuration could not be loaded.");
            stop();
        }
    }

    static boolean reload(EntityPlayer player) {
        if (!authorized(player) || !player.canCommandSenderUseCommand(4, "gtnl")
            || loading != null
            || System.nanoTime() < nextReload) return false;
        nextReload = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        try {
            loadCatalog();
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    private static void applyCatalog() {
        if (loading == null || !loading.isDone()) return;
        try {
            Catalog next = loading.join();
            if (next == null) return;
            ConfigurationManager.reloadConfig(NacChatConfig.class, "runtime");
            for (NacSession session : sessions.values()) session.cancel();
            catalog = next;
            revision++;
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("NAC chat configuration could not be applied.");
        } finally {
            loading = null;
        }
    }

    static boolean loading() {
        return loading != null;
    }

    static int revision() {
        return revision;
    }

    private static void loadCatalog() {
        Path path = configurationPath();
        loading = CompletableFuture.supplyAsync(() -> {
            try {
                NacProviderConfig next = NacProviderConfig.read(path);
                return new Catalog(next, next.discoverModels(next.routes()));
            } catch (IOException | RuntimeException e) {
                ScienceNotLeisure.LOG.warn("NAC chat configuration could not be loaded.");
                return null;
            }
        }, workers);
    }

    private static Path configurationPath() {
        return Loader.instance()
            .getConfigDir()
            .toPath()
            .resolve(ConfigRegistry.DIRECTORY)
            .resolve("nac-providers.json");
    }

    public static void stop() {
        serverThread = null;
        loading = null;
        for (NacSession session : sessions.values()) session.cancel();
        if (workers != null) workers.shutdownNow();
        workers = null;
        catalog = null;
        sessions.clear();
        nextReload = 0;
        lastRequest.clear();
        windows.clear();
        revision++;
    }

    public static boolean authorized(EntityPlayer player) {
        if (!NacChatConfig.enabled || workers == null
            || catalog == null
            || !catalog.config.allowsPlayer(player.getUniqueID())) return false;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return false;
        if (!server.isSinglePlayer()) return server.isServerInOnlineMode();
        return player instanceof EntityPlayerMP host && host.playerNetServerHandler != null
            && host.playerNetServerHandler.netManager.isLocalChannel()
            && server.getServerOwner()
                .equals(host.getCommandSenderName());
    }

    public static List<Route> routes() {
        return catalog == null ? List.of() : catalog.routes;
    }

    public static NacProviderConfig config() {
        return catalog.config;
    }

    public static Future<?> submit(UUID player, NacStream stream, boolean continuation) {
        long now = System.nanoTime();
        if (lastRequest.size() >= SESSION_LIMIT) lastRequest.values()
            .removeIf(last -> now - last >= TimeUnit.SECONDS.toNanos(2));
        Long last = lastRequest.get(player);
        if (workers == null || !continuation && last != null && now - last < TimeUnit.SECONDS.toNanos(2)) return null;
        try {
            Future<?> task = workers.submit(stream);
            lastRequest.put(player, now);
            return task;
        } catch (RejectedExecutionException e) {
            return null;
        }
    }

    static boolean canSubmit(UUID player) {
        Long last = lastRequest.get(player);
        return last == null || System.nanoTime() - last >= TimeUnit.SECONDS.toNanos(2);
    }
}
