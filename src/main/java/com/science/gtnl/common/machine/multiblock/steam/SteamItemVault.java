package com.science.gtnl.common.machine.multiblock.steam;

import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;
import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.google.common.collect.ImmutableMap;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.api.IStackVault;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.gui.modularui.multiblock.SteamItemVaultGui;
import com.science.gtnl.common.machine.hatch.VaultPortHatch;
import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.enums.BlockIcons;

import appeng.api.AEApi;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusInput;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;
import lombok.Setter;

@IMetaTileEntity.SkipGenerateDescription
public class SteamItemVault extends SteamMultiMachineBase<SteamItemVault>
    implements ISurvivalConstructable, IStackVault {

    public static final long MAX_DISTINCT_ITEMS = 1024;
    public static final BigInteger MAX_CAPACITY_ITEM = BigInteger.valueOf(640000)
        .multiply(BigInteger.valueOf(MAX_DISTINCT_ITEMS));
    public static final NumberFormat NF = NumberFormat.getNumberInstance();

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String SIV_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/steam_item_vault";
    private static final String[][] SHAPE = StructureUtils.readStructureFromFile(SIV_STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 3;
    private static final int VERTICAL_OFF_SET = 8;
    private static final int DEPTH_OFF_SET = 0;
    private static final char GUI_PAYLOAD_SEPARATOR = '\t';

    public BigInteger capacityItem = MAX_CAPACITY_ITEM;
    public long capacityPerItem = capacityItem.divide(BigInteger.valueOf(MAX_DISTINCT_ITEMS))
        .longValue();
    public boolean locked = true;
    private String typeCountPayloadForGui = "";

    @Setter
    @Getter
    public boolean doVoidExcess = false;

    public VaultPortHatch portHatch = null;
    public IItemList<IAEItemStack> STORE_ITEM = AEApi.instance()
        .storage()
        .createItemList();
    // AE only removes empty records when iterating the list.
    private int storedItemTypes;

    public SteamItemVault(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public SteamItemVault(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SteamItemVault(this.mName);
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new SteamItemVaultGui(this);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        if (checkStructure(true, getBaseMetaTileEntity())) {
            this.mStartUpCheck = -1;
            this.mUpdate = 200;
        }
        super.onFirstTick(aBaseMetaTileEntity);
    }

    @Override
    public void onBlockDestroyed() {
        if (portHatch != null && portHatch.controller == this) {
            portHatch.unbind();
        }
        super.onBlockDestroyed();
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPostTick(aBaseMetaTileEntity, aTick);
        if (aBaseMetaTileEntity.isServerSide()) {
            this.locked = !aBaseMetaTileEntity.isActive();
        }
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        portHatch = null;
    }

    @Override
    public boolean checkStructure(boolean force, IGregTechTileEntity tile) {
        VaultPortHatch previous = portHatch;
        boolean formed = super.checkStructure(force, tile);
        if (tile.isServerSide()) VaultPortHatch.updateBinding(this, previous, formed ? portHatch : null);
        return formed;
    }

    @Override
    public IStructureDefinition<SteamItemVault> getStructureDefinition() {
        return StructureDefinition.<SteamItemVault>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(SHAPE))
            .addElement('A', GTNLCasings.HyperPressureBreelCasing.asElement())
            .addElement('B', GTStructureUtility.ofFrame(Materials.Steel))
            .addElement(
                'C',
                StructureUtility.ofChain(
                    buildSteamWirelessInput(SteamItemVault.class).casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    buildSteamBigInput(SteamItemVault.class).casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    buildSteamInput(SteamItemVault.class).casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    GTStructureUtility.buildHatchAdder(SteamItemVault.class)
                        .hatchClass(VaultPortHatch.class)
                        .shouldReject(t -> t.portHatch != null)
                        .adder(SteamItemVault::addPortBusToMachineList)
                        .casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    GTStructureUtility.buildHatchAdder(SteamItemVault.class)
                        .atLeast(STEAM_INPUT_BUS, STEAM_OUTPUT_BUS, HatchElement.InputHatch)
                        .casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    StructureUtility.onElementPass(x -> x.mCountCasing++, GTNLCasings.VibrationSafeCasing.asElement())))
            .addElement('D', GTStructureUtility.chainAllGlasses())
            .build();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        this.buildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            hintsOnly,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (this.mMachine) return -1;
        return this.survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) {
            return;
        }
        checkHatch(errors);
        checkCasingMin(errors, mCountCasing, 30);
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        mEfficiency = 10000;
        mEfficiencyIncrease = 10000;
        lEUt = -128;
        mMaxProgresstime = 20;
        if (locked) return CheckRecipeResultRegistry.SUCCESSFUL;

        boolean consumed = false;
        for (ItemStack item : getStoredInputs()) {
            int accepted = (int) injectStack(AEItemStack.create(item), true);
            if (accepted == 0) continue;
            item.stackSize -= accepted;
            consumed = true;
        }
        if (consumed) updateSlots();

        if (!mOutputBusses.isEmpty() || !mSteamOutputs.isEmpty()) {
            IAEItemStack stored = STORE_ITEM.getFirstItem();
            if (stored != null) {
                ItemStack offered = stored.getItemStack();
                ItemStack remaining = tryAddOutput(offered);
                int accepted = offered.stackSize - (remaining == null ? 0 : remaining.stackSize);
                if (accepted > 0) extractStack(
                    stored.copy()
                        .setStackSize(accepted),
                    true);
            }
        }

        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public ArrayList<ItemStack> getStoredInputsForColor(Optional<Byte> color) {
        ArrayList<ItemStack> rList = new ArrayList<>();
        Map<ItemId, ItemStack> inputsFromME = new Object2ObjectOpenHashMap<>();
        for (MTEHatchInputBus tHatch : GTUtility.validMTEList(mInputBusses)) {
            if (tHatch instanceof MTEHatchCraftingInputME) {
                continue;
            }
            byte busColor = tHatch.getColor();
            if (color.isPresent() && busColor != -1 && busColor != color.get()) continue;
            tHatch.mRecipeMap = getRecipeMap();
            IGregTechTileEntity tileEntity = tHatch.getBaseMetaTileEntity();
            boolean isMEBus = tHatch instanceof MTEHatchInputBusME;
            assert tileEntity != null;
            for (int i = tileEntity.getSizeInventory() - 1; i >= 0; i--) {
                ItemStack itemStack = tileEntity.getStackInSlot(i);
                if (itemStack != null && itemStack.stackSize > 0) {
                    if (isMEBus) {
                        inputsFromME.put(ItemId.createNoCopy(itemStack), itemStack);
                    } else {
                        rList.add(itemStack);
                    }
                }
            }
        }

        for (MTEHatchSteamBusInput tHatch : GTUtility.validMTEList(mSteamInputs)) {
            byte busColor = tHatch.getColor();
            if (color.isPresent() && busColor != -1 && busColor != color.get()) continue;
            tHatch.mRecipeMap = getRecipeMap();
            IGregTechTileEntity tileEntity = tHatch.getBaseMetaTileEntity();
            assert tileEntity != null;
            for (int i = tileEntity.getSizeInventory() - 1; i >= 0; i--) {
                ItemStack itemStack = tileEntity.getStackInSlot(i);
                if (itemStack != null && itemStack.stackSize > 0) {
                    rList.add(itemStack);
                }
            }
        }

        if (!inputsFromME.isEmpty()) {
            rList.addAll(inputsFromME.values());
        }
        return rList;
    }

    @Override
    public int getCasingTextureID() {
        return GTNLCasings.VibrationSafeCasing.getTextureId();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        if (side == facing) {
            if (aActive) {
                return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_STEAM_ITEM_VAULT_ACTIVE)
                        .extFacing()
                        .build(),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_STEAM_ITEM_VAULT_ACTIVE_GLOW)
                        .extFacing()
                        .glow()
                        .build() };
            }
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_STEAM_ITEM_VAULT)
                    .extFacing()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public String getMachineType() {
        return StatCollector.translateToLocal("gtnl.machine.steam_item_vault.recipe_type");
    }

    @Override
    public TooltipStats getTooltipStats() {
        return null;
    }

    @Override
    public Map<String, Object> getTooltipVars() {
        return ImmutableMap.of("max_types", MAX_DISTINCT_ITEMS, "capacity", NF.format(MAX_CAPACITY_ITEM));
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public String[] getInfoData() {
        ObjectArrayList<String> info = new ObjectArrayList<>();
        info.add(
            EnumChatFormatting.YELLOW + IGregTechDeviceInformation.encode("gtnl.waila.steam_item_vault.stored_items")
                + EnumChatFormatting.RESET);

        int index = 0;
        for (IAEItemStack tank : STORE_ITEM) {
            String localizedName = Objects.requireNonNull(
                tank.getItem()
                    .getItemStackDisplayName(tank.getItemStack()));
            String amount = NF.format(tank.getStackSize());
            String percentage = capacityPerItem > 0 ? String.valueOf(tank.getStackSize() * 100 / capacityPerItem) : "";
            info.add(MessageFormat.format("{0} - {1}: {2} ({3}%)", index++, localizedName, amount, percentage));
            if (index >= 32) {
                break;
            }
        }

        info.add(
            EnumChatFormatting.YELLOW
                + IGregTechDeviceInformation.encode("gtnl.waila.steam_item_vault.operational_data")
                + EnumChatFormatting.RESET);
        info.add(
            IGregTechDeviceInformation
                .encode("gtnl.waila.steam_item_vault.item_used", NF.format(getItemStoredAmount())));
        info.add(IGregTechDeviceInformation.encode("gtnl.waila.steam_item_vault.item_total", NF.format(capacityItem)));
        info.add(
            IGregTechDeviceInformation
                .encode("gtnl.waila.steam_item_vault.per_item_capacity", NF.format(capacityPerItem)));
        info.add(
            IGregTechDeviceInformation
                .encode("gtnl.waila.steam_item_vault.item_used_types", NF.format(stackTypesCount(ITEM_STACK_TYPE))));
        info.add(
            IGregTechDeviceInformation
                .encode("gtnl.waila.steam_item_vault.item_total_types", NF.format(maxStackTypes(ITEM_STACK_TYPE))));
        info.add(IGregTechDeviceInformation.encode("gtnl.waila.steam_item_vault.running_cost", getActualEnergyUsage()));
        info.add(IGregTechDeviceInformation.encode("gtnl.waila.steam_item_vault.auto_voiding", doVoidExcess));
        info.add(EnumChatFormatting.STRIKETHROUGH + "---------------------------------------------");
        return info.toArray(new String[0]);
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        this.setDoVoidExcess(!doVoidExcess);
        GTUtility.sendChatTrans(aPlayer, "gtnl.chat.steam_item_vault.auto_voiding", doVoidExcess);
    }

    @Override
    public void setItemNBT(NBTTagCompound aNBT) {
        aNBT.setByteArray("capacityItem", capacityItem.toByteArray());
        aNBT.setBoolean("doVoidExcess", doVoidExcess);
        aNBT.setBoolean("locked", locked);

        String uuid = ensureUUID(aNBT);
        NBTTagCompound storeRoot = new NBTTagCompound();
        storeRoot.setTag("STORE_ITEM", storedItemsTag());

        File dataDir = new File(DimensionManager.getCurrentSaveRootDirectory(), "data");
        File storeFile = new File(dataDir, "ItemVault_" + uuid + ".dat");
        File temporary = new File(dataDir, storeFile.getName() + "_tmp");
        try {
            Files.createDirectories(dataDir.toPath());
            CompressedStreamTools.write(storeRoot, temporary);
            Files.move(temporary.toPath(), storeFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            aNBT.removeTag("STORE_ITEM");
        } catch (IOException e) {
            ScienceNotLeisure.LOG.error("Could not write vault {}, retaining the inventory on the item", uuid, e);
            aNBT.setTag("STORE_ITEM", storeRoot.getTag("STORE_ITEM"));
            aNBT.removeTag("storeUUID");
        }
    }

    private NBTTagList storedItemsTag() {
        NBTTagList items = new NBTTagList();
        for (IAEItemStack item : STORE_ITEM) {
            NBTTagCompound tag = new NBTTagCompound();
            item.writeToNBT(tag);
            items.appendTag(tag);
        }
        return items;
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        aNBT.setByteArray("capacityItem", capacityItem.toByteArray());
        aNBT.setBoolean("doVoidExcess", doVoidExcess);
        aNBT.setBoolean("locked", locked);
        aNBT.setTag("STORE_ITEM", storedItemsTag());
        super.saveNBTData(aNBT);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        byte[] capacity = aNBT.getByteArray("capacityItem");
        setCapacityItem(capacity.length == 0 ? MAX_CAPACITY_ITEM : new BigInteger(capacity));
        setDoVoidExcess(aNBT.getBoolean("doVoidExcess"));
        locked = !aNBT.hasKey("locked") || aNBT.getBoolean("locked");
        STORE_ITEM = AEApi.instance()
            .storage()
            .createItemList();
        if (aNBT.hasKey("STORE_ITEM")) {
            readStoredItems(aNBT);
        } else if (aNBT.hasKey("storeUUID")) {
            File dataDir = new File(DimensionManager.getCurrentSaveRootDirectory(), "data");
            File vaultFile = new File(dataDir, "ItemVault_" + aNBT.getString("storeUUID") + ".dat");
            try {
                NBTTagCompound stored = CompressedStreamTools.read(vaultFile);
                if (stored != null && stored.hasKey("STORE_ITEM")) {
                    readStoredItems(stored);
                    if (!vaultFile.delete())
                        ScienceNotLeisure.LOG.warn("Could not remove imported vault {}", vaultFile);
                } else {
                    ScienceNotLeisure.LOG.warn("Missing inventory in vault {}", vaultFile);
                }
            } catch (IOException e) {
                ScienceNotLeisure.LOG.error("Could not import vault {}", vaultFile, e);
            }
        }
        storedItemTypes = STORE_ITEM.size();
        super.loadNBTData(aNBT);
    }

    private void readStoredItems(NBTTagCompound tag) {
        NBTTagList items = tag.getTagList("STORE_ITEM", 10);
        for (int i = 0; i < items.tagCount(); i++) {
            IAEItemStack stack = AEItemStack.loadItemStackFromNBT(items.getCompoundTagAt(i));
            if (stack != null && stack.getStackSize() > 0) STORE_ITEM.add(stack);
        }
    }

    @Override
    public boolean supportsStackType(IAEStackType<?> type) {
        return type == ITEM_STACK_TYPE;
    }

    @Override
    public Iterable<IAEStackType<?>> getSupportedStackTypes() {
        return Collections.singletonList(ITEM_STACK_TYPE);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends IAEStack<T>> IItemList<T> getStoredStacks(IAEStackType<T> type) {
        if (type == ITEM_STACK_TYPE) {
            return (IItemList<T>) STORE_ITEM;
        }
        return type.createList();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends IAEStack<T>> T getStoredStack(T stack) {
        if (stack == null || stack.getStackType() != ITEM_STACK_TYPE) return null;
        IAEItemStack stored = STORE_ITEM.findPrecise((IAEItemStack) stack);
        return stored == null || stored.getStackSize() == 0 ? null : (T) stored;
    }

    @Override
    public long stackTypesCount(IAEStackType<?> type) {
        return type == ITEM_STACK_TYPE ? storedItemTypes : 0;
    }

    @Override
    public long maxStackTypes(IAEStackType<?> type) {
        return type == ITEM_STACK_TYPE ? MAX_DISTINCT_ITEMS : 0;
    }

    @Override
    public long capacityPerStack(IAEStackType<?> type) {
        return type == ITEM_STACK_TYPE ? capacityPerItem : 0;
    }

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return false;
    }

    @Override
    public boolean supportsPowerPanel() {
        return false;
    }

    @Override
    public int getTierRecipes() {
        return 0;
    }

    @Override
    public <T extends IAEStack<T>> long injectStack(T stack, boolean doInput) {
        if (locked || stack == null || stack.getStackSize() <= 0 || stack.getStackType() != ITEM_STACK_TYPE) return 0;
        IAEItemStack itemStack = (IAEItemStack) stack;
        IAEItemStack stored = STORE_ITEM.findPrecise(itemStack);
        long storedSize = stored == null ? 0 : stored.getStackSize();
        if (storedSize >= capacityPerItem) return doVoidExcess ? itemStack.getStackSize() : 0;
        if (storedSize == 0 && storedItemTypes >= MAX_DISTINCT_ITEMS) return 0;

        long inserted = Math.min(itemStack.getStackSize(), capacityPerItem - storedSize);
        if (doInput && inserted > 0) {
            if (stored == null) {
                STORE_ITEM.addStorage(
                    inserted == itemStack.getStackSize() ? itemStack
                        : itemStack.copy()
                            .setStackSize(inserted));
            } else {
                stored.setStackSize(storedSize + inserted);
            }
            if (storedSize == 0) storedItemTypes++;
            onStorageChange(itemStack, inserted);
        }
        return doVoidExcess ? itemStack.getStackSize() : inserted;
    }

    @Override
    public <T extends IAEStack<T>> long extractStack(T stack, boolean doOutput) {
        if (locked || stack == null || stack.getStackSize() <= 0) return 0;
        T stored = getStoredStack(stack);
        if (stored == null) return 0;

        long extracted = Math.min(stored.getStackSize(), stack.getStackSize());
        if (doOutput && extracted > 0) {
            stored.setStackSize(stored.getStackSize() - extracted);
            if (stored.getStackSize() == 0) storedItemTypes--;
            onStorageChange(stack, -extracted);
        }
        return extracted;
    }

    private void onStorageChange(IAEStack<?> stack, long delta) {
        markDirty();
        if (portHatch != null && portHatch.controller == this) portHatch.postUpdate(stack, delta);
    }

    public void setCapacityItem(BigInteger capacityItem) {
        this.capacityItem = capacityItem.min(MAX_CAPACITY_ITEM)
            .max(BigInteger.ZERO);
        capacityPerItem = this.capacityItem.divide(BigInteger.valueOf(MAX_DISTINCT_ITEMS))
            .longValue();
    }

    public BigInteger getItemStoredAmount() {
        BigInteger amount = BigInteger.ZERO;
        for (IAEItemStack item : STORE_ITEM) {
            amount = amount.add(BigInteger.valueOf(item.getStackSize()));
        }
        return amount;
    }

    public String getTypeCountPayloadForGui() {
        return ITEM_STACK_TYPE.getId() + GUI_PAYLOAD_SEPARATOR
            + stackTypesCount(ITEM_STACK_TYPE)
            + GUI_PAYLOAD_SEPARATOR
            + maxStackTypes(ITEM_STACK_TYPE);
    }

    public void setTypeCountPayloadFromGui(String typeCountPayloadForGui) {
        this.typeCountPayloadForGui = typeCountPayloadForGui == null ? "" : typeCountPayloadForGui;
    }

    public String getSyncedTypeCountPayloadForGui() {
        return typeCountPayloadForGui;
    }

    private String ensureUUID(NBTTagCompound aNBT) {
        if (aNBT.hasKey("storeUUID")) {
            return aNBT.getString("storeUUID");
        }
        String uuid = UUID.randomUUID()
            .toString();
        aNBT.setString("storeUUID", uuid);
        return uuid;
    }

    public boolean addPortBusToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity != null) {
            IMetaTileEntity aMetaTileEntity = aTileEntity.getMetaTileEntity();
            if (aMetaTileEntity instanceof VaultPortHatch vaultPortHatch) {
                if (this.portHatch != null) return false;
                this.portHatch = vaultPortHatch;
                this.portHatch.updateTexture(aBaseCasingIndex);
                return true;
            }
        }
        return false;
    }
}
