package com.science.gtnl.common.nac;

import static com.science.gtnl.common.nac.NacChatSync.BEGIN;
import static com.science.gtnl.common.nac.NacChatSync.CENSUS;
import static com.science.gtnl.common.nac.NacChatSync.COMMAND;
import static com.science.gtnl.common.nac.NacChatSync.OBSERVATION;
import static com.science.gtnl.common.nac.NacChatSync.RESET;
import static com.science.gtnl.common.nac.NacChatSync.STATUS;
import static com.science.gtnl.common.nac.NacChatSync.USAGE;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Future;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.science.gtnl.common.nac.NacBlockSurvey.Snapshot;
import com.science.gtnl.common.nac.NacProviderConfig.Route;
import com.science.gtnl.common.nac.NacStream.Event;
import com.science.gtnl.config.NacChatConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public class NacSession {

    record Turn(String role, String text) {}

    record Input(EntityPlayer player, IGregTechTileEntity tile, int index, int effort, boolean observe, String text,
        int turn) {

        boolean accessible() {
            MinecraftServer server = MinecraftServer.getServer();
            return !player.isDead && !tile.isDead()
                && tile.getWorld() == player.worldObj
                && NacChatServer.authorized(player)
                && server.getConfigurationManager()
                    .func_152612_a(player.getCommandSenderName()) == player
                && tile.isUseableByPlayer(player);
        }
    }

    private final Deque<Input> pending = new ArrayDeque<>();
    private Input actor, scanning, resume;
    private Snapshot resumeFacts;
    private NacBlockSurvey survey;
    private long scanNanos, scanMillis;
    private boolean continuing, compact;
    private String prompt;
    private final StringBuilder answer = new StringBuilder();
    private NacStream stream;
    private Future<?> task;
    private int activeTurn;
    private final Event[] recent = new Event[128];
    private int recentCharacters;
    private long sequence, firstRecent;

    private final List<Turn> history = new ArrayList<>();
    private final Deque<Event> transcript = new ArrayDeque<>();
    private int characters;

    List<Event> snapshot() {
        return List.copyOf(transcript);
    }

    int activeTurn() {
        return activeTurn;
    }

    boolean offer(Input input) {
        if (pending.size() >= 8) return false;
        pending.addLast(input);
        return true;
    }

    void stop(int turn) {
        if (turn != 0 && turn == activeTurn) interruptTurn("stopped");
    }

    void cancel() {
        pending.clear();
        interruptTurn("stopped");
    }

    boolean isScanning() {
        return scanning != null;
    }

    void tick() {
        if (actor != null && !actor.accessible()) interruptTurn("stopped");
        Input next = pending.peekFirst();
        if (next != null) {
            if (!next.accessible()) pending.removeFirst();
            else if (NacChatServer.canSubmit(next.player.getUniqueID())) {
                if (stream != null && !compact && next.turn == activeTurn && !"/compact".equals(next.text))
                    interruptTurn("guided");
                if (activeTurn == 0) start(pending.removeFirst());
            }
        }
        if (scanning != null && NacChatServer.surveySliceNanos() > 0) scan();
        if (stream != null) drain();
        if (activeTurn == 0) actor = null;
    }

    private void start(Input input) {
        boolean summarize = "/compact".equals(input.text);
        if (summarize && history.isEmpty()) return;
        actor = input;
        activeTurn = NacChatServer.nextTurn();
        if (!summarize) beginMessage(input);
        if (!summarize && input.observe) {
            scanning = input;
            survey = new NacBlockSurvey(input.player, input.tile, NacChatServer.config());
            scanNanos = 0;
            publish(STATUS, "scanning");
        } else submit(input, null);
        if (scanning == null && stream == null) activeTurn = 0;
    }

    long sequence() {
        return sequence;
    }

    Event event(long cursor) {
        if (cursor < firstRecent || cursor >= sequence) return null;
        return recent[(int) (cursor % recent.length)];
    }

    private void publish(int kind, String text) {
        Event event = new Event(kind, text);
        while (sequence - firstRecent >= recent.length || recentCharacters + text.length() > 65536) {
            int head = (int) (firstRecent++ % recent.length);
            recentCharacters -= recent[head].text()
                .length();
            recent[head] = null;
        }
        recent[(int) (sequence++ % recent.length)] = event;
        recentCharacters += text.length();
        if (kind == RESET) {
            transcript.clear();
            characters = 0;
            return;
        }
        characters += text.length();
        Event last = transcript.peekLast();
        if ((kind == NacStream.TEXT || kind == NacStream.THOUGHT) && last != null
            && last.kind() == kind
            && last.text()
                .length() + text.length() <= 2048) {
            transcript.removeLast();
            event = new Event(kind, last.text() + text);
        }
        transcript.addLast(event);
        while (characters > 65536 || transcript.size() > 2048) {
            do {
                characters -= transcript.removeFirst()
                    .text()
                    .length();
            } while (!transcript.isEmpty() && transcript.getFirst()
                .kind() != BEGIN);
        }
    }

    private void scan() {
        long start = System.nanoTime();
        boolean complete = survey.advance(start + NacChatServer.surveySliceNanos());
        scanNanos += System.nanoTime() - start;
        if (complete) {
            scanMillis = scanNanos / 1000000;
            Input request = scanning;
            int context = NacChatServer.routes()
                .get(request.index)
                .model().context;
            Snapshot snapshot = survey.snapshot(Math.min(24000, context / 2));
            survey = null;
            scanning = null;
            submit(request, snapshot);
            if (stream == null) activeTurn = 0;
        }
    }

    private void submit(Input req, Snapshot snapshot) {
        List<NacObservation> observations = snapshot == null ? List.of() : snapshot.details();
        Route route = NacChatServer.routes()
            .get(req.index);
        List<String> levels = route.model().efforts;
        boolean summarize = "/compact".equals(req.text);
        String user = summarize ? "Summarize this conversation concisely for future turns."
            : "[" + req.player.getCommandSenderName() + "] " + req.text;
        if (!observations.isEmpty()) {
            StringBuilder facts = new StringBuilder(user).append(
                "\nRead-only snapshot. Each block starts a container record. Indented entries are its actual contents or fields:\n");
            int index = 0;
            for (NacObservation fact : observations) facts.append(
                fact.kind()
                    .equals("block") ? "\n" : "  contained ")
                .append('[')
                .append(++index)
                .append("] ")
                .append(fact.kind())
                .append(' ')
                .append(fact.registry())
                .append(" meta=")
                .append(fact.metadata())
                .append(" amount=")
                .append(fact.amount())
                .append('\n');
            user = facts.toString();
        }
        if (snapshot != null) user += "\n" + snapshot.histogram();
        JsonArray messages = new JsonArray();
        String system = summarize
            ? "Summarize prior turns concisely. Preserve concrete facts, quantities and open questions."
            : NacChatPrompt.CORE;
        JsonObject instructions = addMessage(messages, "system", system);
        if (summarize) {
            int room = Math.min(60000, route.model().context * 3 / 4 - 220);
            for (Turn turn : history) {
                int allowance = Math.max(0, room / history.size() - 38);
                String excerpt = turn.text();
                while (excerpt.getBytes(StandardCharsets.UTF_8).length > allowance && !excerpt.isEmpty())
                    excerpt = excerpt.substring(0, excerpt.length() * 3 / 4);
                if (!excerpt.isEmpty()) addMessage(messages, turn.role(), excerpt);
            }
            if (messages.size() < 2) {
                publish(STATUS, "limit");
                return;
            }
        } else for (Turn turn : history) addMessage(messages, turn.role(), turn.text());
        addMessage(messages, "user", user);
        int estimate = messages.toString()
            .getBytes(StandardCharsets.UTF_8).length;
        int budget = Math.min(2048, route.model().context / 4);
        if (!summarize && NacChatPrompt.EXTRA_BYTES <= Math.min(65536, route.model().context - budget) - estimate) {
            system = NacChatPrompt.FULL;
            instructions.addProperty("content", system);
            estimate += NacChatPrompt.EXTRA_BYTES;
        }
        if (estimate + budget > route.model().context || estimate > 65536 || !summarize && history.size() >= 48) {
            if (!summarize && !continuing && !history.isEmpty()) {
                resume = req;
                resumeFacts = snapshot;
                submit(new Input(req.player, req.tile, req.index, req.effort, false, "/compact", 0), null);
                if (stream == null) clearResume();
            } else publish(STATUS, "limit");
            return;
        }
        NacStream pending = new NacStream(
            route,
            messages,
            levels.isEmpty() ? "" : levels.get(req.effort),
            budget,
            NacChatConfig.retries,
            NacChatConfig.retrySeconds);
        task = NacChatServer.submit(req.player.getUniqueID(), pending, continuing);
        if (task == null) {
            publish(STATUS, "busy");
            return;
        }
        stream = pending;
        prompt = user;
        compact = summarize;
        if (summarize) publish(BEGIN, "/compact");
        publish(18, Integer.toString(system.getBytes(StandardCharsets.UTF_8).length + 8));
        if (snapshot != null) {
            publish(19, Long.toString(scanMillis));
            publish(CENSUS, snapshot.types() + "/" + snapshot.total());
            for (String page : snapshot.countPages()) publish(CENSUS, page);
        }
        publish(STATUS, compact ? "compact" : "waiting");
        for (NacObservation fact : observations) publish(
            OBSERVATION,
            fact.kind() + "\t"
                + fact.registry()
                + "\t"
                + fact.metadata()
                + "\t"
                + fact.amount()
                + "\t"
                + fact.translation()
                + "\t"
                + fact.displayTag());
    }

    private void beginMessage(Input input) {
        publish(BEGIN, input.player.getCommandSenderName() + "\t" + input.text);
    }

    private void drain() {
        StringBuilder text = new StringBuilder();
        StringBuilder thought = new StringBuilder();
        for (int i = 0; i < 32 && text.length() + thought.length() < 2048; i++) {
            Event event = stream.poll();
            if (event == null) break;
            if (event.kind() == NacStream.TEXT) {
                answer.append(event.text());
                if (!compact) text.append(event.text());
            } else if (event.kind() == NacStream.THOUGHT) {
                if (!compact) thought.append(event.text());
            } else {
                if (event.kind() == NacStream.RETRY) publish(NacStream.RETRY, event.text());
                else {
                    if (!text.isEmpty()) publish(NacStream.TEXT, text.toString());
                    if (!thought.isEmpty()) publish(NacStream.THOUGHT, thought.toString());
                    if (event.kind() == NacStream.DONE) publish(17, event.text());
                    finish(event.kind() == NacStream.DONE && !answer.isEmpty());
                    return;
                }
            }
        }
        if (!text.isEmpty()) publish(NacStream.TEXT, text.toString());
        if (!thought.isEmpty()) publish(NacStream.THOUGHT, thought.toString());
    }

    private void finish(boolean success) {
        if (success) {
            if (compact) {
                history.clear();
                publish(RESET, "");
                publish(BEGIN, "/compact");
                if (resume != null) publish(COMMAND, "auto_compact");
                for (int start = 0; start < answer.length();) {
                    int end = Math.min(start + 1024, answer.length());
                    if (end < answer.length() && Character.isHighSurrogate(answer.charAt(end - 1))) end--;
                    publish(NacStream.TEXT, answer.substring(start, end));
                    start = end;
                }
            } else history.add(new Turn("user", prompt));
            history.add(new Turn("assistant", answer.toString()));
            publish(USAGE, Integer.toString(contextBytes()));
        }
        publish(STATUS, success ? "ready" : "failed");
        Input next = resume;
        Snapshot facts = resumeFacts;
        int turn = activeTurn;
        release();
        if (success && next != null) {
            actor = next;
            activeTurn = turn;
            beginMessage(next);
            continuing = true;
            submit(next, facts);
            continuing = false;
            if (stream == null) {
                activeTurn = 0;
                actor = null;
            }
        }
    }

    private static JsonObject addMessage(JsonArray list, String role, String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", text);
        list.add(message);
        return message;
    }

    private void clearResume() {
        resume = null;
        resumeFacts = null;
    }

    private void release() {
        clearResume();
        scanning = null;
        survey = null;
        if (stream != null) stream.cancel();
        if (task != null) task.cancel(true);
        stream = null;
        task = null;
        activeTurn = 0;
        actor = null;
        compact = false;
        prompt = null;
        answer.setLength(0);
    }

    private void interruptTurn(String status) {
        if (stream != null) {
            if (!compact) {
                history.add(new Turn("user", prompt));
                if (!answer.isEmpty()) history.add(new Turn("assistant", answer.toString()));
                String usage = Integer.toString(contextBytes());
                publish(USAGE, usage);
            }
            publish(STATUS, status);
        } else if (activeTurn != 0) publish(STATUS, status);
        release();
    }

    private int contextBytes() {
        int bytes = 0;
        for (Turn turn : history) bytes += turn.text()
            .getBytes(StandardCharsets.UTF_8).length + 8;
        return bytes;
    }
}
