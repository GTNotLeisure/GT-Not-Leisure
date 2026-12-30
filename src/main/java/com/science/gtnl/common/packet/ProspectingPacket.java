package com.science.gtnl.common.packet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnllib.network.ClientboundPacket;
import com.science.gtnl.client.detrav.DetravMapTexture;
import com.science.gtnl.client.gui.detrav.DetravScannerGUI;
import com.science.gtnl.common.gui.GTNLGuiHandler;
import com.science.gtnl.utils.ColorUtils;
import com.science.gtnl.utils.enums.GuiType;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import detrav.utils.FluidColors;
import gregtech.api.interfaces.IOreMaterial;
import gregtech.common.ores.OreManager;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.Long2ShortMaps;
import it.unimi.dsi.fastutil.longs.Long2ShortOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ShortOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIntImmutablePair;
import it.unimi.dsi.fastutil.objects.ObjectIntPair;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;

public class ProspectingPacket extends ClientboundPacket {

    public static final int MODE_BIG_ORES = 0;
    public static final int MODE_ALL_ORES = 1;
    public static final int MODE_FLUIDS = 2;
    public static final int MODE_POLLUTION = 3;
    private static final int DEFAULT_COLOR = ColorUtils.prospectorScanGray.getColor();
    public static final int MAX_COMPRESSED_PAYLOAD_SIZE = 2_000_000;

    public int chunkX;
    public int chunkZ;
    public int posX;
    public int posZ;
    public int size;
    public int ptype;
    public final Long2ShortOpenHashMap map = new Long2ShortOpenHashMap();
    public final Short2ObjectOpenHashMap<ObjectIntPair<String>> objects = new Short2ObjectOpenHashMap<>();
    public final Short2ObjectOpenHashMap<String> oreMaterialNames = new Short2ObjectOpenHashMap<>();
    private final Short2ObjectOpenHashMap<ItemStack> itemStacks = new Short2ObjectOpenHashMap<>();
    private final Short2ObjectOpenHashMap<FluidStack> fluidStacks = new Short2ObjectOpenHashMap<>();
    private final Object2ShortOpenHashMap<String> nameLookup = new Object2ShortOpenHashMap<>();
    private final Long2ShortOpenHashMap blockIds = new Long2ShortOpenHashMap();
    private short nextId;

    public ProspectingPacket() {}

    public ProspectingPacket(int chunkX, int chunkZ, int posX, int posZ, int size, int ptype) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.posX = posX;
        this.posZ = posZ;
        this.size = size;
        this.ptype = ptype;
    }

    @Override
    protected void read(ByteBuf buf) {
        int compressedLength = buf.readInt();
        if (compressedLength < 0 || compressedLength > buf.readableBytes()
            || compressedLength > MAX_COMPRESSED_PAYLOAD_SIZE) {
            throw new IllegalArgumentException("Invalid compressed prospecting payload length");
        }
        byte[] compressed = new byte[compressedLength];
        buf.readBytes(compressed);

        ByteBuf rawBuffer = Unpooled.wrappedBuffer(decompress(compressed));
        try {
            readRaw(rawBuffer);
        } finally {
            rawBuffer.release();
        }
    }

    @Override
    protected void write(ByteBuf buf) {
        byte[] compressed = compress();
        buf.writeInt(compressed.length);
        buf.writeBytes(compressed);
    }

    public int getPayloadSize() {
        return Integer.BYTES + compress().length;
    }

    public boolean trimToPayloadLimit(int maxPayloadSize) {
        if (fitsPayload(maxPayloadSize)) {
            return true;
        }
        if (ptype == MODE_BIG_ORES || ptype == MODE_ALL_ORES) {
            collapseToTopVisibleLayer();
            pruneUnusedObjects();
            if (fitsPayload(maxPayloadSize)) {
                return true;
            }
            for (int sampleStep = 2; sampleStep <= 64; sampleStep <<= 1) {
                downsampleColumns(sampleStep);
                pruneUnusedObjects();
                if (fitsPayload(maxPayloadSize)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void readRaw(ByteBuf buf) {
        chunkX = buf.readInt();
        chunkZ = buf.readInt();
        posX = buf.readInt();
        posZ = buf.readInt();
        size = buf.readInt();
        ptype = buf.readInt();

        objects.clear();
        oreMaterialNames.clear();
        itemStacks.clear();
        fluidStacks.clear();
        nameLookup.clear();
        blockIds.clear();
        nextId = 0;
        int itemCount = readObjectCount(buf);
        itemStacks.ensureCapacity(itemCount);
        objects.ensureCapacity(itemCount);
        for (int i = 0; i < itemCount; i++) {
            short objectId = buf.readShort();
            ItemStack stack = ByteBufUtils.readItemStack(buf);
            if (stack != null) {
                itemStacks.put(objectId, stack);
                addClientItemObject(objectId, stack);
            }
            nextId = (short) Math.max(nextId, objectId + 1);
        }

        int fluidCount = readObjectCount(buf);
        fluidStacks.ensureCapacity(fluidCount);
        for (int i = 0; i < fluidCount; i++) {
            short objectId = buf.readShort();
            NBTTagCompound tag = ByteBufUtils.readTag(buf);
            FluidStack fluid = tag == null ? null : FluidStack.loadFluidStackFromNBT(tag);
            if (fluid != null && fluid.getFluid() != null) {
                fluidStacks.put(objectId, fluid);
                addClientFluidObject(objectId, fluid);
            }
            nextId = (short) Math.max(nextId, objectId + 1);
        }

        map.clear();
        int mapCount = buf.readInt();
        if (mapCount < 0 || mapCount > buf.readableBytes() / (Long.BYTES + Short.BYTES)) {
            throw new IllegalArgumentException("Invalid prospecting coordinate count");
        }
        map.ensureCapacity(mapCount);
        for (int i = 0; i < mapCount; i++) {
            map.put(buf.readLong(), buf.readShort());
        }
    }

    private static int readObjectCount(ByteBuf buf) {
        int count = buf.readInt();
        if (count < 0 || count > 1 << Short.SIZE || count > buf.readableBytes() / Short.BYTES) {
            throw new IllegalArgumentException("Invalid prospecting object count");
        }
        return count;
    }

    private ByteBuf newRawBuffer() {
        int coordinateBytes = map.size() * (Long.BYTES + Short.BYTES);
        // Six header fields, three counts and an estimate for variable-length item and fluid records.
        return Unpooled.buffer(9 * Integer.BYTES + coordinateBytes + 16 * objects.size());
    }

    private boolean fitsPayload(int limit) {
        ByteBuf raw = newRawBuffer();
        try {
            writeRaw(raw);
            // Leave ample room for framing and DEFLATE overhead. Only borderline packets need a trial compression.
            if (raw.readableBytes() <= limit / 2 && limit >= 128) return true;
            return Integer.BYTES + gzip(raw).length <= limit;
        } finally {
            raw.release();
        }
    }

    private byte[] compress() {
        ByteBuf raw = newRawBuffer();
        try {
            writeRaw(raw);
            return gzip(raw);
        } finally {
            raw.release();
        }
    }

    private static byte[] gzip(ByteBuf raw) {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(raw.readableBytes(), 65536));
        try (GZIPOutputStream gzip = new GZIPOutputStream(output, 8192)) {
            raw.readBytes(gzip, raw.readableBytes());
        } catch (IOException e) {
            throw new IllegalStateException("Unable to compress prospecting packet", e);
        }
        return output.toByteArray();
    }

    private static byte[] decompress(byte[] compressed) {
        try (ByteArrayInputStream input = new ByteArrayInputStream(compressed);
            GZIPInputStream gzip = new GZIPInputStream(input);
            ByteArrayOutputStream output = new ByteArrayOutputStream(compressed.length * 2)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = gzip.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to decompress prospecting packet", e);
        }
    }

    private void writeRaw(ByteBuf buf) {
        buf.writeInt(chunkX);
        buf.writeInt(chunkZ);
        buf.writeInt(posX);
        buf.writeInt(posZ);
        buf.writeInt(size);
        buf.writeInt(ptype);

        buf.writeInt(itemStacks.size());
        for (Short2ObjectMap.Entry<ItemStack> entry : itemStacks.short2ObjectEntrySet()) {
            short objectId = entry.getShortKey();
            buf.writeShort(objectId);
            ByteBufUtils.writeItemStack(buf, entry.getValue());
        }

        buf.writeInt(fluidStacks.size());
        for (Short2ObjectMap.Entry<FluidStack> entry : fluidStacks.short2ObjectEntrySet()) {
            buf.writeShort(entry.getShortKey());
            ByteBufUtils.writeTag(
                buf,
                entry.getValue()
                    .writeToNBT(new NBTTagCompound()));
        }

        buf.writeInt(map.size());
        for (var entry : Long2ShortMaps.fastIterable(map)) {
            buf.writeLong(entry.getLongKey());
            buf.writeShort(entry.getShortValue());
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void handleClient(Minecraft minecraft) {
        DetravScannerGUI.newMap(new DetravMapTexture(this));
        openProspectorGUI();
    }

    @SideOnly(Side.CLIENT)
    public void openProspectorGUI() {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        GTNLGuiHandler.openGui(
            player,
            GuiType.DetravScannerGUI,
            null,
            player.worldObj,
            (int) player.posX,
            (int) player.posY,
            (int) player.posZ);
    }

    public void addBlock(int worldX, int worldY, int worldZ, Block block, int meta) {
        final long cacheKey = ((long) Block.getIdFromBlock(block) << 32) | (meta & 0xFFFFFFFFL);
        short objectId = blockIds.getOrDefault(cacheKey, (short) -1);
        if (objectId == -1) {
            objectId = getOrCreateItemObjectId(getObjectKey(block, meta), block, meta);
            blockIds.put(cacheKey, objectId);
        }
        int relativeX = worldX - (chunkX - size) * 16;
        int relativeZ = worldZ - (chunkZ - size) * 16;
        map.put(CoordinatePacker.pack(relativeX, worldY, relativeZ), objectId);
    }

    private static String getObjectKey(Block block, int meta) {
        try (var info = OreManager.getOreInfo(block, meta)) {
            if (info != null && info.material != null) {
                return "ore:" + info.material.getClass()
                    .getName() + ':' + info.material.getInternalName() + (info.isSmall ? ":small" : "");
            }
        }
        return "block:" + Block.blockRegistry.getNameForObject(block) + ':' + meta;
    }

    public void addFluid(int chunkX, int chunkZ, @Nullable FluidStack fluid) {
        if (fluid == null || fluid.getFluid() == null) {
            return;
        }
        int relativeChunkX = chunkX - (this.chunkX - size);
        int relativeChunkZ = chunkZ - (this.chunkZ - size);
        String objectKey = "fluid:" + fluid.getFluidID();
        short objectId = getOrCreateFluidObject(objectKey, fluid);

        int lower = fluid.amount & 0xFFFF;
        int upper = fluid.amount >>> 16;
        map.put(CoordinatePacker.pack(relativeChunkX, 0, relativeChunkZ), objectId);
        map.put(CoordinatePacker.pack(relativeChunkX, 1, relativeChunkZ), (short) lower);
        map.put(CoordinatePacker.pack(relativeChunkX, 2, relativeChunkZ), (short) upper);
    }

    public void addPollution(int chunkX, int chunkZ, int amount) {
        int relativeChunkX = chunkX - (this.chunkX - size);
        int relativeChunkZ = chunkZ - (this.chunkZ - size);

        int lower = amount & 0xFFFF;
        int upper = amount >>> 16;
        map.put(CoordinatePacker.pack(relativeChunkX, 1, relativeChunkZ), (short) lower);
        map.put(CoordinatePacker.pack(relativeChunkX, 2, relativeChunkZ), (short) upper);
    }

    public int getAmount(int relativeChunkX, int relativeChunkZ) {
        int lower = Short.toUnsignedInt(map.get(CoordinatePacker.pack(relativeChunkX, 1, relativeChunkZ)));
        int upper = Short.toUnsignedInt(map.get(CoordinatePacker.pack(relativeChunkX, 2, relativeChunkZ)));
        return (upper << 16) | lower;
    }

    public int getSize() {
        return (size * 2 + 1) * 16;
    }

    public String getOreMaterialName(short objectId) {
        return oreMaterialNames.getOrDefault(objectId, "");
    }

    public int getObjectColor(short objectId) {
        ObjectIntPair<String> object = objects.get(objectId);
        return object == null ? DEFAULT_COLOR : object.rightInt();
    }

    private short getOrCreateFluidObject(String objectKey, FluidStack fluid) {
        if (nameLookup.containsKey(objectKey)) {
            return nameLookup.getShort(objectKey);
        }
        short objectId = nextId++;
        nameLookup.put(objectKey, objectId);
        fluidStacks.put(objectId, fluid.copy());
        objects.put(objectId, ObjectIntImmutablePair.of(objectKey, DEFAULT_COLOR));
        oreMaterialNames.put(objectId, "");
        return objectId;
    }

    private short getOrCreateItemObjectId(String objectKey, Block block, int meta) {
        if (nameLookup.containsKey(objectKey)) {
            return nameLookup.getShort(objectKey);
        }
        short objectId = nextId++;
        nameLookup.put(objectKey, objectId);
        itemStacks.put(objectId, new ItemStack(block, 1, meta));
        objects.put(objectId, ObjectIntImmutablePair.of(objectKey, DEFAULT_COLOR));
        oreMaterialNames.put(objectId, "");
        return objectId;
    }

    private void addClientItemObject(short objectId, ItemStack stack) {
        String name = stack.getDisplayName();
        IOreMaterial material = OreManager.getMaterial(stack);
        short[] rgba = material == null ? null : material.getRGBA();
        objects.put(objectId, ObjectIntImmutablePair.of(name, rgbaToColor(rgba)));
        oreMaterialNames.put(objectId, material == null ? "" : material.getInternalName());
        nameLookup.put(name, objectId);
    }

    private void addClientFluidObject(short objectId, FluidStack fluid) {
        String name = fluid.getLocalizedName();
        objects.put(objectId, ObjectIntImmutablePair.of(name, rgbaToColor(FluidColors.getColor(fluid.getFluidID()))));
        oreMaterialNames.put(objectId, "");
        nameLookup.put(name, objectId);
    }

    private void collapseToTopVisibleLayer() {
        int width = getSize();
        short[] topY = new short[width * width];
        var coordinates = map.keySet();
        for (var it = coordinates.iterator(); it.hasNext();) {
            long coordinate = it.nextLong();
            int x = CoordinatePacker.unpackX(coordinate);
            int z = CoordinatePacker.unpackZ(coordinate);
            if (x < 0 || z < 0 || x >= width || z >= width) {
                it.remove();
                continue;
            }
            int column = x + z * width;
            topY[column] = (short) Math.max(topY[column], CoordinatePacker.unpackY(coordinate));
        }

        // Keep the original packed coordinates and IDs. A column index is not a packed block position.
        for (var it = coordinates.iterator(); it.hasNext();) {
            long coordinate = it.nextLong();
            int column = CoordinatePacker.unpackX(coordinate) + CoordinatePacker.unpackZ(coordinate) * width;
            if (CoordinatePacker.unpackY(coordinate) != topY[column]) it.remove();
        }
    }

    private void pruneUnusedObjects() {
        var used = new ShortOpenHashSet(objects.size());
        short maxId = -1;
        var ids = map.values();
        for (var it = ids.iterator(); it.hasNext();) {
            short id = it.nextShort();
            if (!used.add(id)) continue;
            if (used.size() == objects.size()) return;
            maxId = (short) Math.max(maxId, id);
        }

        blockIds.clear();
        objects.keySet()
            .retainAll(used);
        oreMaterialNames.keySet()
            .retainAll(used);
        itemStacks.keySet()
            .retainAll(used);
        fluidStacks.keySet()
            .retainAll(used);
        nameLookup.values()
            .retainAll(used);
        nextId = (short) (maxId + 1);
    }

    private void downsampleColumns(int sampleStep) {
        for (var it = map.keySet()
            .iterator(); it.hasNext();) {
            long coordinate = it.nextLong();
            if (CoordinatePacker.unpackX(coordinate) % sampleStep != 0
                || CoordinatePacker.unpackZ(coordinate) % sampleStep != 0) {
                it.remove();
            }
        }
    }

    private static int rgbaToColor(short[] rgba) {
        if (rgba == null || rgba.length < 3) {
            return DEFAULT_COLOR;
        }
        return (0xFF << 24) | ((rgba[0] & 0xFF) << 16) | ((rgba[1] & 0xFF) << 8) | (rgba[2] & 0xFF);
    }
}
