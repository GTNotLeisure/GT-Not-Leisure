package com.science.gtnl.common.render;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import net.minecraft.util.ResourceLocation;

import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class PlayerDollRenderManager {

    public static boolean offlineMode = false;
    public static Set<String> BLACKLISTED_UUIDS = failureCache();
    public static Set<String> BLACKLISTED_NAMES = failureCache();
    public static Set<String> BLACKLISTED_SKIN_URLS = failureCache();
    public static Set<String> BLACKLISTED_CAPE_URLS = failureCache();
    public static Map<String, String> UUID_CACHE = CacheBuilder.newBuilder()
        .maximumSize(2048)
        .<String, String>build()
        .asMap();

    private static Set<String> failureCache() {
        return Collections.newSetFromMap(
            CacheBuilder.newBuilder()
                .maximumSize(1024)
                .expireAfterWrite(5, TimeUnit.MINUTES)
                .<String, Boolean>build()
                .asMap());
    }

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 5000;

    public static HttpURLConnection openConnection(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        return connection;
    }

    public static class AsyncDownloader {

        public static Map<String, Future<String>> pendingTasks = new ConcurrentHashMap<>();
        // Daemon threads, so a download that is still running never keeps the game from closing.
        public static ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "GTNL Player Doll Downloader");
            thread.setDaemon(true);
            return thread;
        });
        public static Map<String, Future<ResourceLocation>> pendingDownloads = new ConcurrentHashMap<>();

        private static final Set<String> failedDownloads = failureCache();
        private static final Map<String, ResourceLocation> completedTextures = CacheBuilder.newBuilder()
            .maximumSize(512)
            .expireAfterAccess(5, TimeUnit.MINUTES)
            .<String, ResourceLocation>build()
            .asMap();

        public static void clear() {
            failedDownloads.clear();
            completedTextures.clear();
        }

        public static ResourceLocation getTexture(String key, Callable<ResourceLocation> task) {
            return submit(key, task, pendingDownloads, completedTextures);
        }

        public static String getUUID(String username, Callable<String> task) {
            return submit(username.toLowerCase(Locale.ROOT), task, pendingTasks, UUID_CACHE);
        }

        private static <T> T submit(String key, Callable<T> task, Map<String, Future<T>> pending,
            Map<String, T> cache) {
            T cached = cache.get(key);
            if (cached != null) return cached;
            if (failedDownloads.contains(key) || pending.size() >= 128 || pending.containsKey(key)) return null;
            FutureTask<T> download = new FutureTask<>(task) {

                @Override
                protected void done() {
                    try {
                        T value = get();
                        if (value == null) failedDownloads.add(key);
                        else cache.put(key, value);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread()
                            .interrupt();
                    } catch (ExecutionException | CancellationException failure) {
                        failedDownloads.add(key);
                    } finally {
                        pending.remove(key, this);
                    }
                }
            };
            if (pending.putIfAbsent(key, download) == null) executor.execute(download);
            return null;
        }
    }

    public static String fetchUUID(String username) {
        String cacheKey = username.toLowerCase(Locale.ROOT);

        if (BLACKLISTED_NAMES.contains(cacheKey)) {
            return null;
        }

        String cached = UUID_CACHE.get(cacheKey);
        if (cached != null) return cached;

        return AsyncDownloader.getUUID(cacheKey, () -> {
            try {
                HttpURLConnection connection = openConnection(
                    "https://api.mojang.com/users/profiles/minecraft/" + username);
                connection.setRequestMethod("GET");

                if (connection.getResponseCode() == 204) {
                    BLACKLISTED_NAMES.add(cacheKey);
                    return null;
                }

                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String json = reader.lines()
                        .collect(Collectors.joining());
                    JsonObject jsonObject = new JsonParser().parse(json)
                        .getAsJsonObject();
                    String uuid = jsonObject.get("id")
                        .getAsString();
                    return uuid;
                }
            } catch (Exception e) {
                BLACKLISTED_NAMES.add(cacheKey);
                return null;
            }
        });
    }

}
