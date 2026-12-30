package com.science.gtnl.common.projector;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.io.ByteStreams;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation.State;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.StationControls.Action;
import com.science.gtnl.compat.serverutilities.StationChunks;
import com.science.gtnl.config.MachineConfig;
import com.science.gtnl.loader.BlockLoader;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.security.IActionHost;

public class StationSnapshot {

    private static final int MAX_CPUS = 32, MAX_ORDERS = 32, MAX_HISTORY = 24, MAX_ITEMS = 48;
    private static final int MAX_PLAN_BYTES = 8192;
    private final NBTTagCompound root;
    private final NBTTagList orders = new NBTTagList(), history = new NBTTagList(), cpus = new NBTTagList();
    private static final Map<IGrid, Processors> GRIDS = new IdentityHashMap<>();
    private final Processors processors;
    private final long[] assignments;
    private final Map<String, String> online = new HashMap<>();
    private final long network;
    private final String viewer;
    private final boolean admin;
    private boolean canDelegate;
    private int pending;
    private final NBTTagCompound dock;
    // Separate budgets keep a large plan from pushing CPU and history rows out of the packet.
    private int orderBytes = 65_536, historyBytes = 32_768;

    private StationSnapshot(NBTTagCompound root, Access access, EntityPlayerMP viewer,
        TileEntityProjectorStation station) {
        this.root = root;
        dock = StationOperator.Dock.of(station)
            .write();
        dock.setInteger("Dimension", station.getWorldObj().provider.dimensionId);
        root.setTag("Dock", dock);
        network = access.key();
        processors = GRIDS.computeIfAbsent(access.grid(), Processors::new);
        assignments = new long[processors.rows.size()];
        this.viewer = viewer.getUniqueID()
            .toString();
        admin = access.admin();
        for (Object entry : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (entry instanceof EntityPlayerMP player) online.put(
                player.getUniqueID()
                    .toString(),
                player.getCommandSenderName());
        }
        root.setBoolean("Allowed", true);
        root.setBoolean("Admin", admin);
        root.setTag("Orders", orders);
        root.setTag("History", history);
        root.setTag("Cpus", cpus);
    }

    private record Access(IGrid grid, long key, long endpoint, boolean admin) {}

    private static Access access(TileEntityProjectorStation station, EntityPlayerMP viewer) {
        State state = station.state();
        if (state != State.ONLINE || station.isInvalid()
            || station.getWorldObj() != viewer.worldObj
            || viewer.worldObj.isRemote
            || !station.getProxy()
                .isReady())
            return null;
        IGridNode node = station.getGridNode(ForgeDirection.UNKNOWN);
        if (node == null || !node.isActive()) return null;
        return access(node.getGrid(), viewer, 0);
    }

    private static Access access(IGrid grid, EntityPlayerMP viewer, long endpoint) {
        if (grid == null) return null;
        ProjectorNetwork.Permissions access = ProjectorNetwork.permissions(grid);
        if (access == null || !access.allows(viewer, -1, SecurityPermissions.CRAFT)) return null;
        if (access.security() == null) {
            IGridNode node = ProjectorNetwork.uniqueNode(grid);
            if (node == null || !node.isActive()) return null;
            boolean owner = node.getPlayerID() == AEApi.instance()
                .registries()
                .players()
                .getID(viewer);
            return new Access(grid, ((TileEntityProjectorStation) node.getMachine()).stationId(), endpoint, owner);
        }
        long key = access.security()
            .getSecurityKey();
        IActionHost host = ProjectorNetwork.host(key);
        IGridNode authority = host == null ? null : host.getGridNode(ForgeDirection.UNKNOWN);
        if (authority == null || !authority.isActive() || authority.getGrid() != grid) return null;
        return new Access(grid, key, endpoint, access.allows(viewer, -1, SecurityPermissions.SECURITY));
    }

    public static class Connection {

        private final TileEntityProjectorStation station;
        private final EntityPlayerMP viewer;
        private final Access access;

        private Connection(TileEntityProjectorStation station, EntityPlayerMP viewer, Access access) {
            this.station = station;
            this.viewer = viewer;
            this.access = access;
        }

        public long id() {
            return station.stationId();
        }

        public long network() {
            return access.key();
        }

        public NBTTagCompound snapshot() {
            return snapshot(-1);
        }

        public NBTTagCompound snapshot(int hostPage) {
            NBTTagCompound root = new NBTTagCompound();
            root.setString("State", State.ONLINE.name());
            root.setLong("DockId", id());
            return capture(station, viewer, root, access, hostPage);
        }

        public NBTTagCompound timings(long task, int page) {
            return ProjectorOrders.timings(task, page, network(), viewer.getUniqueID(), access.admin());
        }

        public boolean delegate(long task, boolean loadStation) {
            return ProjectorOrders.delegate(viewer, station, network(), task, loadStation);
        }

        public boolean manage(long[] tasks, Action action, String target, boolean reclaim) {
            if (action == Action.USE || action == Action.EXCLUDE) {
                ICraftingGrid crafting = access.grid()
                    .getCache(ICraftingGrid.class);
                if (target.isEmpty() || crafting.getCpus()
                    .stream()
                    .noneMatch(cpu -> target.equals(StationControls.identity(cpu)))) return false;
            }
            int applied = 0;
            for (long task : tasks) {
                if (ProjectorOrders.manage(viewer, station, network(), task, action, target, reclaim)) applied++;
            }
            if (tasks.length > 1) ProjectorServer.refuse(viewer, "order_batch", applied, tasks.length - applied);
            return applied == tasks.length;
        }
    }

    public static Connection local(TileEntityProjectorStation station, EntityPlayerMP viewer) {
        if (!station.canUse(viewer) || !BlockLoader.projectorStation.isComplete(station)) return null;
        Access access = access(station, viewer);
        return access == null ? null : new Connection(station, viewer, access);
    }

    // Resolve from the server-side tool on every request. Never switch cabinets within an open window.
    public static Connection connect(EntityPlayerMP viewer, ItemStack tool, long expected) {
        if (tool == null || !viewer.isEntityAlive()) return null;
        ProjectorNetwork.Link link = ProjectorNetwork.of(viewer, tool, SecurityPermissions.CRAFT);
        if (link == null) return null;
        Access access = access(link.grid(), viewer, link.key());
        if (access == null || access.key() != link.network()) return null;
        IGridNode node = ProjectorNetwork.uniqueNode(link.grid());
        if (node == null || !node.isActive()
            || !(node.getMachine() instanceof TileEntityProjectorStation tile)
            || expected != 0 && tile.stationId() != expected
            || tile.isInvalid()
            || tile.state() != State.ONLINE
            || !BlockLoader.projectorStation.isComplete(tile)) return null;
        return new Connection(tile, viewer, access);
    }

    public record Deployment(long task, String reason) {

        public static Deployment refused(String reason) {
            return new Deployment(0, reason);
        }
    }

    public static Deployment deploy(EntityPlayerMP viewer, int location, long expected, boolean loadStation) {
        if (!MachineConfig.projector.buildEnabled) return Deployment.refused("disabled");
        if (!ProjectorServer.BUILDS.pass(viewer.getUniqueID())) return Deployment.refused("too_soon");
        ProjectorServer.writePlans(viewer);
        ItemStack tool = ProjectorServer.projectorAt(viewer, location);
        Connection current = connect(viewer, tool, expected);
        if (current == null || expected == 0) return Deployment.refused("station_refused");
        return ProjectorOrders
            .deploy(viewer, tool, location, current.station, current.network(), current.access.endpoint(), loadStation);
    }

    public static boolean delegate(TileEntityProjectorStation station, EntityPlayerMP viewer, long task) {
        return delegate(station, viewer, task, false);
    }

    public static boolean delegate(TileEntityProjectorStation station, EntityPlayerMP viewer, long task,
        boolean loadStation) {
        Connection current = local(station, viewer);
        return current != null && current.delegate(task, loadStation);
    }

    public static boolean cancel(TileEntityProjectorStation station, EntityPlayerMP viewer, long task) {
        return manage(station, viewer, new long[] { task }, Action.CANCEL, "");
    }

    public static boolean manage(TileEntityProjectorStation station, EntityPlayerMP viewer, long[] tasks, Action action,
        String target) {
        Connection current = local(station, viewer);
        return current != null && current.manage(tasks, action, target, true);
    }

    public static NBTTagCompound remote(EntityPlayerMP viewer, ItemStack tool) {
        Connection current = connect(viewer, tool, 0);
        if (current == null) return new NBTTagCompound();
        NBTTagCompound root = current.snapshot();
        root.setBoolean("Remote", true);
        return root;
    }

    public static void describeLoad(TileEntityProjectorStation station, EntityPlayerMP viewer, NBTTagCompound tag) {
        Access access = access(station, viewer);
        if (access != null)
            ProjectorOrders.load(station.stationId(), access.key(), viewer.getUniqueID(), access.admin(), tag);
    }

    public static NBTTagCompound capture(TileEntityProjectorStation station, EntityPlayerMP viewer) {
        return capture(station, viewer, -1);
    }

    public static NBTTagCompound capture(TileEntityProjectorStation station, EntityPlayerMP viewer, int hostPage) {
        NBTTagCompound root = new NBTTagCompound();
        root.setString(
            "State",
            station.state()
                .name());
        Access access = access(station, viewer);
        if (access == null) return root;
        root.setLong("DockId", station.stationId());
        return capture(station, viewer, root, access, hostPage);
    }

    private static NBTTagCompound capture(TileEntityProjectorStation station, EntityPlayerMP viewer,
        NBTTagCompound root, Access access, int hostPage) {
        StationSnapshot snapshot = new StationSnapshot(root, access, viewer, station);
        root.setInteger("PersonalLimit", MachineConfig.projector.ordersPerPlayer);
        root.setInteger("SharedLimit", MachineConfig.projector.ordersPerNetwork);
        ProjectorOrders.collect(snapshot, access.key());
        snapshot.addCpus();
        if (hostPage >= 0) snapshot.processors.addHosts(root, hostPage);
        // A clock update must not resend every order, plan and material list.
        if (snapshot.orders.tagCount() > 0) {
            root.setLong("Time", ProjectorOrders.worldTime());
            if (snapshot.canDelegate) root.setString("SU", StationChunks.status(station, viewer));
        }
        return root;
    }

    boolean accepts(long key, String owner) {
        return key == network && (admin || viewer.equals(owner));
    }

    // The server thread shares only public CPU data, never task IDs, permissions or player-specific rows.
    static void clearProcessors() {
        if (!GRIDS.isEmpty()) GRIDS.clear();
    }

    private static class Processors {

        private final Map<ICraftingCPU, Integer> slots = new IdentityHashMap<>();
        private final List<NBTTagCompound> rows = new ArrayList<>();
        private final Iterable<ICraftingCPU> processors;
        private List<Map.Entry<String, ICraftingCPU>> hosts;
        private int total, busy;

        private Processors(IGrid grid) {
            ICraftingGrid crafting = grid.getCache(ICraftingGrid.class);
            processors = crafting.getCpus();
            Map<String, Integer> instances = new HashMap<>();
            int bytes = 8192;
            for (ICraftingCPU cpu : processors) {
                total++;
                boolean active = cpu.isBusy();
                if (active) busy++;
                if (rows.size() >= MAX_CPUS || bytes <= 0) continue;
                NBTTagCompound row = new NBTTagCompound();
                String identity = StationControls.identity(cpu);
                row.setString("Identity", identity);
                row.setInteger("Instance", instances.merge(identity, 1, Integer::sum));
                name(row, cpu);
                row.setBoolean("Busy", active);
                row.setLong("Bytes", cpu.getAvailableStorage());
                row.setInteger("CoProcessors", cpu.getCoProcessors());
                row.setLong("Task", 0);
                row.setInteger("Progress", active ? progress(cpu) : -1);
                bytes -= size(row);
                if (bytes < 0) continue;
                slots.put(cpu, rows.size());
                rows.add(row);
            }
        }

        private static void name(NBTTagCompound row, ICraftingCPU cpu) {
            String name = cpu.getName();
            if (name != null) row.setString("Name", name.substring(0, Math.min(48, name.length())));
        }

        // Only policy viewers need the complete host index. One quantum host can own many monitoring rows.
        private void addHosts(NBTTagCompound root, int requested) {
            if (hosts == null) {
                Map<String, ICraftingCPU> unique = new TreeMap<>();
                for (ICraftingCPU cpu : processors) {
                    String identity = StationControls.identity(cpu);
                    if (!identity.isEmpty()) unique.putIfAbsent(identity, cpu);
                }
                hosts = new ArrayList<>(unique.entrySet());
            }
            int pages = Math.max(1, (hosts.size() + MAX_CPUS - 1) / MAX_CPUS);
            int page = Math.min(requested, pages - 1);
            int end = Math.min(hosts.size(), (page + 1) * MAX_CPUS);
            NBTTagList entries = new NBTTagList();
            for (int i = page * MAX_CPUS; i < end; i++) {
                var host = hosts.get(i);
                NBTTagCompound row = new NBTTagCompound();
                row.setString("Identity", host.getKey());
                name(row, host.getValue());
                entries.appendTag(row);
            }
            root.setInteger("HostPage", page);
            root.setInteger("HostPages", pages);
            root.setTag("Hosts", entries);
        }
    }

    private void addCpus() {
        for (int i = 0; i < assignments.length; i++) {
            NBTTagCompound row = processors.rows.get(i);
            if (assignments[i] != 0) {
                row = (NBTTagCompound) row.copy();
                row.setLong("Task", assignments[i]);
            }
            cpus.appendTag(row);
        }
        root.setInteger("CpuTotal", processors.total);
        root.setInteger("CpuBusy", processors.busy);
        if (processors.total > cpus.tagCount()) root.setBoolean("Truncated", true);
    }

    private static int progress(ICraftingCPU cpu) {
        long count = cpu.getStartItemCount();
        if (count <= 0) return -1;
        long remaining = Math.max(0L, Math.min(count, cpu.getRemainingItemCount()));
        return (int) (100.0 * (count - remaining) / count);
    }

    private void identify(NBTTagCompound row) {
        String owner = row.getString("Owner");
        if (viewer.equals(owner)) row.setBoolean("Self", true);
        String name = online.get(owner);
        row.setBoolean("Online", name != null);
        if (name != null) row.setString("Name", name);
        row.setInteger("Cpu", -1);
        if (!row.hasKey("Progress")) row.setInteger("Progress", -1);
    }

    public record Preview(NBTTagCompound tag, int bytes) {

        static Preview of(ProjectorPlan plan) {
            NBTTagCompound tag = plan.writeToNBT();
            int bytes = size(tag);
            return bytes <= MAX_PLAN_BYTES ? new Preview(tag, bytes) : new Preview(new NBTTagCompound(), 0);
        }
    }

    void count(long dockId, String state) {
        pending++;
        if (dockId == dock.getLong("Id")) dock.setInteger(state, dock.getInteger(state) + 1);
    }

    boolean hasOrderSpace() {
        if (orders.tagCount() < MAX_ORDERS && orderBytes > 0) return true;
        root.setBoolean("Truncated", true);
        return false;
    }

    void addOrder(NBTTagCompound row, ICraftingCPU cpu, Preview preview, List<ItemStack> targets,
        ProjectorSupply.Reserve reserve) {
        identify(row);
        if (!row.getBoolean("Self")) {
            row.removeTag("Cancellable");
            row.removeTag("CanDelegate");
            row.removeTag("CanMove");
            row.removeTag("CanChooseCpu");
        }
        Integer slot = processors.slots.get(cpu);
        if (slot != null) {
            NBTTagCompound processor = processors.rows.get(slot);
            row.setInteger("Cpu", slot);
            row.setInteger("Progress", processor.getInteger("Progress"));
        }
        NBTTagList items = new NBTTagList();
        row.setTag("Items", items);
        // Keep room for truncation flags and optional tag names.
        int rowBytes = size(row);
        // Reserve a summary for later rows even if the first order has a very large material list.
        int budget = Math.min(12_288, orderBytes / Math.min(MAX_ORDERS - orders.tagCount(), pending--) - 48);
        if (rowBytes > budget && row.hasKey("Events")) {
            row.removeTag("Events");
            row.setBoolean("EventsClipped", true);
            row.setBoolean("Truncated", true);
            rowBytes = size(row);
        }
        if (rowBytes > budget) {
            row.removeTag("Times");
            rowBytes = size(row);
            budget = rowBytes;
            if (budget > orderBytes - 48) {
                root.setBoolean("Truncated", true);
                return;
            }
        }
        int available = budget - rowBytes;
        if (preview.bytes() > 0 && preview.bytes() <= available) {
            row.setTag("Plan", preview.tag());
            available -= preview.bytes();
        } else row.setBoolean("Truncated", true);
        for (ItemStack stack : targets) {
            if (items.tagCount() == MAX_ITEMS || available < 128) break;
            NBTTagCompound item = new NBTTagCompound();
            item.setTag(
                "Stack",
                ProjectorBlocks.single(stack, 1)
                    .writeToNBT(new NBTTagCompound()));
            item.setInteger("Count", stack.stackSize);
            item.setInteger("Held", reserve.held(Choice.idOf(stack)));
            int itemBytes = size(item);
            if (itemBytes > available) break;
            available -= itemBytes;
            items.appendTag(item);
        }
        if (items.tagCount() < targets.size()) {
            row.setBoolean("ItemsTruncated", true);
            row.setBoolean("Truncated", true);
        }
        orderBytes -= budget - available + 48;
        if (slot != null) assignments[slot] = row.getLong("Task");
        canDelegate |= row.getBoolean("CanDelegate");
        orders.appendTag(row);
    }

    void addHistory(NBTTagCompound stored) {
        if (history.tagCount() >= MAX_HISTORY || historyBytes <= 0) {
            root.setBoolean("Truncated", true);
            return;
        }
        // Receipts are immutable after settlement. Never copy or serialize per-material data for list viewers.
        NBTTagCompound row = new NBTTagCompound();
        for (String key : stored.func_150296_c()) {
            if (!key.equals(StationTimings.DATA) && !key.equals("Network") && !key.equals("Unseen"))
                row.setTag(key, stored.getTag(key));
        }
        identify(row);
        historyBytes -= size(row);
        if (historyBytes >= 0) history.appendTag(row);
        else root.setBoolean("Truncated", true);
    }

    private static int size(NBTTagCompound tag) {
        DataOutputStream out = new DataOutputStream(ByteStreams.nullOutputStream());
        try {
            CompressedStreamTools.write(tag, out);
            return out.size();
        } catch (IOException invalid) {
            return Integer.MAX_VALUE;
        }
    }
}
