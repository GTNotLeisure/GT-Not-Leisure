package com.science.gtnl.common.nac;

import static com.science.gtnl.ScienceNotLeisure.network;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.PacketBuffer;

import com.cleanroommc.modularui.value.sync.SyncHandler;
import com.science.gtnl.common.nac.NacProviderConfig.Model;
import com.science.gtnl.common.nac.NacProviderConfig.Route;
import com.science.gtnl.common.nac.NacStream.Event;
import com.science.gtnl.common.nac.NacTerminalData.Address;
import com.science.gtnl.common.nac.NacTerminalData.Selection;
import com.science.gtnl.common.packet.NacChatRequestPacket;
import com.science.gtnl.config.ClientConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public class NacChatSync extends SyncHandler<NacChatSync> {

    public static final int CATALOG = 10, BEGIN = 11, RESET = 12, STATUS = 13, OBSERVATION = 14, USAGE = 15;
    public static final int COMMAND = 20, RELOAD_STATUS = 21, REPLAY_END = 22, TURN = 23, QUEUE_FULL = 24, CENSUS = 25;

    public record Choice(String label, int context, List<String> efforts) {}

    private static final int PREFERENCES = 26, SHARED_SELECTION = 27;
    private static final int MODEL_CHANGED = 4, EFFORT_CHANGED = 8, NEARBY_CHANGED = 16, THINKING_CHANGED = 32;

    private final IGregTechTileEntity tile;
    private Address terminal;
    private volatile Selection selection = Selection.DEFAULT;
    private volatile long nonce = UUID.randomUUID()
        .getLeastSignificantBits();
    private final AtomicBoolean queueFull = new AtomicBoolean();
    private NacSession session;
    private long cursor;
    private boolean viewing, preferencesDirty;
    private long admissionTick = Long.MIN_VALUE;
    private int admissions;
    private final AtomicBoolean displayOverflow = new AtomicBoolean();
    private volatile List<Choice> choices = List.of();
    private final ArrayBlockingQueue<Event> display = new ArrayBlockingQueue<>(128);
    private final Deque<Event> replay = new ArrayDeque<>();

    private enum TranscriptRequest {
        NONE,
        OPEN,
        CLOSE
    }

    private final AtomicReference<TranscriptRequest> transcriptRequest = new AtomicReference<>(TranscriptRequest.NONE);
    private long nextReplay;
    private boolean reloadPending;
    private volatile boolean reloadAllowed;
    private int advertisedRevision = -1;
    private volatile long remoteNonce;
    private int advertisedTurn;
    private volatile int remoteTurn;
    private boolean advertised;
    private boolean offered;
    private volatile boolean subscribed;

    public NacChatSync(IGregTechTileEntity tile) {
        this.tile = tile;
        allowC2S();
    }

    public Selection selection() {
        return selection;
    }

    public void selectModel(int index) {
        List<Choice> catalog = choices;
        if (index < 0 || index >= catalog.size()) return;
        Selection old = selection;
        List<String> from = old.model() < catalog.size() ? catalog.get(old.model())
            .efforts() : List.of();
        List<String> to = catalog.get(index)
            .efforts();
        String level = old.effort() >= 0 && old.effort() < from.size() ? from.get(old.effort()) : "";
        int next = to.isEmpty() ? -1 : Math.max(0, to.indexOf(level));
        updatePreferences(new Selection(index, next, old.nearby(), old.thinking()), MODEL_CHANGED);
    }

    public void selectEffort(int index) {
        Selection old = selection;
        List<Choice> catalog = choices;
        if (old.model() >= catalog.size() || index < 0
            || index >= catalog.get(old.model())
                .efforts()
                .size())
            return;
        updatePreferences(new Selection(old.model(), index, old.nearby(), old.thinking()), EFFORT_CHANGED);
    }

    public void selectModes(boolean nearby, boolean thinking) {
        Selection previous = selection;
        int changes = (previous.nearby() != nearby ? NEARBY_CHANGED : 0)
            | (previous.thinking() != thinking ? THINKING_CHANGED : 0);
        if (changes != 0)
            updatePreferences(new Selection(previous.model(), previous.effort(), nearby, thinking), changes);
    }

    private void updatePreferences(Selection next, int changes) {
        selection = next;
        syncToServer(PREFERENCES, buf -> {
            buf.writeLong(remoteNonce);
            buf.writeByte(next.model());
            buf.writeByte(next.effort());
            buf.writeByte(changes | (next.nearby() ? 1 : 0) | (next.thinking() ? 2 : 0));
        });
    }

    public List<Choice> choices() {
        return choices;
    }

    public Event pollDisplay() {
        if (displayOverflow.compareAndSet(true, false)) requestTranscript();
        return display.poll();
    }

    public void requestTranscript() {
        network.sendToServer(new NacChatRequestPacket(remoteNonce, -3, -1, false, ""));
    }

    public void closeTranscript() {
        if (isValid()) network.sendToServer(new NacChatRequestPacket(remoteNonce, -5, -1, false, ""));
        display.clear();
    }

    public boolean reloadAllowed() {
        return reloadAllowed;
    }

    public void requestReload() {
        if (reloadAllowed) network.sendToServer(new NacChatRequestPacket(remoteNonce, -2, -1, false, "/reload"));
    }

    public void send(String text) {
        if (text.isEmpty() || text.length() > 1024 || choices.isEmpty() && !(reloadAllowed && "/new".equals(text)))
            return;
        network.sendToServer(new NacChatRequestPacket(remoteNonce, 0, -1, false, text, remoteTurn));
    }

    public boolean isRunning() {
        return remoteTurn != 0;
    }

    public void requestStop() {
        if (isRunning()) network.sendToServer(new NacChatRequestPacket(remoteNonce, -4, -1, false, "", remoteTurn));
    }

    public void receive(long challenge, int index, String text, int turn) {
        if (!NacChatServer.onServerThread() || challenge != nonce || !isValid()) return;
        if (index == -1 && text.isEmpty()) {
            subscribed = true;
            return;
        }
        if (!acceptsInput()) return;
        if ((index == -3 || index == -5) && text.isEmpty()) {
            transcriptRequest.set(index == -3 ? TranscriptRequest.OPEN : TranscriptRequest.CLOSE);
            return;
        }
        if (index == -4 && text.isEmpty() && turn != 0) {
            NacSession shared = NacChatServer.session(terminal, false);
            if (shared != null) shared.stop(turn);
        } else if ((index >= 0 || index == -2 && "/reload".equals(text)) && !text.isEmpty() && admit()) {
            accept(index, text, turn);
        }
    }

    private boolean acceptsInput() {
        return subscribed && advertised && advertisedRevision == NacChatServer.revision() && available();
    }

    private boolean admit() {
        long tick = tile.getWorld()
            .getTotalWorldTime();
        if (tick != admissionTick) {
            admissionTick = tick;
            admissions = 0;
        }
        if (admissions == 8) {
            queueFull.set(true);
            return false;
        }
        admissions++;
        return true;
    }

    @Override
    public void readOnServer(int id, PacketBuffer buf) {
        if (id != PREFERENCES || buf.readableBytes() != 11
            || !NacChatServer.onServerThread()
            || buf.readLong() != nonce
            || !isValid()
            || !acceptsInput()) return;
        int model = buf.readByte(), effort = buf.readByte(), flags = buf.readUnsignedByte();
        if (model < 0 || model >= 32 || effort < -1 || effort >= 8 || flags < 4 || flags > 63) return;
        if (!admit()) {
            preferencesDirty = true;
            return;
        }
        savePreferences(new Selection(model, effort, (flags & 1) != 0, (flags & 2) != 0), flags);
    }

    private void savePreferences(Selection next, int flags) {
        List<Route> routes = NacChatServer.routes();
        NacTerminalData data = NacTerminalData.get(tile.getWorld());
        Selection current = data.selection(terminal, routes);
        boolean model = (flags & MODEL_CHANGED) != 0;
        boolean effort = (flags & EFFORT_CHANGED) != 0 && next.model() == current.model();
        boolean route = (model || effort) && validChoice(next.model(), next.effort());
        Selection merged = new Selection(
            route ? next.model() : current.model(),
            route ? next.effort() : current.effort(),
            (flags & NEARBY_CHANGED) != 0 ? next.nearby() : current.nearby(),
            (flags & THINKING_CHANGED) != 0 ? next.thinking() : current.thinking());
        preferencesDirty = true;
        if (!current.equals(merged) || route) {
            data.save(terminal, merged, routes, route);
            NacChatServer.preferencesChanged(terminal);
        }
    }

    void refreshPreferences(Address address) {
        if (address.equals(terminal)) preferencesDirty = true;
    }

    private Selection machineSelection(List<Route> routes) {
        return NacTerminalData.get(tile.getWorld())
            .selection(terminal, routes);
    }

    private static void writeSelection(PacketBuffer buf, Selection selected) {
        buf.writeByte(selected.model());
        buf.writeByte(selected.effort());
        buf.writeByte((selected.nearby() ? 1 : 0) | (selected.thinking() ? 2 : 0));
    }

    private void readSelection(PacketBuffer buf, List<Choice> catalog) {
        if (buf.readableBytes() != 3) return;
        int model = buf.readUnsignedByte(), effort = buf.readByte(), flags = buf.readUnsignedByte();
        if (model >= Math.max(1, catalog.size()) || flags > 3) return;
        int levels = catalog.isEmpty() ? 0
            : catalog.get(model)
                .efforts()
                .size();
        if (levels == 0 ? effort != -1 : effort < 0 || effort >= levels) return;
        selection = new Selection(model, effort, (flags & 1) != 0, (flags & 2) != 0);
    }

    @Override
    public void readOnClient(int id, PacketBuffer buf) throws IOException {
        if (!ClientConfig.enableNacChat || buf.readableBytes() > 12288) return;
        if (id == 16 && buf.readableBytes() == 8) {
            long challenge = buf.readLong();
            network.sendToServer(new NacChatRequestPacket(challenge, -1, -1, false, ""));
            return;
        }
        if (id == TURN) {
            if (buf.readableBytes() == 4) remoteTurn = buf.readInt();
        } else if (id == CATALOG) {
            remoteNonce = buf.readLong();
            reloadAllowed = buf.readBoolean();
            List<Choice> catalogue = new ArrayList<>();
            int count = buf.readUnsignedByte();
            if (count > 32) return;
            for (int i = 0; i < count; i++) {
                String label = buf.readStringFromBuffer(48);
                int context = buf.readInt();
                String levels = buf.readStringFromBuffer(64);
                catalogue.add(new Choice(label, context, levels.isEmpty() ? List.of() : List.of(levels.split(","))));
            }
            choices = List.copyOf(catalogue);
            readSelection(buf, catalogue);
        } else if (id == SHARED_SELECTION) {
            readSelection(buf, choices);
        } else {
            String text = buf.readStringFromBuffer(4096);
            if (id == RESET) display.clear();
            if (!display.offer(new Event(id, text))) displayOverflow.set(true);
        }
    }

    private boolean available() {
        EntityPlayer player = getSyncManager().getPlayer();
        return tile != null && !tile.isDead()
            && tile.getMetaTileEntity() instanceof NacChatTerminal
            && !player.isDead
            && player.worldObj == tile.getWorld()
            && player.openContainer == getSyncManager().getContainer()
            && NacChatServer.authorized(player)
            && tile.isUseableByPlayer(player);
    }

    @Override
    public void detectAndSendChanges(boolean init) {
        EntityPlayer player = getSyncManager().getPlayer();
        boolean connected = available();
        if (connected && !offered) {
            terminal = Address.of(tile, ((NacChatTerminal) tile.getMetaTileEntity()).gtnl$terminalId());
            NacChatServer.bind(player, this);
            syncToClient(16, buf -> buf.writeLong(nonce));
        } else if (!connected && offered) {
            NacChatServer.unbind(player, this);
            detach();
            subscribed = false;
            transcriptRequest.set(TranscriptRequest.NONE);
            nonce = UUID.randomUUID()
                .getLeastSignificantBits();
        }
        offered = connected;
        boolean active = connected && subscribed;
        boolean admin = active && player.canCommandSenderUseCommand(4, "gtnl");
        int revision = NacChatServer.revision();
        if (reloadPending && !NacChatServer.loading()) {
            reloadPending = false;
            if (active) sendEvent(RELOAD_STATUS, revision != advertisedRevision ? "reloaded" : "reload_failed");
        }
        if (active != advertised || active && (revision != advertisedRevision || admin != reloadAllowed)) {
            if (active && advertised && revision != advertisedRevision) {
                nonce = UUID.randomUUID()
                    .getLeastSignificantBits();
            }
            advertisedRevision = revision;
            advertised = active;
            reloadAllowed = admin;
            if (!active) {
                sendEvent(RESET, "");
                syncToClient(TURN, buf -> buf.writeInt(0));
                advertisedTurn = 0;
            }
            syncToClient(CATALOG, buf -> {
                buf.writeLong(nonce);
                buf.writeBoolean(admin);
                List<Route> routes = active ? NacChatServer.routes() : List.of();
                buf.writeByte(routes.size());
                for (Route route : routes) {
                    Model model = route.model();
                    buf.writeStringToBuffer(model.label);
                    buf.writeInt(model.context);
                    buf.writeStringToBuffer(String.join(",", model.efforts));
                }
                selection = active ? machineSelection(routes) : Selection.DEFAULT;
                writeSelection(buf, selection);
            });
            preferencesDirty = false;
        }
        if (!active) return;
        if (preferencesDirty) {
            preferencesDirty = false;
            selection = machineSelection(NacChatServer.routes());
            syncToClient(SHARED_SELECTION, buf -> writeSelection(buf, selection));
        }
        NacSession shared = NacChatServer.session(terminal, false);
        if (session != shared) {
            session = shared;
            replay.clear();
            cursor = 0;
            if (viewing) sendEvent(RESET, "");
        }
        updateTranscript();
        if (queueFull.getAndSet(false)) sendEvent(QUEUE_FULL, "");
        int turn = session == null ? 0 : session.activeTurn();
        if (advertisedTurn != turn) {
            advertisedTurn = turn;
            syncToClient(TURN, buf -> buf.writeInt(turn));
        }
    }

    private void updateTranscript() {
        TranscriptRequest requested = transcriptRequest.get();
        if (requested == TranscriptRequest.CLOSE
            && transcriptRequest.compareAndSet(requested, TranscriptRequest.NONE)) {
            viewing = false;
            replay.clear();
        } else if (requested == TranscriptRequest.OPEN && (!viewing || System.nanoTime() >= nextReplay)
            && transcriptRequest.compareAndSet(requested, TranscriptRequest.NONE)) {
                nextReplay = System.nanoTime() + 1_000_000_000L;
                viewing = true;
                restoreTranscript();
            }
        if (!viewing || session == null) return;
        int chars = 0;
        for (int i = 0; i < 12 && chars < 4096; i++) {
            Event event = replay.pollFirst();
            boolean fromReplay = event != null;
            if (!fromReplay) {
                if (cursor == session.sequence()) break;
                event = session.event(cursor);
                if (event == null) {
                    restoreTranscript();
                    break;
                }
                cursor++;
            }
            sendEvent(event.kind(), event.text());
            chars += event.text()
                .length();
            if (fromReplay && replay.isEmpty()) sendEvent(REPLAY_END, "");
        }
    }

    private void restoreTranscript() {
        sendEvent(RESET, "restore");
        replay.clear();
        if (session != null) {
            replay.addAll(session.snapshot());
            cursor = session.sequence();
        }
        if (replay.isEmpty()) sendEvent(REPLAY_END, "");
    }

    private static boolean validChoice(int model, int effort) {
        List<Route> routes = NacChatServer.routes();
        if (model < 0 || model >= routes.size()) return false;
        List<String> levels = routes.get(model)
            .model().efforts;
        return levels.isEmpty() ? effort == -1 : effort >= 0 && effort < levels.size();
    }

    private void accept(int action, String message, int turn) {
        EntityPlayer player = getSyncManager().getPlayer();
        if (action == -2) {
            if (!reloadAllowed || !"/reload".equals(message)) return;
            if (NacChatServer.reload(player)) {
                reloadPending = true;
                sendEvent(RELOAD_STATUS, "reloading");
            } else if (!reloadPending) sendEvent(RELOAD_STATUS, "reload_failed");
            return;
        }
        if ("/new".equals(message)) {
            NacChatServer.reset(terminal);
            return;
        }
        // Resolve the model and exploration mode on the server at admission.
        Selection shared = machineSelection(NacChatServer.routes());
        if (!validChoice(shared.model(), shared.effort())) return;
        NacSession target = NacChatServer.session(terminal, !"/compact".equals(message));
        if (target == null) {
            if (!"/compact".equals(message)) sendEvent(STATUS, "session_limit");
        } else if (!target.offer(
            new NacSession.Input(player, tile, shared.model(), shared.effort(), shared.nearby(), message, turn))) {
                queueFull.set(true);
            }
    }

    private void sendEvent(int kind, String text) {
        syncToClient(kind, buf -> buf.writeStringToBuffer(text));
    }

    private void detach() {
        session = null;
        viewing = false;
        preferencesDirty = false;
        replay.clear();
    }

    @Override
    public void dispose() {
        if (isValid() && !getSyncManager().isClient()) {
            advertised = false;
            detach();
            NacChatServer.unbind(getSyncManager().getPlayer(), this);
        }
        display.clear();
        displayOverflow.set(false);
        admissionTick = Long.MIN_VALUE;
        admissions = 0;
        transcriptRequest.set(TranscriptRequest.NONE);
        queueFull.set(false);
        advertisedTurn = remoteTurn = 0;
        offered = advertised = subscribed = reloadAllowed = reloadPending = false;
        advertisedRevision = -1;
        nonce = UUID.randomUUID()
            .getLeastSignificantBits();
        choices = List.of();
        selection = Selection.DEFAULT;
        cursor = nextReplay = 0;
        terminal = null;
        super.dispose();
    }
}
