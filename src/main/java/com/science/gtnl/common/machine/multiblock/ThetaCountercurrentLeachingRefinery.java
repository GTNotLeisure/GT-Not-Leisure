package com.science.gtnl.common.machine.multiblock;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.HatchElement.Maintenance;
import static gregtech.api.enums.HatchElement.Muffler;
import static gregtech.api.enums.HatchElement.OutputBus;
import static gregtech.api.enums.HatchElement.OutputHatch;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.science.gtnl.api.IMultiblockTooltipRules;
import com.science.gtnl.common.gui.modularui.multiblock.ThetaCountercurrentLeachingRefineryGui;
import com.science.gtnl.common.machine.refinery.RefineryJob;
import com.science.gtnl.common.machine.refinery.RefineryPlanner;
import com.science.gtnl.common.machine.refinery.RefineryProcess;
import com.science.gtnl.common.machine.refinery.RefineryStorage;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.StructureUtils;

import gregtech.api.casing.Casings;
import gregtech.api.enums.Textures.BlockIcons;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.ICasingTextureProvider;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.ExoticEnergyInputHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSolidifier;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class ThetaCountercurrentLeachingRefinery
    extends MTEExtendedPowerMultiBlockBase<ThetaCountercurrentLeachingRefinery>
    implements ISurvivalConstructable, ICasingTextureProvider, IMultiblockTooltipRules {

    private static final String PIECE = "main";
    private static final String KEY = "theta_countercurrent_leaching_refinery";
    private static final int X = 23, Y = 44, Z = 3;
    private static final Supplier<IStructureDefinition<ThetaCountercurrentLeachingRefinery>> STRUCTURE = Suppliers
        .memoize(ThetaCountercurrentLeachingRefinery::structure);
    private final MTEHatchInput[] inlets = new MTEHatchInput[RefineryProcess.INLETS];
    private final RefineryStorage storage = new RefineryStorage();
    private final RefineryJob[] workers = new RefineryJob[RefineryProcess.WORKERS];
    private List<MTEHatch> powerHatches = List.of();
    private boolean bufferCheck = true;
    private RefineryProcess process = new RefineryProcess(0);
    private int workerLimit = RefineryProcess.WORKERS;
    private int deliveryCursor;
    private long nextAdmission;
    private long nextReturn;
    private RefineryPlanner.Plan pending;
    private int pendingSlot;

    public ThetaCountercurrentLeachingRefinery(int id, String name, String regional) {
        super(id, name, regional);
    }

    public ThetaCountercurrentLeachingRefinery(String name) {
        super(name);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new ThetaCountercurrentLeachingRefinery(mName);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine." + KEY + ".name";
    }

    @Override
    public IStructureDefinition<ThetaCountercurrentLeachingRefinery> getStructureDefinition() {
        return STRUCTURE.get();
    }

    private static IStructureDefinition<ThetaCountercurrentLeachingRefinery> structure() {
        var builder = StructureDefinition.<ThetaCountercurrentLeachingRefinery>builder()
            .addShape(PIECE, transpose(StructureUtils.loadStructure(RESOURCE_ROOT_ID + ":multiblock/" + KEY)))
            .addElement('N', Casings.MiningBlackPlutoniumCasing.asElement())
            .addElement('D', Casings.WireFactoryCasing.asElement())
            .addElement('H', Casings.SolidSteelMachineCasing.asElement())
            .addElement('C', Casings.MacerationStackCasing.asElement())
            .addElement('L', Casings.SteelPipeCasing.asElement())
            .addElement('J', Casings.GrateMachineCasing.asElement())
            .addElement('B', Casings.ReinforcedPhotolithographicFrameworkCasing.asElement())
            .addElement('F', Casings.ExtremeEngineIntakeCasing.asElement())
            .addElement('A', Casings.YellowStripesBlockA.asElement())
            .addElement('Z', Casings.AssemblyLineCasing.asElement())
            .addElement('V', Casings.LaserContainmentCasing.asElement())
            .addElement('I', Casings.AdvancedIridiumPlatedMachineCasing.asElement())
            .addElement('Y', Casings.CentrifugeCasing.asElement())
            .addElement('P', Casings.BlackPlutoniumItemPipeCasing.asElement())
            .addElement('X', Casings.ElectrolyzerCasing.asElement())
            .addElement('W', Casings.HeatResistantTriniumPlatedCasing.asElement())
            .addElement(
                'i',
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).atLeast(InputBus)
                    .casingIndex(Casings.WireFactoryCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(Casings.WireFactoryCasing.asElement()))
            .addElement(
                'h',
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).atLeast(Maintenance)
                    .casingIndex(Casings.ReinforcedPhotolithographicFrameworkCasing.getTextureId())
                    .hint(2)
                    .buildAndChain(Casings.ReinforcedPhotolithographicFrameworkCasing.asElement()))
            .addElement(
                'e',
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).atLeast(Energy.or(ExoticEnergy))
                    .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                    .hint(3)
                    .buildAndChain(Casings.SolidSteelMachineCasing.asElement()))
            .addElement(
                'o',
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).atLeast(OutputBus)
                    .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                    .hint(4)
                    .buildAndChain(Casings.SolidSteelMachineCasing.asElement()))
            .addElement(
                'g',
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).atLeast(OutputHatch, OutputHatch)
                    .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                    .hint(5)
                    .buildAndChain(Casings.SolidSteelMachineCasing.asElement()))
            .addElement(
                'm',
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).atLeast(Muffler)
                    .casingIndex(Casings.WireFactoryCasing.getTextureId())
                    .hint(6)
                    .build());
        for (int i = 0; i < RefineryProcess.INLETS; i++) {
            int index = i;
            builder.addElement(
                (char) ('1' + i),
                buildHatchAdder(ThetaCountercurrentLeachingRefinery.class).anyOf(InputHatch)
                    .adder((machine, tile, texture) -> machine.addInlet(index, tile, texture))
                    .casingIndex(Casings.SolidSteelMachineCasing.getTextureId())
                    .hint(7 + i)
                    .build());
        }
        return builder.build();
    }

    private boolean addInlet(int index, IGregTechTileEntity tile, int texture) {
        if (!(tile.getMetaTileEntity() instanceof MTEHatchInput hatch) || hatch instanceof MTEHatchSolidifier
            || !addInputHatchToMachineList(tile, texture)) return false;
        inlets[index] = hatch;
        return true;
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        Arrays.fill(inlets, null);
        powerHatches = List.of();
    }

    @Override
    public void construct(ItemStack stack, boolean hintsOnly) {
        buildPiece(PIECE, stack, hintsOnly, X, Y, Z);
    }

    @Override
    public int survivalConstruct(ItemStack stack, int budget, ISurvivalBuildEnvironment env) {
        return mMachine ? -1 : survivalBuildPiece(PIECE, stack, X, Y, Z, budget, env, false, true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece(PIECE, X, Y, Z, errors)) return;
        powerHatches = getExoticAndNormalEnergyHatchList();
        storage.settingsChanged();
        checkHasAnyEnergy(errors);
        checkHatchMin(errors, InputBus, 1);
        checkHatchMin(errors, OutputBus, 1);
        checkHatchMin(errors, OutputHatch, 2);
        checkHatchExact(errors, Maintenance, 1);
        checkHatchExact(errors, Muffler, 1);
    }

    @Override
    public long getMaxInputVoltage() {
        long voltage = 0;
        for (var hatch : powerHatches) {
            if (hatch.isValid()) voltage = Math.max(
                voltage,
                hatch.getBaseMetaTileEntity()
                    .getInputVoltage());
        }
        return voltage;
    }

    private long availablePower() {
        long available = ExoticEnergyInputHelper.getTotalEuMulti(powerHatches);
        for (var job : workers) {
            if (job == null || job.complete()) continue;
            if (job.power() >= available) return 0;
            available -= job.power();
        }
        return available;
    }

    // GT's drainEnergy can consume part of a failed request. Check the complete tick first.
    private boolean drawPower(long power) {
        long remaining = power;
        for (int i = 0; i < powerHatches.size(); i++) {
            var hatch = powerHatches.get(i);
            if (!hatch.isValid()) continue;
            long stored = hatch.getBaseMetaTileEntity()
                .getStoredEU();
            if (stored >= remaining) return ExoticEnergyInputHelper.drainEnergy(power, powerHatches);
            if (stored > 0) remaining -= stored;
        }
        return false;
    }

    @Override
    public int getMaxParallelRecipes() {
        return Integer.MAX_VALUE;
    }

    public boolean canConfigure() {
        if (isAllowedToWork() || pending != null || storage.returning()) return false;
        for (var job : workers) if (job != null) return false;
        return true;
    }

    public int workerLimit() {
        return workerLimit;
    }

    public void setWorkerLimit(int value) {
        if (!canConfigure() || value < 1 || value > workers.length) return;
        workerLimit = value;
        markDirty();
    }

    @Override
    public void setPowerPanelMaxParallel(int value) {
        if (canConfigure() && value > 0) super.setPowerPanelMaxParallel(value);
    }

    @Override
    public void setAlwaysMaxParallel(boolean value) {
        if (!canConfigure()) return;
        if (!value && isAlwaysMaxParallel()) super.setPowerPanelMaxParallel(getMaxParallelRecipes());
        super.setAlwaysMaxParallel(value);
    }

    @Override
    public void setPowerfailEventCreationStatus(boolean value) {
        if (canConfigure()) super.setPowerfailEventCreationStatus(value);
    }

    public RefineryJob worker(int slot) {
        return workers[slot];
    }

    public RefineryStorage storage() {
        return storage;
    }

    public RefineryProcess process() {
        return process;
    }

    public void toggleProcess(int index) {
        if (index < 0 || index > RefineryProcess.ELECTROLYZER) return;
        process = new RefineryProcess(process.disabled() ^ (1 << index));
        storage.settingsChanged();
        nextAdmission = 0;
        markDirty();
    }

    public void exportBuffer() {
        if (storage.returning()) return;
        storage.export();
        nextReturn = 0;
        markDirty();
    }

    public long flow(int index) {
        if (!isAllowedToWork() || mMaxProgresstime == 0) return 0;
        double total = 0;
        for (var job : workers)
            if (job != null && !job.complete()) total += job.consumed(index) * 20.0 / job.duration();
        return Math.round(total * 100);
    }

    private int idleSlot() {
        for (int slot = 0; slot < workerLimit; slot++) if (workers[slot] == null) return slot;
        return -1;
    }

    private List<List<FluidStack>> supplies() {
        List<List<FluidStack>> result = new ArrayList<>(inlets.length);
        for (int i = 0; i < inlets.length; i++) {
            MTEHatchInput inlet = inlets[i];
            if (inlet == null || !inlet.isValid() || !process.enabled(i)) {
                result.add(List.of());
                continue;
            }
            var required = RefineryProcess.fluid(i);
            var stocks = new ArrayList<FluidStack>();
            if (inlet instanceof MTEHatchInputME me) {
                for (var stack : me.getStoredFluids()) {
                    if (stack != null && stack.amount > 0 && stack.isFluidEqual(required)) {
                        stocks.add(stack);
                        break;
                    }
                }
            } else if (inlet instanceof MTEHatchMultiInput multi) {
                for (var stack : multi.getStoredFluid()) {
                    if (stack != null && stack.amount > 0 && stack.isFluidEqual(required)) stocks.add(stack);
                }
            } else {
                var stack = inlet.getFillableStack();
                if (stack != null && stack.amount > 0 && stack.isFluidEqual(required)) stocks.add(stack);
            }
            result.add(stocks);
        }
        return result;
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        if (pending != null) return CheckRecipeResultRegistry.NO_RECIPE;
        pendingSlot = idleSlot();
        if (pendingSlot == -1) return CheckRecipeResultRegistry.NO_RECIPE;
        long available = availablePower();
        if (available <= 0) return CheckRecipeResultRegistry.insufficientPower(1);
        var planner = new RefineryPlanner(process, storage, getMaxInputVoltage(), available, this::supplies);
        int limit = getTrueParallel();
        planner.inputs(getStoredInputs());
        pending = planner.plan(limit);
        if (pending == null) {
            // Crafting inventories are separate offers. Fluids always come from the five fixed hatches.
            outer: for (var hatch : mDualInputHatches) {
                var shared = Arrays.asList(hatch.getSharedItems());
                for (var it = hatch.inventories(); it.hasNext();) {
                    var inventory = it.next();
                    if (inventory.isEmpty()) continue;
                    var items = Arrays.asList(inventory.getItemInputs());
                    if (shared.isEmpty()) planner.inputs(items);
                    else {
                        var offer = new ArrayList<>(shared);
                        offer.addAll(items);
                        planner.inputs(offer);
                    }
                    pending = planner.plan(limit);
                    if (pending != null) break outer;
                }
            }
        }
        if (pending == null) return CheckRecipeResultRegistry.NO_RECIPE;
        if (!pending.consume()) {
            pending = null;
            return CheckRecipeResultRegistry.NO_RECIPE;
        }
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public void endRecipeProcessing() {
        try {
            super.endRecipeProcessing();
            if (pending == null || !checkRecipeResult.wasSuccessful()) return;
            workers[pendingSlot] = pending.commit();
            updateSlots();
            markDirty();
        } finally {
            if (pending != null) pending.restoreInputs();
            pending = null;
        }
    }

    private void tryStart(long tick) {
        if (tick % 4 != 0) return;
        int slot = idleSlot();
        if (slot < 0) return;
        boolean notified = shouldCheckRecipeThisTick(tick);
        if (!notified && tick < nextAdmission) return;
        long power = availablePower();
        if (power <= 0) {
            nextAdmission = tick + 20;
            return;
        }

        // Cached lots own their inputs. Do not touch the external buses or open an ME transaction.
        if (bufferCheck && !storage.keys()
            .isEmpty()) {
            var planner = new RefineryPlanner(process, storage, getMaxInputVoltage(), power, this::supplies);
            var plan = planner.planBuffer(getTrueParallel());
            if (plan != null && plan.consume()) {
                workers[slot] = plan.commit();
                nextAdmission = tick + 4;
                markDirty();
                return;
            }
        }
        bufferCheck = false;
        if (checkRecipe()) nextAdmission = tick + 4;
        else if (doPeriodicChecks || !mDualInputHatches.isEmpty()
            || checkRecipeResult != CheckRecipeResultRegistry.NO_RECIPE) nextAdmission = tick + 20;
        else nextAdmission = tick + 100;
    }

    private void wakeAdmission() {
        bufferCheck = true;
        nextAdmission = 0;
    }

    @Override
    protected void runMachine(IGregTechTileEntity tile, long tick) {
        if (storage.changed() && storage.refresh(process, getMaxInputVoltage())) {
            wakeAdmission();
            markDirty();
        }
        if (storage.returning() && tick >= nextReturn) {
            boolean moved = storage.deliver(this);
            nextReturn = tick + (moved ? 1 : 20);
            if (moved) markDirty();
        }
        flush(tick);
        long power = 0;
        boolean running = false;
        if (tile.isAllowedToWork()) {
            for (var job : workers) {
                if (job == null || job.complete()) continue;
                power += job.power();
                running = true;
            }
            if (power > 0 && !drawPower(power)) {
                stopMachine(ShutDownReasonRegistry.POWER_LOSS);
                return;
            }
            if (running) {
                for (var job : workers) {
                    if (job != null && job.advance()) {
                        job.store(storage);
                        wakeAdmission();
                    }
                }
                markDirty();
            }
            if (tile.hasWorkJustBeenEnabled()) wakeAdmission();
            else if (tile.hasInventoryBeenModified()) nextAdmission = 0;
            tryStart(tick);
        }
        mEfficiency = 10000;
        lEUt = -power;
        mMaxProgresstime = running ? 20 : 0;
        mProgresstime = 0;
    }

    private void flush(long tick) {
        for (int i = 0; i < workers.length; i++) {
            int slot = (deliveryCursor + i) % workers.length;
            var job = workers[slot];
            if (job == null || !job.ready(tick)) continue;
            boolean stored = job.store(storage);
            if (stored) wakeAdmission();
            boolean delivered = job.deliver(this, tick);
            if (job.settled()) {
                workers[slot] = null;
                nextAdmission = 0;
                markDirty();
            } else if (stored || delivered) markDirty();
            deliveryCursor = (slot + 1) % workers.length;
            return;
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        var state = new NBTTagCompound();
        state.setInteger("Disabled", process.disabled());
        state.setInteger("Workers", workerLimit);
        state.setInteger("Cursor", deliveryCursor);
        storage.save(state);
        for (int i = 0; i < workers.length; i++) if (workers[i] != null) state.setTag("Job" + i, workers[i].save());
        tag.setTag("Refinery", state);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        if (!tag.hasKey("Refinery")) return;
        var state = tag.getCompoundTag("Refinery");
        process = new RefineryProcess(state.getInteger("Disabled"));
        workerLimit = Math.max(1, Math.min(workers.length, state.getInteger("Workers")));
        deliveryCursor = Math.floorMod(state.getInteger("Cursor"), workers.length);
        storage.load(state);
        for (int i = 0; i < workers.length; i++) {
            workers[i] = state.hasKey("Job" + i) ? RefineryJob.load(state.getCompoundTag("Job" + i)) : null;
        }
        nextReturn = 0;
        wakeAdmission();
    }

    @Override
    public boolean supportsVoidProtection() {
        return false;
    }

    @Override
    public boolean supportsSingleRecipeLocking() {
        return false;
    }

    @Override
    public boolean supportsInputSeparation() {
        return false;
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    public boolean doesBindPlayerInventory() {
        return true;
    }

    @Override
    public @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new ThetaCountercurrentLeachingRefineryGui(this);
    }

    @Override
    public Map<String, Object> getTooltipVars() {
        return Map.of(
            "workers",
            RefineryProcess.WORKERS,
            "seconds",
            RefineryProcess.BASE_SECONDS,
            "eut_per_ore",
            RefineryProcess.BASE_EUT,
            "minimum",
            RefineryProcess.MIN_SECONDS,
            "kinds",
            RefineryProcess.BUFFER_TYPES);
    }

    @Override
    public String getStructureTooltipHatchLocation(String hatchLangKey) {
        return InputHatch.getDescriptionLangKey()
            .equals(hatchLangKey) ? StatCollector.translateToLocal("gtnl.machine." + KEY + ".inlets") : null;
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        var tooltip = new GTNLMultiblockTooltipBuilder();
        tooltip.addAutoTooltip(this)
            .toolTipFinisher();
        return tooltip;
    }

    @Override
    public ITexture getCasingTexture() {
        return Casings.WireFactoryCasing.getCasingTexture();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int colorIndex,
        boolean active, boolean redstone) {
        return BlockIcons.createTextureWithCasing(
            this,
            side,
            facing,
            active,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY_GLOW,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY_ACTIVE,
            BlockIcons.OVERLAY_FRONT_ORE_FACTORY_ACTIVE_GLOW);
    }
}
