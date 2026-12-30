package com.science.gtnl.mixins.late.gregtech;

import static gregtech.common.tileentities.machines.MTEHatchInputBusME.SLOT_COUNT;

import java.util.Iterator;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.science.gtnl.common.me.MEItemView;

import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@Mixin(value = MTEHatchInputBusME.class, remap = false)
public abstract class MixinMTEHatchInputBusME {

    @WrapOperation(
        method = "refreshItemList",
        at = @At(value = "INVOKE", target = "Lappeng/api/storage/data/IItemList;iterator()Ljava/util/Iterator;"),
        require = 0)
    private Iterator<IAEItemStack> gtnl$stockingCandidates(IItemList<IAEItemStack> items,
        Operation<Iterator<IAEItemStack>> original) {
        var bus = (MTEHatchInputBusME) (Object) this;
        if (bus.getClass() != MTEHatchInputBusME.class || !(items instanceof MEItemView view) || items.isSorted()) {
            return original.call(items);
        }

        // GT reconfigures watchers on every slot write. Finish the live scan before those callbacks.
        int minimum = bus.getMinAutoPullStackSize();
        var candidates = new ObjectArrayList<IAEItemStack>(SLOT_COUNT);
        var iterator = view.gtnl$readOnlyIterator();
        while (candidates.size() < SLOT_COUNT && iterator.hasNext()) {
            var item = iterator.next();
            if (item.getStackSize() >= minimum) candidates.add(item);
        }
        return candidates.iterator();
    }
}
