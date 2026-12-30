package com.science.gtnl.common.machine.hatch;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.text.DecimalFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.fluid.FluidStackTank;
import com.cleanroommc.modularui.utils.item.IItemHandlerModifiable;
import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.science.gtnl.api.IDistinctDualInputInventory;
import com.science.gtnl.api.IRecipeProcessingAwareDualHatch;
import com.science.gtnl.common.gui.modularui.hatch.SuperDualInputHatchMEGui;
import com.science.gtnl.common.me.MEItemView;
import com.science.gtnl.utils.enums.GTNLItemList;
import com.science.gtnl.utils.machine.FluidTankG;
import com.science.gtnl.utils.machine.ItemStackG;

import appeng.api.config.Actionable;
import appeng.api.implementations.IPowerChannelState;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStackWatcher;
import appeng.api.networking.storage.IStackWatcherHost;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IItemDisplayRegistry.ItemRenderHook;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.Dyes;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IDataCopyable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.objects.GTDualInputPattern;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.config.MachineStats;
import gregtech.common.tileentities.machines.IDualInputHatchWithPattern;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import gregtech.common.tileentities.machines.IHatchWatcher;
import gregtech.common.tileentities.machines.ISmartInputHatch;
import gregtech.common.tileentities.machines.RecipeCheckReason;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class SuperDualInputHatchME extends MTEHatchInputBus
    implements IDualInputHatchWithPattern, IRecipeProcessingAwareDualHatch, IDataCopyable, ISmartInputHatch,
    IPowerChannelState, IGridProxyable, IStackWatcherHost {

    public static int SLOT_COUNT = 100;
    static final int MAX_INT_STACKS = 10_000;
    public static final String COPIED_DATA_IDENTIFIER = "superStockingDualHatch";

    public boolean allowAuto;
    public boolean autoPullItemList;
    public boolean recipe;
    public boolean off;
    public boolean additionalConnection;

    public long minAutoPullItemAmount = 1;
    public long minAutoPullFluidAmount = 1;
    public int autoPullRefreshTime = 100;
    public int intmaxs = 3;

    public MachineSource requestSource;
    public AENetworkProxy gridProxy;

    public ItemStack[] i_mark = new ItemStack[SLOT_COUNT];
    public ItemStackG[] i_shadow = new ItemStackG[SLOT_COUNT];
    public ItemStack[] i_display = new ItemStack[SLOT_COUNT];
    public long[] i_saved = new long[SLOT_COUNT];
    public long[] i_stored = new long[SLOT_COUNT];

    public FluidStack[] f_mark = new FluidStack[SLOT_COUNT];
    public FluidTankG[] f_shadow = new FluidTankG[SLOT_COUNT];
    public FluidStack[] f_display = new FluidStack[SLOT_COUNT];
    public long[] f_saved = new long[SLOT_COUNT];
    public long[] f_stored = new long[SLOT_COUNT];

    public long[] i_client = new long[SLOT_COUNT];
    public long[] f_client = new long[SLOT_COUNT];
    private IStackWatcher watcher;
    private boolean wasReady = true;

    public DecimalFormat df2 = new DecimalFormat("#,###.00");
    public DecimalFormat df = new DecimalFormat("#,###");

    public ItemStackHandler inventoryHandlerMark = new ItemStackHandler(i_mark);
    public ItemStackHandler inventoryHandlerDisplay = new ItemStackHandler(i_display);
    @Getter
    private final Mui2ArrayItemHandler mui2FilterItemHandler = new Mui2ArrayItemHandler(i_mark) {

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            super.setStackInSlot(slot, GTUtility.copyAmount(1, stack));
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }
    };
    @Getter
    private final Mui2ArrayItemHandler mui2InformationItemHandler = new Mui2ArrayItemHandler(i_display);

    {
        Arrays.fill(i_stored, Long.MAX_VALUE);
        Arrays.fill(f_stored, Long.MAX_VALUE);

        for (int i = 0; i < SLOT_COUNT; i++) {
            f_shadow[i] = new FluidTankG();
        }
    }

    public SuperDualInputHatchME(int id, String name, String nameRegional, int tier, boolean autoPullAvailable) {
        super(id, name, nameRegional, tier, 1, new String[] { "" });
        allowAuto = autoPullAvailable;
    }

    public SuperDualInputHatchME(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures,
        boolean autoPullAvailable) {
        super(aName, aTier, 1, aDescription, aTextures);
        allowAuto = autoPullAvailable;
    }

    @Override
    public String getLocalNameKey() {
        if (!hasOwnLocalName()) return super.getLocalNameKey();
        return allowAuto ? "gtnl.hatch.super_dual_input_me.advanced.name" : "gtnl.hatch.super_dual_input_me.name";
    }

    @Override
    public String getLocalName() {
        if (!hasOwnLocalName()) return super.getLocalName();
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public String[] getDescription() {
        List<String> strings = new ObjectArrayList<>(8);
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.tooltip.0"));
        strings.add(
            StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.tooltip.1") + " "
                + GTValues.TIER_COLORS[mTier]
                + GTValues.VN[mTier]);
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.tooltip.2"));
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.tooltip.3"));

        if (allowAuto) {
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.auto_pull.tooltip.0"));
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.auto_pull.tooltip.1"));
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.auto_pull.tooltip.2"));
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.auto_pull.tooltip.3"));
        }

        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.tooltip.4"));
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_dual_input_me.tooltip.5"));
        return strings.toArray(new String[0]);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SuperDualInputHatchME(mName, mTier, mDescriptionArray, mTextures, allowAuto);
    }

    @Override
    public boolean needsPeriodicChecks() {
        return !MachineStats.machines.useStackWatcher;
    }

    @Override
    public void addWatcher(IHatchWatcher watcher) {
        watchers.add(watcher);
    }

    @Override
    public void removeWatcher(IHatchWatcher watcher) {
        watchers.remove(watcher);
    }

    private IStorageGrid getActiveStorage() {
        if (!isAllowedToWork() || !isActive()) return null;
        try {
            return getProxy().getStorage();
        } catch (GridAccessException e) {
            return null;
        }
    }

    private long stackLimit(long configured) {
        return Math.min(configured, (long) intmaxs * Integer.MAX_VALUE);
    }

    private IAEItemStack readItem(IMEMonitor<IAEItemStack> inventory, int slot, ItemStack config) {
        IAEItemStack result = null;
        if (config != null && inventory != null) {
            IAEItemStack request = AEItemStack.create(config)
                .setStackSize(stackLimit(i_stored[slot]));
            result = inventory.extractItems(request, Actionable.SIMULATE, getRequestSource());
        }
        i_display[slot] = result == null ? null : result.getItemStack();
        i_client[slot] = result == null ? 0 : result.getStackSize();
        return result;
    }

    private IAEFluidStack readFluid(IMEMonitor<IAEFluidStack> inventory, int slot) {
        IAEFluidStack result = null;
        if (f_mark[slot] != null && inventory != null) {
            IAEFluidStack request = AEFluidStack.create(f_mark[slot])
                .setStackSize(stackLimit(f_stored[slot]));
            result = inventory.extractItems(request, Actionable.SIMULATE, getRequestSource());
        }
        f_display[slot] = result == null ? null : result.getFluidStack();
        f_client[slot] = result == null ? 0 : result.getStackSize();
        return result;
    }

    public ItemStack updateInformationSlot(int slot, ItemStack stack) {
        IStorageGrid storage = getActiveStorage();
        readItem(storage == null ? null : storage.getItemInventory(), slot, stack);
        return i_display[slot];
    }

    public void updateInformationSlotF(int slot) {
        IStorageGrid storage = getActiveStorage();
        readFluid(storage == null ? null : storage.getFluidInventory(), slot);
    }

    public FluidStackTank createTankForFluidStack(FluidStack[] fluidStacks, int slotIndex, int capacity) {

        class IndexFluidStackTank extends FluidStackTank implements Supplier<Integer> {

            public IndexFluidStackTank(Supplier<FluidStack> getter, Consumer<FluidStack> setter, int capacity) {
                super(getter, setter, capacity);

            }

            @Override
            public Integer get() {

                return slotIndex;
            }
        }

        return new IndexFluidStackTank(() -> fluidStacks[slotIndex], (stack) -> {
            if (getBaseMetaTileEntity().isServerSide()) {
                return;
            }

            fluidStacks[slotIndex] = stack;
        }, capacity);

    }

    public List<IFluidTank> createFluidTankList(FluidStack[] fluidStacks, int capacity) {
        ObjectArrayList<IFluidTank> fluidTanks = new ObjectArrayList<>(SLOT_COUNT);
        for (int slotIndex = 0; slotIndex < SLOT_COUNT; slotIndex++) {
            fluidTanks.add(createTankForFluidStack(fluidStacks, slotIndex, capacity));
        }
        return fluidTanks;
    }

    public boolean isAllowedToWork() {
        IGregTechTileEntity igte = getBaseMetaTileEntity();

        return igte != null && igte.isAllowedToWork();
    }

    @Override
    public int getCircuitSlot() {
        return 0;
    }

    @Override
    public int getCircuitSlotX() {
        return 8;
    }

    @Override
    public int getCircuitSlotY() {
        return 82;
    }

    @Override
    public int getGUIWidth() {
        return 392;
    }

    @Override
    public int getGUIHeight() {
        return 179;
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings uiSettings) {
        refreshGuiStateOnOpen();
        return new SuperDualInputHatchMEGui(this).build(data, syncManager, uiSettings);
    }

    public void setAutoPullItemList(boolean pullItemList) {
        autoPullItemList = pullItemList;
        if (autoPullItemList) {
            refreshAutoPull();
        } else {
            Arrays.fill(i_mark, null);
            Arrays.fill(f_mark, null);
            clearItemDisplayData();
            clearFluidDisplayData();
            configureWatchers();
        }
    }

    public int getDualSlotCountForGui() {
        return SLOT_COUNT;
    }

    public boolean isAutoPullItemListForGui() {
        return autoPullItemList;
    }

    public long getMinAutoPullItemAmountForGui() {
        return minAutoPullItemAmount;
    }

    public void setMinAutoPullItemAmountForGui(long amount) {
        minAutoPullItemAmount = Math.max(1L, amount);
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    public long getMinAutoPullFluidAmountForGui() {
        return minAutoPullFluidAmount;
    }

    public void setMinAutoPullFluidAmountForGui(long amount) {
        minAutoPullFluidAmount = Math.max(1L, amount);
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    public int getAutoPullRefreshTimeForGui() {
        return autoPullRefreshTime;
    }

    public void setAutoPullRefreshTimeForGui(int refreshTime) {
        autoPullRefreshTime = Math.max(1, refreshTime);
    }

    public int getIntMaxScaleForGui() {
        return intmaxs;
    }

    public void setIntMaxScaleForGui(int value) {
        intmaxs = clampScale(value);
        updateAllInformationSlots();
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    public ItemStack getFilterItemForGui(int slot) {
        if (slot < 0 || slot >= i_mark.length) {
            return null;
        }
        return i_mark[slot];
    }

    public void setFilterItemForGui(int slot, ItemStack stack) {
        if (slot < 0 || slot >= i_mark.length) {
            return;
        }
        mui2FilterItemHandler.setStackInSlot(slot, stack);
        updateInformationSlot(slot, i_mark[slot]);
        configureWatchers();
    }

    public ItemStack getInformationItemForGui(int slot) {
        if (slot < 0 || slot >= i_display.length) {
            return null;
        }
        return i_display[slot];
    }

    public long getInformationItemAmountForGui(int slot) {
        if (slot < 0 || slot >= i_client.length) {
            return 0L;
        }
        return i_client[slot];
    }

    public boolean containsFilterItemForGui(ItemStack stack) {
        for (int i = 0; i < SLOT_COUNT; ++i) {
            if (GTUtility.areStacksEqual(i_mark[i], stack, false)) return true;
        }
        return false;
    }

    public long getStoredItemStackSizeForGui(int slot) {
        if (slot < 0 || slot >= i_stored.length) {
            return Long.MAX_VALUE;
        }
        return i_stored[slot];
    }

    public void setStoredItemStackSizeForGui(int slot, long stackSize) {
        if (slot < 0 || slot >= i_stored.length) {
            return;
        }
        i_stored[slot] = Math.max(1L, stackSize);
        updateInformationSlot(slot, i_mark[slot]);
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    public FluidStack getFilterFluidForGui(int slot) {
        if (slot < 0 || slot >= f_mark.length) {
            return null;
        }
        return f_mark[slot];
    }

    public void setFilterFluidForGui(int slot, FluidStack fluid) {
        if (slot < 0 || slot >= f_mark.length) {
            return;
        }
        f_mark[slot] = fluid;
        updateInformationSlotF(slot);
        configureWatchers();
    }

    public FluidStack getInformationFluidForGui(int slot) {
        if (slot < 0 || slot >= f_display.length) {
            return null;
        }
        return f_display[slot];
    }

    public long getInformationFluidAmountForGui(int slot) {
        if (slot < 0 || slot >= f_client.length) {
            return 0L;
        }
        return f_client[slot];
    }

    public boolean containsFilterFluidForGui(FluidStack fluid) {
        for (int i = 0; i < SLOT_COUNT; ++i) {
            if (GTUtility.areFluidsEqual(f_mark[i], fluid, false)) {
                return true;
            }
        }
        return false;
    }

    public long getStoredFluidStackSizeForGui(int slot) {
        if (slot < 0 || slot >= f_stored.length) {
            return Long.MAX_VALUE;
        }
        return f_stored[slot];
    }

    public void setStoredFluidStackSizeForGui(int slot, long stackSize) {
        if (slot < 0 || slot >= f_stored.length) {
            return;
        }
        f_stored[slot] = Math.max(1L, stackSize);
        updateInformationSlotF(slot);
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    private void refreshAutoPull() {
        IStorageGrid storage = getActiveStorage();
        if (storage == null) {
            clearItemDisplayData();
            clearFluidDisplayData();
            return;
        }

        boolean changed = false;
        int index = 0;
        long itemMinimum = Math.max(1L, minAutoPullItemAmount);
        for (IAEItemStack entry : MEItemView.readOnly(storage.getItemInventory())) {
            if (entry.getStackSize() < itemMinimum) continue;
            ItemStack item = entry.getItemStack();
            if (!GTUtility.areStacksEqual(i_mark[index], item)) {
                i_mark[index] = GTUtility.copyAmount(1, item);
                changed = true;
            }
            i_client[index] = Math.min(stackLimit(i_stored[index]), entry.getStackSize());
            item.stackSize = (int) Math.min(Integer.MAX_VALUE, i_client[index]);
            i_display[index] = item;
            if (++index == SLOT_COUNT) break;
        }
        for (int i = index; i < SLOT_COUNT; i++) {
            changed |= i_mark[i] != null;
            i_mark[i] = null;
            i_display[i] = null;
            i_client[i] = 0;
        }

        index = 0;
        long fluidMinimum = Math.max(1L, minAutoPullFluidAmount);
        for (IAEFluidStack entry : storage.getFluidInventory()
            .getStorageList()) {
            if (entry.getStackSize() < fluidMinimum) continue;
            FluidStack fluid = entry.getFluidStack();
            if (!GTUtility.areFluidsEqual(f_mark[index], fluid)) {
                f_mark[index] = GTUtility.copyAmount(1, fluid);
                changed = true;
            }
            f_client[index] = Math.min(stackLimit(f_stored[index]), entry.getStackSize());
            fluid.amount = (int) Math.min(Integer.MAX_VALUE, f_client[index]);
            f_display[index] = fluid;
            if (++index == SLOT_COUNT) break;
        }
        for (int i = index; i < SLOT_COUNT; i++) {
            changed |= f_mark[i] != null;
            f_mark[i] = null;
            f_display[i] = null;
            f_client[i] = 0;
        }
        if (changed) configureWatchers();
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTimer) {
        if (getBaseMetaTileEntity().isServerSide()) {
            boolean ready = isAllowedToWork() && isActive();
            if (ready && !wasReady) scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
            wasReady = ready;
            if (autoPullItemList && aTimer % autoPullRefreshTime == 0) refreshAutoPull();
            if (aTimer % 20 == 0) {
                getBaseMetaTileEntity().setActive(isActive());
            }
        }

        super.onPostTick(aBaseMetaTileEntity, aTimer);
    }

    public BaseActionSource getRequestSource() {
        if (requestSource == null) requestSource = new MachineSource((IActionHost) getBaseMetaTileEntity());
        return requestSource;
    }

    @Override
    public void updateWatcher(IStackWatcher newWatcher) {
        watcher = newWatcher;
        configureWatchers();
    }

    @Override
    public void onStackChange(IItemList stacks, IAEStack fullStack, IAEStack diffStack, BaseActionSource source,
        StorageChannel channel) {
        if (diffStack.getStackSize() > 0) {
            scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
        }
    }

    private void configureWatchers() {
        if (watcher != null) {
            watcher.clear();
            if (MachineStats.machines.useStackWatcher) {
                for (ItemStack stack : i_mark) {
                    if (stack != null) watcher.add(AEItemStack.create(stack));
                }
                for (FluidStack fluid : f_mark) {
                    if (fluid != null) watcher.add(AEFluidStack.create(fluid));
                }
            }
        }
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    private void scheduleRecipeCheck(RecipeCheckReason reason) {
        for (IHatchWatcher hatchWatcher : watchers) {
            hatchWatcher.scheduleRecipeCheck(reason);
        }
    }

    @Override
    public void startRecipeProcessing() {
        if (recipe || off) return;
        refreshInputs(true);
    }

    public void updateAllInformationSlots() {
        refreshInputs(false);
    }

    private void refreshInputs(boolean capture) {
        IStorageGrid storage = getActiveStorage();
        if (storage == null) {
            clearItemDisplayData();
            clearFluidDisplayData();
            return;
        }

        IMEMonitor<IAEItemStack> items = storage.getItemInventory();
        IMEMonitor<IAEFluidStack> fluids = storage.getFluidInventory();
        for (int i = 0; i < SLOT_COUNT; i++) {
            IAEItemStack item = readItem(items, i, i_mark[i]);
            IAEFluidStack fluid = readFluid(fluids, i);
            if (!capture) continue;

            i_shadow[i] = item == null ? null : ItemStackG.fromAE(item, intmaxs);
            i_saved[i] = item == null ? 0 : item.getStackSize();
            f_shadow[i].setFluid(null);
            if (fluid != null) f_shadow[i].fromAE(fluid, intmaxs);
            f_saved[i] = fluid == null ? 0 : fluid.getStackSize();
        }
        if (capture) recipe = true;
    }

    @Override
    public CheckRecipeResult endRecipeProcessing(MTEMultiBlockBase controller) {
        if (!recipe) return CheckRecipeResultRegistry.SUCCESSFUL;
        recipe = false;

        IStorageGrid storage = null;
        IMEMonitor<IAEItemStack> items = null;
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (i_saved[i] == 0) continue;
            var stacks = i_shadow[i].arr;
            long consumed = i_saved[i] - i_shadow[i].stackSize();
            if (consumed == 0) continue;
            if (storage == null) storage = getActiveStorage();
            if (storage == null || consumed < 0 || consumed > i_saved[i]) {
                return extractionFailed(controller, "gtnl.stocking_bus_fail_extraction");
            }
            if (items == null) items = storage.getItemInventory();
            IAEItemStack request = AEItemStack.create(stacks.get(0))
                .setStackSize(consumed);
            IAEItemStack extracted = items.extractItems(request, Actionable.MODULATE, getRequestSource());
            if (extracted == null || extracted.getStackSize() != consumed) {
                return extractionFailed(controller, "gtnl.stocking_bus_fail_extraction");
            }
            readItem(items, i, i_mark[i]);
        }

        IMEMonitor<IAEFluidStack> fluids = null;
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (f_saved[i] == 0) continue;
            var stacks = f_shadow[i].arr;
            long consumed = f_saved[i] - f_shadow[i].getFluidAmount();
            if (consumed == 0) continue;
            if (storage == null) storage = getActiveStorage();
            if (storage == null || consumed < 0 || consumed > f_saved[i]) {
                return extractionFailed(controller, "gtnl.stocking_hatch_fail_extraction");
            }
            if (fluids == null) fluids = storage.getFluidInventory();
            IAEFluidStack request = AEFluidStack.create(stacks.get(0))
                .setStackSize(consumed);
            IAEFluidStack extracted = fluids.extractItems(request, Actionable.MODULATE, getRequestSource());
            if (extracted == null || extracted.getStackSize() != consumed) {
                return extractionFailed(controller, "gtnl.stocking_hatch_fail_extraction");
            }
            readFluid(fluids, i);
        }
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private CheckRecipeResult extractionFailed(MTEMultiBlockBase controller, String reason) {
        controller.stopMachine(ShutDownReasonRegistry.CRITICAL_NONE);
        return SimpleCheckRecipeResult.ofFailurePersistOnShutdown(reason);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        getProxy().onReady();
    }

    @Override
    public Iterator<? extends IDualInputInventoryWithPattern> inventories() {
        return isEmpty() ? Collections.emptyIterator() : getItr();
    }

    public boolean isEmpty() {
        if (off || !recipe) return true;
        for (ItemStackG items : i_shadow) {
            if (items != null && !items.isEmpty()) return false;
        }
        for (FluidTankG tank : f_shadow) {
            if (!tank.isEmpty()) return false;
        }
        return true;
    }

    // AE creates a separate stack for every split. The circuit is a separate physical slot.
    private final IDistinctDualInputInventory inventory = new IDistinctDualInputInventory() {

        @Override
        public boolean shouldBeCached() {
            return false;
        }

        @Override
        public boolean isEmpty() {
            return SuperDualInputHatchME.this.isEmpty();
        }

        @Override
        public ItemStack[] getItemInputs() {
            ItemStack circuit = getStackInSlot(getCircuitSlot());
            int size = circuit == null ? 0 : 1;
            for (ItemStackG items : i_shadow) {
                if (items == null) continue;
                if (items.arr.size() > 1) items.adjust();
                if (!items.isEmpty()) size += items.arr.size();
            }
            if (size == 0) return GTValues.emptyItemStackArray;

            ItemStack[] inputs = new ItemStack[size];
            int offset = 0;
            for (ItemStackG items : i_shadow) {
                if (items == null) continue;
                int count = items.arr.size();
                if (count == 1) {
                    ItemStack stack = items.arr.get(0);
                    if (stack.stackSize > 0) inputs[offset++] = stack;
                } else if (count > 1) {
                    items.arr.getElements(0, inputs, offset, count);
                    offset += count;
                }
            }
            if (circuit != null) inputs[offset] = circuit;
            return inputs;
        }

        @Override
        public FluidStack[] getFluidInputs() {
            int size = 0;
            for (FluidTankG tank : f_shadow) {
                if (tank.arr.size() > 1) tank.adjust();
                if (!tank.isEmpty()) size += tank.arr.size();
            }
            if (size == 0) return GTValues.emptyFluidStackArray;

            FluidStack[] inputs = new FluidStack[size];
            int offset = 0;
            for (FluidTankG tank : f_shadow) {
                int count = tank.arr.size();
                if (count == 1) {
                    FluidStack stack = tank.arr.get(0);
                    if (stack.amount > 0) inputs[offset++] = stack;
                } else if (count > 1) {
                    tank.arr.getElements(0, inputs, offset, count);
                    offset += count;
                }
            }
            return inputs;
        }

        @Override
        public GTDualInputPattern getPatternInputs() {
            return new GTDualInputPattern(getItemInputs(), getFluidInputs());
        }
    };

    public Iterator<? extends IDualInputInventoryWithPattern> getItr() {
        return Collections.singleton(inventory)
            .iterator();
    }

    @Override
    public Optional<IDualInputInventory> getFirstNonEmptyInventory() {
        return isEmpty() ? Optional.empty() : Optional.of(inventory);
    }

    @Override
    public boolean supportsFluids() {
        return true;
    }

    @Override
    public ItemStack[] getSharedItems() {
        return GTValues.emptyItemStackArray;
    }

    public void setProcessingLogic(ProcessingLogic pl) {}

    @Override
    public AENetworkProxy getProxy() {

        if (gridProxy == null) {
            if (getBaseMetaTileEntity() instanceof IGridProxyable) {
                gridProxy = new AENetworkProxy(
                    this,
                    "proxy",
                    allowAuto ? GTNLItemList.AdvancedSuperDualInputHatchME.get(1)
                        : GTNLItemList.SuperDualInputHatchME.get(1),
                    true);
                gridProxy.setFlags(GridFlags.REQUIRE_CHANNEL);
                updateValidGridProxySides();
                if (getBaseMetaTileEntity().getWorld() != null) gridProxy.setOwner(
                    getBaseMetaTileEntity().getWorld()
                        .getPlayerEntityByName(getBaseMetaTileEntity().getOwnerName()));
            }
        }
        return this.gridProxy;
    }

    @Override
    public boolean isPowered() {
        return getProxy().isPowered();
    }

    @Override
    public boolean isActive() {
        return getProxy().isActive();
    }

    public void updateValidGridProxySides() {

        if (additionalConnection) {
            getProxy().setValidSides(EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN)));
        } else {
            getProxy().setValidSides(EnumSet.of(getBaseMetaTileEntity().getFrontFacing()));
        }
    }

    private static int clampScale(int value) {
        return Math.max(1, Math.min(MAX_INT_STACKS, value));
    }

    // World saves and data sticks use the same sparse slot limits.
    private void writeLimits(NBTTagCompound tag) {
        tag.setInteger("intmaxs", intmaxs);
        tag.setTag("i_stored", writeSlotLimits(i_stored));
        tag.setTag("f_stored", writeSlotLimits(f_stored));
    }

    private static NBTTagList writeSlotLimits(long[] limits) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < limits.length; i++) {
            if (limits[i] == Long.MAX_VALUE) continue;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("slot", i);
            entry.setLong("size", limits[i]);
            list.appendTag(entry);
        }
        return list;
    }

    private void readLimits(NBTTagCompound tag) {
        if (tag.hasKey("intmaxs")) intmaxs = clampScale(tag.getInteger("intmaxs"));
        readSlotLimits(tag.getTagList("i_stored", 10), i_stored);
        readSlotLimits(tag.getTagList("f_stored", 10), f_stored);
    }

    private static void readSlotLimits(NBTTagList list, long[] limits) {
        Arrays.fill(limits, Long.MAX_VALUE);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getInteger("slot");
            long size = entry.getLong("size");
            if (slot >= 0 && slot < limits.length && size > 0) limits[slot] = size;
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        aNBT.setBoolean("additionalConnection", additionalConnection);
        aNBT.setBoolean("allowAuto", allowAuto);
        super.saveNBTData(aNBT);

        writeLimits(aNBT);
        NBTTagList nbtTagList = new NBTTagList();
        for (int i = 0; i < SLOT_COUNT; i++) {
            FluidStack fluidStack = f_mark[i];
            if (fluidStack == null) {
                nbtTagList.appendTag(new NBTTagCompound());
                continue;
            }
            NBTTagCompound fluidTag = fluidStack.writeToNBT(new NBTTagCompound());
            if (f_mark[i] != null) fluidTag.setInteger("informationAmount", f_mark[i].amount);
            nbtTagList.appendTag(fluidTag);
        }
        aNBT.setTag("storedFluids", nbtTagList);

        nbtTagList = new NBTTagList();
        for (int i = 0; i < SLOT_COUNT; i++) {
            nbtTagList.appendTag(GTUtility.saveItem(i_mark[i]));
        }
        aNBT.setTag("storedItems", nbtTagList);

        int[] sizesf = new int[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; ++i) sizesf[i] = f_display[i] == null ? 0 : f_display[i].amount;
        aNBT.setIntArray("sizesF", sizesf);
        int[] sizes = new int[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; ++i) sizes[i] = i_display[i] == null ? 0 : i_display[i].stackSize;
        aNBT.setIntArray("sizes", sizes);

        ByteBuffer b = ByteBuffer.allocate(Long.SIZE / Byte.SIZE * SLOT_COUNT);
        for (long l : i_client) {
            b.putLong(l);
        }
        aNBT.setByteArray("clientDisplayValue", b.array());

        b = ByteBuffer.allocate(Long.SIZE / Byte.SIZE * SLOT_COUNT);
        for (long l : f_client) {
            b.putLong(l);
        }
        aNBT.setByteArray("clientDisplayValueF", b.array());

        aNBT.setLong("itemMinAmount", minAutoPullItemAmount);
        aNBT.setLong("fluidMinAmount", minAutoPullFluidAmount);
        aNBT.setBoolean("autoPull", autoPullItemList);

        aNBT.setInteger("refreshTime", autoPullRefreshTime);

        getProxy().writeToNBT(aNBT);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        autoPullItemList = aNBT.getBoolean("autoPull");
        if (aNBT.hasKey("refreshTime")) {
            setAutoPullRefreshTimeForGui(aNBT.getInteger("refreshTime"));
        }
        readLimits(aNBT);
        additionalConnection = aNBT.getBoolean("additionalConnection");
        allowAuto = aNBT.getBoolean("allowAuto");
        minAutoPullItemAmount = aNBT.getLong("itemMinAmount");
        minAutoPullFluidAmount = aNBT.getLong("fluidMinAmount");
        if (aNBT.hasKey("proxy")) getProxy().readFromNBT(aNBT);
        super.loadNBTData(aNBT);

        if (aNBT.hasKey("storedFluids")) {
            NBTTagList nbtTagList = aNBT.getTagList("storedFluids", 10);
            int c = Math.min(nbtTagList.tagCount(), SLOT_COUNT);
            for (int i = 0; i < c; i++) {
                NBTTagCompound nbtTagCompound = nbtTagList.getCompoundTagAt(i);
                FluidStack fluidStack = GTUtility.loadFluid(nbtTagCompound);
                f_mark[i] = fluidStack;

                if (nbtTagCompound.hasKey("informationAmount")) {
                    int informationAmount = nbtTagCompound.getInteger("informationAmount");
                    f_mark[i] = GTUtility.copyAmount(informationAmount, fluidStack);
                }
            }
        }

        if (aNBT.hasKey("storedItems")) {
            NBTTagList nbtTagList = aNBT.getTagList("storedItems", 10);
            int c = Math.min(nbtTagList.tagCount(), SLOT_COUNT);
            for (int i = 0; i < c; i++) {
                NBTTagCompound nbtTagCompound = nbtTagList.getCompoundTagAt(i);
                mui2FilterItemHandler.setStackInSlot(i, GTUtility.loadItem(nbtTagCompound));
            }
        }

        if (aNBT.hasKey("sizesF")) {
            int[] size = aNBT.getIntArray("sizesF");
            for (int i = 0; i < SLOT_COUNT && i < size.length; i++) {
                if (f_mark[i] != null) {
                    f_display[i] = f_mark[i].copy();
                    f_display[i].amount = size[i];

                }

            }
        }

        if (aNBT.hasKey("sizes")) {
            int[] size = aNBT.getIntArray("sizes");
            for (int i = 0; i < SLOT_COUNT && i < size.length; i++) {
                if (i_mark[i] != null) {
                    i_display[i] = i_mark[i].copy();
                    i_display[i].stackSize = size[i];
                }

            }
        }
        readDisplayAmounts(aNBT.getByteArray("clientDisplayValue"), i_client);
        readDisplayAmounts(aNBT.getByteArray("clientDisplayValueF"), f_client);
    }

    private static void readDisplayAmounts(byte[] data, long[] amounts) {
        LongBuffer values = ByteBuffer.wrap(data)
            .asLongBuffer();
        int count = Math.min(values.remaining(), amounts.length);
        values.get(amounts, 0, count);
        Arrays.fill(amounts, count, amounts.length, 0L);
    }

    protected void refreshGuiStateOnOpen() {
        if (!getBaseMetaTileEntity().isServerSide()) {
            return;
        }
        if (autoPullItemList) refreshAutoPull();
        else updateAllInformationSlots();
    }

    protected void clearItemDisplayData() {
        Arrays.fill(i_display, null);
        Arrays.fill(i_client, 0L);
    }

    protected void clearFluidDisplayData() {
        Arrays.fill(f_display, null);
        Arrays.fill(f_client, 0L);
    }

    public long[] getInformationItemAmountsForGui() {
        return i_client.clone();
    }

    public void setInformationItemAmountsForGui(long[] amounts) {
        if (amounts == null) {
            Arrays.fill(i_client, 0L);
            return;
        }
        System.arraycopy(amounts, 0, i_client, 0, Math.min(i_client.length, amounts.length));
        if (amounts.length < i_client.length) {
            Arrays.fill(i_client, amounts.length, i_client.length, 0L);
        }
    }

    public long[] getInformationFluidAmountsForGui() {
        return f_client.clone();
    }

    public void setInformationFluidAmountsForGui(long[] amounts) {
        if (amounts == null) {
            Arrays.fill(f_client, 0L);
            return;
        }
        System.arraycopy(amounts, 0, f_client, 0, Math.min(f_client.length, amounts.length));
        if (amounts.length < f_client.length) {
            Arrays.fill(f_client, amounts.length, f_client.length, 0L);
        }
    }

    public static class Mui2ArrayItemHandler implements IItemHandlerModifiable {

        private final ItemStack[] stacks;

        public Mui2ArrayItemHandler(ItemStack[] stacks) {
            this.stacks = stacks;
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            validateSlot(slot);
            stacks[slot] = stack;
        }

        @Override
        public int getSlots() {
            return stacks.length;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            validateSlot(slot);
            return stacks[slot];
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack == null) {
                return null;
            }
            validateSlot(slot);
            ItemStack existing = stacks[slot];
            if (existing != null && !GTUtility.areStacksEqual(existing, stack, true)) {
                return stack;
            }
            int limit = Math.min(getSlotLimit(slot), stack.getMaxStackSize());
            int existingAmount = existing == null ? 0 : existing.stackSize;
            int insertAmount = Math.min(stack.stackSize, limit - existingAmount);
            if (insertAmount <= 0) {
                return stack;
            }
            if (!simulate) {
                ItemStack changed = existing == null ? stack.copy() : existing.copy();
                changed.stackSize = existingAmount + insertAmount;
                stacks[slot] = changed;
            }
            if (insertAmount == stack.stackSize) {
                return null;
            }
            ItemStack remainder = stack.copy();
            remainder.stackSize -= insertAmount;
            return remainder;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            validateSlot(slot);
            if (amount <= 0 || stacks[slot] == null) {
                return null;
            }
            ItemStack existing = stacks[slot];
            int extractAmount = Math.min(amount, existing.stackSize);
            ItemStack extracted = existing.copy();
            extracted.stackSize = extractAmount;
            if (!simulate) {
                if (extractAmount >= existing.stackSize) {
                    stacks[slot] = null;
                } else {
                    existing.stackSize -= extractAmount;
                }
            }
            return extracted;
        }

        @Override
        public int getSlotLimit(int slot) {
            validateSlot(slot);
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            validateSlot(slot);
            return true;
        }

        private void validateSlot(int slot) {
            if (slot < 0 || slot >= stacks.length) {
                throw new RuntimeException("Slot " + slot + " not in valid range");
            }
        }
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {

        return getProxy().getNode();
    }

    @Override
    public void securityBreak() {

    }

    @Override
    public DimensionalCoord getLocation() {

        return new DimensionalCoord((TileEntity) this.getBaseMetaTileEntity());
    }

    @Override
    public ITexture[] getTexturesActive(ITexture aBaseTexture) {
        return getTexturesInactive(aBaseTexture);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture aBaseTexture) {
        return new ITexture[] { aBaseTexture, TextureFactory.of(Textures.BlockIcons.OVERLAY_ME_CRAFTING_INPUT_BUFFER) };
    }

    public static class HookHolder {

        public static ItemRenderHook SKIP_ITEM_STACK_SIZE_HOOK = new ItemRenderHook() {

            @Override
            public boolean renderOverlay(FontRenderer fr, TextureManager tm, ItemStack is, int x, int y) {
                return true;
            }

            @Override
            public boolean showStackSize(ItemStack is) {
                return false;
            }
        };
    }

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer aPlayer,
        float aX, float aY, float aZ, ItemStack is) {
        additionalConnection = !additionalConnection;
        updateValidGridProxySides();
        aPlayer.addChatComponentMessage(
            new ChatComponentTranslation("GT5U.hatch.additionalConnection." + additionalConnection));
        return true;
    }

    @Override
    public void onEnableWorking() {}

    @Override
    public void onColorChangeServer(byte aColor) {
        updateAE2ProxyColor();
    }

    public void updateAE2ProxyColor() {
        AENetworkProxy proxy = getProxy();
        byte color = this.getColor();
        if (color == -1) {
            proxy.setColor(AEColor.Transparent);
        } else {
            proxy.setColor(AEColor.values()[Dyes.transformDyeIndex(color)]);
        }
        if (proxy.getNode() != null) {
            proxy.getNode()
                .updateState();
        }
    }

    @Override
    public void onLeftclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer) {
        if (aPlayer instanceof EntityPlayerMP) {
            ItemStack dataStick = aPlayer.inventory.getCurrentItem();
            if (ItemList.Tool_DataStick.isStackEqual(dataStick, false, true)) {
                dataStick.stackTagCompound = this.getCopiedData(aPlayer);
                dataStick.setStackDisplayName("Super Dual Input Hatch ME Link Configuration");
                aPlayer.addChatMessage(new ChatComponentTranslation("GT5U.machines.output_bus.saved"));
            }
        }
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer, ForgeDirection side,
        float aX, float aY, float aZ) {
        if (!(aPlayer instanceof EntityPlayerMP)) {
            this.openGui(aPlayer);
            return this.onRightclick(aBaseMetaTileEntity, aPlayer);
        } else {
            ItemStack dataStick = aPlayer.inventory.getCurrentItem();
            if (!ItemList.Tool_DataStick.isStackEqual(dataStick, false, true)) {
                this.openGui(aPlayer);
                return this.onRightclick(aBaseMetaTileEntity, aPlayer);
            } else if (!this.pasteCopiedData(aPlayer, dataStick.stackTagCompound)) {
                return false;
            } else {
                aPlayer.addChatMessage(new ChatComponentTranslation("GT5U.machines.output_bus.loaded"));
                return true;
            }
        }
    }

    @Override
    public String getCopiedDataIdentifier(EntityPlayer player) {
        return COPIED_DATA_IDENTIFIER;
    }

    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound aNBT) {
        if (aNBT == null || !COPIED_DATA_IDENTIFIER.equals(aNBT.getString("type"))) return false;
        ItemStack circuit = GTUtility.loadItem(aNBT, "circuit");
        if (GTUtility.isStackInvalid(circuit)) circuit = null;

        readLimits(aNBT);
        if (allowAuto) {
            autoPullItemList = aNBT.getBoolean("autoPull");
            minAutoPullItemAmount = aNBT.getLong("itemMinStackSize");
            minAutoPullFluidAmount = aNBT.getLong("fluidMinStackSize");
            // Data sticks created before refreshTime was implemented should not cause stocking buses to
            // spam divide by zero errors
            if (aNBT.hasKey("refreshTime")) {
                setAutoPullRefreshTimeForGui(aNBT.getInteger("refreshTime"));
            }
        }

        additionalConnection = aNBT.getBoolean("additionalConnection");
        if (!autoPullItemList) {
            Arrays.fill(i_mark, null);
            Arrays.fill(f_mark, null);
            NBTTagList stockingItems = aNBT.getTagList("itemsToStock", 10);
            for (int i = 0; i < Math.min(stockingItems.tagCount(), SLOT_COUNT); i++) {
                mui2FilterItemHandler.setStackInSlot(i, GTUtility.loadItem(stockingItems.getCompoundTagAt(i)));
            }

            NBTTagList stockingFluids = aNBT.getTagList("fluidsToStock", 10);
            for (int i = 0; i < Math.min(stockingFluids.tagCount(), SLOT_COUNT); i++) {
                f_mark[i] = GTUtility.loadFluid(stockingFluids.getCompoundTagAt(i));
            }
        }
        setInventorySlotContents(getCircuitSlot(), circuit);
        updateValidGridProxySides();
        byte color = aNBT.getByte("color");
        this.getBaseMetaTileEntity()
            .setColorization(color);
        if (autoPullItemList) refreshAutoPull();
        else updateAllInformationSlots();
        configureWatchers();
        return true;
    }

    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        NBTTagCompound aNBT = new NBTTagCompound();
        aNBT.setString("type", COPIED_DATA_IDENTIFIER);
        writeLimits(aNBT);
        aNBT.setBoolean("autoPull", autoPullItemList);
        aNBT.setLong("itemMinStackSize", minAutoPullItemAmount);
        aNBT.setLong("fluidMinStackSize", minAutoPullFluidAmount);
        aNBT.setBoolean("additionalConnection", additionalConnection);
        aNBT.setInteger("refreshTime", autoPullRefreshTime);
        aNBT.setByte("color", this.getColor());
        aNBT.setTag("circuit", GTUtility.saveItem(getStackInSlot(getCircuitSlot())));

        NBTTagList stockingItems = new NBTTagList();
        NBTTagList stockingFluids = new NBTTagList();

        if (!autoPullItemList) {
            for (int index = 0; index < SLOT_COUNT; index++) {
                FluidStack fluidStack = f_mark[index];
                NBTTagCompound tag = new NBTTagCompound();
                if (fluidStack != null) fluidStack.writeToNBT(tag);
                stockingFluids.appendTag(tag);
            }
            aNBT.setTag("fluidsToStock", stockingFluids);

            for (int index = 0; index < SLOT_COUNT; index++) {
                stockingItems.appendTag(GTUtility.saveItem(i_mark[index]));
            }
            aNBT.setTag("itemsToStock", stockingItems);
        }
        return aNBT;
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        if (!allowAuto) {
            super.getWailaBody(itemStack, currenttip, accessor, config);
            return;
        }

        NBTTagCompound tag = accessor.getNBTData();
        boolean autopull = tag.getBoolean("autoPull");
        long itemMinSize = tag.getLong("itemMinAmount");
        long fluidMinSize = tag.getLong("fluidMinAmount");
        currenttip.add(
            StatCollector.translateToLocal("GT5U.waila.stocking_bus.auto_pull." + (autopull ? "enabled" : "disabled")));
        if (autopull) {
            currenttip.add(
                StatCollector.translateToLocalFormatted(
                    "gtnl.hatch.super_dual_input_me.auto_pull.item_min_amount",
                    NumberFormatUtil.formatNumber(itemMinSize)));
            currenttip.add(
                StatCollector.translateToLocalFormatted(
                    "gtnl.hatch.super_dual_input_me.auto_pull.fluid_min_amount",
                    NumberFormatUtil.formatNumber(fluidMinSize)));
        }
        super.getWailaBody(itemStack, currenttip, accessor, config);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        if (!allowAuto) {
            super.getWailaNBTData(player, tile, tag, world, x, y, z);
            return;
        }

        tag.setBoolean("autoPull", autoPullItemList);
        tag.setLong("itemMinAmount", minAutoPullItemAmount);
        tag.setLong("fluidMinAmount", minAutoPullFluidAmount);
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
    }

    @Override
    public void trunOffME() {
        off = true;
    }

    @Override
    public void trunONME() {
        off = false;
    }

    @Override
    public void onFacingChange() {
        updateValidGridProxySides();
    }

}
