package com.science.gtnl.client.wireless;

import static com.science.gtnl.common.wireless.WirelessCardActions.REFRESH;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.wireless.WirelessCardBinding;
import com.science.gtnl.common.wireless.WirelessCardContainer;
import com.science.gtnl.common.wireless.WirelessCardViewCodec;
import com.science.gtnl.common.wireless.WirelessFrequency;
import com.science.gtnl.config.WirelessCardClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class WirelessCardClientView {

    private static final int MAX_SAVED_NETWORKS = 32;
    private static final Map<NetHandlerPlayClient, Object2ObjectLinkedOpenHashMap<WirelessFrequency, WirelessCardState>> SAVED = new WeakHashMap<>();

    private final WirelessCardContainer container;
    private final WirelessCardMemory memory;
    private final WirelessCardSearch search = new WirelessCardSearch();
    private final Object2ObjectLinkedOpenHashMap<String, WirelessCardGroup> groups = new Object2ObjectLinkedOpenHashMap<>();
    private final Long2ObjectOpenHashMap<WirelessCardPart> parts = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<PendingMode> pendingModes = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet targets = new LongOpenHashSet();
    private final Object2IntOpenHashMap<String> heldRanks = new Object2IntOpenHashMap<>();
    private final ObjectList<WirelessCardDimension> dimensions = new ObjectArrayList<>();
    private final ObjectList<WirelessCardGroup> favorites = new ObjectArrayList<>();
    private WirelessCardSummary summary = WirelessCardSummary.read(new NBTTagCompound());
    private WirelessCardState state = new WirelessCardState();
    private byte[] incoming;
    private long incomingSequence = -1, appliedSequence = -1;
    private int received;
    private long version;
    private int numberDigits = 2;

    private record PendingMode(long sequence, int mode) {}

    public WirelessCardClientView(WirelessCardContainer container) {
        this.container = container;
        WirelessFrequency frequency = container.binding == null ? null : container.binding.frequency();
        memory = WirelessCardMemory.load(container.player.getUniqueID(), frequency);
        WirelessCardState saved = recall(frequency);
        if (saved != null) state = saved.copy();
        state.page = 0;
        search.query(state.query);
    }

    private static WirelessCardState recall(WirelessFrequency frequency) {
        var saved = SAVED.get(
            Minecraft.getMinecraft()
                .getNetHandler());
        return saved == null || frequency == null ? null : saved.getAndMoveToLast(frequency);
    }

    public void remember() {
        var connection = Minecraft.getMinecraft()
            .getNetHandler();
        if (connection == null || container.binding == null || !summary.received()) return;
        var saved = SAVED.computeIfAbsent(connection, ignored -> new Object2ObjectLinkedOpenHashMap<>());
        saved.putAndMoveToLast(container.binding.frequency(), state.copy());
        if (saved.size() > MAX_SAVED_NETWORKS) saved.removeFirst();
    }

    public void restore(WirelessCardState saved) {
        state = saved.copy();
        search(state.query);
    }

    public WirelessCardState state() {
        return state;
    }

    public WirelessCardSummary summary() {
        return summary;
    }

    public WirelessCardMemory memory() {
        return memory;
    }

    public long version() {
        return version;
    }

    public void acceptChunk(long sequence, int total, int offset, byte[] chunk) {
        if (sequence < incomingSequence) return;
        if (offset == 0) {
            incoming = new byte[total];
            incomingSequence = sequence;
            received = 0;
        }
        if (incoming == null || sequence != incomingSequence || incoming.length != total || offset != received) return;
        System.arraycopy(chunk, 0, incoming, offset, chunk.length);
        received += chunk.length;
        if (received != total) return;
        byte[] complete = incoming;
        incoming = null;
        try {
            accept(sequence, CompressedStreamTools.readCompressed(new ByteArrayInputStream(complete)));
        } catch (IOException failure) {
            ScienceNotLeisure.LOG.warn("Cannot decode wireless card view", failure);
        }
    }

    private void accept(long sequence, NBTTagCompound data) {
        boolean complete = data.getBoolean("complete"), follows = data.getLong("base") == appliedSequence;
        NBTTagList rows = data.getTagList("rows", NBT.TAG_COMPOUND);
        NBTTagList removed = data.getTagList("removed", NBT.TAG_STRING);
        NBTTagList highlight = data.getTagList("highlight", NBT.TAG_COMPOUND);
        WirelessCardViewCodec.localizeDimensions(data);
        for (String key : new String[] { "rows", "removed", "highlight" }) data.removeTag(key);
        container.display = data;
        if (highlight.tagCount() > 0) WirelessWorldHighlight.show(Minecraft.getMinecraft(), highlight);
        if (!complete && !follows) {
            container.sync.request(REFRESH, 0, "");
            return;
        }
        appliedSequence = sequence;
        boolean grouped = summary.grouped();
        summary = WirelessCardSummary.read(data);
        if (grouped != summary.grouped()) state.scroll = 0;
        if (complete) groups.clear();
        for (int i = 0; i < removed.tagCount(); i++) groups.remove(removed.getStringTagAt(i));
        NBTTagCompound names = data.getCompoundTag("dimensions");
        for (int i = 0; i < rows.tagCount(); i++) {
            var group = new WirelessCardGroup(rows.getCompoundTagAt(i), names);
            search.mark(group);
            groups.put(group.key, group);
        }
        long acknowledged = data.getLong("displayAck");
        pendingModes.values()
            .removeIf(pending -> pending.sequence() <= acknowledged);
        regroup();
    }

    public void regroup() {
        NBTTagCompound names = container.display.getCompoundTag("dimensions");
        var found = new Int2ObjectAVLTreeMap<WirelessCardDimension>();
        parts.clear();
        targets.clear();
        favorites.clear();
        int most = 0;
        for (WirelessCardGroup group : groups.values()) {
            most = Math.max(most, group.affected);
            group.favorite = memory.isFavorite(group);
            group.rank = heldRanks.getOrDefault(group.key, group.status.ordinal());
            WirelessCardDimension place = found.get(group.dimension);
            if (place == null) {
                place = new WirelessCardDimension(group.dimension, names.getString(Integer.toString(group.dimension)));
                found.put(group.dimension, place);
            }
            place.add(group);
            if (group.favorite) favorites.add(group);
            targets.add(group.targetId);
            targets.add(group.machineId);
            for (WirelessCardPart part : group.parts) {
                parts.put(part.displayId, part);
                targets.add(part.targetId);
            }
        }
        dimensions.clear();
        WirelessCardDimension here = found.remove(container.player.dimension);
        if (here != null) dimensions.add(here);
        dimensions.addAll(found.values());
        for (WirelessCardDimension place : dimensions) place.sort(WirelessCardClientConfig.order);
        favorites.sort(WirelessCardDimension.GROUP_ORDER);
        if (state.dimension != null && summary.stable()
            && !summary.initializing()
            && dimension(state.dimension) == null) state.dimension = null;
        for (WirelessCardDimension place : dimensions)
            for (int i = 0; i < WirelessCardStatus.ONLINE.ordinal(); i++) most = Math.max(most, place.counts[i]);
        numberDigits = Math.max(
            2,
            Integer.toString(most)
                .length());
        version++;
    }

    public int numberDigits() {
        return numberDigits;
    }

    public void search(String text) {
        state.query = text;
        search.query(text);
        for (WirelessCardGroup group : groups.values()) search.mark(group);
        version++;
    }

    public boolean searchActive() {
        return search.active();
    }

    public ObjectList<WirelessCardDimension> dimensions() {
        return dimensions;
    }

    public WirelessCardDimension dimension(int id) {
        for (WirelessCardDimension place : dimensions) if (place.id == id) return place;
        return null;
    }

    public String dimensionName(int id) {
        WirelessCardDimension place = dimension(id);
        return place == null ? "D" + id : place.name;
    }

    public ObjectList<WirelessCardGroup> favorites() {
        return favorites;
    }

    public WirelessCardGroup group(String key) {
        return key.isEmpty() ? null : groups.get(key);
    }

    public WirelessCardKind kindOf(WirelessCardGroup group) {
        WirelessCardDimension place = dimension(group.dimension);
        return place == null ? null : place.kind(group.kindKey);
    }

    public Iterable<WirelessCardGroup> groups() {
        return groups.values();
    }

    public boolean isEmpty() {
        return groups.isEmpty();
    }

    public WirelessCardPart part(long displayId) {
        return parts.get(displayId);
    }

    public boolean hasTarget(long id) {
        return targets.contains(id);
    }

    public boolean listed(WirelessCardGroup group) {
        return group.found && (state.dimension == null || state.dimension == group.dimension);
    }

    public void countStates(int[] counts) {
        Arrays.fill(counts, 0);
        for (WirelessCardGroup group : groups.values()) if (listed(group)) counts[group.status.ordinal()]++;
    }

    public void toggleFavorite(WirelessCardGroup group) {
        memory.toggleFavorite(group);
        regroup();
    }

    public void holdPlace(WirelessCardGroup group) {
        heldRanks.put(group.key, group.rank);
    }

    public int mode(WirelessCardPart part) {
        PendingMode pending = pendingModes.isEmpty() ? null : pendingModes.get(part.displayId);
        return pending == null ? part.storedMode : pending.mode();
    }

    public ItemStack icon(WirelessCardPart part) {
        return part.icon(mode(part));
    }

    public String label(WirelessCardPart part) {
        return part.label(mode(part));
    }

    public String title(WirelessCardGroup group) {
        WirelessCardPart only = group.single();
        return group.title(only == null ? WirelessCardPart.AUTO : mode(only));
    }

    public boolean setMode(Iterable<WirelessCardPart> changed, int mode) {
        var ids = new LongLinkedOpenHashSet();
        for (WirelessCardPart part : changed) ids.add(part.displayId);
        if (mode > 0 && ids.size() > WirelessCardBinding.MAX_DISPLAY_ENTRIES) return false;
        if (ids.isEmpty()) return true;
        long sequence = container.sync.requestDisplay(ids.toLongArray(), mode);
        if (sequence == 0) return true;
        for (LongIterator iterator = ids.iterator(); iterator.hasNext();)
            pendingModes.put(iterator.nextLong(), new PendingMode(sequence, mode));
        version++;
        return true;
    }
}
