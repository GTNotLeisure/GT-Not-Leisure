package com.science.gtnl.client.wireless;

import java.util.Locale;

import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public enum WirelessCardStatus {

    NO_CHANNEL(0xFFE2483D),
    CONFLICT(0xFFE88A2C),
    TOO_LARGE(0xFFB064D8),
    WAITING(0xFF4DA3F0),
    PAUSED(0xFFE8C84A),
    ONLINE(0xFF3FBF5F);

    private static final WirelessCardStatus[] VALUES = values();
    public static final int COUNT = VALUES.length;

    public final int lamp;
    private final String key;

    WirelessCardStatus(int lamp) {
        this.lamp = lamp;
        key = name().toLowerCase(Locale.ROOT);
    }

    public static WirelessCardStatus at(int index) {
        return VALUES[index];
    }

    public static WirelessCardStatus shownAt(int place) {
        return place == 0 ? ONLINE : VALUES[place - 1];
    }

    public static WirelessCardStatus ofCluster(NBTTagCompound row) {
        WirelessCardStatus status = of(row.getString("state"));
        return status == ONLINE && !row.getBoolean("stable") ? WAITING : status;
    }

    public static WirelessCardStatus of(String state) {
        return switch (state) {
            case "missing" -> NO_CHANNEL;
            case "conflict" -> CONFLICT;
            case "limited" -> TOO_LARGE;
            case "paused" -> PAUSED;
            case "waiting", "offline" -> WAITING;
            default -> ONLINE;
        };
    }

    public static WirelessCardStatus ofDevice(WirelessCardStatus cluster, String state) {
        return cluster == ONLINE ? of(state) : cluster;
    }

    public boolean worseThan(WirelessCardStatus other) {
        return compareTo(other) < 0;
    }

    public String label() {
        return WirelessCardGui.tr("status." + key);
    }

    public String langKey(String part) {
        return "status." + key + "." + part;
    }
}
