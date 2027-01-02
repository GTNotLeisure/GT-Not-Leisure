package com.science.gtnl.client.wireless;

import java.util.Comparator;

import com.science.gtnl.config.WirelessCardClientConfig.Order;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class WirelessCardDimension {

    public static final Comparator<WirelessCardGroup> GROUP_ORDER = Comparator
        .comparing((WirelessCardGroup group) -> !group.favorite)
        .thenComparingInt(group -> group.rank)
        .thenComparing(group -> group.sortKey);

    public final int id;
    public final String name;
    public final int[] counts = new int[WirelessCardStatus.COUNT];
    public final ObjectList<WirelessCardKind> gregtech = new ObjectArrayList<>(),
        appliedEnergistics = new ObjectArrayList<>();
    public int groups;
    private final Object2ObjectLinkedOpenHashMap<String, WirelessCardKind> kinds = new Object2ObjectLinkedOpenHashMap<>();

    public WirelessCardDimension(int id, String name) {
        this.id = id;
        this.name = name.isEmpty() ? "D" + id : name;
    }

    public void add(WirelessCardGroup group) {
        WirelessCardKind kind = kinds.get(group.kindKey);
        if (kind == null) {
            kind = new WirelessCardKind(group);
            kinds.put(group.kindKey, kind);
            half(kind.gregtech).add(kind);
        }
        kind.add(group);
        counts[group.status.ordinal()]++;
        groups++;
    }

    public void sort(Order order) {
        Comparator<WirelessCardKind> count = Comparator.comparingInt(kind -> -kind.groups.size());
        Comparator<WirelessCardKind> name = Comparator.comparing(kind -> kind.name, String.CASE_INSENSITIVE_ORDER);
        Comparator<WirelessCardKind> chosen = switch (order) {
            case TROUBLE -> Comparator.comparingInt(WirelessCardKind::worst)
                .thenComparing(count)
                .thenComparing(name);
            case COUNT -> count.thenComparing(name);
            case NAME -> name.thenComparing(count);
        };
        gregtech.sort(chosen);
        appliedEnergistics.sort(chosen);
        int index = 0;
        for (WirelessCardKind kind : gregtech) kind.index = index++;
        for (WirelessCardKind kind : appliedEnergistics) kind.index = index++;
        for (WirelessCardKind kind : kinds.values()) kind.groups.sort(GROUP_ORDER);
    }

    public ObjectList<WirelessCardKind> half(boolean machines) {
        return machines ? gregtech : appliedEnergistics;
    }

    public WirelessCardKind kind(String key) {
        return kinds.get(key);
    }

    public int kindCount() {
        return kinds.size();
    }
}
