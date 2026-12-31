package com.science.gtnl.client.blackhole;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;

import com.gtnllib.client.shader.ShaderEffect;
import com.science.gtnl.ScienceNotLeisure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class BlackHoleScene {

    private static final int SIZE = 720;
    private static final int MAX_LENSES = 2;
    private final FloatBuffer model = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projection = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private int color, depth, lenses, pixels;
    private float centerX, centerY, radiusPixels;
    private boolean unavailable;

    public void beginFrame() {
        lenses = 0;
        pixels = SIZE * SIZE;
    }

    public void release() {
        if (color != 0) GL11.glDeleteTextures(color);
        if (depth != 0) GL11.glDeleteTextures(depth);
        color = depth = 0;
        unavailable = false;
    }

    // Called after translating the model origin to the black hole. Match the eye-space quad in core.vert.
    public boolean project(float radius, float extent) {
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, model);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        float distance = -model.get(14);
        if (!isPerspective()) return true;
        if (distance < radius * 0.55f) return false;
        int width = viewport.get(2), height = viewport.get(3);
        centerX = (1 + model.get(12) * projection.get(0) / distance - projection.get(8)) * width * 0.5f;
        centerY = (1 + model.get(13) * projection.get(5) / distance - projection.get(9)) * height * 0.5f;
        radiusPixels = projection.get(5) * height * 0.5f * radius / distance;
        float reach = radiusPixels * extent;
        return radiusPixels >= 1 && centerX + reach > 0
            && centerY + reach > 0
            && centerX - reach < width
            && centerY - reach < height;
    }

    public boolean isPerspective() {
        return projection.get(11) == -1;
    }

    public float radiusPixels() {
        return radiusPixels;
    }

    public boolean capture(ShaderEffect shader) {
        if (unavailable || lenses >= MAX_LENSES || radiusPixels < 8 || !OpenGlHelper.isFramebufferEnabled())
            return false;
        Minecraft mc = Minecraft.getMinecraft();
        int width = viewport.get(2), height = viewport.get(3);
        if (width != mc.displayWidth || height != mc.displayHeight
            || GL11.glGetInteger(EXTFramebufferObject.GL_FRAMEBUFFER_BINDING_EXT)
                != mc.getFramebuffer().framebufferObject)
            return false;

        // Deflected samples lie inside the lens. Shrink the outer fade first as the camera approaches.
        int reach = Math.min((int) Math.sqrt(pixels) / 2, (int) Math.ceil(radiusPixels * 3.15f) + 2);
        float limit = (reach - 2) / radiusPixels;
        if (limit < 1.12f) return false;
        int left = Math.max(0, (int) centerX - reach), bottom = Math.max(0, (int) centerY - reach);
        int right = Math.min(width, (int) centerX + reach), top = Math.min(height, (int) centerY + reach);
        int w = right - left, h = top - bottom;
        if (w <= 0 || h <= 0) return false;
        int x = viewport.get(0) + left, y = viewport.get(1) + bottom;
        boolean first = color == 0;
        if (first) {
            GL11.glGetError();
            color = texture(GL11.GL_RGB8, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, GL11.GL_LINEAR);
            depth = texture(GL14.GL_DEPTH_COMPONENT24, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, GL11.GL_NEAREST);
        }
        copy(color, x, y, w, h);
        copy(depth, x, y, w, h);
        int error = first ? GL11.glGetError() : GL11.GL_NO_ERROR;
        if (error != GL11.GL_NO_ERROR) {
            ScienceNotLeisure.LOG.warn("Black hole scene capture disabled after OpenGL error {}", error);
            release();
            unavailable = true;
            return false;
        }
        pixels -= w * h;
        lenses++;
        shader.uniform2f("copyOrigin", x, y);
        shader.uniform2f("copySize", w, h);
        shader.uniform3f("lens", radiusPixels, Math.min(limit, 3.15f), 1f / SIZE);
        shader.uniform1i("background", 0);
        shader.uniform1i("depths", 1);
        OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, color);
        return true;
    }

    private static int texture(int internal, int format, int type, int filter) {
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internal, SIZE, SIZE, 0, format, type, (ByteBuffer) null);
        return id;
    }

    private static void copy(int texture, int x, int y, int w, int h) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, x, y, w, h);
    }
}
