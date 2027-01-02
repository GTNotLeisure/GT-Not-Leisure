package com.science.gtnl.client.wireless;

import static com.science.gtnl.common.wireless.WirelessCardActions.RENAME_CLUSTER;
import static com.science.gtnl.common.wireless.WirelessCardActions.RENAME_DEVICE;
import static com.science.gtnl.common.wireless.WirelessCardActions.RENAME_GROUP;
import static com.science.gtnl.common.wireless.WirelessCardActions.TOGGLE_MACHINE_PAUSE;
import static com.science.gtnl.common.wireless.WirelessCardActions.TOGGLE_PAUSE;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.science.gtnl.common.me.InterfaceNameLocalization;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class WirelessCardGroup {

    public record Entrance(String position, int usedChannels) {}

    public record Target(int action, long id) {}

    public final String key, kindKey, sortKey, amount;
    public final String ownName, editText, kindName, location, place, position, energy;
    public final int dimension, online, affected;
    public final long machineId, targetId;
    public final boolean machine, gregtech, varied, paused;
    public final ItemStack icon, kindIcon;
    public final WirelessCardStatus status;
    public final ObjectList<WirelessCardPart> parts = new ObjectArrayList<>();
    public final ObjectList<Entrance> entrances = new ObjectArrayList<>();
    public final Target rename;
    public int rank;
    public boolean favorite, found;
    private final String searchText;

    public WirelessCardGroup(NBTTagCompound row, NBTTagCompound dimensions) {
        key = row.getString("key");
        sortKey = row.getString("sortKey");
        dimension = row.getInteger("dimension");
        machine = row.getBoolean("group");
        gregtech = machine || row.getBoolean("shared");
        paused = row.getBoolean("paused");
        machineId = row.getLong("machineId");
        icon = icon(row, "icon");
        ItemStack type = icon(row, "typeIcon");
        kindIcon = type == null ? icon : type;
        String iconName = iconName(icon, row.getString("serverIconName"));
        String typeName = type == null ? iconName : type.getDisplayName();
        kindName = row.getBoolean("shared") ? WirelessCardGui.tr("shared", typeName) : typeName;
        String typeKey = row.getString("typeKey");
        kindKey = dimension + ":" + (gregtech && !typeKey.isEmpty() ? typeKey : iconKey());
        ownName = row.getString("name");
        editText = machine || row.getBoolean("singleDevice") ? ownName : row.getString("clusterTitle");
        energy = energy(row.getIntArray("energyHatches"));

        StringBuilder labels = new StringBuilder();
        WirelessCardStatus worst = WirelessCardStatus.ONLINE;
        long target = row.getLong("targetId");
        NBTTagList children = row.getTagList("children", NBT.TAG_COMPOUND);
        if (!machine) worst = readCluster(row, dimensions, labels);
        for (int i = 0; i < children.tagCount(); i++) {
            NBTTagCompound child = children.getCompoundTagAt(i);
            if (i == 0) target = child.getLong("targetId");
            WirelessCardStatus state = readCluster(child, dimensions, labels);
            if (state.worseThan(worst)) worst = state;
        }
        targetId = target;
        int reached = 0, hit = 0;
        boolean differs = machine;
        for (WirelessCardPart part : parts) {
            if (part.status == WirelessCardStatus.ONLINE) reached++;
            if (part.status.worseThan(worst)) worst = part.status;
            differs |= part.varied;
        }
        for (WirelessCardPart part : parts) if (part.status == worst) hit++;
        status = worst;
        online = reached;
        affected = hit == 0 ? parts.size() : hit;
        amount = Integer.toString(affected);
        varied = differs && !parts.isEmpty();
        rename = renameTarget(row);
        WirelessCardPart only = single();
        location = only == null ? row.getString("position") : only.location;
        place = coordinates(location);
        position = position(dimension, location, dimensions);
        searchText = WirelessCardPart.searchText(ownName, kindName, iconName, location, labels.toString());
    }

    private WirelessCardStatus readCluster(NBTTagCompound row, NBTTagCompound dimensions, StringBuilder labels) {
        WirelessCardStatus state = WirelessCardStatus.ofCluster(row);
        NBTTagList devices = row.getTagList("displayDevices", NBT.TAG_COMPOUND);
        for (int i = 0; i < devices.tagCount(); i++)
            parts.add(new WirelessCardPart(this, parts.size(), devices.getCompoundTagAt(i), state, dimensions));
        NBTTagList reached = row.getTagList("entranceList", NBT.TAG_COMPOUND);
        for (int i = 0; i < reached.tagCount(); i++) {
            NBTTagCompound entrance = reached.getCompoundTagAt(i);
            String place = position(entrance.getInteger("dimension"), entrance.getString("position"), dimensions);
            entrances.add(new Entrance(place, entrance.getInteger("usedChannels")));
        }
        labels.append(row.getString("name"))
            .append('\n');
        NBTTagList customNames = row.getTagList("customNames", NBT.TAG_STRING);
        for (int i = 0; i < customNames.tagCount(); i++) labels.append(customNames.getStringTagAt(i))
            .append('\n');
        NBTTagList names = row.getTagList("searchLabels", NBT.TAG_COMPOUND);
        for (int i = 0; i < names.tagCount(); i++) {
            NBTTagCompound label = names.getCompoundTagAt(i);
            labels.append(label.getString("customName"))
                .append('\n')
                .append(label.getString("serverName"))
                .append('\n')
                .append(
                    InterfaceNameLocalization
                        .localizeName(label.getString("rawName"), label.getString("suffix"), icon(label, "icon")))
                .append('\n');
        }
        return state;
    }

    private Target renameTarget(NBTTagCompound row) {
        if (machine) return row.getBoolean("titleable") ? new Target(RENAME_GROUP, machineId) : null;
        WirelessCardPart only = single();
        if (only != null) return only.renameable ? new Target(RENAME_DEVICE, only.targetId) : null;
        return row.getBoolean("titleable") ? new Target(RENAME_CLUSTER, targetId) : null;
    }

    private String iconKey() {
        return kindIcon == null ? key
            : "ICON:" + Item.getIdFromItem(kindIcon.getItem()) + ":" + kindIcon.getItemDamage();
    }

    public static ItemStack icon(NBTTagCompound data, String key) {
        return data.hasKey(key, NBT.TAG_COMPOUND) ? ItemStack.loadItemStackFromNBT(data.getCompoundTag(key)) : null;
    }

    public static String iconName(ItemStack icon, String serverName) {
        return icon == null ? serverName : icon.getDisplayName();
    }

    public static String coordinates(String position) {
        int start = position.indexOf("  "), end = position.indexOf(" / ");
        return position.substring(start < 0 ? 0 : start + 2, end < 0 ? position.length() : end);
    }

    public static String position(int dimension, String location, NBTTagCompound dimensions) {
        String name = dimensions.getString(Integer.toString(dimension));
        int start = location.indexOf("  ");
        return (name.isEmpty() ? "D" + dimension : name) + " · " + location.substring(start < 0 ? 0 : start + 2);
    }

    private static String energy(int[] hatches) {
        StringBuilder text = new StringBuilder();
        for (int tier = hatches.length - 1; tier >= 0; tier--) {
            if (hatches[tier] == 0) continue;
            if (text.length() > 0) text.append(' ');
            text.append(GTValues.TIER_COLORS[tier])
                .append(GTValues.VN[tier])
                .append('×')
                .append(hatches[tier]);
        }
        return text.toString();
    }

    public WirelessCardPart single() {
        return !machine && parts.size() == 1 ? parts.get(0) : null;
    }

    public String title(int mode) {
        if (!ownName.isEmpty()) return ownName;
        WirelessCardPart only = single();
        if (only == null || !only.varied) return "";
        String label = only.label(mode);
        return label.equals(kindName) ? "" : label;
    }

    public boolean listsParts() {
        return varied || parts.size() > 1;
    }

    public long highlightTarget() {
        return machine ? machineId : targetId;
    }

    public Target pause() {
        return machine ? new Target(TOGGLE_MACHINE_PAUSE, machineId) : new Target(TOGGLE_PAUSE, targetId);
    }

    public boolean allPaused() {
        return status == WirelessCardStatus.PAUSED || paused;
    }

    public boolean namesMatch(WirelessCardSearch search) {
        return search.matches(searchText);
    }
}
