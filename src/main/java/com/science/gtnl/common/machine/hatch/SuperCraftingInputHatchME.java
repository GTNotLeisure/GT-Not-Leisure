package com.science.gtnl.common.machine.hatch;

import static appeng.util.item.AEFluidStackType.FLUID_STACK_TYPE;
import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.glodblock.github.common.item.ItemFluidPacket;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.gui.modularui.hatch.SuperCraftingInputHatchMEGui;
import com.science.gtnl.common.me.InterfaceNameLocalization;
import com.science.gtnl.utils.enums.GTNLItemList;

import appeng.api.AEApi;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.implementations.IPowerChannelState;
import appeng.api.interfaces.IInterfaceNameProvider;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IInterfaceViewable;
import appeng.core.AppEng;
import appeng.core.sync.GuiBridge;
import appeng.helpers.ICustomNameObject;
import appeng.items.tools.quartz.ToolQuartzCuttingKnife;
import appeng.me.GridAccessException;
import appeng.me.cache.CraftingGridCache;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.IWideReadableNumberConverter;
import appeng.util.PatternMultiplierHelper;
import appeng.util.Platform;
import appeng.util.ReadableNumberConverter;
import appeng.util.TunnelPatternExpander;
import appeng.util.inv.MEInventoryCrafting;
import gregtech.api.enums.Dyes;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IConfigurationCircuitSupport;
import gregtech.api.interfaces.IMEConnectable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.CommonBaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.objects.GTDualInputPattern;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;
import gregtech.common.config.Gregtech;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IDualInputHatchWithPattern;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import gregtech.common.tileentities.machines.IHatchWatcher;
import gregtech.crossmod.ae2.ChatComponentNonConsumedItemsSuffix;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;
import lombok.Setter;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class SuperCraftingInputHatchME extends MTEHatchInputBus
    implements IConfigurationCircuitSupport, IPowerChannelState, ICraftingProvider, IGridProxyable,
    IDualInputHatchWithPattern, ICustomNameObject, IInterfaceViewable, IMEConnectable {

    public static int MAX_PATTERN_COUNT = 40 * 9;
    public static int SLOT_MANUAL_SIZE = 81;
    public static int MAX_INV_COUNT = MAX_PATTERN_COUNT + SLOT_MANUAL_SIZE + 1;
    public static int SLOT_CIRCUIT = MAX_PATTERN_COUNT;
    public static int SLOT_MANUAL_START = SLOT_CIRCUIT + 1;
    public BaseActionSource requestSource = null;
    public @Nullable AENetworkProxy gridProxy = null;
    public List<ProcessingLogic> processingLogics = new ObjectArrayList<>();
    @Setter
    public boolean showPattern = true;

    // holds all internal inventories
    @SuppressWarnings("unchecked") // Java doesn't allow to create an array of a generic type.
    public PatternSlot<SuperCraftingInputHatchME>[] internalInventory = new PatternSlot[MAX_PATTERN_COUNT];
    private List<PatternSlot<SuperCraftingInputHatchME>> installedPatterns;
    public int lastNonNullIndex = -1;

    // a hash map for faster lookup of pattern slots, not necessarily all valid.
    public Map<ICraftingPatternDetails, PatternSlot<SuperCraftingInputHatchME>> patternDetailsPatternSlotMap = new Object2ObjectOpenHashMap<>(
        MAX_PATTERN_COUNT);

    public boolean needPatternSync = true;
    public String customName = "";
    public boolean supportFluids;

    public boolean additionalConnection = false;
    public boolean disablePatternOptimization = false;

    public SuperCraftingInputHatchME(int aID, String aName, String aNameRegional, boolean supportFluids) {
        super(
            aID,
            aName,
            aNameRegional,
            supportFluids ? 11 : 6,
            MAX_INV_COUNT + MAX_PATTERN_COUNT * 9,
            new String[] { StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.0"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.1"),
                supportFluids ? StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.tier.uev")
                    : StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.tier.luv"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.2"),
                supportFluids ? StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.fluids")
                    : StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.no_fluids"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.4"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_me.tooltip.6") });
        disableSort = true;
        this.supportFluids = supportFluids;
    }

    public SuperCraftingInputHatchME(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures,
        boolean supportFluids) {
        super(aName, aTier, MAX_INV_COUNT + MAX_PATTERN_COUNT * 9, aDescription, aTextures);
        this.supportFluids = supportFluids;
        disableSort = true;
    }

    @Override
    public String getLocalNameKey() {
        if (!hasOwnLocalName()) return super.getLocalNameKey();
        return supportFluids ? "gtnl.hatch.super_crafting_input_me.hatch.name"
            : "gtnl.hatch.super_crafting_input_me.bus.name";
    }

    @Override
    public String getLocalName() {
        if (!hasOwnLocalName()) return super.getLocalName();
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public String[] getDescription() {
        return mDescriptionArray;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SuperCraftingInputHatchME(mName, mTier, mDescriptionArray, mTextures, supportFluids);
    }

    @Override
    public ITexture[] getTexturesActive(ITexture aBaseTexture) {
        return getTexturesInactive(aBaseTexture);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture aBaseTexture) {
        return new ITexture[] { aBaseTexture,
            TextureFactory.of(
                supportFluids ? Textures.BlockIcons.OVERLAY_ME_CRAFTING_INPUT_BUFFER
                    : Textures.BlockIcons.OVERLAY_ME_CRAFTING_INPUT_BUS) };
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTimer) {
        super.onPostTick(aBaseMetaTileEntity, aTimer);

        if (getBaseMetaTileEntity().isServerSide()) {
            if (needPatternSync && aTimer % 10 == 0) {
                needPatternSync = !postMEPatternChange();
            }
            if (aTimer % 20 == 0) {
                getBaseMetaTileEntity().setActive(isActive());
            }
        }
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        getProxy().onReady();
    }

    @Override
    public ItemStack getSelfRep() {
        return this.getStackForm(1);
    }

    public boolean handlesOwnInterfaceName() {
        return true;
    }

    @Override
    public ItemStack getDisplayRep() {
        ItemStack crafterIcon = getCrafterIcon();
        ItemStack display = crafterIcon != null ? crafterIcon : getSelfRep();
        if (display == null || !hasCustomName()) return display;
        ItemStack namedDisplay = display.copy();
        namedDisplay.setStackDisplayName(getCustomName());
        return namedDisplay;
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        return getProxy().getNode();
    }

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
    public AECableType getCableConnectionType(ForgeDirection forgeDirection) {
        return isOutputFacing(forgeDirection) ? AECableType.SMART : AECableType.NONE;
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
    public void securityBreak() {}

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
            gridProxy = new AENetworkProxy(this, "proxy", GTNLItemList.SuperCraftingInputHatchME.get(1), true);
            gridProxy.setFlags(GridFlags.REQUIRE_CHANNEL);
            updateValidGridProxySides();
            if (getBaseMetaTileEntity().getWorld() != null) gridProxy.setOwner(
                getBaseMetaTileEntity().getWorld()
                    .getPlayerEntityByName(getBaseMetaTileEntity().getOwnerName()));
        }

        return this.gridProxy;
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(
            getBaseMetaTileEntity().getWorld(),
            getBaseMetaTileEntity().getXCoord(),
            getBaseMetaTileEntity().getYCoord(),
            getBaseMetaTileEntity().getZCoord());
    }

    @Override
    public int rows() {
        int calculatedRows = (lastNonNullIndex + 9) / 9 + 1;
        if ((lastNonNullIndex + 1) % 9 == 0) {
            calculatedRows++;
        }
        return Math.min(calculatedRows, 40);
    }

    @Override
    public int rowSize() {
        return 9;
    }

    @Override
    public IInventory getPatterns() {
        return this;
    }

    @Override
    public String getName() {
        if (hasCustomName()) {
            return customName;
        }

        StringBuilder name = new StringBuilder();
        ItemStack crafterIcon = getCrafterIcon();
        if (crafterIcon != null) {
            name.append(crafterIcon.getDisplayName());
        } else {
            name.append(getLocalName());
        }

        IChatComponent suffix = getNameSuffix();
        if (suffix != null) name.append(suffix.getUnformattedText());
        return name.toString();
    }

    @Override
    public String getRawName() {
        if (hasCustomName()) return customName;
        ItemStack crafterIcon = getCrafterIcon();
        return crafterIcon != null ? crafterIcon.getUnlocalizedName() : getLocalNameKey();
    }

    @Override
    public IChatComponent getNameSuffix() {
        if (hasCustomName()) return null;

        IChatComponent suffix = null;
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base instanceof IInterfaceNameProvider nameProvider) {
            suffix = nameProvider.getInterfaceNameSuffix();
        }

        List<ItemStack> manualSlots = new ObjectArrayList<>();
        for (int i = SLOT_MANUAL_START; i < SLOT_MANUAL_START + SLOT_MANUAL_SIZE; i++) {
            ItemStack stack = mInventory[i];
            if (stack != null) manualSlots.add(stack);
        }
        if (!manualSlots.isEmpty()) {
            IChatComponent manualSuffix = new ChatComponentNonConsumedItemsSuffix(manualSlots);
            suffix = suffix == null ? manualSuffix : suffix.appendSibling(manualSuffix);
        }

        return suffix;
    }

    @Override
    public TileEntity getTileEntity() {
        return (TileEntity) getBaseMetaTileEntity();
    }

    @Override
    public boolean shouldDisplay() {
        return showPattern;
    }

    @Override
    public boolean allowsPatternOptimization() {
        return !disablePatternOptimization;
    }

    @Override
    public void gridChanged() {
        needPatternSync = true;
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
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);

        // save internalInventory
        NBTTagList internalInventoryNBT = new NBTTagList();
        for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
            NBTTagCompound internalInventorySlotNBT = new NBTTagCompound();
            internalInventorySlotNBT.setInteger("patternSlot", slot.slotIndex);
            internalInventorySlotNBT.setTag("patternSlotNBT", slot.writeToNBT(new NBTTagCompound()));
            internalInventoryNBT.appendTag(internalInventorySlotNBT);
        }
        aNBT.setTag("internalInventory", internalInventoryNBT);
        if (customName != null && !customName.isEmpty()) aNBT.setString("customName", customName);
        aNBT.setBoolean("additionalConnection", additionalConnection);
        aNBT.setBoolean("disablePatternOptimization", disablePatternOptimization);
        aNBT.setBoolean("showPattern", showPattern);
        getProxy().writeToNBT(aNBT);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        // load internalInventory
        Arrays.fill(internalInventory, null);
        installedPatterns = null;
        NBTTagList internalInventoryNBT = aNBT.getTagList("internalInventory", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < internalInventoryNBT.tagCount(); i++) {
            NBTTagCompound internalInventorySlotNBT = internalInventoryNBT.getCompoundTagAt(i);
            int patternSlot = internalInventorySlotNBT.getInteger("patternSlot");
            NBTTagCompound patternSlotNBT = internalInventorySlotNBT.getCompoundTag("patternSlotNBT");
            if (patternSlot < 0 || patternSlot >= internalInventory.length) continue;
            ItemStack pattern = ItemStack.loadItemStackFromNBT(patternSlotNBT.getCompoundTag("pattern"));
            if (pattern != null) {
                internalInventory[patternSlot] = new PatternSlot<>(pattern, patternSlotNBT, this, patternSlot);
            } else {
                ScienceNotLeisure.LOG.warn(
                    "An error occurred while loading contents of ME Crafting Input Bus. This pattern has been voided: {}",
                    patternSlotNBT);
            }
        }

        // Migrate from 4x8 to 4x9 pattern inventory
        int oldPatternCount = 4 * 8;
        int oldSlotManual = oldPatternCount + 1;

        if (internalInventory[oldSlotManual] == null && mInventory[oldSlotManual] != null) {
            mInventory[SLOT_MANUAL_START] = mInventory[oldSlotManual];
            mInventory[oldSlotManual] = null;
        }
        if (internalInventory[oldPatternCount] == null && mInventory[oldPatternCount] != null) {
            mInventory[SLOT_CIRCUIT] = mInventory[oldPatternCount];
            mInventory[oldPatternCount] = null;
        }

        // reconstruct patternDetailsPatternSlotMap
        patternDetailsPatternSlotMap.clear();
        for (PatternSlot<SuperCraftingInputHatchME> patternSlot : installedPatterns()) {
            if (patternSlot.getPatternDetails() != null) {
                patternDetailsPatternSlotMap.put(patternSlot.getPatternDetails(), patternSlot);
            }
        }
        refreshLastNonNullIndex();

        if (aNBT.hasKey("customName")) customName = aNBT.getString("customName");
        additionalConnection = aNBT.getBoolean("additionalConnection");
        disablePatternOptimization = aNBT.getBoolean("disablePatternOptimization");
        showPattern = aNBT.getBoolean("showPattern");

        if (aNBT.hasKey("proxy")) getProxy().readFromNBT(aNBT);
        updateAE2ProxyColor();
        updateValidGridProxySides();
    }

    @Override
    public boolean isGivingInformation() {
        return true;
    }

    public String describePattern(ICraftingPatternDetails patternDetails) {
        return Arrays.stream(patternDetails.getCondensedAEOutputs())
            .map(IAEStack::getLocalizedName)
            .collect(Collectors.joining(", "));
    }

    @Override
    public String[] getInfoData() {
        List<String> ret = new ObjectArrayList<>();
        ret.add(
            "The bus is " + ((getProxy() != null && getProxy().isActive()) ? EnumChatFormatting.GREEN + "online"
                : EnumChatFormatting.RED + "offline" + getAEDiagnostics()) + EnumChatFormatting.RESET);
        ret.add(
            IGregTechDeviceInformation.encode("gtnl.interface.show_pattern." + (showPattern ? "enabled" : "disabled")));
        ret.add("Internal Inventory: ");
        int i = 0;

        for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
            if (slot.patternDetails == null) continue;
            IWideReadableNumberConverter nc = ReadableNumberConverter.INSTANCE;

            i += 1;
            ret.add(
                IGregTechDeviceInformation.encode(
                    "GT5U.infodata.hatch.internal_inventory.slot",
                    i,
                    EnumChatFormatting.BLUE + describePattern(slot.patternDetails) + EnumChatFormatting.RESET));

            Object2LongOpenHashMap<GTUtility.ItemId> itemMap = new Object2LongOpenHashMap<>();
            itemMap.putAll(GTUtility.convertItemListToMap(slot.itemInventory));

            for (Map.Entry<GTUtility.ItemId, Long> entry : itemMap.object2LongEntrySet()) {
                ItemStack item = entry.getKey()
                    .getItemStack();
                long amount = entry.getValue();
                ret.add(
                    item.getItem()
                        .getItemStackDisplayName(item) + ": "
                        + EnumChatFormatting.GOLD
                        + nc.toWideReadableForm(amount)
                        + EnumChatFormatting.RESET);
            }

            Object2LongOpenHashMap<Fluid> fluidMap = new Object2LongOpenHashMap<>();
            fluidMap.putAll(GTUtility.convertFluidListToMap(slot.fluidInventory));

            for (Map.Entry<Fluid, Long> entry : fluidMap.object2LongEntrySet()) {
                FluidStack fluid = new FluidStack(entry.getKey(), 1);
                long amount = entry.getValue();
                ret.add(
                    fluid.getLocalizedName() + ": "
                        + EnumChatFormatting.AQUA
                        + nc.toWideReadableForm(amount)
                        + EnumChatFormatting.RESET);
            }
        }
        return ret.toArray(new String[0]);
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
    public boolean allowPullStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false;
    }

    @Override
    public int getCircuitSlot() {
        return SLOT_CIRCUIT;
    }

    @Override
    public int getCircuitSlotX() {
        return 170;
    }

    @Override
    public int getCircuitSlotY() {
        return 64;
    }

    @Override
    public int getGUIWidth() {
        return 176 + 16;
    }

    @Override
    public int getGUIHeight() {
        return 184;
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings uiSettings) {
        return new SuperCraftingInputHatchMEGui(this).build(data, syncManager, uiSettings);
    }

    public int getPatternColumnsForGui() {
        return 10;
    }

    public int getPatternRowsForGui() {
        int patternColumns = getPatternColumnsForGui();
        return (MAX_PATTERN_COUNT + patternColumns - 1) / patternColumns;
    }

    public int getManualSlotStartForGui() {
        return SLOT_MANUAL_START;
    }

    public int getPatternManualSlotStartForGui(int patternSlot) {
        return MAX_INV_COUNT + patternSlot * 9;
    }

    public boolean isPatternOptimizationDisabledForGui() {
        return disablePatternOptimization;
    }

    public void setPatternOptimizationDisabled(boolean disabled) {
        disablePatternOptimization = disabled;
    }

    public boolean isShowPatternForGui() {
        return showPattern;
    }

    @Override
    public void updateSlots() {
        for (int slotId = SLOT_MANUAL_START; slotId < SLOT_MANUAL_START + SLOT_MANUAL_SIZE; ++slotId) {
            if (mInventory[slotId] != null && mInventory[slotId].stackSize <= 0) mInventory[slotId] = null;
        }
        for (int slotId = MAX_INV_COUNT; slotId < MAX_INV_COUNT + MAX_PATTERN_COUNT * 9; ++slotId) {
            if (mInventory[slotId] != null && mInventory[slotId].stackSize <= 0) mInventory[slotId] = null;
        }
    }

    public BaseActionSource getRequest() {
        if (requestSource == null) requestSource = new MachineSource((IActionHost) getBaseMetaTileEntity());
        return requestSource;
    }

    public void onPatternChange(int index, ItemStack newItem) {
        if (!getBaseMetaTileEntity().isServerSide()) return;
        if (index < 0 || index >= internalInventory.length) return;

        PatternSlot<SuperCraftingInputHatchME> originalPattern = internalInventory[index];
        if (originalPattern != null && ItemStack.areItemStacksEqual(originalPattern.pattern, newItem)) return;

        PatternSlot<SuperCraftingInputHatchME> replacement = newItem != null
            && newItem.getItem() instanceof ICraftingPatternItem ? new PatternSlot<>(newItem, this, index) : null;
        if (originalPattern == null && replacement == null) return;
        if (originalPattern != null) {
            if (replacement != null && originalPattern.patternDetails != null
                && originalPattern.patternDetails.equals(replacement.patternDetails)) return;
            originalPattern.refund(getProxy(), getRequest(), true);
            for (ProcessingLogic pl : processingLogics) {
                pl.removeInventoryRecipeCache(originalPattern);
            }
            internalInventory[index] = null;
            unmapPatternSlot(originalPattern);
        }

        internalInventory[index] = replacement;
        installedPatterns = null;
        if (replacement != null) {
            if (replacement.patternDetails != null) {
                patternDetailsPatternSlotMap.put(replacement.patternDetails, replacement);
            }
            lastNonNullIndex = Math.max(lastNonNullIndex, index);
        } else if (index == lastNonNullIndex) {
            refreshLastNonNullIndex();
        }
        needPatternSync = true;
    }

    private void unmapPatternSlot(PatternSlot<SuperCraftingInputHatchME> removed) {
        ICraftingPatternDetails details = removed.getPatternDetails();
        if (details == null || patternDetailsPatternSlotMap.get(details) != removed) return;
        for (PatternSlot<SuperCraftingInputHatchME> slot : internalInventory) {
            if (slot != null && details.equals(slot.getPatternDetails())) {
                patternDetailsPatternSlotMap.put(details, slot);
                return;
            }
        }
        patternDetailsPatternSlotMap.remove(details);
    }

    public void refreshLastNonNullIndex() {
        lastNonNullIndex = internalInventory.length - 1;
        while (lastNonNullIndex >= 0 && internalInventory[lastNonNullIndex] == null) lastNonNullIndex--;
    }

    // Keep the slot order, including duplicate patterns. The buffers themselves stay live.
    private List<PatternSlot<SuperCraftingInputHatchME>> installedPatterns() {
        if (installedPatterns == null) {
            installedPatterns = Arrays.stream(internalInventory)
                .filter(Objects::nonNull)
                .toList();
        }
        return installedPatterns;
    }

    @Override
    public ItemStack[] getSharedItems() {
        int count = 0;
        for (int i = SLOT_CIRCUIT; i < MAX_INV_COUNT; i++) {
            if (mInventory[i] != null) count++;
        }
        if (count == 0) return GTValues.emptyItemStackArray;
        ItemStack[] sharedItems = new ItemStack[count];
        int index = 0;
        for (int i = SLOT_CIRCUIT; i < MAX_INV_COUNT; i++) {
            if (mInventory[i] != null) sharedItems[index++] = mInventory[i];
        }
        return sharedItems;
    }

    public void setProcessingLogic(ProcessingLogic pl) {
        if (!processingLogics.contains(pl)) {
            processingLogics.add(Objects.requireNonNull(pl));
        }
    }

    public void resetCraftingInputRecipeMap() {
        for (ProcessingLogic pl : processingLogics) {
            for (PatternSlot<SuperCraftingInputHatchME> sl : installedPatterns()) {
                pl.removeInventoryRecipeCache(sl);
            }
        }
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        NBTTagCompound tag = accessor.getNBTData();
        gtnl$addWailaName(currenttip, tag);
        currenttip.add(
            StatCollector.translateToLocal(
                "gtnl.interface.show_pattern." + (tag.getBoolean("showPattern") ? "enabled" : "disabled")));
        if (tag.hasKey("inventory")) {
            NBTTagList inventory = tag.getTagList("inventory", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < inventory.tagCount(); ++i) {
                NBTTagCompound item = inventory.getCompoundTagAt(i);
                String name = gtnl$getWailaInventoryName(item);
                long amount = item.getLong("amount");
                if (!name.isEmpty()) {
                    currenttip.add(
                        name + ": "
                            + EnumChatFormatting.GOLD
                            + ReadableNumberConverter.INSTANCE.toWideReadableForm(amount)
                            + EnumChatFormatting.RESET);
                }
            }
        }
        super.getWailaBody(itemStack, currenttip, accessor, config);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        gtnl$writeWailaName(tag);
        tag.setBoolean("showPattern", showPattern);
        NBTTagList inventory = new NBTTagList();

        Object2LongOpenHashMap<String> entryToAmount = new Object2LongOpenHashMap<>();
        Map<String, NBTTagCompound> entries = new Object2ObjectOpenHashMap<>();

        Iterator<PatternSlot<SuperCraftingInputHatchME>> it = inventories();
        while (it.hasNext()) {
            PatternSlot<SuperCraftingInputHatchME> i = it.next();
            for (ItemStack item : i.itemInventory) {
                if (item != null && item.stackSize > 0) {
                    ItemStack displayStack = item.copy();
                    displayStack.stackSize = 1;
                    NBTTagCompound entry = displayStack.writeToNBT(new NBTTagCompound());
                    String key = "item:" + entry;
                    entryToAmount.merge(key, item.stackSize, Long::sum);
                    entries.putIfAbsent(key, entry);
                }
            }
            for (FluidStack fluid : i.fluidInventory) {
                if (fluid != null && fluid.amount > 0) {
                    FluidStack displayFluid = fluid.copy();
                    displayFluid.amount = 1;
                    NBTTagCompound entry = displayFluid.writeToNBT(new NBTTagCompound());
                    String key = "fluid:" + entry;
                    entryToAmount.merge(key, fluid.amount, Long::sum);
                    entries.putIfAbsent(key, entry);
                }
            }
        }

        for (Map.Entry<String, Long> entry : entryToAmount.object2LongEntrySet()) {
            NBTTagCompound summary = new NBTTagCompound();
            summary.setByte(
                "type",
                (byte) (entry.getKey()
                    .startsWith("item:") ? 0 : 1));
            summary.setTag("entry", entries.get(entry.getKey()));
            summary.setLong("amount", entry.getValue());
            inventory.appendTag(summary);
        }

        tag.setTag("inventory", inventory);
    }

    private void gtnl$writeWailaName(NBTTagCompound tag) {
        ItemStack crafterIcon = getCrafterIcon();
        IGregTechTileEntity base = getBaseMetaTileEntity();
        IChatComponent suffix = !hasCustomName() && base instanceof IInterfaceNameProvider provider
            ? provider.getInterfaceNameSuffix()
            : null;
        NBTTagList manualItems = new NBTTagList();
        if (!hasCustomName()) {
            for (int i = SLOT_MANUAL_START; i < SLOT_MANUAL_START + SLOT_MANUAL_SIZE; i++) {
                ItemStack stack = mInventory[i];
                if (stack != null) manualItems.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
        }
        if (!hasCustomName() && crafterIcon == null && suffix == null && manualItems.tagCount() == 0) return;

        InterfaceNameLocalization.writeName(tag, "gtnl$superCrafting", getRawName(), suffix, getDisplayRep());
        if (manualItems.tagCount() > 0) tag.setTag("gtnl$superCraftingManualItems", manualItems);
    }

    private static void gtnl$addWailaName(List<String> currenttip, NBTTagCompound tag) {
        String name = InterfaceNameLocalization.localizeName(tag, "gtnl$superCrafting");
        if (!name.isEmpty()) currenttip.add(EnumChatFormatting.AQUA + name + EnumChatFormatting.RESET);

        NBTTagList manualItems = tag.getTagList("gtnl$superCraftingManualItems", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < manualItems.tagCount(); i++) {
            ItemStack stack = ItemStack.loadItemStackFromNBT(manualItems.getCompoundTagAt(i));
            if (stack != null) {
                currenttip.add(
                    EnumChatFormatting.AQUA + "  "
                        + CommonBaseMetaTileEntity.getShortItemDisplayName(stack)
                        + EnumChatFormatting.RESET);
            }
        }
    }

    private static String gtnl$getWailaInventoryName(NBTTagCompound entry) {
        NBTTagCompound stackTag = entry.getCompoundTag("entry");
        if (entry.getByte("type") == 0) {
            ItemStack stack = ItemStack.loadItemStackFromNBT(stackTag);
            return stack == null ? "" : stack.getDisplayName();
        }
        FluidStack fluid = FluidStack.loadFluidStackFromNBT(stackTag);
        return fluid == null ? "" : fluid.getLocalizedName();
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!isActive()) return;

        for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
            ICraftingPatternDetails details = slot.getPatternDetails();
            if (details == null) {
                ScienceNotLeisure.LOG.warn(
                    "Found an invalid pattern at {} in dim {}",
                    getBaseMetaTileEntity().getCoords(),
                    getBaseMetaTileEntity().getWorld().provider.dimensionId);
                continue;
            }
            craftingTracker.addCraftingOption(this, details);
        }
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails patternDetails, InventoryCrafting table) {
        if (!isActive()) return false;
        if (!getBaseMetaTileEntity().isAllowedToWork()) return false;

        if (!(table instanceof MEInventoryCrafting meInventoryCrafting)) return false;

        PatternSlot<SuperCraftingInputHatchME> patternSlot = patternDetailsPatternSlotMap.get(patternDetails);
        if (patternSlot == null || !patternSlot.insertItemsAndFluids(meInventoryCrafting)) {
            return false;
        }
        notifyWatchers();
        return true;
    }

    @Override
    public boolean isBusy() {
        return false;
    }

    @Override
    public Iterator<PatternSlot<SuperCraftingInputHatchME>> inventories() {
        return installedPatterns().iterator();
    }

    @Override
    public void onBlockDestroyed() {
        refundAll(true);
        super.onBlockDestroyed();
    }

    public void refundAll(boolean shouldDrop) {
        for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
            slot.refund(getProxy(), getRequest(), shouldDrop);
        }
    }

    @Override
    public void onLeftclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer) {
        if (!(aPlayer instanceof EntityPlayerMP)) return;

        ItemStack dataStick = aPlayer.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(dataStick, false, true)) return;

        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("typeSuper", "SuperCraftingInputBuffer");
        tag.setInteger("xSuper", aBaseMetaTileEntity.getXCoord());
        tag.setInteger("ySuper", aBaseMetaTileEntity.getYCoord());
        tag.setInteger("zSuper", aBaseMetaTileEntity.getZCoord());

        dataStick.stackTagCompound = tag;
        dataStick.setStackDisplayName(
            "Super Crafting Input Buffer Link Data Stick (" + aBaseMetaTileEntity
                .getXCoord() + ", " + aBaseMetaTileEntity.getYCoord() + ", " + aBaseMetaTileEntity.getZCoord() + ")");
        aPlayer
            .addChatMessage(new ChatComponentTranslation("gtnl.hatch.super_crafting_input_me.info.connection_saved"));
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer, ForgeDirection side,
        float aX, float aY, float aZ) {
        final ItemStack is = aPlayer.inventory.getCurrentItem();
        if (is != null && is.getItem() instanceof ToolQuartzCuttingKnife) {
            if (ForgeEventFactory.onItemUseStart(aPlayer, is, 1) <= 0) return false;
            IGregTechTileEntity te = getBaseMetaTileEntity();
            aPlayer.openGui(
                AppEng.instance(),
                GuiBridge.GUI_RENAMER.ordinal() << 5 | (side.ordinal()),
                te.getWorld(),
                te.getXCoord(),
                te.getYCoord(),
                te.getZCoord());
            return true;
        }
        return super.onRightclick(aBaseMetaTileEntity, aPlayer, side, aX, aY, aZ);
    }

    @Override
    public ItemStack getCrafterIcon() {
        return getMachineCraftingIcon();
    }

    @Override
    public void markDirty() {
        super.markDirty();
        resetCraftingInputRecipeMap();
    }

    public boolean postMEPatternChange() {
        // don't post until it's active
        if (!getProxy().isActive()) return false;
        try {
            getProxy().getGrid()
                .postEvent(new MENetworkCraftingPatternChange(this, getProxy().getNode()));
        } catch (GridAccessException ignored) {
            return false;
        }
        return true;
    }

    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        super.setInventorySlotContents(aIndex, aStack);
        if (aIndex >= MAX_PATTERN_COUNT) return;
        onPatternChange(aIndex, aStack);
    }

    @Override
    public String getCustomName() {
        return customName;
    }

    @Override
    public boolean hasCustomName() {
        return customName != null && !this.customName.isEmpty();
    }

    @Override
    public void setCustomName(String name) {
        customName = name;
    }

    @Override
    public Optional<IDualInputInventory> getFirstNonEmptyInventory() {
        for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
            if (!slot.isEmpty()) return Optional.of(slot);
        }
        return Optional.empty();
    }

    @Override
    public boolean supportsFluids() {
        return this.supportFluids;
    }

    @Override
    public IAEStackType<?>[] getSupportedStackTypes() {
        if (supportFluids) {
            return new IAEStackType<?>[] { ITEM_STACK_TYPE, FLUID_STACK_TYPE };
        }
        return new IAEStackType<?>[] { ITEM_STACK_TYPE };
    }

    @Override
    public List<ItemStack> getItemsForHoloGlasses() {
        List<ItemStack> list = new ObjectArrayList<>();
        for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
            if (slot.patternDetails == null) continue;
            IAEItemStack[] outputs = slot.getPatternDetails()
                .getCondensedOutputs();
            if (outputs.length > 0) list.add(outputs[0].getItemStack());
        }
        return list;
    }

    public void doublePatterns(int val) {
        boolean fast = (val & 1) != 0;
        boolean backwards = (val & 2) != 0;
        CraftingGridCache.pauseRebuilds();
        try {
            for (PatternSlot<SuperCraftingInputHatchME> slot : installedPatterns()) {
                ICraftingPatternDetails details = slot.patternDetails;
                if (details == null || details.isCraftable()) continue;
                int max = backwards ? PatternMultiplierHelper.getMaxBitDivider(details)
                    : PatternMultiplierHelper.getMaxBitMultiplier(details);
                if (max <= 0) continue;
                ItemStack copy = slot.pattern.copy();
                PatternMultiplierHelper.applyModification(copy, (fast ? Math.min(3, max) : 1) * (backwards ? -1 : 1));
                setInventorySlotContents(slot.slotIndex, copy);
            }
        } finally {
            CraftingGridCache.unpauseRebuilds();
        }
    }

    // Each pattern slot in the crafting input hatch has its own internal inventory
    public static class PatternSlot<P extends IMetaTileEntity & IDualInputHatch>
        implements IDualInputInventoryWithPattern {

        public final P parentMTE;
        public final ItemStack pattern;
        @Getter
        public final ICraftingPatternDetails patternDetails;
        public final GTUtility.ItemId patternItemId;
        public final int slotIndex;
        public final List<ItemStack> itemInventory;
        public final List<FluidStack> fluidInventory;

        public PatternSlot(ItemStack pattern, P parent, int index) {
            this(pattern, null, parent, index);
        }

        public PatternSlot(ItemStack pattern, NBTTagCompound nbt, P parent, int index) {
            this.pattern = pattern;
            this.parentMTE = parent;
            this.patternDetails = ((ICraftingPatternItem) Objects.requireNonNull(pattern.getItem())).getPatternForItem(
                pattern,
                parent.getBaseMetaTileEntity()
                    .getWorld());
            this.slotIndex = index;
            this.itemInventory = new ObjectArrayList<>();
            this.fluidInventory = new ObjectArrayList<>();
            this.patternItemId = GTUtility.ItemId.create(pattern);

            if (nbt == null) return;
            NBTTagList inv = nbt.getTagList("inventory", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < inv.tagCount(); i++) {
                NBTTagCompound tagItemStack = inv.getCompoundTagAt(i);
                ItemStack item = GTUtility.loadItem(tagItemStack);
                if (item != null) {
                    if (item.stackSize > 0) {
                        itemInventory.add(item);
                    }
                } else {
                    ScienceNotLeisure.LOG.warn(
                        "An error occurred while loading contents of ME Super Crafting Input Bus. This item has been voided: {}",
                        tagItemStack);
                }
            }
            NBTTagList fluidInv = nbt.getTagList("fluidInventory", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < fluidInv.tagCount(); i++) {
                NBTTagCompound tagFluidStack = fluidInv.getCompoundTagAt(i);
                FluidStack fluid = FluidStack.loadFluidStackFromNBT(tagFluidStack);
                if (fluid != null) {
                    if (fluid.amount > 0) {
                        fluidInventory.add(fluid);
                    }
                } else {
                    ScienceNotLeisure.LOG.warn(
                        "An error occurred while loading contents of ME Super Crafting Input Bus. This fluid has been voided: {}",
                        tagFluidStack);
                }
            }
        }

        public ItemStack[] getNonNullManualInventory() {
            return collectItemInputs(Collections.emptyList());
        }

        private ItemStack[] collectItemInputs(List<ItemStack> buffered) {
            ItemStack[] inventory = parentMTE.getRealInventory();
            int base = MAX_INV_COUNT + slotIndex * 9;
            int count = buffered.size();
            for (int i = base; i < base + 9; i++) {
                if (inventory[i] != null && inventory[i].stackSize > 0) count++;
            }
            if (count == 0) return GTValues.emptyItemStackArray;

            ItemStack[] inputs = buffered.toArray(new ItemStack[count]);
            int index = buffered.size();
            if (index < count) {
                for (int i = base; i < base + 9; i++) {
                    if (inventory[i] != null && inventory[i].stackSize > 0) inputs[index++] = inventory[i];
                }
            }
            return inputs;
        }

        public void updateSlotItems() {
            for (int i = itemInventory.size() - 1; i >= 0; i--) {
                ItemStack itemStack = itemInventory.get(i);
                if (itemStack == null || itemStack.stackSize <= 0) {
                    itemInventory.remove(i);
                }
            }
        }

        public void updateSlotFluids() {
            for (int i = fluidInventory.size() - 1; i >= 0; i--) {
                FluidStack fluidStack = fluidInventory.get(i);
                if (fluidStack == null || fluidStack.amount <= 0) {
                    fluidInventory.remove(i);
                }
            }
        }

        public boolean isManualItemEmpty() {
            ItemStack[] inventory = parentMTE.getRealInventory();
            int base = MAX_INV_COUNT + slotIndex * 9;
            for (int i = base; i < base + 9; i++) {
                if (inventory[i] != null && inventory[i].stackSize > 0) return false;
            }
            return true;
        }

        public boolean isItemEmpty() {
            updateSlotItems();
            return itemInventory.isEmpty() && isManualItemEmpty();
        }

        public boolean isFluidEmpty() {
            updateSlotFluids();
            return fluidInventory.isEmpty();
        }

        @Override
        public boolean isEmpty() {
            return isItemEmpty() && isFluidEmpty();
        }

        @Override
        public ItemStack[] getItemInputs() {
            updateSlotItems();
            return collectItemInputs(itemInventory);
        }

        @Override
        public FluidStack[] getFluidInputs() {
            if (isFluidEmpty()) return GTValues.emptyFluidStackArray;
            return fluidInventory.toArray(new FluidStack[fluidInventory.size()]);
        }

        @Override
        public GTDualInputPattern getPatternInputs() {
            GTDualInputPattern dualInputs = new GTDualInputPattern();

            ItemStack[] sharedItems = this.parentMTE.getSharedItems();
            ItemStack[] manualInventory = getNonNullManualInventory();
            List<IAEStack<?>> patternInputs = null;
            if (this.patternDetails != null) {
                try {
                    CraftingGridCache cache = this.parentMTE.getProxy()
                        .getGrid()
                        .getCache(ICraftingGrid.class);
                    patternInputs = TunnelPatternExpander.expandInputs(this.patternDetails.getAEInputs(), cache, null);
                } catch (Exception ignored) {}
                if (patternInputs == null) patternInputs = Arrays.asList(this.patternDetails.getAEInputs());
            } else {
                patternInputs = Collections.emptyList();
            }
            ObjectArrayList<ItemStack> inputItems = new ObjectArrayList<>(
                sharedItems.length + manualInventory.length + patternInputs.size());
            ObjectArrayList<FluidStack> inputFluids = new ObjectArrayList<>(patternInputs.size());

            Collections.addAll(inputItems, sharedItems);

            for (IAEStack<?> singleInput : patternInputs) {
                if (singleInput instanceof IAEItemStack itemInput) {
                    inputItems.add(itemInput.getItemStack());
                } else if (singleInput instanceof IAEFluidStack fluidInput) {
                    inputFluids.add(fluidInput.getFluidStack());
                }
            }

            Collections.addAll(inputItems, manualInventory);

            dualInputs.inputItems = inputItems.toArray(new ItemStack[0]);
            dualInputs.inputFluid = inputFluids.isEmpty() ? GTValues.emptyFluidStackArray
                : inputFluids.toArray(new FluidStack[0]);
            return dualInputs;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            PatternSlot<?> that = (PatternSlot<?>) o;
            return Objects.equals(pattern, that.pattern);
        }

        @Override
        public int hashCode() {
            return patternItemId.hashCode();
        }

        /**
         * Try to refund the items and fluids back.
         *
         * <p>
         * Push all the items and fluids back to the AE network first. If shouldDrop is true, the remaining are
         * dropped to the world (the fluids are dropped as AE2FC fluid drop). Otherwise, they are still left in the
         * inventory.
         */
        public void refund(AENetworkProxy proxy, BaseActionSource src, boolean shouldDrop) {
            updateSlotItems();
            updateSlotFluids();
            if (itemInventory.isEmpty() && fluidInventory.isEmpty()) return;

            try {
                var storage = proxy.getStorage();
                var energy = proxy.getEnergy();
                if (!itemInventory.isEmpty()) {
                    IMEMonitor<IAEItemStack> items = storage.getItemInventory();
                    for (ItemStack item : itemInventory) {
                        IAEItemStack rest = Platform.poweredInsert(
                            energy,
                            items,
                            AEApi.instance()
                                .storage()
                                .createItemStack(item),
                            src);
                        item.stackSize = rest == null ? 0 : (int) rest.getStackSize();
                    }
                    updateSlotItems();
                }
                if (!fluidInventory.isEmpty()) {
                    IMEMonitor<IAEFluidStack> fluids = storage.getFluidInventory();
                    for (FluidStack fluid : fluidInventory) {
                        IAEFluidStack rest = Platform.poweredInsert(
                            energy,
                            fluids,
                            AEApi.instance()
                                .storage()
                                .createFluidStack(fluid),
                            src);
                        fluid.amount = rest == null ? 0 : (int) rest.getStackSize();
                    }
                    updateSlotFluids();
                }
            } catch (GridAccessException ignored) {
                // A disconnected grid leaves the entire buffer for the same remainder handling.
            }

            if (!shouldDrop || !Gregtech.machines.allowCribDropItems) return;
            IGregTechTileEntity base = parentMTE.getBaseMetaTileEntity();
            for (ItemStack item : itemInventory) {
                drop(base, item.copy());
                item.stackSize = 0;
            }
            fluidInventory.removeIf(fluid -> {
                ItemStack packet = ItemFluidPacket.newStack(fluid);
                if (packet == null) return false;
                drop(base, packet);
                fluid.amount = 0;
                return true;
            });
            itemInventory.clear();
        }

        private static void drop(IGregTechTileEntity base, ItemStack stack) {
            GTUtility.dropItemToBlockPos(
                base.getWorld(),
                base.getXCoord(),
                base.getYCoord(),
                base.getZCoord(),
                stack,
                true,
                false);
        }

        private void insertItem(IAEItemStack inserted) {
            long remaining = inserted.getStackSize();
            ItemStack stack = inserted.getItemStack();
            for (ItemStack item : itemInventory) {
                if (item.stackSize == Integer.MAX_VALUE || !GTUtility.areStacksEqual(stack, item)) continue;
                int added = (int) Math.min(remaining, Integer.MAX_VALUE - item.stackSize);
                item.stackSize += added;
                remaining -= added;
                if (remaining == 0) return;
            }
            while (remaining > Integer.MAX_VALUE) {
                itemInventory.add(inserted.getItemStack());
                remaining -= Integer.MAX_VALUE;
            }
            if (remaining > 0) {
                stack.stackSize = (int) remaining;
                itemInventory.add(stack);
            }
        }

        private void insertFluid(IAEFluidStack inserted) {
            long remaining = inserted.getStackSize();
            FluidStack stack = inserted.getFluidStack();
            for (FluidStack fluid : fluidInventory) {
                if (fluid.amount == Integer.MAX_VALUE || !GTUtility.areFluidsEqual(stack, fluid)) continue;
                int added = (int) Math.min(remaining, Integer.MAX_VALUE - fluid.amount);
                fluid.amount += added;
                remaining -= added;
                if (remaining == 0) return;
            }
            while (remaining > Integer.MAX_VALUE) {
                fluidInventory.add(inserted.getFluidStack());
                remaining -= Integer.MAX_VALUE;
            }
            if (remaining > 0) {
                stack.amount = (int) remaining;
                fluidInventory.add(stack);
            }
        }

        public boolean insertItemsAndFluids(MEInventoryCrafting inventoryCrafting) {
            // AE retains the entire crafting table on rejection. Validate it before changing any buffer.
            boolean fluids = parentMTE.supportsFluids();
            long stacks = 0;
            for (int i = 0; i < inventoryCrafting.getSizeInventory(); ++i) {
                IAEStack<?> stack = inventoryCrafting.getAEStackInSlot(i);
                if (stack == null) continue;
                if (stack instanceof IAEItemStack item) {
                    if (!fluids && item.getItem() instanceof ItemFluidPacket) return false;
                } else if (!fluids || !(stack instanceof IAEFluidStack)) {
                    return false;
                }
                long amount = stack.getStackSize();
                if (amount < 0) return false;
                if (amount > 0) stacks += 1 + (amount - 1) / Integer.MAX_VALUE;
                if (stacks > SuperDualInputHatchME.MAX_INT_STACKS) return false;
            }
            for (int i = 0; i < inventoryCrafting.getSizeInventory(); ++i) {
                IAEStack<?> stack = inventoryCrafting.getAEStackInSlot(i);
                if (stack instanceof IAEFluidStack fluidStack) {
                    insertFluid(fluidStack);
                } else if (stack instanceof IAEItemStack itemStack) {
                    insertItem(itemStack);
                }
            }
            return true;
        }

        public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
            nbt.setTag("pattern", pattern.writeToNBT(new NBTTagCompound()));

            NBTTagList itemInventoryNbt = new NBTTagList();
            for (ItemStack itemStack : this.itemInventory) {
                itemInventoryNbt.appendTag(GTUtility.saveItem(itemStack));
            }
            nbt.setTag("inventory", itemInventoryNbt);

            NBTTagList fluidInventoryNbt = new NBTTagList();
            for (FluidStack fluidStack : fluidInventory) {
                fluidInventoryNbt.appendTag(fluidStack.writeToNBT(new NBTTagCompound()));
            }
            nbt.setTag("fluidInventory", fluidInventoryNbt);

            return nbt;
        }
    }
}
