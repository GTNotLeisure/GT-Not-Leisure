package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.SortedRegistry;
import com.gtnewhorizon.structurelib.util.InventoryUtility;
import com.gtnewhorizon.structurelib.util.InventoryUtility.InventoryProvider;
import com.gtnewhorizon.structurelib.util.InventoryUtility.ItemStackExtractor;
import com.gtnewhorizon.structurelib.util.InventoryUtility.ItemStackExtractor.APIType;
import com.gtnewhorizon.structurelib.util.ItemStackPredicate;
import com.gtnewhorizon.structurelib.util.ItemStackPredicate.NBTMode;
import com.science.gtnl.common.projector.ProjectorNetwork.Bound;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.Platform;

// A supply is scoped to one quote or placement batch. Never carry a live grid across server ticks.
public class ProjectorSupply {

    private final EntityPlayerMP player;
    private final Bound bound;
    private final IEnergyGrid energy;
    private final IMEMonitor<IAEItemStack> inventory;
    private List<ItemStack> sources;

    public static ProjectorSupply at(EntityPlayerMP player, int location) {
        ItemStack projector = ProjectorServer.projectorAt(player, location);
        Bound bound = projector == null ? null
            : ProjectorNetwork.linkBound(player, projector, SecurityPermissions.EXTRACT);
        return new ProjectorSupply(player, bound);
    }

    public ProjectorSupply(EntityPlayerMP player, Bound bound) {
        this.player = player;
        this.bound = bound;
        energy = bound == null ? null
            : bound.grid()
                .getCache(IEnergyGrid.class);
        IStorageGrid storage = bound == null ? null
            : bound.grid()
                .getCache(IStorageGrid.class);
        inventory = storage == null ? null : storage.getItemInventory();
    }

    public int available(ItemStack stack, int wanted) {
        return player.capabilities.isCreativeMode ? wanted : stock(stack, wanted);
    }

    public int stock(ItemStack stack, int wanted) {
        if (StructurePlaceLayers.of(stack.getItem()) == StructurePlaceLayers.FLUID) return wanted;
        int network = extract(stack, wanted, Actionable.SIMULATE);
        if (network == wanted) return wanted;
        ItemStack filter = ProjectorBlocks.single(stack, wanted - network);
        if (network == 0) return InventoryUtility.takeFromInventory(player, filter, true);
        return network + remainingStock(filter);
    }

    // Return the exact payment from one source. The batch retries only the unpaid remainder.
    public int take(ItemStack stack, int wanted) {
        int network = extract(stack, wanted, Actionable.MODULATE);
        if (network > 0) return network;
        sources = null;
        return InventoryUtility.takeFromInventory(player, ProjectorBlocks.single(stack, wanted), false);
    }

    private int extract(ItemStack stack, int wanted, Actionable mode) {
        if (inventory == null) return 0;
        IAEItemStack request = AEApi.instance()
            .storage()
            .createItemStack(ProjectorBlocks.single(stack, wanted));
        IAEItemStack result = Platform.poweredExtraction(energy, inventory, request, bound.source(), mode);
        return result == null ? 0 : (int) result.getStackSize();
    }

    // StructureLib 1.4.47 exposes the ordered providers through its registry. A wireless terminal
    // pointing at the bound security station would simulate the same items a second time.
    private List<ItemStack> otherSources() {
        List<ItemStack> result = new ArrayList<>();
        String key = Long.toString(bound.key());
        for (Object value : SortedRegistry.getRegistry("inventoryProviders")
            .getPlayerOrdering(player)) {
            InventoryProvider<?> provider = (InventoryProvider<?>) value;
            Iterable<ItemStack> slots = provider.getInventory(player);
            if (slots == null) continue;
            for (ItemStack stack : slots) {
                if (stack == null || stack.stackSize <= 0) continue;
                IWirelessTermHandler terminal = AEApi.instance()
                    .registries()
                    .wireless()
                    .getWirelessTerminalHandler(stack);
                if (terminal == null || !key.equals(terminal.getEncryptionKey(stack))) result.add(stack);
            }
        }
        return result;
    }

    private int remainingStock(ItemStack filter) {
        if (sources == null) sources = otherSources();
        ItemStackPredicate match = ItemStackPredicate.from(filter, NBTMode.EXACT);
        int wanted = filter.stackSize;
        int found = 0;
        for (ItemStack source : sources) {
            if (match.test(source)) {
                found += Math.min(source.stackSize, wanted - found);
                if (found == wanted) break;
            }
            var extractors = InventoryUtility.getStackExtractors(player);
            while (extractors.hasNext()) {
                ItemStackExtractor extractor = extractors.next();
                if (!extractor.isValidSource(source, player)) continue;
                filter.stackSize = wanted - found;
                found += extractor.isAPIImplemented(APIType.EXTRACT_ONE_STACK)
                    ? extractor.getItem(source, filter, true, player)
                    : extractor
                        .takeFromStack(match, true, filter.stackSize, (item, count) -> {}, source, filter, player);
                if (found >= wanted) return wanted;
                if (extractor.isAPIImplemented(APIType.IS_VALID_SOURCE)) break;
            }
        }
        return found;
    }
}
