package com.science.gtnl.common.machine.hatch;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;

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
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidTank;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.fluid.FluidStackTank;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.science.gtnl.common.gui.modularui.hatch.SuperInputHatchMEGui;
import com.science.gtnl.utils.enums.GTNLItemList;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStackWatcher;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.Platform;
import appeng.util.item.AEFluidStack;
import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.IConfigurationCircuitSupport;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.OCMethod;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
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
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.common.tileentities.machines.RecipeCheckReason;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class SuperInputHatchME extends MTEHatchInputME implements IConfigurationCircuitSupport {

    public static int SLOT_COUNT = 100;
    public static final FluidStack[] EMPTY_FLUID_STACK = new FluidStack[0];
    public static final FluidTankInfo[] EMPTY_FLUID_TANK_INFOS = new FluidTankInfo[0];

    public FluidStack[] storedFluids = new FluidStack[SLOT_COUNT];
    public FluidStack[] storedInformationFluids = new FluidStack[SLOT_COUNT];
    public int[] storedStackSizes = new int[SLOT_COUNT];
    {
        Arrays.fill(storedStackSizes, Integer.MAX_VALUE);
    }

    // these two fields should ALWAYS be mutated simultaneously
    // in most cases, you should call setSavedFluid() instead of trying to write to the array directly
    // a desync of these two fields can lead to catastrophe
    public FluidStack[] shadowStoredFluids = new FluidStack[SLOT_COUNT];
    public int[] savedStackSizes = new int[SLOT_COUNT];
    private IStackWatcher watcher;

    public boolean additionalConnection = false;

    // GT uses a private refresh loop tied to its own 16 slots. Only run the 100-slot loop here.
    private boolean autoPullEnabled;

    private boolean justHadNewFluids = false;

    public SuperInputHatchME(int aID, boolean autoPullAvailable, String aName, String aNameRegional) {
        super(aID, autoPullAvailable, aName, aNameRegional);
    }

    public SuperInputHatchME(String aName, boolean autoPullAvailable, int aTier, String[] aDescription,
        ITexture[][][] aTextures) {
        super(aName, autoPullAvailable, aTier, aDescription, aTextures);
    }

    @Override
    public String getLocalNameKey() {
        if (!hasOwnLocalName()) return super.getLocalNameKey();
        return autoPullAvailable ? "gtnl.hatch.super_input_hatch_me.advanced.name"
            : "gtnl.hatch.super_input_hatch_me.name";
    }

    @Override
    public String getLocalName() {
        if (!hasOwnLocalName()) return super.getLocalName();
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SuperInputHatchME(mName, autoPullAvailable, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        List<String> strings = new ObjectArrayList<>(8);
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.tooltip.0"));
        strings.add(
            StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.tooltip.1") + " "
                + GTValues.TIER_COLORS[autoPullAvailable ? 10 : 9]
                + GTValues.VN[autoPullAvailable ? 10 : 9]);
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.tooltip.2"));
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.tooltip.3"));

        if (autoPullAvailable) {
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.auto_pull.tooltip.0"));
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.auto_pull.tooltip.1"));
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.auto_pull.tooltip.2"));
            strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.auto_pull.tooltip.3"));
        }

        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.tooltip.4"));
        strings.add(StatCollector.translateToLocal("gtnl.hatch.super_input_hatch_me.tooltip.5"));
        return strings.toArray(new String[0]);
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTimer) {
        super.onPostTick(aBaseMetaTileEntity, aTimer);
        if (autoPullEnabled && aBaseMetaTileEntity.isServerSide() && aTimer % getAutoPullRefreshTime() == 0) {
            refreshFluidList();
            if (justHadNewFluids) {
                scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
                justHadNewFluids = false;
            }
        }
    }

    @Override
    public void onDisableWorking() {
        super.onDisableWorking();
        if (autoPullEnabled) clearSlotConfigs();
    }

    public void refreshFluidList() {
        if (processingRecipe) return;
        IMEMonitor<IAEFluidStack> inventory = getFluidMonitor();
        if (inventory == null) {
            clearExtractedStacks();
            return;
        }

        Iterator<IAEFluidStack> iterator = inventory.getStorageList()
            .iterator();
        int index = 0;
        int minimum = Math.max(1, minAutoPullAmount);
        while (index < SLOT_COUNT && iterator.hasNext()) {
            IAEFluidStack curr = iterator.next();
            if (curr.getStackSize() < minimum) continue;

            FluidStack available = curr.getFluidStack();
            available.amount = Math.min(available.amount, storedStackSizes[index]);
            if (!GTUtility.areFluidsEqual(storedFluids[index], available)) {
                storedFluids[index] = GTUtility.copyAmount(1, available);
                justHadNewFluids = true;
            } else if (available.amount > savedStackSizes[index]) {
                justHadNewFluids = true;
            }
            setSavedFluid(index++, available);
        }

        Arrays.fill(storedFluids, index, SLOT_COUNT, null);
        Arrays.fill(storedInformationFluids, index, SLOT_COUNT, null);
        Arrays.fill(shadowStoredFluids, index, SLOT_COUNT, null);
        Arrays.fill(savedStackSizes, index, SLOT_COUNT, 0);
    }

    public void setSavedFluid(int i, FluidStack stack) {
        storedInformationFluids[i] = stack;
        shadowStoredFluids[i] = stack;
        savedStackSizes[i] = stack == null ? 0 : stack.amount;
    }

    @Override
    public FluidStack[] getStoredFluids() {
        if (!isAllowedToWork()) {
            return EMPTY_FLUID_STACK;
        }

        List<FluidStack> fluids = new ObjectArrayList<>(SLOT_COUNT);
        if (processingRecipe) {
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (shadowStoredFluids[i] != null) {
                    fluids.add(shadowStoredFluids[i]);
                }
            }
        } else {
            for (FluidStack config : storedFluids) {
                if (config != null) {
                    fluids.add(GTUtility.copyAmount(1, config));
                }
            }
        }

        return fluids.toArray(EMPTY_FLUID_STACK);
    }

    @Override
    public FluidStack drain(ForgeDirection side, FluidStack aFluid, boolean doDrain) {
        return drain(side, aFluid, aFluid == null ? 0 : aFluid.amount, doDrain);
    }

    @Override
    public FluidStack drain(ForgeDirection side, FluidStack aFluid, int amount, boolean doDrain) {
        // this is an ME input hatch. allowing draining via logistics would be very wrong (and against
        // canTankBeEmptied()) but we do need to support draining from controller, which uses the UNKNOWN direction.
        if (side != ForgeDirection.UNKNOWN || amount < 0) return null;

        if (processingRecipe) {
            int slot = getMatchingFluidSlotIndex(aFluid, true);
            if (slot < 0) return null;
            int toDrain = Math.min(shadowStoredFluids[slot].amount, amount);
            FluidStack drained = GTUtility.copyAmount(toDrain, shadowStoredFluids[slot]);
            if (doDrain) shadowStoredFluids[slot].amount -= toDrain;
            return drained;
        }

        int slot = getMatchingFluidSlotIndex(aFluid, false);
        if (slot < 0) return null;
        // AE can't use 0 for exist check, just assume exist
        if (amount == 0) return new FluidStack(aFluid, 0);

        IAEFluidStack request = AEFluidStack.create(aFluid);
        request.setStackSize(Math.min(amount, storedStackSizes[slot]));

        IMEMonitor<IAEFluidStack> sg;
        IEnergyGrid energy;
        try {
            AENetworkProxy proxy = getProxy();
            sg = proxy.getStorage()
                .getFluidInventory();
            energy = proxy.getEnergy();
        } catch (GridAccessException e) {
            return null;
        }

        IAEFluidStack result;
        if (doDrain) {
            result = Platform.poweredExtraction(energy, sg, request, getRequestSource());
            updateInformationSlot(slot, sg);
        } else {
            result = sg.extractItems(request, Actionable.SIMULATE, getRequestSource());
        }
        return result == null ? null : result.getFluidStack();
    }

    @Override
    public void startRecipeProcessing() {
        if (!processingRecipe) super.startRecipeProcessing();
    }

    @Override
    public CheckRecipeResult endRecipeProcessing(MTEMultiBlockBase controller) {
        if (!processingRecipe) return CheckRecipeResultRegistry.SUCCESSFUL;
        processingRecipe = false;

        IMEMonitor<IAEFluidStack> inventory = null;
        IEnergyGrid energy = null;
        for (int i = 0; i < SLOT_COUNT; i++) {
            FluidStack stack = shadowStoredFluids[i];
            if (stack == null) continue;
            int consumed = savedStackSizes[i] - stack.amount;
            if (consumed <= 0) continue;

            if (inventory == null) {
                try {
                    AENetworkProxy proxy = getProxy();
                    inventory = proxy.getStorage()
                        .getFluidInventory();
                    energy = proxy.getEnergy();
                } catch (GridAccessException e) {
                    return extractionFailed(controller);
                }
            }

            IAEFluidStack request = AEFluidStack.create(stack)
                .setStackSize(consumed);
            IAEFluidStack extracted = Platform.poweredExtraction(energy, inventory, request, getRequestSource());
            if (extracted == null || extracted.getStackSize() != consumed) return extractionFailed(controller);
            savedStackSizes[i] = stack.amount;
        }
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private CheckRecipeResult extractionFailed(MTEMultiBlockBase controller) {
        controller.stopMachine(ShutDownReasonRegistry.CRITICAL_NONE);
        return SimpleCheckRecipeResult.ofFailurePersistOnShutdown("gtnl.stocking_hatch_fail_extraction");
    }

    private IMEMonitor<IAEFluidStack> getFluidMonitor() {
        if (!isAllowedToWork()) return null;
        try {
            return getProxy().getStorage()
                .getFluidInventory();
        } catch (GridAccessException e) {
            return null;
        }
    }

    @Override
    public void updateAllInformationSlots() {
        IMEMonitor<IAEFluidStack> inventory = getFluidMonitor();
        if (inventory == null) {
            clearExtractedStacks();
            return;
        }
        for (int i = 0; i < SLOT_COUNT; i++) {
            updateInformationSlot(i, inventory);
        }
    }

    @Override
    public void updateInformationSlot(int index) {
        if (index < 0 || index >= SLOT_COUNT || processingRecipe) return;
        updateInformationSlot(index, getFluidMonitor());
    }

    private void updateInformationSlot(int index, IMEMonitor<IAEFluidStack> inventory) {
        FluidStack config = storedFluids[index];
        IAEFluidStack available = null;
        if (config != null && inventory != null) {
            IAEFluidStack request = AEFluidStack.create(config)
                .setStackSize(storedStackSizes[index]);
            available = inventory.extractItems(request, Actionable.SIMULATE, getRequestSource());
        }
        setSavedFluid(index, available == null ? null : available.getFluidStack());
    }

    public void updateValidGridProxySides() {
        if (additionalConnection) {
            getProxy().setValidSides(EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN)));
        } else {
            getProxy().setValidSides(EnumSet.of(getBaseMetaTileEntity().getFrontFacing()));
        }
    }

    @Override
    public void onFacingChange() {
        updateValidGridProxySides();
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

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer aPlayer,
        float aX, float aY, float aZ, ItemStack aTool) {
        additionalConnection = !additionalConnection;
        updateValidGridProxySides();
        aPlayer.addChatComponentMessage(
            new ChatComponentTranslation("GT5U.hatch.additionalConnection." + additionalConnection));
        return true;
    }

    @Override
    public boolean connectsToAllSides() {
        return additionalConnection;
    }

    @Override
    public void setConnectsToAllSides(boolean connects) {
        additionalConnection = connects;
        updateValidGridProxySides();
    }

    @Override
    public AENetworkProxy getProxy() {
        if (gridProxy == null) {
            if (getBaseMetaTileEntity() instanceof IGridProxyable) {
                gridProxy = new AENetworkProxy(
                    (IGridProxyable) getBaseMetaTileEntity(),
                    "proxy",
                    autoPullAvailable ? GTNLItemList.AdvancedSuperInputHatchME.get(1)
                        : GTNLItemList.SuperInputHatchME.get(1),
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
        return getProxy() != null && getProxy().isPowered();
    }

    @Override
    public boolean isActive() {
        return getProxy() != null && getProxy().isActive();
    }

    @Override
    public boolean isAutoPullFluidList() {
        return autoPullEnabled;
    }

    @Override
    @OCMethod
    public void setAutoPullRefreshTime(int refreshTime) {
        super.setAutoPullRefreshTime(Math.max(1, refreshTime));
    }

    @Override
    public void setAutoPullFluidList(boolean pullFluidList) {
        if (!autoPullAvailable) return;

        autoPullEnabled = pullFluidList;
        if (autoPullEnabled) {
            refreshFluidList();
            configureWatchers();
        } else {
            clearSlotConfigs();
        }
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setBoolean("autoPull", autoPullEnabled);
    }

    public BaseActionSource getRequestSource() {
        if (requestSource == null) requestSource = new MachineSource((IActionHost) getBaseMetaTileEntity());
        return requestSource;
    }

    protected int getMatchingFluidSlotIndex(FluidStack fluidStack, boolean requireExtracted) {
        if (fluidStack == null) return -1;
        if (!isAllowedToWork()) return -1;
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (storedFluids[i] == null) continue;
            if (requireExtracted && (shadowStoredFluids[i] == null || savedStackSizes[i] == 0)) continue;
            if (!GTUtility.areFluidsEqual(storedFluids[i], fluidStack)) continue;
            return i;
        }
        return -1;
    }

    public int getFluidSlot(FluidStack fluidStack) {
        if (fluidStack == null) return -1;

        for (int i = 0; i < storedFluids.length; i++) {
            if (storedFluids[i] == null) {
                continue;
            }

            if (GTUtility.areFluidsEqual(fluidStack, storedFluids[i], false)) {
                return i;
            }
        }

        return -1;
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);

        NBTTagList stackSizeList = new NBTTagList();
        NBTTagList nbtTagList = new NBTTagList();
        for (int i = 0; i < SLOT_COUNT; i++) {
            int size = storedStackSizes[i];
            if (size != Integer.MAX_VALUE) {
                NBTTagCompound tag = new NBTTagCompound();
                tag.setInteger("slot", i);
                tag.setInteger("size", size);
                stackSizeList.appendTag(tag);
            }

            FluidStack fluidStack = storedFluids[i];
            if (fluidStack == null) {
                continue;
            }
            NBTTagCompound fluidTag = fluidStack.writeToNBT(new NBTTagCompound());
            fluidTag.setInteger("slot", i);
            if (storedInformationFluids[i] != null)
                fluidTag.setInteger("informationAmount", storedInformationFluids[i].amount);
            nbtTagList.appendTag(fluidTag);
        }

        aNBT.setTag("storedStackSizes", stackSizeList);
        aNBT.setTag("storedFluids", nbtTagList);
        aNBT.setBoolean("autoPull", autoPullEnabled);
        aNBT.setBoolean("additionalConnection", additionalConnection);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        setAutoPullRefreshTime(getAutoPullRefreshTime());
        autoPullEnabled = autoPullFluidList;
        autoPullFluidList = false;

        if (aNBT.hasKey("storedStackSizes")) {
            NBTTagList list = aNBT.getTagList("storedStackSizes", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound tag = list.getCompoundTagAt(i);
                int slot = tag.getInteger("slot");
                int size = tag.getInteger("size");
                if (slot >= 0 && slot < SLOT_COUNT && size > 0) {
                    storedStackSizes[slot] = size;
                }
            }
        }

        if (aNBT.hasKey("storedFluids")) {
            NBTTagList nbtTagList = aNBT.getTagList("storedFluids", 10);
            int c = Math.min(nbtTagList.tagCount(), SLOT_COUNT);
            for (int i = 0; i < c; i++) {
                NBTTagCompound nbtTagCompound = nbtTagList.getCompoundTagAt(i);
                int slot = nbtTagCompound.hasKey("slot") ? nbtTagCompound.getInteger("slot") : i;
                if (slot < 0 || slot >= SLOT_COUNT) continue;
                FluidStack fluidStack = GTUtility.loadFluid(nbtTagCompound);
                storedFluids[slot] = fluidStack;

                if (nbtTagCompound.hasKey("informationAmount")) {
                    int informationAmount = nbtTagCompound.getInteger("informationAmount");
                    storedInformationFluids[slot] = GTUtility.copyAmount(informationAmount, fluidStack);
                }
            }
        }

        additionalConnection = aNBT.getBoolean("additionalConnection");
        configureWatchers();
        updateValidGridProxySides();
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        if (!autoPullAvailable) {
            return;
        }

        setAutoPullFluidList(!autoPullEnabled);
        aPlayer.addChatMessage(
            new ChatComponentTranslation(
                "GT5U.machines.stocking_hatch.auto_pull_toggle." + (autoPullEnabled ? "enabled" : "disabled")));
    }

    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound aNBT) {
        if (aNBT == null || !COPIED_DATA_IDENTIFIER.equals(aNBT.getString("type"))) return false;

        if (autoPullAvailable) {
            autoPullEnabled = aNBT.getBoolean("autoPull");
            minAutoPullAmount = aNBT.getInteger("minAmount");
            if (aNBT.hasKey("refreshTime")) {
                setAutoPullRefreshTime(aNBT.getInteger("refreshTime"));
            }
        }
        additionalConnection = aNBT.getBoolean("additionalConnection");

        Arrays.fill(storedStackSizes, Integer.MAX_VALUE);
        NBTTagList list = aNBT.getTagList("storedStackSizes", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            int slot = tag.getInteger("slot");
            int size = tag.getInteger("size");
            if (slot >= 0 && slot < SLOT_COUNT && size > 0) {
                storedStackSizes[slot] = size;
            }
        }

        if (!autoPullEnabled) {
            Arrays.fill(storedFluids, null);
            NBTTagList stockingFluids = aNBT.getTagList("fluidsToStock", 10);
            for (int i = 0; i < stockingFluids.tagCount() && i < SLOT_COUNT; i++) {
                NBTTagCompound tag = stockingFluids.getCompoundTagAt(i);
                int slot = tag.hasKey("slot") ? tag.getInteger("slot") : i;
                if (slot >= 0 && slot < SLOT_COUNT) storedFluids[slot] = GTUtility.loadFluid(tag);
            }
        }

        ItemStack circuit = GTUtility.loadItem(aNBT, "circuit");
        if (GTUtility.isStackInvalid(circuit)) circuit = null;
        setInventorySlotContents(getCircuitSlot(), circuit);

        updateValidGridProxySides();
        byte color = aNBT.getByte("color");
        this.getBaseMetaTileEntity()
            .setColorization(color);
        if (autoPullEnabled) refreshFluidList();
        else updateAllInformationSlots();
        configureWatchers();
        return true;
    }

    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        NBTTagCompound aNBT = new NBTTagCompound();
        aNBT.setString("type", COPIED_DATA_IDENTIFIER);
        aNBT.setBoolean("autoPull", autoPullEnabled);
        aNBT.setInteger("minAmount", minAutoPullAmount);
        aNBT.setBoolean("additionalConnection", additionalConnection);
        aNBT.setInteger("refreshTime", getAutoPullRefreshTime());
        aNBT.setByte("color", this.getColor());
        aNBT.setTag("circuit", GTUtility.saveItem(getStackInSlot(getCircuitSlot())));

        NBTTagList stackSizeList = new NBTTagList();
        for (int i = 0; i < SLOT_COUNT; i++) {
            int size = storedStackSizes[i];
            if (size == Integer.MAX_VALUE) continue;
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("slot", i);
            tag.setInteger("size", size);
            stackSizeList.appendTag(tag);
        }
        aNBT.setTag("storedStackSizes", stackSizeList);

        if (!autoPullEnabled) {
            NBTTagList stockingFluids = new NBTTagList();
            for (int i = 0; i < SLOT_COUNT; i++) {
                FluidStack config = getSlotConfig(i);
                if (config == null) continue;
                NBTTagCompound tag = config.writeToNBT(new NBTTagCompound());
                tag.setInteger("slot", i);
                stockingFluids.appendTag(tag);
            }
            aNBT.setTag("fluidsToStock", stockingFluids);
        }
        return aNBT;
    }

    public boolean containsSuchStack(FluidStack tStack) {
        for (int i = 0; i < 100; ++i) {
            if (GTUtility.areFluidsEqual(storedFluids[i], tStack, false)) {
                return true;
            }
        }
        return false;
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
    public int getCircuitSlot() {
        return 0;
    }

    @Override
    public void updateSlots() {
        int inputSlot = getInputSlot();
        if (inputSlot == getCircuitSlot()) return;
        if (mInventory[inputSlot] != null && mInventory[inputSlot].stackSize <= 0) {
            mInventory[inputSlot] = null;
        }
    }

    @Override
    public boolean allowSelectCircuit() {
        return true;
    }

    @Override
    public int getCircuitSlotX() {
        return 188;
    }

    @Override
    public int getCircuitSlotY() {
        return 64;
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings uiSettings) {
        refreshGuiStateOnOpen();
        return new SuperInputHatchMEGui(this).build(data, syncManager, uiSettings);
    }

    public int getFluidSlotCountForGui() {
        return SLOT_COUNT;
    }

    public boolean isAutoPullFluidListForGui() {
        return autoPullEnabled;
    }

    public int getMinAutoPullAmountForGui() {
        return minAutoPullAmount;
    }

    public void setMinAutoPullAmountForGui(int amount) {
        minAutoPullAmount = Math.max(1, amount);
    }

    public int getAutoPullRefreshTimeForGui() {
        return getAutoPullRefreshTime();
    }

    public void setAutoPullRefreshTimeForGui(int refreshTime) {
        setAutoPullRefreshTime(refreshTime);
    }

    public FluidStack getFilterFluidForGui(int slot) {
        return getSlotConfig(slot);
    }

    public void setFilterFluidForGui(int slot, FluidStack fluid) {
        setSlotConfigAndUpdate(slot, fluid == null ? null : GTUtility.copyAmount(1, fluid));
    }

    public FluidStack getInformationFluidForGui(int slot) {
        if (slot < 0 || slot >= storedInformationFluids.length) {
            return null;
        }
        return storedInformationFluids[slot];
    }

    public boolean containsFluidForGui(FluidStack fluid) {
        return containsSuchStack(fluid);
    }

    public int getStoredStackSizeForGui(int slot) {
        if (slot < 0 || slot >= storedStackSizes.length) {
            return Integer.MAX_VALUE;
        }
        return storedStackSizes[slot];
    }

    public void setStoredStackSizeForGui(int slot, int stackSize) {
        if (slot < 0 || slot >= storedStackSizes.length) {
            return;
        }
        storedStackSizes[slot] = Math.max(1, stackSize);
        updateInformationSlot(slot);
        scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
    }

    protected void refreshGuiStateOnOpen() {
        if (!getBaseMetaTileEntity().isServerSide()) {
            return;
        }
        if (autoPullEnabled) refreshFluidList();
        else updateAllInformationSlots();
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
            justHadNewFluids = true;
            scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
        }
    }

    private void configureWatchers() {
        if (watcher != null) {
            watcher.clear();
            if (MachineStats.machines.useStackWatcher && !autoPullEnabled) {
                for (FluidStack fluid : storedFluids) {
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

    public List<IFluidTank> createFluidTankList(FluidStack[] fluidStacks, int capacity) {
        ObjectArrayList<IFluidTank> fluidTanks = new ObjectArrayList<>(SLOT_COUNT);
        for (int slotIndex = 0; slotIndex < SLOT_COUNT; slotIndex++) {
            fluidTanks.add(createTankForFluidStack(fluidStacks, slotIndex, capacity));
        }
        return fluidTanks;
    }

    public FluidStackTank createTankForFluidStack(FluidStack[] fluidStacks, int slotIndex, int capacity) {
        return new FluidStackTank(() -> fluidStacks[slotIndex], (stack) -> {
            if (getBaseMetaTileEntity().isServerSide()) {
                return;
            }

            fluidStacks[slotIndex] = stack;
        }, capacity);
    }

    @Override
    public FluidTankInfo[] getTankInfo(ForgeDirection side) {
        if (side != ForgeDirection.UNKNOWN || !isAllowedToWork()) return EMPTY_FLUID_TANK_INFOS;

        if (processingRecipe) {
            List<FluidTankInfo> tanks = new ObjectArrayList<>(SLOT_COUNT);
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (shadowStoredFluids[i] == null) continue;
                tanks.add(new FluidTankInfo(shadowStoredFluids[i], Integer.MAX_VALUE));
            }
            return tanks.toArray(EMPTY_FLUID_TANK_INFOS);
        }

        IMEMonitor<IAEFluidStack> sg;
        try {
            sg = getProxy().getStorage()
                .getFluidInventory();
        } catch (GridAccessException e) {
            return EMPTY_FLUID_TANK_INFOS;
        }

        List<FluidTankInfo> tanks = new ObjectArrayList<>(SLOT_COUNT);
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (storedFluids[i] == null) continue;
            IAEFluidStack request = AEFluidStack.create(storedFluids[i]);
            request.setStackSize(storedStackSizes[i]);
            IAEFluidStack result = sg.extractItems(request, Actionable.SIMULATE, getRequestSource());
            if (result == null) continue;
            tanks.add(new FluidTankInfo(result.getFluidStack(), Integer.MAX_VALUE));
        }
        return tanks.toArray(EMPTY_FLUID_TANK_INFOS);
    }

    @Override
    public FluidStack getFirstValidStack() {
        return getFirstValidStack(false);
    }

    @Override
    public FluidStack getFirstValidStack(boolean slotsMustMatch) {
        if (slotsMustMatch) {
            FluidStack firstValid = null;
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (shadowStoredFluids[i] == null) continue;
                if (firstValid == null) firstValid = shadowStoredFluids[i];
                else if (!GTUtility.areFluidsEqual(firstValid, shadowStoredFluids[i])) return null;
            }
            return firstValid;
        } else {
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (shadowStoredFluids[i] != null) return shadowStoredFluids[i];
            }
            return null;
        }
    }

    @Override
    public void setSlotConfig(int index, FluidStack config) {
        if (index < 0 || index >= SLOT_COUNT) return;
        storedFluids[index] = config == null ? null : config.copy();
        if (config == null) {
            storedInformationFluids[index] = null;
            setSavedFluid(index, null);
        }
        configureWatchers();
    }

    @Override
    public boolean setSlotConfigAndUpdate(int index, FluidStack config) {
        if (index < 0 || index >= SLOT_COUNT) return false;
        setSlotConfig(index, config == null ? null : GTUtility.copyAmount(1, config));
        updateInformationSlot(index);
        return true;
    }

    @Override
    public FluidStack getSlotConfig(int index) {
        return index < 0 || index >= SLOT_COUNT || storedFluids[index] == null ? null : storedFluids[index].copy();
    }

    @Override
    protected void clearSlotConfigs() {
        Arrays.fill(storedFluids, null);
        Arrays.fill(storedInformationFluids, null);
        Arrays.fill(shadowStoredFluids, null);
        Arrays.fill(savedStackSizes, 0);
        configureWatchers();
    }

    @Override
    protected void clearExtractedStacks() {
        Arrays.fill(storedInformationFluids, null);
        Arrays.fill(shadowStoredFluids, null);
        Arrays.fill(savedStackSizes, 0);
    }

    @Override
    public void onEnableWorking() {
        super.onEnableWorking();
        justHadNewFluids = true;
    }
}
