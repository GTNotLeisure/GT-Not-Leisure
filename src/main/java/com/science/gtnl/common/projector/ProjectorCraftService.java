package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.collect.ImmutableSet;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorNetwork.Bound;
import com.science.gtnl.common.projector.ProjectorNetwork.ConnectResult;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.helpers.PatternHelper;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;

// Bundles a projector material request into a single virtual AE2 processing pattern (pseudo-pattern), calculates and
// submits it as one crafting job on the projector's bound ME network, and returns all crafted ingredients straight back
// into ME storage once the crafting CPU pushes the pattern.
public class ProjectorCraftService {

    private static final int MAX_REPORTED_ERRORS = 16;
    private static final int PATTERN_WAIT_TICKS = 100;
    private static final int RETURN_RETRY_TICKS = 20;
    private static final Map<IGrid, GridOrders> GRIDS = new IdentityHashMap<>();

    private static class GridOrders {

        private final List<Order> orders = new ArrayList<>();
        private Order changed;

        private void publish(ICraftingProviderHelper helper) {
            changed = null;
            for (Order order : orders) order.provideCrafting(helper);
        }

        private void tick() {
            Iterator<Order> iterator = orders.iterator();
            while (iterator.hasNext()) {
                Order order = iterator.next();
                if (!order.published && !order.finished && order.waitTicks == 0) changed = order;
                boolean remove = completed(order);
                if (remove) iterator.remove();
                if (order.published && (remove || order.finished)) {
                    order.published = false;
                    changed = order;
                }
            }

            // One event rebuilds every pattern in this grid. An external rebuild may already have published our
            // changes.
            if (changed != null) {
                Order provider = changed;
                changed = null;
                provider.grid.postEvent(new MENetworkCraftingPatternChange(provider, provider.node));
            }
        }
    }

    private static class Order implements ICraftingProvider, ICraftingRequester {

        final UUID owner;
        final String name;
        final int materialCount;
        final World world;
        final IGrid grid;
        final IGridNode node;
        final PlayerSource source;
        final ItemStack icon;
        final IAEItemStack target;
        final PatternHelper pattern;
        final List<IAEItemStack> pendingReturn = new ArrayList<>();
        boolean published;
        Future<ICraftingJob> job;
        ICraftingLink link;
        boolean finished;
        int waitTicks;

        Order(UUID owner, String name, int materialCount, World world, Bound bound, ItemStack icon, ItemStack marker,
            PatternHelper pattern) {
            this.owner = owner;
            this.name = name;
            this.materialCount = materialCount;
            this.world = world;
            this.grid = bound.grid();
            this.node = bound.node();
            this.source = bound.source();
            this.icon = icon;
            this.target = AEItemStack.create(marker);
            this.pattern = pattern;
        }

        @Override
        public void provideCrafting(ICraftingProviderHelper helper) {
            published = !finished;
            if (!published) return;
            helper.addCraftingOption(this, pattern);
        }

        @Override
        public boolean pushPattern(ICraftingPatternDetails patternDetails, InventoryCrafting table) {
            if (finished || !pattern.equals(patternDetails)) return false;
            IStorageGrid storage = grid.getCache(IStorageGrid.class);
            IMEMonitor<IAEItemStack> inventory = storage.getItemInventory();
            finished = true;
            for (int i = 0; i < table.getSizeInventory(); i++) {
                ItemStack stack = table.getStackInSlot(i);
                if (stack == null || stack.stackSize <= 0) continue;
                IAEItemStack left = inventory.injectItems(AEItemStack.create(stack), Actionable.MODULATE, source);
                if (left != null && left.getStackSize() > 0) pendingReturn.add(left);
            }
            waitTicks = 0;
            return true;
        }

        private boolean returned() {
            if (pendingReturn.isEmpty()) return true;
            if (++waitTicks < RETURN_RETRY_TICKS) return false;
            waitTicks = 0;
            IStorageGrid storage = grid.getCache(IStorageGrid.class);
            IMEMonitor<IAEItemStack> inventory = storage.getItemInventory();
            ListIterator<IAEItemStack> iterator = pendingReturn.listIterator(pendingReturn.size());
            while (iterator.hasPrevious()) {
                IAEItemStack left = inventory.injectItems(iterator.previous(), Actionable.MODULATE, source);
                if (left == null || left.getStackSize() <= 0) iterator.remove();
                else iterator.set(left);
            }
            return pendingReturn.isEmpty();
        }

        @Override
        public boolean isBusy() {
            return finished;
        }

        @Override
        public ItemStack getCrafterIcon() {
            return icon.copy();
        }

        @Override
        public IGridNode getActionableNode() {
            return node;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection dir) {
            return node;
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection dir) {
            return AECableType.NONE;
        }

        @Override
        public void securityBreak() {}

        @Override
        public ImmutableSet<ICraftingLink> getRequestedJobs() {
            return link == null ? ImmutableSet.of() : ImmutableSet.of(link);
        }

        @Override
        public IAEItemStack injectCraftedItems(ICraftingLink link, IAEItemStack items, Actionable mode) {
            return null;
        }

        @Override
        public void jobStateChange(ICraftingLink link) {}
    }

    private ProjectorCraftService() {}

    public static void request(EntityPlayerMP player, int location, boolean full, int[] items, int[] damages,
        int[] counts) {
        if (!player.isEntityAlive()) return;
        if (!ProjectorServer.CRAFTS.take(player)) return;
        ItemStack projector = ProjectorServer.projectorAt(player, location);
        if (projector == null) return;
        ConnectResult connection = ProjectorNetwork.connectBound(
            player,
            projector,
            SecurityPermissions.CRAFT,
            SecurityPermissions.EXTRACT,
            SecurityPermissions.INJECT);
        if (connection.bound() == null) {
            ProjectorServer.refuse(player, connection.errorKey());
            return;
        }
        Bound bound = connection.bound();
        ICraftingGrid crafting = bound.grid()
            .getCache(ICraftingGrid.class);
        if (crafting == null) {
            ProjectorServer.refuse(player, "ae_offline");
            return;
        }

        Map<Long, Long> totals = new LinkedHashMap<>();
        for (int i = 0; i < items.length; i++) {
            Item item = Item.getItemById(items[i]);
            int wanted = Math.max(0, counts[i]);
            if (item == null || wanted == 0) continue;
            long key = ((long) items[i] << 32) | (damages[i] & 0xFFFFFFFFL);
            totals.merge(key, (long) wanted, Long::sum);
        }

        ProjectorSupply supply = new ProjectorSupply(player, bound);
        List<ItemStack> required = new ArrayList<>();
        for (Map.Entry<Long, Long> entry : totals.entrySet()) {
            int itemId = (int) (entry.getKey() >> 32);
            int damage = (int) (long) entry.getKey();
            Item item = Item.getItemById(itemId);
            if (item == null) continue;
            int wanted = (int) Math.min(Integer.MAX_VALUE, entry.getValue());
            if (wanted <= 0) continue;
            int needed = wanted;
            if (!full) {
                int available = supply.stock(new ItemStack(item, 1, damage), wanted);
                needed = wanted - available;
            }
            if (needed > 0) required.add(new ItemStack(item, needed, damage));
        }

        if (required.isEmpty()) {
            ProjectorServer.refuse(player, "craft_nothing_missing");
            return;
        }

        ProjectorPlan plan = ProjectorPlan.read(projector);
        ItemStack controller = plan.hasMachine() ? ProjectorMachines.stackOf(plan.machine) : null;
        String displayName = controller != null ? controller.getDisplayName() : projector.getDisplayName();
        ItemStack marker = (controller != null ? controller : projector).copy();
        marker.stackSize = 1;
        NBTTagCompound markerTag = new NBTTagCompound();
        marker.setTagCompound(markerTag);
        marker.setStackDisplayName(EnumChatFormatting.RESET + displayName);
        UUID orderId = UUID.randomUUID();
        marker.getTagCompound()
            .setString("gtnl_projector_order", orderId.toString());

        ItemStack encoded = buildEncodedPattern(player, marker, required);
        if (encoded == null) {
            ProjectorServer.refuse(player, "craft_error_calc");
            return;
        }

        PatternHelper pattern;
        try {
            pattern = new PatternHelper(encoded, player.worldObj);
        } catch (IllegalStateException | IllegalArgumentException e) {
            ScienceNotLeisure.LOG.warn("Failed to construct projector pseudo-pattern", e);
            ProjectorServer.refuse(player, "craft_error_calc");
            return;
        }

        ItemStack icon = new ItemStack(projector.getItem());
        Order order = new Order(
            player.getUniqueID(),
            displayName,
            required.size(),
            player.worldObj,
            bound,
            icon,
            marker,
            pattern);
        GRIDS.computeIfAbsent(bound.grid(), grid -> new GridOrders()).orders.add(order);
    }

    private static ItemStack buildEncodedPattern(EntityPlayerMP player, ItemStack marker, List<ItemStack> required) {
        ItemStack encoded = AEApi.instance()
            .definitions()
            .items()
            .encodedPattern()
            .maybeStack(1)
            .orNull();
        if (encoded == null) return null;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setBoolean("crafting", false);
        tag.setBoolean("substitute", false);
        tag.setBoolean("beSubstitute", false);
        tag.setString(
            "author",
            player.getGameProfile()
                .getName());
        NBTTagList out = new NBTTagList();
        out.appendTag(Platform.writeItemStackToNBT(marker, new NBTTagCompound()));
        tag.setTag("out", out);
        NBTTagList in = new NBTTagList();
        for (ItemStack stack : required) in.appendTag(Platform.writeItemStackToNBT(stack, new NBTTagCompound()));
        tag.setTag("in", in);
        encoded.setTagCompound(tag);
        return encoded;
    }

    public static void provideCrafting(IGrid grid, ICraftingProviderHelper helper) {
        GridOrders orders = GRIDS.get(grid);
        if (orders != null) orders.publish(helper);
    }

    public static boolean cancel(EntityPlayerMP player) {
        boolean cancelled = false;
        for (GridOrders grid : GRIDS.values()) {
            Iterator<Order> iterator = grid.orders.iterator();
            while (iterator.hasNext()) {
                Order order = iterator.next();
                // Once the CPU has delivered the ingredients, only the storage retry may release them.
                if (order.finished || !order.owner.equals(player.getUniqueID())) continue;
                if (order.link != null) order.link.cancel();
                if (order.job != null) order.job.cancel(true);
                iterator.remove();
                if (order.published) grid.changed = order;
                cancelled = true;
            }
        }
        if (cancelled) player.addChatMessage(new ChatComponentTranslation(ProjectorServer.LANG + "craft_cancelled"));
        return cancelled;
    }

    public static void clear() {
        for (GridOrders grid : GRIDS.values()) {
            for (Order order : grid.orders) {
                if (order.job != null) order.job.cancel(true);
            }
        }
        GRIDS.clear();
    }

    public static void tick() {
        if (GRIDS.isEmpty()) return;
        Iterator<GridOrders> iterator = GRIDS.values()
            .iterator();
        while (iterator.hasNext()) {
            GridOrders grid = iterator.next();
            grid.tick();
            if (grid.orders.isEmpty()) iterator.remove();
        }
    }

    private static boolean completed(Order order) {
        if (order.finished) {
            if (order.link != null) {
                if (!order.link.isCanceled() && !order.link.isDone()) order.link.cancel();
                order.link = null;
            }
            if (!order.returned()) return false;
            EntityPlayerMP owner = ProjectorServer.playerOf(order.owner);
            if (owner != null) sendMessage(owner, EnumChatFormatting.GREEN, "craft_finished", order.name);
            return true;
        }
        if (order.link != null) {
            if (!order.link.isCanceled()) return order.link.isDone();
            EntityPlayerMP owner = ProjectorServer.playerOf(order.owner);
            if (owner != null) sendMessage(owner, EnumChatFormatting.YELLOW, "craft_cancelled_job", order.name);
            return true;
        }
        if (order.job == null) {
            if (order.published) {
                ICraftingGrid crafting = order.grid.getCache(ICraftingGrid.class);
                order.job = crafting.beginCraftingJob(order.world, order.grid, order.source, order.target, null);
            }
            if (order.job != null || ++order.waitTicks < PATTERN_WAIT_TICKS) return false;
            EntityPlayerMP owner = ProjectorServer.playerOf(order.owner);
            if (owner != null) sendMessage(owner, EnumChatFormatting.RED, "craft_error_calc");
            return true;
        }
        if (!order.job.isDone()) return false;
        ICraftingJob calculated;
        try {
            calculated = order.job.get();
        } catch (InterruptedException | ExecutionException e) {
            calculated = null;
        }
        EntityPlayerMP owner = ProjectorServer.playerOf(order.owner);
        if (calculated == null) {
            if (owner != null) sendMessage(owner, EnumChatFormatting.RED, "craft_error_calc");
            return true;
        }
        if (calculated.isSimulation()) {
            if (owner != null) reportMissing(owner, order, calculated);
            return true;
        }
        ICraftingGrid crafting = order.grid.getCache(ICraftingGrid.class);
        order.link = crafting.submitJob(calculated, order, null, false, order.source);
        if (order.link == null) {
            if (owner != null) sendMessage(owner, EnumChatFormatting.RED, "craft_error_no_cpu");
            return true;
        }
        order.job = null;
        if (owner != null)
            sendMessage(owner, EnumChatFormatting.AQUA, "craft_submitted", order.name, order.materialCount);
        return false;
    }

    private static void reportMissing(EntityPlayerMP player, Order order, ICraftingJob job) {
        String errorMessage = job.getErrorMessage();
        if (errorMessage != null && !errorMessage.trim()
            .isEmpty()) {
            sendMessage(player, EnumChatFormatting.RED, "craft_failed_reason", order.name, errorMessage);
            return;
        }
        IItemList<IAEStack<?>> plan = AEApi.instance()
            .storage()
            .createAEStackList();
        job.populatePlan(plan);
        List<String> unresolved = new ArrayList<>();
        var storageAtBeginning = job.getStorageAtBeginning();
        for (IAEStack<?> stack : plan) {
            if (stack.getStackSize() <= 0 || stack.getCountRequestable() > 0) continue;
            IAEStack<?> available = storageAtBeginning == null ? null
                : storageAtBeginning.extractItems(stack.copy(), Actionable.SIMULATE, order.source);
            long missing = stack.getStackSize() - (available == null ? 0 : available.getStackSize());
            if (missing <= 0) continue;
            unresolved.add(missing + "x " + stack.getDisplayName());
        }
        if (unresolved.isEmpty()) {
            sendMessage(player, EnumChatFormatting.RED, "craft_error_unknown", order.name);
            return;
        }
        sendMessage(player, EnumChatFormatting.GOLD, "craft_missing_header", order.name);
        int shown = Math.min(unresolved.size(), MAX_REPORTED_ERRORS);
        for (int i = 0; i < shown; i++) {
            IChatComponent line = new ChatComponentText(" - " + unresolved.get(i));
            line.getChatStyle()
                .setColor(EnumChatFormatting.RED);
            player.addChatMessage(line);
        }
        if (unresolved.size() > shown) {
            sendMessage(player, EnumChatFormatting.GRAY, "craft_missing_more", unresolved.size() - shown);
        }
    }

    private static void sendMessage(EntityPlayerMP player, EnumChatFormatting color, String key, Object... args) {
        IChatComponent message = new ChatComponentTranslation(ProjectorServer.LANG + key, args);
        message.getChatStyle()
            .setColor(color);
        player.addChatMessage(message);
    }
}
