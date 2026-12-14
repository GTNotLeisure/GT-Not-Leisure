package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.casing.Casings.CoherencePreservingPlasmaConduit;
import static gregtech.api.casing.Casings.CondensateGuidanceCoil;
import static gregtech.api.casing.Casings.CondensateTransformativeCoil;
import static gregtech.api.casing.Casings.ConflictInducementCasing;
import static gregtech.api.casing.Casings.ElectromagneticWaveguide;
import static gregtech.api.casing.Casings.ElectromagneticallyIsolatedCasing;
import static gregtech.api.casing.Casings.FineStructureConstantManipulator;
import static gregtech.api.casing.Casings.PeaceEnforcementCasing;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.HatchElement.Maintenance;
import static gregtech.api.util.GTUtility.validMTEList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.science.gtnl.api.IMultiblockTooltipRules;
import com.science.gtnl.common.gui.modularui.multiblock.EpsilonBECEntanglementClusterGui;
import com.science.gtnl.common.machine.hatch.MaintenanceHooks;
import com.science.gtnl.common.machine.hatch.ParallelControllerHatch;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.render.tile.EpsilonBECEntanglementClusterRenderer;
import com.science.gtnl.compat.waila.MachineOutputWaila;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.machine.MachineOutput;

import appeng.util.item.AEFluidStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.GregTechTileClientEvents;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import gregtech.api.util.ColorUtils;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.render.IMTERenderer;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderBar;
import tectech.thing.metaTileEntity.multi.bec.MTEBECGenerator;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class EpsilonBECEntanglementCluster extends MTEBECGenerator implements IMTERenderer, IMultiblockTooltipRules {

    public static final int WORKERS = 8;
    public static final int BASE_DURATION_TICKS = 600;
    private static final String STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":multiblock/epsilon_bec_entanglement_cluster";
    private static final String[][] STRUCTURE_DEFINITION = StructureUtils.readStructureFromFile(STRUCTURE_FILE_PATH);
    private static final String KEY = "gtnl.machine.epsilon_bec_entanglement_cluster.";
    private final List<Task> tasks = new ArrayList<>(WORKERS);
    private ParallelControllerHatch controller;
    private int cursor;
    private int clientActiveWorkers;
    private byte lastSyncedState = -1;

    public EpsilonBECEntanglementCluster(int id, String name) {
        super(id, name);
    }

    public EpsilonBECEntanglementCluster(MTEBECGenerator prototype) {
        super(prototype);
        useLongPower = true;
    }

    @Override
    public String getLocalNameKey() {
        return KEY + "name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new EpsilonBECEntanglementCluster(this);
    }

    @Override
    public String[][] getDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    public IStructureDefinition<MTEBECGenerator> compile(String[][] definition) {
        structure.addCasing('A', CoherencePreservingPlasmaConduit);
        structure.addCasing('B', ElectromagneticallyIsolatedCasing);
        structure.addCasing('C', FineStructureConstantManipulator);
        structure.addCasing('D', ConflictInducementCasing);
        structure.addCasing('E', PeaceEnforcementCasing);
        structure.addCasing('F', CondensateTransformativeCoil);
        structure.addCasing('G', ElectromagneticWaveguide);
        structure.addCasing('H', CondensateGuidanceCoil);
        structure.addCasing('1', ElectromagneticallyIsolatedCasing)
            .withHatches(1, 16, Arrays.asList(InputHatch, Energy, ExoticEnergy, Maintenance, Parallel.INSTANCE));
        structure.addCasing('2', FineStructureConstantManipulator)
            .withUnlimitedHatches(2, List.of(BECHatches.Hatch));
        return structure.buildStructure(definition);
    }

    private enum Parallel implements IHatchElement<MTEBECGenerator> {

        INSTANCE;

        @Override
        public long count(MTEBECGenerator machine) {
            return ((EpsilonBECEntanglementCluster) machine).controller == null ? 0 : 1;
        }

        @Override
        public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
            return List.of(ParallelControllerHatch.class);
        }

        @Override
        public IGTHatchAdder<MTEBECGenerator> adder() {
            return (machine, tile, texture) -> {
                EpsilonBECEntanglementCluster self = (EpsilonBECEntanglementCluster) machine;
                if (self.controller != null || !(tile.getMetaTileEntity() instanceof ParallelControllerHatch hatch))
                    return false;
                self.controller = hatch;
                hatch.updateTexture(texture);
                return true;
            };
        }

        @Override
        public String getDescriptionLangKey() {
            return "gtnl.structure.hatch.parallel_controller";
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal(getDescriptionLangKey());
        }
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        controller = null;
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        super.checkMachine(tile, stack, errors);
        if (!errors.isEmpty()) return;
        checkHasAnyEnergy(errors);
        checkHasInputHatch(errors);
        if (mBECHatches.isEmpty()) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.TOO_FEW,
                    TranslatableText.lang(BECHatches.Hatch.getDescriptionLangKey()),
                    0,
                    1));
        }
        doPeriodicChecks = true;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return new GTNLMultiblockTooltipBuilder().addAutoTooltip(this)
            .toolTipFinisher();
    }

    @Override
    public String getTooltipMachineType() {
        return StatCollector.translateToLocal("gt.mbtt.machine_type.bec_generator");
    }

    @Override
    public Map<String, Object> getTooltipVars() {
        return Map.of("workers", WORKERS, "seconds", BASE_DURATION_TICKS / 20);
    }

    @Override
    public boolean isStructureTooltipHollow() {
        return true;
    }

    @Override
    public String getStructureTooltipHatchLocation(String hatchLangKey) {
        return StatCollector.translateToLocal(
            BECHatches.Hatch.getDescriptionLangKey()
                .equals(hatchLangKey) ? "GT5U.tooltip.bec-generator.bec-hatch-pos"
                    : "GT5U.tooltip.bec-generator.hatch-pos");
    }

    public int getEntanglementDuration() {
        return MaintenanceHooks.configuredDuration(this, BASE_DURATION_TICKS);
    }

    public int getClientActiveWorkers() {
        return clientActiveWorkers;
    }

    private int countActiveWorkers() {
        int active = 0;
        for (Task task : tasks) {
            if (!task.isComplete()) active++;
        }
        return active;
    }

    private void syncRenderState() {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (tile == null || tile.isClientSide()) return;
        byte state = getUpdateData();
        if (state != lastSyncedState) {
            lastSyncedState = state;
            tile.sendBlockEvent(GregTechTileClientEvents.CHANGE_CUSTOM_DATA, state);
        }
    }

    @Override
    public byte getUpdateData() {
        int active = mMachine ? Math.min(WORKERS, countActiveWorkers()) : 0;
        return (byte) ((mMachine ? 0x10 : 0) | (active & 0x0F));
    }

    @Override
    public void onValueUpdate(byte aValue) {
        mMachine = (aValue & 0x10) != 0;
        clientActiveWorkers = aValue & 0x0F;
    }

    @Override
    public void onFirstTick_EM(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick_EM(aBaseMetaTileEntity);
        syncRenderState();
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPostTick(aBaseMetaTileEntity, aTick);
        if (!aBaseMetaTileEntity.isClientSide() && (aTick % 10 == 0 || lastSyncedState == -1)) {
            syncRenderState();
        }
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void renderTESR(double x, double y, double z, float timeSinceLastTick) {
        if (!mMachine) return;
        EpsilonBECEntanglementClusterRenderer.renderTileEntityAt(this, x, y, z, timeSinceLastTick);
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox(int x, int y, int z) {
        return AxisAlignedBB.getBoundingBox(x - 36, y - 36, z - 36, x + 37, y + 37, z + 37);
    }

    @Override
    public double getMaxRenderDistanceSquared() {
        return 36864.0D;
    }

    @Override
    public int getMaxParallelRecipes() {
        return controller != null && controller.isValid() ? Math.max(1, controller.getParallel()) : 1;
    }

    public int parallelLimit() {
        return getTrueParallel();
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new EpsilonBECEntanglementClusterGui(this);
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    public boolean hasRunningText() {
        return false;
    }

    public record WorkerView(int fluidId, long amount, int parallel, long power, int progress, int duration) {

        public static final WorkerView IDLE = new WorkerView(-1, 0, 0, 0, 0, BASE_DURATION_TICKS);
    }

    public WorkerView getWorkerView(int slot) {
        for (Task task : tasks) {
            if (task.slot == slot) {
                return new WorkerView(
                    task.output.getID(),
                    task.amount,
                    task.parallel,
                    task.power,
                    task.progress,
                    task.duration);
            }
        }
        return WorkerView.IDLE;
    }

    public List<MachineOutput<FluidStack>> getGuiWorkerFluidOutputs(int slot) {
        for (Task task : tasks) {
            if (task.slot == slot && task.amount > 0) {
                return Collections.singletonList(new MachineOutput<>(new FluidStack(task.output, 1), task.amount));
            }
        }
        return Collections.emptyList();
    }

    private int freeSlot(int preferred) {
        int occupied = 0;
        for (Task task : tasks) occupied |= 1 << task.slot;
        if (preferred >= 0 && preferred < WORKERS && (occupied & (1 << preferred)) == 0) return preferred;
        return Integer.numberOfTrailingZeros(~occupied);
    }

    private static class Task {

        final int slot;
        final Fluid output;
        final int parallel;
        final long power;
        final int duration;
        long amount;
        int progress;

        Task(int slot, Fluid output, long amount, int parallel, long power, int progress, int duration) {
            this.slot = slot;
            this.output = output;
            this.amount = amount;
            this.parallel = parallel;
            this.power = power;
            this.progress = progress;
            this.duration = Math.max(1, duration);
        }

        boolean isComplete() {
            return progress >= duration;
        }
    }

    private record Candidate(GTRecipe recipe, int available) {}

    private long drain(FluidStack input, long amount, boolean simulate) {
        long drained = 0;
        for (MTEHatchInput hatch : validMTEList(mInputHatches)) {
            if (drained >= amount) break;
            int chunk = (int) Math.min(amount - drained, Integer.MAX_VALUE);
            FluidStack result = hatch.drain(ForgeDirection.UNKNOWN, new FluidStack(input, chunk), !simulate);
            if (result != null && result.isFluidEqual(input)) drained += result.amount;
        }
        return drained;
    }

    private long fillFreeSlots() {
        if (tasks.size() >= WORKERS || network == null) return 0;
        int free = parallelLimit();
        if (free <= 0) return 0;
        long power = getMaxInputEu();
        for (Task task : tasks) {
            free -= task.parallel;
            power -= task.power;
        }
        if (free <= 0) return 0;
        if (power <= 0 && !tasks.isEmpty()) return 0;

        List<FluidStack> stored = getStoredFluids();
        if (stored.isEmpty()) return 0;

        Map<Fluid, Long> inputs = new LinkedHashMap<>();
        for (FluidStack stack : stored) {
            if (stack != null && stack.amount > 0) inputs.merge(stack.getFluid(), (long) stack.amount, Long::sum);
        }
        if (inputs.isEmpty()) return 0;

        List<Candidate> candidates = new ArrayList<>(inputs.size());
        long minInsufficientPower = Long.MAX_VALUE;
        var recipeMap = getRecipeMap();
        for (var entry : inputs.entrySet()) {
            long amount = entry.getValue();
            var fluid = new FluidStack(entry.getKey(), (int) Math.min(amount, Integer.MAX_VALUE));
            GTRecipe recipe = recipeMap.findRecipeQuery()
                .fluids(fluid)
                .find();
            if (recipe == null || recipe.mEUt <= 0
                || recipe.mFluidInputs.length != 1
                || recipe.mFluidOutputs.length != 1
                || recipe.mFluidInputs[0].amount <= 0
                || recipe.mFluidOutputs[0].amount <= 0
                || !fluid.isFluidEqual(recipe.mFluidInputs[0])) continue;
            int available = (int) Math.min(Integer.MAX_VALUE, amount / recipe.mFluidInputs[0].amount);
            if (available <= 0) continue;
            if (recipe.mEUt > power) {
                minInsufficientPower = Math.min(minInsufficientPower, recipe.mEUt);
                continue;
            }
            candidates.add(new Candidate(recipe, available));
        }

        int size = candidates.size();
        if (size == 0) return minInsufficientPower == Long.MAX_VALUE ? 0 : minInsufficientPower;

        int duration = getEntanglementDuration();
        for (int i = 0; i < size && tasks.size() < WORKERS && free > 0 && power > 0; i++) {
            Candidate candidate = candidates.get((cursor + i) % size);
            GTRecipe recipe = candidate.recipe();
            if (recipe.mEUt > power) continue;
            int shares = Math.min(WORKERS - tasks.size(), size - i);
            int limit = Math.min(candidate.available(), 1 + (free - 1) / shares);
            long maxByPower = power / recipe.mEUt;
            int planned = (int) Math.min(limit, Math.min(maxByPower, Math.max(1L, power / shares / recipe.mEUt)));
            if (planned <= 0) continue;
            FluidStack input = recipe.mFluidInputs[0];
            long simulated = drain(input, (long) planned * input.amount, true);
            long requested = simulated / input.amount * input.amount;
            if (requested == 0) continue;
            int parallel = (int) (drain(input, requested, false) / input.amount);
            if (parallel == 0) continue;
            FluidStack output = recipe.mFluidOutputs[0];
            long cost = (long) parallel * recipe.mEUt;
            tasks.add(
                new Task(
                    freeSlot(-1),
                    output.getFluid(),
                    (long) output.amount * parallel,
                    parallel,
                    cost,
                    0,
                    duration));
            free -= parallel;
            power -= cost;
        }
        cursor = (cursor + 1) % size;
        return 0;
    }

    private void flushCompleted() {
        if (network == null) return;
        tasks.removeIf(task -> {
            if (!task.isComplete()) return false;
            var stack = AEFluidStack.create(new FluidStack(task.output, 1));
            stack.setStackSize(task.amount);
            network.injectCondensate(this, stack);
            task.amount = stack.getStackSize();
            return task.amount == 0;
        });
    }

    private void refreshProgress() {
        lEUt = 0;
        mProgresstime = 0;
        int maxDuration = 0;
        for (Task task : tasks) {
            if (task.isComplete()) continue;
            lEUt -= task.power;
            mProgresstime = Math.max(mProgresstime, task.progress);
            maxDuration = Math.max(maxDuration, task.duration);
        }
        if (maxDuration > 0) mMaxProgresstime = maxDuration;
        syncRenderState();
    }

    @Override
    protected @NotNull CheckRecipeResult checkProcessing_EM() {
        flushCompleted();
        long requiredPower = fillFreeSlots();
        refreshProgress();
        if (lEUt == 0) {
            if (!tasks.isEmpty()) {
                mMaxProgresstime = BASE_DURATION_TICKS;
                mProgresstime = 0;
                mEfficiency = 10000;
                return CheckRecipeResultRegistry.SUCCESSFUL;
            }
            return requiredPower > 0 ? CheckRecipeResultRegistry.insufficientPower(requiredPower)
                : CheckRecipeResultRegistry.NO_RECIPE;
        }
        mEfficiency = 10000;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private boolean drainWorkerPower(long eu) {
        if (eu <= 0) return true;
        long available = getEUVar();
        var hatches = validMTEList(getExoticAndNormalEnergyHatchList());
        for (MTEHatch hatch : hatches) {
            available = GTUtility.addSafe(available, hatch.getEUVar());
            if (available >= eu) break;
        }
        if (available < eu) return false;
        long remaining = eu;
        long fromController = Math.min(remaining, getEUVar());
        if (fromController > 0) {
            setEUVar(getEUVar() - fromController);
            remaining -= fromController;
        }
        for (MTEHatch hatch : hatches) {
            if (remaining <= 0) break;
            long take = Math.min(remaining, hatch.getEUVar());
            if (take > 0) {
                hatch.setEUVar(hatch.getEUVar() - take);
                remaining -= take;
            }
        }
        return true;
    }

    @Override
    public boolean onRunningTick(ItemStack aStack) {
        boolean anyRunning = false;
        boolean anyFailed = false;
        for (int i = tasks.size() - 1; i >= 0; i--) {
            Task task = tasks.get(i);
            if (task.isComplete()) continue;
            if (drainWorkerPower(task.power)) {
                anyRunning = true;
            } else {
                tasks.remove(i);
                anyFailed = true;
            }
        }
        if (anyFailed) {
            refreshProgress();
            if (!anyRunning) {
                stopMachine(ShutDownReasonRegistry.POWER_LOSS);
                return false;
            }
        }
        return true;
    }

    @Override
    protected void incrementProgressTime() {
        boolean finished = false;
        for (Task task : tasks) {
            if (!task.isComplete() && ++task.progress >= task.duration) finished = true;
        }
        if (finished || mTotalRunTime % 20 == 0) flushCompleted();
        refreshProgress();
        if (tasks.isEmpty()) {
            mProgresstime = mMaxProgresstime;
            return;
        }
        if ((finished || mTotalRunTime % 5 == 0) && tasks.size() < WORKERS
            && getBaseMetaTileEntity().isAllowedToWork()) {
            startRecipeProcessing();
            try {
                fillFreeSlots();
            } finally {
                endRecipeProcessing();
            }
            refreshProgress();
        }
        if (lEUt == 0) {
            if (!getBaseMetaTileEntity().isAllowedToWork()) {
                mProgresstime = mMaxProgresstime;
                return;
            }
            // All remaining tasks are output-blocked: keep polling until the condensate network drains them
            mMaxProgresstime = BASE_DURATION_TICKS;
            mProgresstime = 0;
        }
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        super.stopMachine(reason);
        tasks.removeIf(task -> !task.isComplete());
        syncRenderState();
    }

    private NBTTagList writeTasks() {
        NBTTagList data = new NBTTagList();
        for (Task task : tasks) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("Slot", task.slot);
            tag.setString("Fluid", task.output.getName());
            tag.setLong("Amount", task.amount);
            tag.setInteger("Parallel", task.parallel);
            tag.setLong("Power", task.power);
            tag.setInteger("Progress", task.progress);
            tag.setInteger("Duration", task.duration);
            tag.setBoolean("Complete", task.isComplete());
            data.appendTag(tag);
        }
        return data;
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setTag("EntanglementTasks", writeTasks());
        tag.setInteger("EntanglementCursor", cursor);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        tasks.clear();
        cursor = Math.max(0, tag.getInteger("EntanglementCursor"));
        NBTTagList data = tag.getTagList("EntanglementTasks", 10);
        for (int i = 0; i < Math.min(WORKERS, data.tagCount()); i++) {
            NBTTagCompound entry = data.getCompoundTagAt(i);
            Fluid fluid = FluidRegistry.getFluid(entry.getString("Fluid"));
            long amount = entry.getLong("Amount");
            int parallel = entry.getInteger("Parallel");
            long power = entry.getLong("Power");
            if (fluid == null || amount <= 0 || parallel <= 0 || power <= 0) continue;
            int duration = entry.hasKey("Duration") ? Math.max(1, entry.getInteger("Duration")) : BASE_DURATION_TICKS;
            int progress = entry.getBoolean("Complete") ? duration
                : Math.max(0, Math.min(duration - 1, entry.getInteger("Progress")));
            int slot = freeSlot(entry.hasKey("Slot") ? entry.getInteger("Slot") : i);
            tasks.add(new Task(slot, fluid, amount, parallel, power, progress, duration));
        }
        refreshProgress();
        if (lEUt == 0) mMaxProgresstime = 0;
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger("maxParallelRecipes", parallelLimit());
        tag.setInteger("EntanglementLimit", parallelLimit());
        NBTTagList entries = new NBTTagList();
        for (Task task : tasks) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("Slot", task.slot);
            entry.setInteger("Parallel", task.parallel);
            entry.setLong("Power", task.power);
            entry.setInteger("Progress", task.progress);
            entry.setInteger("Duration", task.duration);
            entry.setBoolean("Complete", task.isComplete());
            MachineOutputWaila.write(entry, Collections.emptyList(), getGuiWorkerFluidOutputs(task.slot), WORKERS);
            entries.appendTag(entry);
        }
        tag.setTag("EntanglementTasks", entries);
    }

    @Override
    public void getExtraWailaBody(ItemStack stack, List<String> lines, NBTTagCompound tag, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getExtraWailaBody(stack, lines, tag, accessor, config);
        NBTTagList data = tag.getTagList("EntanglementTasks", 10);
        lines.add(
            StatCollector.translateToLocalFormatted(
                KEY + "status",
                data.tagCount(),
                WORKERS,
                NumberFormatUtil.formatNumber(tag.getInteger("EntanglementLimit"))));
        boolean allowedToWork = tag.getBoolean("isAllowedToWork");
        for (int i = 0; i < data.tagCount(); i++) {
            NBTTagCompound entry = data.getCompoundTagAt(i);
            int duration = Math.max(1, entry.hasKey("Duration") ? entry.getInteger("Duration") : BASE_DURATION_TICKS);
            int progress = Math.max(0, Math.min(duration, entry.getInteger("Progress")));
            boolean complete = entry.getBoolean("Complete");
            String stateKey = complete ? "output_blocked" : (allowedToWork ? "running" : "idle");
            EnumChatFormatting color = complete ? EnumChatFormatting.RED
                : (allowedToWork ? EnumChatFormatting.GREEN : EnumChatFormatting.GRAY);
            String label = StatCollector.translateToLocalFormatted(
                "gtnl.gui.epsilon_bec_entanglement_cluster.worker",
                entry.getInteger("Slot") + 1,
                color + StatCollector.translateToLocal("gtnl.gui.epsilon_bec_entanglement_cluster.state." + stateKey)
                    + EnumChatFormatting.RESET);
            String time = duration < 20
                ? StatCollector.translateToLocalFormatted("GT5U.waila.machine.progress_tick", progress, duration)
                : StatCollector.translateToLocalFormatted(
                    "GT5U.waila.machine.progress_second",
                    String.format(Locale.ROOT, "%.2f", progress / 20.0),
                    String.format(Locale.ROOT, "%.2f", duration / 20.0));
            lines.add(
                TTRenderBar.create(
                    label + " | " + time,
                    ColorUtils.progressBarTop.getColor(),
                    ColorUtils.progressBarBottom.getColor(),
                    (double) progress / duration));
            lines.add(
                StatCollector.translateToLocalFormatted(
                    "gtnl.gui.epsilon_bec_entanglement_cluster.resources",
                    EnumChatFormatting.GOLD + NumberFormatUtil.formatNumber(entry.getInteger("Parallel"))
                        + EnumChatFormatting.RESET,
                    EnumChatFormatting.AQUA
                        + NumberFormatUtil.formatNumber(complete || !allowedToWork ? 0L : entry.getLong("Power"))
                        + EnumChatFormatting.RESET));
            MachineOutputWaila.appendOutputs(lines, entry);
        }
    }
}
