package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.SortedRegistry;
import com.gtnewhorizon.structurelib.util.InventoryUtility;
import com.gtnewhorizon.structurelib.util.InventoryUtility.InventoryProvider;
import com.gtnewhorizon.structurelib.util.InventoryUtility.ItemStackExtractor;
import com.gtnewhorizon.structurelib.util.InventoryUtility.ItemStackExtractor.APIType;
import com.gtnewhorizon.structurelib.util.ItemStackPredicate;
import com.gtnewhorizon.structurelib.util.ItemStackPredicate.NBTMode;
import com.science.gtnl.common.projector.ProjectorNetwork.Link;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.SecurityPermissions;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.Platform;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

// Remembers its counts, so make a new one for each quote, order or tick of placing.
public class ProjectorSupply {

    public static final int PROBE = 64;

    private static class Count {

        private long amount;
        private boolean complete;

        private boolean answers(long wanted) {
            return complete || amount >= wanted;
        }

        private void counted(long found, long asked) {
            amount = found;
            complete = found < asked;
        }

        private void taken(long found, long asked) {
            amount = found < asked ? 0 : Math.max(0, amount - found);
            complete |= found < asked;
        }
    }

    private static class Stock {

        private final IAEItemStack request;
        private final Count network = new Count(), carried = new Count();

        private Stock(ItemStack stack, boolean connected) {
            request = connected ? AEApi.instance()
                .storage()
                .createItemStack(ProjectorBlocks.single(stack, 1)) : null;
        }

        private IAEItemStack request(long amount) {
            return request.copy()
                .setStackSize(amount);
        }
    }

    private record Source<R extends Iterable<ItemStack>> (InventoryProvider<R> provider, R slots) {

        private static <R extends Iterable<ItemStack>> Source<R> open(InventoryProvider<R> provider,
            EntityPlayerMP player) {
            return new Source<>(provider, provider.getInventory(player));
        }

        private void changed() {
            provider.markDirty(slots);
        }
    }

    private record Container(Source<?> source, ItemStack stack, List<ItemStackExtractor> extractors) {}

    /** Material reserved for one automatic construction session. */
    public interface Reserve {

        boolean uses(Link link);

        int held(int kind);

        int takeHeld(int kind, int wanted);
    }

    private final EntityPlayerMP player;
    private final Reserve order;
    private final Link link;
    private final IMEMonitor<IAEItemStack> storage;
    private final Int2ObjectOpenHashMap<Stock> stocks = new Int2ObjectOpenHashMap<>();
    private List<Source<?>> sources;
    private List<Container> containers;
    private Int2IntOpenHashMap loose;

    public static ProjectorSupply of(EntityPlayerMP player, ItemStack projector) {
        Link link = ProjectorNetwork.of(player, projector, SecurityPermissions.EXTRACT);
        Reserve order = ProjectorOrders.feeding(player, projector);
        if (order != null && link != null && !order.uses(link)) link = null;
        return new ProjectorSupply(player, link, order);
    }

    public ProjectorSupply(EntityPlayerMP player, Link link) {
        this(player, link, null);
    }

    private ProjectorSupply(EntityPlayerMP player, Link link, Reserve order) {
        this.player = player;
        this.order = order;
        this.link = link;
        storage = link == null ? null
            : link.grid()
                .<IStorageGrid>getCache(IStorageGrid.class)
                .getItemInventory();
    }

    public boolean uses(Link other) {
        return link != null && link.grid() == other.grid()
            && link.key() == other.key()
            && link.network() == other.network();
    }

    public static boolean isFree(ItemStack stack) {
        return StructurePlaceLayers.of(stack.getItem()) == StructurePlaceLayers.FLUID;
    }

    // Only the terminal's charge is shared by all kinds in a simulated bill of materials.
    public static class Estimate {

        private long reserved;

        public Estimate(long reserved) {
            this.reserved = reserved;
        }

        public long reserved() {
            return reserved;
        }
    }

    public int available(ItemStack stack, int wanted) {
        return available(stack, wanted, null);
    }

    public int available(ItemStack stack, int wanted, Estimate estimate) {
        if (wanted <= 0) return 0;
        if (player.capabilities.isCreativeMode || isFree(stack)) return wanted;
        int held = order == null ? 0 : order.held(Choice.idOf(stack));
        int rest = wanted - held;
        if (rest <= 0) return wanted;
        int stock = (int) Math.min(rest, stored(stack, rest));
        int network = affordable(stock, estimate == null ? 0 : estimate.reserved);
        if (estimate != null && network > 0 && !partialPower()) estimate.reserved += network;
        return held + (network >= rest ? rest : network + carried(stack, rest - network));
    }

    // May take less than wanted although more is left; the caller asks again for the rest.
    public int take(ItemStack stack, int wanted) {
        int held = order == null ? 0 : order.takeHeld(Choice.idOf(stack), wanted);
        if (held > 0) return held;
        Stock stock = stock(stack);
        Count network = stock.network;
        if (storage != null && (!network.complete || network.amount > 0)) {
            int request = partialPower() ? wanted : affordable(wanted, 0);
            IAEItemStack found = request <= 0 ? null
                : Platform.poweredExtraction(
                    link.power(),
                    storage,
                    stock.request.setStackSize(request),
                    link.source(),
                    Actionable.MODULATE);
            int taken = found == null ? 0 : (int) found.getStackSize();
            network.taken(taken, Math.max(1, request));
            if (taken > 0) return taken;
        }
        return player instanceof StationOperator ? 0 : takeCarried(stack, wanted, stock.carried);
    }

    public long stored(ItemStack stack, int wanted) {
        if (storage == null) return 0;
        Stock stock = stock(stack);
        if (!stock.network.answers(wanted)) {
            long asked = Math.max(wanted, PROBE);
            IAEItemStack found = storage.extractItems(stock.request(asked), Actionable.SIMULATE, link.source());
            stock.network.counted(found == null ? 0 : found.getStackSize(), asked);
        }
        return stock.network.amount;
    }

    public int carried(ItemStack stack, int wanted) {
        if (player instanceof StationOperator) return 0;
        Count carried = stock(stack).carried;
        if (!carried.answers(wanted)) {
            open();
            int found = Math.min(wanted, loose.get(Choice.idOf(stack)));
            carried.counted(found + unpack(stack, wanted - found, true), wanted);
        }
        return (int) Math.min(wanted, carried.amount);
    }

    private static int kindOf(ItemStack stack) {
        return Choice.idOf(stack.getItem(), Items.feather.getDamage(stack));
    }

    private Stock stock(ItemStack stack) {
        int kind = Choice.idOf(stack);
        Stock stock = stocks.get(kind);
        if (stock == null) stocks.put(kind, stock = new Stock(stack, storage != null));
        return stock;
    }

    // An ME network that runs low on power hands out part of a request; a wireless terminal refuses all of it.
    private boolean partialPower() {
        return link.power() instanceof IEnergyGrid;
    }

    private int affordable(int wanted, long reserved) {
        if (wanted <= 0) return 0;
        if (partialPower()) return (int) Math.min(wanted, simulatedPower(wanted) + 0.9);
        if (simulatedPower(reserved + wanted) > 0) return wanted;
        int low = 0, high = wanted;
        while (high - low > 1) {
            int mid = low + (high - low) / 2;
            if (simulatedPower(reserved + mid) > 0) low = mid;
            else high = mid;
        }
        return low;
    }

    private double simulatedPower(long amount) {
        return link.power()
            .extractAEPower(amount, Actionable.SIMULATE, PowerMultiplier.CONFIG);
    }

    // Wireless terminals are left out: StructureLib takes from their network too, which would count it twice.
    private void open() {
        if (sources != null) return;
        sources = new ArrayList<>();
        containers = new ArrayList<>();
        loose = new Int2IntOpenHashMap();
        List<ItemStackExtractor> extractors = new ArrayList<>();
        InventoryUtility.getStackExtractors(player)
            .forEachRemaining(extractors::add);
        for (Object provider : SortedRegistry.getRegistry("inventoryProviders")
            .getPlayerOrdering(player)) {
            Source<?> source = Source.open((InventoryProvider<?>) provider, player);
            if (source.slots() == null) continue;
            sources.add(source);
            for (ItemStack held : source.slots()) {
                if (held == null || held.getItem() == null || held.stackSize <= 0 || ProjectorNetwork.isTerminal(held))
                    continue;
                if (isPlain(held)) loose.addTo(kindOf(held), held.stackSize);
                List<ItemStackExtractor> usable = null;
                for (ItemStackExtractor extractor : extractors) {
                    if (!extractor.isValidSource(held, player)) continue;
                    if (usable == null) usable = new ArrayList<>(1);
                    usable.add(extractor);
                    if (extractor.isAPIImplemented(APIType.IS_VALID_SOURCE)) break;
                }
                if (usable != null) containers.add(new Container(source, held, usable));
            }
        }
    }

    public static boolean isPlain(ItemStack stack) {
        return stack.stackTagCompound == null || stack.stackTagCompound.hasNoTags();
    }

    private int takeCarried(ItemStack stack, int wanted, Count carried) {
        if (carried.complete && carried.amount <= 0) return 0;
        open();
        int taken = takeLoose(Choice.idOf(stack), wanted);
        if (taken < wanted) taken += unpack(stack, wanted - taken, false);
        carried.taken(taken, wanted);
        return taken;
    }

    private int takeLoose(int kind, int wanted) {
        int target = Math.min(wanted, loose.get(kind)), taken = 0;
        for (Source<?> source : sources) {
            if (taken >= target) break;
            int before = taken;
            Iterator<ItemStack> slots = source.slots()
                .iterator();
            while (taken < target && slots.hasNext()) {
                ItemStack held = slots.next();
                if (held == null || held.getItem() == null || kindOf(held) != kind || !isPlain(held)) continue;
                int part = Math.min(held.stackSize, target - taken);
                if (part == held.stackSize) slots.remove();
                else held.stackSize -= part;
                taken += part;
            }
            if (taken > before) source.changed();
        }
        if (taken > 0) loose.addTo(kind, -taken);
        return taken;
    }

    private int unpack(ItemStack stack, int wanted, boolean simulate) {
        if (wanted <= 0 || containers.isEmpty()) return 0;
        ItemStack filter = ProjectorBlocks.single(stack, wanted);
        ItemStackPredicate match = ItemStackPredicate.from(filter, NBTMode.EXACT);
        int found = 0;
        for (Container container : containers) {
            int before = found;
            for (ItemStackExtractor extractor : container.extractors()) {
                if (found >= wanted) break;
                filter.stackSize = wanted - found;
                found += Math.max(
                    0,
                    extractor.isAPIImplemented(APIType.EXTRACT_ONE_STACK)
                        ? extractor.getItem(container.stack(), filter, simulate, player)
                        : extractor.takeFromStack(
                            match,
                            simulate,
                            filter.stackSize,
                            (item, count) -> {},
                            container.stack(),
                            filter,
                            player));
            }
            if (!simulate && found > before) container.source()
                .changed();
            if (found >= wanted) break;
        }
        return found;
    }
}
