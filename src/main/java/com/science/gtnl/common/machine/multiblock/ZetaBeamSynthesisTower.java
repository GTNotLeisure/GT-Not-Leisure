package com.science.gtnl.common.machine.multiblock;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static com.science.gtnl.utils.recipes.GTNLParallelHelper.PARALLEL_ZERO;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.HatchElement.OutputBus;
import static gregtech.api.enums.HatchElement.OutputHatch;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTStructureUtility.chainAllGlasses;
import static gregtech.api.util.GTStructureUtility.ofFrame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.util.Vec3Impl;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.gui.modularui.multiblock.ZetaBeamSynthesisTowerGui;
import com.science.gtnl.common.machine.beam.BeamParticleStorage;
import com.science.gtnl.common.machine.beam.ZetaBeamSynthesisRecipePlanner;
import com.science.gtnl.common.machine.beam.ZetaBeamSynthesisRecipePlanner.Admission;
import com.science.gtnl.common.machine.beam.ZetaBeamSynthesisRecipePlanner.Budget;
import com.science.gtnl.common.machine.beam.ZetaBeamSynthesisTask;
import com.science.gtnl.common.machine.beam.ZetaBeamSynthesisTask.State;
import com.science.gtnl.common.machine.hatch.ParallelControllerHatch;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.compat.overpowered.RecipeOutputChance;
import com.science.gtnl.compat.overpowered.RecipeOutputChance.Bonus;
import com.science.gtnl.utils.StructureUtils;

import gregtech.api.casing.Casings;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures.BlockIcons;
import gregtech.api.enums.VoidingMode;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import gregtech.api.util.ColorUtils;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTUtility;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEBeamMultiBase;
import gtnhlanth.common.beamline.Particle;
import gtnhlanth.common.hatch.MTEHatchInputBeamline;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderBar;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderStack;
import tectech.thing.metaTileEntity.hatch.MTEHatchDataInput;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class ZetaBeamSynthesisTower extends MTEBeamMultiBase<ZetaBeamSynthesisTower> implements ISurvivalConstructable {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":multiblock/zeta_beam_synthesis_tower";
    private static final String[][] shape = StructureUtils.readStructureFromFile(STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 15;
    private static final int VERTICAL_OFF_SET = 15;
    private static final int DEPTH_OFF_SET = 1;
    private static final int CASING_TEXTURE_ID = Casings.ShieldedAcceleratorCasing.getTextureId();
    public static final int WORKER_COUNT = 8;
    private static final int ADMISSION_INTERVAL = 4;
    private static final int FAILED_ADMISSION_INTERVAL = 20;
    private static final int SNAPSHOT_INTERVAL = 10;
    private static final WorkerView IDLE_VIEW = new WorkerView(0, 0, 0, -1, 0, 0, -1, -1, 0, 0);
    private static final Supplier<IStructureDefinition<ZetaBeamSynthesisTower>> STRUCTURE = Suppliers
        .memoize(ZetaBeamSynthesisTower::buildStructure);

    private final BeamParticleStorage particles = new BeamParticleStorage();
    private final ZetaBeamSynthesisRecipePlanner planner = new ZetaBeamSynthesisRecipePlanner();
    private final ZetaBeamSynthesisTask[] workers = new ZetaBeamSynthesisTask[WORKER_COUNT];
    private final WorkerView[] workerViews = new WorkerView[WORKER_COUNT];
    private BitSet workerPowerLoss = new BitSet(WORKER_COUNT);
    private ZetaBeamSynthesisTask pendingTask;
    private Budget admissionBudget;
    private SingleRecipeCheck pendingRecipeLock;
    private int pendingSlot = -1;
    private final List<MTEHatchDataInput> computationHatches = new ArrayList<>();
    private final List<MTEHatch> energyHatches = new ArrayList<>();
    private long highestInputVoltage;
    private long energyCapacity;
    private long storedEnergy;
    private ParallelControllerHatch parallelController;
    private Vec3Impl computationPosition;
    private int workerCursor;
    private int outputCursor;
    private final long[] nextOutputAttempt = new long[WORKER_COUNT];
    private long nextAdmissionTick;
    private long availableComputation;
    private long usedComputation;
    private long reservedComputation;
    private long reservedEnergy;
    private long usedParallel;
    private int totalParallel;
    private int guiTotalParallel;
    private long guiUsedParallel;
    private long guiAvailableComputation;
    private long guiReservedComputation;
    private long guiUsedComputation;
    private long guiBufferedParticles;
    private int guiBufferedTypes;
    private final long[] guiParticleAmounts = new long[Particle.VALUES.length];
    private long guiOutputSnapshotTick = Long.MIN_VALUE;
    private List<List<ItemStack>> guiWorkerItemOutputs = List.of();
    private List<List<FluidStack>> guiWorkerFluidOutputs = List.of();

    public record WorkerView(int parallel, int progress, int duration, int state, int voltageTier, long computation,
        int particleA, int particleB, long remainingA, long remainingB) {}

    public ZetaBeamSynthesisTower(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
        Arrays.fill(workerViews, IDLE_VIEW);
    }

    public ZetaBeamSynthesisTower(String aName) {
        super(aName);
        Arrays.fill(workerViews, IDLE_VIEW);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.zeta_beam_synthesis_tower.name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tileEntity) {
        return new ZetaBeamSynthesisTower(mName);
    }

    @Override
    public IStructureDefinition<ZetaBeamSynthesisTower> getStructureDefinition() {
        return STRUCTURE.get();
    }

    private static IStructureDefinition<ZetaBeamSynthesisTower> buildStructure() {
        return StructureDefinition.<ZetaBeamSynthesisTower>builder()
            .addShape(STRUCTURE_PIECE_MAIN, transpose(shape))
            .addElement(
                'A',
                buildHatchAdder(ZetaBeamSynthesisTower.class)
                    .atLeast(
                        Energy.or(ExoticEnergy),
                        InputBus,
                        InputHatch,
                        OutputBus,
                        OutputHatch,
                        AuxiliaryHatch.Parallel,
                        AuxiliaryHatch.Computation)
                    .casingIndex(CASING_TEXTURE_ID)
                    .hint(1)
                    .buildAndChain(Casings.ShieldedAcceleratorCasing.asElement()))
            .addElement(
                'B',
                buildHatchAdder(ZetaBeamSynthesisTower.class).atLeast(BeamHatchElement.BeamlineInput)
                    .casingIndex(CASING_TEXTURE_ID)
                    .hint(2)
                    .buildAndChain(Casings.ShieldedAcceleratorCasing.asElement()))
            .addElement('C', GTNLCasings.ZetaBeamSynthesisCasing.asElement())
            .addElement('D', Casings.ComputerCasing.asElement())
            .addElement('F', ofFrame(Materials.Neutronium))
            .addElement('G', chainAllGlasses())
            .addElement('K', Casings.SuperconductingCoilBlock.asElement())
            .addElement('Q', Casings.AdvancedComputerCasing.asElement())
            .addElement('R', Casings.MiningBlackPlutoniumCasing.asElement())
            .addElement('S', Casings.ShieldedAcceleratorCasing.asElement())
            .addElement('V', Casings.GrateMachineCasing.asElement())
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
    public void checkMachine(IGregTechTileEntity tileEntity, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        energyHatches.addAll(getExoticAndNormalEnergyHatchList());
        checkHasAnyEnergy(errors);
        checkHasAnyInput(errors);
        checkHasAnyOutput(errors);
        if (getParallelHatchCount() != 1) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.NOT_MATCH,
                    TranslatableText.lang(AuxiliaryHatch.Parallel.getDescriptionLangKey()),
                    getParallelHatchCount(),
                    1));
        }
        if (computationHatches.isEmpty()) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.TOO_FEW,
                    TranslatableText.lang(AuxiliaryHatch.Computation.getDescriptionLangKey()),
                    computationHatches.size(),
                    1));
        }
        if (mInputBeamline.isEmpty()) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.TOO_FEW,
                    TranslatableText.lang(BeamHatchElement.BeamlineInput.getDescriptionLangKey()),
                    mInputBeamline.size(),
                    1));
        }
    }

    public boolean addParallelHatch(IGregTechTileEntity tile, int texture) {
        if (parallelController != null || tile == null
            || !(tile.getMetaTileEntity() instanceof ParallelControllerHatch hatch)) return false;
        parallelController = hatch;
        hatch.updateTexture(texture);
        return true;
    }

    public boolean addComputationHatch(IGregTechTileEntity tile, int texture) {
        if (tile == null || !(tile.getMetaTileEntity() instanceof MTEHatchDataInput hatch)) return false;
        hatch.updateTexture(texture);
        addIfSmartInput(hatch);
        return computationHatches.add(hatch);
    }

    public int getParallelHatchCount() {
        return parallelController == null ? 0 : 1;
    }

    public int getComputationHatchCount() {
        return computationHatches.size();
    }

    @Override
    public boolean addBeamLineInputHatch(IGregTechTileEntity tile, int texture) {
        if (!super.addBeamLineInputHatch(tile, texture)) return false;
        mInputBeamline.get(mInputBeamline.size() - 1)
            .updateTexture(texture);
        return true;
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        computationHatches.clear();
        energyHatches.clear();
        parallelController = null;
    }

    private static long addSafe(long a, long b) {
        return b > Long.MAX_VALUE - a ? Long.MAX_VALUE : a + b;
    }

    private void refreshEnergy() {
        highestInputVoltage = 0;
        energyCapacity = 0;
        storedEnergy = 0;
        for (MTEHatch hatch : energyHatches) {
            if (!hatch.isValid()) continue;
            IGregTechTileEntity tile = hatch.getBaseMetaTileEntity();
            long voltage = Math.max(0, tile.getInputVoltage());
            highestInputVoltage = Math.max(highestInputVoltage, voltage);
            energyCapacity = addSafe(energyCapacity, GTUtility.mulSafe(voltage, hatch.maxWorkingAmperesIn()));
            storedEnergy = addSafe(storedEnergy, Math.max(0, tile.getStoredEU()));
        }
    }

    @Override
    public long getMaxInputVoltage() {
        return highestInputVoltage;
    }

    @Override
    public int getMaxParallelRecipes() {
        return parallelController != null && parallelController.isValid()
            ? Math.max(0, parallelController.getParallel()) / 4
            : 0;
    }

    private void refreshCapacity() {
        totalParallel = getMaxParallelRecipes() == 0 ? 0 : getTrueParallel();
        usedParallel = 0;
        reservedEnergy = 0;
        reservedComputation = 0;
        for (ZetaBeamSynthesisTask worker : workers) {
            if (worker == null) continue;
            usedParallel = addSafe(usedParallel, worker.getParallel());
            if (!worker.isComplete()) {
                reservedEnergy = addSafe(reservedEnergy, worker.getEnergyPerTick());
                reservedComputation = addSafe(reservedComputation, worker.getComputationPerSecond());
            }
        }
    }

    private int getFreeParallel() {
        return (int) Math.max(0L, totalParallel - usedParallel);
    }

    private int idleSlot() {
        for (int index = 0; index < WORKER_COUNT; index++) if (workers[index] == null) return index;
        return -1;
    }

    private void absorbParticles() {
        boolean changed = false;
        for (MTEHatchInputBeamline hatch : mInputBeamline) {
            if (hatch.dataPacket != null && hatch.isValid() && particles.add(hatch.dataPacket.getContent())) {
                hatch.setContents(null);
                changed = true;
            }
        }
        if (changed) markDirty();
    }

    private long readComputation(IGregTechTileEntity tile) {
        if (computationPosition == null) {
            computationPosition = new Vec3Impl(tile.getXCoord(), tile.getYCoord(), tile.getZCoord());
        }
        long supply = 0;
        for (MTEHatchDataInput hatch : computationHatches) {
            if (!hatch.isValid() || hatch.q == null) continue;
            Long amount = hatch.q.contentIfNotInTrace(computationPosition);
            if (amount != null && amount > 0) supply = addSafe(supply, amount);
        }
        return supply;
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        pendingTask = null;
        pendingSlot = -1;
        refreshCapacity();
        if (getFreeParallel() == 0) return PARALLEL_ZERO;
        int slot = idleSlot();
        if (slot < 0) return SimpleCheckRecipeResult.ofFailure("zeta_beam_synthesis_workers_full");
        long freeComputation = Math.max(0, availableComputation - reservedComputation);
        if (freeComputation == 0) return SimpleCheckRecipeResult.ofFailure("zeta_beam_synthesis_computation");
        refreshEnergy();
        long freeEnergy = energyCapacity > reservedEnergy ? energyCapacity - reservedEnergy : 0;
        if (freeEnergy == 0) return CheckRecipeResultRegistry.insufficientPower(1);
        admissionBudget = new Budget(getFreeParallel(), highestInputVoltage, freeEnergy, freeComputation);
        // Native input routing supplies each inventory. The planner applies the live power, lock and void settings.
        processingLogic.clear();
        SingleRecipeCheck originalLock = getSingleRecipeCheck();
        try {
            CheckRecipeResult result = doCheckRecipe();
            if (result.wasSuccessful()) {
                pendingSlot = slot;
                updateSlots();
                if (mInventory[1] != null && mInventory[1].stackSize <= 0) mInventory[1] = null;
            }
            return result;
        } finally {
            if (getSingleRecipeCheck() != originalLock) {
                pendingRecipeLock = getSingleRecipeCheck();
                setSingleRecipeCheck(originalLock);
            }
            admissionBudget = null;
        }
    }

    @Override
    protected ProcessingLogic createProcessingLogic() {
        return new ProcessingLogic() {

            @Override
            public boolean tryCachePossibleRecipesFromPattern(IDualInputInventoryWithPattern inventory) {
                // The planner matches the live inventory, including shared inputs, and caches its last recipe.
                return true;
            }

            @Override
            public @NotNull CheckRecipeResult process() {
                Admission admission = planner
                    .admit(ZetaBeamSynthesisTower.this, inputItems, inputFluids, admissionBudget);
                pendingTask = admission.task();
                return admission.result();
            }
        };
    }

    @Override
    public void endRecipeProcessing() {
        try {
            super.endRecipeProcessing();
            // ME input hatches can reject extraction during the final transaction commit.
            if (pendingTask != null && checkRecipeResult.wasSuccessful()) {
                if (pendingRecipeLock != null) setSingleRecipeCheck(pendingRecipeLock);
                workerPowerLoss.clear(pendingSlot);
                setWorker(pendingSlot, pendingTask);
                refreshCapacity();
                markDirty();
            }
        } finally {
            pendingRecipeLock = null;
            pendingTask = null;
            pendingSlot = -1;
        }
    }

    @Override
    protected void runMachine(IGregTechTileEntity tile, long tick) {
        absorbParticles();
        usedComputation = 0;
        boolean enabled = tile.isAllowedToWork();
        boolean snapshotDue = tick % SNAPSHOT_INTERVAL == 0;
        // Input notifications remain pending until the next admission slot.
        if (enabled && tile.hasWorkJustBeenEnabled()) {
            nextAdmissionTick = Math.min(nextAdmissionTick, tick);
            scheduleRecipeCheckImmediate();
        }
        if (enabled && tile.hasInventoryBeenModified()) scheduleRecipeCheckImmediate();
        if (usedParallel == 0) {
            lEUt = 0;
            mMaxProgresstime = 0;
            mProgresstime = 0;
            mEfficiency = 10000;
            if (snapshotDue) {
                refreshEnergy();
                availableComputation = readComputation(tile);
                refreshCapacity();
            }
            if (enabled) tryStartRecipe(tick);
            if (snapshotDue) refreshGuiSnapshot();
            return;
        }
        refreshEnergy();
        availableComputation = readComputation(tile);
        long energyUsed = 0;
        boolean canFinishRecipes = enabled || !tile.wasShutdown() || isManualShutdown(tile.getLastShutDownReason());
        int firstAdvanced = -1;
        boolean workerFailed = false;
        boolean workChanged = false;
        for (int offset = 0; offset < WORKER_COUNT; offset++) {
            int index = (workerCursor + offset) % WORKER_COUNT;
            ZetaBeamSynthesisTask worker = workers[index];
            if (worker == null) continue;
            if (worker.isComplete()) {
                worker.setState(State.OUTPUT_BLOCKED);
                continue;
            }
            if (!canFinishRecipes) {
                worker.setState(State.PAUSED);
                continue;
            }
            long requiredVoltage = worker.getEnergyPerTick() / worker.getParallel();
            if (requiredVoltage > highestInputVoltage) {
                if (failWorkerOnPowerLoss(index, tick, CheckRecipeResultRegistry.insufficientVoltage(requiredVoltage)))
                    return;
                workerFailed = true;
                continue;
            }
            // Native draining can partially consume insufficient energy, so preflight the complete increment.
            if (worker.getEnergyPerTick() > storedEnergy || worker.getEnergyPerTick() > energyCapacity - energyUsed) {
                if (failWorkerOnPowerLoss(
                    index,
                    tick,
                    CheckRecipeResultRegistry.insufficientPower(worker.getEnergyPerTick()))) return;
                workerFailed = true;
                continue;
            }
            State shortage = getInputShortage(worker);
            if (shortage != null) {
                if (worker.tickInputWait(shortage)) {
                    if (failWorkerOnPowerLoss(index, tick, CheckRecipeResultRegistry.NO_RECIPE)) return;
                    workerFailed = true;
                } else workChanged = true;
                continue;
            }
            if (!drainEnergyInput(worker.getEnergyPerTick())) {
                if (failWorkerOnPowerLoss(
                    index,
                    tick,
                    CheckRecipeResultRegistry.insufficientPower(worker.getEnergyPerTick()))) return;
                workerFailed = true;
                continue;
            }
            storedEnergy -= worker.getEnergyPerTick();
            worker.advance(particles);
            usedComputation += worker.getComputationPerSecond();
            energyUsed = addSafe(energyUsed, worker.getEnergyPerTick());
            if (firstAdvanced < 0) firstAdvanced = index;
            workChanged = true;
        }
        if (workChanged) markDirty();
        workerCursor = ((firstAdvanced < 0 ? workerCursor : firstAdvanced) + 1) % WORKER_COUNT;
        if (canFinishRecipes) flushOneCompletedTask(tick);
        refreshCapacity();
        if (enabled && !workerFailed) tryStartRecipe(tick);
        lEUt = -energyUsed;
        mEfficiency = 10000;
        mProgresstime = 0;
        mMaxProgresstime = energyUsed > 0 ? 20 : 0;
        if (workerFailed || snapshotDue) refreshGuiSnapshot();
    }

    private void tryStartRecipe(long tick) {
        if (tick % ADMISSION_INTERVAL != 0 || tick < nextAdmissionTick || idleSlot() < 0) return;
        boolean notified = shouldCheckRecipeThisTick(tick);
        if (!notified && !doPeriodicChecks
            && mDualInputHatches.isEmpty()
            && nextAdmissionTick != 0
            && checkRecipeResult == CheckRecipeResultRegistry.NO_RECIPE) return;
        if (usedParallel == 0) availableComputation = readComputation(getBaseMetaTileEntity());
        checkRecipe();
        nextAdmissionTick = tick + (checkRecipeResult.wasSuccessful() ? ADMISSION_INTERVAL : FAILED_ADMISSION_INTERVAL);
    }

    private @Nullable State getInputShortage(ZetaBeamSynthesisTask worker) {
        if (!particles.canExtract(worker.getParticleA(), worker.getNextA(), worker.getParticleB(), worker.getNextB()))
            return State.WAITING_BEAM;
        return worker.getComputationPerSecond() > availableComputation - usedComputation ? State.WAITING_COMPUTATION
            : null;
    }

    private boolean failWorkerOnPowerLoss(int slot, long tick, CheckRecipeResult result) {
        workerPowerLoss.set(slot);
        setWorker(slot, null);
        nextAdmissionTick = Math.max(nextAdmissionTick, tick + FAILED_ADMISSION_INTERVAL);
        checkRecipeResult = result;
        refreshEnergy();
        refreshCapacity();
        markDirty();
        for (ZetaBeamSynthesisTask worker : workers) {
            if (worker != null && !worker.isComplete()) {
                refreshGuiSnapshot();
                return false;
            }
        }
        stopMachine(ShutDownReasonRegistry.POWER_LOSS);
        return true;
    }

    private void flushOneCompletedTask(long tick) {
        for (int offset = 0; offset < WORKER_COUNT; offset++) {
            int index = (outputCursor + offset) % WORKER_COUNT;
            ZetaBeamSynthesisTask worker = workers[index];
            if (worker == null || !worker.isComplete() || tick < nextOutputAttempt[index]) continue;
            if (flushOutputs(worker)) {
                recipesDone = addSafe(recipesDone, worker.getParallel());
                setWorker(index, null);
                nextAdmissionTick = Math.min(nextAdmissionTick, tick + ADMISSION_INTERVAL);
            } else {
                nextOutputAttempt[index] = tick + 20;
            }
            outputCursor = (index + 1) % WORKER_COUNT;
            markDirty();
            return;
        }
    }

    private boolean flushOutputs(ZetaBeamSynthesisTask worker) {
        if (!worker.hasPendingOutputs()) return true;
        ItemEjectionHelper items = new ItemEjectionHelper(this);
        for (ItemStack output : worker.getItemOutputs()) {
            if (output != null && output.stackSize > 0) items.ejectStack(output);
        }
        items.commit();
        FluidEjectionHelper fluids = new FluidEjectionHelper(this);
        for (FluidStack output : worker.getFluidOutputs()) {
            if (output != null && output.amount > 0) fluids.ejectStack(output);
        }
        fluids.commit();
        return !worker.hasPendingOutputs();
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        if (!isManualShutdown(reason)) {
            for (ZetaBeamSynthesisTask worker : workers) if (worker != null) worker.setState(State.PAUSED);
        }
        usedComputation = 0;
        super.stopMachine(reason);
        refreshGuiSnapshot();
    }

    private static boolean isManualShutdown(ShutDownReason reason) {
        return !reason.wasCritical() && ShutDownReasonRegistry.NONE.getKey()
            .equals(reason.getKey());
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setInteger("SynthesisDataVersion", 1);
        tag.setTag("SynthesisParticles", particles.writeToNBT());
        NBTTagList tasks = new NBTTagList();
        for (int index = 0; index < WORKER_COUNT; index++) {
            if (workers[index] == null) continue;
            NBTTagCompound task = workers[index].writeToNBT();
            task.setInteger("Slot", index);
            tasks.appendTag(task);
        }
        tag.setTag("SynthesisWorkers", tasks);
        tag.setByteArray("SynthesisWorkerPowerLoss", workerPowerLoss.toByteArray());
        tag.setInteger("SynthesisCursor", workerCursor);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        // Older towers always retained excess outputs, regardless of the inherited voiding mode in their save.
        if (tag.hasKey("SynthesisWorkers") && !tag.hasKey("SynthesisDataVersion"))
            setVoidingMode(VoidingMode.VOID_NONE);
        particles.readFromNBT(tag.getCompoundTag("SynthesisParticles"));
        Arrays.fill(workers, null);
        Arrays.fill(nextOutputAttempt, 0);
        workerPowerLoss = BitSet.valueOf(tag.getByteArray("SynthesisWorkerPowerLoss"));
        guiOutputSnapshotTick = Long.MIN_VALUE;
        outputCursor = 0;
        nextAdmissionTick = 0;
        NBTTagList tasks = tag.getTagList("SynthesisWorkers", 10);
        for (int index = 0; index < tasks.tagCount(); index++) {
            NBTTagCompound task = tasks.getCompoundTagAt(index);
            int slot = task.getInteger("Slot");
            if (slot >= 0 && slot < WORKER_COUNT && workers[slot] == null)
                workers[slot] = ZetaBeamSynthesisTask.readFromNBT(task);
        }
        workerCursor = Math.floorMod(tag.getInteger("SynthesisCursor"), WORKER_COUNT);
        mMaxProgresstime = 0;
        mProgresstime = 0;
        lEUt = 0;
        refreshCapacity();
        refreshGuiSnapshot();
    }

    private void refreshGuiSnapshot() {
        guiTotalParallel = totalParallel;
        guiUsedParallel = usedParallel;
        guiAvailableComputation = availableComputation;
        guiReservedComputation = reservedComputation;
        guiUsedComputation = usedComputation;
        guiBufferedParticles = particles.getTotal();
        guiBufferedTypes = particles.getTypeCount();
        for (Particle particle : Particle.VALUES) {
            guiParticleAmounts[particle.getId()] = particles.get(particle.getId());
        }
        for (int index = 0; index < WORKER_COUNT; index++) {
            workerViews[index] = snapshot(workers[index]);
        }
    }

    private void setWorker(int slot, @Nullable ZetaBeamSynthesisTask worker) {
        workers[slot] = worker;
        nextOutputAttempt[slot] = 0;
        workerViews[slot] = snapshot(worker);
        guiOutputSnapshotTick = Long.MIN_VALUE;
    }

    private static WorkerView snapshot(@Nullable ZetaBeamSynthesisTask worker) {
        if (worker == null) return IDLE_VIEW;
        return new WorkerView(
            worker.getParallel(),
            worker.getProgress(),
            worker.getDuration(),
            worker.getState()
                .ordinal(),
            worker.getVoltageTier(),
            worker.getComputationPerSecond(),
            worker.getParticleA(),
            worker.getParticleB(),
            worker.getRemainingA(),
            worker.getRemainingB());
    }

    public boolean hasWorkerPowerLoss(int slot) {
        return workerPowerLoss.get(slot);
    }

    public WorkerView getWorkerView(int index) {
        return workerViews[index];
    }

    public int getGuiWorkerProgress(int slot) {
        if (slot < 0 || slot >= WORKER_COUNT) return 0;
        ZetaBeamSynthesisTask worker = workers[slot];
        return worker == null ? 0 : worker.getProgress();
    }

    public int getGuiWorkerDuration(int slot) {
        if (slot < 0 || slot >= WORKER_COUNT) return 0;
        ZetaBeamSynthesisTask worker = workers[slot];
        return worker == null ? 0 : worker.getDuration();
    }

    public long getGuiWorkerEnergyPerTick(int slot) {
        if (slot < 0 || slot >= WORKER_COUNT) return 0;
        ZetaBeamSynthesisTask worker = workers[slot];
        return worker == null ? 0 : worker.getEnergyPerTick();
    }

    public long getGuiBufferedParticle(int particleId) {
        return particleId < 0 || particleId >= guiParticleAmounts.length ? 0 : guiParticleAmounts[particleId];
    }

    public void clearBufferedParticle(Particle particle) {
        if (particles.clear(particle)) {
            refreshGuiSnapshot();
            markDirty();
        }
    }

    public int getGuiTotalParallel() {
        return guiTotalParallel;
    }

    public long getGuiUsedParallel() {
        return guiUsedParallel;
    }

    public long getGuiAvailableComputation() {
        return guiAvailableComputation;
    }

    public long getGuiReservedComputation() {
        return guiReservedComputation;
    }

    public long getGuiUsedComputation() {
        return guiUsedComputation;
    }

    public long getGuiBufferedParticles() {
        return guiBufferedParticles;
    }

    public int getGuiBufferedTypes() {
        return guiBufferedTypes;
    }

    public List<ItemStack> getGuiWorkerItemOutputs(int slot) {
        if (slot < 0 || slot >= WORKER_COUNT) return List.of();
        refreshGuiOutputs();
        return guiWorkerItemOutputs.get(slot);
    }

    public List<FluidStack> getGuiWorkerFluidOutputs(int slot) {
        if (slot < 0 || slot >= WORKER_COUNT) return List.of();
        refreshGuiOutputs();
        return guiWorkerFluidOutputs.get(slot);
    }

    private void refreshGuiOutputs() {
        long tick = getBaseMetaTileEntity().getTimer() / SNAPSHOT_INTERVAL;
        if (guiOutputSnapshotTick == tick) return;
        List<List<ItemStack>> items = new ArrayList<>(WORKER_COUNT);
        List<List<FluidStack>> fluids = new ArrayList<>(WORKER_COUNT);
        for (ZetaBeamSynthesisTask worker : workers) {
            List<ItemStack> workerItems = new ArrayList<>();
            List<FluidStack> workerFluids = new ArrayList<>();
            if (worker != null) {
                for (ItemStack item : worker.getItemOutputs()) {
                    if (item != null && item.stackSize > 0) workerItems.add(item.copy());
                }
                for (FluidStack fluid : worker.getFluidOutputs()) {
                    if (fluid != null && fluid.amount > 0) workerFluids.add(fluid.copy());
                }
            }
            items.add(List.copyOf(workerItems));
            fluids.add(List.copyOf(workerFluids));
        }
        guiWorkerItemOutputs = List.copyOf(items);
        guiWorkerFluidOutputs = List.copyOf(fluids);
        guiOutputSnapshotTick = tick;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.beamcrafterRecipes;
    }

    @Override
    public boolean supportsInputSeparation() {
        return true;
    }

    @Override
    public boolean supportsVoidProtection() {
        return true;
    }

    @Override
    public boolean supportsTerminalRightCornerColumn() {
        return true;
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
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger("maxParallelRecipes", totalParallel);
        tag.setLong("SynthesisComputationSupply", availableComputation);
        tag.setLong("SynthesisComputationReserved", reservedComputation);
        tag.setLong("SynthesisComputationUsed", usedComputation);
        NBTTagList entries = new NBTTagList();
        for (int slot = 0; slot < WORKER_COUNT; slot++) {
            ZetaBeamSynthesisTask worker = workers[slot];
            if (worker == null) continue;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("Slot", slot);
            entry.setInteger("Progress", worker.getProgress());
            entry.setInteger("Duration", worker.getDuration());
            entry.setInteger("Parallel", worker.getParallel());
            entry.setInteger("VoltageTier", worker.getVoltageTier());
            entry.setLong("Energy", worker.getEnergyPerTick());
            entry.setLong("Computation", worker.getComputationPerSecond());
            if (worker.getOutputChanceBonus() != null)
                RecipeOutputChance.writeWaila(entry, worker.getOutputChanceBonus());
            addWailaOutputs(entry, worker);
            entry.setString(
                "State",
                worker.getState()
                    .name()
                    .toLowerCase(Locale.ROOT));
            entries.appendTag(entry);
        }
        tag.setTag("SynthesisWorkers", entries);
    }

    private void addWailaOutputs(NBTTagCompound entry, ZetaBeamSynthesisTask worker) {
        NBTTagList items = new NBTTagList();
        NBTTagList fluids = new NBTTagList();
        int count = 0;
        for (ItemStack output : worker.getItemOutputs()) {
            if (output == null || output.stackSize <= 0) continue;
            if (count++ >= 3) continue;
            NBTTagCompound item = output.writeToNBT(new NBTTagCompound());
            item.setInteger("Amount", output.stackSize);
            item.setString("Icon", TTRenderStack.create(output, true));
            items.appendTag(item);
        }
        for (FluidStack output : worker.getFluidOutputs()) {
            if (output == null || output.amount <= 0) continue;
            if (count++ >= 3) continue;
            NBTTagCompound fluid = output.writeToNBT(new NBTTagCompound());
            fluid.setString("Icon", TTRenderStack.create(GTUtility.getFluidDisplayStack(output, false), true));
            fluids.appendTag(fluid);
        }
        entry.setTag("ItemOutputs", items);
        entry.setTag("FluidOutputs", fluids);
        entry.setInteger("AdditionalOutputs", Math.max(0, count - 3));
    }

    @Override
    public void getExtraWailaBody(ItemStack itemStack, List<String> list, NBTTagCompound tag,
        IWailaDataAccessor accessor, IWailaConfigHandler config) {
        super.getExtraWailaBody(itemStack, list, tag, accessor, config);
        list.add(
            StatCollector.translateToLocalFormatted(
                "gtnl.gui.zeta_beam_synthesis.computation",
                NumberFormatUtil.formatNumber(tag.getLong("SynthesisComputationReserved")),
                NumberFormatUtil.formatNumber(tag.getLong("SynthesisComputationSupply")),
                NumberFormatUtil.formatNumber(tag.getLong("SynthesisComputationUsed"))));
        NBTTagList entries = tag.getTagList("SynthesisWorkers", 10);
        for (int index = 0; index < entries.tagCount(); index++) {
            NBTTagCompound entry = entries.getCompoundTagAt(index);
            int duration = entry.getInteger("Duration");
            if (duration <= 0) continue;
            int progress = Math.max(0, Math.min(duration, entry.getInteger("Progress")));
            String state = tag.getBoolean("isAllowedToWork") ? entry.getString("State") : "paused";
            EnumChatFormatting color = switch (state) {
                case "running" -> EnumChatFormatting.GREEN;
                case "waiting_beam", "waiting_computation" -> EnumChatFormatting.YELLOW;
                case "waiting_power", "output_blocked" -> EnumChatFormatting.RED;
                default -> EnumChatFormatting.GRAY;
            };
            String label = StatCollector.translateToLocalFormatted(
                "gtnl.gui.zeta_beam_synthesis.worker",
                entry.getInteger("Slot") + 1,
                color + StatCollector.translateToLocal("gtnl.gui.zeta_beam_synthesis.state." + state)
                    + EnumChatFormatting.RESET);
            String time = duration < 20
                ? StatCollector.translateToLocalFormatted("GT5U.waila.machine.progress_tick", progress, duration)
                : StatCollector.translateToLocalFormatted(
                    "GT5U.waila.machine.progress_second",
                    String.format(Locale.ROOT, "%.2f", progress / 20.0),
                    String.format(Locale.ROOT, "%.2f", duration / 20.0));
            list.add(
                TTRenderBar.create(
                    label + " | " + time,
                    ColorUtils.progressBarTop.getColor(),
                    ColorUtils.progressBarBottom.getColor(),
                    (double) progress / duration));
            boolean running = "running".equals(state);
            String energy = NumberFormatUtil.formatNumber(running ? entry.getLong("Energy") : 0) + " / "
                + NumberFormatUtil.formatNumber(entry.getLong("Energy"))
                + " "
                + GTUtility.getColoredTierNameFromTier((byte) entry.getInteger("VoltageTier"));
            String computation = NumberFormatUtil.formatNumber(running ? entry.getLong("Computation") : 0) + " / "
                + NumberFormatUtil.formatNumber(entry.getLong("Computation"));
            list.add(
                StatCollector.translateToLocalFormatted(
                    "gtnl.waila.zeta_beam_synthesis.resources",
                    NumberFormatUtil.formatNumber(entry.getInteger("Parallel")),
                    energy,
                    computation));
            Bonus bonus = RecipeOutputChance.readWaila(entry);
            if (bonus != null) list.add(RecipeOutputChance.describe(bonus));
            addWailaOutputBody(list, entry);
        }
    }

    private void addWailaOutputBody(List<String> list, NBTTagCompound entry) {
        NBTTagList items = entry.getTagList("ItemOutputs", 10);
        for (int index = 0; index < items.tagCount(); index++) {
            NBTTagCompound tag = items.getCompoundTagAt(index);
            ItemStack item = ItemStack.loadItemStackFromNBT(tag);
            if (item == null) continue;
            list.add(
                tag.getString("Icon") + EnumChatFormatting.AQUA
                    + item.getDisplayName()
                    + EnumChatFormatting.RESET
                    + " x "
                    + EnumChatFormatting.GOLD
                    + NumberFormatUtil.formatNumber(tag.getInteger("Amount")));
        }
        NBTTagList fluids = entry.getTagList("FluidOutputs", 10);
        for (int index = 0; index < fluids.tagCount(); index++) {
            NBTTagCompound tag = fluids.getCompoundTagAt(index);
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(tag);
            if (fluid == null) continue;
            list.add(
                tag.getString("Icon") + EnumChatFormatting.AQUA
                    + fluid.getLocalizedName()
                    + EnumChatFormatting.RESET
                    + " x "
                    + EnumChatFormatting.GOLD
                    + NumberFormatUtil.formatNumber(fluid.amount)
                    + " L");
        }
        int more = entry.getInteger("AdditionalOutputs");
        if (more > 0) list.add(StatCollector.translateToLocalFormatted("GT5U.waila.producing.andmore", more));
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new ZetaBeamSynthesisTowerGui(this);
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tooltip = new GTNLMultiblockTooltipBuilder();
        tooltip.addAutoTooltip(this)
            .toolTipFinisher();
        return tooltip;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int colorIndex,
        boolean active, boolean redstone) {
        if (side == facing) {
            return new ITexture[] { GTNLCasings.ZetaBeamSynthesisCasing.getCasingTexture(), TextureFactory.builder()
                .addIcon(active ? BlockIcons.OVERLAY_FRONT_BEAMCRAFTER_ACTIVE : BlockIcons.OVERLAY_FRONT_BEAMCRAFTER)
                .extFacing()
                .build() };
        }
        return new ITexture[] { GTNLCasings.ZetaBeamSynthesisCasing.getCasingTexture() };
    }

    public enum AuxiliaryHatch implements IHatchElement<ZetaBeamSynthesisTower> {

        Parallel(ZetaBeamSynthesisTower::addParallelHatch, ParallelControllerHatch.class,
            "gtnl.structure.hatch.parallel_controller") {

            @Override
            public long count(ZetaBeamSynthesisTower machine) {
                return machine.getParallelHatchCount();
            }
        },
        Computation(ZetaBeamSynthesisTower::addComputationHatch, MTEHatchDataInput.class, "GT5U.MBTT.InputData") {

            @Override
            public long count(ZetaBeamSynthesisTower machine) {
                return machine.getComputationHatchCount();
            }
        };

        private final IGTHatchAdder<ZetaBeamSynthesisTower> adder;
        private final List<Class<? extends IMetaTileEntity>> classes;
        private final String langKey;

        AuxiliaryHatch(IGTHatchAdder<ZetaBeamSynthesisTower> adder, Class<? extends IMetaTileEntity> hatchClass,
            String langKey) {
            this.adder = adder;
            this.classes = List.of(hatchClass);
            this.langKey = langKey;
        }

        @Override
        public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
            return classes;
        }

        @Override
        public IGTHatchAdder<? super ZetaBeamSynthesisTower> adder() {
            return adder;
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal(langKey);
        }

        @Override
        public String getDescriptionLangKey() {
            return langKey;
        }
    }
}
