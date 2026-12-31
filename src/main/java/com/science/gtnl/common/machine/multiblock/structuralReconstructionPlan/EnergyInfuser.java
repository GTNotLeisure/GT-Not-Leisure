package com.science.gtnl.common.machine.multiblock.structuralReconstructionPlan;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.onElementPass;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.HatchElement.Maintenance;
import static gregtech.api.enums.HatchElement.OutputBus;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTStructureUtility.ofFrame;
import static kekztech.common.Blocks.lscLapotronicEnergyUnit;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.brandon3055.draconicevolution.common.blocks.itemblocks.DraconiumItemBlock;
import com.gtnewhorizon.gtnhlib.util.ItemUtil;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnllib.utils.MathUtils;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.gui.modularui.multiblock.EnergyInfuserGui;
import com.science.gtnl.common.machine.multiMachineBase.TTMultiMachineBase;
import com.science.gtnl.compat.cofh.RfItems;
import com.science.gtnl.utils.StructureUtils;

import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.Materials;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.misc.WirelessNetworkManager;
import ic2.api.item.ElectricItem;
import ic2.api.item.IElectricItem;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class EnergyInfuser extends TTMultiMachineBase implements IConstructable, ISurvivalConstructable {

    public static final int maxRepairedDamagePerOperation = 10000;
    public static final long usedEuPerDurability = 1000;
    public static final int usedUumPerDurability = 1;
    public static final long EU_TO_RF_RATIO = 100L;
    public static final FluidStack UUM_TEMPLATE = Materials.UUMatter.getFluid(1);
    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String EI_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":" + "multiblock/energy_infuser";
    private static final String[][] shape = StructureUtils.readStructureFromFile(EI_STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 2;
    private static final int VERTICAL_OFF_SET = 7;
    private static final int DEPTH_OFF_SET = 0;

    public List<ItemStack> mStoredItems = new ObjectArrayList<>();

    public boolean outputAllItems = false;
    public int mCountCasing;
    public UUID ownerUUID;
    public boolean wirelessMode;

    public EnergyInfuser(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
        eDismantleBoom = true;
    }

    public EnergyInfuser(String aName) {
        super(aName);
        eDismantleBoom = true;
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.energy_infuser.name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new EnergyInfuser(this.mName);
    }

    @Override
    public void onFirstTick_EM(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick_EM(aBaseMetaTileEntity);
        this.ownerUUID = aBaseMetaTileEntity.getOwnerUuid();
    }

    @Override
    public IStructureDefinition<EnergyInfuser> getStructure_EM() {
        return StructureDefinition.<EnergyInfuser>builder()
            .addShape(STRUCTURE_PIECE_MAIN, transpose(shape))
            .addElement('A', GTNLCasings.FusionGlass.asElement())
            .addElement('B', Casings.HighPowerCasing.asElement())
            .addElement(
                'C',
                buildHatchAdder(EnergyInfuser.class)
                    .atLeast(InputHatch, InputBus, OutputBus, Maintenance, Energy.or(ExoticEnergy))
                    .casingIndex(Casings.MolecularCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(onElementPass(x -> ++x.mCountCasing, Casings.MolecularCasing.asElement())))
            .addElement('D', Casings.MolecularCoil.asElement())
            .addElement('E', ofFrame(Materials.Osmiridium))
            .addElement('F', ofBlock(lscLapotronicEnergyUnit, 6))
            .build();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(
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
    public void checkMachine(IGregTechTileEntity iGregTechTileEntity, ItemStack itemStack,
        List<StructureError> structureErrors) {
        wirelessMode = false;
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, structureErrors))
            return;
        wirelessMode = mEnergyHatches.isEmpty() && mExoticEnergyHatches.isEmpty() && eEnergyMulti.isEmpty();
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing_EM() {
        mEfficiencyIncrease = 10000;
        mMaxProgresstime = 1;
        for (ItemStack stack : getAllStoredInputs()) {
            if (ItemUtil.isStackEmpty(stack) || ready(stack)) continue;
            mStoredItems.add(stack.copy());
            stack.stackSize = 0;
        }
        return mStoredItems.isEmpty() ? SimpleCheckRecipeResult.ofFailure("gtnl.no_chargeable_item")
            : SimpleCheckRecipeResult.ofSuccess("gtnl.charging");
    }

    @Override
    public void outputAfterRecipe_EM() {
        if (mStoredItems.isEmpty()) {
            afterRecipeCheckFailed();
            return;
        }

        long count = 0;
        for (var stack : mStoredItems) {
            if (!ItemUtil.isStackEmpty(stack)) count += stack.stackSize;
        }
        if (count > 0) {
            var cycle = new ChargingCycle(count);
            try {
                for (var stack : mStoredItems) {
                    if (!ItemUtil.isStackEmpty(stack)) cycle.process(stack);
                }
            } finally {
                if (cycle.readingFluids) endRecipeProcessing();
            }
            if (cycle.output != null) cycle.output.commit();
            mStoredItems = cycle.pending;
        } else {
            mStoredItems.clear();
        }
        outputAllItems = false;
    }

    private class ChargingCycle {

        // Modded charging callbacks can assign unique NBT. Run them on individual copies, never clone a charged result.
        private static final int MAX_OPERATIONS = 4096;
        private final List<ItemStack> pending = new ObjectArrayList<>(mStoredItems.size());
        private final IGregTechTileEntity source = wirelessMode ? null : fullestHatch();
        private long available = storedEnergy(source);
        private final long share;
        private int operations;
        private boolean readingFluids;
        private ItemEjectionHelper output;

        private ChargingCycle(long count) {
            share = Math.max(1, available / count);
        }

        private void process(ItemStack stack) {
            if (ready(stack)) {
                eject(stack);
                return;
            }
            while (stack.stackSize > 0 && available > 0 && operations < MAX_OPERATIONS) {
                ItemStack unit = GTUtility.copyAmountUnsafe(1, stack);
                long budget = Math
                    .min(available, isItemStackFullyRepaired(unit) ? share : Math.max(share, usedEuPerDurability));
                long repaired = repair(unit, budget);
                // Keep a paid repair even if the subsequent charge cannot be paid.
                ItemStack candidate = repaired == 0 ? unit : unit.copy();
                long charged = charge(candidate, budget - repaired);
                if (charged > 0 && pay(source, charged)) unit = candidate;
                else charged = 0;
                if (repaired == 0 && charged == 0) break;
                available -= repaired + charged;
                operations++;
                stack.stackSize--;
                if (outputAllItems || ready(unit)) eject(unit);
                else retain(unit);
            }
            if (stack.stackSize == 0) return;
            if (outputAllItems) eject(stack);
            else retain(stack);
        }

        private long repair(ItemStack stack, long budget) {
            Item item = stack.getItem();
            if (!item.isRepairable() || budget < usedEuPerDurability) return 0;
            int damage = item.getDamage(stack);
            int repair = (int) Math.min(Math.min(damage, maxRepairedDamagePerOperation), budget / usedEuPerDurability);
            if (repair <= 0) return 0;
            if (!readingFluids) {
                startRecipeProcessing();
                readingFluids = true;
            }
            var request = new FluidStack(UUM_TEMPLATE, repair * usedUumPerDurability);
            if (!depleteInput(request, true) || !pay(source, repair * usedEuPerDurability)) return 0;
            int restored = depleteInputQuantity(request, false) / usedUumPerDurability;
            if (restored < repair) {
                long refund = (repair - restored) * usedEuPerDurability;
                if (wirelessMode) WirelessNetworkManager.addEUToGlobalEnergyMap(ownerUUID, refund);
                else source.increaseStoredEnergyUnits(refund, true);
            }
            item.setDamage(stack, damage - restored);
            return restored * usedEuPerDurability;
        }

        private void eject(ItemStack stack) {
            if (output == null) output = new ItemEjectionHelper(EnergyInfuser.this);
            output.ejectStack(stack);
            if (stack.stackSize > 0) retain(stack);
        }

        private void retain(ItemStack stack) {
            if (!pending.isEmpty()) {
                ItemStack last = pending.getLast();
                if (last.stackSize <= Integer.MAX_VALUE - stack.stackSize && last.isItemEqual(stack)
                    && ItemStack.areItemStackTagsEqual(last, stack)) {
                    last.stackSize += stack.stackSize;
                    return;
                }
            }
            pending.add(stack);
        }
    }

    private long charge(ItemStack stack, long budget) {
        if (budget == 0) return 0;
        Item item = stack.getItem();
        if (item instanceof IElectricItem electric) {
            double missing = electric.getMaxCharge(stack) - ElectricItem.manager.getCharge(stack);
            if (missing <= 0) return 0;
            double accepted = ElectricItem.manager
                .charge(stack, Math.min(missing, budget), electric.getTier(stack), true, false);
            return Math.clamp((long) Math.ceil(accepted), 0L, budget);
        }
        if (RfItems.isRfItem(item)) {
            long missing = (long) RfItems.capacity(stack) - RfItems.stored(stack);
            int requested = (int) Math.min(missing, toRfBudget(budget));
            if (requested <= 0) return 0;
            int accepted = Math.clamp(RfItems.receive(stack, requested), 0, requested);
            return toEuCost(accepted);
        }
        return 0;
    }

    public int getAvailableUumAmount() {
        return depleteInputQuantity(new FluidStack(UUM_TEMPLATE, Integer.MAX_VALUE), true);
    }

    private boolean ready(ItemStack stack) {
        return isItemStackFullyCharged(stack) && isItemStackFullyRepaired(stack);
    }

    private boolean isItemStackFullyCharged(ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof IElectricItem electric) {
            return ElectricItem.manager.getCharge(stack) >= electric.getMaxCharge(stack);
        }
        if (!RfItems.isRfItem(item)) return true;
        if (item instanceof DraconiumItemBlock && stack.getItemDamage() == 2) return true;
        return RfItems.stored(stack) >= RfItems.capacity(stack);
    }

    private boolean isItemStackFullyRepaired(ItemStack stack) {
        Item item = stack.getItem();
        return !item.isRepairable() || item.getDamage(stack) <= 0;
    }

    private IGregTechTileEntity fullestHatch() {
        IGregTechTileEntity source = null;
        long maximum = 0;
        for (List<? extends MTEHatch> hatches : List.of(mEnergyHatches, eEnergyMulti, mExoticEnergyHatches)) {
            for (var hatch : GTUtility.validMTEList(hatches)) {
                var tile = hatch.getBaseMetaTileEntity();
                long stored = tile.getStoredEU();
                if (stored > maximum) {
                    maximum = stored;
                    source = tile;
                }
            }
        }
        return source;
    }

    private long storedEnergy(IGregTechTileEntity source) {
        if (wirelessMode) return MathUtils.toLongSafe(WirelessNetworkManager.getUserEU(ownerUUID));
        return source == null ? 0 : source.getStoredEU();
    }

    public long getMaxStoredEU() {
        return storedEnergy(wirelessMode ? null : fullestHatch());
    }

    private long toRfBudget(long availableEU) {
        if (availableEU <= 0 || GregTechAPI.mEUtoRF <= 0) {
            return 0;
        }

        long maxSafeEU = (Integer.MAX_VALUE * EU_TO_RF_RATIO) / GregTechAPI.mEUtoRF;
        if (availableEU > maxSafeEU) {
            return Integer.MAX_VALUE;
        }

        return availableEU * GregTechAPI.mEUtoRF / EU_TO_RF_RATIO;
    }

    private long toEuCost(long rf) {
        if (rf <= 0 || GregTechAPI.mEUtoRF <= 0) {
            return 0;
        }

        long scaledRF = rf * EU_TO_RF_RATIO;
        return (scaledRF + GregTechAPI.mEUtoRF - 1L) / GregTechAPI.mEUtoRF;
    }

    private boolean pay(IGregTechTileEntity source, long cost) {
        return wirelessMode ? WirelessNetworkManager.addEUToGlobalEnergyMap(ownerUUID, -cost)
            : source != null && source.decreaseStoredEnergyUnits(cost, false);
    }

    public void decreaseEUValue(long energyToRemove) {
        if (energyToRemove > 0) pay(wirelessMode ? null : fullestHatch(), energyToRemove);
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        outputAllItems = true;
        GTUtility.sendChatTrans(aPlayer, "gtnl.machine.energy_infuser.info.output_all_items");
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    protected boolean useMui2() {
        return true;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new EnergyInfuserGui(this);
    }

    public List<ItemStack> getStoredItemsForGui() {
        return mStoredItems != null ? mStoredItems : Collections.emptyList();
    }

    public void setStoredItemsFromGui(List<ItemStack> storedItems) {
        mStoredItems = storedItems != null ? new ObjectArrayList<>(storedItems) : new ObjectArrayList<>();
    }

    public int getProgressTimeForGui() {
        return mProgresstime;
    }

    public void setProgressTimeFromGui(int progressTime) {
        mProgresstime = progressTime;
    }

    public int getMaxProgressTimeForGui() {
        return mMaxProgresstime;
    }

    public void setMaxProgressTimeFromGui(int maxProgressTime) {
        mMaxProgresstime = maxProgressTime;
    }

    public String generateCurrentProgressForGui() {
        return generateCurrentProgress();
    }

    public String appendRateForGui(boolean isFluid, Long amount, boolean parentheses) {
        return appendRate(isFluid, amount, parentheses);
    }

    @Override
    public void setItemNBT(NBTTagCompound aNBT) {
        super.setItemNBT(aNBT);

        aNBT.setTag("mStoredItems", GTUtility.saveItemList(mStoredItems));
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setTag("mStoredItems", GTUtility.saveItemList(mStoredItems));
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);

        NBTTagList storedItemsList = aNBT.getTagList("mStoredItems", 10);
        mStoredItems.clear();
        for (int i = 0; i < storedItemsList.tagCount(); i++) {
            NBTTagCompound itemTag = storedItemsList.getCompoundTagAt(i);
            ItemStack stack = ItemStack.loadItemStackFromNBT(itemTag);
            if (stack == null) continue;
            // Preserve exact charged tools without ore unification. Legacy saves used a byte count.
            stack.stackSize = itemTag.getInteger("Count");
            if (stack.stackSize > 0) mStoredItems.add(stack);
        }
    }

    @Override
    public SoundResource getActivitySoundLoop() {
        return SoundResource.TECTECH_MACHINES_FX_WHOOUM;
    }

    @Override
    public boolean isSafeVoidButtonEnabled() {
        return false;
    }

    @Override
    public long maxEUStore() {
        return 0;
    }

    @Override
    public void chargeController_EM(IGregTechTileEntity aBaseMetaTileEntity) {}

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
}
