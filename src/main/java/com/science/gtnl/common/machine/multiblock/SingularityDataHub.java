package com.science.gtnl.common.machine.multiblock;

import static appeng.util.item.AEFluidStackType.FLUID_STACK_TYPE;
import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;
import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.gtnllib.utils.GameUtils;
import com.science.gtnl.api.IStackVault;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.gui.modularui.multiblock.SingularityDataHubGui;
import com.science.gtnl.common.machine.hatch.VaultPortHatch;
import com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.enums.BlockIcons;

import appeng.api.storage.data.AEStackTypeRegistry;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Textures;
import gregtech.api.enums.TierEU;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTUtility;
import gregtech.api.util.GTUtility.ItemId;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import lombok.Getter;
import lombok.Setter;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateDescription
public class SingularityDataHub extends MultiMachineBase<SingularityDataHub>
    implements ISurvivalConstructable, IStackVault {

    private static final String VAULT_PORT_HATCH_NAME = "gtnl.hatch.vault_port.name";

    public static long MAX_DISTINCT_ITEMS = Long.MAX_VALUE - 1;
    public static long MAX_DISTINCT_FLUIDS = Long.MAX_VALUE - 1;

    public long capacityPerItem = Long.MAX_VALUE;
    public long capacityPerFluid = Long.MAX_VALUE;

    public boolean wirelessMode = false;
    public boolean locked = true;
    @Setter
    @Getter
    public boolean doVoidExcess = false;
    public VaultPortHatch portHatch = null;
    public UUID ownerUUID;

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String SDH_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/singularity_data_hub";
    private static final String[][] shape = StructureUtils.readStructureFromFile(SDH_STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 7;
    private static final int VERTICAL_OFF_SET = 15;
    private static final int DEPTH_OFF_SET = 0;

    public static NumberFormat nf = NumberFormat.getNumberInstance();

    private static final String STORE_STACKS_KEY = "STORE_STACKS";
    private static final char GUI_PAYLOAD_SEPARATOR = '\t';

    private final Map<IAEStackType<?>, IItemList<?>> stores = new Reference2ObjectOpenHashMap<>();
    // AE's lists retain zero-sized entries until an iterator visits them.
    private final Reference2IntOpenHashMap<IAEStackType<?>> storedTypes = new Reference2IntOpenHashMap<>();
    private String typeCountPayloadForGui = "";

    public SingularityDataHub(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public SingularityDataHub(String aName) {
        super(aName);
    }

    @SuppressWarnings("unchecked")
    private <T extends IAEStack<T>> IItemList<T> getOrCreateStore(IAEStackType<T> type) {
        return (IItemList<T>) stores.computeIfAbsent(type, IAEStackType::createList);
    }

    @Override
    public IStructureDefinition<SingularityDataHub> getStructureDefinition() {
        return StructureDefinition.<SingularityDataHub>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', GTNLCasings.HyperCore.asElement())
            .addElement(
                'B',
                StructureUtility.ofChain(
                    buildHatchAdder(SingularityDataHub.class)
                        .atLeast(
                            HatchElement.InputBus,
                            HatchElement.InputHatch,
                            HatchElement.Energy.or(HatchElement.ExoticEnergy))
                        .casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    buildHatchAdder(SingularityDataHub.class).hatchClass(VaultPortHatch.class)
                        .description(() -> VAULT_PORT_HATCH_NAME)
                        .shouldReject(t -> t.portHatch != null)
                        .adder(SingularityDataHub::addPortBusToMachineList)
                        .casingIndex(getCasingTextureID())
                        .hint(1)
                        .build(),
                    StructureUtility.onElementPass(x -> x.mCountCasing++, Casings.MolecularCasing.asElement())))
            .addElement('C', Casings.HighPowerCasing.asElement())
            .addElement('D', Casings.AdvancedCryogenicCasing.asElement())
            .addElement('E', Casings.ActiveNeutroniumCasing.asElement())
            .addElement('F', Casings.HollowCasing.asElement())
            .addElement('G', Casings.MolecularCasing.asElement())
            .addElement('H', Casings.ContainmentFieldGenerator.asElement())
            .addElement('I', Casings.QuantumGlass.asElement())
            .build();
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SingularityDataHub(super.mName);
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new SingularityDataHubGui(this);
    }

    @Override
    public boolean supportsStackType(IAEStackType<?> type) {
        return type != null && AEStackTypeRegistry.getType(type.getId()) == type;
    }

    @Override
    public Iterable<IAEStackType<?>> getSupportedStackTypes() {
        return AEStackTypeRegistry.getAllTypes();
    }

    @Override
    public <T extends IAEStack<T>> IItemList<T> getStoredStacks(IAEStackType<T> type) {
        return getOrCreateStore(type);
    }

    @Override
    public <T extends IAEStack<T>> T getStoredStack(T stack) {
        if (stack == null || !supportsStackType(stack.getStackType())) return null;
        T stored = getOrCreateStore(stack.getStackType()).findPrecise(stack);
        return stored == null || stored.getStackSize() <= 0 ? null : stored;
    }

    @Override
    public long stackTypesCount(IAEStackType<?> type) {
        return storedTypes.getInt(type);
    }

    @Override
    public long maxStackTypes(IAEStackType<?> type) {
        if (type == ITEM_STACK_TYPE) return MAX_DISTINCT_ITEMS;
        if (type == FLUID_STACK_TYPE) return MAX_DISTINCT_FLUIDS;
        return Long.MAX_VALUE - 1;
    }

    @Override
    public long capacityPerStack(IAEStackType<?> type) {
        if (type == ITEM_STACK_TYPE) return capacityPerItem;
        if (type == FLUID_STACK_TYPE) return capacityPerFluid;
        return Long.MAX_VALUE;
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        if (checkStructure(true, getBaseMetaTileEntity())) {
            mStartUpCheck = -1;
            mUpdate = 200;
        }
        ownerUUID = aBaseMetaTileEntity.getOwnerUuid();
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
            locked = !aBaseMetaTileEntity.isActive();
        }
    }

    @Override
    public void onModeChangeByScrewdriver(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        setDoVoidExcess(!doVoidExcess);
        GTUtility.sendChatTrans(aPlayer, "gtnl.chat.singularity_data_hub.auto_voiding", doVoidExcess);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        setupParameters();
        checkHatch(errors);
        checkCasingMin(errors, mCountCasing, 100);
        checkHatchMin(errors, VAULT_PORT_HATCH_NAME, portHatch == null ? 0 : 1, 1);
    }

    @Override
    public void setupParameters() {
        super.setupParameters();
        wirelessMode = mEnergyHatches.isEmpty() && mExoticEnergyHatches.isEmpty();
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        wirelessMode = false;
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
    public int getCasingTextureID() {
        return Casings.MolecularCasing.getTextureId();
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
    public @NotNull CheckRecipeResult checkProcessing() {
        if (wirelessMode && !addEUToGlobalEnergyMap(ownerUUID, -TierEU.RECIPE_MAX)) {
            return CheckRecipeResultRegistry.insufficientPower(TierEU.RECIPE_MAX);
        }
        mEfficiency = 10000;
        mEfficiencyIncrease = 10000;
        lEUt = wirelessMode ? 0 : -GTValues.VP[9] / 20L;
        mMaxProgresstime = 20;

        if (!locked) {
            // GT supplies mutable slot references for both local and ME inputs during a recipe check.
            boolean changed = false;
            for (ItemStack item : getStoredInputs()) {
                int accepted = (int) injectStack(AEItemStack.create(item), true);
                item.stackSize -= accepted;
                changed |= accepted > 0;
            }
            for (FluidStack fluid : getStoredFluids()) {
                int accepted = (int) injectStack(AEFluidStack.create(fluid), true);
                fluid.amount -= accepted;
                changed |= accepted > 0;
            }
            if (changed) updateSlots();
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
            for (int i = tileEntity.getSizeInventory() - 1; i >= 0; i--) {
                ItemStack itemStack = tileEntity.getStackInSlot(i);
                if (itemStack != null && itemStack.stackSize > 0) {
                    if (isMEBus) {
                        // Prevent the same item from different ME buses from being recognized
                        inputsFromME.put(ItemId.createNoCopy(itemStack), itemStack);
                    } else {
                        rList.add(itemStack);
                    }
                }
            }
        }

        if (!inputsFromME.isEmpty()) {
            rList.addAll(inputsFromME.values());
        }
        return rList;
    }

    @Override
    public TooltipStats getTooltipStats() {
        return null;
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        if (side == facing) {
            if (aActive) return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_SINGULARITY_DATA_HUB_ACTIVE)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_SINGULARITY_DATA_HUB_ACTIVE_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_SINGULARITY_DATA_HUB)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(BlockIcons.OVERLAY_FRONT_SINGULARITY_DATA_HUB_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public boolean supportsPowerPanel() {
        return false;
    }

    @Override
    public String[] getInfoData() {
        List<String> ll = new ObjectArrayList<>();
        for (IAEStackType<?> type : AEStackTypeRegistry.getAllTypes()) {
            if (stackTypesCount(type) > 0) addStoredTypeInfo(ll, type);
        }

        ll.add(
            EnumChatFormatting.YELLOW
                + IGregTechDeviceInformation.encode("gtnl.waila.singularity_data_hub.operational_data")
                + EnumChatFormatting.RESET);

        for (IAEStackType<?> type : AEStackTypeRegistry.getAllTypes()) {
            addOperationalTypeInfo(ll, type);
        }

        ll.add(
            IGregTechDeviceInformation.encode("gtnl.waila.singularity_data_hub.running_cost", getActualEnergyUsage()));
        ll.add(IGregTechDeviceInformation.encode("gtnl.waila.singularity_data_hub.auto_voiding", doVoidExcess));
        if (wirelessMode)
            ll.add(EnumChatFormatting.LIGHT_PURPLE + IGregTechDeviceInformation.encode("gtnl.waila.wireless.mode"));
        ll.add(EnumChatFormatting.STRIKETHROUGH + "---------------------------------------------");

        return ll.toArray(new String[0]);
    }

    private <T extends IAEStack<T>> void addStoredTypeInfo(List<String> info, IAEStackType<T> type) {
        info.add(
            EnumChatFormatting.YELLOW
                + IGregTechDeviceInformation.encode("gtnl.waila.singularity_data_hub.stored_stacks", getTypeName(type))
                + EnumChatFormatting.RESET);

        int index = 0;
        long capacity = capacityPerStack(type);
        for (T stack : getOrCreateStore(type)) {
            if (stack == null) continue;
            String amount = formatStackAmount(type, stack.getStackSize());
            String percentage = capacity > 0 && capacity < Long.MAX_VALUE
                ? " (" + (long) (stack.getStackSize() * 100.0 / capacity) + "%)"
                : "";
            info.add(MessageFormat.format("{0} - {1}: {2}{3}", index++, stack.getDisplayName(), amount, percentage));
            if (index >= 32) break;
        }
    }

    private void addOperationalTypeInfo(List<String> info, IAEStackType<?> type) {
        String typeName = getTypeName(type);
        info.add(
            IGregTechDeviceInformation.encode(
                "gtnl.waila.singularity_data_hub.type_used",
                typeName,
                formatStackAmount(type, getStoredAmount(type))));
        info.add(
            IGregTechDeviceInformation.encode(
                "gtnl.waila.singularity_data_hub.type_capacity",
                typeName,
                formatStackAmount(type, maxTotalCapacity(type))));
        info.add(
            IGregTechDeviceInformation.encode(
                "gtnl.waila.singularity_data_hub.per_type_capacity",
                typeName,
                formatStackAmount(type, capacityPerStack(type))));
        info.add(
            IGregTechDeviceInformation
                .encode("gtnl.waila.singularity_data_hub.type_used_types", typeName, nf.format(stackTypesCount(type))));
        info.add(
            IGregTechDeviceInformation
                .encode("gtnl.waila.singularity_data_hub.type_total_types", typeName, nf.format(maxStackTypes(type))));
    }

    @Override
    public long getActualEnergyUsage() {
        return wirelessMode ? TierEU.RECIPE_MAX / 20 : super.getActualEnergyUsage();
    }

    @Override
    public void setItemNBT(NBTTagCompound aNBT) {
        if (doVoidExcess) {
            aNBT.setBoolean("doVoidExcess", true);
        }
        if (!locked) {
            aNBT.setBoolean("locked", false);
        }

        if (storedTypes.isEmpty()) return;
        String uuid = GameUtils.ensureUUID(aNBT);
        NBTTagCompound storeRoot = new NBTTagCompound();
        writeStoredStacks(storeRoot);

        File worldDir = DimensionManager.getCurrentSaveRootDirectory();
        File dataDir = new File(worldDir, "data");
        if (!dataDir.exists()) dataDir.mkdirs();

        File storeFile = new File(dataDir, "ItemVault_" + uuid + ".dat");
        try {
            CompressedStreamTools.safeWrite(storeRoot, storeFile);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        if (wirelessMode) {
            aNBT.setBoolean("wirelessMode", true);
        }
        if (doVoidExcess) {
            aNBT.setBoolean("doVoidExcess", true);
        }
        if (!locked) {
            aNBT.setBoolean("locked", false);
        }
        GameUtils.ensureUUID(aNBT);
        writeStoredStacks(aNBT);
        super.saveNBTData(aNBT);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        stores.clear();
        storedTypes.clear();
        if (aNBT.hasKey("doVoidExcess")) {
            this.setDoVoidExcess(aNBT.getBoolean("doVoidExcess"));
        }
        if (aNBT.hasKey("locked")) {
            this.locked = aNBT.getBoolean("locked");
        }
        if (aNBT.hasKey("wirelessMode")) {
            wirelessMode = aNBT.getBoolean("wirelessMode");
        }
        if (aNBT.hasKey("storeUUID")) {
            String uuid = aNBT.getString("storeUUID");
            try {
                File worldDir = DimensionManager.getCurrentSaveRootDirectory();
                File dataDir = new File(worldDir, "data");
                File vaultFile = new File(dataDir, "ItemVault_" + uuid + ".dat");

                if (vaultFile.exists()) {
                    NBTTagCompound fileNBT = CompressedStreamTools.read(vaultFile);
                    readStoredStacks(fileNBT);

                    if (!vaultFile.delete()) {
                        System.err.println("Warning: Failed to delete vault file " + vaultFile);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        readStoredStacks(aNBT);
        stores.forEach((type, store) -> storedTypes.put(type, store.size()));
        super.loadNBTData(aNBT);
    }

    private void writeStoredStacks(NBTTagCompound tag) {
        NBTTagList genericStores = new NBTTagList();
        for (IAEStackType<?> type : AEStackTypeRegistry.getAllTypes()) {
            writeStore(genericStores, type);
        }
        if (genericStores.tagCount() > 0) {
            tag.setTag(STORE_STACKS_KEY, genericStores);
        }
    }

    private <T extends IAEStack<T>> void writeStore(NBTTagList genericStores, IAEStackType<T> type) {
        if (stackTypesCount(type) == 0) return;

        NBTTagCompound storeTag = new NBTTagCompound();
        NBTTagList stackTags = new NBTTagList();
        for (T stack : getOrCreateStore(type)) {
            if (stack == null) continue;
            NBTTagCompound stackTag = new NBTTagCompound();
            stack.writeToNBTGeneric(stackTag);
            stackTags.appendTag(stackTag);
        }
        storeTag.setString("Type", type.getId());
        storeTag.setTag("Stacks", stackTags);
        genericStores.appendTag(storeTag);
    }

    private void readStoredStacks(NBTTagCompound tag) {
        if (tag.hasKey(STORE_STACKS_KEY)) {
            readGenericStoredStacks(tag.getTagList(STORE_STACKS_KEY, 10));
            return;
        }
        readLegacyStoredStacks(tag);
    }

    private void readGenericStoredStacks(NBTTagList genericStores) {
        for (int i = 0; i < genericStores.tagCount(); i++) {
            NBTTagCompound storeTag = genericStores.getCompoundTagAt(i);
            NBTTagList stacks = storeTag.getTagList("Stacks", 10);
            for (int j = 0; j < stacks.tagCount(); j++) {
                IAEStack<?> stack = IAEStack.fromNBTGeneric(stacks.getCompoundTagAt(j));
                if (stack != null && stack.getStackSize() > 0) {
                    addStoredStack(stack);
                }
            }
        }
    }

    private void readLegacyStoredStacks(NBTTagCompound tag) {
        NBTTagList itemNbt = tag.getTagList("STORE_ITEM", 10);
        for (int i = 0; i < itemNbt.tagCount(); i++) {
            IAEItemStack stack = AEItemStack.loadItemStackFromNBT(itemNbt.getCompoundTagAt(i));
            if (stack != null && stack.getStackSize() > 0) {
                getOrCreateStore(ITEM_STACK_TYPE).add(stack);
            }
        }

        NBTTagList fluidNbt = tag.getTagList("STORE_FLUID", 10);
        for (int i = 0; i < fluidNbt.tagCount(); i++) {
            IAEFluidStack stack = AEFluidStack.loadFluidStackFromNBT(fluidNbt.getCompoundTagAt(i));
            if (stack != null && stack.getStackSize() > 0) {
                getOrCreateStore(FLUID_STACK_TYPE).add(stack);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void addStoredStack(IAEStack<?> stack) {
        IAEStackType<IAEStack> type = (IAEStackType<IAEStack>) stack.getStackType();
        IItemList<IAEStack> store = getOrCreateStore(type);
        store.add(stack);
    }

    @Override
    public <T extends IAEStack<T>> long injectStack(T stack, boolean doInput) {
        if (locked || stack == null || stack.getStackSize() <= 0 || !supportsStackType(stack.getStackType())) return 0;
        IAEStackType<T> type = stack.getStackType();
        IItemList<T> store = getOrCreateStore(type);
        T stored = store.findPrecise(stack);
        long storedSize = stored == null ? 0 : stored.getStackSize();
        long capacity = capacityPerStack(type);
        long inputSize = stack.getStackSize();
        if (storedSize >= capacity) return doVoidExcess ? inputSize : 0;
        if (storedSize == 0 && stackTypesCount(type) >= maxStackTypes(type)) return 0;

        long inserted = Math.min(inputSize, capacity - storedSize);
        if (doInput && inserted > 0) {
            if (stored == null) {
                store.addStorage(
                    inserted == inputSize ? stack
                        : stack.copy()
                            .setStackSize(inserted));
            } else {
                stored.setStackSize(storedSize + inserted);
            }
            if (storedSize == 0) storedTypes.addTo(type, 1);
            onStorageChange(stack, inserted);
        }
        return doVoidExcess ? inputSize : inserted;
    }

    @Override
    public <T extends IAEStack<T>> long extractStack(T stack, boolean doOutput) {
        if (locked || stack == null || stack.getStackSize() <= 0) return 0;
        T stored = getStoredStack(stack);
        if (stored == null) return 0;

        long extracted = Math.min(stored.getStackSize(), stack.getStackSize());
        if (doOutput && extracted > 0) {
            stored.setStackSize(stored.getStackSize() - extracted);
            IAEStackType<T> type = stack.getStackType();
            if (stored.getStackSize() == 0 && storedTypes.addTo(type, -1) == 1) {
                storedTypes.removeInt(type);
                stores.remove(type);
            }
            onStorageChange(stack, -extracted);
        }
        return extracted;
    }

    private void onStorageChange(IAEStack<?> stack, long delta) {
        markDirty();
        if (portHatch != null && portHatch.controller == this) portHatch.postUpdate(stack, delta);
    }

    private BigInteger getStoredAmount(IAEStackType<?> type) {
        if (stackTypesCount(type) == 0) return BigInteger.ZERO;
        BigInteger amount = BigInteger.ZERO;
        long subtotal = 0;
        for (IAEStack<?> stack : stores.get(type)) {
            if (stack.getStackSize() > Long.MAX_VALUE - subtotal) {
                amount = amount.add(BigInteger.valueOf(subtotal));
                subtotal = 0;
            }
            subtotal += stack.getStackSize();
        }
        return amount.add(BigInteger.valueOf(subtotal));
    }

    private BigInteger maxTotalCapacity(IAEStackType<?> type) {
        long stackCapacity = capacityPerStack(type);
        long maxTypes = maxStackTypes(type);
        return BigInteger.valueOf(maxTypes)
            .multiply(BigInteger.valueOf(stackCapacity));
    }

    private String formatStackAmount(IAEStackType<?> type, BigInteger amount) {
        String suffix = type.getDisplayUnit();
        String formatted = nf.format(amount);
        return suffix == null || suffix.isEmpty() ? formatted : formatted + " " + suffix;
    }

    private String formatStackAmount(IAEStackType<?> type, long amount) {
        return formatStackAmount(type, BigInteger.valueOf(amount));
    }

    private String getTypeName(IAEStackType<?> type) {
        String displayName = type.getDisplayName();
        if (displayName != null && !displayName.isEmpty() && !displayName.equals(type.getId())) {
            return displayName;
        }
        String id = type.getId();
        if (StatCollector.canTranslate(id)) {
            return StatCollector.translateToLocal(id);
        }
        if (StatCollector.canTranslate(id + ".name")) {
            return StatCollector.translateToLocal(id + ".name");
        }
        return id;
    }

    public String getTypeCountPayloadForGui() {
        StringBuilder payload = new StringBuilder();
        for (IAEStackType<?> type : AEStackTypeRegistry.getAllTypes()) {
            appendTypeCountPayload(payload, type);
        }
        return payload.toString();
    }

    private void appendTypeCountPayload(StringBuilder payload, IAEStackType<?> type) {
        if (type == null) return;
        if (!payload.isEmpty()) {
            payload.append('\n');
        }
        payload.append(type.getId())
            .append(GUI_PAYLOAD_SEPARATOR)
            .append(stackTypesCount(type))
            .append(GUI_PAYLOAD_SEPARATOR)
            .append(maxStackTypes(type));
    }

    public void setTypeCountPayloadFromGui(String typeCountPayloadForGui) {
        this.typeCountPayloadForGui = typeCountPayloadForGui == null ? "" : typeCountPayloadForGui;
    }

    public String getSyncedTypeCountPayloadForGui() {
        return typeCountPayloadForGui;
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currentTip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {}

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {}

    @Override
    public void checkMaintenance() {}

    @Override
    public boolean getDefaultHasMaintenanceChecks() {
        return false;
    }

    @Override
    public boolean shouldCheckMaintenance() {
        return false;
    }

    public boolean addPortBusToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity != null) {
            IMetaTileEntity aMetaTileEntity = aTileEntity.getMetaTileEntity();
            if (aMetaTileEntity instanceof VaultPortHatch vaultPortHatch) {
                if (portHatch != null) return false;
                portHatch = vaultPortHatch;
                portHatch.updateTexture(aBaseCasingIndex);
                return true;
            }
        }
        return false;
    }
}
