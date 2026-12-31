package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorStationGui.tr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.Constants;

import com.cleanroommc.modularui.widget.Widget;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

@SideOnly(Side.CLIENT)
public class StationView {

    private final Map<String, NBTTagCompound> players = new LinkedHashMap<>();
    private final List<NBTTagCompound> orders, history, cpus;
    private final Int2ObjectOpenHashMap<NBTTagCompound> assigned = new Int2ObjectOpenHashMap<>();
    private final NBTTagCompound data;
    private final Long2ObjectOpenHashMap<NBTTagCompound> tasks = new Long2ObjectOpenHashMap<>();

    public StationView(NBTTagCompound snapshot) {
        data = snapshot;
        orders = rows("Orders");
        history = rows("History");
        cpus = rows("Cpus");
        for (NBTTagCompound row : orders) {
            tasks.put(row.getLong("Task"), row);
            int cpu = row.getInteger("Cpu");
            if (cpu >= 0) assigned.put(cpu, row);
            players.put(row.getString("Owner"), row);
        }
        for (NBTTagCompound row : history) players.putIfAbsent(row.getString("Owner"), row);
    }

    private List<NBTTagCompound> rows(String key) {
        NBTTagList tags = data.getTagList(key, Constants.NBT.TAG_COMPOUND);
        List<NBTTagCompound> result = new ArrayList<>(tags.tagCount());
        for (int i = 0; i < tags.tagCount(); i++) result.add(tags.getCompoundTagAt(i));
        return result;
    }

    NBTTagCompound order(long task) {
        return tasks.get(task);
    }

    public List<NBTTagCompound> orders() {
        return orders;
    }

    public List<NBTTagCompound> history() {
        return history;
    }

    public List<NBTTagCompound> players() {
        return new ArrayList<>(players.values());
    }

    public List<NBTTagCompound> cpus() {
        return cpus;
    }

    List<NBTTagCompound> hosts() {
        return rows("Hosts");
    }

    int hostPage() {
        return data.getInteger("HostPage");
    }

    int hostPages() {
        return data.getInteger("HostPages");
    }

    public NBTTagCompound assigned(int index) {
        return assigned.get(index);
    }

    public String load() {
        return data.getInteger("CpuBusy") + " / " + data.getInteger("CpuTotal");
    }

    public static String name(NBTTagCompound row) {
        String name = row.getString("Name");
        return name.isEmpty() ? row.getString("Owner") : name;
    }

    public static Widget<?> player(NBTTagCompound row, int width) {
        // Servers without authentication can assign a UUID that differs from the client session UUID.
        UUID id = row.getBoolean("Self") ? Minecraft.getMinecraft().thePlayer.getUniqueID()
            : UUID.fromString(row.getString("Owner"));
        return StationWidgets.player(id, name(row), width);
    }

    public static Widget<?> machine(NBTTagCompound row, int width) {
        return StationWidgets.machine(row.getInteger("Machine"), width);
    }

    public static String number(NBTTagCompound row) {
        return "#" + Long.toUnsignedString(row.getLong("Task"));
    }

    public static String status(NBTTagCompound row) {
        return tr("status." + row.getString(row.hasKey("Result") ? "Result" : "Phase"));
    }

    public static String progress(NBTTagCompound row) {
        int progress = row.getInteger("Progress");
        return progress < 0 ? "" : progress + "%";
    }

    public static String duration(long ticks) {
        if (ticks < 0) return "—";
        long seconds = ticks / 20;
        int fraction = (int) (ticks % 20) * 5;
        String value = Long.toString(seconds);
        if (fraction != 0) {
            if (fraction % 10 == 0) value += "." + fraction / 10;
            else value += (fraction < 10 ? ".0" : ".") + fraction;
        }
        return value + " " + tr("log.seconds");
    }

    public static String coordinates(NBTTagCompound row) {
        return row.getInteger("X") + ", " + row.getInteger("Y") + ", " + row.getInteger("Z");
    }

    public static String reason(NBTTagCompound row) {
        if (row.hasKey("Message")) return IChatComponent.Serializer.func_150699_a(row.getString("Message"))
            .getUnformattedText();
        return row.hasKey("Reason") ? StatCollector.translateToLocal(row.getString("Reason")) : status(row);
    }

    public static boolean matches(NBTTagCompound row, String query) {
        if (query.isEmpty()) return true;
        String name = name(row).toLowerCase(Locale.ROOT);
        if (query.startsWith("@")) return name.equals(query.substring(1));
        if (name.contains(query) || number(row).contains(query)) return true;
        ItemStack stack = ProjectorMachines.stackOf(row.getInteger("Machine"));
        return stack != null && stack.getDisplayName()
            .toLowerCase(Locale.ROOT)
            .contains(query);
    }

    public static ProjectorPlan plan(NBTTagCompound row) {
        if (!row.hasKey("Plan")) return null;
        ProjectorPlan plan = new ProjectorPlan();
        plan.readFromNBT(row.getCompoundTag("Plan"));
        return plan.hasMachine() ? plan : null;
    }
}
