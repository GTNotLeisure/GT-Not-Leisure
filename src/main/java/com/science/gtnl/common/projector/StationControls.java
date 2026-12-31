package com.science.gtnl.common.projector;

import java.util.ArrayDeque;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.Constants;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.MachineSource;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

public class StationControls {

    public enum Action {
        PREVIOUS,
        NEXT,
        PAUSE,
        RESUME,
        CANCEL,
        NOTIFY,
        AUTO,
        USE,
        EXCLUDE,
        FAILOVER,
        MOVE
    }

    private static final int MAX_EVENTS = 64;
    private int priority = 1;
    private boolean suspended, silent, failover, exclude;
    private String cpu = "";
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private boolean clipped;
    private String stage = "";
    private long since, pauseUntil;
    private final NBTTagCompound times = new NBTTagCompound();

    int priority() {
        return priority;
    }

    boolean suspended() {
        return suspended;
    }

    boolean expired(long now) {
        return suspended && now >= pauseUntil;
    }

    boolean subscribed() {
        return !silent;
    }

    boolean failover() {
        return failover;
    }

    boolean filtered() {
        return !cpu.isEmpty();
    }

    boolean accepts(ICraftingCPU candidate) {
        return !filtered() || exclude != cpu.equals(identity(candidate));
    }

    // CPU iteration order and display names are not stable identifiers.
    static String identity(ICraftingCPU candidate) {
        if (!(candidate.getActionSource() instanceof MachineSource source)) return "";
        // Virtual processors are replaced after each job. Bind the policy to their persistent host.
        Object host = source.via;
        if (host instanceof IMetaTileEntity machine) host = machine.getBaseMetaTileEntity();
        if (!(host instanceof TileEntity tile) || tile.getWorldObj() == null) return "";
        return tile.getWorldObj().provider.dimensionId + "/" + tile.xCoord + "/" + tile.yCoord + "/" + tile.zCoord;
    }

    void resumeForReclaim() {
        suspended = false;
    }

    void change(Action action, String target) {
        switch (action) {
            case NEXT -> priority = (priority + 1) % 4;
            case PREVIOUS -> priority = (priority + 3) % 4;
            case PAUSE -> {
                suspended = true;
                pauseUntil = ProjectorOrders.worldTime() + ProjectorOrders.WAIT_TICKS;
            }
            case RESUME -> suspended = false;
            case NOTIFY -> silent = !silent;
            case FAILOVER -> failover = !failover;
            case AUTO, USE, EXCLUDE -> {
                cpu = action == Action.AUTO ? "" : target;
                exclude = action == Action.EXCLUDE;
            }
            default -> {}
        }
        String detail = switch (action) {
            case PREVIOUS, NEXT -> Integer.toString(priority);
            case USE, EXCLUDE -> cpu;
            case NOTIFY -> silent ? "off" : "on";
            case FAILOVER -> failover ? "on" : "off";
            default -> "";
        };
        event(action.name() + (detail.isEmpty() ? "" : " " + detail));
    }

    void event(String action) {
        append(ProjectorOrders.worldTime() + " " + action);
    }

    private void append(String entry) {
        if (log.size() == MAX_EVENTS) {
            log.removeFirst();
            clipped = true;
        }
        log.addLast(entry);
    }

    void stage(String next, long now) {
        if (stage.equals(next)) return;
        if (!stage.isEmpty()) times.setLong(stage, times.getLong(stage) + Math.max(0, now - since));
        // Submission and handover carry their own details, and the receipt records the final result.
        if (!stage.isEmpty() && switch (next) {
            case "CALCULATING", "WAITING", "BUILDING", "RECLAIMING", "station_wait", "station_su_wait", "station_short", "site_busy" -> true;
            default -> false;
        }) append(now + " STAGE " + next);
        stage = next;
        since = now;
    }

    void describe(NBTTagCompound row) {
        row.setInteger("Priority", priority);
        if (suspended) {
            row.setBoolean("Suspended", true);
            row.setLong("PauseUntil", pauseUntil);
        }
        if (silent) row.setBoolean("Silent", true);
        if (failover) row.setBoolean("Failover", true);
        if (filtered()) {
            row.setString("TargetCpu", cpu);
            row.setBoolean("Exclude", exclude);
        }
        if (clipped) row.setBoolean("EventsClipped", true);
        if (!log.isEmpty()) {
            NBTTagList entries = new NBTTagList();
            for (String item : log) entries.appendTag(new NBTTagString(item));
            row.setTag("Events", entries);
        }
        row.setTag("Times", times.copy());
        row.setString("Stage", stage);
        row.setLong("Since", since);
    }

    void read(NBTTagCompound tag) {
        if (tag.hasKey("Priority")) priority = tag.getInteger("Priority");
        suspended = tag.getBoolean("Suspended");
        pauseUntil = tag.getLong("PauseUntil");
        silent = tag.getBoolean("Silent");
        failover = tag.getBoolean("Failover");
        cpu = tag.getString("TargetCpu");
        exclude = tag.getBoolean("Exclude");
        stage = tag.getString("Stage");
        since = tag.getLong("Since");
        NBTTagCompound saved = tag.getCompoundTag("Times");
        for (String key : saved.func_150296_c()) times.setLong(key, saved.getLong(key));
        clipped = tag.getBoolean("EventsClipped");
        NBTTagList entries = tag.getTagList("Events", Constants.NBT.TAG_STRING);
        for (int i = 0; i < entries.tagCount(); i++) append(entries.getStringTagAt(i));
    }
}
