package com.science.gtnl.utils.machine;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.jetbrains.annotations.NotNull;

import appeng.api.storage.data.IAEItemStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

// G is for group
public class ItemStackG {

    public ObjectArrayList<ItemStack> arr = new ObjectArrayList<>();

    public boolean isEmpty() {
        for (int i = 0; i < arr.size(); i++) {
            if (arr.get(i).stackSize > 0) return false;
        }
        return true;
    }

    public static ItemStackG neo(ItemStack is) {
        if (is == null) return null;
        return new ItemStackG(is);
    }

    private ItemStackG() {}

    private ItemStackG(ItemStack is) {
        if (is != null) is = is.copy();
        arr.add(is);
    }

    public ItemStack getZero() {
        return arr.get(0);
    }

    public NBTTagCompound writeToNBT(NBTTagCompound p_77955_1_) {

        arr.get(0)
            .writeToNBT(p_77955_1_);
        p_77955_1_.setInteger("ICount", arr.get(0).stackSize);

        NBTTagList lst = new NBTTagList();
        for (int i = 1; i < arr.size(); i++) {

            NBTTagCompound t = new NBTTagCompound();
            arr.get(i)
                .writeToNBT(t);
            t.setInteger("ICount", arr.get(i).stackSize);
            lst.appendTag(t);

        }

        p_77955_1_.setTag("therest", lst);

        return p_77955_1_;
    }

    public static ItemStackG readFromNBT(NBTTagCompound p_77963_1_) {

        ItemStack is = ItemStack.loadItemStackFromNBT(p_77963_1_);
        if (is == null) return null;
        is.stackSize = p_77963_1_.getInteger("ICount");
        ItemStackG to = neo(is);
        if (to != null) {

            if (p_77963_1_.hasKey("therest")) {

                NBTTagList lst = (NBTTagList) p_77963_1_.getTag("therest");
                for (int ix = 0; ix < lst.tagCount(); ix++) {
                    NBTTagCompound TAG = lst.getCompoundTagAt(ix);

                    ItemStack isX = ItemStack.loadItemStackFromNBT(TAG);
                    if (isX != null) {
                        isX.stackSize = TAG.getInteger("ICount");
                        to.arr.add(isX);
                    }

                }

            }

        }

        return to;

    }

    public long stackSize() {
        long total = 0;
        for (int i = 0; i < arr.size(); i++) total += arr.get(i).stackSize;
        return total;
    }

    public Item getItem() {

        return arr.get(0)
            .getItem();
    }

    public ItemStack getStack() {
        ItemStack ret = arr.get(0)
            .copy();
        ret.stackSize = (int) Math.min(stackSize(), Integer.MAX_VALUE);
        return ret;
    }

    public void stackSizeInc(int todo) {

        for (ItemStack is : arr) {
            int cando = Math.min(Integer.MAX_VALUE - is.stackSize, todo);
            todo -= cando;
            is.stackSize += cando;
            if (todo <= 0) return;
        }
        ItemStack i = arr.get(0)
            .copy();
        i.stackSize = todo;
        arr.add(i);

    }

    public static ItemStackG loadItemStackFromNBT(NBTTagCompound tag) {

        return readFromNBT(tag);
    }

    public ItemStack[] flat() {
        adjust();
        return arr.toArray(new ItemStack[arr.size()]);
    }

    public void stackSize(int i) {

        if (arr.size() > 1) arr.removeElements(1, arr.size());
        arr.get(0).stackSize = i;
    }

    public static ItemStackG setZero(ItemStackG itemStackG, ItemStack copyStackWithSize) {

        // return neo(copyStackWithSize);
        if (itemStackG == null) {
            return neo(copyStackWithSize);
        }
        if (copyStackWithSize == null) itemStackG.arr.get(0).stackSize = 0;

        else itemStackG.arr.get(0).stackSize = copyStackWithSize.stackSize;
        itemStackG.adjust();
        if (itemStackG.stackSize() <= 0) return null;
        return itemStackG;
    }

    public void adjust() {
        int size = arr.size();
        if (size < 2) return;

        // Keep the first stack as the ME extraction template even when everything was consumed.
        ItemStack target = arr.get(0);
        int kept = 1;
        for (int i = 1; i < size; i++) {
            ItemStack source = arr.get(i);
            if (source.stackSize <= 0) continue;
            if (target.stackSize < Integer.MAX_VALUE) {
                int moved = Math.min(Integer.MAX_VALUE - target.stackSize, source.stackSize);
                target.stackSize += moved;
                source.stackSize -= moved;
                if (source.stackSize == 0) continue;
            }
            if (kept != i) arr.set(kept, source);
            kept++;
            target = source;
        }
        if (kept < size) arr.removeElements(kept, size);
    }

    public static ItemStackG fromAE(@NotNull IAEItemStack possible, int intmaxs) {
        ItemStackG ret = new ItemStackG();

        long all = possible.getStackSize();
        all = Math.min(all, intmaxs * 1L * Integer.MAX_VALUE);

        long maxs = all / (1L * Integer.MAX_VALUE);
        long remain = all - maxs * Integer.MAX_VALUE;
        ret.arr.ensureCapacity((int) maxs + (remain > 0 ? 1 : 0));
        for (int i = 0; i < maxs; i++) {
            ItemStack is = possible.getItemStack();
            is.stackSize = Integer.MAX_VALUE;
            ret.arr.add(is);
        }
        if (remain > 0) {
            ItemStack is = possible.getItemStack();
            is.stackSize = (int) Math.min(remain, Integer.MAX_VALUE);
            ret.arr.add(is);
        }

        return ret;
    }

}
