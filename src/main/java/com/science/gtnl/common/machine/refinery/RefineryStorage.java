package com.science.gtnl.common.machine.refinery;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTUtility.ItemId;

public class RefineryStorage {

    private final Map<ItemId, Integer> free = new LinkedHashMap<>();
    private final Map<ItemId, Long> returning = new LinkedHashMap<>();
    private final Map<ItemId, Long> fractions = new LinkedHashMap<>();
    private final Set<ItemId> marked = new HashSet<>();
    private boolean whitelist;
    private boolean changed = true;
    private boolean markersDirty = true;
    private List<MachineOutput<ItemStack>> view;
    private final ItemStackHandler filter = new ItemStackHandler(RefineryProcess.FILTER_SIZE) {

        @Override
        public void onContentsChanged(int slot) {
            markersDirty = true;
        }
    };

    public ItemStackHandler filter() {
        return filter;
    }

    public boolean whitelist() {
        return whitelist;
    }

    public void setWhitelist(boolean value) {
        whitelist = value;
        changed = true;
    }

    public boolean accepts(ItemId key) {
        return marked.contains(key) == whitelist;
    }

    public boolean changed() {
        return changed || markersDirty;
    }

    public boolean refresh(RefineryProcess process, long voltage) {
        if (!changed()) return false;
        if (markersDirty) {
            marked.clear();
            for (int i = 0; i < filter.getSlots(); i++) {
                var item = filter.getStackInSlot(i);
                if (item != null) marked.add(ItemId.create(item));
            }
            markersDirty = false;
        }
        changed = false;
        if (free.isEmpty()) return true;
        var routes = RefineryRoutes.get();
        var it = free.entrySet()
            .iterator();
        while (it.hasNext()) {
            var entry = it.next();
            ItemId key = entry.getKey();
            if (accepts(key) && routes.select(key, process, voltage, entry.getValue()) != null) continue;
            returning.merge(
                key,
                entry.getValue()
                    .longValue(),
                Math::addExact);
            it.remove();
        }
        view = null;
        return true;
    }

    public void settingsChanged() {
        changed = true;
    }

    public List<MachineOutput<ItemStack>> view() {
        if (view == null) view = free.entrySet()
            .stream()
            .map(
                e -> new MachineOutput<>(
                    e.getKey()
                        .getItemStack(),
                    e.getValue()))
            .toList();
        return view;
    }

    public void export() {
        free.forEach((key, count) -> returning.merge(key, count.longValue(), Math::addExact));
        free.clear();
        view = null;
    }

    public boolean returning() {
        return !returning.isEmpty();
    }

    public boolean deliver(MTEMultiBlockBase machine) {
        return RefineryJob.eject(machine, returning);
    }

    // An export awaiting a blocked bus still occupies its original buffer space.
    private boolean hasRoomForNewKind() {
        int kinds = free.size();
        if (kinds >= RefineryProcess.BUFFER_TYPES) return false;
        for (ItemId key : returning.keySet()) {
            if (!free.containsKey(key) && ++kinds >= RefineryProcess.BUFFER_TYPES) return false;
        }
        return true;
    }

    public long deposit(ItemId key, long quantity) {
        if (quantity <= 0) return 0;
        if (!accepts(key)) return quantity;
        int old = free(key);
        long due = returning.getOrDefault(key, 0L);
        if (old == 0 && due == 0 && !hasRoomForNewKind()) return quantity;
        int added = (int) Math.min(quantity, Math.max(0L, Integer.MAX_VALUE - old - due));
        if (added == 0) return quantity;
        free.put(key, old + added);
        if (old == 0) changed = true;
        view = null;
        return quantity - added;
    }

    public int free(ItemId key) {
        return free.getOrDefault(key, 0);
    }

    public Set<ItemId> keys() {
        return free.keySet();
    }

    public long fraction(ItemId key) {
        return fractions.getOrDefault(key, 0L);
    }

    public void commit(Map<ItemId, Long> borrowed, Map<ItemId, Long> carry) {
        for (var entry : borrowed.entrySet()) {
            long count = entry.getValue();
            if (count <= 0 || count > free(entry.getKey())) throw new IllegalStateException("Invalid buffer debit");
        }
        borrowed.forEach((key, n) -> {
            int left = free.get(key) - n.intValue();
            if (left == 0) free.remove(key);
            else free.put(key, left);
        });
        carry.forEach((key, n) -> {
            if (n == 0) fractions.remove(key);
            else fractions.put(key, n);
        });
        if (!borrowed.isEmpty()) view = null;
    }

    public void save(NBTTagCompound tag) {
        tag.setBoolean("Whitelist", whitelist);
        tag.setTag("Markers", filter.serializeNBT());
        tag.setTag("Free", RefineryJob.write(free, ItemId::writeToNBT));
        tag.setTag("Returning", RefineryJob.write(returning, ItemId::writeToNBT));
        tag.setTag("Fractions", RefineryJob.write(fractions, ItemId::writeToNBT));
    }

    public void load(NBTTagCompound tag) {
        whitelist = tag.getBoolean("Whitelist");
        if (tag.hasKey("Markers")) filter.deserializeNBT(tag.getCompoundTag("Markers"));
        free.clear();
        returning.clear();
        fractions.clear();
        RefineryJob.read(tag, "Free", ItemId::create)
            .forEach((key, n) -> free.put(key, Math.toIntExact(n)));
        returning.putAll(RefineryJob.read(tag, "Returning", ItemId::create));
        fractions.putAll(RefineryJob.read(tag, "Fractions", ItemId::create));
        view = null;
        changed = true;
        markersDirty = true;
    }
}
