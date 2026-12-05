package com.science.gtnl.common.item.items;

import net.minecraft.item.ItemStack;

import com.science.gtnl.common.part.PartSuperInterface;

public class ItemPartSuperInterface extends ItemInterfacePart<PartSuperInterface> {

    public ItemPartSuperInterface() {
        super(PartSuperInterface::new);
        setUnlocalizedName("gtnl.part_super_interface");
    }

    @Override
    public PartSuperInterface createPartFromItemStack(ItemStack stack) {
        return super.createPartFromItemStack(stack);
    }
}
