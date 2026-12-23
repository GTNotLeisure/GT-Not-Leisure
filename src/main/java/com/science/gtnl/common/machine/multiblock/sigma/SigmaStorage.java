package com.science.gtnl.common.machine.multiblock.sigma;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import appeng.api.storage.data.IAEFluidStack;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.util.GTUtility;
import tectech.mechanics.boseEinsteinCondensate.CondensateList;

public class SigmaStorage {

    private final Runnable invalidate;
    private final CondensateList contents = new CondensateList();
    private final List<MTEHatch> inputs = new ArrayList<>();
    private long amount;
    private long capacity;
    private long drawPerTick;
    private boolean online;

    public SigmaStorage(Runnable invalidate) {
        this.invalidate = invalidate;
    }

    public List<MTEHatch> inputs() {
        return inputs;
    }

    public CondensateList contents() {
        return contents;
    }

    public long capacity() {
        return online ? capacity : 0;
    }

    public long drawPerTick() {
        return drawPerTick;
    }

    public long amount() {
        return amount;
    }

    public void load(NBTTagCompound tag) {
        contents.loadFromNBT(tag);
        recount();
    }

    private void recount() {
        amount = 0;
        for (long value : contents.values()) amount = GTUtility.addSafe(amount, value);
    }

    public void stop() {
        online = false;
        drawPerTick = 0;
        if (contents.isEmpty()) return;
        contents.clear();
        amount = 0;
        invalidate.run();
    }

    private static long rating(MTEHatch hatch) {
        return hatch.isValid() ? GTUtility.mulSafe(hatch.maxEUInput(), hatch.maxAmperesIn()) : 0;
    }

    public void tick(long tick, int litresPerEU) {
        long rated = 0;
        for (int i = 0; i < inputs.size(); i++) rated = GTUtility.addSafe(rated, rating(inputs.get(i)));
        capacity = GTUtility.mulSafe(rated, litresPerEU);
        if (capacity == 0) {
            stop();
            return;
        }
        // A lower calibration may leave excess stock. Apply normal decay instead of overdrawing the hatches.
        drawPerTick = amount == 0 ? 0 : Math.min(rated, 1 + (amount - 1) / litresPerEU);
        long demand = drawPerTick;
        for (int i = 0; demand > 0 && i < inputs.size(); i++) {
            MTEHatch hatch = inputs.get(i);
            long limit = Math.min(demand, rating(hatch));
            if (limit <= 0) continue;
            long stored = hatch.getEUVar();
            long draw = Math.min(limit, stored);
            if (draw <= 0) continue;
            hatch.setEUVar(stored - draw);
            demand -= draw;
        }
        if (demand > 0) {
            stop();
            return;
        }
        online = true;
        if (amount > capacity && tick % 20 == 0) {
            contents.replaceAll((fluid, value) -> value - 1 - (value - 1) / 10);
            if (contents.object2LongEntrySet()
                .removeIf(e -> e.getLongValue() == 0)) invalidate.run();
            recount();
        }
    }

    public void insert(IAEFluidStack stack) {
        if (!online || stack.getStackSize() <= 0) return;
        long accepted = Math.min(Long.MAX_VALUE - amount, stack.getStackSize());
        if (accepted <= 0) return;
        amount += accepted;
        stack.decStackSize(accepted);
        if (contents.addTo(stack.getFluid(), accepted) == 0) invalidate.run();
    }

    public boolean extract(IAEFluidStack stack) {
        if (!online || stack.getStackSize() <= 0) return false;
        long stored = contents.getLong(stack.getFluid());
        if (stored <= 0) return false;
        long used = Math.min(stored, stack.getStackSize());
        amount -= used;
        stack.decStackSize(used);
        if (stored == used) {
            contents.removeLong(stack.getFluid());
            invalidate.run();
        } else {
            contents.put(stack.getFluid(), stored - used);
        }
        return stack.getStackSize() == 0;
    }
}
