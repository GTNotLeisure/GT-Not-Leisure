package com.science.gtnl.common.render.tile;

import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class MengerCore {

    private static final int[] FACES = { 0, 2, 6, 4, 1, 3, 7, 5, 0, 1, 5, 4, 2, 3, 7, 6, 0, 1, 3, 2, 4, 5, 7, 6 };
    private static final int[] COLORS = { 0x5266d9, 0x759dff, 0x344c99, 0xb5fffb, 0x3fb0ca, 0x6ff5e9 };
    private static final int[] meshes = new int[2];

    private MengerCore() {}

    public static void render(float time, boolean distant) {
        int index = distant ? 0 : 1;
        if (meshes[index] == 0) {
            meshes[index] = GL11.glGenLists(1);
            GL11.glNewList(meshes[index], GL11.GL_COMPILE);
            build(distant ? 3 : 9);
            GL11.glEndList();
        }
        GL11.glPushMatrix();
        GL11.glDepthMask(true);
        GL11.glRotatef(11 * time, 0, 1, 0);
        GL11.glRotatef(32 + 8 * (float) Math.sin(time * 0.3), 1, 0, 1);
        GL11.glRotatef(time * 4, 0, 0, 1);
        float size = 17 + 1.4f * (float) Math.sin(time * 0.85);
        GL11.glScalef(size, size, size);
        GL11.glCallList(meshes[index]);
        GL11.glPopMatrix();
        GL11.glDepthMask(false);
    }

    private static boolean solid(int x, int y, int z, int size) {
        if (x < 0 || y < 0 || z < 0 || x >= size || y >= size || z >= size) return false;
        while (size > 1) {
            int middle = (x % 3 == 1 ? 1 : 0) + (y % 3 == 1 ? 1 : 0) + (z % 3 == 1 ? 1 : 0);
            if (middle >= 2) return false;
            x /= 3;
            y /= 3;
            z /= 3;
            size /= 3;
        }
        return true;
    }

    private static void build(int size) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                for (int z = 0; z < size; z++) {
                    if (!solid(x, y, z, size)) continue;
                    for (int face = 0; face < 6; face++) {
                        int step = (face & 1) == 0 ? -1 : 1;
                        if (solid(
                            x + (face / 2 == 0 ? step : 0),
                            y + (face / 2 == 1 ? step : 0),
                            z + (face / 2 == 2 ? step : 0),
                            size)) continue;
                        t.setColorOpaque_I(COLORS[face]);
                        for (int i = 0; i < 4; i++) {
                            int vertex = FACES[face * 4 + i];
                            t.addVertex(
                                (x + (vertex & 1)) / (double) size - 0.5,
                                (y + ((vertex >> 1) & 1)) / (double) size - 0.5,
                                (z + ((vertex >> 2) & 1)) / (double) size - 0.5);
                        }
                    }
                }
            }
        }
        t.draw();
    }
}
