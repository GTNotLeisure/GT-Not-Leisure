package com.science.gtnl.common.render.tile;

import net.minecraft.client.renderer.GLAllocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ReactorRing {

    private static final int SEGMENTS = 64;
    private static final int SIDES = 16;

    private final float radius;
    private final float tubeRadius;
    private int displayList;

    public ReactorRing(float radius, float tubeRadius) {
        this.radius = radius;
        this.tubeRadius = tubeRadius;
    }

    public void render() {
        // A caller compiling its own display list cannot start a nested one.
        if (displayList == 0 && GL11.glGetInteger(GL11.GL_LIST_INDEX) == 0) {
            int id = GLAllocation.generateDisplayLists(1);
            if (id != 0) {
                GL11.glNewList(id, GL11.GL_COMPILE);
                try {
                    emit(radius, tubeRadius, SEGMENTS, SIDES);
                    displayList = id;
                } finally {
                    GL11.glEndList();
                    if (displayList == 0) GLAllocation.deleteDisplayLists(id);
                }
            }
        }
        draw(radius, tubeRadius, SEGMENTS, SIDES, displayList);
    }

    public static void draw(float radius, float tubeRadius, int segments, int sides) {
        draw(radius, tubeRadius, segments, sides, 0);
    }

    private static void draw(float radius, float tubeRadius, int segments, int sides, int list) {
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_BACK);

        if (list == 0) emit(radius, tubeRadius, segments, sides);
        else GL11.glCallList(list);

        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    private static void emit(float radius, float tubeRadius, int segments, int sides) {
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < segments; i++) {
            double theta = 2 * Math.PI * i / segments;
            double next = 2 * Math.PI * (i + 1) / segments;
            double cos = Math.cos(theta);
            double sin = Math.sin(theta);
            double nextCos = Math.cos(next);
            double nextSin = Math.sin(next);
            float hue = i / (float) segments;
            GL11.glColor4f(channel(hue), channel(hue + 0.33f), channel(hue + 0.66f), 0.8f);

            double r = (double) radius + tubeRadius;
            double y = 0;
            for (int j = 0; j < sides; j++) {
                double phi = 2 * Math.PI * (j + 1) / sides;
                double nextR = radius + tubeRadius * Math.cos(phi);
                double nextY = tubeRadius * Math.sin(phi);
                GL11.glVertex3d(r * cos, y, r * sin);
                GL11.glVertex3d(r * nextCos, y, r * nextSin);
                GL11.glVertex3d(nextR * nextCos, nextY, nextR * nextSin);
                GL11.glVertex3d(r * cos, y, r * sin);
                GL11.glVertex3d(nextR * nextCos, nextY, nextR * nextSin);
                GL11.glVertex3d(nextR * cos, nextY, nextR * sin);
                r = nextR;
                y = nextY;
            }
        }
        GL11.glEnd();
    }

    private static float channel(float hue) {
        return (float) Math.sin(hue * Math.PI * 2) * 0.4f + 0.6f;
    }
}
