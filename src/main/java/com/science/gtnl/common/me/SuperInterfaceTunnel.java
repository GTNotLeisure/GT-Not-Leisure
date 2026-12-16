package com.science.gtnl.common.me;

import java.util.List;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.utils.enums.GTNLItemList;

public record SuperInterfaceTunnel(GTNLItemList tunnel, List<GTNLItemList> triggers) {

    public static final List<SuperInterfaceTunnel> VARIANTS = List.of(
        new SuperInterfaceTunnel(
            GTNLItemList.PartP2PSuperInterface,
            List.of(GTNLItemList.SuperInterface, GTNLItemList.PartSuperInterface)),
        new SuperInterfaceTunnel(
            GTNLItemList.PartP2PSuperDualInterface,
            List.of(GTNLItemList.SuperDualInterface, GTNLItemList.PartSuperDualInterface)));

    public SuperInterfaceTunnel {
        triggers = List.copyOf(triggers);
    }

    public static @Nullable ItemStack resolve(ItemStack held, @Nullable ItemStack fallback) {
        for (var variant : VARIANTS) {
            for (var trigger : variant.triggers) {
                if (held.isItemEqual(trigger.get(1))) return variant.tunnel.get(1);
            }
        }
        return fallback;
    }
}
