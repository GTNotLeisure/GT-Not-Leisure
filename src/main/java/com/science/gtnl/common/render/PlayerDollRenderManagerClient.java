package com.science.gtnl.common.render;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.model.AdvancedModelLoader;
import net.minecraftforge.client.model.IModelCustom;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class PlayerDollRenderManagerClient {

    public static final Map<String, ResourceLocation> TEXTURE_SKIN_CACHE = new ConcurrentHashMap<>();
    public static final Map<String, ResourceLocation> TEXTURE_CAPE_CACHE = new ConcurrentHashMap<>();
    public static final Map<String, BufferedImage> TEXTURE_PENDING = new ConcurrentHashMap<>();
    public static final Map<String, Boolean> SKIN_MODEL = new ConcurrentHashMap<>();
    public static final Map<String, Integer> UPLOADED_TEXTURE_ID = new ConcurrentHashMap<>();
    private static final Map<String, FutureTask<JsonObject>> PROFILE_TEXTURES = CacheBuilder.newBuilder()
        .maximumSize(512)
        .expireAfterWrite(5, TimeUnit.MINUTES)
        .<String, FutureTask<JsonObject>>build()
        .asMap();

    public static final ResourceLocation DEFAULT_SKIN = new ResourceLocation(RESOURCE_ROOT_ID + ":models/skin.png");
    public static final ResourceLocation DEFAULT_CAPE = new ResourceLocation(RESOURCE_ROOT_ID + ":models/cape.png");

    public static final IModelCustom MODEL = AdvancedModelLoader
        .loadModel(new ResourceLocation(RESOURCE_ROOT_ID + ":models/player_doll.obj"));

    public static final File SKIN_DIR = new File("config/GTNotLeisure/skin");
    public static final File CAPE_DIR = new File("config/GTNotLeisure/cape");
    public static final File CUSTOM_SKIN_DIR = new File("config/GTNotLeisure/custom_skin");
    public static final File CUSTOM_CAPE_DIR = new File("config/GTNotLeisure/custom_cape");

    static {
        SKIN_DIR.mkdirs();
        CAPE_DIR.mkdirs();
        CUSTOM_SKIN_DIR.mkdirs();
        CUSTOM_CAPE_DIR.mkdirs();
        SKIN_MODEL.put("models/skin.png", false);
    }

    public static void clearTextures() {
        PROFILE_TEXTURES.clear();
        TEXTURE_SKIN_CACHE.clear();
        TEXTURE_CAPE_CACHE.clear();
        TEXTURE_PENDING.clear();
        SKIN_MODEL.clear();
        SKIN_MODEL.put("models/skin.png", false);
        for (int id : UPLOADED_TEXTURE_ID.values()) TextureUtil.deleteTexture(id);
        UPLOADED_TEXTURE_ID.clear();
    }

    public static void renderModel(ResourceLocation skin, ResourceLocation cape, byte mode) {
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT);
        try {
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glDepthMask(true);
            // Discard empty texels before they can occlude the skin or write black into a GUI framebuffer.
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0f);
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper.glBlendFunc(
                GL11.GL_SRC_ALPHA,
                GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE,
                GL11.GL_ONE_MINUS_SRC_ALPHA);

            renderSkin(skin == null ? DEFAULT_SKIN : skin);
            if (mode == 1 || mode == 2) {
                bindTexture(cape == null ? DEFAULT_CAPE : cape);
                if (mode == 1) MODEL.renderPart("Cape");
                else {
                    MODEL.renderPart("Elytra_Right");
                    MODEL.renderPart("Elytra_Left");
                }
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static void renderSkin(ResourceLocation skin) {
        bindTexture(skin);
        boolean steve = getOrPutSkinModel(
            skin.getResourcePath()
                .replace("texture_skin_", ""));
        MODEL.renderPart("Body");
        MODEL.renderPart("Head");
        MODEL.renderPart("Left_Leg");
        MODEL.renderPart("Right_Leg");
        MODEL.renderPart(steve ? "Left_Arm" : "Left_Arm_Alex");
        MODEL.renderPart(steve ? "Right_Arm" : "Right_Arm_Alex");

        MODEL.renderPart("Body_Layer");
        MODEL.renderPart("Head_Layer");
        MODEL.renderPart("Left_Leg_Layer");
        MODEL.renderPart("Right_Leg_Layer");
        MODEL.renderPart(steve ? "Left_Arm_Layer" : "Left_Arm_Alex_Layer");
        MODEL.renderPart(steve ? "Right_Arm_Layer" : "Right_Arm_Alex_Layer");
    }

    public static ResourceLocation loadProfileTexture(String uuid, TextureType type) {
        if (uuid == null || PlayerDollRenderManager.BLACKLISTED_UUIDS.contains(uuid))
            return type == TextureType.SKIN ? DEFAULT_SKIN : null;

        Map<String, ResourceLocation> cache = type == TextureType.SKIN ? TEXTURE_SKIN_CACHE : TEXTURE_CAPE_CACHE;

        ResourceLocation cached = cache.get(uuid);
        if (cached != null) return cached;

        File local = new File(type == TextureType.SKIN ? SKIN_DIR : CAPE_DIR, uuid + ".png");
        if (local.exists()) {
            ResourceLocation tex = getLocalTextureFromFile(local, type);
            if (tex != null) {
                cache.put(uuid, tex);
                return tex;
            }
        }

        // Called from the renderer every frame, so the profile lookup runs on the downloader together with the image.
        return PlayerDollRenderManager.AsyncDownloader.getTexture(type.name() + "_" + uuid, () -> {
            String url = fetchTextureUrl(uuid, type);
            ResourceLocation tex = url == null ? null : downloadTexture(url, local, type);
            if (tex == null) return null;
            cache.put(uuid, tex);
            return tex;
        });
    }

    public static ResourceLocation downloadAndCacheCustomSkin(String url) {
        return downloadAndCacheTexture(url, Integer.toHexString(url.hashCode()), TextureType.SKIN, true);
    }

    public static ResourceLocation downloadAndCacheCustomCape(String url) {
        return downloadAndCacheTexture(url, Integer.toHexString(url.hashCode()), TextureType.CAPE, true);
    }

    private static ResourceLocation downloadAndCacheTexture(String url, String key, TextureType type, boolean custom) {

        if (url == null) return type == TextureType.SKIN ? DEFAULT_SKIN : null;

        Map<String, ResourceLocation> cache = type == TextureType.SKIN ? TEXTURE_SKIN_CACHE : TEXTURE_CAPE_CACHE;

        ResourceLocation cached = cache.get(key);
        if (cached != null) return cached;

        File dir = type == TextureType.SKIN ? (custom ? CUSTOM_SKIN_DIR : SKIN_DIR)
            : (custom ? CUSTOM_CAPE_DIR : CAPE_DIR);

        File target = new File(dir, key + ".png");

        if (target.exists()) return getLocalTextureFromFile(target, type);

        // The type is part of the key, as a skin and a cape with the same key go to different files.
        return PlayerDollRenderManager.AsyncDownloader.getTexture(type.name() + "_" + key, () -> {
            ResourceLocation tex = downloadTexture(url, target, type);
            if (tex == null) return null;
            cache.put(key, tex);
            return tex;
        });
    }

    /**
     * Downloads an image into {@code target}. Blocks, so it may only run on the downloader. The image is written to a
     * temporary file first, as the render thread loads {@code target} as soon as it exists.
     */
    private static ResourceLocation downloadTexture(String url, File target, TextureType type) {
        File temp = new File(target.getPath() + ".part");
        try {
            try (InputStream in = PlayerDollRenderManager.openConnection(url)
                .getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) out.write(buf, 0, len);
            }

            // renameTo does not replace an existing file on Windows, e.g. an unreadable one left by an older version.
            target.delete();
            if (!isValidImage(temp) || !temp.renameTo(target)) {
                temp.delete();
                return null;
            }
            return getLocalTextureFromFile(target, type);
        } catch (Exception e) {
            temp.delete();
            return null;
        }
    }

    /**
     * Reads a texture URL from the player's Mojang profile. Blocks, so it may only run on the downloader. Skin and cape
     * share one request, since the session server refuses a second request for the same profile within a minute.
     */
    public static String fetchTextureUrl(String uuid, TextureType type) {
        FutureTask<JsonObject> task = new FutureTask<>(() -> requestProfileTextures(uuid));
        FutureTask<JsonObject> existing = PROFILE_TEXTURES.putIfAbsent(uuid, task);
        if (existing == null) {
            // Run on this thread instead of the pool, whose other thread may already be waiting for this very task.
            task.run();
            existing = task;
        }

        try {
            JsonObject textures = existing.get();
            String name = type == TextureType.SKIN ? "SKIN" : "CAPE";
            if (textures != null && textures.has(name)) return textures.getAsJsonObject(name)
                .get("url")
                .getAsString();
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                .interrupt();
        } catch (ExecutionException failure) {
            PROFILE_TEXTURES.remove(uuid, existing);
        }

        return null;
    }

    private static JsonObject requestProfileTextures(String uuid) throws IOException {
        HttpURLConnection conn = PlayerDollRenderManager
            .openConnection("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid);
        if (conn.getResponseCode() != 200) return null;

        String json = readAll(conn.getInputStream());

        JsonObject profile = new JsonParser().parse(json)
            .getAsJsonObject();

        String value = profile.getAsJsonArray("properties")
            .get(0)
            .getAsJsonObject()
            .get("value")
            .getAsString();

        return new JsonParser().parse(
            new String(
                Base64.getDecoder()
                    .decode(value),
                StandardCharsets.UTF_8))
            .getAsJsonObject()
            .getAsJsonObject("textures");
    }

    public static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String s;
            while ((s = br.readLine()) != null) sb.append(s);
        }
        return sb.toString();
    }

    public static ResourceLocation getLocalTextureFromFile(File file, TextureType type) {
        if (!file.exists()) return null;

        String name = file.getName()
            .replace(".png", "");
        Map<String, ResourceLocation> cache = type == TextureType.SKIN ? TEXTURE_SKIN_CACHE : TEXTURE_CAPE_CACHE;

        ResourceLocation cached = cache.get(name);
        if (cached != null) return cached;

        try {
            BufferedImage img = ImageIO.read(file);
            if (img == null) return null;

            if (type == TextureType.SKIN) {
                img = processSkinFormat(img);
                SKIN_MODEL.put(name, (img.getRGB(54, 20) >>> 24) != 0);
            } else {
                img = textureCanvas(img);
            }

            String key = (type == TextureType.SKIN ? "skin_" : "cape_") + name;
            TEXTURE_PENDING.put(key, img);

            ResourceLocation rl = new ResourceLocation("custom", "texture_" + key);
            cache.put(name, rl);
            return rl;

        } catch (IOException e) {
            return null;
        }
    }

    public static void bindTexture(ResourceLocation tex) {
        if (tex == null) tex = DEFAULT_SKIN;

        if (!"custom".equals(tex.getResourceDomain())) {
            Minecraft.getMinecraft().renderEngine.bindTexture(tex);
            return;
        }

        String key = tex.getResourcePath()
            .replace("texture_", "");

        Integer id = UPLOADED_TEXTURE_ID.get(key);
        if (id == null) {
            BufferedImage img = TEXTURE_PENDING.remove(key);
            if (img == null) {
                Minecraft.getMinecraft().renderEngine.bindTexture(key.startsWith("cape_") ? DEFAULT_CAPE : DEFAULT_SKIN);
                return;
            }

            id = TextureUtil.uploadTextureImage(GL11.glGenTextures(), img);
            UPLOADED_TEXTURE_ID.put(key, id);
        }

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
    }

    // The OBJ uses a square UV atlas for both textures. Pad short capes without copying skin pixels into them.
    private static BufferedImage textureCanvas(BufferedImage image) {
        if (image.getWidth() == 64 && image.getHeight() == 64) return image;
        BufferedImage result = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics graphics = result.getGraphics();
        graphics.drawImage(image, 0, 0, null);
        graphics.dispose();
        return result;
    }

    public static BufferedImage processSkinFormat(BufferedImage image) {
        BufferedImage result = textureCanvas(image);
        if (image.getWidth() != 64 || image.getHeight() != 32) return result;

        // Legacy skins share the right limbs. Mirror them into the modern left limb slots.
        Graphics graphics = result.getGraphics();
        graphics.drawImage(result, 24, 48, 20, 52, 4, 16, 8, 20, null);
        graphics.drawImage(result, 28, 48, 24, 52, 8, 16, 12, 20, null);
        graphics.drawImage(result, 20, 52, 16, 64, 8, 20, 12, 32, null);
        graphics.drawImage(result, 24, 52, 20, 64, 4, 20, 8, 32, null);
        graphics.drawImage(result, 28, 52, 24, 64, 0, 20, 4, 32, null);
        graphics.drawImage(result, 32, 52, 28, 64, 12, 20, 16, 32, null);
        graphics.drawImage(result, 40, 48, 36, 52, 44, 16, 48, 20, null);
        graphics.drawImage(result, 44, 48, 40, 52, 48, 16, 52, 20, null);
        graphics.drawImage(result, 36, 52, 32, 64, 48, 20, 52, 32, null);
        graphics.drawImage(result, 40, 52, 36, 64, 44, 20, 48, 32, null);
        graphics.drawImage(result, 44, 52, 40, 64, 40, 20, 44, 32, null);
        graphics.drawImage(result, 48, 52, 44, 64, 52, 20, 56, 32, null);
        graphics.dispose();

        int[] imageData = ((DataBufferInt) result.getRaster()
            .getDataBuffer()).getData();
        setAreaTransparent(imageData, 64, 32, 0, 64, 16);
        return result;
    }

    public static void setAreaTransparent(int[] data, int w, int x, int y, int x2, int y2) {
        if (!hasTransparency(data, w, x, y, x2, y2))
            for (int i = x; i < x2; i++) for (int j = y; j < y2; j++) data[i + j * w] &= 0xFFFFFF;
    }

    public static void setAreaOpaque(int[] data, int w, int x, int y, int x2, int y2) {
        for (int i = x; i < x2; i++) for (int j = y; j < y2; j++) data[i + j * w] |= 0xFF000000;
    }

    public static boolean hasTransparency(int[] data, int w, int x, int y, int x2, int y2) {
        for (int i = x; i < x2; i++) for (int j = y; j < y2; j++) if ((data[i + j * w] >>> 24) < 128) return true;
        return false;
    }

    public static boolean getOrPutSkinModel(String skinFileName) {
        if (skinFileName == null || skinFileName.isEmpty()) return true;

        if (SKIN_MODEL.containsKey(skinFileName)) {
            return SKIN_MODEL.get(skinFileName);
        }

        String key = skinFileName + ".png";

        File file = new File(SKIN_DIR, key);
        if (!file.exists()) {
            file = new File(CUSTOM_SKIN_DIR, key);
        }

        if (!file.exists()) {
            SKIN_MODEL.put(skinFileName, true);
            return true;
        }

        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                SKIN_MODEL.put(skinFileName, true);
                return true;
            }

            int pixel = image.getRGB(54, 20);
            boolean isSteve = (pixel >> 24) != 0x00;
            SKIN_MODEL.put(skinFileName, isSteve);
            return isSteve;
        } catch (IOException e) {
            e.printStackTrace();
            SKIN_MODEL.put(skinFileName, true);
            return true;
        }
    }

    public static boolean isValidUsername(String username) {
        if (username == null || username.length() < 3 || username.length() > 16) {
            return false;
        }
        for (int i = 0; i < username.length(); i++) {
            char character = username.charAt(i);
            if (!(character >= 'a' && character <= 'z') && !(character >= 'A' && character <= 'Z')
                && !(character >= '0' && character <= '9')
                && character != '_'
                && character != '-') return false;
        }
        return true;
    }

    public static boolean isValidImage(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] header = new byte[8];
            if (in.read(header) != 8) {
                return false;
            }

            boolean isPng = header[0] == (byte) 0x89 && header[1] == (byte) 0x50
                && header[2] == (byte) 0x4E
                && header[3] == (byte) 0x47
                && header[4] == (byte) 0x0D
                && header[5] == (byte) 0x0A
                && header[6] == (byte) 0x1A
                && header[7] == (byte) 0x0A;

            boolean isJpg = header[0] == (byte) 0xFF && header[1] == (byte) 0xD8 && header[2] == (byte) 0xFF;

            if (!isPng && !isJpg) {
                return false;
            }

            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                return false;
            }

            int width = image.getWidth();
            int height = image.getHeight();

            if (width > 1024 || height > 1024) {
                return false;
            }

            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    public enum TextureType {
        SKIN,
        CAPE
    }
}
