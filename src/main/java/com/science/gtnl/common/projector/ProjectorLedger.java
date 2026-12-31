package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ForkJoinTask;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.common.network.ByteBufUtils;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

public class ProjectorLedger extends WorldSavedData {

    public static final String NAME = "gtnl_projector_ledger";
    // Keep both a full build and its replacement, including unchanged machines from the first build.
    public static final int MAX_SITES = 16, MAX_BUILDS = 16, MAX_CELLS = 2 * ProjectorSimulation.PREVIEW_BLOCKS,
        MAX_TOTAL_CELLS = 2 * MAX_CELLS;
    public static final long KEEP_MILLIS = 14L * 24 * 60 * 60 * 1000;
    private static final int CODE_BITS = 16, CODE_MASK = (1 << CODE_BITS) - 1, VAR_INT_BYTES = 5, ASYNC_CELLS = 8192;

    public enum State {
        SAME,
        CHANGED,
        UNLOADED
    }

    public record Kind(int item, int damage, int block, int meta, int machine) {

        public static Kind at(World world, int item, int damage, int x, int y, int z) {
            return at(world, item, damage, x, y, z, null);
        }

        static Kind at(World world, int item, int damage, int x, int y, int z, Kind previous) {
            Block block = world.getBlock(x, y, z);
            int id = Block.getIdFromBlock(block), meta = world.getBlockMetadata(x, y, z);
            int machine = machineAt(world, block, meta, x, y, z);
            if (previous != null && previous.item == item
                && previous.damage == damage
                && previous.block == id
                && previous.meta == meta
                && previous.machine == machine) return previous;
            return new Kind(item, damage, id, meta, machine);
        }

        public static Kind fromBlock(World world, Block block, int meta, int x, int y, int z) {
            Item item = Item.getItemFromBlock(ProjectorBlocks.source(block));
            if (item == null || block.isAir(world, x, y, z)) return null;
            int damage = ProjectorStructure.damageOf(world, block, meta, x, y, z);
            return new Kind(
                Item.getIdFromItem(item),
                damage,
                Block.getIdFromBlock(block),
                meta,
                machineAt(world, block, meta, x, y, z));
        }

        private static int machineAt(World world, Block block, int meta, int x, int y, int z) {
            return block.hasTileEntity(meta) && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                ? tile.getMetaTileID()
                : -1;
        }
    }

    public static class Build {

        private final LongArrayList positions = new LongArrayList();
        private final IntArrayList codes = new IntArrayList();
        private final List<Kind> kinds = new ArrayList<>();
        private final Object2IntOpenHashMap<Kind> codeOf = new Object2IntOpenHashMap<>();
        private long stationTask;
        private byte[] packed;
        private ForkJoinTask<byte[]> packing;
        public long time = System.currentTimeMillis();

        public Build() {
            codeOf.defaultReturnValue(-1);
        }

        public void ensureCapacity(int size) {
            positions.ensureCapacity(size);
            codes.ensureCapacity(size);
        }

        private boolean pinned() {
            return ProjectorOrders.activeStationTask(stationTask);
        }

        public int size() {
            return codes.size();
        }

        public int x(int i) {
            return CoordinatePacker.unpackX(positions.getLong(i));
        }

        public int y(int i) {
            return CoordinatePacker.unpackY(positions.getLong(i));
        }

        public int z(int i) {
            return CoordinatePacker.unpackZ(positions.getLong(i));
        }

        public long position(int i) {
            return positions.getLong(i);
        }

        public Kind kind(int i) {
            return kinds.get(codes.getInt(i));
        }

        private int codeFor(Kind kind) {
            int code = codeOf.getInt(kind);
            if (code < 0) {
                code = kinds.size();
                kinds.add(kind);
                codeOf.put(kind, code);
            }
            return code;
        }

        /** Shares identical observations across the survey without retaining a Kind object per block. */
        public Kind intern(Kind kind) {
            return kinds.get(codeFor(kind));
        }

        /** Compacts a private, unfinished survey in place. Never mutate the live ledger during a removal. */
        public void discard(BitSet processed) {
            int end = size(), kept = 0;
            long[] cells = positions.elements();
            int[] palette = codes.elements();
            for (int first = processed.nextClearBit(0); first < end;) {
                int next = processed.nextSetBit(first);
                int length = (next < 0 ? end : next) - first;
                if (first != kept) {
                    System.arraycopy(cells, first, cells, kept, length);
                    System.arraycopy(palette, first, palette, kept, length);
                }
                kept += length;
                if (next < 0) break;
                first = processed.nextClearBit(next);
            }
            positions.size(kept);
            codes.size(kept);
            packed = null;
            packing = null;
        }

        public void add(long position, Kind kind) {
            positions.add(position);
            codes.add(codeFor(kind));
            packed = null;
            packing = null;
        }

        public void addFrom(Build other, int i) {
            add(other.position(i), other.kind(i));
        }

        public void addAll(Build other) {
            for (int i = 0; i < other.size(); i++) addFrom(other, i);
        }

        public State state(World world, int i) {
            int x = x(i), y = y(i), z = z(i);
            if (!world.blockExists(x, y, z)) return State.UNLOADED;
            Kind kind = kind(i);
            Block block = world.getBlock(x, y, z);
            int meta = world.getBlockMetadata(x, y, z);
            if (Block.getIdFromBlock(block) == kind.block() && meta == kind.meta()
                && Kind.machineAt(world, block, meta, x, y, z) == kind.machine()) return State.SAME;
            if (meta == kind.meta()
                && ProjectorBlocks.convertedBeacon(world, x, y, z, Block.getBlockById(kind.block()), block))
                return State.SAME;
            // A source can start flowing between the survey and the removal.
            if (kind.machine() < 0 && !block.hasTileEntity(meta)
                && StructurePlaceLayers.of(block) == StructurePlaceLayers.FLUID
                && ProjectorBlocks.source(block) == ProjectorBlocks.source(Block.getBlockById(kind.block())))
                return State.SAME;
            return State.CHANGED;
        }

        private void prepareSave() {
            int count = size();
            if (count < ASYNC_CELLS || packed != null || packing != null) return;
            // These arrays are append-only. A later addition invalidates the future, never its captured prefix.
            long[] cells = positions.elements();
            int[] palette = codes.elements();
            packing = ForkJoinTask.adapt(() -> pack(cells, palette, count))
                .fork();
        }

        public NBTTagCompound write() {
            if (packing != null) {
                // Reuse the in-flight encoding even when a world save follows the last block immediately.
                packed = packing.join();
                packing = null;
            }
            if (packed == null) packed = pack(positions.elements(), codes.elements(), size());
            int[] palette = new int[kinds.size() * 5];
            for (int i = 0; i < kinds.size(); i++) {
                Kind kind = kinds.get(i);
                palette[i * 5] = kind.item();
                palette[i * 5 + 1] = kind.damage();
                palette[i * 5 + 2] = kind.block();
                palette[i * 5 + 3] = kind.meta();
                palette[i * 5 + 4] = kind.machine();
            }
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("Time", time);
            if (stationTask != 0) tag.setLong("StationTask", stationTask);
            tag.setByteArray("Cells", packed);
            tag.setIntArray("Kinds", palette);
            return tag;
        }

        // Encode sorted deltas using only the captured coordinates and palette indices.
        private static byte[] pack(long[] cells, int[] codes, int count) {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE,
                maxZ = Integer.MIN_VALUE;
            for (int i = 0; i < count; i++) {
                int x = CoordinatePacker.unpackX(cells[i]), z = CoordinatePacker.unpackZ(cells[i]);
                minX = Math.min(minX, x);
                minY = Math.min(minY, CoordinatePacker.unpackY(cells[i]));
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxZ = Math.max(maxZ, z);
            }
            int sizeX = maxX - minX + 1, sizeZ = maxZ - minZ + 1;
            long[] keys = new long[count];
            for (int i = 0; i < count; i++) {
                int x = CoordinatePacker.unpackX(cells[i]), y = CoordinatePacker.unpackY(cells[i]),
                    z = CoordinatePacker.unpackZ(cells[i]);
                keys[i] = (((long) (y - minY) * sizeZ + z - minZ) * sizeX + x - minX) << CODE_BITS | codes[i];
            }
            LongArrays.radixSort(keys);
            // The usual pair is two bytes. Size the final array once, including gaps between distant cells.
            int length = 24;
            long before = 0;
            for (long key : keys) {
                long index = key >> CODE_BITS;
                length += ByteBufUtils.varIntByteCount((int) (index - before))
                    + ByteBufUtils.varIntByteCount((int) key & CODE_MASK);
                before = index;
            }
            byte[] bytes = new byte[length];
            ByteBuf buffer = Unpooled.wrappedBuffer(bytes)
                .clear();
            buffer.writeInt(keys.length);
            buffer.writeInt(minX);
            buffer.writeInt(minY);
            buffer.writeInt(minZ);
            buffer.writeInt(sizeX);
            buffer.writeInt(sizeZ);
            before = 0;
            for (long key : keys) {
                long index = key >> CODE_BITS;
                int delta = (int) (index - before), code = (int) key & CODE_MASK;
                if (((delta | code) & ~127) == 0) buffer.writeShort(delta << 8 | code);
                else {
                    ByteBufUtils.writeVarInt(buffer, delta, VAR_INT_BYTES);
                    ByteBufUtils.writeVarInt(buffer, code, VAR_INT_BYTES);
                }
                before = index;
            }
            return bytes;
        }

        public static Build read(NBTTagCompound tag) {
            Build build = new Build();
            build.time = tag.getLong("Time");
            build.stationTask = tag.getLong("StationTask");
            int[] palette = tag.getIntArray("Kinds");
            // Resolve registry entries once per kind, keeping the on-disk order even after sorting the cells.
            int[] codes = new int[palette.length / 5];
            boolean unchanged = true;
            for (int i = 0; i < codes.length; i++) {
                int p = i * 5;
                codes[i] = Item.getItemById(palette[p]) == null ? -1
                    : build
                        .codeFor(new Kind(palette[p], palette[p + 1], palette[p + 2], palette[p + 3], palette[p + 4]));
                if (codes[i] != i) unchanged = false;
            }
            byte[] data = tag.getByteArray("Cells");
            ByteBuf buffer = Unpooled.wrappedBuffer(data);
            if (buffer.readableBytes() < 24) return build;
            int count = buffer.readInt(), minX = buffer.readInt(), minY = buffer.readInt(), minZ = buffer.readInt(),
                sizeX = Math.max(1, buffer.readInt()), sizeZ = Math.max(1, buffer.readInt());
            build.ensureCapacity(Math.min(count, buffer.readableBytes() / 2));
            long index = 0;
            for (int i = 0; i < count && buffer.isReadable(); i++) {
                index += ByteBufUtils.readVarInt(buffer, VAR_INT_BYTES);
                int code = ByteBufUtils.readVarInt(buffer, VAR_INT_BYTES);
                if (code < 0 || code >= codes.length || codes[code] < 0) continue;
                int x = (int) (index % sizeX), z = (int) (index / sizeX % sizeZ), y = (int) (index / sizeX / sizeZ);
                build.positions.add(CoordinatePacker.pack(minX + x, minY + y, minZ + z));
                build.codes.add(codes[code]);
            }
            if (unchanged && build.size() == count) build.packed = data;
            return build;
        }
    }

    public record Site(UUID owner, int dimension, int x, int y, int z, int machine) {

        public static Site of(UUID owner, ProjectorPlan plan) {
            return new Site(owner, plan.dimension, plan.x, plan.y, plan.z, plan.machine);
        }
    }

    private final Map<Site, List<Build>> builds = new LinkedHashMap<>();

    public ProjectorLedger(String name) {
        super(name);
    }

    public static ProjectorLedger get() {
        return ProjectorServer.savedData(ProjectorLedger.class, NAME, ProjectorLedger::new);
    }

    // A running build writes straight in, so its blocks can be undone even if the server stops before it ends.
    public static Build begin(Site site) {
        return begin(site, 0, 0);
    }

    static Build begin(Site site, long stationTask, int incoming) {
        ProjectorLedger ledger = get();
        if (ledger == null) return new Build();
        // Resurveying a paused station must not split one undo into multiple unrelated builds.
        if (stationTask != 0) {
            Build last = ledger.last(site);
            if (last != null && last.stationTask == stationTask && last.size() + incoming <= ProjectorBatches.limit())
                return last;
        }
        Build build = new Build();
        build.stationTask = stationTask;
        List<Build> list = ledger.builds.remove(site);
        if (list == null) list = new ArrayList<>();
        list.add(build);
        for (int i = 0; list.size() > MAX_BUILDS && i < list.size() - 1;) {
            if (list.get(i)
                .pinned()) i++;
            else list.remove(i);
        }
        ledger.builds.put(site, list);
        ledger.trim(site);
        ledger.markDirty();
        return build;
    }

    // For a dismantle that took the controller, which showed what belongs to the machine, but not all of the rest.
    public void keep(Site site, Build rest) {
        if (rest.size() == 0 || builds.containsKey(site)) return;
        rest.prepareSave();
        builds.put(site, new ArrayList<>(List.of(rest)));
        trim(site);
        markDirty();
    }

    public static void end(Site site, Build build) {
        ProjectorLedger ledger = get();
        if (ledger == null) return;
        List<Build> list = ledger.builds.get(site);
        if (list != null && build.size() == 0) {
            list.remove(build);
            if (list.isEmpty()) ledger.builds.remove(site);
        }
        if (list != null) build.prepareSave();
        ledger.trim(site);
        ledger.markDirty();
    }

    public static void touch() {
        ProjectorLedger ledger = get();
        if (ledger != null) ledger.markDirty();
    }

    public Build last(Site site) {
        List<Build> list = builds.get(site);
        if (list == null) return null;
        // A build that failed before its first block leaves an empty record.
        while (!list.isEmpty() && list.get(list.size() - 1)
            .size() == 0) list.remove(list.size() - 1);
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }

    public List<Build> builds(Site site) {
        List<Build> list = builds.get(site);
        return list == null ? new ArrayList<>() : list;
    }

    static Build forTask(Site site, long task) {
        ProjectorLedger ledger = get();
        List<Build> list = ledger == null ? null : ledger.builds.get(site);
        if (list == null) return null;
        for (int i = list.size() - 1; i >= 0; i--) {
            Build build = list.get(i);
            if (build.stationTask == task && build.size() > 0) return build;
        }
        return null;
    }

    public void replaceLast(Site site, Build rest) {
        replace(site, last(site), rest);
    }

    void replace(Site site, Build source, Build rest) {
        List<Build> list = builds.get(site);
        if (list == null) return;
        int index = list.indexOf(source);
        if (index < 0) return;
        if (rest.size() > 0) {
            rest.stationTask = source.stationTask;
            rest.prepareSave();
            list.set(index, rest);
        } else list.remove(index);
        if (list.isEmpty()) builds.remove(site);
        markDirty();
    }

    public void forget(Site site) {
        if (builds.remove(site) != null) markDirty();
    }

    private void trim(Site current) {
        long expired = System.currentTimeMillis() - KEEP_MILLIS, own = 0, all = 0;
        int sites = 0;
        for (Iterator<Map.Entry<Site, List<Build>>> iterator = builds.entrySet()
            .iterator(); iterator.hasNext();) {
            Map.Entry<Site, List<Build>> entry = iterator.next();
            List<Build> list = entry.getValue();
            list.removeIf(build -> build.time < expired && !build.pinned());
            if (list.isEmpty()) {
                iterator.remove();
                continue;
            }
            long cells = cells(list);
            all += cells;
            if (!entry.getKey()
                .owner()
                .equals(current.owner())) continue;
            own += cells;
            sites++;
        }
        for (Iterator<Map.Entry<Site, List<Build>>> iterator = builds.entrySet()
            .iterator(); iterator.hasNext() && (sites > MAX_SITES || own > MAX_CELLS || all > MAX_TOTAL_CELLS);) {
            Map.Entry<Site, List<Build>> entry = iterator.next();
            boolean mine = entry.getKey()
                .owner()
                .equals(current.owner());
            if (!mine && (all <= MAX_TOTAL_CELLS || ProjectorSession.of(
                entry.getKey()
                    .owner())
                != null)) continue;
            List<Build> list = entry.getValue();
            boolean last = entry.getKey()
                .equals(current);
            for (int i = 0; i < list.size() - (last ? 1 : 0)
                && (all > MAX_TOTAL_CELLS || mine && (sites > MAX_SITES || own > MAX_CELLS));) {
                if (list.get(i)
                    .pinned()) {
                    i++;
                    continue;
                }
                int cells = list.remove(i)
                    .size();
                all -= cells;
                if (mine) own -= cells;
            }
            if (!list.isEmpty()) continue;
            iterator.remove();
            if (mine) sites--;
        }
    }

    private static long cells(List<Build> list) {
        long cells = 0;
        for (Build build : list) cells += build.size();
        return cells;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        builds.clear();
        NBTTagList list = tag.getTagList("Sites", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            Site site = new Site(
                new UUID(entry.getLong("OwnerMost"), entry.getLong("OwnerLeast")),
                entry.getInteger("Dim"),
                entry.getInteger("X"),
                entry.getInteger("Y"),
                entry.getInteger("Z"),
                entry.getInteger("Machine"));
            List<Build> siteBuilds = new ArrayList<>();
            NBTTagList buildList = entry.getTagList("Builds", Constants.NBT.TAG_COMPOUND);
            for (int b = 0; b < buildList.tagCount(); b++) {
                Build build = Build.read(buildList.getCompoundTagAt(b));
                if (build.size() > 0) siteBuilds.add(build);
            }
            if (!siteBuilds.isEmpty()) builds.put(site, siteBuilds);
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<Site, List<Build>> entry : builds.entrySet()) {
            Site site = entry.getKey();
            NBTTagCompound siteTag = new NBTTagCompound();
            siteTag.setLong(
                "OwnerMost",
                site.owner()
                    .getMostSignificantBits());
            siteTag.setLong(
                "OwnerLeast",
                site.owner()
                    .getLeastSignificantBits());
            siteTag.setInteger("Dim", site.dimension());
            siteTag.setInteger("X", site.x());
            siteTag.setInteger("Y", site.y());
            siteTag.setInteger("Z", site.z());
            siteTag.setInteger("Machine", site.machine());
            NBTTagList buildList = new NBTTagList();
            for (Build build : entry.getValue()) buildList.appendTag(build.write());
            siteTag.setTag("Builds", buildList);
            list.appendTag(siteTag);
        }
        tag.setTag("Sites", list);
    }
}
