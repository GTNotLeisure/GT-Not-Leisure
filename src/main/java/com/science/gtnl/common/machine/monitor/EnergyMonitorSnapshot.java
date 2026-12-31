package com.science.gtnl.common.machine.monitor;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.cleanroommc.modularui.utils.item.INBTSerializable;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;

public class EnergyMonitorSnapshot implements INBTSerializable<NBTTagCompound> {

    @Getter
    private List<EnergyMonitorRowSnapshot> rows;
    @Getter
    private BigInteger wiredStored;
    @Getter
    private BigInteger wiredCapacity;
    @Getter
    private BigInteger wirelessStored;
    @Getter
    private int displayLimit = Integer.MAX_VALUE;
    private BigInteger hiddenWiredEut = BigInteger.ZERO;
    private BigInteger hiddenWirelessEut = BigInteger.ZERO;

    public EnergyMonitorSnapshot(List<EnergyMonitorRowSnapshot> rows, BigInteger wiredStored, BigInteger wiredCapacity,
        BigInteger wirelessStored) {
        this.rows = copyRows(rows);
        this.wiredStored = wiredStored == null ? BigInteger.ZERO : wiredStored;
        this.wiredCapacity = wiredCapacity == null ? BigInteger.ZERO : wiredCapacity;
        this.wirelessStored = wirelessStored == null ? BigInteger.ZERO : wirelessStored;
    }

    public static EnergyMonitorSnapshot empty() {
        return new EnergyMonitorSnapshot(Collections.emptyList(), BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO);
    }

    public EnergyMonitorSnapshot copy() {
        var copy = new EnergyMonitorSnapshot(rows, wiredStored, wiredCapacity, wirelessStored);
        copy.displayLimit = displayLimit;
        copy.hiddenWiredEut = hiddenWiredEut;
        copy.hiddenWirelessEut = hiddenWirelessEut;
        return copy;
    }

    /**
     * Keep the sorted prefix for each filter and one extra row for the scroll hint. The prefix
     * for the combined view is contained in their union. Hidden rates still count toward totals.
     */
    public EnergyMonitorSnapshot forDisplay(int visible) {
        int wired = 0;
        int wireless = 0;
        var display = new EnergyMonitorSnapshot(null, wiredStored, wiredCapacity, wirelessStored);
        display.hiddenWiredEut = hiddenWiredEut;
        display.hiddenWirelessEut = hiddenWirelessEut;
        display.rows = new ObjectArrayList<>();
        for (var row : rows) {
            boolean remote = row.isWireless();
            int index = remote ? wireless++ : wired++;
            if (index <= visible) display.rows.add(row.copy());
            else if (remote) display.hiddenWirelessEut = display.hiddenWirelessEut.add(row.getEut());
            else display.hiddenWiredEut = display.hiddenWiredEut.add(row.getEut());
        }
        // Until a larger page arrives, a combined view must not show out-of-order rows from the other filter.
        display.displayLimit = display.rows.size() < rows.size() ? Math.min(displayLimit, visible) : displayLimit;
        return display;
    }

    public BigInteger statisticsTotal(EnergyMonitorMode mode) {
        BigInteger hidden = switch (mode) {
            case WIRED -> hiddenWiredEut;
            case WIRELESS -> hiddenWirelessEut;
            case ALL -> hiddenWiredEut.add(hiddenWirelessEut);
        };
        return hidden.add(EnergyMonitorCollector.calculateStatisticsTotal(rows, mode));
    }

    public boolean sameAs(EnergyMonitorSnapshot other) {
        return this == other || other != null && wiredStored.equals(other.wiredStored)
            && wiredCapacity.equals(other.wiredCapacity)
            && wirelessStored.equals(other.wirelessStored)
            && hiddenWiredEut.equals(other.hiddenWiredEut)
            && hiddenWirelessEut.equals(other.hiddenWirelessEut)
            && sameRows(other);
    }

    public boolean sameRows(EnergyMonitorSnapshot other) {
        if (other == null || displayLimit != other.displayLimit || rows.size() != other.rows.size()) return false;
        for (int index = 0; index < rows.size(); index++) {
            if (!rows.get(index)
                .sameAs(other.rows.get(index))) {
                return false;
            }
        }
        return true;
    }

    public void setRows(List<EnergyMonitorRowSnapshot> rows) {
        this.rows = copyRows(rows);
        displayLimit = Integer.MAX_VALUE;
        hiddenWiredEut = BigInteger.ZERO;
        hiddenWirelessEut = BigInteger.ZERO;
    }

    private static List<EnergyMonitorRowSnapshot> copyRows(List<EnergyMonitorRowSnapshot> rows) {
        if (rows == null) return Collections.emptyList();
        var copy = new ObjectArrayList<EnergyMonitorRowSnapshot>(rows.size());
        for (var row : rows) copy.add(row.copy());
        return copy;
    }

    public void setWiredStored(BigInteger wiredStored) {
        this.wiredStored = wiredStored == null ? BigInteger.ZERO : wiredStored;
    }

    public void setWiredCapacity(BigInteger wiredCapacity) {
        this.wiredCapacity = wiredCapacity == null ? BigInteger.ZERO : wiredCapacity;
    }

    public void setWirelessStored(BigInteger wirelessStored) {
        this.wirelessStored = wirelessStored == null ? BigInteger.ZERO : wirelessStored;
    }

    public NBTTagCompound serializeNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList rowList = new NBTTagList();
        for (EnergyMonitorRowSnapshot row : rows) {
            rowList.appendTag(row.serializeNBT());
        }
        tag.setTag("rows", rowList);
        tag.setString("wiredStored", wiredStored.toString());
        tag.setString("wiredCapacity", wiredCapacity.toString());
        tag.setString("wirelessStored", wirelessStored.toString());
        if (displayLimit != Integer.MAX_VALUE) tag.setInteger("displayLimit", displayLimit);
        if (hiddenWiredEut.signum() != 0) tag.setString("hiddenWiredEut", hiddenWiredEut.toString());
        if (hiddenWirelessEut.signum() != 0) tag.setString("hiddenWirelessEut", hiddenWirelessEut.toString());
        return tag;
    }

    public void deserializeNBT(NBTTagCompound tag) {
        if (tag == null) {
            setRows(Collections.emptyList());
            setWiredStored(BigInteger.ZERO);
            setWiredCapacity(BigInteger.ZERO);
            setWirelessStored(BigInteger.ZERO);
            return;
        }
        NBTTagList rowList = tag.getTagList("rows", 10);
        List<EnergyMonitorRowSnapshot> deserializedRows = new ObjectArrayList<>(rowList.tagCount());
        for (int index = 0; index < rowList.tagCount(); index++) {
            deserializedRows.add(EnergyMonitorRowSnapshot.fromNBT(rowList.getCompoundTagAt(index)));
        }
        rows = deserializedRows;
        displayLimit = tag.hasKey("displayLimit") ? tag.getInteger("displayLimit") : Integer.MAX_VALUE;
        hiddenWiredEut = parseBigInteger(tag.getString("hiddenWiredEut"));
        hiddenWirelessEut = parseBigInteger(tag.getString("hiddenWirelessEut"));
        setWiredStored(parseBigInteger(tag.getString("wiredStored")));
        setWiredCapacity(parseBigInteger(tag.getString("wiredCapacity")));
        setWirelessStored(parseBigInteger(tag.getString("wirelessStored")));
    }

    public static EnergyMonitorSnapshot fromNBT(NBTTagCompound tag) {
        EnergyMonitorSnapshot snapshot = EnergyMonitorSnapshot.empty();
        snapshot.deserializeNBT(tag == null ? new NBTTagCompound() : tag);
        return snapshot;
    }

    private static BigInteger parseBigInteger(String value) {
        if (value == null || value.isEmpty()) {
            return BigInteger.ZERO;
        }
        try {
            return new BigInteger(value);
        } catch (NumberFormatException ignored) {
            return BigInteger.ZERO;
        }
    }
}
