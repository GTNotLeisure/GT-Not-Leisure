package com.science.gtnl.client.wireless;

import net.minecraft.item.ItemStack;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class WirelessCardKind {

    public final String key, name;
    public final ItemStack icon;
    public final boolean gregtech;
    public final ObjectList<WirelessCardGroup> groups = new ObjectArrayList<>();
    public final int[] counts = new int[WirelessCardStatus.COUNT];
    public int index;

    public WirelessCardKind(WirelessCardGroup first) {
        key = first.kindKey;
        name = first.kindName;
        icon = first.kindIcon;
        gregtech = first.gregtech;
    }

    public void add(WirelessCardGroup group) {
        groups.add(group);
        counts[group.status.ordinal()]++;
    }

    public int worst() {
        int worst = 0;
        while (worst < counts.length - 1 && counts[worst] == 0) worst++;
        return worst;
    }
}
