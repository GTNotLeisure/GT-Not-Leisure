package com.science.gtnl.utils.recipes;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;

import java.math.BigInteger;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.GTRecipe;

public class WirelessRecipeBatch {

    private record Run(long eut, int ticks, int remainingOutputs) {}

    private Map<GTRecipe, Run> runs;
    private GTNLParallelHelper helper;
    private int duration;
    private BigInteger cost = BigInteger.ZERO;
    private ItemStack[] items;
    private FluidStack[] fluids;
    private MachineOutput.Batch totals;

    public GTNLParallelHelper limit(GTNLParallelHelper helper, int remaining) {
        return limit(helper, remaining, false);
    }

    public GTNLParallelHelper limit(GTNLParallelHelper helper, int remaining, boolean automaticParallel) {
        // Automatic batching repeats the powered parallels over time. A manual setting caps the whole run.
        if (automaticParallel) helper.setMaxParallelPerTick(remaining);
        else helper.setMaxTotalParallel(remaining);

        // The output buses are unchanged between input inventories. Reserve their capacity only once.
        Run previous = runs == null ? null : runs.get(helper.recipe);
        if (previous != null) helper.setMaxTotalParallel(previous.remainingOutputs());
        this.helper = helper.aggregateOutputs();
        return helper;
    }

    public CheckRecipeResult start(UUID owner, GTRecipe recipe, long eut, int ticks) {
        // Fragments from separate input inventories share time only while they fit in one powered run.
        Run previous = runs == null ? null : runs.get(recipe);
        boolean batched = helper.getDurationMultiplierDouble() > 1;
        boolean concurrent = !batched && previous != null && previous.eut() <= helper.availableEUt - eut;
        int extraTicks = concurrent ? Math.max(0, ticks - previous.ticks()) : ticks;
        if (extraTicks > Integer.MAX_VALUE - duration) return CheckRecipeResultRegistry.DURATION_OVERFLOW;

        BigInteger payment = BigInteger.valueOf(eut);
        if (ticks != 1) payment = payment.multiply(BigInteger.valueOf(ticks));
        if (!addEUToGlobalEnergyMap(owner, payment.negate()))
            return CheckRecipeResultRegistry.insufficientStartupPower(payment);

        cost = cost.add(payment);
        duration += extraTicks;
        // A full run finishes the batch. Independent samples reset their history before the next run.
        if (reachedParallelLimit()) return CheckRecipeResultRegistry.SUCCESSFUL;
        if (runs == null) runs = new IdentityHashMap<>(2);
        long usedPower = concurrent ? previous.eut() + eut : eut;
        int elapsed = concurrent ? previous.ticks() + extraTicks : ticks;
        int space = helper.maxParallel - helper.getCurrentParallel();
        runs.put(recipe, new Run(batched ? 0 : usedPower, batched ? 0 : elapsed, space));
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    public void nextSample() {
        if (runs != null) runs.clear();
    }

    public boolean reachedParallelLimit() {
        return helper.getCurrentParallel() == helper.maxParallel;
    }

    public void collect(ProcessingLogic logic) {
        ItemStack[] nextItems = logic.getOutputItems();
        FluidStack[] nextFluids = logic.getOutputFluids();
        // Only merge a run after its input and energy transactions have succeeded.
        MachineOutput.Batch outputs = helper.getOutputBatch();
        if (totals == null && items == null && fluids == null) {
            if (outputs != null) totals = outputs.add(nextItems, nextFluids);
            else {
                items = nextItems;
                fluids = nextFluids;
            }
            return;
        }
        if (totals == null) totals = new MachineOutput.Batch().add(items, fluids);
        if (outputs != null) totals.add(outputs);
        totals.add(nextItems, nextFluids);
    }

    public ItemStack[] items() {
        return totals == null ? items : totals.itemStacks(1, 1);
    }

    public FluidStack[] fluids() {
        return totals == null ? fluids : totals.fluidStacks(1, 1);
    }

    public int duration() {
        return duration;
    }

    public BigInteger cost() {
        return cost;
    }
}
