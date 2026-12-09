package com.science.gtnl.common.nac;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.science.gtnl.common.nac.NacProviderConfig.Route;

public class NacStream implements Runnable {

    public record Event(int kind, String text) {}

    public static final int TEXT = 1, THOUGHT = 2, RETRY = 3, DONE = 4, ERROR = 5;
    private final ArrayBlockingQueue<Event> events = new ArrayBlockingQueue<>(64);
    private final Route route;
    private final byte[] payload;
    private final int retries;
    private final int interval;
    private volatile boolean cancelled;
    private int received;
    private boolean finished;
    private long inputTokens = -1, outputTokens = -1, cachedTokens = -1;

    public NacStream(Route route, JsonArray messages, String effort, int outputLimit, int retries, int interval) {
        this.route = route;
        this.retries = retries;
        this.interval = interval;
        JsonObject body = new JsonObject();
        body.addProperty("model", route.model().id);
        body.addProperty("stream", true);
        boolean responses = "responses".equals(route.provider().protocol);
        body.add(responses ? "input" : "messages", messages);
        body.addProperty(responses ? "max_output_tokens" : "max_completion_tokens", outputLimit);
        if (responses) body.addProperty("store", false);
        else {
            JsonObject options = new JsonObject();
            options.addProperty("include_usage", true);
            body.add("stream_options", options);
        }
        if (!effort.isEmpty()) {
            if (responses) {
                JsonObject reasoning = new JsonObject();
                reasoning.addProperty("effort", effort);
                body.add("reasoning", reasoning);
            } else body.addProperty("reasoning_effort", effort);
        }
        payload = body.toString()
            .getBytes(StandardCharsets.UTF_8);
    }

    public Event poll() {
        return events.poll();
    }

    public void cancel() {
        cancelled = true;
        events.clear();
    }

    private void emit(int kind, String text) throws InterruptedException {
        while (!cancelled) {
            if (events.offer(new Event(kind, text), 1, TimeUnit.SECONDS)) return;
        }
        throw new CancellationException();
    }

    @Override
    public void run() {
        try {
            for (int attempt = 0; !cancelled; attempt++) {
                try {
                    request();
                    emit(DONE, inputTokens + "/" + outputTokens + "/" + cachedTokens);
                    return;
                } catch (IOException e) {
                    if (received != 0 || attempt >= retries || e instanceof ProtocolFailure) break;
                    emit(RETRY, (attempt + 1) + "/" + retries + "/" + interval);
                    TimeUnit.SECONDS.sleep(interval);
                }
            }
            if (!cancelled) emit(ERROR, "");
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        } catch (RuntimeException e) {
            if (!cancelled) {
                try {
                    emit(ERROR, "");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread()
                        .interrupt();
                }
            }
        }
    }

    private void request() throws IOException, InterruptedException {
        boolean responses = "responses".equals(route.provider().protocol);
        String base = route.provider().baseUrl.replaceAll("/+$", "");
        URL url = new URL(base + (responses ? "/responses" : "/chat/completions"));
        HttpURLConnection connection = (HttpURLConnection) url.openConnection(
            route.provider()
                .connectionProxy());
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            String credential = route.provider()
                .credential();
            if (credential == null || credential.isEmpty()) throw new ProtocolFailure();
            connection.setRequestProperty("Authorization", "Bearer " + credential);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "text/event-stream");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
            }
            int status = connection.getResponseCode();
            if (status == 429 || status == 408 || status >= 500) throw new IOException();
            if (status != 200) throw new ProtocolFailure();
            try (InputStream input = new BufferedInputStream(connection.getInputStream())) {
                consume(input, responses);
            }
        } finally {
            connection.disconnect();
        }
    }

    private void consume(InputStream input, boolean responses) throws IOException, InterruptedException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
        for (int bytes = 0; bytes < 2097152; bytes++) {
            if (cancelled || Thread.currentThread()
                .isInterrupted()) throw new InterruptedException();
            if (System.nanoTime() > deadline) throw new ProtocolFailure();
            int b = input.read();
            if (b == -1) throw new EOFException();
            if (b == '\n') {
                String value = line.toString(StandardCharsets.UTF_8);
                line.reset();
                if (!value.startsWith("data:")) continue;
                String data = value.substring(5)
                    .trim();
                if ("[DONE]".equals(data)) {
                    if (!finished) throw new ProtocolFailure();
                    return;
                }
                JsonObject json = new JsonParser().parse(data)
                    .getAsJsonObject();
                if (json.has("error")) throw new ProtocolFailure();
                if (responses) {
                    String type = string(json, "type");
                    if ("response.completed".equals(type)) {
                        readUsage(json.getAsJsonObject("response"), true);
                        return;
                    }
                    if ("response.failed".equals(type) || "response.incomplete".equals(type) || "error".equals(type))
                        throw new ProtocolFailure();
                    if ("response.output_text.delta".equals(type)) delta(TEXT, string(json, "delta"));
                    if ("response.reasoning_summary_text.delta".equals(type)) delta(THOUGHT, string(json, "delta"));
                } else {
                    readUsage(json, false);
                    JsonArray choices = json.getAsJsonArray("choices");
                    if (choices == null || choices.size() == 0) continue;
                    JsonObject choice = choices.get(0)
                        .getAsJsonObject();
                    JsonObject delta = choice.getAsJsonObject("delta");
                    if (delta != null) {
                        delta(TEXT, string(delta, "content"));
                        delta(THOUGHT, string(delta, "reasoning_content"));
                    }
                    if (!string(choice, "finish_reason").isEmpty()) finished = true;
                }
            } else if (b != '\r') {
                if (line.size() >= 32768) throw new ProtocolFailure();
                line.write(b);
            }
        }
        throw new ProtocolFailure();
    }

    private void readUsage(JsonObject envelope, boolean responses) {
        if (envelope == null || !envelope.has("usage")
            || !envelope.get("usage")
                .isJsonObject())
            return;
        JsonObject usage = envelope.getAsJsonObject("usage");
        String input = responses ? "input_tokens" : "prompt_tokens";
        inputTokens = count(usage, input);
        outputTokens = count(usage, responses ? "output_tokens" : "completion_tokens");
        if (usage.has(input + "_details") && usage.get(input + "_details")
            .isJsonObject()) cachedTokens = count(usage.getAsJsonObject(input + "_details"), "cached_tokens");
        else cachedTokens = count(usage, "prompt_cache_hit_tokens");
    }

    private static long count(JsonObject obj, String name) {
        if (!obj.has(name) || !obj.get(name)
            .isJsonPrimitive()) return -1;
        return Math.max(
            -1,
            Math.min(
                100000000L,
                obj.get(name)
                    .getAsLong()));
    }

    private void delta(int kind, String text) throws IOException, InterruptedException {
        received += text.length();
        if (received > 16384) throw new ProtocolFailure();
        for (int i = 0; i < text.length();) {
            int end = Math.min(i + 480, text.length());
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            emit(kind, text.substring(i, end));
            i = end;
        }
    }

    private static String string(JsonObject obj, String key) {
        JsonElement element = obj.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }

    private static class ProtocolFailure extends IOException {
    }
}
