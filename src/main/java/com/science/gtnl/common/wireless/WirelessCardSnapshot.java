package com.science.gtnl.common.wireless;

import java.util.List;
import java.util.Objects;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import com.science.gtnl.common.wireless.WirelessChannelManager.Address;

import appeng.api.networking.IGridNode;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public class WirelessCardSnapshot {

    public static final int CHUNK_BYTES = 24 * 1024;

    private final NBTTagCompound payload;
    private final Object2ObjectMap<String, NBTTagCompound> rows;
    private final Long2ObjectMap<Device> targets;
    private final Long2ObjectMap<Device> devices;
    private final Long2ObjectMap<Machine> machines;
    final Long2ObjectMap<Address> displayAddresses;

    WirelessCardSnapshot(NBTTagCompound payload, Object2ObjectMap<String, NBTTagCompound> rows,
        Long2ObjectMap<Device> targets, Long2ObjectMap<Device> devices, Long2ObjectMap<Machine> machines,
        Long2ObjectMap<Address> displayAddresses) {
        this.payload = payload;
        this.rows = Object2ObjectMaps.unmodifiable(rows);
        this.targets = Long2ObjectMaps.unmodifiable(new Long2ObjectOpenHashMap<>(targets));
        this.devices = Long2ObjectMaps.unmodifiable(new Long2ObjectOpenHashMap<>(devices));
        this.machines = Long2ObjectMaps.unmodifiable(new Long2ObjectOpenHashMap<>(machines));
        this.displayAddresses = Long2ObjectMaps.unmodifiable(new Long2ObjectOpenHashMap<>(displayAddresses));
    }

    Machine machine(long id) {
        return machines.get(id);
    }

    IWirelessLinkView target(long id) {
        Device target = targets.get(id);
        return target == null ? null : target.link();
    }

    IGridNode remoteTarget(long id) {
        Device target = targets.get(id);
        return target == null ? null : target.node();
    }

    Device device(long id) {
        return devices.get(id);
    }

    boolean sameView(WirelessCardSnapshot previous) {
        return previous == this || previous != null && payload.equals(previous.payload) && rows.equals(previous.rows);
    }

    boolean sameActions(WirelessCardSnapshot previous) {
        if (previous == this) return true;
        if (previous == null || targets.size() != previous.targets.size()
            || devices.size() != previous.devices.size()
            || machines.size() != previous.machines.size()) return false;
        // Icon, availability and channel-count changes do not change the target of a queued click.
        if (!Objects.equals(payload.getTag("auto"), previous.payload.getTag("auto"))
            || !Objects.equals(payload.getTag("visualMode"), previous.payload.getTag("visualMode"))
            || !Objects.equals(payload.getTag("collapseTypes"), previous.payload.getTag("collapseTypes"))) return false;

        for (var entry : Long2ObjectMaps.fastIterable(targets)) {
            Device target = entry.getValue(), old = previous.targets.get(entry.getLongKey());
            if (old == null || target.node() != old.node() || !sameTarget(target.link(), old.link())) return false;
        }
        for (var entry : Long2ObjectMaps.fastIterable(devices)) {
            Device old = previous.devices.get(entry.getLongKey());
            if (old == null || entry.getValue()
                .node() != old.node()) return false;
        }
        for (var entry : Long2ObjectMaps.fastIterable(machines)) {
            Machine old = previous.machines.get(entry.getLongKey());
            if (old == null || !sameMachine(entry.getValue(), old)) return false;
        }
        return true;
    }

    private static boolean sameMachine(Machine current, Machine previous) {
        var links = current.links();
        var old = previous.links();
        if (current.machine() != previous.machine() || links.size() != old.size()) return false;
        // A change in channel counts may reorder the same child rows.
        for (int i = 0; i < links.size(); i++) {
            IGridNode anchor = links.get(i)
                .node();
            if (anchor == old.get(i)
                .node()) continue;
            var anchors = new ReferenceOpenHashSet<IGridNode>(links.size());
            for (var link : old) anchors.add(link.node());
            for (var link : links) if (!anchors.remove(link.node())) return false;
            break;
        }
        return true;
    }

    private static boolean sameTarget(IWirelessLinkView current, IWirelessLinkView previous) {
        return current.node() == previous.node() && current.target()
            .equals(previous.target())
            && current.members()
                .equals(previous.members())
            && current.paused() == previous.paused()
            && current.conflicted() == previous.conflicted();
    }

    NBTTagCompound packet(long session, long revision, NBTTagList highlight, WirelessCardSnapshot sent) {
        // Nested snapshot data is immutable after construction. Transport callers only add root fields.
        var data = new NBTTagCompound();
        for (Object key : payload.func_150296_c()) data.setTag((String) key, payload.getTag((String) key));
        data.setLong("session", session);
        data.setLong("revision", revision);
        if (highlight != null) data.setTag("highlight", highlight.copy());
        var changed = new NBTTagList();
        for (var row : Object2ObjectMaps.fastIterable(rows)) {
            if (sent == null || !row.getValue()
                .equals(sent.rows.get(row.getKey()))) changed.appendTag(row.getValue());
        }
        data.setTag("rows", changed);
        data.setBoolean("complete", sent == null);
        if (sent == null) return data;
        var removed = new NBTTagList();
        for (String key : sent.rows.keySet()) if (!rows.containsKey(key)) removed.appendTag(new NBTTagString(key));
        data.setTag("removed", removed);
        return data;
    }

    public record Device(IWirelessLinkView link, IGridNode node) {}

    public record Machine(MTEMultiBlockBase machine, List<IWirelessLinkView> links) {}
}
