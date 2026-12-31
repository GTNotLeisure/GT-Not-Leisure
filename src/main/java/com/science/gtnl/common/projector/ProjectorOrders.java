package com.science.gtnl.common.projector;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.collect.ImmutableSet;
import com.gtnllib.utils.HotbarMessages;
import com.mojang.authlib.GameProfile;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.packet.StationNoticePacket;
import com.science.gtnl.common.projector.ProjectorNetwork.Connection;
import com.science.gtnl.common.projector.ProjectorNetwork.Link;
import com.science.gtnl.common.projector.ProjectorNetwork.Permissions;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.StationControls.Action;
import com.science.gtnl.common.projector.StationOperator.Dock;
import com.science.gtnl.common.projector.StationSnapshot.Deployment;
import com.science.gtnl.common.projector.StationSnapshot.Preview;
import com.science.gtnl.common.wireless.WirelessCardInventory;
import com.science.gtnl.compat.serverutilities.StationChunks;
import com.science.gtnl.config.MachineConfig;
import com.science.gtnl.utils.ECraftingCPUCluster;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.CraftingAllow;
import appeng.api.config.CraftingMode;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.security.PlayerSource;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.crafting.CraftingLink;
import appeng.crafting.MECraftingInventory;
import appeng.crafting.v2.CraftingJobV2;
import appeng.crafting.v2.CraftingRequest;
import appeng.crafting.v2.CraftingRequest.UsedResolverEntry;
import appeng.crafting.v2.resolvers.CraftableItemResolver.CraftFromPatternTask;
import appeng.helpers.PatternHelper;
import appeng.me.cache.CraftingGridCache;
import appeng.util.Platform;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

// The pattern takes everything a build lacks as its input, so a whole structure needs one crafting CPU.
public class ProjectorOrders {

    public static final String NAME = "gtnl_projector_orders";
    public static final String MARKER_TAG = "gtnl_projector_order";
    public static final int MAX_PLANS = 5;
    public static final int RETRY_TICKS = 100, RETRIES = 12;
    public static final int WAIT_TICKS = 36_000, CANCEL_TICKS = 20, SETTLE_TICKS = 1200;
    public static final int PROGRESS_TICKS = 600;
    public static final int RETURNS_PER_TICK = 32, RETURN_RETRY_TICKS = 20, RETURN_RETRIES = 5, RETURN_SLOW_TICKS = 200;
    public static final int SHOWN_LINES = 16, MAX_NOTES = 64;

    public enum Phase {
        PLANNED,
        CALCULATING,
        WAITING,
        CRAFTING,
        RETURNING,
        DONE,
        BUILDING,
        CLOSED
    }

    private enum Result {
        SUCCESS,
        BUILT,
        INCOMPLETE,
        INTERRUPTED,
        PARTIAL,
        CANCELLED,
        FAILED,
        EXPIRED
    }

    private static Saved data;

    public static class Saved extends WorldSavedData {

        private static final int MAX_HISTORY = 256;
        private final Long2ObjectLinkedOpenHashMap<Order> orders = new Long2ObjectLinkedOpenHashMap<>();
        private final ArrayDeque<NBTTagCompound> history = new ArrayDeque<>();
        private final Map<UUID, ArrayDeque<String>> mail = new HashMap<>();
        private final Map<UUID, ArrayDeque<NBTTagCompound>> notices = new HashMap<>();
        private Order[] schedule;
        private final Long2ObjectOpenHashMap<List<Order>> byNetwork = new Long2ObjectOpenHashMap<>();
        private final Map<UUID, Long> firstActive = new HashMap<>();

        private Order[] schedule() {
            if (schedule == null) {
                schedule = orders.values()
                    .toArray(new Order[0]);
                Arrays.sort(
                    schedule,
                    Comparator.comparingInt((Order job) -> job.controls.priority())
                        .reversed());
                byNetwork.clear();
                firstActive.clear();
                for (Order order : schedule) if (order.active()) firstActive.putIfAbsent(order.owner, order.taskId);
            }
            return schedule;
        }

        private List<Order> ordersFor(long network) {
            Order[] sorted = schedule();
            if (byNetwork.isEmpty() && sorted.length > 0) {
                for (Order order : sorted) byNetwork.computeIfAbsent(order.key, ignored -> new ArrayList<>())
                    .add(order);
            }
            return byNetwork.getOrDefault(network, List.of());
        }

        private boolean full(UUID owner, long network) {
            int personal = 0, shared = 0;
            for (Order job : orders.values()) {
                if (!job.active() && job.returning.isEmpty()) continue;
                if (job.owner.equals(owner)) personal++;
                if (job.key == network) shared++;
            }
            return personal >= MachineConfig.projector.ordersPerPlayer
                || shared >= MachineConfig.projector.ordersPerNetwork;
        }

        public Saved(String name) {
            super(name);
        }

        // A completed order must not retain its plan and material list just to deliver chat on login.
        private void enqueue(UUID owner, String message) {
            ArrayDeque<String> messages = mail.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
            if (messages.size() == MAX_NOTES) messages.removeFirst();
            messages.addLast(message);
        }

        // Keep only what the AE notification needs, independent of the shared receipt history.
        private void notifyLater(UUID owner, NBTTagCompound row) {
            NBTTagCompound notice = new NBTTagCompound();
            notice.setInteger("Machine", row.getInteger("Machine"));
            notice.setLong("Task", row.getLong("Task"));
            notice.setString("Result", row.getString("Result"));
            ArrayDeque<NBTTagCompound> pending = notices.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
            if (pending.size() == MAX_NOTES) pending.removeFirst();
            pending.addLast(notice);
        }

        private void readMail(NBTTagCompound entry) {
            NBTTagList lines = entry.getTagList("Notes", Constants.NBT.TAG_STRING);
            UUID owner = UUID.fromString(entry.getString("Owner"));
            for (int i = 0; i < lines.tagCount(); i++) enqueue(owner, lines.getStringTagAt(i));
            NBTTagList pending = entry.getTagList("Notices", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < pending.tagCount(); i++) notifyLater(owner, pending.getCompoundTagAt(i));
        }

        @Override
        public void readFromNBT(NBTTagCompound tag) {
            mail.clear();
            notices.clear();
            NBTTagList inboxes = tag.getTagList("Mail", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < inboxes.tagCount(); i++) readMail(inboxes.getCompoundTagAt(i));
            history.clear();
            NBTTagList receipts = tag.getTagList("History", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < Math.min(MAX_HISTORY, receipts.tagCount()); i++)
                history.addLast(receipts.getCompoundTagAt(i));
            for (Iterator<NBTTagCompound> it = history.descendingIterator(); it.hasNext();) {
                NBTTagCompound row = it.next();
                if (!row.getBoolean("Unseen")) continue;
                notifyLater(UUID.fromString(row.getString("Owner")), row);
                row.removeTag("Unseen");
                markDirty();
            }
            orders.clear();
            schedule = null;
            NBTTagList list = tag.getTagList("Orders", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < list.tagCount(); i++) {
                try {
                    NBTTagCompound saved = list.getCompoundTagAt(i);
                    if (saved.hasKey("Notes")) {
                        readMail(saved);
                        markDirty();
                    }
                    if ("CLOSED".equals(saved.getString("Phase")) && !saved.hasKey("Receipt")
                        && saved.getTagList("Returning", Constants.NBT.TAG_COMPOUND)
                            .tagCount() == 0)
                        continue;
                    long id = saved.getLong("Task");
                    if (id == 0 || orders.containsKey(id)) {
                        do {
                            id = UUID.randomUUID()
                                .getMostSignificantBits() & Long.MAX_VALUE;
                        } while (id == 0 || orders.containsKey(id));
                        saved.setLong("Task", id);
                        if (saved.hasKey("Receipt")) saved.getCompoundTag("Receipt")
                            .setLong("Task", id);
                    }
                    Order order = new Order(saved);
                    orders.put(order.taskId, order);
                } catch (RuntimeException e) {
                    ScienceNotLeisure.LOG.warn("Skipped an unreadable projector order", e);
                }
            }
        }

        @Override
        public void writeToNBT(NBTTagCompound tag) {
            NBTTagList list = new NBTTagList();
            for (Order order : orders.values()) list.appendTag(order.write());
            tag.setTag("Orders", list);
            NBTTagList receipts = new NBTTagList();
            for (NBTTagCompound receipt : history) receipts.appendTag(receipt);
            tag.setTag("History", receipts);
            NBTTagList inboxes = new NBTTagList();
            mail.forEach((owner, messages) -> {
                NBTTagCompound inbox = new NBTTagCompound();
                inbox.setString("Owner", owner.toString());
                NBTTagList lines = new NBTTagList();
                for (String message : messages) lines.appendTag(new NBTTagString(message));
                inbox.setTag("Notes", lines);
                inboxes.appendTag(inbox);
            });
            notices.forEach((owner, pending) -> {
                NBTTagCompound inbox = new NBTTagCompound();
                inbox.setString("Owner", owner.toString());
                NBTTagList entries = new NBTTagList();
                for (NBTTagCompound notice : pending) entries.appendTag(notice);
                inbox.setTag("Notices", entries);
                inboxes.appendTag(inbox);
            });
            tag.setTag("Mail", inboxes);
        }

        private void remember(NBTTagCompound receipt) {
            if (history.size() == MAX_HISTORY) history.removeLast();
            history.addFirst(receipt);
            markDirty();
        }
    }

    public static class Order implements ICraftingProvider, ICraftingRequester, ProjectorSupply.Reserve {

        private static final WeakReference<IGrid> NOWHERE = new WeakReference<>(null);
        private static final WeakReference<ICraftingCPU> NO_CPU = new WeakReference<>(null);

        private final UUID owner;
        private final String ownerName;
        private final long started;
        private Preview preview;
        private NBTTagCompound receipt;
        private int[] bounds;
        private int playerId;
        private final long key;
        private final long endpoint;
        private final int location;
        private final long taskId;
        private final StationControls controls = new StationControls();
        private final ProjectorPlan plan;
        private final List<ItemStack> targets = new ArrayList<>();
        // Delegated orders cannot draw from the player inventory.
        private final List<ItemStack> carried = new ArrayList<>();
        private final List<ItemStack> missingInputs = new ArrayList<>();
        private int nextTarget;

        private record ReturnKey(int kind, NBTTagCompound tag) {}

        private Map<ReturnKey, ItemStack> recovered;
        private final ArrayDeque<ItemStack> returning = new ArrayDeque<>();
        private Int2IntOpenHashMap heldCounts;
        private final IntOpenHashSet handed = new IntOpenHashSet();
        private Phase phase = Phase.PLANNED;
        private boolean build, partial, overflowed, survey;
        private long deadline, nextTry, nextReturn, nextCpuCheck, rejoined, cancelled, settling;
        private int plans, tries, stuck;
        private ItemStack encoded;
        private PatternHelper pattern;
        private NBTTagCompound linkTag;
        private WeakReference<IGrid> joined;
        private WeakReference<IGrid> published = NOWHERE;
        private Future<ICraftingJob> calculation;
        private ICraftingJob job;
        private ICraftingLink link;
        private WeakReference<ICraftingCPU> cpu = NO_CPU;
        private boolean away, networkFailed, queued, cancelledOnLoad, reclaiming;
        private int submissions, reclaimed;
        private final StationTimings timings = new StationTimings();
        private ItemStack feeding;
        private Dock dock;
        private StationChunks stationChunks;
        private ItemStack shortage;
        private long rescanAt;
        private long retryBuild;
        private long waitLeft = WAIT_TICKS, waitUntil;
        private String paused;
        private String returnReason;

        private Order(EntityPlayerMP player, long key, long endpoint, int location, long taskId, ProjectorPlan plan,
            boolean build) {
            owner = player.getUniqueID();
            ownerName = player.getCommandSenderName();
            started = worldTime();
            controls.stage("PLANNED", started);
            playerId = AEApi.instance()
                .registries()
                .players()
                .getID(player);
            this.key = key;
            this.endpoint = endpoint;
            this.location = location;
            this.taskId = taskId;
            this.plan = plan;
            this.build = build;
        }

        private Order(NBTTagCompound tag) {
            owner = UUID.fromString(tag.getString("Owner"));
            ownerName = tag.getString("Name");
            started = tag.hasKey("Started") ? tag.getLong("Started") : -1;
            playerId = tag.hasKey("PlayerId") ? tag.getInteger("PlayerId") : -1;
            key = tag.getLong("Network");
            endpoint = tag.hasKey("Endpoint") ? tag.getLong("Endpoint") : key;
            location = tag.getInteger("Location");
            taskId = tag.getLong("Task");
            controls.read(tag);
            timings.read(tag);
            submissions = tag.getInteger("Submissions");
            reclaimed = tag.getInteger("Reclaimed");
            plan = new ProjectorPlan();
            plan.readFromNBT(tag.getCompoundTag("Plan"));
            if (tag.hasKey("Bounds")) bounds = tag.getIntArray("Bounds");
            build = tag.getBoolean("Build");
            survey = tag.getBoolean("Survey");
            partial = tag.getBoolean("Partial");
            overflowed = tag.getBoolean("Overflowed");
            plans = tag.getInteger("Plans");
            readStacks(tag, "Targets", targets);
            readStacks(tag, "Carried", carried);
            List<ItemStack> held = new ArrayList<>();
            readStacks(tag, "Returning", held);
            returning.addAll(held);
            for (int kind : tag.getIntArray("Handed")) handed.add(kind);
            phase = Phase.valueOf(tag.getString("Phase"));
            if (tag.hasKey("Dock")) {
                dock = Dock.read(tag.getCompoundTag("Dock"));
                reclaiming = tag.getBoolean("Reclaim");
                if (tag.hasKey("StationWait")) paused = tag.getString("StationWait");
                if (tag.hasKey("StationWaitLeft")) waitLeft = tag.getLong("StationWaitLeft");
                waitUntil = tag.getLong("StationWaitUntil");
                // Legacy deadlines included construction. Only a recorded interruption was actually waiting.
                if (phase == Phase.DONE && tag.hasKey("BuildUntil")
                    && tag.hasKey("Since")
                    && paused != null
                    && !controls.suspended()) waitUntil = tag.getLong("Since") + WAIT_TICKS;
                // Both modes must survey the saved site again before touching the world.
                if (phase == Phase.BUILDING) phase(Phase.DONE);
            }
            cancelledOnLoad = tag.getBoolean("Cancelled");
            if (phase == Phase.CRAFTING && !cancelledOnLoad) resume(tag);
            if (phase == Phase.DONE && dock == null) deadline = tag.getLong("BuildUntil");
            updateStage();
            if (tag.hasKey("Receipt")) receipt = tag.getCompoundTag("Receipt");
            if (dock != null && active() && tag.hasKey("StationChunks"))
                stationChunks = StationChunks.read(tag, plan.dimension);
        }

        private void phase(Phase next) {
            phase = next;
            updateStage();
        }

        private void updateStage() {
            String stage = phase.name();
            if (!active()) stage = "RETURNING";
            else if (controls.suspended()) stage = "PAUSED";
            else if (paused != null) stage = paused;
            else if (reclaiming) stage = "RECLAIMING";
            controls.stage(stage, worldTime());
        }

        private void resume(NBTTagCompound tag) {
            encoded = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("Pattern"));
            linkTag = tag.getCompoundTag("Link");
            try {
                pattern = new PatternHelper(encoded, DimensionManager.getWorld(0));
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("The projector order of {} has to be planned again", owner, e);
                replan(worldTime(), 0);
            }
        }

        private NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("Owner", owner.toString());
            tag.setString("Name", ownerName);
            tag.setLong("Started", started);
            tag.setInteger("PlayerId", playerId);
            tag.setLong("Network", key);
            if (endpoint != key) tag.setLong("Endpoint", endpoint);
            tag.setInteger("Location", location);
            tag.setLong("Task", taskId);
            describeLog(tag);
            timings.write(tag);
            tag.setTag("Plan", plan.writeToNBT());
            if (bounds != null) tag.setIntArray("Bounds", bounds);
            tag.setBoolean("Build", build);
            if (dock != null) tag.setTag("Dock", dock.write());
            if (reclaiming) tag.setBoolean("Reclaim", true);
            if (paused != null) tag.setString("StationWait", paused);
            if (stationChunks != null) tag.setTag("StationChunks", stationChunks.write());
            if (phase == Phase.DONE && dock == null) tag.setLong("BuildUntil", deadline);
            if (waitUntil != 0) tag.setLong("StationWaitUntil", waitUntil);
            else if (waitLeft != WAIT_TICKS) tag.setLong("StationWaitLeft", waitLeft);
            if (receipt != null) tag.setTag("Receipt", receipt);
            if (survey) tag.setBoolean("Survey", true);
            tag.setBoolean("Partial", partial);
            tag.setBoolean("Overflowed", overflowed);
            tag.setInteger("Plans", plans);
            tag.setTag("Targets", writeStacks(targets));
            if (!carried.isEmpty()) tag.setTag("Carried", writeStacks(carried));
            tag.setTag("Returning", writeStacks(returning));
            tag.setIntArray("Handed", handed.toIntArray());
            boolean calculated = phase == Phase.CALCULATING || phase == Phase.WAITING;
            tag.setString("Phase", (calculated ? Phase.PLANNED : phase).name());
            // During the CPU removal grace period a save must not turn a cancellation into a fresh request.
            if (cancelledOnLoad || calculation != null && calculation.isCancelled()
                || phase == Phase.CRAFTING && link != null && link.isCanceled()) {
                tag.setBoolean("Cancelled", true);
            } else if (phase == Phase.CRAFTING) {
                tag.setTag("Pattern", encoded.writeToNBT(new NBTTagCompound()));
                tag.setTag("Link", linkTag);
            }
            return tag;
        }

        private void describeLog(NBTTagCompound row) {
            controls.describe(row);
            timings.describe(row);
            row.setInteger("Submissions", submissions);
            if (!reclaiming) return;
            int count = reclaimed;
            if (phase == Phase.BUILDING && ProjectorSession.of(owner) instanceof ProjectorDismantler job
                && job.projector == feeding) count += job.outcomes[ProjectorDismantler.REMOVED];
            row.setInteger("Reclaimed", count);
        }

        private NBTTagCompound summary() {
            NBTTagCompound row = new NBTTagCompound();
            row.setLong("Task", taskId);
            describeLog(row);
            row.setLong("Started", started);
            row.setString("Owner", owner.toString());
            row.setString("Name", ownerName);
            row.setInteger("Machine", plan.machine);
            row.setBoolean("Build", build);
            if (dock != null) {
                row.setBoolean("Delegated", true);
                row.setLong("DockId", dock.id());
            }
            if (stationChunks != null) row.setBoolean("SU", true);
            row.setInteger("Dimension", plan.dimension);
            row.setInteger("X", plan.x);
            row.setInteger("Y", plan.y);
            row.setInteger("Z", plan.z);
            row.setInteger("Copies", plan.copies());
            if (bounds != null) row.setIntArray("Bounds", bounds);
            return row;
        }

        private String loadState() {
            if (controls.suspended()) return "Waiting";
            if (paused != null || returnReason != null) return "Blocked";
            return phase == Phase.WAITING || phase == Phase.DONE ? "Waiting" : "Running";
        }

        private void describe(StationSnapshot snapshot) {
            NBTTagCompound row = summary();
            row.setString("Phase", active() ? phase.name() : Phase.RETURNING.name());
            row.setBoolean("Cancellable", active() && !reclaiming && taskId != 0);
            if (canDelegate()) row.setBoolean("CanDelegate", true);
            if (active() && dock != null && phase != Phase.BUILDING) row.setBoolean("CanMove", true);
            if (!active() || phase == Phase.RETURNING && !holding()) row
                .setString("Reason", ProjectorServer.LANG + (returnReason == null ? "order_returning" : returnReason));
            if (reclaiming && active()) {
                row.setString("Phase", "RECLAIMING");
                if (paused != null) row.setString("Reason", ProjectorServer.LANG + paused);
                if (ProjectorSession.of(owner) instanceof ProjectorDismantler job && job.projector == feeding)
                    row.setInteger("Progress", (int) (100L * job.next / job.cells.length));
            } else if (phase == Phase.BUILDING) {
                if (ProjectorSession.of(owner) instanceof ProjectorBuilder builder && builder.projector == feeding) {
                    int total = builder.cells.length + builder.clears.length + builder.turns.length;
                    int done = builder.settled + builder.clearsDone + builder.turnsDone;
                    if (total > 0) row.setInteger("Progress", (int) (100L * done / total));
                } else {
                    row.setString("Phase", "PREPARING");
                    row.setString("Reason", ProjectorServer.LANG + "preparing");
                }
            }
            if (phase == Phase.WAITING && queued) row
                .setString("Reason", ProjectorServer.LANG + (controls.filtered() ? "cpu_filter" : "order_waiting_cpu"));
            if (!reclaiming && phase == Phase.DONE && dock != null) {
                row.setString("Phase", "DELEGATED");
                if (ProjectorServer.busy(owner)) row.setString("Reason", ProjectorServer.LANG + "busy");
            } else if (!reclaiming && phase == Phase.DONE && build) {
                EntityPlayerMP player = ProjectorServer.playerOf(owner);
                if (player == null || !player.isEntityAlive()) {
                    row.setString("Phase", "WAIT_PLAYER");
                    row.setString("Reason", ProjectorServer.LANG + "order_wait_player");
                } else if (player.dimension != plan.dimension) {
                    row.setString("Phase", "WAIT_DIMENSION");
                    row.setString("Reason", ProjectorServer.LANG + "order_away");
                } else if (ProjectorServer.busy(owner)) row.setString("Reason", ProjectorServer.LANG + "busy");
            }
            if (phase == Phase.PLANNED || phase == Phase.CALCULATING || phase == Phase.WAITING)
                row.setBoolean("CanChooseCpu", true);
            if (active() && paused != null && !reclaiming) {
                row.setString("Phase", "PAUSED");
                row.setString("Reason", ProjectorServer.LANG + paused);
            }
            if (active() && controls.suspended()) {
                row.setString("Phase", "PAUSED");
                row.setString("Reason", ProjectorServer.LANG + "station_paused");
            }
            // The order owns its plan. Share both its encoding and byte count across viewers and polls.
            if (preview == null) preview = Preview.of(plan);
            ICraftingCPU working = phase == Phase.CRAFTING ? cpu.get() : null;
            if (working != null) {
                IAEStack<?> output = working.getFinalMultiOutput();
                if (output == null || !output.isSameType((Object) pattern.getOutputs()[0])) working = null;
            }
            snapshot.addOrder(row, working, preview, targets, this);
        }

        private boolean active() {
            return phase != Phase.CLOSED;
        }

        private boolean ordering() {
            return active() && phase != Phase.DONE && phase != Phase.BUILDING;
        }

        private boolean needsTick(long now) {
            if (!active()) return now >= nextReturn || returning.isEmpty();
            if (cancelledOnLoad || controls.expired(now)) return true;
            if (controls.suspended() && phase != Phase.CRAFTING && phase != Phase.RETURNING) return false;
            if (phase == Phase.DONE && dock != null) {
                if (waitExpired(now)) return true;
                // Queued jobs do not poll the grid or spend their interruption allowance.
                if (ProjectorServer.busy(owner)) {
                    freezeWait(now);
                    return false;
                }
                if (paused != null && now < retryBuild) return false;
            } else if (paused != null && now < retryBuild && now <= deadline) return false;
            if (phase == Phase.WAITING && now < nextTry) return false;
            // Preparation and construction already have a budget slot and report their own completion.
            return phase != Phase.BUILDING || feeding == null || ProjectorServer.workingTool(owner) != feeding;
        }

        private boolean settled() {
            return !active() && receipt == null && returning.isEmpty();
        }

        private boolean sameController(ProjectorPlan other) {
            return plan.dimension == other.dimension && plan.x == other.x && plan.y == other.y && plan.z == other.z;
        }

        private boolean matches(ProjectorPlan other) {
            return sameController(other) && plan.facing == other.facing
                && plan.settings()
                    .equals(other.settings())
                && Arrays.equals(plan.stackCount, other.stackCount)
                && Arrays.equals(plan.stackGap, other.stackGap);
        }

        private void tell(String reason, Object... args) {
            tell(new ChatComponentTranslation(ProjectorServer.LANG + reason, args));
        }

        private void tell(IChatComponent line) {
            EntityPlayerMP player = ProjectorServer.playerOf(owner);
            if (player != null) player.addChatMessage(line);
            else {
                data.enqueue(owner, IChatComponent.Serializer.func_150696_a(line));
                save();
            }
        }

        private void tick(long now, long workUntil) {
            if (!active() && returning.isEmpty()) {
                archive();
                return;
            }
            if (cancelledOnLoad) {
                cancelledByNetwork();
                return;
            }
            if (active() && controls.expired(now)) {
                tell("pause_expired");
                close(Result.EXPIRED, "pause_expired");
                return;
            }
            if (phase == Phase.DONE && dock != null && waitExpired(now)) {
                settleBuild(Result.EXPIRED, "station_expired");
                return;
            }
            if (phase == Phase.BUILDING) {
                if (dock != null) pause("station_wait");
                else close(Result.INTERRUPTED, "order_interrupted_build");
                return;
            }
            if (planningCancelled()) return;
            EntityPlayerMP player = ProjectorServer.playerOf(owner);
            if (playerId < 0 && player != null) {
                playerId = AEApi.instance()
                    .registries()
                    .players()
                    .getID(player);
                save();
            }
            IGridNode node = getActionableNode();
            IGrid grid = node == null ? null : node.getGrid();
            Permissions security = security(node, grid);
            // Do not attach a saved crafting link to an access point's new grid.
            if (security == null) grid = null;
            if (active() && (joined == null || grid != joined.get())) {
                if (phase == Phase.CRAFTING && link != null && link.isCanceled() && cancelled != 0) {
                    cancelledByNetwork();
                    return;
                }
                join(grid, now);
            }
            if (active()) {
                if (security == null || player == null && playerId < 0) {
                    if (dock != null && phase == Phase.DONE) waitFor("station_wait", now);
                    else if (now > deadline) reject("order_lost");
                    else if (dock != null && needsStation()) waitFor("station_wait", now);
                    return;
                }
                if (!permitted(security, dock == null ? player : null)) reject(ProjectorNetwork.NO_PERMISSION);
                else if (dock != null && needsStation() && phase != Phase.DONE) {
                    if (stationWorld(grid, now) == null) {
                        if (now > deadline) reject("order_lost");
                        return;
                    }
                    resumeStation();
                }
            }
            if (!holding() && !returning.isEmpty() && now >= nextReturn) {
                returnReason = security == null || networkFailed ? ProjectorNetwork.UNAVAILABLE
                    : security.allows(player, playerId, SecurityPermissions.INJECT) ? null : "order_return_permission";
                giveBack(returnReason == null ? grid : null, player, now, workUntil);
            }
            switch (phase) {
                case PLANNED -> calculate(grid, node, player, now, workUntil);
                case CALCULATING -> collect(player, now);
                case WAITING -> submit(grid, player, now);
                case CRAFTING -> watch(grid, node, player, now);
                case RETURNING -> handedOver(now);
                case DONE -> complete(player, grid, now);
                case CLOSED -> archive();
                case BUILDING -> {}
            }
        }

        private Permissions security(IGridNode node, IGrid grid) {
            if (grid == null || !node.isActive()) return null;
            Permissions access = ProjectorNetwork.permissions(grid);
            // An access point can be rewired while a job is running. Never feed another network.
            return access != null && access.network(grid, endpoint) == key ? access : null;
        }

        private boolean permitted(Permissions security, EntityPlayerMP player) {
            return security.allows(player, playerId, SecurityPermissions.CRAFT)
                && security.allows(player, playerId, SecurityPermissions.EXTRACT)
                && security.allows(player, playerId, SecurityPermissions.INJECT);
        }

        private void join(IGrid grid, long now) {
            joined = grid == null ? NOWHERE : new WeakReference<>(grid);
            if (phase != Phase.DONE || dock == null && deadline == 0) deadline = now + WAIT_TICKS;
            link = null;
            cpu = NO_CPU;
            cancelled = 0;
            dropJob();
            if (phase == Phase.CALCULATING || phase == Phase.WAITING) phase(Phase.PLANNED);
            if (phase != Phase.CRAFTING || grid == null) return;
            rejoined = now;
            nextCpuCheck = now;
            CraftingLink again = new CraftingLink(linkTag, this);
            grid.<CraftingGridCache>getCache(ICraftingGrid.class)
                .addLink(again);
            link = again;
        }

        // Anything put into the network goes to a CPU that waits for it first, so a build gets its materials from here.
        private boolean holding() {
            return active() && build;
        }

        @Override
        public boolean uses(Link link) {
            return link.key() == endpoint && link.network() == key;
        }

        @Override
        public int held(int kind) {
            if (returning.isEmpty()) return 0;
            if (heldCounts == null) {
                heldCounts = new Int2IntOpenHashMap();
                for (ItemStack stack : returning) heldCounts.addTo(Choice.idOf(stack), stack.stackSize);
            }
            return heldCounts.get(kind);
        }

        @Override
        public int takeHeld(int kind, int wanted) {
            if (held(kind) == 0) return 0;
            int taken = 0;
            Iterator<ItemStack> stacks = returning.iterator();
            while (taken < wanted && stacks.hasNext()) {
                ItemStack stack = stacks.next();
                if (Choice.idOf(stack) != kind) continue;
                int part = Math.min(stack.stackSize, wanted - taken);
                taken += part;
                stack.stackSize -= part;
                if (stack.stackSize <= 0) stacks.remove();
            }
            if (taken > 0) {
                heldCounts.addTo(kind, -taken);
                save();
            }
            return taken;
        }

        private void dropJob() {
            nextTarget = 0;
            missingInputs.clear();
            if (calculation != null) calculation.cancel(true);
            calculation = null;
            job = null;
        }

        private BaseActionSource source(EntityPlayerMP player) {
            return player == null ? new MachineSource(this) : new PlayerSource(player, this);
        }

        private void replan(long now, int delay) {
            timings.finish(false, now);
            dropJob();
            link = null;
            linkTag = null;
            pattern = null;
            encoded = null;
            cpu = NO_CPU;
            cancelled = 0;
            queued = false;
            tries = 0;
            nextTry = now + delay;
            deadline = now + WAIT_TICKS;
            phase(Phase.PLANNED);
            save();
        }

        // Incorporate the personal share once, after any already submitted batch hands over its inputs.
        private void includeCarried() {
            Int2ObjectOpenHashMap<ItemStack> byKind = new Int2ObjectOpenHashMap<>(targets.size());
            for (ItemStack target : targets) byKind.put(Choice.idOf(target), target);
            for (ItemStack stack : carried) {
                int kind = Choice.idOf(stack);
                ItemStack target = byKind.get(kind);
                if (target == null) targets.add(stack);
                else target.stackSize += stack.stackSize;
                handed.remove(kind);
            }
            carried.clear();
            save();
        }

        private void calculate(IGrid grid, IGridNode node, EntityPlayerMP player, long now, long workUntil) {
            if (now < nextTry) return;
            BaseActionSource source = source(player);
            if (pattern == null) {
                if (dock != null && !carried.isEmpty()) includeCarried();
                if (!checkTargets(grid, source, workUntil)) return;
                if (missingInputs.isEmpty() || plans >= MAX_PLANS) {
                    partial |= !missingInputs.isEmpty();
                    finish(now);
                    return;
                }
                plans++;
                encode(missingInputs);
                missingInputs.clear();
                published = NOWHERE;
            }
            if (!publish(grid, node, now)) {
                if (++tries >= RETRIES) reject("craft_error_calc");
                return;
            }
            CraftingGridCache crafting = grid.getCache(ICraftingGrid.class);
            // Neither the network's fast mode nor a player's quantum mode says which inputs cannot be made.
            calculation = crafting.beginCraftingJob(
                node.getWorld(),
                grid,
                new MachineSource(this),
                pattern.getOutputs()[0],
                CraftingMode.STANDARD,
                false,
                null);
            phase(Phase.CALCULATING);
        }

        // AE lists every pattern of the network again for this, so it is asked only when this one is not listed.
        private boolean publish(IGrid grid, IGridNode node, long now) {
            if (published.get() == grid) return true;
            if (now < nextTry) return false;
            nextTry = now + RETRY_TICKS;
            grid.postEvent(new MENetworkCraftingPatternChange(this, node));
            return published.get() == grid;
        }

        // What was just handed over but cannot be taken out again must not be crafted once more.
        private boolean checkTargets(IGrid grid, BaseActionSource source, long deadline) {
            while (nextTarget < targets.size()) {
                ItemStack target = targets.get(nextTarget++);
                int kind = Choice.idOf(target);
                int remaining = target.stackSize - held(kind);
                if (remaining > 0 && ProjectorNetwork.stored(grid, source, target) < remaining) {
                    if (handed.contains(kind)) {
                        targets.remove(--nextTarget);
                        partial = true;
                    } else missingInputs
                        .add(remaining == target.stackSize ? target : ProjectorBlocks.single(target, remaining));
                }
                if (nextTarget < targets.size() && System.nanoTime() >= deadline) return false;
            }
            nextTarget = 0;
            handed.clear();
            return true;
        }

        // AE covers a pattern input from storage before it crafts any, so every input is the whole amount needed.
        private void encode(List<ItemStack> inputs) {
            ItemStack machine = ProjectorMachines.stackOf(plan.machine);
            NBTTagCompound markerTag = new NBTTagCompound();
            markerTag.setString(
                MARKER_TAG,
                UUID.randomUUID()
                    .toString());
            ItemStack marker = machine.copy();
            marker.setTagCompound(markerTag);
            marker.setStackDisplayName(EnumChatFormatting.RESET + machine.getDisplayName());
            NBTTagCompound tag = new NBTTagCompound();
            tag.setBoolean("crafting", false);
            tag.setBoolean("substitute", false);
            tag.setBoolean("beSubstitute", false);
            tag.setTag("in", writeStacks(inputs));
            tag.setTag("out", writeStacks(List.of(marker)));
            encoded = AEApi.instance()
                .definitions()
                .items()
                .encodedPattern()
                .maybeStack(1)
                .get();
            encoded.setTagCompound(tag);
            pattern = new PatternHelper(encoded, DimensionManager.getWorld(0));
        }

        // AE2 V2 returns itself from get() even after cancellation, including resolver errors.
        private boolean planningCancelled() {
            if (calculation == null || !calculation.isCancelled()) return false;
            String error = calculation instanceof ICraftingJob plan ? plan.getErrorMessage() : null;
            calculation = null;
            if (error == null || error.trim()
                .isEmpty()) cancelledByNetwork();
            else reject("craft_failed_reason", error);
            return true;
        }

        private void collect(EntityPlayerMP player, long now) {
            if (!calculation.isDone()) return;
            ICraftingJob result;
            try {
                result = calculation.get();
            } catch (CancellationException e) {
                cancelledByNetwork();
                return;
            } catch (InterruptedException | ExecutionException e) {
                ScienceNotLeisure.LOG.warn("AE could not plan the projector order of {}", owner, e);
                reject("craft_error_calc");
                return;
            }
            calculation = null;
            String error = result == null ? null : result.getErrorMessage();
            if (result == null) reject("craft_error_calc");
            else if (error != null && !error.trim()
                .isEmpty()) reject("craft_failed_reason", error);
            else if (result.isSimulation()) lacking(result, source(player), now);
            else {
                job = result;
                tries = 0;
                nextTry = now;
                deadline = now + WAIT_TICKS;
                phase(Phase.WAITING);
            }
        }

        private void lacking(ICraftingJob result, BaseActionSource source, long now) {
            // What a broken CPU held, and what machines still make for it, takes a while to reach the network.
            if (now < settling) {
                plans--;
                replan(now, RETRY_TICKS);
                return;
            }
            List<IAEStack<?>> missing = missing(result, source);
            if (!missing.isEmpty()) tell("craft_missing_header");
            for (int i = 0; i < missing.size() && i < SHOWN_LINES; i++) tell(
                "short_item",
                missing.get(i)
                    .getChatComponent(),
                missing.get(i)
                    .getStackSize());
            if (missing.size() > SHOWN_LINES) tell("craft_missing_more", missing.size() - SHOWN_LINES);
            IntOpenHashSet unmakeable = unmakeable(result);
            if (unmakeable.isEmpty() || unmakeable.size() >= pattern.getCondensedInputs().length
                || plans >= MAX_PLANS) {
                fail("order_nothing_made", now);
                return;
            }
            targets.removeIf(target -> unmakeable.contains(Choice.idOf(target)));
            partial = true;
            tell("order_dropped", unmakeable.size());
            replan(now, 0);
        }

        private static List<IAEStack<?>> missing(ICraftingJob result, BaseActionSource source) {
            IItemList<IAEStack<?>> all = AEApi.instance()
                .storage()
                .createAEStackList();
            result.populatePlan(all);
            MECraftingInventory before = result.getStorageAtBeginning();
            List<IAEStack<?>> missing = new ArrayList<>();
            for (IAEStack<?> stack : all) {
                if (stack.getStackSize() <= 0 || stack.getCountRequestable() > 0) continue;
                IAEStack<?> held = before == null ? null
                    : before.extractItems(stack.copy(), Actionable.SIMULATE, source);
                long lacking = stack.getStackSize() - (held == null ? 0 : held.getStackSize());
                if (lacking > 0) missing.add(
                    stack.copy()
                        .setStackSize(lacking));
            }
            return missing;
        }

        private static IntOpenHashSet unmakeable(ICraftingJob result) {
            IntOpenHashSet kinds = new IntOpenHashSet();
            if (!(result instanceof CraftingJobV2<?>tree)) return kinds;
            for (UsedResolverEntry used : tree.originalRequest.usedResolvers) {
                if (!(used.task instanceof CraftFromPatternTask task)) continue;
                for (CraftingRequest input : task.getChildRequests()) {
                    if (input.wasSimulated && input.stack instanceof IAEItemStack item)
                        kinds.add(Choice.idOf(item.getItem(), item.getItemDamage()));
                }
            }
            return kinds;
        }

        private void submit(IGrid grid, EntityPlayerMP player, long now) {
            if (now < nextTry) return;
            if (job instanceof Future<?>future && future.isCancelled()) {
                cancelledByNetwork();
                return;
            }
            nextTry = now + RETRY_TICKS;
            long items = 0;
            for (IAEItemStack input : pattern.getCondensedInputs()) items += input.getStackSize();
            // A CPU never hands over a pattern while the network stores less power than all of its inputs cost.
            IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
            double needed = PowerMultiplier.CONFIG.multiply(items);
            if (energy.getMaxStoredPower() < needed
                && energy.extractAEPower(items, Actionable.SIMULATE, PowerMultiplier.CONFIG) < items) {
                fail("order_power", now, (long) Math.ceil(needed), (long) energy.getMaxStoredPower());
                return;
            }
            ICraftingGrid crafting = grid.getCache(ICraftingGrid.class);
            CraftingAllow refused = player == null ? CraftingAllow.ONLY_PLAYER : CraftingAllow.ONLY_NONPLAYER;
            boolean large = false;
            long bytes = job.getByteTotal();
            ICraftingCPU selected = null;
            var processors = crafting.getCpus();
            for (ICraftingCPU cpu : processors) {
                if (cpu.getAvailableStorage() < bytes || cpu.getCraftingAllowMode() == refused
                    || !controls.accepts(cpu)) continue;
                large = true;
                if (!cpu.isBusy()) {
                    selected = cpu;
                    break;
                }
            }
            if (selected != null) {
                link = crafting.submitJob(job, this, controls.filtered() ? selected : null, false, source(player));
                if (link == null) {
                    if (plans >= MAX_PLANS) reject("craft_error_calc");
                    else replan(now, RETRY_TICKS);
                    return;
                }
                job = null;
                linkTag = new NBTTagCompound();
                link.writeToNBT(linkTag);
                cpu = new WeakReference<>(controls.filtered() ? selected : cpuOf(processors));
                IAEItemStack[] inputs = pattern.getCondensedInputs();
                int kinds = inputs.length;
                timings.begin(inputs, ++submissions, now);
                controls.event("SUBMIT " + kinds);
                phase(Phase.CRAFTING);
                save();
                tell("craft_submitted", kinds);
                return;
            }
            // CPUs come online a moment after their network does, so a missing one is only final the second time.
            if (!large && !controls.filtered() && now >= settling) {
                if (tries++ > 0) fail("order_cpu_small", now, bytes);
                return;
            }
            tries = 0;
            if (now > deadline && controls.filtered()) {
                reject("cpu_filter");
                return;
            }
            if (now > deadline) fail("craft_error_no_cpu", now);
            else if (!queued) tell("order_waiting_cpu");
            queued = true;
        }

        private void watch(IGrid grid, IGridNode node, EntityPlayerMP player, long now) {
            if (link == null) {
                if (now > deadline) reject("order_lost");
                return;
            }
            if (link.isCanceled() || link.isDone()) {
                cancelled(grid, now);
                return;
            }
            if (cpu.get() == null && now >= nextCpuCheck) {
                cpu = new WeakReference<>(
                    cpuOf(
                        grid.<ICraftingGrid>getCache(ICraftingGrid.class)
                            .getCpus()));
                nextCpuCheck = now + CANCEL_TICKS;
            }
            timings.observe(cpu.get(), pattern.getCondensedInputs(), now);
            // The CPU looks for the pattern in its network, which forgets it over a restart or a merge.
            publish(grid, node, now);
            if (player == null || now % PROGRESS_TICKS != 0) return;
            ICraftingCPU working = cpu.get();
            if (working == null) return;
            long total = Math.max(1, working.getStartItemCount());
            HotbarMessages.send(
                player,
                new ChatComponentTranslation(
                    ProjectorServer.LANG + "order_progress",
                    100 * (total - Math.min(total, working.getRemainingItemCount())) / total));
        }

        private ICraftingCPU cpuOf(Iterable<ICraftingCPU> processors) {
            for (ICraftingCPU candidate : processors) {
                IAEStack<?> output = candidate.getFinalMultiOutput();
                if (output != null && output.isSameType((Object) pattern.getOutputs()[0])) return candidate;
            }
            return null;
        }

        // A CPU that breaks or loses sight of this order drops the job too; AE lists its CPUs anew a tick later.
        private void cancelled(IGrid grid, long now) {
            if (cancelled == 0) cancelled = now;
            if (now - cancelled < CANCEL_TICKS) return;
            ICraftingGrid crafting = grid.getCache(ICraftingGrid.class);
            ICraftingCPU last = cpu.get();
            boolean interrupted = last == null ? rejoined > 0 && cancelled - rejoined <= RETRY_TICKS
                : !leftOnPurpose(last, grid) && !crafting.getCpus()
                    .contains(last);
            if (!interrupted) cancelledByNetwork();
            else if (plans >= MAX_PLANS) reject("order_lost");
            else {
                tell("order_interrupted");
                settling = now + SETTLE_TICKS;
                replan(now, RETRY_TICKS);
            }
        }

        // A quantum computer drops the CPU of a cancelled job, which looks the same as a broken one.
        private static boolean leftOnPurpose(ICraftingCPU cpu, IGrid grid) {
            return cpu instanceof ECraftingCPUCluster quantum && quantum.getVirtualCPUOwner() != null
                && quantum.getVirtualCPUOwner()
                    .isActive()
                && quantum.getGrid() == grid;
        }

        // The CPU now waits for a marker item that never exists; only cancelling the job frees it.
        private void handedOver(long now) {
            if (link != null) link.cancel();
            link = null;
            linkTag = null;
            if (!holding() && !returning.isEmpty()) return;
            // Crafting one material can use up another that was still in storage when the order was planned.
            if (overflowed) finish(now);
            else replan(now, 0);
        }

        private void giveBack(IGrid grid, EntityPlayerMP player, long now, long workUntil) {
            heldCounts = null;
            nextReturn = now + RETURN_SLOW_TICKS;
            boolean moved = false;
            if (grid != null) {
                BaseActionSource source = source(player);
                for (int left = Math.min(RETURNS_PER_TICK, returning.size()); left > 0; left--) {
                    ItemStack stack = returning.peekFirst();
                    int before = stack.stackSize;
                    ItemStack rest = ProjectorNetwork.inject(grid, source, stack);
                    returning.pollFirst();
                    if (rest != null) returning.addLast(rest);
                    moved |= rest == null || rest.stackSize < before;
                    if (System.nanoTime() >= workUntil) break;
                }
            }
            if (moved) {
                save();
                stuck = 0;
                nextReturn = now + 1;
                return;
            }
            if (returnReason == null) returnReason = "order_storage_full";
            if (++stuck < RETURN_RETRIES) {
                nextReturn = now + RETURN_RETRY_TICKS;
                return;
            }
            if (stuck == RETURN_RETRIES && player != null) tell(returnReason);
            if (player != null && player.isEntityAlive() && hand(player, workUntil)) {
                overflowed = true;
                nextReturn = now + 1;
                save();
                player.inventoryContainer.detectAndSendChanges();
            }
        }

        private boolean hand(EntityPlayerMP player, long workUntil) {
            boolean moved = false;
            for (int left = RETURNS_PER_TICK; left > 0 && !returning.isEmpty(); left--) {
                // A full creative inventory swallows what it is given.
                if (player.capabilities.isCreativeMode && player.inventory.getFirstEmptyStack() < 0) break;
                ItemStack stack = returning.removeFirst();
                int before = stack.stackSize;
                ItemStack part = stack.splitStack(Math.min(before, stack.getMaxStackSize()));
                player.inventory.addItemStackToInventory(part);
                stack.stackSize += part.stackSize;
                if (stack.stackSize > 0) returning.addLast(stack);
                if (stack.stackSize == before) break;
                moved = true;
                if (System.nanoTime() >= workUntil) break;
            }
            return moved;
        }

        private boolean canDelegate() {
            return build && active() && taskId != 0 && dock == null && phase != Phase.BUILDING;
        }

        // Running CPU links and returns must still be serviced while the station is unavailable.
        private boolean needsStation() {
            return phase == Phase.PLANNED || phase == Phase.WAITING || phase == Phase.DONE;
        }

        private boolean waitExpired(long now) {
            return waitUntil == 0 ? waitLeft == 0 : now >= waitUntil;
        }

        // Scans and writes stop the clock. A failed retry resumes the same allowance.
        private void freezeWait(long now) {
            if (waitUntil == 0) return;
            waitLeft = Math.max(0, waitUntil - now);
            waitUntil = 0;
            save();
        }

        private void waitFor(String reason, long now) {
            // SU applies a new ticket at the next server tick. Back off if it is still unavailable then.
            boolean changed = !reason.equals(paused);
            retryBuild = now + (changed && "station_su_wait".equals(reason) ? 1 : RETRY_TICKS);
            boolean starting = phase == Phase.DONE && waitUntil == 0;
            if (starting) waitUntil = now + waitLeft;
            if (!starting && !changed) return;
            paused = reason;
            updateStage();
            save();
        }

        private void resumeStation() {
            if (paused == null) return;
            paused = null;
            retryBuild = 0;
            controls.event("RECOVER");
            updateStage();
            save();
        }

        private void pause(String reason) {
            feeding = null;
            phase = Phase.DONE;
            if (controls.suspended()) {
                paused = null;
                updateStage();
                save();
            } else waitFor(reason, worldTime());
        }

        private boolean inRange(TileEntityProjectorStation station) {
            if (station.getWorldObj().provider.dimensionId != plan.dimension) return false;
            int range = MachineConfig.projector.buildRange;
            if (range <= 0 || bounds == null) return true;
            return ProjectorServer.distanceSq(
                station.xCoord + 0.5,
                station.yCoord + 0.5,
                station.zCoord + 0.5,
                plan.x + bounds[0],
                plan.y + bounds[1],
                plan.z + bounds[2],
                plan.x + bounds[3],
                plan.y + bounds[4],
                plan.z + bounds[5]) <= (double) range * range;
        }

        private boolean move(TileEntityProjectorStation station, boolean automatic) {
            if (!inRange(station) || dock.id() == station.stationId()) return false;
            Dock next = Dock.of(station);
            if (stationChunks != null) {
                StationChunks replacement = StationChunks.acquire(station, owner);
                if (replacement == null) return false;
                stationChunks.release();
                stationChunks = replacement;
            }
            dock = next;
            retryBuild = 0;
            station.markDirty();
            controls.event((automatic ? "TAKEOVER " : "MOVE ") + next.x() + "/" + next.y() + "/" + next.z());
            save();
            return true;
        }

        private WorldServer fallback(IGrid grid) {
            IGridNode node = ProjectorNetwork.uniqueNode(grid);
            if (node == null || node.getPlayerID() != playerId
                || !(node.getMachine() instanceof TileEntityProjectorStation station)
                || station.stationId() == dock.id()
                || station.getWorldObj().provider.dimensionId != plan.dimension) return null;
            WorldServer world = Dock.of(station)
                .online(plan.dimension, grid);
            return world != null && move(station, true) ? world : null;
        }

        private ProjectorLedger.Build placements() {
            return ProjectorLedger.forTask(ProjectorLedger.Site.of(owner, plan), taskId);
        }

        private void recover(List<ItemStack> drops) {
            if (recovered == null) {
                recovered = new HashMap<>();
                // A reservation can span several CPU deliveries, including deliveries made before a reload.
                for (int left = returning.size(); left > 0; left--) mergeReturn(returning.removeFirst());
            }
            for (ItemStack drop : drops) mergeReturn(drop);
            heldCounts = null;
            save();
        }

        private void mergeReturn(ItemStack stack) {
            ReturnKey key = new ReturnKey(Choice.idOf(stack), stack.stackTagCompound);
            ItemStack stored = recovered.putIfAbsent(key, stack);
            if (stored == null) returning.addLast(stack);
            else stored.stackSize += stack.stackSize;
        }

        private void queueReclaim() {
            feeding = null;
            shortage = null;
            paused = null;
            retryBuild = 0;
            phase(Phase.DONE);
            save();
        }

        private void finishReclaim(boolean complete) {
            if (complete && placements() != null) {
                queueReclaim();
                return;
            }
            settleBuild(Result.CANCELLED, complete ? "station_reclaimed" : "station_reclaim_partial");
        }

        private WorldServer stationWorld(IGrid grid, long now) {
            boolean loaded = stationChunks == null || stationChunks.ready(owner);
            WorldServer world = loaded ? dock.online(plan.dimension, grid) : null;
            if (world == null && controls.failover()) world = fallback(grid);
            if (world == null) waitFor(loaded ? "station_wait" : "station_su_wait", now);
            return world;
        }

        private void startStation(IGrid grid, long now) {
            if (!MachineConfig.projector.buildEnabled) {
                reject("disabled");
                return;
            }
            WorldServer world = stationWorld(grid, now);
            if (world == null) return;
            // Probe one shortage before requesting site tickets and resurveying a large structure.
            // Periodically resurvey even without stock, since another builder may have filled those cells.
            if (shortage != null && now < rescanAt
                && ProjectorNetwork.stored(grid, source(null), shortage) < shortage.stackSize) {
                waitFor("station_short", now);
                return;
            }
            // Direct dispatch already paid the build cooldown before the first survey.
            if (ProjectorServer.busy(owner)) return;
            if ((!survey || bounds != null) && !ProjectorServer.BUILDS.pass(owner)) return;
            shortage = null;
            if (!plan.isPlaced() || !ProjectorMachines.isSupported(plan.machine)
                || !ProjectorMachines.validFacings(plan.machine)
                    .test(plan.facing)) {
                reject("not_placed");
                return;
            }
            freezeWait(now);
            StationOperator operator = new StationOperator(
                world,
                new GameProfile(owner, ownerName),
                dock,
                stationChunks);
            feeding = StationOperator.tool(endpoint, taskId);
            if (reclaiming) {
                ProjectorLedger.Build build = placements();
                if (build == null || build.size() > ProjectorBatches.limit()) {
                    finishReclaim(false);
                    return;
                }
                ProjectorPreparation.reclaim(operator, plan, feeding, build);
            } else ProjectorPreparation.delegate(operator, plan, feeding);
            resumeStation();
            phase(Phase.BUILDING);
            save();
        }

        private void complete(EntityPlayerMP player, IGrid grid, long now) {
            if (!build) {
                String reason = partial ? "craft_partial" : "craft_finished";
                tell(reason);
                close(partial ? Result.PARTIAL : Result.SUCCESS, reason);
                return;
            }
            if (dock != null) {
                startStation(grid, now);
                return;
            }
            if (now > deadline) {
                tell("order_expired");
                close(Result.EXPIRED, "order_expired");
                return;
            }
            if (player == null || !player.isEntityAlive()) return;
            if (player.dimension != plan.dimension) {
                if (!away) tell("order_away");
                away = true;
                return;
            }
            away = false;
            if (!ProjectorBuilder.canRequest(owner)) return;
            ProjectorServer.writePlans(player);
            int found = locate(player);
            if (found == Integer.MIN_VALUE) {
                reject("order_plan_changed");
                return;
            }
            ProjectorBuilder.request(player, found, true);
            feeding = ProjectorServer.workingTool(owner);
            if (feeding == null) {
                close(Result.FAILED, "order_refused");
                return;
            }
            phase(Phase.BUILDING);
            save();
            tell(partial ? "order_partial" : "order_ready");
        }

        private int locate(EntityPlayerMP player) {
            if (holdsPlan(ProjectorServer.projectorAt(player, location))) return location;
            for (ItemStack stack : WirelessCardInventory.carried(player))
                if (holdsPlan(stack)) return WirelessCardInventory.location(player, stack);
            return Integer.MIN_VALUE;
        }

        private boolean holdsPlan(ItemStack stack) {
            if (stack == null || !(stack.getItem() instanceof MultiblockProjector)) return false;
            if (taskId != 0 && ProjectorServer.taskId(stack) != taskId) return false;
            Long bound = MultiblockProjector.parseEncryptionKey(stack);
            if (bound != null && bound != endpoint) return false;
            ProjectorPlan held = ProjectorPlan.read(stack);
            return held.isPlaced() && matches(held);
        }

        private void finish(long now) {
            phase(Phase.DONE);
            if (dock == null) deadline = now + WAIT_TICKS;
            retract();
            save();
        }

        private void fail(String reason, long now, Object... args) {
            tell(reason, args);
            if (!build) {
                close(Result.FAILED, reason, args);
                return;
            }
            dropJob();
            partial = true;
            finish(now);
        }

        private void reject(String reason, Object... args) {
            tell(reason, args);
            close(Result.FAILED, reason, args);
        }

        private void cancelledByNetwork() {
            tell("craft_cancelled_job");
            close(Result.CANCELLED, "craft_cancelled_job");
        }

        private void settleBuild(Result result, String reason, Object... args) {
            if (dock != null) tell(reason, args);
            close(result, reason, args);
        }

        private void close(Result result, String reason, Object... args) {
            timings.finish(false, worldTime());
            if (!returning.isEmpty()) controls.event("SETTLE");
            controls.stage("RETURNING", worldTime());
            NBTTagCompound row = summary();
            long now = worldTime();
            row.setLong("Elapsed", started >= 0 && now >= started ? now - started : -1);
            row.setLong("Network", key);
            row.setString("Phase", Phase.CLOSED.name());
            row.setString("Result", result.name());
            row.setString("Reason", ProjectorServer.LANG + reason);
            if (args.length > 0) {
                String message = IChatComponent.Serializer
                    .func_150696_a(new ChatComponentTranslation(ProjectorServer.LANG + reason, args));
                if (message.length() <= 512) row.setString("Message", message);
            }
            receipt = row;
            abandon();
            archive();
            retract();
        }

        private void archive() {
            if (receipt == null || !returning.isEmpty()) return;
            long now = worldTime();
            controls.stage("CLOSED", now);
            describeLog(receipt);
            timings.write(receipt);
            receipt.removeTag("Suspended");
            receipt.removeTag("PauseUntil");
            receipt.setLong("Elapsed", started < 0 ? -1 : Math.max(0, now - started));
            NBTTagCompound settled = receipt;
            receipt = null;
            data.remember(settled);
            if (!controls.subscribed()) return;
            EntityPlayerMP player = ProjectorServer.playerOf(owner);
            if (player == null) data.notifyLater(owner, settled);
            else ScienceNotLeisure.network.sendTo(new StationNoticePacket(settled), player);
        }

        private void closeBroken() {
            tell("order_error");
            try {
                close(Result.FAILED, "order_error");
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("Projector order of {} could not leave its network", owner, e);
            }
        }

        private void abandon() {
            phase = Phase.CLOSED;
            recovered = null;
            data.schedule = null;
            ProjectorServer.watchTask(owner);
            cancelledOnLoad = false;
            feeding = null;
            ICraftingLink running = link;
            link = null;
            linkTag = null;
            save();
            dropJob();
            if (stationChunks != null) {
                stationChunks.release();
                stationChunks = null;
            }
            if (running != null) running.cancel();
        }

        private void retract() {
            IGrid grid = published.get();
            published = NOWHERE;
            if (grid == null) return;
            IGridNode node = getActionableNode();
            if (node != null && node.getGrid() == grid) grid.postEvent(new MENetworkCraftingPatternChange(this, node));
        }

        private void provide(IGrid grid, ICraftingProviderHelper helper) {
            if (pattern == null || !ordering()) return;
            IGridNode node = getActionableNode();
            if (node == null || node.getGrid() != grid || security(node, grid) == null) return;
            provideCrafting(helper);
            published = new WeakReference<>(grid);
        }

        @Override
        public void provideCrafting(ICraftingProviderHelper helper) {
            helper.addCraftingOption(this, pattern);
        }

        @Override
        public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
            if (phase != Phase.CRAFTING || link == null
                || link.isCanceled()
                || link.isDone()
                || !pattern.equals(details)) return false;
            IGridNode node = getActionableNode();
            IGrid grid = joined.get();
            if (grid == null || node == null || node.getGrid() != grid) return false;
            Permissions security = security(node, grid);
            if (security == null || !permitted(security, dock == null ? ProjectorServer.playerOf(owner) : null))
                return false;
            for (int slot = 0; slot < table.getSizeInventory(); slot++) {
                ItemStack stack = table.getStackInSlot(slot);
                if (stack == null || stack.stackSize <= 0) continue;
                returning.addLast(stack.copy());
                heldCounts = null;
                handed.add(Choice.idOf(stack));
            }
            timings.finish(true, worldTime());
            controls.event("HANDOVER");
            phase(Phase.RETURNING);
            nextReturn = 0;
            stuck = 0;
            save();
            return true;
        }

        @Override
        public boolean isBusy() {
            return phase != Phase.CRAFTING;
        }

        @Override
        public ItemStack getCrafterIcon() {
            return ProjectorMachines.stackOf(plan.machine);
        }

        @Override
        public IGridNode getActionableNode() {
            return getGridNode(ForgeDirection.UNKNOWN);
        }

        @Override
        public IGridNode getGridNode(ForgeDirection side) {
            IActionHost host = ProjectorNetwork.host(endpoint);
            return host == null ? null : host.getGridNode(ForgeDirection.UNKNOWN);
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection side) {
            return AECableType.NONE;
        }

        @Override
        public void securityBreak() {}

        @Override
        public ImmutableSet<ICraftingLink> getRequestedJobs() {
            return link == null ? ImmutableSet.of() : ImmutableSet.of(link);
        }

        @Override
        public IAEItemStack injectCraftedItems(ICraftingLink from, IAEItemStack items, Actionable mode) {
            return null;
        }

        @Override
        public void jobStateChange(ICraftingLink changed) {
            if (phase == Phase.CRAFTING && changed == link && changed.isCanceled()) save();
        }
    }

    private ProjectorOrders() {}

    private static NBTTagList writeStacks(Iterable<ItemStack> stacks) {
        NBTTagList list = new NBTTagList();
        for (ItemStack stack : stacks) list.appendTag(Platform.writeItemStackToNBT(stack, new NBTTagCompound()));
        return list;
    }

    private static void readStacks(NBTTagCompound tag, String name, List<ItemStack> into) {
        NBTTagList list = tag.getTagList(name, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            ItemStack stack = Platform.loadItemStackFromNBT(list.getCompoundTagAt(i));
            if (stack != null && stack.stackSize > 0) into.add(stack);
        }
    }

    static long worldTime() {
        World world = DimensionManager.getWorld(0);
        return world == null ? -1 : world.getTotalWorldTime();
    }

    static void load(long station, long network, UUID viewer, boolean admin, NBTTagCompound tag) {
        tag.setInteger("Running", 0);
        tag.setInteger("Waiting", 0);
        tag.setInteger("Blocked", 0);
        if (data == null) return;
        for (Order order : data.orders.values()) {
            if (order.key != network || order.dock == null
                || order.dock.id() != station
                || !admin && !order.owner.equals(viewer)
                || !order.active() && order.returning.isEmpty()) continue;
            String state = order.loadState();
            tag.setInteger(state, tag.getInteger(state) + 1);
        }
    }

    static NBTTagCompound timings(long task, int page, long network, UUID viewer, boolean admin) {
        if (data == null) return new NBTTagCompound();
        Order order = data.orders.get(task);
        if (order != null && order.key == network && (admin || order.owner.equals(viewer)))
            return order.timings.page(task, page);
        for (NBTTagCompound row : data.history) {
            if (row.getLong("Task") != task || row.getLong("Network") != network) continue;
            if (!admin && !row.getString("Owner")
                .equals(viewer.toString())) break;
            int[] times = row.getIntArray(StationTimings.DATA);
            NBTTagCompound detail = StationTimings.page(task, page, times, times.length);
            detail.setBoolean("Settled", true);
            return detail;
        }
        return new NBTTagCompound();
    }

    static void collect(StationSnapshot snapshot, long network) {
        Saved saved = data();
        if (saved == null) return;
        List<Order> visible = saved.ordersFor(network);
        for (Order order : visible) {
            if ((order.active() || !order.returning.isEmpty()) && snapshot.accepts(order.key, order.owner.toString()))
                snapshot.count(order.dock == null ? 0 : order.dock.id(), order.loadState());
        }
        for (Order order : visible) {
            if (!order.active() && order.returning.isEmpty()) continue;
            if (!snapshot.accepts(order.key, order.owner.toString())) continue;
            if (!snapshot.hasOrderSpace()) break;
            order.describe(snapshot);
        }
        for (NBTTagCompound row : saved.history) {
            if (snapshot.accepts(row.getLong("Network"), row.getString("Owner"))) snapshot.addHistory(row);
        }
    }

    private static Saved data() {
        if (data == null) data = ProjectorServer.savedData(Saved.class, NAME, Saved::new);
        return data;
    }

    static void save() {
        if (data != null) data.markDirty();
    }

    private static Order orderOf(UUID owner, long task) {
        Saved saved = data();
        Order order = saved == null ? null : saved.orders.get(task);
        return order != null && order.owner.equals(owner) ? order : null;
    }

    public static boolean has(UUID owner) {
        return taskId(owner) != 0;
    }

    public static long taskId(UUID owner) {
        Saved saved = data();
        if (saved == null || saved.orders.isEmpty()) return 0;
        saved.schedule();
        return saved.firstActive.getOrDefault(owner, 0L);
    }

    static long[] tasks(UUID owner) {
        LongArrayList ids = new LongArrayList();
        if (data != null) {
            for (Order order : data.orders.values())
                if (order.owner.equals(owner) && order.active()) ids.add(order.taskId);
        }
        return ids.toLongArray();
    }

    public static ProjectorSupply.Reserve feeding(EntityPlayerMP player, ItemStack projector) {
        return building(player.getUniqueID(), projector);
    }

    private static Order building(UUID owner, ItemStack projector) {
        Order order = data == null ? null : data.orders.get(ProjectorServer.taskId(projector));
        return order != null && order.owner.equals(owner) && order.phase == Phase.BUILDING && order.feeding == projector
            ? order
            : null;
    }

    static boolean stationBuilding(UUID owner, ItemStack tool) {
        Order order = building(owner, tool);
        return order != null && order.dock != null;
    }

    static String buildAccess(ItemStack tool, EntityPlayerMP player) {
        Order order = building(player.getUniqueID(), tool);
        if (order == null) return "order_stale";
        IGridNode node = order.getActionableNode();
        Permissions security = node == null ? null : order.security(node, node.getGrid());
        if (order.dock != null) {
            if (!MachineConfig.projector.buildEnabled) return "disabled";
            if (order.stationChunks != null && !order.stationChunks.ready(order.owner)) return "station_su_wait";
            if (security == null || order.dock.online(order.plan.dimension, node.getGrid()) != player.worldObj)
                return "station_wait";
            return order.permitted(security, null) ? null : ProjectorNetwork.NO_PERMISSION;
        }
        if (security == null) return ProjectorNetwork.UNAVAILABLE;
        return order.permitted(security, player) ? null : ProjectorNetwork.NO_PERMISSION;
    }

    private static boolean waitingForStation(String reason) {
        return "station_wait".equals(reason) || "station_su_wait".equals(reason) || "site_busy".equals(reason);
    }

    static void recovered(ProjectorDismantler job, List<ItemStack> drops) {
        Order order = building(job.owner, job.projector);
        order.recover(drops);
    }

    static void reclaimEnded(ProjectorDismantler job, String reason, boolean complete) {
        Order order = building(job.owner, job.projector);
        if (order == null) return;
        order.reclaimed += job.outcomes[ProjectorDismantler.REMOVED];
        order.feeding = null;
        if (waitingForStation(reason)) order.pause(reason);
        else order.finishReclaim(complete);
    }

    // The first station survey is also the bill of materials. A stocked job can build in the same pass.
    static void surveyed(ProjectorPreparation preparation, List<ItemStack> requirements) {
        Order order = building(preparation.owner, preparation.projector);
        if (!order.survey) return;
        ProjectorSite site = preparation.site;
        order.bounds = ProjectorPlan.stackedBounds(site.structure.worldBounds(site.facing), site.offsets);
        order.targets.clear();
        for (ItemStack stack : requirements) if (!ProjectorSupply.isFree(stack)) order.targets.add(stack);
        save();
    }

    static void preparationEnded(ProjectorPreparation preparation, boolean cancelled, String reason, Object... args) {
        Order order = building(preparation.owner, preparation.projector);
        if (order == null) return;
        if (order.reclaiming) {
            if (preparation.kind == ProjectorPreparation.Kind.ORDERED_BUILD) order.queueReclaim();
            else if (waitingForStation(reason)) order.pause(reason);
            else order.finishReclaim("dismantle_changed".equals(reason));
            return;
        }
        if (order.controls.suspended() && cancelled) {
            order.pause("station_paused");
            return;
        }
        if (order.dock != null && !cancelled && (waitingForStation(reason) || "station_short".equals(reason))) {
            if ("station_short".equals(reason)) {
                if (order.survey) {
                    order.survey = false;
                    order.feeding = null;
                    order.replan(worldTime(), 0);
                    return;
                }
                ItemStack need = preparation.shortage();
                int rest = need.stackSize - order.held(Choice.idOf(need));
                order.shortage = ProjectorBlocks.single(need, rest);
                order.rescanAt = worldTime() + 4L * PROGRESS_TICKS;
            }
            order.pause(reason);
            return;
        }
        Result result = cancelled ? Result.CANCELLED : "nothing".equals(reason) ? Result.BUILT : Result.FAILED;
        order.settleBuild(result, reason, args);
    }

    static void buildEnded(ProjectorBuilder builder, ProjectorSession.End end, boolean complete, String deniedReason) {
        Order order = building(builder.owner, builder.projector);
        if (order == null) return;
        if (order.reclaiming) {
            order.queueReclaim();
            return;
        }
        if (order.controls.suspended() && end == ProjectorSession.End.CANCELLED) {
            order.pause("station_paused");
            return;
        }
        if (order.dock != null && (end == ProjectorSession.End.LEFT
            || end == ProjectorSession.End.DENIED && waitingForStation(deniedReason))) {
            order.pause(end == ProjectorSession.End.LEFT ? "station_wait" : deniedReason);
            return;
        }
        int placed = order.dock == null ? builder.outcomes[ProjectorBuilder.PLACED] : builder.record.size();
        switch (end) {
            case DONE -> order.settleBuild(
                complete ? Result.BUILT : Result.INCOMPLETE,
                complete ? "placed" : "order_incomplete",
                placed);
            case CANCELLED -> order.settleBuild(Result.CANCELLED, "cancelled", placed);
            case LEFT -> order.settleBuild(Result.INTERRUPTED, "order_interrupted_build");
            case DENIED -> order.settleBuild(Result.FAILED, deniedReason);
            case ERROR -> order.settleBuild(Result.FAILED, "error");
        }
    }

    public static boolean resume(EntityPlayerMP player, ItemStack projector, ProjectorPreparation.Kind kind) {
        Order order = orderOf(player.getUniqueID(), ProjectorServer.taskId(projector));
        if (order == null || !order.active()) return false;
        if (order.dock != null && !order.holdsPlan(projector)) return false;
        if (kind == ProjectorPreparation.Kind.ORDERED_BUILD && order.phase == Phase.DONE && order.build) return false;
        if (!order.holdsPlan(projector) || kind != ProjectorPreparation.Kind.BUILD) {
            ProjectorServer.refuse(player, "order_other");
            return true;
        }
        if (!order.build) {
            order.build = true;
            save();
        }
        ProjectorServer.refuse(player, "order_active_build");
        return true;
    }

    public static class Request {

        private final int location;
        private final ItemStack projector;
        private final ProjectorPlan plan;
        private final List<ItemStack> needs, skipped = new ArrayList<>();
        private final boolean build;
        private int cursor, kinds;
        private Order order;
        private boolean accepted;
        private final int[] bounds;

        public Request(int location, ItemStack projector, ProjectorPlan plan, List<ItemStack> needs, boolean build) {
            this(location, projector, plan, needs, build, null);
        }

        Request(int location, ItemStack projector, ProjectorPlan plan, List<ItemStack> needs, boolean build,
            ProjectorSite site) {
            this.location = location;
            this.projector = projector;
            this.plan = plan;
            this.needs = needs;
            this.build = build;
            bounds = site == null ? null
                : ProjectorPlan.stackedBounds(site.structure.worldBounds(site.facing), site.offsets);
        }

        public boolean accepted() {
            return accepted;
        }

        // Check the link on each tick. Only a supply acquired in this same tick may be reused.
        public boolean advance(EntityPlayerMP owner, ProjectorSupply supply, long deadline) {
            Saved saved = data();
            if (saved == null) return true;
            UUID id = owner.getUniqueID();
            long task = ProjectorServer.taskId(projector);
            Order last = saved.orders.get(task);
            if (last != null && last.active()) {
                boolean same = last.owner.equals(id) && last.matches(plan);
                if (same && build && !last.build) {
                    last.build = true;
                    save();
                }
                ProjectorServer
                    .refuse(owner, same ? last.build ? "order_active_build" : "order_active" : "order_other");
                // Half a machine would use up what the running order counts on.
                accepted = same || build;
                return true;
            }
            if (last != null || task == 0) {
                accepted = build;
                ProjectorServer.refuse(owner, "order_returning");
                return true;
            }
            Connection connection = ProjectorNetwork.connect(
                owner,
                projector,
                SecurityPermissions.CRAFT,
                SecurityPermissions.EXTRACT,
                SecurityPermissions.INJECT);
            Link link = connection.link();
            if (link == null) {
                if (!build || !ProjectorNetwork.NOT_LINKED.equals(connection.errorKey()))
                    ProjectorServer.refuse(owner, connection.errorKey());
                return true;
            }
            if (order == null) order = new Order(owner, link.network(), link.key(), location, task, plan.copy(), build);
            if (!order.uses(link)) {
                ProjectorServer.refuse(owner, "order_lost");
                return true;
            }
            if (supply == null || !supply.uses(link)) supply = new ProjectorSupply(owner, link);
            ICraftingGrid crafting = link.grid()
                .getCache(ICraftingGrid.class);
            while (cursor < needs.size()) {
                choose(owner, supply, crafting, needs.get(cursor++));
                if (cursor < needs.size() && System.nanoTime() >= deadline) return false;
            }
            if (!skipped.isEmpty()) {
                ProjectorServer.refuse(owner, "order_skipped", skipped.size());
                if (!build) list(owner, skipped);
            }
            if (kinds == 0) {
                if (skipped.isEmpty()) ProjectorServer.refuse(owner, build ? "terminal_low" : "craft_nothing_missing");
                return true;
            }
            if (saved.full(id, order.key)) {
                accepted = true;
                ProjectorServer.refuse(owner, "order_limit");
                return true;
            }
            order.bounds = bounds;
            saved.orders.put(task, order);
            saved.schedule = null;
            ProjectorServer.watchTask(id);
            accepted = true;
            save();
            ProjectorServer.refuse(owner, build ? "ordered" : "order_planned", kinds);
            return true;
        }

        // AE consumes what the network holds before it crafts, so only subtract what the player carries.
        private void choose(EntityPlayerMP owner, ProjectorSupply supply, ICraftingGrid crafting, ItemStack need) {
            if (ProjectorSupply.isFree(need)) return;
            int personal = supply.carried(need, need.stackSize);
            if (personal > 0) order.carried.add(ProjectorBlocks.single(need, personal));
            int wanted = need.stackSize - personal;
            if (wanted <= 0) return;
            int stored = (int) Math.min(wanted, supply.stored(need, wanted));
            ItemStack target = ProjectorBlocks.single(need, wanted);
            if (stored < wanted) {
                IAEItemStack probe = AEApi.instance()
                    .storage()
                    .createItemStack(target);
                if (crafting.getCraftingFor(probe, null, -1, owner.worldObj)
                    .isEmpty() && !crafting.canEmitFor(probe)) {
                    skipped.add(ProjectorBlocks.single(need, wanted - stored));
                    return;
                }
                kinds++;
            }
            order.targets.add(target);
        }
    }

    private static void list(EntityPlayerMP player, List<ItemStack> stacks) {
        for (int i = 0; i < stacks.size() && i < SHOWN_LINES; i++) {
            ItemStack stack = stacks.get(i);
            ProjectorServer.refuse(player, "short_item", stack.func_151000_E(), stack.stackSize);
        }
        if (stacks.size() > SHOWN_LINES) ProjectorServer.refuse(player, "short_more", stacks.size() - SHOWN_LINES);
    }

    static Deployment deploy(EntityPlayerMP player, ItemStack tool, int location, TileEntityProjectorStation station,
        long key, long endpoint, boolean loadStation) {
        ProjectorPlan plan = ProjectorPlan.read(tool);
        if (!plan.isPlaced() || plan.dimension != player.dimension
            || !ProjectorMachines.isSupported(plan.machine)
            || !ProjectorMachines.validFacings(plan.machine)
                .test(plan.facing)) {
            return Deployment.refused("not_placed");
        }
        UUID owner = player.getUniqueID();
        Saved saved = data();
        ItemStack running = ProjectorServer.workingTool(owner);
        if (saved == null || running != null && !stationBuilding(owner, running)) return Deployment.refused("busy");
        long previous = ProjectorServer.taskId(tool);
        for (Order active : saved.orders.values()) {
            if (!active.active() || !active.owner.equals(owner)) continue;
            if (active.build && active.sameController(plan)) return Deployment.refused("site_busy");
            if ((active.taskId == previous && active.dock == null) || (!active.build && active.matches(plan)))
                return Deployment.refused("order_other");
        }
        if (saved.full(owner, key)) return Deployment.refused("order_limit");
        Order order = new Order(player, key, endpoint, location, ProjectorServer.newTaskId(), plan, true);
        if (!accept(player, station, order, loadStation)) {
            return Deployment.refused(loadStation ? "station_su_refused" : "station_refused");
        }
        order.survey = true;
        order.phase(Phase.DONE);
        saved.orders.put(order.taskId, order);
        saved.schedule = null;
        ProjectorServer.setTaskId(tool, order.taskId);
        ProjectorServer.watchTask(owner);
        WirelessCardInventory.sync(player, tool);
        save();
        return new Deployment(order.taskId, "");
    }

    static boolean delegate(EntityPlayerMP player, TileEntityProjectorStation station, long key, long task,
        boolean loadStation) {
        Order order = orderOf(player.getUniqueID(), task);
        if (order == null || order.key != key || !order.canDelegate() || !MachineConfig.projector.buildEnabled)
            return false;
        ProjectorServer.writePlans(player);
        return order.locate(player) != Integer.MIN_VALUE && accept(player, station, order, loadStation);
    }

    private static boolean accept(EntityPlayerMP player, TileEntityProjectorStation station, Order order,
        boolean loadStation) {
        if (!order.inRange(station)) return false;
        IGridNode node = order.getActionableNode();
        Permissions security = node == null ? null : order.security(node, node.getGrid());
        if (security == null || !order.permitted(security, null)) return false;
        if (loadStation) {
            order.stationChunks = StationChunks.acquire(station, player);
            if (order.stationChunks == null) return false;
        }
        order.dock = Dock.of(station);
        if (!order.carried.isEmpty() && order.phase != Phase.CRAFTING && order.phase != Phase.RETURNING) {
            // AE rebuilds the provider list synchronously, so clear the old pattern before the event.
            order.replan(worldTime(), 0);
            order.retract();
        }
        order.controls.event(loadStation ? "DELEGATE_SU" : "DELEGATE");
        station.markDirty();
        save();
        order.tell("station_accepted");
        return true;
    }

    static boolean manage(EntityPlayerMP player, TileEntityProjectorStation station, long network, long task,
        Action action, String target, boolean reclaim) {
        Order order = orderOf(player.getUniqueID(), task);
        if (order == null || order.key != network || !order.active() || order.reclaiming && action != Action.MOVE)
            return false;
        if (action == Action.CANCEL) return cancel(player, order, true, reclaim);
        StationControls controls = order.controls;
        boolean building = order.phase == Phase.BUILDING;
        switch (action) {
            case MOVE -> {
                if (order.dock == null || building) return false;
                IGridNode node = order.getActionableNode();
                Permissions security = node == null ? null : order.security(node, node.getGrid());
                return security != null && order.permitted(security, null) && order.move(station, false);
            }
            case FAILOVER -> {
                if (order.dock == null) return false;
            }
            case PAUSE -> {
                if (controls.suspended()
                    || building && (order.dock == null || order.feeding != ProjectorServer.workingTool(order.owner)))
                    return false;
            }
            case RESUME -> {
                if (!controls.suspended()) return false;
            }
            case USE, EXCLUDE, AUTO -> {
                if (order.phase != Phase.PLANNED && order.phase != Phase.CALCULATING && order.phase != Phase.WAITING)
                    return false;
            }
            default -> {}
        }
        controls.change(action, target);
        if (action == Action.NEXT || action == Action.PREVIOUS) data.schedule = null;
        if (action == Action.PAUSE) {
            order.freezeWait(worldTime());
            controls.stage("PAUSED", worldTime());
            if (building) ProjectorBuilder.cancel(player);
            else if (order.phase == Phase.CALCULATING || order.phase == Phase.WAITING) {
                order.dropJob();
                order.phase(Phase.PLANNED);
            }
        }
        if (action == Action.RESUME) {
            order.paused = null;
            order.updateStage();
            if (order.phase == Phase.DONE && order.dock == null) order.deadline = worldTime() + WAIT_TICKS;
            order.retryBuild = 0;
        }
        if (order.phase == Phase.WAITING) order.nextTry = 0;
        save();
        return true;
    }

    static boolean activeStationTask(long task) {
        if (task == 0) return false;
        Saved saved = data();
        Order order = saved == null ? null : saved.orders.get(task);
        return order != null && order.dock != null && order.active();
    }

    static boolean reclaiming(UUID owner, long task) {
        Order order = orderOf(owner, task);
        return order != null && order.reclaiming && order.active();
    }

    public static boolean cancel(EntityPlayerMP player, boolean tell) {
        long[] ids = tasks(player.getUniqueID());
        return ids.length == 1 && cancel(player, ids[0], tell);
    }

    static boolean cancel(EntityPlayerMP player, long task, boolean tell) {
        return cancel(player, orderOf(player.getUniqueID(), task), tell, false);
    }

    private static boolean cancel(EntityPlayerMP player, Order order, boolean tell, boolean reclaim) {
        if (order == null || !order.active() || order.reclaiming) return false;
        boolean building = order.phase == Phase.BUILDING;
        if (building && (order.feeding == null || order.feeding != ProjectorServer.workingTool(order.owner)))
            return false;
        order.reclaiming = reclaim && order.dock != null
            && (building || order.phase == Phase.DONE)
            && order.placements() != null;
        if (order.reclaiming) {
            order.controls.resumeForReclaim();
            order.waitUntil = 0;
            order.waitLeft = WAIT_TICKS;
        }
        order.controls.event("CANCEL");
        if (building) return ProjectorBuilder.cancel(player);
        if (order.reclaiming) {
            order.queueReclaim();
            return true;
        }
        order.close(Result.CANCELLED, "order_cancelled");
        if (tell) ProjectorServer.refuse(player, "order_cancelled");
        return true;
    }

    public static void provideCrafting(IGrid grid, ICraftingProviderHelper helper) {
        if (data == null) return;
        for (Order order : data.orders.values()) order.provide(grid, helper);
    }

    static void playerJoined(EntityPlayerMP player) {
        Saved saved = data();
        if (saved == null) return;
        UUID owner = player.getUniqueID();
        for (Order order : saved.orders.values()) if (order.owner.equals(owner)) order.nextReturn = 0;
        ArrayDeque<String> messages = saved.mail.remove(owner);
        if (messages != null) {
            for (String message : messages) player.addChatMessage(IChatComponent.Serializer.func_150699_a(message));
            save();
        }
        ArrayDeque<NBTTagCompound> pending = saved.notices.remove(owner);
        if (pending != null) {
            for (NBTTagCompound notice : pending)
                ScienceNotLeisure.network.sendTo(new StationNoticePacket(notice), player);
            save();
        }
    }

    public static int running() {
        // Load saved orders inside the guarded tick, including after a server restart.
        if (data == null) return 1;
        if (data.orders.isEmpty()) return 0;
        long now = worldTime();
        int count = 0;
        for (Order order : data.orders.values()) if (order.needsTick(now)) count++;
        return count;
    }

    public static void tick(Budget budget) {
        Saved saved = data();
        if (saved == null || saved.orders.isEmpty()) return;
        World overworld = DimensionManager.getWorld(0);
        if (overworld == null) return;
        long now = overworld.getTotalWorldTime();
        // A finished order may start a build, which can place or cancel orders.
        for (Order order : saved.schedule()) {
            if (!order.needsTick(now)) continue;
            long share = budget.share();
            if (share <= 0) continue;
            try {
                order.tick(now, System.nanoTime() + share);
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("Projector order of {} failed", order.owner, e);
                order.networkFailed = true;
                if (order.active()) order.closeBroken();
            }
            if (order.settled() && saved.orders.remove(order.taskId, order)) {
                saved.schedule = null;
                save();
            }
        }
    }

    // Runs before the worlds are saved; only the reference goes, so the next world loads its own orders.
    public static void stopping() {
        if (data == null) return;
        for (Order order : data.orders.values()) {
            if (!order.planningCancelled()) order.dropJob();
        }
        data.markDirty();
        data = null;
    }
}
