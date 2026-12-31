package com.science.gtnl.common.machine.hatch;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Predicate;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.science.gtnl.api.mixinHelper.ICommonMetaTileEntityInventory;
import com.science.gtnl.api.mixinHelper.IMetaTileEntityInventoryHandler;
import com.science.gtnl.common.gui.modularui.hatch.OredictInputBusMEGui;
import com.science.gtnl.common.me.MEItemView;
import com.science.gtnl.common.me.OreDictionaryFilter;
import com.science.gtnl.utils.enums.GTNLItemList;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.implementations.IPowerChannelState;
import appeng.api.networking.GridFlags;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.storage.IStackWatcher;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.IDataCopyable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.OCMethod;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTUtility;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.config.MachineStats;
import gregtech.common.tileentities.machines.IHatchWatcher;
import gregtech.common.tileentities.machines.IRecipeProcessingAwareHatch;
import gregtech.common.tileentities.machines.ISmartInputHatch;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.RecipeCheckReason;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class OredictInputBusME extends MTEHatchInputBusME
    implements IRecipeProcessingAwareHatch, IPowerChannelState, ISmartInputHatch, IDataCopyable {

    public static int SIDE_SLOT_COUNT = 100;
    public static int ALL_SLOT_COUNT = SIDE_SLOT_COUNT * 2 + 1 + 9 * 9;
    public ItemStack[] shadowInventory;
    public int[] savedStackSizes;

    @Nullable
    public String oreDict;
    public boolean isSuper;
    private IStackWatcher stackWatcher;
    private String cachedFilterExpression;
    private Predicate<IAEItemStack> cachedFilter;

    public OredictInputBusME(int aID, String aName, String aNameRegional, boolean isSuper) {
        super(aID, true, aName, aNameRegional);
        this.isSuper = isSuper;
        if (isSuper) {
            shadowInventory = new ItemStack[SIDE_SLOT_COUNT];
            savedStackSizes = new int[SIDE_SLOT_COUNT];
            ((ICommonMetaTileEntityInventory) this).setMInventory(new ItemStack[ALL_SLOT_COUNT]);
            ((IMetaTileEntityInventoryHandler) this).setInventoryHandler(new ItemStackHandler(mInventory) {

                @Override
                public void onContentsChanged(int slot) {
                    OredictInputBusME.this.onContentsChanged(slot);
                }
            });
            disableSort = true;
        }
    }

    public OredictInputBusME(String aName, boolean autoPullAvailable, int aTier, String[] aDescription,
        ITexture[][][] aTextures, boolean isSuper) {
        super(aName, autoPullAvailable, aTier, aDescription, aTextures);
        this.isSuper = isSuper;
        if (isSuper) {
            shadowInventory = new ItemStack[SIDE_SLOT_COUNT];
            savedStackSizes = new int[SIDE_SLOT_COUNT];
            ((ICommonMetaTileEntityInventory) this).setMInventory(new ItemStack[ALL_SLOT_COUNT]);
            ((IMetaTileEntityInventoryHandler) this).setInventoryHandler(new ItemStackHandler(mInventory) {

                @Override
                public void onContentsChanged(int slot) {
                    OredictInputBusME.this.onContentsChanged(slot);
                }
            });
            disableSort = true;
        }
    }

    @Override
    public String getLocalNameKey() {
        if (!hasOwnLocalName()) return super.getLocalNameKey();
        return isSuper ? "gtnl.hatch.oredict_input_bus_me.advanced.name" : "gtnl.hatch.oredict_input_bus_me.name";
    }

    @Override
    public String getLocalName() {
        if (!hasOwnLocalName()) return super.getLocalName();
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new OredictInputBusME(mName, autoPullAvailable, mTier, mDescriptionArray, mTextures, isSuper);
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.0"),
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.1") + " "
                + GTValues.TIER_COLORS[isSuper ? 8 : 6],
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.2"),
            StatCollector.translateToLocalFormatted("gtnl.hatch.oredict_input_bus_me.tooltip.3", isSuper ? 100 : 16),
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.4"),
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.5"),
            StatCollector.translateToLocalFormatted("gtnl.hatch.oredict_input_bus_me.tooltip.6", isSuper ? 100 : 16),
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.7"),
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.8"),
            StatCollector.translateToLocal("gtnl.hatch.oredict_input_bus_me.tooltip.9") };
    }

    @Nullable
    public String getOreDict() {
        return oreDict;
    }

    public boolean hasFilter() {
        return oreDict != null && !oreDict.isEmpty();
    }

    public void setOreDict(@Nullable String oreDict) {
        this.oreDict = oreDict;
        onFilterChanged();
    }

    protected void onFilterChanged() {
        if (!getBaseMetaTileEntity().isServerSide()) return;
        if (autoPullItemList) refreshItemList();
        markDirty();
    }

    public String getOreDictForGui() {
        return hasFilter() ? oreDict : "";
    }

    @Override
    public void refreshItemList() {
        if (processingRecipe) return;
        Predicate<IAEItemStack> filter = isAllowedToWork() ? createFilter() : null;
        int index = 0;
        boolean configChanged = false;
        if (filter != null) {
            try {
                var inventory = getProxy().getStorage()
                    .getItemInventory();
                int limit = getConfiguredFilterSlotCount();
                int minimum = Math.max(1, minAutoPullStackSize);
                for (IAEItemStack item : MEItemView.readOnly(inventory)) {
                    if (item.getStackSize() < minimum || !filter.test(item)) continue;
                    configChanged |= updateAutoPullSlot(index++, item);
                    if (index == limit) break;
                }
            } catch (GridAccessException ignored) {}
        }
        configChanged |= clearAutoPullSlots(index);
        // GT rebuilds all subscriptions on every setSlotConfig. Publish the finished list once.
        if (configChanged && !isSuper) super.updateWatcher(stackWatcher);
    }

    private boolean updateAutoPullSlot(int index, IAEItemStack item) {
        Slot slot = isSuper ? null : slots[index];
        ItemStack config = isSuper ? mInventory[index] : slot == null ? null : slot.config;
        ItemStack previous = isSuper ? mInventory[index + SIDE_SLOT_COUNT] : slot == null ? null : slot.extracted;
        boolean changed = !item.isSameType(config);
        int amount = (int) Math.min(Integer.MAX_VALUE, item.getStackSize());
        if (changed || previous == null || amount > previous.stackSize) justHadNewItems = true;

        if (changed) {
            config = item.getItemStack();
            config.stackSize = 1;
            if (isSuper) mInventory[index] = config;
            else {
                slot = new Slot(config);
                slots[index] = slot;
            }
        }
        ItemStack available = changed || previous == null ? item.getItemStack() : previous;
        available.stackSize = amount;
        if (isSuper) {
            mInventory[index + SIDE_SLOT_COUNT] = available;
        } else {
            slot.extracted = available;
            slot.extractedAmount = amount;
        }
        return changed;
    }

    private boolean clearAutoPullSlots(int start) {
        boolean changed = false;
        for (int i = start; i < getConfiguredFilterSlotCount(); i++) {
            if (isSuper) {
                changed |= mInventory[i] != null;
                mInventory[i] = null;
                mInventory[i + SIDE_SLOT_COUNT] = null;
            } else {
                changed |= slots[i] != null;
                slots[i] = null;
            }
        }
        return changed;
    }

    public Predicate<IAEItemStack> createFilter() {
        String expression = getFilterExpression();
        if (!Objects.equals(expression, cachedFilterExpression)) {
            cachedFilter = expression == null ? null : compileFilter(expression);
            cachedFilterExpression = expression;
        }
        return cachedFilter;
    }

    @Nullable
    public String getFilterExpression() {
        return hasFilter() ? oreDict : null;
    }

    public Predicate<IAEItemStack> compileFilter(String expression) {
        return OreDictionaryFilter.makeFilter(expression);
    }

    @Override
    public void startRecipeProcessing() {
        if (!isSuper || !processingRecipe) super.startRecipeProcessing();
    }

    @Override
    public void updateAllInformationSlots() {
        if (!isSuper) {
            super.updateAllInformationSlots();
            return;
        }
        IMEMonitor<IAEItemStack> inventory = null;
        if (isAllowedToWork()) {
            try {
                inventory = getProxy().getStorage()
                    .getItemInventory();
            } catch (GridAccessException ignored) {}
        }
        for (int i = 0; i < SIDE_SLOT_COUNT; i++) {
            updateSuperSlot(i, inventory);
        }
    }

    @Override
    public void updateInformationSlot(int index) throws GridAccessException {
        if (!isSuper) {
            super.updateInformationSlot(index);
            return;
        }
        if (!processingRecipe) {
            updateSuperSlot(
                index,
                isAllowedToWork() ? getProxy().getStorage()
                    .getItemInventory() : null);
        }
    }

    private void updateSuperSlot(int index, @Nullable IMEMonitor<IAEItemStack> inventory) {
        ItemStack available = null;
        if (inventory != null && mInventory[index] != null) {
            IAEItemStack request = AEItemStack.create(mInventory[index])
                .setStackSize(Integer.MAX_VALUE);
            IAEItemStack result = inventory.extractItems(request, Actionable.SIMULATE, getRequestSource());
            if (result != null) available = result.getItemStack();
        }
        mInventory[index + SIDE_SLOT_COUNT] = available;
        if (processingRecipe) {
            shadowInventory[index] = available;
            savedStackSizes[index] = available == null ? 0 : available.stackSize;
        }
    }

    /**
     * Used to avoid slot update.
     */
    public ItemStack getShadowItemStack(int index) {
        if (!isSuper) return index >= 0 && index < SLOT_COUNT && slots[index] != null ? slots[index].extracted : null;
        if (index < 0 || index >= shadowInventory.length) {
            return null;
        }
        return shadowInventory[index];
    }

    public int getShadowInventorySize() {
        if (!isSuper) return SLOT_COUNT;
        return shadowInventory.length;
    }

    @Override
    public @NotNull AENetworkProxy getProxy() {
        if (gridProxy == null) {
            if (getBaseMetaTileEntity() instanceof IGridProxyable gridProxyable) {
                gridProxy = new AENetworkProxy(
                    gridProxyable,
                    "proxy",
                    isSuper ? GTNLItemList.SuperOredictInputBusME.get(1) : GTNLItemList.OredictInputBusME.get(1),
                    true);
                gridProxy.setFlags(GridFlags.REQUIRE_CHANNEL);
                updateValidGridProxySides();

                var bmte = getBaseMetaTileEntity();
                if (bmte.getWorld() != null) {
                    gridProxy.setOwner(
                        bmte.getWorld()
                            .getPlayerEntityByName(bmte.getOwnerName()));
                }
            }
        }

        return gridProxy;
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        saveFilter(aNBT);
        if (isSuper) {
            int[] sizes = new int[100];
            for (int i = 0; i < 100; ++i) sizes[i] = mInventory[i + 100] == null ? 0 : mInventory[i + 100].stackSize;
            aNBT.setIntArray("sizes", sizes);
        }
    }

    public void saveFilter(NBTTagCompound aNBT) {
        if (hasFilter()) {
            aNBT.setString("oreDict", oreDict);
        }
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        setAutoPullRefreshTime(getAutoPullRefreshTime());
        loadFilter(aNBT);
        if (isSuper) {
            Arrays.fill(mInventory, 0, SIDE_SLOT_COUNT, null);
            NBTTagList inventory = aNBT.getTagList("Inventory", 10);
            for (int i = 0; i < inventory.tagCount(); i++) {
                NBTTagCompound tag = inventory.getCompoundTagAt(i);
                int index = tag.getInteger("IntSlot");
                if (index >= 0 && index < SIDE_SLOT_COUNT) {
                    mInventory[index] = GTUtility.copyAmount(1, GTUtility.loadItem(tag));
                }
            }
        } else {
            for (Slot slot : slots) {
                if (slot != null) slot.config.stackSize = 1;
            }
        }
        if (isSuper && aNBT.hasKey("sizes")) {
            int[] sizes = aNBT.getIntArray("sizes");
            if (sizes.length == 100) {
                for (int i = 0; i < 100; ++i) {
                    if (sizes[i] != 0 && mInventory[i] != null) {
                        ItemStack s = mInventory[i].copy();
                        s.stackSize = sizes[i];
                        mInventory[i + 100] = s;
                    }
                }
            }
        }
    }

    public void loadFilter(NBTTagCompound aNBT) {
        oreDict = aNBT.hasKey("oreDict") ? aNBT.getString("oreDict") : null;
    }

    @Override
    @OCMethod
    public void setAutoPullRefreshTime(int refreshTime) {
        super.setAutoPullRefreshTime(Math.max(1, refreshTime));
    }

    @Override
    public void setAutoPullItemList(boolean pullItemList) {
        if (!autoPullAvailable || autoPullItemList == pullItemList || !getBaseMetaTileEntity().isServerSide()) return;
        autoPullItemList = pullItemList;
        if (pullItemList) refreshItemList();
        else clearAutoPullSlots(0);
        if (isSuper) configureSuperWatcher();
        else if (!pullItemList) super.updateWatcher(stackWatcher);
    }

    @Override
    public void updateSlots() {
        if (!isSuper) {
            super.updateSlots();
            return;
        }
        for (int i = 201; i < ALL_SLOT_COUNT; i++) {
            if (mInventory[i] != null && mInventory[i].stackSize <= 0) {
                mInventory[i] = null;
            }
        }
    }

    @Override
    public void updateWatcher(IStackWatcher newWatcher) {
        stackWatcher = newWatcher;
        if (isSuper) configureSuperWatcher();
        else super.updateWatcher(newWatcher);
    }

    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound nbt) {
        if (nbt == null || !COPIED_DATA_IDENTIFIER.equals(nbt.getString("type"))) return false;
        NBTTagCompound normalized = (NBTTagCompound) nbt.copy();
        NBTTagList stockingItems = nbt.getTagList("itemsToStock", 10);
        NBTTagList configs = new NBTTagList();
        if (!isSuper) {
            for (int i = 0; i < Math.min(stockingItems.tagCount(), SLOT_COUNT); i++) {
                ItemStack config = GTUtility.copyAmount(1, GTUtility.loadItem(stockingItems.getCompoundTagAt(i)));
                if (config != null) configs.appendTag(GTUtility.saveItem(config));
            }
        }
        normalized.setTag("itemsToStock", configs);
        loadFilter(nbt);
        boolean refresh = autoPullItemList && nbt.getBoolean("autoPull");
        minAutoPullStackSize = nbt.getInteger("minStackSize");
        if (!super.pasteCopiedData(player, normalized)) return false;
        setAutoPullRefreshTime(getAutoPullRefreshTime());
        if (refresh) refreshItemList();
        if (isSuper && !autoPullItemList) {
            Arrays.fill(mInventory, 0, SIDE_SLOT_COUNT, null);
            for (int i = 0; i < Math.min(stockingItems.tagCount(), SIDE_SLOT_COUNT); i++) {
                mInventory[i] = GTUtility.copyAmount(1, GTUtility.loadItem(stockingItems.getCompoundTagAt(i)));
            }
            configureSuperWatcher();
            updateAllInformationSlots();
        }
        return true;
    }

    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        NBTTagCompound nbt = super.getCopiedData(player);
        saveFilter(nbt);

        NBTTagList stockingItems = new NBTTagList();

        if (isSuper && !autoPullItemList) {
            for (int index = 0; index < SIDE_SLOT_COUNT; index++) {
                stockingItems.appendTag(GTUtility.saveItem(mInventory[index]));
            }
            nbt.setTag("itemsToStock", stockingItems);
        }
        return nbt;
    }

    @Override
    public int getCircuitSlot() {
        return isSuper ? SIDE_SLOT_COUNT * 2 : super.getCircuitSlot();
    }

    @Override
    public int getManualSlot() {
        return isSuper ? SIDE_SLOT_COUNT * 2 + 1 : super.getManualSlot();
    }

    @Override
    public int getCircuitSlotX() {
        return isSuper ? 188 : super.getCircuitSlotX();
    }

    @Override
    public int getSizeInventory() {
        return isSuper ? ALL_SLOT_COUNT : super.getSizeInventory();
    }

    @Override
    public boolean setStackToZeroInsteadOfNull(int aIndex) {
        if (processingRecipe) {
            return true;
        }
        return isSuper ? (aIndex < 201 || aIndex >= ALL_SLOT_COUNT) : aIndex != getManualSlot();
    }

    @Override
    public ItemStack getStackInSlot(int aIndex) {
        if (!isSuper) return super.getStackInSlot(aIndex);

        if (aIndex < 0 || aIndex >= mInventory.length) return null;

        if (aIndex == getCircuitSlot() || aIndex >= getManualSlot()) {
            return mInventory[aIndex];
        }

        // All searches in one recipe check consume the same stack until endRecipeProcessing settles it.
        if (!processingRecipe || aIndex >= SIDE_SLOT_COUNT) return null;
        return shadowInventory[aIndex];
    }

    @Override
    public void onExplosion() {
        if (!isSuper) {
            super.onExplosion();
            return;
        }
        for (int i = 0; i < SIDE_SLOT_COUNT; i++) {
            mInventory[i] = null;
        }
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return isSuper ? aIndex >= 201 && aIndex < ALL_SLOT_COUNT : super.isValidSlot(aIndex);
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings uiSettings) {
        refreshSuperGuiStateOnOpen();
        return new OredictInputBusMEGui(this).build(data, syncManager, uiSettings);
    }

    @Override
    public int getGUIWidth() {
        return isSuper ? 392 : super.getGUIWidth();
    }

    public int getFilterSlotCountForGui() {
        return getConfiguredFilterSlotCount();
    }

    public int getStockSlotOffsetForGui() {
        return getConfiguredFilterSlotCount();
    }

    public int getManualSlotStartForGui() {
        return getManualSlot();
    }

    @Override
    public void setSlotConfig(int index, ItemStack config) {
        if (index < 0 || index >= getConfiguredFilterSlotCount()) return;
        ItemStack normalized = GTUtility.copyAmount(1, config);
        if (isSuper) {
            mInventory[index] = normalized;
            configureSuperWatcher();
        } else {
            super.setSlotConfig(index, normalized);
        }
    }

    @Override
    public ItemStack getSlotConfig(int index) {
        if (index < 0 || index >= getConfiguredFilterSlotCount()) return null;
        return isSuper ? GTUtility.copyAmount(1, mInventory[index]) : super.getSlotConfig(index);
    }

    @Override
    public boolean setSlotConfigAndUpdate(int index, ItemStack config) {
        if (index < 0 || index >= getConfiguredFilterSlotCount()) return false;
        setSlotConfig(index, config);
        try {
            updateInformationSlot(index);
        } catch (GridAccessException ignored) {}
        return true;
    }

    protected int getConfiguredFilterSlotCount() {
        return isSuper ? SIDE_SLOT_COUNT : SLOT_COUNT;
    }

    public Slot[] getSlotsForGui() {
        return slots;
    }

    public boolean containsFilterStackForGui(ItemStack stack) {
        if (isSuper) {
            for (int i = 0; i < getFilterSlotCountForGui(); ++i) {
                if (GTUtility.areStacksEqual(mInventory[i], stack, false)) return true;
            }
            return false;
        }
        for (Slot slot : slots) {
            if (slot != null && GTUtility.areStacksEqual(slot.config, stack, false)) return true;
        }
        return false;
    }

    protected void refreshSuperGuiStateOnOpen() {
        if (!isSuper || !getBaseMetaTileEntity().isServerSide()) {
            return;
        }
        if (autoPullItemList) {
            refreshItemList();
            return;
        }
        updateAllInformationSlots();
    }

    private void configureSuperWatcher() {
        if (!isSuper) {
            return;
        }
        if (stackWatcher != null) {
            stackWatcher.clear();
            if (MachineStats.machines.useStackWatcher && !autoPullItemList) {
                for (int i = 0; i < SIDE_SLOT_COUNT; i++) {
                    ItemStack stack = mInventory[i];
                    if (stack != null) {
                        stackWatcher.add(AEItemStack.create(stack));
                    }
                }
            }
        }
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    private void scheduleRecipeCheck(RecipeCheckReason reason) {
        for (IHatchWatcher watcher : watchers) {
            watcher.scheduleRecipeCheck(reason);
        }
    }

    @Override
    public CheckRecipeResult endRecipeProcessing(MTEMultiBlockBase controller) {
        if (!isSuper) return super.endRecipeProcessing(controller);
        boolean success = true;
        IMEMonitor<IAEItemStack> inventory = null;
        IEnergyGrid energy = null;
        try {
            for (int i = 0; i < SIDE_SLOT_COUNT; i++) {
                if (savedStackSizes[i] == 0) continue;
                ItemStack remaining = shadowInventory[i];
                int consumed = savedStackSizes[i] - (remaining == null ? 0 : remaining.stackSize);
                if (consumed <= 0) continue;

                if (inventory == null) {
                    AENetworkProxy proxy = getProxy();
                    inventory = proxy.getStorage()
                        .getItemInventory();
                    energy = proxy.getEnergy();
                }
                IAEItemStack request = AEItemStack.create(mInventory[i])
                    .setStackSize(consumed);
                IAEItemStack extracted = inventory.extractItems(request, Actionable.MODULATE, getRequestSource());
                long taken = extracted == null ? 0 : extracted.getStackSize();
                if (taken > 0) energy.extractAEPower(taken, Actionable.MODULATE, PowerMultiplier.CONFIG);
                success &= taken == consumed;
                mInventory[i + SIDE_SLOT_COUNT] = remaining == null || remaining.stackSize == 0 ? null : remaining;
            }
        } catch (GridAccessException ignored) {
            success = false;
        } finally {
            processingRecipe = false;
            Arrays.fill(savedStackSizes, 0);
            Arrays.fill(shadowInventory, null);
        }
        if (success) return CheckRecipeResultRegistry.SUCCESSFUL;
        controller.stopMachine(ShutDownReasonRegistry.CRITICAL_NONE);
        return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("gtnl.stocking_bus_fail_extraction");
    }

    @Override
    public String[] getInfoData() {
        String busStatusKey = getProxy() != null && getProxy().isActive()
            ? "gtnl.hatch.oredict_input_bus_me.info.online"
            : IGregTechDeviceInformation.encode("gtnl.hatch.oredict_input_bus_me.info.offline", getAEDiagnostics());
        return new String[] { busStatusKey,
            hasFilter()
                ? IGregTechDeviceInformation.encode(
                    "gtnl.hatch.oredict_input_bus_me.info.ore_dict.format",
                    EnumChatFormatting.GREEN + oreDict + EnumChatFormatting.RESET)
                : IGregTechDeviceInformation.encode(
                    "gtnl.hatch.oredict_input_bus_me.info.ore_dict.format",
                    IGregTechDeviceInformation.translatable("gtnl.hatch.oredict_input_bus_me.info.ore_dict.unset")) };
    }

}
