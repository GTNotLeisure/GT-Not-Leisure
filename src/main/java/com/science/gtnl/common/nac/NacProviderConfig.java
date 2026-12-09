package com.science.gtnl.common.nac;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.science.gtnl.ScienceNotLeisure;

public class NacProviderConfig {

    public enum ListMode {
        BLACKLIST,
        WHITELIST
    }

    public ListMode playerListMode = ListMode.BLACKLIST;
    public ListMode readListMode = ListMode.BLACKLIST;
    public List<UUID> players = new ArrayList<>();
    public List<ReadGrant> readGrants = new ArrayList<>();
    public List<Provider> providers = new ArrayList<>();

    public boolean allowsPlayer(UUID player) {
        return players.contains(player) == (playerListMode == ListMode.WHITELIST);
    }

    public boolean blocksRead(UUID player, int dimension, int x, int y, int z) {
        for (ReadGrant grant : readGrants) {
            if ((grant.player == null || player.equals(grant.player)) && dimension == grant.dimension
                && x == grant.x
                && y == grant.y
                && z == grant.z) return true;
        }
        return false;
    }

    public static class ReadGrant {

        public UUID player;
        public int dimension, x, y, z;
    }

    public static class Provider {

        public String id;
        public String name;
        public String baseUrl;
        public String protocol;
        public String apiKey;
        public String apiKeyEnv;
        public String proxy;
        public List<Model> models = new ArrayList<>();
        public boolean fetchModels;
        public int discoveredContext = 32768;
        public List<String> discoveredEfforts = new ArrayList<>();

        private void discover(List<Route> routes) throws IOException {
            String key = credential();
            if (key == null || key.isEmpty()) return;
            HttpURLConnection connection = (HttpURLConnection) URI.create(baseUrl.replaceAll("/+$", "") + "/models")
                .toURL()
                .openConnection(connectionProxy());
            try {
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(8000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Authorization", "Bearer " + key);
                if (connection.getResponseCode() != 200) return;
                try (InputStream input = connection.getInputStream()) {
                    byte[] response = input.readNBytes(262145);
                    if (response.length > 262144) return;
                    var data = new JsonParser().parse(new String(response, StandardCharsets.UTF_8))
                        .getAsJsonObject()
                        .getAsJsonArray("data");
                    Set<String> known = new HashSet<>();
                    for (Model model : models) known.add(model.id);
                    for (var entry : data) {
                        if (routes.size() >= 32) break;
                        if (!entry.isJsonObject()) continue;
                        var value = entry.getAsJsonObject()
                            .get("id");
                        if (value == null || !value.isJsonPrimitive()
                            || !value.getAsJsonPrimitive()
                                .isString())
                            continue;
                        String id = value.getAsString();
                        if (id.isBlank() || id.length() > 128 || !known.add(id)) continue;
                        Model model = new Model();
                        model.id = id;
                        model.label = id.substring(0, Math.min(48, id.length()))
                            .replaceAll("[^\\p{L}\\p{N} ._-]", "-");
                        model.context = discoveredContext;
                        model.efforts = List.copyOf(discoveredEfforts);
                        routes.add(new Route(this, model));
                    }
                }
            } finally {
                connection.disconnect();
            }
        }

        public String credential() {
            return apiKeyEnv == null || apiKeyEnv.isEmpty() ? apiKey : System.getenv(apiKeyEnv);
        }

        public Proxy connectionProxy() {
            if (proxy == null || proxy.isEmpty()) return Proxy.NO_PROXY;
            URI uri = URI.create(proxy);
            if (!"http".equals(uri.getScheme()) && !"socks".equals(uri.getScheme()))
                throw new IllegalArgumentException();
            return new Proxy(
                "http".equals(uri.getScheme()) ? Proxy.Type.HTTP : Proxy.Type.SOCKS,
                InetSocketAddress.createUnresolved(uri.getHost(), uri.getPort()));
        }
    }

    public static class Model {

        public boolean enabled = true;
        public String id;
        public String label;
        public int context;
        public List<String> efforts = new ArrayList<>();
    }

    public record Route(Provider provider, Model model) {}

    public List<Route> discoverModels(List<Route> manual) {
        List<Route> result = new ArrayList<>(manual);
        for (Provider provider : providers) {
            if (Thread.currentThread()
                .isInterrupted() || result.size() >= 32) break;
            if (provider.fetchModels) {
                try {
                    provider.discover(result);
                } catch (IOException | RuntimeException e) {
                    ScienceNotLeisure.LOG.warn("NAC model discovery failed for a configured provider.");
                }
            }
        }
        return List.copyOf(result);
    }

    private static boolean validSettings(int context, List<String> efforts) {
        return context >= 512 && context <= 4000000
            && efforts != null
            && efforts.size() <= 8
            && Set.of("none", "minimal", "low", "medium", "high", "xhigh", "max")
                .containsAll(efforts);
    }

    public List<Route> routes() {
        List<Route> routes = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Provider provider : providers) {
            URI base = URI.create(provider.baseUrl);
            if (!ids.add(provider.id) || provider.id == null
                || base.getHost() == null
                || base.getUserInfo() != null
                || base.getQuery() != null
                || base.getFragment() != null
                || !Set.of("https", "http")
                    .contains(base.getScheme())
                || !Set.of("responses", "chat_completions")
                    .contains(provider.protocol))
                throw new IllegalArgumentException();
            provider.connectionProxy();
            if (provider.fetchModels && !validSettings(provider.discoveredContext, provider.discoveredEfforts))
                throw new IllegalArgumentException();
            for (Model model : provider.models) {
                if (!model.enabled) continue;
                if (routes.size() >= 32 || !validSettings(model.context, model.efforts)
                    || model.id.isEmpty()
                    || model.id.length() > 128
                    || !model.label.matches("[\\p{L}\\p{N} ._-]{1,48}")) throw new IllegalArgumentException();
                routes.add(new Route(provider, model));
            }
        }
        return routes;
    }

    public static NacProviderConfig read(Path path) throws IOException {
        Gson gson = new GsonBuilder().setPrettyPrinting()
            .create();
        if (!Files.exists(path)) {
            Files.createDirectories(path.getParent());
            Files.writeString(path, gson.toJson(new NacProviderConfig()));
        }
        if (Files.size(path) > 262144) throw new IOException("Oversized NAC configuration");
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonObject json = new JsonParser().parse(reader)
                .getAsJsonObject();
            if (json.has("allowedPlayers") && !json.has("players")) {
                json.add("players", json.get("allowedPlayers"));
                if (!json.has("playerListMode")) json.addProperty("playerListMode", "WHITELIST");
                if (!json.has("readListMode")) json.addProperty("readListMode", "WHITELIST");
            }
            NacProviderConfig config = gson.fromJson(json, NacProviderConfig.class);
            if (config.readGrants.size() > 1024 || config.players.size() > 1024
                || config.playerListMode == null
                || config.readListMode == null
                || config.readGrants.contains(null)) throw new IOException("Invalid NAC limits");
            config.routes();
            return config;
        }
    }
}
