package com.science.gtnl.client.blackhole;

import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class BlackHoleMeshes {

    private static final double TAU = Math.PI * 2;

    private BlackHoleMeshes() {}

    public static void writeHorizonDepth() {
        GL11.glColorMask(false, false, false, false);
        GL11.glDepthMask(true);
        try {
            Mesh.SILHOUETTE.draw();
        } finally {
            GL11.glDepthMask(false);
            GL11.glColorMask(true, true, true, true);
        }
    }

    public static void dust(boolean reduced) {
        (reduced ? Mesh.DUST_LOW : Mesh.DUST).draw();
    }

    public static void fallbackRings(double angle) {
        GL11.glDepthMask(true);
        try {
            ring(Mesh.INNER, 14, angle * 1.58);
            ring(Mesh.MIDDLE, -42, -angle * 0.91);
            ring(Mesh.OUTER, 66, angle * 0.51);
        } finally {
            GL11.glDepthMask(false);
        }
    }

    private static void ring(Mesh mesh, float tilt, double angle) {
        GL11.glPushMatrix();
        try {
            GL11.glRotatef(tilt, 0, 0, 1);
            GL11.glRotated(angle % 360, 0, 1, 0);
            mesh.draw();
        } finally {
            GL11.glPopMatrix();
        }
    }

    public static void lasers(float scale) {
        if (scale <= 0) return;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        try {
            for (int i = 0; i < 2; i++) {
                GL11.glPushMatrix();
                try {
                    GL11.glRotatef(90 * i, 0, 1, 0);
                    GL11.glScalef(1, scale, scale);
                    Mesh.BEAMS.draw();
                } finally {
                    GL11.glPopMatrix();
                }
            }
        } finally {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
    }

    public static void polarBeams(double angle) {
        GL11.glPushMatrix();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        try {
            GL11.glRotated(angle * 3 % 360, 0, 1, 0);
            GL11.glRotatef(90, 0, 0, 1);
            Mesh.POLES.draw();
        } finally {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glPopMatrix();
        }
    }

    public static void fallback(float radius, boolean steam) {
        if (radius <= 0) return;
        GL11.glPushMatrix();
        try {
            GL11.glScalef(radius, radius, radius);
            GL11.glDepthMask(true);
            Mesh.HORIZON.draw();
            GL11.glDepthMask(false);
            GL11.glRotatef(14, 1, 0, 1);
            (steam ? Mesh.AMBER : Mesh.VIOLET).draw();
        } finally {
            GL11.glDepthMask(false);
            GL11.glPopMatrix();
        }
    }

    public static void release() {
        for (Mesh mesh : Mesh.values()) {
            if (mesh.list != 0) GL11.glDeleteLists(mesh.list, 1);
            mesh.list = 0;
        }
    }

    private enum Mesh {

        INNER(() -> crystals(20, 16)),
        MIDDLE(() -> crystals(24, 20)),
        OUTER(() -> crystals(28, 24)),
        BEAMS(() -> beams(false)),
        POLES(() -> beams(true)),
        HORIZON(BlackHoleMeshes::horizon),
        SILHOUETTE(BlackHoleMeshes::silhouette),
        DUST(() -> grains(3072)),
        DUST_LOW(() -> grains(512)),
        AMBER(() -> disc(true)),
        VIOLET(() -> disc(false));

        private final Runnable geometry;
        private int list;

        Mesh(Runnable geometry) {
            this.geometry = geometry;
        }

        private void draw() {
            if (list == 0) {
                // A preview renderer may already be recording the surrounding machine.
                int id = GL11.glGetInteger(GL11.GL_LIST_INDEX) == 0 ? GL11.glGenLists(1) : 0;
                if (id == 0) {
                    geometry.run();
                    return;
                }
                GL11.glNewList(id, GL11.GL_COMPILE);
                try {
                    geometry.run();
                    list = id;
                } finally {
                    GL11.glEndList();
                    if (list == 0) GL11.glDeleteLists(id, 1);
                }
            }
            GL11.glCallList(list);
        }
    }

    @FunctionalInterface
    private interface Profile {

        void vertex(Tessellator t, double angle, int step);
    }

    private static void revolve(int segments, int steps, Profile profile) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i = 0; i < segments; i++) {
            double a = TAU * i / segments;
            double b = TAU * (i + 1) / segments;
            for (int j = 0; j < steps; j++) {
                profile.vertex(t, a, j);
                profile.vertex(t, a, j + 1);
                profile.vertex(t, b, j + 1);
                profile.vertex(t, b, j);
            }
        }
        t.draw();
    }

    private static void crystals(int radius, int count) {
        revolve(count * 3, 4, (t, angle, step) -> {
            double width = Math.max(0, Math.cos(count * angle));
            double r = radius + width * Math.cos(step * Math.PI / 2);
            t.setColorOpaque_I(width < 0.5 ? 0x70D6FF : step % 2 == 0 ? 0x5230B8 : 0x141038);
            t.addVertex(r * Math.cos(angle), width * Math.sin(step * Math.PI / 2), r * Math.sin(angle));
        });
    }

    private static void silhouette() {
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glVertex2f(0, 0);
        for (int i = 0; i <= 64; i++) {
            GL11.glVertex2d(0.995 * Math.cos(TAU * i / 64), 0.995 * Math.sin(TAU * i / 64));
        }
        GL11.glEnd();
    }

    // The vertex shader expands one stable seed per grain into a moving, camera-facing trail.
    private static void grains(int count) {
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 1; i <= count; i++) {
            GL11.glVertex3f(-1, -1, i);
            GL11.glVertex3f(1, -1, i);
            GL11.glVertex3f(1, 1, i);
            GL11.glVertex3f(-1, 1, i);
        }
        GL11.glEnd();
    }

    private static void horizon() {
        revolve(64, 32, (t, angle, step) -> {
            double latitude = Math.PI * (step / 32.0 - 0.5);
            double r = Math.cos(latitude);
            t.setColorOpaque_I(0);
            t.addVertex(r * Math.cos(angle), Math.sin(latitude), r * Math.sin(angle));
        });
    }

    private static void disc(boolean steam) {
        double[] radius = { 1.04, 1.19, 1.24, 1.32, 1.68, 1.73, 2.7 };
        int[] alpha = { 0, 220, 255, 225, 88, 156, 0 };
        int[] colors = steam ? new int[] { 0xFF7122, 0xFFD789, 0xFFFFEE, 0xFFBE51, 0xFF7426, 0xFFAD45, 0xD04418 }
            : new int[] { 0x996EFF, 0x9ECFFF, 0xFFFFEF, 0xFFDFA5, 0x695BFF, 0x80C9FF, 0x5420BB };
        revolve(96, radius.length - 1, (t, angle, step) -> {
            double r = radius[step];
            double brightness = 0.84 + 0.16 * Math.sin(angle * 3 + r * 6);
            t.setColorRGBA_I(colors[step], (int) (alpha[step] * brightness));
            t.addVertex(r * Math.cos(angle), 0, r * Math.sin(angle));
        });
    }

    private static void beams(boolean polar) {
        double[] widths = polar ? new double[] { 0, 0.13, 0.32, 0.76 } : new double[] { 0, 0.04, 0.1, 0.3 };
        int[] colors = polar ? new int[] { 0xFFEFCA, 0xB8F9FF, 0x5ABCFF, 0x6252F0 }
            : new int[] { 0xFFFFF0, 0xFFC04C, 0xFF6611, 0xFF4810 };
        int[] alpha = polar ? new int[] { 176, 90, 42, 0 } : new int[] { 100, 44, 15, 0 };
        double start = polar ? 4.1 : 8.5;
        double end = polar ? 5.5 : 0;
        double taper = polar ? 0.4 : 0.2;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int sign = -1; sign <= 1; sign += 2) {
            for (int i = 0; i < 12; i++) {
                double y = Math.cos(TAU * i / 12);
                double z = Math.sin(TAU * i / 12);
                for (int j = 0; j < widths.length - 1; j++) {
                    double a = widths[j], b = widths[j + 1];
                    t.setColorRGBA_I(colors[j], alpha[j]);
                    t.addVertex(start * sign, a * y, a * z);
                    t.addVertex(end * sign, a * y * taper, a * z * taper);
                    t.setColorRGBA_I(colors[j + 1], alpha[j + 1]);
                    t.addVertex(end * sign, b * y * taper, b * z * taper);
                    t.addVertex(start * sign, b * y, b * z);
                }
            }
        }
        t.draw();
    }
}
