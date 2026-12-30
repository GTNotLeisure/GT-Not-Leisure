package com.science.gtnl.mixins.late.appliedEnergistics;

import java.util.Iterator;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.google.common.collect.Iterators;
import com.science.gtnl.common.me.MEItemView;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.ItemList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

@Mixin(value = ItemList.class, remap = false)
public abstract class MixinItemList implements MEItemView {

    @Shadow
    @Final
    private ObjectOpenHashSet<IAEItemStack> setRecords;

    @Override
    public Iterator<IAEItemStack> gtnl$readOnlyIterator() {
        // AE snapshots the set to support nested removals. Leave cleanup to its regular iterator.
        return Iterators.filter(setRecords.iterator(), IAEItemStack::isMeaningful);
    }
}
