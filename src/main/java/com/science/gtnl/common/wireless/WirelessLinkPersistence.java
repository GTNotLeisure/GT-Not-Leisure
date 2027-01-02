package com.science.gtnl.common.wireless;

import static com.science.gtnl.common.wireless.WirelessFrequencies.same;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.wireless.PhysicalClusterTracker.Cluster;
import com.science.gtnl.common.wireless.WirelessChannelManager.Address;
import com.science.gtnl.common.wireless.WirelessChannelManager.Entrance;
import com.science.gtnl.common.wireless.WirelessLinkData.Claim;
import com.science.gtnl.common.wireless.WirelessLinkData.Slot;

import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.helpers.ICustomNameObject;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

public class WirelessLinkPersistence {

    private static final Set<TileEntity> TILES = new ReferenceOpenHashSet<>();
    private static final Set<TileEntity> PLACED = new ReferenceOpenHashSet<>();
    private static final Map<IGridNode, Endpoint> IMPORTED = new Reference2ObjectOpenHashMap<>();
    private static final Map<Entrance, RememberedEntrance> REMEMBERED_ENTRANCES = new Reference2ObjectOpenHashMap<>();
    private static final Set<Class<?>> GRIDLESS_REPORTED = new ReferenceOpenHashSet<>();
    private static boolean initialized;
    private static boolean pendingSeeds;

    private record RememberedEntrance(Endpoint endpoint, NBTBase payload) {

        boolean matches(IGridNode node) {
            return endpoint.loaded() && endpoint.node() == node
                && IWirelessTileData.of(endpoint.tile())
                    .getTag(WirelessLinkData.KEY) == payload;
        }
    }

    private record Endpoint(TileEntity tile, Address address, Slot slot, String kind) {

        boolean loaded() {
            return !tile.isInvalid() && address.tile() == tile;
        }

        IGridNode node() {
            return WirelessChannelManager.nodeAt(tile, slot.side(), slot.external());
        }
    }

    public static boolean discover(TileEntity tile) {
        if (!(tile instanceof IWirelessTileData data)) return false;
        if (data.gtnl$hasFrequencyData()) WirelessFrequencies.register(tile);
        if (!data.gtnl$hasWirelessData()) return false;
        TILES.add(tile);
        return true;
    }

    public static void placed(TileEntity tile) {
        World world = tile.getWorldObj();
        if (world == null || world.isRemote) return;
        WirelessChannelManager.forgetUnloadedChunks();
        // Tiles moved by tools such as Matter Manipulator arrive through setTileEntity, without a chunk load.
        PLACED.add(tile);
        WirelessClusterManager.invalidateTopology();
    }

    public static boolean discover(Chunk chunk) {
        // World.loadedTileEntityList contains only ticking tiles in Forge 1.7.10; most AE cable hosts are absent.
        boolean found = false;
        for (Object object : chunk.chunkTileEntityMap.values()) {
            if (object instanceof TileEntity tile) found |= discover(tile);
        }
        return found;
    }

    public static void discoverLoaded(Iterable<Chunk> chunks) {
        for (Chunk chunk : chunks) discover(chunk);
    }

    public static Collection<IGridNode> seeds() {
        if (!initialized) {
            initialized = true;
            for (World world : DimensionManager.getWorlds()) {
                if (world.getChunkProvider() instanceof ChunkProviderServer provider) {
                    // Inspect only the provider's existing chunks; never call provideChunk or loadChunk here.
                    discoverLoaded(provider.loadedChunks);
                }
            }
        }
        // A removed/replaced part in a surviving multipart host must not inherit its predecessor's slot claim.
        var previous = IMPORTED.entrySet()
            .iterator();
        while (previous.hasNext()) {
            var entry = previous.next();
            Endpoint endpoint = entry.getValue();
            if (!endpoint.loaded()) {
                previous.remove();
            } else if (endpoint.node() != entry.getKey()) {
                Map<Slot, Claim> saved = WirelessLinkData.read(IWirelessTileData.of(endpoint.tile()));
                saved.remove(endpoint.slot());
                save(endpoint.tile(), saved);
                previous.remove();
            }
        }
        List<IGridNode> seeds = new ObjectArrayList<>();
        pendingSeeds = false;
        var placed = PLACED.iterator();
        while (placed.hasNext()) {
            TileEntity tile = placed.next();
            if (!loaded(tile)) placed.remove();
            else if (!WirelessConstructionSites.contains(address(tile))) {
                placed.remove();
                discover(tile);
            }
        }
        var tiles = TILES.iterator();
        while (tiles.hasNext()) {
            TileEntity tile = tiles.next();
            if (!loaded(tile)) {
                tiles.remove();
                continue;
            }
            Map<Slot, Claim> claims = WirelessLinkData.read(IWirelessTileData.of(tile));
            boolean changed = false;
            var entries = claims.entrySet()
                .iterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                String kind = kind(tile, entry.getKey());
                if (!entry.getValue()
                    .kind()
                    .equals(kind)) {
                    entries.remove();
                    changed = true;
                    continue;
                }
                Endpoint endpoint = endpoint(tile, entry.getKey(), kind);
                IGridNode node = endpoint.node();
                if (node != null && node.getGrid() != null) seeds.add(node);
                else {
                    if (node != null) reportGridless(node, endpoint.address());
                    pendingSeeds = true;
                }
            }
            if (changed) save(tile, claims);
            if (claims.isEmpty()) tiles.remove();
        }
        return seeds;
    }

    private static void reportGridless(IGridNode node, Address address) {
        Object machine = node.getMachine();
        if (machine != null && GRIDLESS_REPORTED.add(machine.getClass())) {
            ScienceNotLeisure.LOG.warn(
                "Wireless ME node of {} at {} has no grid yet; it will join on a later scan",
                machine.getClass()
                    .getName(),
                address);
        }
    }

    public static boolean hasPendingSeeds() {
        return pendingSeeds;
    }

    public static Set<WirelessFrequency> restore(IGridNode node, PhysicalMeTopology topology) {
        if (IMPORTED.containsKey(node)) return Set.of();
        Claim saved = claim(node, topology);
        return saved == null ? Set.of() : upgrade(saved.frequencies());
    }

    public static void synchronize(PhysicalClusterTracker<IGridNode, WirelessFrequency> tracker,
        PhysicalMeTopology topology) {
        REMEMBERED_ENTRANCES.clear();
        IMPORTED.keySet()
            .retainAll(synchronizeClusters(tracker.clusters(), tracker, topology));
    }

    // Only the full scan may prune IMPORTED: its seeds() first clears a replaced part's inherited slot claim.
    public static void synchronize(Collection<Cluster<IGridNode, WirelessFrequency>> clusters,
        PhysicalClusterTracker<IGridNode, WirelessFrequency> tracker, PhysicalMeTopology topology) {
        synchronizeClusters(clusters, tracker, topology);
    }

    private static Set<IGridNode> synchronizeClusters(Collection<Cluster<IGridNode, WirelessFrequency>> clusters,
        PhysicalClusterTracker<IGridNode, WirelessFrequency> tracker, PhysicalMeTopology topology) {
        Map<TileEntity, Map<Slot, Claim>> updates = new Reference2ObjectOpenHashMap<>();
        Set<IGridNode> retained = new ReferenceOpenHashSet<>();
        for (var cluster : clusters) {
            Set<WirelessFrequency> paused = new ObjectOpenHashSet<>();
            if (!cluster.limited()) for (IGridNode node : cluster.nodes()) {
                Claim saved = claim(node, topology);
                if (saved != null) paused.addAll(saved.paused());
            }
            for (IGridNode node : cluster.nodes()) {
                Endpoint endpoint = endpoint(node, topology);
                if (endpoint == null) continue;
                retained.add(node);
                IMPORTED.put(node, endpoint);
                // Track replaced parts even while a limited component retains its saved payload.
                if (cluster.limited()) continue;
                Map<Slot, Claim> claims = updates
                    .computeIfAbsent(endpoint.tile(), tile -> WirelessLinkData.read(IWirelessTileData.of(tile)));
                Set<WirelessFrequency> frequencies = upgrade(tracker.claimsOf(node));
                if (frequencies.isEmpty()) claims.remove(endpoint.slot());
                else {
                    Claim old = claims.get(endpoint.slot());
                    Set<WirelessFrequency> sourcePauses = new ObjectOpenHashSet<>();
                    for (WirelessFrequency source : frequencies) {
                        if (paused.stream()
                            .anyMatch(label -> same(label, source))) sourcePauses.add(source);
                    }
                    // Entrance locations belong to the original node, never to every member of the cluster.
                    claims.put(
                        endpoint.slot(),
                        new Claim(
                            endpoint.kind(),
                            frequencies,
                            sourcePauses,
                            old == null ? Set.of() : upgrade(old.entrances())));
                }
            }
        }
        updates.forEach((tile, claims) -> {
            save(tile, claims);
            if (claims.isEmpty()) TILES.remove(tile);
            else TILES.add(tile);
        });
        return retained;
    }

    static boolean unchanged(Cluster<IGridNode, WirelessFrequency> cluster,
        PhysicalClusterTracker<IGridNode, WirelessFrequency> tracker, PhysicalMeTopology topology) {
        for (IGridNode node : cluster.nodes()) {
            Endpoint endpoint = endpoint(node, topology);
            if (endpoint == null) continue;
            if (!endpoint.equals(IMPORTED.get(node))) return false;
            Claim saved = claim(node, topology);
            Set<WirelessFrequency> frequencies = upgrade(tracker.claimsOf(node));
            if (!frequencies.equals(saved == null ? Set.of() : saved.frequencies())) return false;
        }
        return true;
    }

    private static Claim claim(IGridNode node, PhysicalMeTopology topology) {
        Endpoint endpoint = endpoint(node, topology);
        if (endpoint == null) return null;
        Claim saved = WirelessLinkData.claim(IWirelessTileData.of(endpoint.tile()), endpoint.slot());
        return saved != null && saved.kind()
            .equals(endpoint.kind()) ? saved : null;
    }

    public static Set<WirelessFrequency> pausedSources(Collection<IGridNode> nodes, PhysicalMeTopology topology) {
        Set<WirelessFrequency> paused = new ObjectOpenHashSet<>();
        for (IGridNode node : nodes) {
            Claim saved = claim(node, topology);
            if (saved != null) saved.paused()
                .stream()
                .map(WirelessFrequencies::canonical)
                .forEach(paused::add);
        }
        return paused;
    }

    public static Set<IGridNode> savedEntrances(Collection<IGridNode> nodes, WirelessFrequency source,
        PhysicalMeTopology topology) {
        Set<IGridNode> result = new ReferenceOpenHashSet<>();
        for (IGridNode node : nodes) {
            Claim saved = claim(node, topology);
            if (saved != null && saved.entrances()
                .stream()
                .anyMatch(label -> same(label, source))) result.add(node);
        }
        return result;
    }

    public static void rememberEntrance(Entrance entrance, PhysicalMeTopology topology) {
        if (entrance == null) return;
        IGridNode node = entrance.targetNode();
        RememberedEntrance remembered = REMEMBERED_ENTRANCES.get(entrance);
        if (remembered != null && remembered.matches(node)) return;
        REMEMBERED_ENTRANCES.remove(entrance);
        Endpoint endpoint = endpoint(node, topology);
        if (endpoint == null || endpoint.node() != node
            || endpoint.slot()
                .external())
            return;
        NBTTagCompound tileData = IWirelessTileData.of(endpoint.tile());
        Claim saved = WirelessLinkData.claim(tileData, endpoint.slot());
        if (saved == null || !saved.kind()
            .equals(endpoint.kind())) return;
        boolean matched = false;
        Set<WirelessFrequency> entrances = null;
        for (WirelessFrequency label : saved.frequencies()) {
            if (!same(label, entrance.frequency())) continue;
            matched = true;
            if (saved.entrances()
                .contains(label)) continue;
            if (entrances == null) entrances = new ObjectOpenHashSet<>(saved.entrances());
            entrances.add(label);
        }
        if (!matched) return;
        if (entrances != null) {
            Map<Slot, Claim> claims = WirelessLinkData.read(tileData);
            claims.put(endpoint.slot(), new Claim(saved.kind(), saved.frequencies(), saved.paused(), entrances));
            save(endpoint.tile(), claims);
        }
        REMEMBERED_ENTRANCES.put(entrance, new RememberedEntrance(endpoint, tileData.getTag(WirelessLinkData.KEY)));
    }

    public static void forgetEntrance(Entrance entrance) {
        REMEMBERED_ENTRANCES.remove(entrance);
    }

    private static Set<WirelessFrequency> upgrade(Set<WirelessFrequency> labels) {
        if (labels.stream()
            .noneMatch(WirelessFrequency::isLegacy)) return labels;
        Set<WirelessFrequency> result = new ObjectOpenHashSet<>();
        for (WirelessFrequency label : labels) result.add(WirelessFrequencies.upgrade(label));
        return result;
    }

    public static Map<IGridNode, String> names(Collection<IGridNode> nodes) {
        Map<IGridNode, String> names = new Reference2ObjectOpenHashMap<>();
        for (IGridNode node : nodes) {
            if (node.getMachine() instanceof ICustomNameObject named) names.put(node, customName(named));
        }
        return Map.copyOf(names);
    }

    public static String name(IGridNode node) {
        return node.getMachine() instanceof ICustomNameObject named ? cleanName(customName(named)) : "";
    }

    private static String customName(ICustomNameObject named) {
        return named.hasCustomName() ? Objects.toString(named.getCustomName(), "") : "";
    }

    public static String cleanName(String value) {
        if (value == null) return "";
        return value.codePoints()
            .filter(c -> !Character.isISOControl(c) && c != 0xA7 && !(c >= 0xD800 && c <= 0xDFFF))
            .limit(32)
            .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
            .toString()
            .strip();
    }

    public static void renameDevice(IGridNode node, String shown, String name, PhysicalMeTopology topology) {
        Endpoint endpoint = endpoint(node, topology);
        if (endpoint == null || !endpoint.loaded()
            || endpoint.node() != node
            || !(node.getMachine() instanceof ICustomNameObject named)
            || !customName(named).equals(shown)) throw new IllegalStateException("The displayed device changed");
        name = cleanName(name);
        if (shown.equals(name)) return;
        named.setCustomName(name);
        if (endpoint.tile() instanceof IPartHost host) {
            host.markForSave();
            host.markForUpdate();
        } else {
            endpoint.tile()
                .markDirty();
        }
    }

    public static void setPaused(Collection<IGridNode> nodes, WirelessFrequency source, boolean paused,
        PhysicalMeTopology topology) {
        for (IGridNode node : nodes) {
            Endpoint endpoint = endpoint(node, topology);
            if (endpoint == null) continue;
            Map<Slot, Claim> claims = WirelessLinkData.read(IWirelessTileData.of(endpoint.tile()));
            Claim saved = claims.get(endpoint.slot());
            if (saved == null) continue;
            Set<WirelessFrequency> next = new ObjectOpenHashSet<>(saved.paused());
            for (WirelessFrequency label : saved.frequencies()) {
                if (!same(label, source)) continue;
                if (paused) next.add(label);
                else next.remove(label);
            }
            claims.put(endpoint.slot(), new Claim(saved.kind(), saved.frequencies(), next, saved.entrances()));
            save(endpoint.tile(), claims);
        }
    }

    private static Endpoint endpoint(IGridNode node, PhysicalMeTopology topology) {
        Address address = topology.nodeAddress(node);
        if (address == null) return null;
        TileEntity tile = address.tile();
        if (tile == null || tile.isInvalid()) return null;
        Slot slot = new Slot(address.side(), topology.external(node));
        String kind = kind(tile, slot);
        return kind == null ? null : new Endpoint(tile, address, slot, kind);
    }

    private static Endpoint endpoint(TileEntity tile, Slot slot, String kind) {
        return new Endpoint(
            tile,
            new Address(tile.getWorldObj().provider.dimensionId, tile.xCoord, tile.yCoord, tile.zCoord, slot.side()),
            slot,
            kind);
    }

    private static String kind(TileEntity tile, Slot slot) {
        if (tile instanceof IPartHost host) {
            IPart part = host.getPart(slot.side());
            return part == null ? null
                : part.getClass()
                    .getName();
        }
        return tile instanceof IGridHost && !slot.external() ? tile.getClass()
            .getName() : null;
    }

    public static boolean loaded(TileEntity tile) {
        World world = tile.getWorldObj();
        return world != null && !world.isRemote
            && !tile.isInvalid()
            && DimensionManager.getWorld(world.provider.dimensionId) == world
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }

    private static void save(TileEntity tile, Map<Slot, Claim> claims) {
        if (WirelessLinkData.write(IWirelessTileData.of(tile), claims)) tile.markDirty();
    }

    public static boolean forget(Predicate<Address> removed) {
        REMEMBERED_ENTRANCES.keySet()
            .removeIf(entrance -> removed.test(entrance.source()) || removed.test(entrance.target()));
        boolean forgotten = IMPORTED.values()
            .removeIf(endpoint -> removed.test(endpoint.address()));
        PLACED.removeIf(tile -> tile.getWorldObj() != null && removed.test(address(tile)));
        return TILES.removeIf(tile -> tile.getWorldObj() != null && removed.test(address(tile))) || forgotten;
    }

    public static Address address(TileEntity tile) {
        return new Address(
            tile.getWorldObj().provider.dimensionId,
            tile.xCoord,
            tile.yCoord,
            tile.zCoord,
            ForgeDirection.UNKNOWN);
    }

    public static void clear() {
        PLACED.clear();
        TILES.clear();
        IMPORTED.clear();
        REMEMBERED_ENTRANCES.clear();
        initialized = false;
        pendingSeeds = false;
    }

    public static void clearLoadedClaims() {
        seeds();
        for (TileEntity tile : new ObjectArrayList<>(TILES)) {
            if (loaded(tile)) save(tile, Map.of());
        }
    }
}
