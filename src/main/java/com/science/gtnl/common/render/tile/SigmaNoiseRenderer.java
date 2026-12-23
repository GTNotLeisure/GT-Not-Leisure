package com.science.gtnl.common.render.tile;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.TextureStitchEvent;

import org.lwjgl.BufferUtils;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnllib.client.shader.ShaderEffect;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Box;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class SigmaNoiseRenderer {

    private static final ShaderEffect SHAPE = shader("shape");
    private static final ShaderEffect RING = shader("ring");
    private static final ShaderEffect COMPOSITE = shader("composite");
    private static final float[] WEIGHTS = { 1, 0.62f, 0.34f, 0.16f, 0.05f };
    private static final ResourceLocation[] MAPS = { map("block_noise"), map("spark"), map("fd_noise"),
        map("touch_hover") };
    private static final String[] MAP_NAMES = { "uBlockNoise", "uSpark", "uFdNoise", "uTouchHover" };
    private static final int[] textures = new int[7];
    private static final int[] maps = new int[MAPS.length];
    private static final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private static final float[] camera = new float[32];
    private static List<Box> lastNoise;
    private static float lastMaskTime;
    private static final int[] previous = new int[9];
    private static int framebuffer, width, height, maskWidth, maskHeight;
    private static boolean unavailable;
    private static float hover, lastTime;

    private static ShaderEffect shader(String pass) {
        return new ShaderEffect(
            new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "shaders/bec/noise.vert.glsl"),
            new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "shaders/bec/noise_" + pass + ".frag.glsl"));
    }

    private static ResourceLocation map(String name) {
        return new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "textures/bec/noise/" + name + ".png");
    }

    @SubscribeEvent
    public static void reload(TextureStitchEvent.Post event) {
        if (event.map.getTextureType() != 0) return;
        release();
        unavailable = false;
    }

    private static void release() {
        if (framebuffer == 0) return;
        GL30.glDeleteFramebuffers(framebuffer);
        for (int i = 0; i < 7; i++) GL11.glDeleteTextures(textures[i]);
        framebuffer = 0;
        lastNoise = null;
    }

    private static void allocate(int slot, int w, int h, boolean depth, int filter) {
        int id = GL11.glGenTextures();
        textures[slot] = id;
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D,
            0,
            depth ? GL14.GL_DEPTH_COMPONENT24 : GL11.GL_RGBA8,
            w,
            h,
            0,
            depth ? GL11.GL_DEPTH_COMPONENT : GL11.GL_RGBA,
            depth ? GL11.GL_UNSIGNED_INT : GL11.GL_UNSIGNED_BYTE,
            (ByteBuffer) null);
    }

    private static void resize(int w, int h) {
        if (framebuffer != 0 && w == width && h == height) return;
        release();
        width = w;
        height = h;
        double cell = Math.max(2, Math.min(3, h / 320.0));
        maskWidth = (int) Math.ceil(w / cell);
        maskHeight = (int) Math.ceil(h / cell);
        framebuffer = GL30.glGenFramebuffers();
        Minecraft mc = Minecraft.getMinecraft();
        for (int i = 0; i < MAPS.length; i++) {
            mc.getTextureManager()
                .bindTexture(MAPS[i]);
            maps[i] = mc.getTextureManager()
                .getTexture(MAPS[i])
                .getGlTextureId();
            int filter = i == 3 ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            int wrap = i == 3 ? GL12.GL_CLAMP_TO_EDGE : GL14.GL_MIRRORED_REPEAT;
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap);
        }
        allocate(0, w, h, false, GL11.GL_NEAREST);
        allocate(1, w, h, true, GL11.GL_NEAREST);
        allocate(2, w, h, false, GL11.GL_NEAREST);
        allocate(3, w, h, true, GL11.GL_NEAREST);
        allocate(4, maskWidth, maskHeight, false, GL11.GL_NEAREST);
        allocate(5, maskWidth * 2, maskHeight * 2, false, GL11.GL_LINEAR);
        allocate(6, maskWidth * 2, maskHeight * 2, false, GL11.GL_LINEAR);
    }

    private static void target(int slot, int w, int h) {
        GL30.glFramebufferTexture2D(
            GL30.GL_FRAMEBUFFER,
            GL30.GL_COLOR_ATTACHMENT0,
            GL11.GL_TEXTURE_2D,
            textures[slot],
            0);
        GL30.glFramebufferTexture2D(
            GL30.GL_FRAMEBUFFER,
            GL30.GL_DEPTH_ATTACHMENT,
            GL11.GL_TEXTURE_2D,
            slot == 2 ? textures[3] : 0,
            0);
        GL11.glViewport(0, 0, w, h);
    }

    private static void sampler(ShaderEffect shader, String name, int unit, int texture) {
        OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE0 + unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        shader.uniform1i(name, unit);
    }

    private static void fullscreen() {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertex(-1, -1, 0);
        t.addVertex(1, -1, 0);
        t.addVertex(1, 1, 0);
        t.addVertex(-1, 1, 0);
        t.draw();
    }

    private static void mask(List<Box> noise) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        target(2, width, height);
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Noise mask framebuffer incomplete");
        }
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glClearColor(0, 0, 0, 0);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glColor4f(1, 1, 1, 1);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorOpaque_I(0xffffff);
        for (Box wall : noise) SigmaBECFabryPerotResonatorRenderer.box(t, wall.center(), wall.half(), true);
        t.draw();
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
    }

    private static boolean grow(float time, int cloud) {
        if (!SHAPE.begin()) return false;
        try {
            target(4, maskWidth, maskHeight);
            sampler(SHAPE, "uMask", 0, textures[2]);
            sampler(SHAPE, "uBlockNoise", 1, cloud);
            SHAPE.uniform2f("uMaskSize", maskWidth, maskHeight);
            SHAPE.uniform1f("uTime", time);
            fullscreen();
        } finally {
            SHAPE.end();
        }
        if (!RING.begin()) return false;
        try {
            RING.uniform2f("uMaskSize", maskWidth, maskHeight);
            int source = 4;
            for (int i = 0; i < WEIGHTS.length; i++) {
                int destination = 5 + i % 2;
                target(destination, maskWidth * 2, maskHeight * 2);
                sampler(RING, "previous", 0, textures[source]);
                RING.uniform1i("first", i == 0 ? 1 : 0);
                RING.uniform1f("weight", WEIGHTS[i]);
                fullscreen();
                source = destination;
            }
        } finally {
            RING.end();
        }
        return true;
    }

    private static boolean changed(int source, int offset) {
        GL11.glGetFloat(source, matrix);
        boolean changed = false;
        for (int i = 0; i < 16; i++) {
            float value = matrix.get(i);
            if (camera[i + offset] != value) {
                camera[i + offset] = value;
                changed = true;
            }
        }
        return changed;
    }

    public static boolean render(List<Box> noise, float time, boolean touching) {
        if (noise.isEmpty()) return true;
        if (unavailable || !OpenGlHelper.shadersSupported
            || !OpenGlHelper.isFramebufferEnabled()
            || !GLContext.getCapabilities().OpenGL30) return false;
        Minecraft mc = Minecraft.getMinecraft();
        int original = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(
            GL11.GL_VIEWPORT_BIT | GL11.GL_ENABLE_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_CURRENT_BIT);
        try {
            for (int i = 0; i < previous.length; i++) {
                OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE0 + i);
                previous[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            }
            OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE0);
            resize(mc.displayWidth, mc.displayHeight);
            for (int i = 0; i < 2; i++) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[i]);
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
            }
            GL20.glUseProgram(0);
            boolean moved = changed(GL11.GL_MODELVIEW_MATRIX, 0) | changed(GL11.GL_PROJECTION_MATRIX, 16);
            if (lastNoise != noise || moved || Math.abs(time - lastMaskTime) >= 1f / 30) {
                mask(noise);
                if (!grow(time, maps[0])) return false;
                lastNoise = noise;
                lastMaskTime = time;
            }
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_FOG);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, original);
            GL11.glViewport(0, 0, width, height);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (!COMPOSITE.begin()) return false;
            try {
                for (int i = 0; i < MAPS.length; i++) {
                    sampler(COMPOSITE, MAP_NAMES[i], i, maps[i]);
                }
                sampler(COMPOSITE, "uScene", 4, textures[0]);
                sampler(COMPOSITE, "uSceneDepth", 5, textures[1]);
                sampler(COMPOSITE, "uMask", 6, textures[2]);
                sampler(COMPOSITE, "uZoneDepth", 7, textures[3]);
                sampler(COMPOSITE, "uRings", 8, textures[5]);
                float dt = Math.min(0.1f, Math.abs(time - lastTime));
                lastTime = time;
                hover += ((touching ? 1 : 0) - hover) * (1 - (float) Math.exp(-14 * dt));
                COMPOSITE.uniform2f("uScreenSize", width, height);
                COMPOSITE.uniform2f("uMaskSize", maskWidth, maskHeight);
                COMPOSITE.uniform2f(
                    "uTouchPos",
                    mc.currentScreen == null ? 0.5f : Mouse.getX() / (float) width,
                    mc.currentScreen == null ? 0.5f : Mouse.getY() / (float) height);
                COMPOSITE.uniform1f("uHoverScale", hover);
                COMPOSITE.uniform1f("uTime", time);
                COMPOSITE.uniform1f("uTouchTime", time);
                fullscreen();
            } finally {
                COMPOSITE.end();
            }
            return true;
        } catch (RuntimeException | LinkageError failure) {
            unavailable = true;
            ScienceNotLeisure.LOG.warn("Unable to render Sigma noise fields", failure);
            return false;
        } finally {
            GL20.glUseProgram(program);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, original);
            for (int i = 0; i < previous.length; i++) {
                OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE0 + i);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous[i]);
            }
            OpenGlHelper.setActiveTexture(active);
            GL11.glPopAttrib();
        }
    }
}
