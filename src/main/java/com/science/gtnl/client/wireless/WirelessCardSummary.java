package com.science.gtnl.client.wireless;

import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public record WirelessCardSummary(boolean received, boolean initializing, boolean grouped, boolean automatic,
    int visualMode, boolean bound, int devices, int online, int missing, boolean stable, int entrances,
    int entranceLimit, String source, String sourceLabel, boolean sourceLoaded, boolean sourceSplit, boolean channels,
    int capacity, int used, String planner) {

    private static final float NEARLY_FULL = 0.75F;

    public static WirelessCardSummary read(NBTTagCompound data) {
        return new WirelessCardSummary(
            data.hasKey("session"),
            data.getBoolean("initializing"),
            data.getBoolean("collapseTypes"),
            data.getBoolean("auto"),
            data.getInteger("visualMode"),
            data.getBoolean("bound"),
            data.getInteger("devices"),
            data.getInteger("online"),
            data.getInteger("missing"),
            data.getBoolean("stable"),
            data.getInteger("entrances"),
            data.getInteger("entranceLimit"),
            data.getString("source"),
            data.getString("sourceLabel"),
            data.getBoolean("sourceLoaded"),
            data.getBoolean("sourceSplit"),
            data.getBoolean("channels"),
            data.getInteger("capacity"),
            data.getInteger("used"),
            data.getString("planner"));
    }

    public int offline() {
        return Math.max(0, devices - online - missing);
    }

    public boolean usageKnown() {
        return stable && used >= 0 && capacity > 0;
    }

    public boolean nearlyFull() {
        return usageKnown() && used >= capacity * NEARLY_FULL;
    }

    public boolean full() {
        return usageKnown() && used >= capacity;
    }
}
