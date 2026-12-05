package com.science.gtnl.common.item.items;

import net.minecraft.item.ItemStack;

import com.science.gtnl.common.part.PartSuperDualInterface;

public class ItemPartSuperDualInterface extends ItemInterfacePart<PartSuperDualInterface> {

    public ItemPartSuperDualInterface() {
        super(PartSuperDualInterface::new);
        setUnlocalizedName("gtnl.part_super_dual_interface");
    }

    @Override
    public PartSuperDualInterface createPartFromItemStack(ItemStack stack) {
        return super.createPartFromItemStack(stack);
    }
}
