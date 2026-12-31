package com.science.gtnl.utils.machine;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.FluidTankInfo;

import org.jetbrains.annotations.NotNull;

import appeng.api.storage.data.IAEFluidStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class FluidTankG {

    public ObjectArrayList<FluidStack> arr = new ObjectArrayList<>();

    public boolean isEmpty() {
        for (int i = 0; i < arr.size(); i++) {
            if (arr.get(i).amount > 0) return false;
        }
        return true;
    }

    public long getFluidAmount() {
        long total = 0;
        for (int i = 0; i < arr.size(); i++) total += arr.get(i).amount;
        return total;
    }

    /**
     * return value is readonly!!!!
     */
    public FluidStack getFluid() {
        if (!arr.isEmpty()) {
            FluidStack f = arr.get(0)
                .copy();
            f.amount = (int) Math.min(getFluidAmount(), Integer.MAX_VALUE);
            if (f.amount <= 0) return null;
            return f;
        }
        return null;
    }

    public void setFluid(FluidStack object) {
        arr.clear();
        if (object != null) arr.add(object);

    }

    public NBTBase writeToNBT(NBTTagCompound nbtTagCompound) {
        if (!arr.isEmpty()) {
            FluidTank tk = new FluidTank(0);
            tk.setFluid(arr.get(0));
            tk.writeToNBT(nbtTagCompound);
        }
        NBTTagList lst = new NBTTagList();
        for (int i = 1; i < arr.size(); i++) {

            NBTTagCompound t = new NBTTagCompound();
            arr.get(i)
                .writeToNBT(t);
            // t.setInteger("ICount", arr.get(i).stackSize);
            lst.appendTag(t);

        }

        nbtTagCompound.setTag("therest", lst);

        return nbtTagCompound;
    }

    public void readFromNBT(NBTTagCompound compoundTag) {
        arr.clear();
        FluidTank tk = new FluidTank(0);
        tk.readFromNBT(compoundTag);
        if (tk.getFluidAmount() > 0) arr.add(tk.getFluid());
        if (compoundTag.hasKey("therest")) {

            NBTTagList lst = (NBTTagList) compoundTag.getTag("therest");
            for (int ix = 0; ix < lst.tagCount(); ix++) {
                NBTTagCompound TAG = lst.getCompoundTagAt(ix);

                FluidStack isX = FluidStack.loadFluidStackFromNBT(TAG);
                if (isX != null) {
                    arr.add(isX);
                }

            }

        }
    }

    public int fill(FluidStack resource, boolean doFill) {
        if (resource == null || resource.amount <= 0) return 0;
        if (!arr.isEmpty() && !arr.get(0)
            .isFluidEqual(resource)) return 0;
        if (!doFill) return resource.amount;

        int remaining = resource.amount;
        for (FluidStack stack : arr) {
            int moved = Math.min(Integer.MAX_VALUE - stack.amount, remaining);
            stack.amount += moved;
            remaining -= moved;
            if (remaining == 0) return resource.amount;
        }
        FluidStack tail = resource.copy();
        tail.amount = remaining;
        arr.add(tail);
        return resource.amount;
    }

    public FluidStack drain(int maxDrain, boolean doDrain) {
        if (maxDrain <= 0 || arr.isEmpty()) return null;
        int remaining = maxDrain;
        for (FluidStack stack : arr) {
            int moved = Math.min(stack.amount, remaining);
            if (doDrain) stack.amount -= moved;
            remaining -= moved;
            if (remaining == 0) break;
        }
        if (remaining == maxDrain) return null;
        FluidStack drained = arr.get(0)
            .copy();
        drained.amount = maxDrain - remaining;
        if (doDrain) adjust();
        return drained;
    }

    public FluidTankInfo getInfo() {

        return new FluidTankInfo(getFluid(), Integer.MAX_VALUE);
    }

    public FluidStack[] flat() {
        adjust();
        return arr.toArray(new FluidStack[arr.size()]);
    }

    public void adjust() {
        int size = arr.size();
        if (size < 2) return;

        // Keep the first stack as the ME extraction template even when everything was consumed.
        FluidStack target = arr.get(0);
        int kept = 1;
        for (int i = 1; i < size; i++) {
            FluidStack source = arr.get(i);
            if (source.amount <= 0) continue;
            if (target.amount < Integer.MAX_VALUE) {
                int moved = Math.min(Integer.MAX_VALUE - target.amount, source.amount);
                target.amount += moved;
                source.amount -= moved;
                if (source.amount == 0) continue;
            }
            if (kept != i) arr.set(kept, source);
            kept++;
            target = source;
        }
        if (kept < size) arr.removeElements(kept, size);
    }

    public void fromAE(@NotNull IAEFluidStack possible, int intmaxs) {
        if (possible == null) {
            arr.clear();
            return;
        }

        long all = possible.getStackSize();
        all = Math.min(all, intmaxs * 1L * Integer.MAX_VALUE);

        long maxs = all / (1L * Integer.MAX_VALUE);
        long remain = all - maxs * Integer.MAX_VALUE;
        arr.ensureCapacity(arr.size() + (int) maxs + (remain > 0 ? 1 : 0));
        for (int i = 0; i < maxs; i++) {
            FluidStack is = possible.getFluidStack();
            is.amount = Integer.MAX_VALUE;
            arr.add(is);
        }
        if (remain > 0) {
            FluidStack is = possible.getFluidStack();
            is.amount = (int) Math.min(remain, Integer.MAX_VALUE);
            arr.add(is);
        }

    }

    public void amountAcc(long l) {
        if (l == 0) {
            return;
        }
        long todo = l;
        for (FluidStack is : arr) {
            long cando = Math.min(Integer.MAX_VALUE - is.amount, todo);
            todo -= cando;
            is.amount += (int) cando;
            if (todo <= 0) return;
        }
        while (todo > 0) {
            int t = (int) Math.min(Integer.MAX_VALUE, todo);
            todo -= t;
            FluidStack i = arr.get(0)
                .copy();
            i.amount = t;
            arr.add(i);
        }

    }

}
