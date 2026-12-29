package com.science.gtnl.common.projector;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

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
import com.science.gtnl.compat.serverutilities.StationChunks;
import com.science.gtnl.loader.BlockLoader;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.me.cache.SecurityCache;

public class StationSnapshot {

    private static final int MAX_CPUS = 32, MAX_ORDERS = 32, MAX_HISTORY = 24, MAX_ITEMS = 48;
    private static final int MAX_PLAN_BYTES = 8192;
    private final NBTTagCompound root;
    private final NBTTagList orders = new NBTTagList(), history = new NBTTagList(), cpus = new NBTTagList();
    private final Map<ICraftingCPU, Integer> slots = new IdentityHashMap<>();
    private final Map<String, String> online = new HashMap<>();
    private final long network;
    private final String viewer;
    private final boolean admin;
    private boolean canDelegate;
    // Separate budgets keep a large plan from pushing CPU and history rows out of the packet.
    private int cpuBytes = 4096, orderBytes = 16_384, historyBytes = 7168;

    private StationSnapshot(NBTTagCompound root, long network, EntityPlayerMP viewer, boolean admin) {
        this.root = root;
        this.network = network;
        this.viewer = viewer.getUniqueID()
            .toString();
        this.admin = admin;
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

    private record Access(IGrid grid, long key, boolean admin) {}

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
        IGrid grid = node.getGrid();
        if (grid == null) return null;
        // AE grants fallback permissions during startup and power loss. Require the actual security provider.
        ISecurityGrid security = grid.getCache(ISecurityGrid.class);
        if (!(security instanceof SecurityCache cache) || !security.isAvailable()
            || !security.hasPermission(viewer, SecurityPermissions.CRAFT)) return null;
        long key = cache.getSecurityKey();
        IActionHost host = ProjectorNetwork.host(key);
        IGridNode authority = host == null ? null : host.getGridNode(ForgeDirection.UNKNOWN);
        if (authority == null || !authority.isActive() || authority.getGrid() != grid) return null;
        boolean admin = security.hasPermission(viewer, SecurityPermissions.SECURITY);
        return new Access(grid, key, admin);
    }

    public static boolean delegate(TileEntityProjectorStation station, EntityPlayerMP viewer, long task) {
        return delegate(station, viewer, task, false);
    }

    public static boolean delegate(TileEntityProjectorStation station, EntityPlayerMP viewer, long task,
        boolean loadStation) {
        if (!station.canUse(viewer) || !BlockLoader.projectorStation.isComplete(station)) return false;
        Access access = access(station, viewer);
        return access != null && ProjectorOrders.delegate(viewer, station, access.key(), task, loadStation);
    }

    public static boolean cancel(TileEntityProjectorStation station, EntityPlayerMP viewer, long task) {
        if (!station.canUse(viewer) || !BlockLoader.projectorStation.isComplete(station)) return false;
        Access access = access(station, viewer);
        return access != null && ProjectorOrders.cancelOwned(viewer, access.key(), task);
    }

    public static NBTTagCompound capture(TileEntityProjectorStation station, EntityPlayerMP viewer) {
        NBTTagCompound root = new NBTTagCompound();
        root.setString("State", station.state().name());
        Access access = access(station, viewer);
        if (access == null) return root;
        StationSnapshot snapshot = new StationSnapshot(root, access.key(), viewer, access.admin());
        snapshot.addCpus(access.grid().getCache(ICraftingGrid.class));
        ProjectorOrders.collect(snapshot);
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

    private void addCpus(ICraftingGrid grid) {
        int total = 0, busy = 0;
        for (ICraftingCPU cpu : grid.getCpus()) {
            total++;
            boolean active = cpu.isBusy();
            if (active) busy++;
            if (cpus.tagCount() >= MAX_CPUS || cpuBytes <= 0) continue;
            NBTTagCompound row = new NBTTagCompound();
            String name = cpu.getName();
            if (name != null) row.setString("Name", name.substring(0, Math.min(48, name.length())));
            row.setBoolean("Busy", active);
            row.setLong("Bytes", cpu.getAvailableStorage());
            row.setInteger("CoProcessors", cpu.getCoProcessors());
            row.setLong("Task", 0);
            row.setInteger("Progress", active ? progress(cpu) : -1);
            cpuBytes -= size(row);
            if (cpuBytes < 0) continue;
            slots.put(cpu, cpus.tagCount());
            cpus.appendTag(row);
        }
        root.setInteger("CpuTotal", total);
        root.setInteger("CpuBusy", busy);
        if (total > cpus.tagCount()) root.setBoolean("Truncated", true);
    }

    private static int progress(ICraftingCPU cpu) {
        long count = cpu.getStartItemCount();
        if (count <= 0) return -1;
        long remaining = Math.max(0L, Math.min(count, cpu.getRemainingItemCount()));
        return (int) (100.0 * (count - remaining) / count);
    }

    private void identify(NBTTagCompound row) {
        String name = online.get(row.getString("Owner"));
        row.setBoolean("Online", name != null);
        if (name != null) row.setString("Name", name);
        row.setInteger("Cpu", -1);
        if (!row.hasKey("Progress")) row.setInteger("Progress", -1);
    }

    static NBTTagCompound preview(ProjectorPlan plan) {
        NBTTagCompound tag = plan.writeToNBT();
        return size(tag) <= MAX_PLAN_BYTES ? tag : new NBTTagCompound();
    }

    boolean hasOrderSpace() {
        if (orders.tagCount() < MAX_ORDERS && orderBytes > 0) return true;
        root.setBoolean("Truncated", true);
        return false;
    }

    void addOrder(NBTTagCompound row, ICraftingCPU cpu, NBTTagCompound plan, List<ItemStack> targets,
        ProjectorSupply.Reserve reserve) {
        identify(row);
        if (!viewer.equals(row.getString("Owner"))) {
            row.removeTag("Cancellable");
            row.removeTag("CanDelegate");
        }
        Integer slot = slots.get(cpu);
        if (slot != null) {
            NBTTagCompound processor = cpus.getCompoundTagAt(slot);
            row.setInteger("Cpu", slot);
            row.setInteger("Progress", processor.getInteger("Progress"));
        }
        NBTTagList items = new NBTTagList();
        row.setTag("Items", items);
        // Keep room for truncation flags and optional tag names.
        int rowBytes = size(row);
        int budget = orderBytes - 48;
        if (rowBytes > budget) {
            orderBytes = 0;
            root.setBoolean("Truncated", true);
            return;
        }
        int available = budget - rowBytes;
        int planBytes = size(plan);
        if (!plan.hasNoTags() && planBytes <= available) {
            row.setTag("Plan", plan);
            available -= planBytes;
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
        orderBytes = available;
        if (slot != null) cpus.getCompoundTagAt(slot)
            .setLong("Task", row.getLong("Task"));
        canDelegate |= row.getBoolean("CanDelegate");
        orders.appendTag(row);
    }

    void addHistory(NBTTagCompound stored) {
        if (history.tagCount() >= MAX_HISTORY || historyBytes <= 0) {
            root.setBoolean("Truncated", true);
            return;
        }
        NBTTagCompound row = (NBTTagCompound) stored.copy();
        row.removeTag("Network");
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
