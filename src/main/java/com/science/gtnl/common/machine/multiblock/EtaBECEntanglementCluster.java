package com.science.gtnl.common.machine.multiblock;

import static gregtech.api.casing.Casings.CoherencePreservingPlasmaConduit;
import static gregtech.api.casing.Casings.CondensateTransformativeCoil;
import static gregtech.api.casing.Casings.ConflictInducementCasing;
import static gregtech.api.casing.Casings.ElectromagneticWaveguide;
import static gregtech.api.casing.Casings.ElectromagneticallyIsolatedCasing;
import static gregtech.api.casing.Casings.FineStructureConstantManipulator;
import static gregtech.api.casing.Casings.PeaceEnforcementCasing;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.util.GTUtility.validMTEList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.science.gtnl.common.gui.modularui.multiblock.EtaBECEntanglementClusterGui;
import com.science.gtnl.common.machine.hatch.ParallelControllerHatch;

import appeng.util.item.AEFluidStack;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.StructureWrapperTooltipBuilder;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import tectech.thing.metaTileEntity.multi.bec.MTEBECGenerator;

@IMetaTileEntity.SkipGenerateDescription
public class EtaBECEntanglementCluster extends MTEBECGenerator {

    public static final int WORKERS = 8;
    public static final int DURATION_TICKS = 200;
    private static final String KEY = "gtnl.machine.eta_bec_entanglement_cluster.";
    private final List<Task> tasks = new ArrayList<>(WORKERS);
    private ParallelControllerHatch controller;
    private int cursor;

    public EtaBECEntanglementCluster(int id, String name) {
        super(id, name);
    }

    private EtaBECEntanglementCluster(EtaBECEntanglementCluster prototype) {
        super(prototype);
        useLongPower = true;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new EtaBECEntanglementCluster(this);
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
        structure.addCasing('1', ElectromagneticallyIsolatedCasing)
            .withHatches(1, 16, Arrays.asList(InputBus, InputHatch, Energy, ExoticEnergy, Parallel.INSTANCE));
        structure.addCasing('2', FineStructureConstantManipulator)
            .withUnlimitedHatches(2, Arrays.asList(BECHatches.Hatch));
        return structure.buildStructure(definition);
    }

    private enum Parallel implements IHatchElement<MTEBECGenerator> {

        INSTANCE;

        @Override
        public long count(MTEBECGenerator machine) {
            return ((EtaBECEntanglementCluster) machine).controller == null ? 0 : 1;
        }

        @Override
        public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
            return List.of(ParallelControllerHatch.class);
        }

        @Override
        public IGTHatchAdder<MTEBECGenerator> adder() {
            return (machine, tile, texture) -> {
                EtaBECEntanglementCluster self = (EtaBECEntanglementCluster) machine;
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
        if (controller == null) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.NOT_MATCH,
                    TranslatableText.lang(Parallel.INSTANCE.getDescriptionLangKey()),
                    0,
                    1));
        }
        if (mBECHatches.isEmpty()) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.TOO_FEW,
                    TranslatableText.lang(BECHatches.Hatch.getDescriptionLangKey()),
                    0,
                    1));
        }
        // A blocked network or a changed controller setting may unblock without an input update.
        doPeriodicChecks = true;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        var tt = new StructureWrapperTooltipBuilder<MTEBECGenerator>(structure);
        String position = StatCollector.translateToLocal("GT5U.tooltip.bec-generator.hatch-pos");
        tt.addMachineType(StatCollector.translateToLocal("gt.mbtt.machine_type.bec_generator"))
            .addInfo(StatCollector.translateToLocalFormatted(KEY + "duration", WORKERS, DURATION_TICKS))
            .addInfo(StatCollector.translateToLocal(KEY + "parallel"))
            .addInfo(StatCollector.translateToLocal(KEY + "network"))
            .beginStructureBlock(19, 19, 34, true)
            .addController(StatCollector.translateToLocal("GT5U.tooltip.bec-generator.controller-pos"))
            .addEnergyHatch("1+", position, 1)
            .addInputHatch("1+", position, 1)
            .addMiscHatch("1", Parallel.INSTANCE.getDisplayName(), position, 1)
            .addMiscHatch(
                "1+",
                BECHatches.Hatch.getDisplayName(),
                StatCollector.translateToLocal("GT5U.tooltip.bec-generator.bec-hatch-pos"),
                2)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public int getMaxParallelRecipes() {
        return controller != null && controller.isValid() ? Math.max(0, controller.getParallel()) : 0;
    }

    public int parallelLimit() {
        return getMaxParallelRecipes() == 0 ? 0 : getTrueParallel();
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new EtaBECEntanglementClusterGui(this);
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    public boolean hasRunningText() {
        return false;
    }

    public record WorkerView(int fluidId, long amount, int parallel, long power, int progress) {

        public static final WorkerView IDLE = new WorkerView(-1, 0, 0, 0, 0);
    }

    public WorkerView getWorkerView(int slot) {
        for (Task task : tasks) {
            if (task.slot == slot) {
                return new WorkerView(task.output.getID(), task.amount, task.parallel, task.power, task.progress);
            }
        }
        return WorkerView.IDLE;
    }

    // Keep the other cards in place when a worker finishes out of order.
    private int freeSlot(int preferred) {
        int occupied = 0;
        for (Task task : tasks) occupied |= 1 << task.slot;
        if (preferred >= 0 && preferred < WORKERS && (occupied & (1 << preferred)) == 0) return preferred;
        return Integer.numberOfTrailingZeros(~occupied);
    }

    private static final class Task {

        final int slot;
        final Fluid output;
        final int parallel;
        final long power;
        long amount;
        int progress;

        Task(int slot, Fluid output, long amount, int parallel, long power, int progress) {
            this.slot = slot;
            this.output = output;
            this.amount = amount;
            this.parallel = parallel;
            this.power = power;
            this.progress = progress;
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

    private void fillFreeSlots() {
        int free = parallelLimit();
        long power = getMaxInputEu();
        for (Task task : tasks) {
            free -= task.parallel;
            power -= task.power;
        }
        if (tasks.size() >= WORKERS || free <= 0 || power <= 0 || network == null) return;

        Map<Fluid, Long> inputs = new LinkedHashMap<>();
        for (FluidStack stack : getStoredFluids()) {
            if (stack != null && stack.amount > 0) inputs.merge(stack.getFluid(), (long) stack.amount, Long::sum);
        }
        List<Candidate> candidates = new ArrayList<>();
        for (var entry : inputs.entrySet()) {
            long amount = entry.getValue();
            var fluid = new FluidStack(entry.getKey(), (int) Math.min(amount, Integer.MAX_VALUE));
            GTRecipe recipe = getRecipeMap().findRecipeQuery()
                .fluids(fluid)
                .find();
            if (recipe == null || recipe.mEUt <= 0
                || recipe.mFluidInputs.length != 1
                || recipe.mFluidOutputs.length != 1
                || recipe.mFluidInputs[0].amount <= 0
                || recipe.mFluidOutputs[0].amount <= 0
                || !fluid.isFluidEqual(recipe.mFluidInputs[0])) continue;
            int available = (int) Math.min(Integer.MAX_VALUE, amount / recipe.mFluidInputs[0].amount);
            if (available > 0 && recipe.mEUt <= power) candidates.add(new Candidate(recipe, available));
        }

        // Rotate across fluid types. Each worker reserves its share of both budgets until completion.
        int size = candidates.size();
        for (int i = 0; i < size && tasks.size() < WORKERS && free > 0; i++) {
            Candidate candidate = candidates.get((cursor + i) % size);
            GTRecipe recipe = candidate.recipe();
            int shares = Math.min(WORKERS - tasks.size(), size - i);
            int limit = Math.min(candidate.available(), 1 + (free - 1) / shares);
            int planned = (int) Math
                .min(limit, Math.min(power / recipe.mEUt, Math.max(1L, power / shares / recipe.mEUt)));
            if (planned == 0) continue;
            FluidStack input = recipe.mFluidInputs[0];
            long simulated = drain(input, (long) planned * input.amount, true);
            long requested = simulated / input.amount * input.amount;
            if (requested == 0) continue;
            int parallel = (int) (drain(input, requested, false) / input.amount);
            if (parallel == 0) continue;
            FluidStack output = recipe.mFluidOutputs[0];
            long cost = (long) parallel * recipe.mEUt;
            tasks.add(new Task(freeSlot(-1), output.getFluid(), (long) output.amount * parallel, parallel, cost, 0));
            free -= parallel;
            power -= cost;
        }
        if (size > 0) cursor = (cursor + 1) % size;
    }

    private void flushCompleted() {
        if (network == null) return;
        tasks.removeIf(task -> {
            if (task.progress < DURATION_TICKS) return false;
            var stack = AEFluidStack.create(new FluidStack(task.output, 1));
            stack.setStackSize(task.amount);
            network.injectCondensate(this, stack);
            task.amount = stack.getStackSize();
            return task.amount == 0;
        });
    }

    // TecTech bills lEUt before incrementProgressTime. Show the next completion on the standard progress bar.
    private void refreshProgress() {
        lEUt = 0;
        mProgresstime = 0;
        for (Task task : tasks) {
            if (task.progress >= DURATION_TICKS) continue;
            lEUt -= task.power;
            mProgresstime = Math.max(mProgresstime, task.progress);
        }
    }

    @Override
    protected @NotNull CheckRecipeResult checkProcessing_EM() {
        flushCompleted();
        fillFreeSlots();
        refreshProgress();
        if (lEUt == 0)
            return tasks.isEmpty() ? CheckRecipeResultRegistry.NO_RECIPE : CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
        mMaxProgresstime = DURATION_TICKS;
        mEfficiency = 10000;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    protected void incrementProgressTime() {
        boolean finished = false;
        for (Task task : tasks) {
            if (task.progress < DURATION_TICKS && ++task.progress == DURATION_TICKS) finished = true;
        }
        if (finished || mTotalRunTime % 20 == 0) flushCompleted();
        refreshProgress();
        if (lEUt == 0) {
            // Let TecTech finish the cycle and perform the next recipe check with its usual hatch transaction.
            mProgresstime = mMaxProgresstime;
        } else if ((finished || mTotalRunTime % 5 == 0) && tasks.size() < WORKERS
            && getBaseMetaTileEntity().isAllowedToWork()) {
                startRecipeProcessing();
                try {
                    fillFreeSlots();
                } finally {
                    endRecipeProcessing();
                }
                refreshProgress();
            }
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        super.stopMachine(reason);
        tasks.removeIf(task -> task.progress < DURATION_TICKS);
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
            tag.setBoolean("Complete", task.progress >= DURATION_TICKS);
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
            int progress = entry.getBoolean("Complete") ? DURATION_TICKS
                : Math.max(0, Math.min(DURATION_TICKS - 1, entry.getInteger("Progress")));
            int slot = freeSlot(entry.hasKey("Slot") ? entry.getInteger("Slot") : i);
            tasks.add(new Task(slot, fluid, amount, parallel, power, progress));
        }
        refreshProgress();
        mMaxProgresstime = lEUt == 0 ? 0 : DURATION_TICKS;
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setTag("EntanglementTasks", writeTasks());
        tag.setInteger("EntanglementLimit", parallelLimit());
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
                tag.getInteger("EntanglementLimit")));
        for (int i = 0; i < data.tagCount(); i++) {
            NBTTagCompound entry = data.getCompoundTagAt(i);
            Fluid fluid = FluidRegistry.getFluid(entry.getString("Fluid"));
            if (fluid == null) continue;
            String status = entry.getBoolean("Complete") ? StatCollector.translateToLocal(KEY + "blocked")
                : entry.getInteger("Progress") + "/" + DURATION_TICKS + " t";
            lines
                .add(new FluidStack(fluid, 1).getLocalizedName() + " ×" + entry.getInteger("Parallel") + "  " + status);
        }
    }
}
