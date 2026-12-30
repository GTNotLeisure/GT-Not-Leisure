package com.science.gtnl.client.detrav;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResourceManager;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.common.packet.ProspectingPacket;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.util.GTUtility;
import it.unimi.dsi.fastutil.longs.Long2ShortMaps;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;

@SideOnly(Side.CLIENT)
public class DetravMapTexture extends AbstractTexture {

    public static final String ALL_ORES = "All";

    public final ProspectingPacket packet;
    public int width = -1;
    public int height = -1;
    public boolean invert;

    private String selected = ALL_ORES;
    private short[] topId;
    private int[] topY;

    public DetravMapTexture(ProspectingPacket packet) {
        this.packet = packet;
    }

    private BufferedImage getImage() {
        int backgroundColor = invert ? Color.GRAY.getRGB() : Color.WHITE.getRGB();
        int blockSize = packet.getSize();
        int chunkSize = packet.size * 2 + 1;

        topId = null;
        topY = null;

        BufferedImage image = new BufferedImage(blockSize, blockSize, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = ((DataBufferInt) image.getRaster()
            .getDataBuffer()).getData();
        Arrays.fill(pixels, backgroundColor);

        int playerX = packet.posX - (packet.chunkX - packet.size) * 16 - 1;
        int playerZ = packet.posZ - (packet.chunkZ - packet.size) * 16 - 1;

        switch (packet.ptype) {
            case ProspectingPacket.MODE_BIG_ORES, ProspectingPacket.MODE_ALL_ORES -> drawOreTexture(pixels, blockSize);
            case ProspectingPacket.MODE_FLUIDS -> drawFluidTexture(pixels, chunkSize);
            case ProspectingPacket.MODE_POLLUTION -> drawPollutionTexture(pixels, chunkSize, backgroundColor);
            default -> {}
        }
        drawOverlay(pixels, blockSize, playerX, playerZ);
        return image;
    }

    private static void drawOverlay(int[] pixels, int width, int playerX, int playerZ) {
        for (int z = 0; z < width; z++) {
            int start = z * width;
            int step = z % 16 == 0 ? 1 : 16;
            for (int i = start; i < start + width; i += step) {
                pixels[i] = halfBrightness(pixels[i]);
            }
            if (z == playerZ) {
                for (int i = start; i < start + width; i++) {
                    pixels[i] = highlight(pixels[i]);
                }
            } else if (playerX >= 0 && playerX < width) {
                int i = start + playerX;
                pixels[i] = highlight(pixels[i]);
            }
        }
    }

    private static int halfBrightness(int color) {
        return (color & 0xFF000000) | ((color & 0x00FEFEFE) >>> 1);
    }

    private static int highlight(int color) {
        int red = ((color >>> 16 & 255) + 255) / 2;
        return (color & 0xFF000000) | (red << 16) | ((color & 0xFEFE) >>> 1);
    }

    private void drawOreTexture(int[] pixels, int blockSize) {
        topId = new short[pixels.length];
        Arrays.fill(topId, (short) -1);
        topY = new int[pixels.length];

        final ShortSet selectedIds = findSelectedObjectIds();

        for (var entry : Long2ShortMaps.fastIterable(packet.map)) {
            if (selectedIds != null && !selectedIds.contains(entry.getShortValue())) {
                continue;
            }

            long coordinate = entry.getLongKey();
            int x = CoordinatePacker.unpackX(coordinate);
            int y = CoordinatePacker.unpackY(coordinate);
            int z = CoordinatePacker.unpackZ(coordinate);
            if (x < 0 || z < 0 || x >= blockSize || z >= blockSize) continue;
            int index = x + z * blockSize;
            if (y < topY[index]) continue;
            topId[index] = entry.getShortValue();
            topY[index] = y;
            pixels[index] = packet.getObjectColor(entry.getShortValue());
        }
    }

    private void drawFluidTexture(int[] pixels, int chunkSize) {
        int maxAmount = 1;
        for (int chunkZ = 0; chunkZ < chunkSize; chunkZ++) {
            for (int chunkX = 0; chunkX < chunkSize; chunkX++) {
                if (!matchesFilter(chunkX, chunkZ)) {
                    continue;
                }
                maxAmount = Math.max(maxAmount, packet.getAmount(chunkX, chunkZ));
            }
        }

        for (int chunkZ = 0; chunkZ < chunkSize; chunkZ++) {
            for (int chunkX = 0; chunkX < chunkSize; chunkX++) {
                if (!matchesFilter(chunkX, chunkZ)) {
                    continue;
                }
                int amount = packet.getAmount(chunkX, chunkZ);
                if (amount <= 0) {
                    continue;
                }

                short objectId = packet.map.get(CoordinatePacker.pack(chunkX, 0, chunkZ));
                int fill = Math.max(1, Math.round(16F * amount / maxAmount));
                fillChunk(pixels, chunkSize, chunkX, chunkZ, fill, packet.getObjectColor(objectId));
            }
        }
    }

    private static void fillChunk(int[] pixels, int chunkSize, int chunkX, int chunkZ, int rows, int color) {
        int width = chunkSize * 16;
        int start = ((chunkZ + 1) * 16 - rows) * width + chunkX * 16;
        for (int row = 0; row < rows; row++, start += width) {
            Arrays.fill(pixels, start, start + 16, color);
        }
    }

    private boolean matchesFilter(int chunkX, int chunkZ) {
        int objectId = packet.map.get(CoordinatePacker.pack(chunkX, 0, chunkZ));
        var object = packet.objects.get((short) objectId);
        if (object == null) {
            return false;
        }
        return ALL_ORES.equals(selected) || selected.equals(object.left());
    }

    private void drawPollutionTexture(int[] pixels, int chunkSize, int backgroundColor) {
        for (int chunkZ = 0; chunkZ < chunkSize; chunkZ++) {
            for (int chunkX = 0; chunkX < chunkSize; chunkX++) {
                int amount = packet.getAmount(chunkX, chunkZ);
                if (amount == 0) {
                    continue;
                }
                float multiplier = amount / 500000f;
                if (!invert) {
                    multiplier = 1f - multiplier;
                }
                multiplier = GTUtility.clamp(multiplier, 0, 1);
                int gray = (int) ((backgroundColor & 255) * multiplier);
                fillChunk(pixels, chunkSize, chunkX, chunkZ, 16, 0xFF000000 | gray * 0x010101);
            }
        }
    }

    private ShortSet findSelectedObjectIds() {
        if (ALL_ORES.equals(selected)) {
            return null;
        }
        final ShortSet ids = new ShortOpenHashSet();
        for (var entry : packet.objects.short2ObjectEntrySet()) {
            if (selected.equals(
                entry.getValue()
                    .left())) {
                ids.add(entry.getShortKey());
            }
        }
        return ids;
    }

    public String getTopOreName(int x, int z) {
        short objectId = getTopOreObjectId(x, z);
        if (objectId < 0) {
            return null;
        }
        var object = packet.objects.get(objectId);
        return object == null ? null : object.left();
    }

    public int getTopOreY(int x, int z) {
        int blockSize = packet.getSize();
        if (topY == null || x < 0 || z < 0 || x >= blockSize || z >= blockSize) {
            return 0;
        }
        return topY[x + z * blockSize];
    }

    public int getTopOreColor(int x, int z) {
        short objectId = getTopOreObjectId(x, z);
        return objectId < 0 ? 0 : packet.getObjectColor(objectId);
    }

    public String getTopOreMaterialName(int x, int z) {
        short objectId = getTopOreObjectId(x, z);
        return objectId < 0 ? "" : packet.getOreMaterialName(objectId);
    }

    private short getTopOreObjectId(int x, int z) {
        int blockSize = packet.getSize();
        if (topId == null || x < 0 || z < 0 || x >= blockSize || z >= blockSize) {
            return -1;
        }
        return topId[x + z * blockSize];
    }

    @Override
    public void loadTexture(IResourceManager resourceManager) {
        deleteGlTexture();
        if (packet != null) {
            int textureId = getGlTextureId();
            if (textureId < 0) {
                return;
            }
            TextureUtil.uploadTextureImageAllocate(textureId, getImage(), false, false);
            width = packet.getSize();
            height = packet.getSize();
        }
    }

    public void loadTexture(IResourceManager resourceManager, boolean inverted) {
        this.invert = inverted;
        loadTexture(resourceManager);
    }

    public void loadTexture(IResourceManager resourceManager, String selection, boolean inverted) {
        this.selected = selection;
        loadTexture(resourceManager, inverted);
    }

    public int glBindTexture() {
        if (glTextureId < 0) {
            return glTextureId;
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, getGlTextureId());
        return glTextureId;
    }

    public void draw(int x, int y) {
        draw(x, y, 1F);
    }

    public void draw(float x, float y, float scale) {
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        float scaledWidth = width * scale;
        float scaledHeight = height * scale;
        tessellator.addVertexWithUV(x, y + scaledHeight, 0, 0F, 1F);
        tessellator.addVertexWithUV(x + scaledWidth, y + scaledHeight, 0, 1F, 1F);
        tessellator.addVertexWithUV(x + scaledWidth, y, 0, 1F, 0F);
        tessellator.addVertexWithUV(x, y, 0, 0F, 0F);
        tessellator.draw();
    }
}
