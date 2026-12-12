package com.science.gtnl.common.block.blocks.tile;

import java.util.EnumSet;
import java.util.List;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.google.common.collect.ImmutableSet;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.api.mixinHelper.GTNLNBTTagList;
import com.science.gtnl.api.mixinHelper.LargeInventoryCrafting;
import com.science.gtnl.common.me.MEHandler;
import com.science.gtnl.compat.chisel.ChiselCompat;
import com.science.gtnl.utils.ChiselPatternDetails;

import appeng.api.config.Actionable;
import appeng.api.config.Upgrades;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.ITickManager;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IConfigManager;
import appeng.core.settings.TickRates;
import appeng.helpers.DualityInterface;
import appeng.helpers.IInterfaceHost;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkInvTile;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.tile.inventory.InvOperation;
import appeng.util.item.AEItemStack;
import appeng.util.item.ItemList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;

public class TileEntityMEChisel extends AENetworkInvTile implements IInterfaceHost, IGridTickable {

    private static final EnumSet<ForgeDirection> targets = EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN));
    private static final ExactStackCacheCommit CACHE_COMMIT = new ExactStackCacheCommitImpl();
    public final DualityInterface duality = new DualityInterface(this.getProxy(), this);
    public final AppEngInternalInventory inv = new AppEngInternalInventory(this, 1, 1);
    public final MachineSource source = new MachineSource(this);
    public final List<ChiselPatternDetails> patterns = new ObjectArrayList<>();
    public final IItemList<IAEItemStack> cache = new ItemList();
    private final ExactStackCacheCommit.StackCache<IAEItemStack> outputCache = new ExactStackCacheCommit.StackCache<>() {

        @Override
        public long getStoredAmount(IAEItemStack candidate) {
            IAEItemStack existing = cache.findPrecise(candidate);
            return existing == null ? 0 : existing.getStackSize();
        }

        @Override
        public long getCandidateAmount(IAEItemStack candidate) {
            return candidate.getStackSize();
        }

        @Override
        public void add(IAEItemStack candidate) {
            boolean wake = cache.size() == 0;
            cache.addStorage(candidate);
            markDirty();
            if (wake) {
                IGridNode node = getProxy().getNode();
                ITickManager ticks = node.getGrid()
                    .getCache(ITickManager.class);
                ticks.alertDevice(node);
            }
        }
    };
    @Getter
    private int parallel = 1;

    public void onReady() {
        super.onReady();
        this.getProxy()
            .setIdlePowerUsage(10);
        this.getProxy()
            .setValidSides(targets);
        if (this.worldObj != null && !this.worldObj.isRemote) {
            rebuildPatterns();
        }
    }

    @MENetworkEventSubscribe
    public void stateChange(MENetworkChannelsChanged c) {
        this.duality.notifyNeighbors();
    }

    @MENetworkEventSubscribe
    public void stateChange(MENetworkPowerStatusChange c) {
        this.duality.notifyNeighbors();
    }

    @Override
    @NotNull
    public IInventory getInternalInventory() {
        return inv;
    }

    @Override
    public void onChangeInventory(IInventory inv, int slot, InvOperation invOperation, ItemStack removed,
        ItemStack added) {
        if ((removed == null && added == null) || invOperation != InvOperation.setInventorySlotContents) return;
        rebuildPatterns();
    }

    private void rebuildPatterns() {
        if (!ChiselCompat.loaded()) return;
        patterns.clear();
        ItemStack s;
        if ((s = inv.getStackInSlot(0)) != null) {
            List<ItemStack> variants = ChiselCompat.variants(s);
            if (variants != null) {
                var input = AEItemStack.create(s);
                if (!ChiselPatternDetails.addChiselPatterns(input, variants, patterns, this.parallel)) {
                    this.inv.setInventorySlotContents(0, null);
                }
            }
        }
        var n = this.getProxy()
            .getNode();
        if (n == null) return;
        n.getGrid()
            .postEvent(new MENetworkCraftingPatternChange(this, n));
    }

    private static final int[] NO_SLOTS = new int[0];

    @Override
    public int[] getAccessibleSlotsBySide(ForgeDirection whichSide) {
        return NO_SLOTS;
    }

    public void setParallel(int parallel) {
        parallel = Math.max(1, parallel);
        if (this.parallel == parallel) return;
        this.parallel = parallel;
        if (this.worldObj != null && !this.worldObj.isRemote) {
            rebuildPatterns();
            markDirty();
        }
    }

    @TileEvent(TileEventType.WORLD_NBT_WRITE)
    public void writeCustomNBT(NBTTagCompound data) {
        data.setInteger("parallel", this.parallel);
        NBTTagList list = new NBTTagList();
        for (var stack : this.cache) {
            NBTTagCompound nbt = new NBTTagCompound();
            stack.writeToNBT(nbt);
            list.appendTag(nbt);
        }
        data.setTag("cacheItems", list);
    }

    @TileEvent(TileEventType.WORLD_NBT_READ)
    public void readCustomFromNBT(NBTTagCompound data) {
        this.parallel = Math.max(1, data.getInteger("parallel"));
        patterns.clear();
        this.cache.resetStatus();
        var list = data.getTagList("cacheItems", Constants.NBT.TAG_COMPOUND);
        for (var nbtBase : ((GTNLNBTTagList) list)) {
            this.cache.addStorage(AEItemStack.loadItemStackFromNBT((NBTTagCompound) nbtBase));
        }
    }

    @Override
    public DualityInterface getInterfaceDuality() {
        return duality;
    }

    @Override
    public EnumSet<ForgeDirection> getTargets() {
        return targets;
    }

    @Override
    public TileEntity getTileEntity() {
        return this;
    }

    @Override
    public int getInstalledUpgrades(Upgrades upgrades) {
        return 0;
    }

    @Override
    public IInventory getInventoryByName(String s) {
        return null;
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper providerHelper) {
        if (this.getProxy()
            .isActive()) {
            for (var pattern : patterns) {
                providerHelper.addCraftingOption(this, pattern);
            }
        }
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting crafting) {
        if (!getProxy().isActive()) return false;
        var inputs = details.getCondensedAEInputs();
        var outputs = details.getCondensedAEOutputs();
        if (inputs.length == 0 || outputs.length == 0
            || !(inputs[0] instanceof IAEItemStack patternInput)
            || !(outputs[0] instanceof IAEItemStack patternOutput)) return false;
        if (!(crafting instanceof LargeInventoryCrafting largeInventory)) {
            ScienceNotLeisure.LOG.error("ME Chisel received a crafting inventory without long batch metadata");
            return false;
        }
        long crafts = largeInventory.getAssemblerSize();
        if (crafts < 1) {
            ScienceNotLeisure.LOG.error("ME Chisel received an invalid crafting batch size: {}", crafts);
            return false;
        }

        for (var i = 0; i < crafting.getSizeInventory(); i++) {
            var input = crafting.getStackInSlot(i);
            if (!patternInput.isSameType(input)) continue;
            long outputAmount;
            try {
                outputAmount = Math.multiplyExact(patternOutput.getStackSize(), crafts);
            } catch (ArithmeticException exception) {
                ScienceNotLeisure.LOG.error("ME Chisel output overflowed after an accepted AE batch plan", exception);
                return false;
            }
            var out = patternOutput.copy()
                .setStackSize(outputAmount);
            ExactStackCacheCommit.Result result = CACHE_COMMIT.commit(out, outputCache);
            if (!result.isCommitted()) {
                ScienceNotLeisure.LOG.error(
                    "ME Chisel rejected an inexact cache commit: reason {}, existing {}, batch {}",
                    result.getFailure(),
                    result.getExistingAmount(),
                    result.getCandidateAmount());
            }
            return result.isCommitted();
        }
        return false;
    }

    @Override
    public boolean isBusy() {
        return false;
    }

    @Override
    public ImmutableSet<ICraftingLink> getRequestedJobs() {
        return this.duality.getRequestedJobs();
    }

    @Override
    public IAEStack<?> injectCraftedItems(ICraftingLink link, IAEStack<?> items, Actionable actionable) {
        return this.duality.injectCraftedItems(link, items, actionable);
    }

    @Override
    public void jobStateChange(ICraftingLink iCraftingLink) {
        this.duality.jobStateChange(iCraftingLink);
    }

    @Override
    public IConfigManager getConfigManager() {
        return this.duality.getConfigManager();
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(this);
    }

    @Override
    public AECableType getCableConnectionType(@NotNull ForgeDirection dir) {
        return AECableType.SMART;
    }

    @Override
    public @NotNull TickingRequest getTickingRequest(@NotNull IGridNode node) {
        return new TickingRequest(TickRates.Interface.getMin(), TickRates.Interface.getMax(), cache.isEmpty(), true);
    }

    @Override
    public @NotNull TickRateModulation tickingRequest(@NotNull IGridNode node, int i) {
        if (cache.size() == 0) return TickRateModulation.SLEEP;
        if (!node.isActive()) return TickRateModulation.SLOWER;
        var grid = node.getGrid();
        IEnergyGrid energyGrid = grid.getCache(IEnergyGrid.class);
        IStorageGrid storageGrid = grid.getCache(IStorageGrid.class);
        var storage = storageGrid.getItemInventory();
        boolean progressed = false;
        for (var it = cache.iterator(); it.hasNext();) {
            var stack = it.next();
            var remainder = MEHandler.insertCraftingOutput(energyGrid, storage, stack, source);
            if (remainder == null) {
                it.remove();
                progressed = true;
            } else if (remainder.getStackSize() < stack.getStackSize()) {
                stack.setStackSize(remainder.getStackSize());
                progressed = true;
            }
        }
        if (progressed) markDirty();
        if (cache.size() == 0) return TickRateModulation.SLEEP;
        return progressed ? TickRateModulation.URGENT : TickRateModulation.SLOWER;
    }

    @Override
    public boolean shouldDisplay() {
        return false;
    }

    @Override
    public boolean allowsPatternOptimization() {
        return false;
    }

}
