package com.science.gtnl.common.machine.beam;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.compat.overpowered.RecipeOutputChance;
import com.science.gtnl.compat.overpowered.RecipeOutputChance.Bonus;

import gtnhlanth.common.beamline.Particle;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

@Getter
public class ZetaBeamSynthesisTask {

    private static final int MAX_INPUT_WAIT_TICKS = 5 * 20;

    public enum State {
        RUNNING,
        WAITING_BEAM,
        WAITING_COMPUTATION,
        WAITING_POWER,
        OUTPUT_BLOCKED,
        PAUSED
    }

    private final int parallel;
    private final int duration;
    private final int voltageTier;
    private final long energyPerTick;
    private final long computationPerSecond;
    private final int particleA;
    private final int particleB;
    private final long totalA;
    private final long totalB;
    private final ItemStack[] itemOutputs;
    private final FluidStack[] fluidOutputs;
    @Nullable
    private final Bonus outputChanceBonus;
    private int progress;
    @Getter(AccessLevel.NONE)
    private int inputWaitTicks;
    @Setter
    private State state = State.WAITING_BEAM;

    public ZetaBeamSynthesisTask(int parallel, int duration, int voltageTier, long energyPerTick,
        long computationPerSecond, int particleA, int particleB, long totalA, long totalB, ItemStack[] itemOutputs,
        FluidStack[] fluidOutputs) {
        this(
            parallel,
            duration,
            voltageTier,
            energyPerTick,
            computationPerSecond,
            particleA,
            particleB,
            totalA,
            totalB,
            itemOutputs,
            fluidOutputs,
            null);
    }

    public ZetaBeamSynthesisTask(int parallel, int duration, int voltageTier, long energyPerTick,
        long computationPerSecond, int particleA, int particleB, long totalA, long totalB, ItemStack[] itemOutputs,
        FluidStack[] fluidOutputs, @Nullable Bonus outputChanceBonus) {
        if (parallel <= 0 || duration <= 0
            || voltageTier < 0
            || voltageTier > 15
            || energyPerTick <= 0
            || computationPerSecond <= 0
            || totalA < 0
            || totalB < 0
            || particleA < 0
            || particleA >= Particle.VALUES.length
            || particleB < 0
            || particleB >= Particle.VALUES.length) {
            throw new IllegalArgumentException("Invalid beam synthesis task parameters");
        }
        this.parallel = parallel;
        this.duration = duration;
        this.voltageTier = voltageTier;
        this.energyPerTick = energyPerTick;
        this.computationPerSecond = computationPerSecond;
        this.particleA = particleA;
        this.particleB = particleB;
        this.totalA = totalA;
        this.totalB = totalB;
        this.itemOutputs = itemOutputs == null ? new ItemStack[0] : itemOutputs;
        this.fluidOutputs = fluidOutputs == null ? new FluidStack[0] : fluidOutputs;
        this.outputChanceBonus = outputChanceBonus;
    }

    private long target(long total, int step) {
        // Split before multiplying so large particle totals cannot overflow.
        return total / duration * step + ((total % duration) * step + duration - 1L) / duration;
    }

    public long getNextA() {
        return isComplete() ? 0 : target(totalA, progress + 1) - target(totalA, progress);
    }

    public long getNextB() {
        return isComplete() ? 0 : target(totalB, progress + 1) - target(totalB, progress);
    }

    public long getRemainingA() {
        return totalA - target(totalA, progress);
    }

    public long getRemainingB() {
        return totalB - target(totalB, progress);
    }

    public boolean isComplete() {
        return progress >= duration;
    }

    /** Records one tick of insufficient input and returns whether the grace period has expired. */
    public boolean tickInputWait(State reason) {
        state = reason;
        return ++inputWaitTicks > MAX_INPUT_WAIT_TICKS;
    }

    public boolean advance(BeamParticleStorage storage) {
        if (isComplete() || !storage.extract(particleA, getNextA(), particleB, getNextB())) return false;
        inputWaitTicks = 0;
        progress++;
        state = isComplete() ? State.OUTPUT_BLOCKED : State.RUNNING;
        return true;
    }

    public boolean hasPendingOutputs() {
        for (ItemStack output : itemOutputs) if (output != null && output.stackSize > 0) return true;
        for (FluidStack output : fluidOutputs) if (output != null && output.amount > 0) return true;
        return false;
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Parallel", parallel);
        tag.setInteger("Duration", duration);
        tag.setInteger("Progress", progress);
        tag.setInteger("InputWaitTicks", inputWaitTicks);
        tag.setInteger("VoltageTier", voltageTier);
        tag.setLong("Energy", energyPerTick);
        tag.setLong("Computation", computationPerSecond);
        tag.setInteger("ParticleA", particleA);
        tag.setInteger("ParticleB", particleB);
        tag.setLong("TotalA", totalA);
        tag.setLong("TotalB", totalB);
        if (outputChanceBonus != null) RecipeOutputChance.writeWaila(tag, outputChanceBonus);
        NBTTagList items = new NBTTagList();
        for (ItemStack output : itemOutputs) {
            if (output == null || output.stackSize <= 0) continue;
            NBTTagCompound item = new NBTTagCompound();
            output.writeToNBT(item);
            item.setInteger("PendingAmount", output.stackSize);
            items.appendTag(item);
        }
        tag.setTag("Items", items);
        NBTTagList fluids = new NBTTagList();
        for (FluidStack output : fluidOutputs) {
            if (output == null || output.amount <= 0) continue;
            fluids.appendTag(output.writeToNBT(new NBTTagCompound()));
        }
        tag.setTag("Fluids", fluids);
        return tag;
    }

    public static @Nullable ZetaBeamSynthesisTask readFromNBT(NBTTagCompound tag) {
        int parallel = tag.getInteger("Parallel");
        int duration = tag.getInteger("Duration");
        int progress = tag.getInteger("Progress");
        int tier = tag.getInteger("VoltageTier");
        int particleA = tag.getInteger("ParticleA");
        int particleB = tag.getInteger("ParticleB");
        long energy = tag.getLong("Energy");
        long computation = tag.getLong("Computation");
        long totalA = tag.getLong("TotalA");
        long totalB = tag.getLong("TotalB");
        if (parallel <= 0 || duration <= 0
            || progress < 0
            || progress > duration
            || tier < 0
            || tier > 15
            || energy <= 0
            || computation <= 0
            || totalA < 0
            || totalB < 0
            || particleA < 0
            || particleA >= Particle.VALUES.length
            || particleB < 0
            || particleB >= Particle.VALUES.length) return null;
        List<ItemStack> items = new ArrayList<>();
        NBTTagList itemTags = tag.getTagList("Items", 10);
        for (int index = 0; index < itemTags.tagCount(); index++) {
            NBTTagCompound itemTag = itemTags.getCompoundTagAt(index);
            ItemStack item = ItemStack.loadItemStackFromNBT(itemTag);
            if (item == null) return null;
            item.stackSize = itemTag.getInteger("PendingAmount");
            if (item.stackSize > 0) items.add(item);
        }
        List<FluidStack> fluids = new ArrayList<>();
        NBTTagList fluidTags = tag.getTagList("Fluids", 10);
        for (int index = 0; index < fluidTags.tagCount(); index++) {
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(fluidTags.getCompoundTagAt(index));
            if (fluid == null) return null;
            if (fluid.amount > 0) fluids.add(fluid);
        }
        ZetaBeamSynthesisTask task = new ZetaBeamSynthesisTask(
            parallel,
            duration,
            tier,
            energy,
            computation,
            particleA,
            particleB,
            totalA,
            totalB,
            items.toArray(new ItemStack[0]),
            fluids.toArray(new FluidStack[0]),
            RecipeOutputChance.readWaila(tag));
        task.progress = progress;
        task.inputWaitTicks = Math.max(0, Math.min(MAX_INPUT_WAIT_TICKS, tag.getInteger("InputWaitTicks")));
        task.state = task.isComplete() ? State.OUTPUT_BLOCKED : State.PAUSED;
        return task;
    }
}
