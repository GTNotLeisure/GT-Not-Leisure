package com.science.gtnl.common.projector;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.Deflater;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.util.Vec3;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStartPacket;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.projector.ProjectorArrangement.Cell;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

public class ProjectorBroadcast {

    public static final int VIEW_RANGE = 128, MAX_START_BYTES = StructureAnimationStartPacket.MAX_START_BYTES;
    // Their prepare reads the world, so it must run on the server thread.
    private static final Set<StructureAnimationStyle> READS_WORLD = EnumSet
        .of(StructureAnimationStyle.SUMMON, StructureAnimationStyle.ORBITAL);

    public record Kinds(byte[] deflated, int[] items, int[] damages) {}

    public record Viewpoint(int dimension, double x, double z, double lookX, double lookZ) {

        public static Viewpoint of(EntityPlayerMP player) {
            Vec3 look = player.getLookVec();
            return new Viewpoint(player.dimension, player.posX, player.posZ, look.xCoord, look.zCoord);
        }
    }

    public record Box(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ) {

        public static Box of(List<Cell> cells) {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE,
                maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (Cell cell : cells) {
                minX = Math.min(minX, cell.x());
                minY = Math.min(minY, cell.y());
                minZ = Math.min(minZ, cell.z());
                maxX = Math.max(maxX, cell.x());
                maxY = Math.max(maxY, cell.y());
                maxZ = Math.max(maxZ, cell.z());
            }
            return new Box(minX, minY, minZ, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        }

        public int maxX() {
            return minX + sizeX - 1;
        }

        public int maxY() {
            return minY + sizeY - 1;
        }

        public int maxZ() {
            return minZ + sizeZ - 1;
        }

        /** Whether the box or its light can reach into these chunks. */
        public boolean reaches(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
            return (minX >> 4) - 1 <= maxChunkX && (maxX() >> 4) + 1 >= minChunkX
                && (minZ >> 4) - 1 <= maxChunkZ
                && (maxZ() >> 4) + 1 >= minChunkZ;
        }

        public boolean contains(int x, int y, int z) {
            return x >= minX && y >= minY && z >= minZ && x <= maxX() && y <= maxY() && z <= maxZ();
        }

        public int index(int x, int y, int z) {
            return ((y - minY) * sizeZ + (z - minZ)) * sizeX + (x - minX);
        }

        public boolean fits() {
            return sizeX <= StructureAnimationStartPacket.MAX_SIDE && sizeY <= StructureAnimationStartPacket.MAX_SIDE
                && sizeZ <= StructureAnimationStartPacket.MAX_SIDE
                && (long) sizeX * sizeY * sizeZ <= 4_000_000;
        }

        public boolean inView(Entity entity) {
            return ProjectorServer.distanceSq(entity, minX, minY, minZ, maxX(), maxY(), maxZ())
                <= VIEW_RANGE * VIEW_RANGE;
        }
    }

    public static class Show {

        public final StructureAnimationStyle style;
        public final StructureAnimationStyle.Site site;
        public final Kinds kinds;
        public final boolean reversed;
        public final int[] frontCells;
        public final byte[] fronts;
        public final int[] order;
        public final List<UUID> viewers = new ArrayList<>();
        public Start header;
        public byte[] extra;
        public int placingTick;

        public static Show of(StructureAnimationStyle style, List<Cell> cells, Box box, Viewpoint viewpoint,
            int originX, int originY, int originZ, int facing, boolean reversed) {
            if (!ProjectorBatches.canAnimate(box, cells.size())) return null;
            Kinds kinds = kindsOf(cells, box);
            if (kinds == null) return null;
            int[][] coordinates = coordinates(cells);
            return new Show(
                style,
                new StructureAnimationStyle.Site(
                    viewpoint.dimension(),
                    box.minX(),
                    box.minY(),
                    box.minZ(),
                    box.sizeX(),
                    box.sizeY(),
                    box.sizeZ(),
                    coordinates[0],
                    coordinates[1],
                    coordinates[2],
                    originX,
                    originY,
                    originZ,
                    facing,
                    viewpoint.x(),
                    viewpoint.z(),
                    viewpoint.lookX(),
                    viewpoint.lookZ()),
                kinds,
                cells,
                box,
                reversed);
        }

        private Show(StructureAnimationStyle style, StructureAnimationStyle.Site site, Kinds kinds, List<Cell> cells,
            Box box, boolean reversed) {
            this.style = style;
            this.site = site;
            this.kinds = kinds;
            this.reversed = reversed;
            IntArrayList frontCells = new IntArrayList();
            ByteArrayList fronts = new ByteArrayList();
            for (Cell cell : cells) {
                if (cell.front() < 0) continue;
                frontCells.add(box.index(cell.x(), cell.y(), cell.z()));
                fronts.add(cell.front());
            }
            this.frontCells = frontCells.toIntArray();
            this.fronts = fronts.toByteArray();
            if (!READS_WORLD.contains(style)) prepare();
            order = reversed ? null : style.order(site);
        }

        private void prepare() {
            ByteBuf buffer = Unpooled.buffer();
            try {
                placingTick = style.prepare(site, buffer);
                extra = new byte[buffer.readableBytes()];
                buffer.readBytes(extra);
            } finally {
                buffer.release();
            }
        }

        public void open(int id, EntityPlayerMP owner, Box box) {
            if (extra == null) prepare();
            header = new Start(
                id,
                site.dimension(),
                site.minX(),
                site.minY(),
                site.minZ(),
                site.sizeX(),
                site.sizeY(),
                site.sizeZ(),
                kinds.deflated(),
                kinds.items(),
                kinds.damages(),
                frontCells,
                fronts,
                site.controllerX(),
                site.controllerY(),
                site.controllerZ(),
                site.facing(),
                style,
                site.xs().length,
                placingTick,
                false,
                0,
                reversed);
            for (Object entry : owner.worldObj.playerEntities) {
                if (entry instanceof EntityPlayerMP other && (other == owner || box.inView(other)))
                    show(other, other == owner, 0);
            }
        }

        public void show(EntityPlayerMP viewer, boolean own, int ticks) {
            viewers.add(viewer.getUniqueID());
            ScienceNotLeisure.network.sendTo(new StructureAnimationStartPacket(header.as(own, ticks), extra), viewer);
        }

        public void send(StructureAnimationStatePacket packet) {
            for (UUID id : viewers) {
                EntityPlayerMP viewer = ProjectorServer.playerOf(id);
                if (viewer != null) ScienceNotLeisure.network.sendTo(packet, viewer);
            }
        }
    }

    private ProjectorBroadcast() {}

    public static int[][] coordinates(List<Cell> cells) {
        int[] xs = new int[cells.size()], ys = new int[xs.length], zs = new int[xs.length];
        for (int i = 0; i < xs.length; i++) {
            Cell cell = cells.get(i);
            xs[i] = cell.x();
            ys[i] = cell.y();
            zs[i] = cell.z();
        }
        return new int[][] { xs, ys, zs };
    }

    public static Kinds kindsOf(List<Cell> cells, Box box) {
        Long2IntOpenHashMap palette = new Long2IntOpenHashMap();
        IntArrayList items = new IntArrayList(), damages = new IntArrayList();
        byte[] raw = new byte[box.sizeX() * box.sizeY() * box.sizeZ() * 2];
        for (Cell cell : cells) {
            int item = Item.getIdFromItem(
                cell.stack()
                    .getItem()),
                damage = cell.stack()
                    .getItemDamage() & 0xFFFF;
            int code = palette.computeIfAbsent(((long) item << 16) | damage, k -> {
                items.add(item);
                damages.add(damage);
                return Math.min(items.size(), StructureAnimationStartPacket.MAX_KINDS);
            });
            int index = box.index(cell.x(), cell.y(), cell.z()) * 2;
            raw[index] = (byte) (code >> 8);
            raw[index + 1] = (byte) code;
        }
        if (items.size() > StructureAnimationStartPacket.MAX_KINDS) return null;
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, raw.length / 32));
            byte[] buffer = new byte[65536];
            while (!deflater.finished()) {
                int size = deflater.deflate(buffer);
                if (out.size() + size > MAX_START_BYTES) return null;
                out.write(buffer, 0, size);
            }
            return new Kinds(out.toByteArray(), items.toIntArray(), damages.toIntArray());
        } finally {
            deflater.end();
        }
    }
}
