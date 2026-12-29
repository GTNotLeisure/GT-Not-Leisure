package com.science.gtnl.common.projector;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.List;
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
import com.science.gtnl.common.projector.StationControls.Action;
import com.science.gtnl.common.projector.ProjectorNetwork.Connection;
import com.science.gtnl.common.projector.ProjectorNetwork.Link;
import com.science.gtnl.common.projector.ProjectorServer.Budget;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.StationOperator.Dock;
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
import appeng.api.networking.security.ISecurityGrid;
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
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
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
        private Order[] schedule;
        private final Map<UUID, Long> firstActive = new HashMap<>();

        private Order[] schedule() {
            if (schedule == null) {
                schedule = orders.values().toArray(new Order[0]);
                Arrays.sort(schedule, Comparator.comparingInt((Order job) -> job.controls.priority()).reversed());
                firstActive.clear();
                for (Order order : schedule) if (order.active()) firstActive.putIfAbsent(order.owner, order.taskId);
            }
            return schedule;
        }

        private boolean full(UUID owner, long network) {
            int personal = 0, shared = 0;
            for (Order job : orders.values()) {
                if (!job.active() && job.returning.isEmpty()) continue;
                if (job.owner.equals(owner)) personal++;
                if (job.key == network) shared++;
            }
            return personal >= MachineConfig.projector.ordersPerPlayer || shared >= MachineConfig.projector.ordersPerNetwork;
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

        private void readMail(NBTTagCompound entry) {
            NBTTagList lines = entry.getTagList("Notes", Constants.NBT.TAG_STRING);
            if (lines.tagCount() == 0) return;
            UUID owner = UUID.fromString(entry.getString("Owner"));
            for (int i = 0; i < lines.tagCount(); i++) enqueue(owner, lines.getStringTagAt(i));
        }

        @Override
        public void readFromNBT(NBTTagCompound tag) {
            mail.clear();
            NBTTagList inboxes = tag.getTagList("Mail", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < inboxes.tagCount(); i++) readMail(inboxes.getCompoundTagAt(i));
            history.clear();
            NBTTagList receipts = tag.getTagList("History", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < Math.min(MAX_HISTORY, receipts.tagCount()); i++)
                history.addLast(receipts.getCompoundTagAt(i));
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
                        && saved.getTagList("Returning", Constants.NBT.TAG_COMPOUND).tagCount() == 0) continue;
                    long id = saved.getLong("Task");
                    if (id == 0 || orders.containsKey(id)) {
                        do {
                            id = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
                        } while (id == 0 || orders.containsKey(id));
                        saved.setLong("Task", id);
                        if (saved.hasKey("Receipt")) saved.getCompoundTag("Receipt").setLong("Task", id);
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
        private NBTTagCompound preview, receipt;
        private int[] bounds;
        private int playerId;
        private final long key;
        private final int location;
        private final long taskId;
        private final StationControls controls = new StationControls();
        private final ProjectorPlan plan;
        private final List<ItemStack> targets = new ArrayList<>();
        // Taken out of the network and not back in it yet: these must survive every way an order can end.
        private final List<ItemStack> missingInputs = new ArrayList<>();
        private int nextTarget;
        private final ArrayDeque<ItemStack> returning = new ArrayDeque<>();
        private Int2IntOpenHashMap heldCounts;
        private final IntOpenHashSet handed = new IntOpenHashSet();
        private Phase phase = Phase.PLANNED;
        private boolean build, partial, overflowed;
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
        private boolean away, networkFailed, queued, cancelledOnLoad;
        private ItemStack feeding;
        private Dock dock;
        private StationChunks stationChunks;
        private ItemStack shortage;
        private long rescanAt;
        private long retryBuild;
        private String paused;
        private String returnReason;

        private Order(EntityPlayerMP player, long key, int location, long taskId, ProjectorPlan plan, boolean build) {
            owner = player.getUniqueID();
            ownerName = player.getCommandSenderName();
            started = worldTime();
            controls.stage("PLANNED", started);
            playerId = AEApi.instance()
                .registries()
                .players()
                .getID(player);
            this.key = key;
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
            location = tag.getInteger("Location");
            taskId = tag.getLong("Task");
            controls.read(tag);
            plan = new ProjectorPlan();
            plan.readFromNBT(tag.getCompoundTag("Plan"));
            if (tag.hasKey("Bounds")) bounds = tag.getIntArray("Bounds");
            build = tag.getBoolean("Build");
            partial = tag.getBoolean("Partial");
            overflowed = tag.getBoolean("Overflowed");
            plans = tag.getInteger("Plans");
            readStacks(tag, "Targets", targets);
            List<ItemStack> held = new ArrayList<>();
            readStacks(tag, "Returning", held);
            returning.addAll(held);
            for (int kind : tag.getIntArray("Handed")) handed.add(kind);
            phase = Phase.valueOf(tag.getString("Phase"));
            if (tag.hasKey("Dock")) {
                dock = Dock.read(tag.getCompoundTag("Dock"));
                // Only an air-only station build can be resumed by rescanning the actual site.
                if (phase == Phase.BUILDING) phase(Phase.DONE);
            }
            cancelledOnLoad = tag.getBoolean("Cancelled");
            if (phase == Phase.CRAFTING && !cancelledOnLoad) resume(tag);
            if (phase == Phase.DONE) deadline = tag.getLong("BuildUntil");
            controls.stage(!active() ? "RETURNING" : controls.suspended() ? "PAUSED" : phase.name(), worldTime());
            if (tag.hasKey("Receipt")) receipt = tag.getCompoundTag("Receipt");
            if (dock != null && active() && tag.hasKey("StationChunks"))
                stationChunks = StationChunks.read(tag, plan.dimension);
        }

        private void phase(Phase next) {
            phase = next;
            controls.stage(controls.suspended() && next != Phase.CLOSED ? "PAUSED" : next.name(), worldTime());
        }

        private void resume(NBTTagCompound tag) {
            encoded = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("Pattern"));
            linkTag = tag.getCompoundTag("Link");
            try {
                pattern = new PatternHelper(encoded, DimensionManager.getWorld(0));
            } catch (RuntimeException e) {
                ScienceNotLeisure.LOG.warn("The projector order of {} has to be planned again", owner, e);
                encoded = null;
                linkTag = null;
                phase(Phase.PLANNED);
            }
        }

        private NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("Owner", owner.toString());
            tag.setString("Name", ownerName);
            tag.setLong("Started", started);
            tag.setInteger("PlayerId", playerId);
            tag.setLong("Network", key);
            tag.setInteger("Location", location);
            tag.setLong("Task", taskId);
            controls.describe(tag);
            tag.setTag("Plan", plan.writeToNBT());
            if (bounds != null) tag.setIntArray("Bounds", bounds);
            tag.setBoolean("Build", build);
            if (dock != null) tag.setTag("Dock", dock.write());
            if (stationChunks != null) tag.setTag("StationChunks", stationChunks.write());
            if (phase == Phase.DONE || phase == Phase.BUILDING && dock != null) tag.setLong("BuildUntil", deadline);
            if (receipt != null) tag.setTag("Receipt", receipt);
            tag.setBoolean("Partial", partial);
            tag.setBoolean("Overflowed", overflowed);
            tag.setInteger("Plans", plans);
            tag.setTag("Targets", writeStacks(targets));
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

        private NBTTagCompound summary() {
            NBTTagCompound row = new NBTTagCompound();
            row.setLong("Task", taskId);
            controls.describe(row);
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
            row.setLong("Started", started);
            row.setString("Phase", active() ? phase.name() : Phase.RETURNING.name());
            row.setBoolean("Cancellable", active() && taskId != 0);
            if (canDelegate()) row.setBoolean("CanDelegate", true);
            if (!active() || phase == Phase.RETURNING && !holding()) row.setString(
                "Reason",
                ProjectorServer.LANG + (returnReason == null ? "order_returning" : returnReason));
            if (phase == Phase.BUILDING) {
                if (ProjectorSession.of(owner) instanceof ProjectorBuilder builder && builder.projector == feeding) {
                    int total = builder.cells.length + builder.clears.length + builder.turns.length;
                    int done = builder.settled + builder.clearsDone + builder.turnsDone;
                    if (total > 0) row.setInteger("Progress", (int) (100L * done / total));
                } else {
                    row.setString("Phase", "PREPARING");
                    row.setString("Reason", ProjectorServer.LANG + "preparing");
                }
            }
            if (phase == Phase.WAITING && queued)
                row.setString("Reason", ProjectorServer.LANG + (controls.filtered() ? "cpu_filter" : "order_waiting_cpu"));
            if (phase == Phase.DONE && dock != null) {
                row.setString("Phase", paused == null ? "DELEGATED" : "PAUSED");
                if (paused != null) row.setString("Reason", ProjectorServer.LANG + paused);
            } else if (phase == Phase.DONE && build) {
                EntityPlayerMP player = ProjectorServer.playerOf(owner);
                if (player == null || !player.isEntityAlive()) {
                    row.setString("Phase", "WAIT_PLAYER");
                    row.setString("Reason", ProjectorServer.LANG + "order_offline");
                } else if (player.dimension != plan.dimension) {
                    row.setString("Phase", "WAIT_DIMENSION");
                    row.setString("Reason", ProjectorServer.LANG + "order_away");
                } else if (ProjectorServer.busy(owner)) row.setString("Reason", ProjectorServer.LANG + "busy");
            }
            // The order owns an immutable plan copy. Avoid regrouping thousands of hatches on each poll.
            if (phase == Phase.PLANNED || phase == Phase.CALCULATING || phase == Phase.WAITING)
                row.setBoolean("CanChooseCpu", true);
            if (active() && controls.suspended()) {
                row.setString("Phase", "PAUSED");
                row.setString("Reason", ProjectorServer.LANG + "station_paused");
            }
            if (preview == null) preview = StationSnapshot.preview(plan);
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
            if (phase == Phase.DONE && now < retryBuild && now <= deadline) return false;
            if (phase == Phase.WAITING && now < nextTry) return false;
            // Preparation and construction already have a budget slot and report their own completion.
            return phase != Phase.BUILDING || feeding == null || ProjectorServer.workingTool(owner) != feeding;
        }

        private boolean settled() {
            return !active() && receipt == null && returning.isEmpty();
        }

        private boolean matches(ProjectorPlan other) {
            return plan.settings()
                .equals(other.settings()) && plan.facing == other.facing
                && plan.dimension == other.dimension
                && plan.x == other.x
                && plan.y == other.y
                && plan.z == other.z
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
            if (active() && (joined == null || grid != joined.get())) {
                if (phase == Phase.CRAFTING && link != null && link.isCanceled() && cancelled != 0) {
                    cancelledByNetwork();
                    return;
                }
                join(grid, now);
            }
            ISecurityGrid security = security(node, grid);
            if (active()) {
                if (security == null || player == null && playerId < 0) {
                    if (now > deadline) reject("order_lost");
                    else if (phase == Phase.DONE && dock != null) {
                        paused = "station_wait";
                        retryBuild = now + RETRY_TICKS;
                    }
                    return;
                }
                if (!permitted(security, dock == null ? player : null)) reject(ProjectorNetwork.NO_PERMISSION);
            }
            if (!holding() && !returning.isEmpty() && now >= nextReturn) {
                returnReason = security == null || networkFailed ? ProjectorNetwork.OFFLINE
                    : allows(security, player, SecurityPermissions.INJECT) ? null : "order_return_permission";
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

        // SecurityCache temporarily grants every permission during network startup and power loss.
        private static ISecurityGrid security(IGridNode node, IGrid grid) {
            if (grid == null || !node.isActive()) return null;
            ISecurityGrid security = grid.getCache(ISecurityGrid.class);
            return security.isAvailable() ? security : null;
        }

        private boolean allows(ISecurityGrid security, EntityPlayerMP player, SecurityPermissions permission) {
            return player != null ? security.hasPermission(player, permission)
                : playerId >= 0 && security.hasPermission(playerId, permission);
        }

        private boolean permitted(ISecurityGrid security, EntityPlayerMP player) {
            return allows(security, player, SecurityPermissions.CRAFT)
                && allows(security, player, SecurityPermissions.EXTRACT)
                && allows(security, player, SecurityPermissions.INJECT);
        }

        private void join(IGrid grid, long now) {
            joined = grid == null ? NOWHERE : new WeakReference<>(grid);
            if (phase != Phase.DONE || deadline == 0) deadline = now + WAIT_TICKS;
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
            return link.key() == key;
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

        private void calculate(IGrid grid, IGridNode node, EntityPlayerMP player, long now, long workUntil) {
            if (now < nextTry) return;
            BaseActionSource source = source(player);
            if (pattern == null) {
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
            if (error == null || error.trim().isEmpty()) cancelledByNetwork();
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
            if (job instanceof Future<?> future && future.isCancelled()) {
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
                phase(Phase.CRAFTING);
                save();
                tell("craft_submitted", pattern.getCondensedInputs().length);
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
                cpu = new WeakReference<>(cpuOf(grid.<ICraftingGrid>getCache(ICraftingGrid.class).getCpus()));
                nextCpuCheck = now + CANCEL_TICKS;
            }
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
                : !leftOnPurpose(last, grid) && !crafting.getCpus().contains(last);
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

        private void pause(String reason) {
            phase(Phase.DONE);
            feeding = null;
            paused = reason;
            retryBuild = worldTime() + RETRY_TICKS;
            save();
        }

        private boolean inRange(TileEntityProjectorStation station) {
            if (station.getWorldObj().provider.dimensionId != plan.dimension) return false;
            int range = MachineConfig.projector.buildRange;
            if (range <= 0 || bounds == null) return true;
            return ProjectorServer.distanceSq(station.xCoord + 0.5, station.yCoord + 0.5, station.zCoord + 0.5,
                plan.x + bounds[0], plan.y + bounds[1], plan.z + bounds[2], plan.x + bounds[3], plan.y + bounds[4],
                plan.z + bounds[5]) <= (double) range * range;
        }

        private boolean move(TileEntityProjectorStation station, boolean automatic) {
            if (!inRange(station) || dock.id() == station.stationId())
                return false;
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
            List<TileEntityProjectorStation> candidates = new ArrayList<>();
            for (IGridNode node : grid.getMachines(TileEntityProjectorStation.class)) {
                if (!node.isActive() || node.getPlayerID() != playerId
                    || !(node.getMachine() instanceof TileEntityProjectorStation station)
                    || station.stationId() == dock.id() || station.getWorldObj().provider.dimensionId != plan.dimension)
                    continue;
                candidates.add(station);
            }
            candidates.sort(Comparator.comparingDouble(station -> station.getDistanceFrom(
                plan.x + 0.5, plan.y + 0.5, plan.z + 0.5)));
            for (TileEntityProjectorStation station : candidates) {
                WorldServer world = Dock.of(station).online(plan.dimension, grid);
                if (world != null && move(station, true)) return world;
            }
            return null;
        }

        private void startStation(IGrid grid, long now) {
            if (!MachineConfig.projector.buildEnabled) {
                reject("disabled");
                return;
            }
            boolean loaded = stationChunks == null || stationChunks.ready(owner);
            WorldServer world = loaded ? dock.online(plan.dimension, grid) : null;
            if (world == null && controls.failover()) world = fallback(grid);
            if (world == null) {
                paused = loaded ? "station_wait" : "station_su_wait";
                retryBuild = now + RETRY_TICKS;
                return;
            }
            // Probe one shortage before requesting site tickets and resurveying a large structure.
            // Periodically resurvey even without stock, since another builder may have filled those cells.
            if (shortage != null && now < rescanAt
                && ProjectorNetwork.stored(grid, source(null), shortage) < shortage.stackSize) {
                paused = "station_short";
                retryBuild = now + RETRY_TICKS;
                return;
            }
            if (ProjectorServer.busy(owner) || !ProjectorServer.BUILDS.pass(owner)) return;
            shortage = null;
            if (!plan.isPlaced() || !ProjectorMachines.isSupported(plan.machine)
                || !ProjectorMachines.validFacings(plan.machine).test(plan.facing)) {
                reject("not_placed");
                return;
            }
            StationOperator operator = new StationOperator(world, new GameProfile(owner, ownerName), dock, stationChunks);
            feeding = StationOperator.tool(key, taskId);
            ProjectorPreparation.delegate(operator, plan, feeding);
            phase(Phase.BUILDING);
            paused = null;
            save();
        }

        private void complete(EntityPlayerMP player, IGrid grid, long now) {
            if (!build) {
                String reason = partial ? "craft_partial" : "craft_finished";
                tell(reason);
                close(partial ? Result.PARTIAL : Result.SUCCESS, reason);
                return;
            }
            if (now > deadline) {
                tell("order_expired");
                close(Result.EXPIRED, "order_expired");
                return;
            }
            if (dock != null) {
                startStation(grid, now);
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
            if (bound != null && bound != key) return false;
            ProjectorPlan held = ProjectorPlan.read(stack);
            return held.isPlaced() && matches(held);
        }

        private void finish(long now) {
            phase(Phase.DONE);
            deadline = now + WAIT_TICKS;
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
            controls.describe(receipt);
            receipt.removeTag("Suspended");
            receipt.removeTag("PauseUntil");
            receipt.setLong("Elapsed", started < 0 ? -1 : Math.max(0, now - started));
            NBTTagCompound settled = receipt;
            receipt = null;
            data.remember(settled);
            if (!controls.subscribed()) return;
            EntityPlayerMP player = ProjectorServer.playerOf(owner);
            if (player == null) settled.setBoolean("Unseen", true);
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
            if (node != null && node.getGrid() == grid)
                grid.postEvent(new MENetworkCraftingPatternChange(this, node));
        }

        private void provide(IGrid grid, ICraftingProviderHelper helper) {
            if (pattern == null || !ordering()) return;
            IGridNode node = getActionableNode();
            if (node == null || node.getGrid() != grid) return;
            provideCrafting(helper);
            published = new WeakReference<>(grid);
        }

        @Override
        public void provideCrafting(ICraftingProviderHelper helper) {
            helper.addCraftingOption(this, pattern);
        }

        @Override
        public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
            if (phase != Phase.CRAFTING || link == null || link.isCanceled() || link.isDone()
                || !pattern.equals(details)) return false;
            IGridNode node = getActionableNode();
            IGrid grid = joined.get();
            if (grid == null || node == null || node.getGrid() != grid) return false;
            ISecurityGrid security = security(node, grid);
            if (security == null || !permitted(security, dock == null ? ProjectorServer.playerOf(owner) : null)) return false;
            for (int slot = 0; slot < table.getSizeInventory(); slot++) {
                ItemStack stack = table.getStackInSlot(slot);
                if (stack == null || stack.stackSize <= 0) continue;
                returning.addLast(stack.copy());
                heldCounts = null;
                handed.add(Choice.idOf(stack));
            }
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
            IActionHost host = ProjectorNetwork.host(key);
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
            if (order.key != network || order.dock == null || order.dock.id() != station
                || !admin && !order.owner.equals(viewer) || !order.active() && order.returning.isEmpty()) continue;
            String state = order.loadState();
            tag.setInteger(state, tag.getInteger(state) + 1);
        }
    }

    static void collect(StationSnapshot snapshot) {
        Saved saved = data();
        if (saved == null) return;
        for (Order order : saved.schedule()) {
            if ((order.active() || !order.returning.isEmpty()) && snapshot.accepts(order.key, order.owner.toString()))
                snapshot.count(order.dock == null ? 0 : order.dock.id(), order.loadState());
        }
        for (Order order : saved.schedule()) {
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
            for (Order order : data.orders.values()) if (order.owner.equals(owner) && order.active()) ids.add(order.taskId);
        }
        return ids.toLongArray();
    }

    public static ProjectorSupply.Reserve feeding(EntityPlayerMP player, ItemStack projector) {
        return building(player.getUniqueID(), projector);
    }

    private static Order building(UUID owner, ItemStack projector) {
        Order order = data == null ? null : data.orders.get(ProjectorServer.taskId(projector));
        return order != null && order.owner.equals(owner) && order.phase == Phase.BUILDING && order.feeding == projector ? order : null;
    }

    static String buildAccess(ItemStack tool, EntityPlayerMP player) {
        Order order = building(player.getUniqueID(), tool);
        if (order == null) return "order_stale";
        IGridNode node = order.getActionableNode();
        ISecurityGrid security = node == null ? null : Order.security(node, node.getGrid());
        if (order.dock != null) {
            if (!MachineConfig.projector.buildEnabled) return "disabled";
            if (order.stationChunks != null && !order.stationChunks.ready(order.owner)) return "station_su_wait";
            if (security == null || order.dock.online(order.plan.dimension, node.getGrid()) != player.worldObj)
                return "station_wait";
            return order.permitted(security, null) ? null : ProjectorNetwork.NO_PERMISSION;
        }
        if (security == null) return ProjectorNetwork.OFFLINE;
        return order.permitted(security, player) ? null : ProjectorNetwork.NO_PERMISSION;
    }

    private static boolean waitingForStation(String reason) {
        return "station_wait".equals(reason) || "station_su_wait".equals(reason) || "site_busy".equals(reason);
    }

    static void preparationEnded(ProjectorPreparation preparation, boolean cancelled, String reason, Object... args) {
        Order order = building(preparation.owner, preparation.projector);
        if (order == null) return;
        if (order.controls.suspended() && cancelled) {
            order.pause("station_paused");
            return;
        }
        if (order.dock != null && !cancelled && (waitingForStation(reason) || "station_short".equals(reason))) {
            if ("station_short".equals(reason)) {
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
            bounds = site == null ? null : ProjectorPlan.stackedBounds(site.structure.worldBounds(site.facing), site.offsets);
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
            if (order == null) order = new Order(owner, link.key(), location, task, plan.copy(), build);
            if (order.key != link.key()) {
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
            int wanted = need.stackSize - supply.carried(need, need.stackSize);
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

    static boolean delegate(EntityPlayerMP player, TileEntityProjectorStation station, long key, long task,
        boolean loadStation) {
        Order order = orderOf(player.getUniqueID(), task);
        if (order == null || order.taskId != task || order.key != key || !order.canDelegate()
            || !order.inRange(station) || !MachineConfig.projector.buildEnabled) return false;
        IGridNode node = order.getActionableNode();
        ISecurityGrid security = node == null ? null : Order.security(node, node.getGrid());
        if (security == null || !order.permitted(security, null)) return false;
        ProjectorServer.writePlans(player);
        if (order.locate(player) == Integer.MIN_VALUE) return false;
        if (loadStation) {
            order.stationChunks = StationChunks.acquire(station, player);
            if (order.stationChunks == null) return false;
        }
        order.dock = Dock.of(station);
        order.controls.event(loadStation ? "DELEGATE_SU" : "DELEGATE");
        station.markDirty();
        save();
        order.tell("station_accepted");
        return true;
    }

    static boolean manage(EntityPlayerMP player, TileEntityProjectorStation station, long network, long task,
        Action action, String target) {
        Order order = orderOf(player.getUniqueID(), task);
        if (order == null || order.key != network || !order.active()) return false;
        if (action == Action.CANCEL) return cancel(player, order, true);
        StationControls controls = order.controls;
        boolean building = order.phase == Phase.BUILDING;
        switch (action) {
            case MOVE -> {
                if (order.dock == null || building) return false;
                IGridNode node = order.getActionableNode();
                ISecurityGrid security = node == null ? null : Order.security(node, node.getGrid());
                return security != null && order.permitted(security, null) && order.move(station, false);
            }
            case FAILOVER -> {
                if (order.dock == null) return false;
            }
            case PAUSE -> {
                if (controls.suspended() || building && (order.dock == null
                    || order.feeding != ProjectorServer.workingTool(order.owner))) return false;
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
            controls.stage("PAUSED", worldTime());
            if (building) ProjectorBuilder.cancel(player);
            else if (order.phase == Phase.CALCULATING || order.phase == Phase.WAITING) {
                order.dropJob();
                order.phase(Phase.PLANNED);
            }
        }
        if (action == Action.RESUME) {
            controls.stage(order.phase.name(), worldTime());
            order.paused = null;
            if (order.phase == Phase.DONE) order.deadline = worldTime() + WAIT_TICKS;
            order.retryBuild = 0;
        }
        if (order.phase == Phase.WAITING) order.nextTry = 0;
        save();
        return true;
    }

    static boolean cancelOwned(EntityPlayerMP player, long network, long task) {
        Order order = orderOf(player.getUniqueID(), task);
        return order != null && task != 0 && order.taskId == task && order.key == network && cancel(player, order, true);
    }

    public static boolean cancel(EntityPlayerMP player, boolean tell) {
        long[] ids = tasks(player.getUniqueID());
        return ids.length == 1 && cancel(player, ids[0], tell);
    }

    static boolean cancel(EntityPlayerMP player, long task, boolean tell) {
        return cancel(player, orderOf(player.getUniqueID(), task), tell);
    }

    private static boolean cancel(EntityPlayerMP player, Order order, boolean tell) {
        if (order == null || !order.active()) return false;
        if (order.phase == Phase.BUILDING) {
            if (order.feeding == null || order.feeding != ProjectorServer.workingTool(order.owner)) return false;
            order.controls.event("CANCEL");
            return ProjectorBuilder.cancel(player);
        }
        order.controls.event("CANCEL");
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
        String id = owner.toString();
        for (NBTTagCompound receipt : saved.history) {
            if (!receipt.getBoolean("Unseen") || !id.equals(receipt.getString("Owner"))) continue;
            ScienceNotLeisure.network.sendTo(new StationNoticePacket(receipt), player);
            receipt.removeTag("Unseen");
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
