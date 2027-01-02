package com.science.gtnl.client.wireless;

import java.util.Locale;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;

import com.science.gtnl.common.wireless.WirelessCardViewCodec;
import com.science.gtnl.common.wireless.remote.RemoteDeviceState;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardPart {

    public static final int AUTO = 0, SELF = 1, LINKED = 2;

    public final WirelessCardGroup group;
    public final int index, dimension;
    public final long targetId, displayId;
    public final WirelessCardStatus status;
    public final String name, selfName, location, position, place;
    public final RemoteDeviceState remote;
    public final boolean renameable, varied;
    public final int storedMode;
    public final String searchText;
    public boolean found;
    private final ItemStack self, linked, configuration;
    private final String linkedName, configurationName;

    public WirelessCardPart(WirelessCardGroup group, int index, NBTTagCompound data, WirelessCardStatus cluster,
        NBTTagCompound dimensions) {
        WirelessCardViewCodec.localizeInterfaceNames(data);
        this.group = group;
        this.index = index;
        targetId = data.getLong("targetId");
        displayId = data.getLong("displayId");
        status = WirelessCardStatus.ofDevice(cluster, data.getString("deviceState"));
        name = data.getString("name");
        location = data.getString("position");
        place = WirelessCardGroup.coordinates(location);
        remote = RemoteDeviceState.byKey(data.getString("remote"));
        dimension = data.getInteger("dimension");
        position = WirelessCardGroup.position(dimension, location, dimensions);
        renameable = data.getBoolean("renameable");
        storedMode = data.getInteger("displayMode");
        self = WirelessCardGroup.icon(data, "icon");
        linked = WirelessCardGroup.icon(data, "linkedIcon");
        configuration = WirelessCardGroup.icon(data, "configurationIcon");
        varied = linked != null || configuration != null;
        selfName = WirelessCardGroup.iconName(self, data.getString("serverIconName"));
        linkedName = data.getString("linkedLabel");
        configurationName = data.getString("configurationLabel");
        searchText = searchText(
            name,
            selfName,
            data.getString("serverIconName"),
            linkedName,
            configurationName,
            linked == null ? "" : linked.getDisplayName(),
            configuration == null ? "" : configuration.getDisplayName(),
            location);
    }

    public static String searchText(String... texts) {
        StringBuilder joined = new StringBuilder();
        for (String text : texts) if (!text.isEmpty()) joined.append(text)
            .append('\n');
        return EnumChatFormatting.getTextWithoutFormattingCodes(joined.toString())
            .toLowerCase(Locale.ROOT);
    }

    public ItemStack icon(int mode) {
        if (mode == AUTO && configuration != null) return configuration;
        return mode != SELF && linked != null ? linked : self;
    }

    public String label(int mode) {
        if (!name.isEmpty()) return name;
        if (mode == AUTO && configuration != null && !configurationName.isEmpty()) return configurationName;
        return mode != SELF && linked != null && !linkedName.isEmpty() ? linkedName : selfName;
    }
}
