package com.science.gtnl.common.render.tile;

import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;

import com.gtnllib.utils.Vec3d;
import com.science.gtnl.client.SigmaTrackInput;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Generator;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Kind;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class SigmaSources {

    private static final int[] COLORS = { 0x5fa8ff, 0xb88cff, 0x4de2f0 };
    private static final int[] meshes = new int[4];
    private static final double[] radii = new double[SigmaCalibration.LIMIT];
    private static final int[] torus = new int[SigmaCalibration.LIMIT];

    public static int color(Kind kind) {
        return COLORS[kind.ordinal()];
    }

    public static void render(SigmaCalibration track, Vec3d eye) {
        Tessellator t = Tessellator.instance;
        if (meshes[0] == 0) {
            for (int i = 0; i < meshes.length; i++) {
                meshes[i] = GL11.glGenLists(1);
                GL11.glNewList(meshes[i], GL11.GL_COMPILE);
                build(t, i == 3 ? 4 : i, 1);
                GL11.glEndList();
            }
        }
        SigmaFieldVectors.draw(track, eye);
        GL11.glLineWidth(2);
        t.startDrawing(GL11.GL_LINES);
        t.setColorOpaque_I(0xffda73);
        arrow(
            t,
            track.puzzle()
                .start(),
            new Vec3d(2, 0, 0),
            0.45);
        t.draw();
        int selected = SigmaTrackInput.selected(track);
        for (int i = 0; i < track.sources()
            .size(); i++) {
            Generator g = SigmaTrackInput.preview(i, track);
            boolean highlight = selected == i;
            int color = highlight ? 0xffb84d : color(g.kind());
            GL11.glPushMatrix();
            GL11.glTranslated(
                g.center()
                    .x(),
                g.center()
                    .y(),
                g.center()
                    .z());
            GL11.glRotated(
                g.angles()
                    .z(),
                0,
                0,
                1);
            GL11.glRotated(
                g.angles()
                    .y(),
                0,
                1,
                0);
            GL11.glRotated(
                g.angles()
                    .x(),
                1,
                0,
                0);
            GL11.glPushMatrix();
            GL11.glScaled(0.21, 0.21, 0.21);
            tint(highlight ? 0xffe6a3 : 0xeeffff, 1);
            GL11.glCallList(meshes[3]);
            GL11.glPopMatrix();
            GL11.glLineWidth(2);
            tint(color, 1);
            if (g.kind() == Kind.WIRE) GL11.glCallList(meshes[2]);
            else {
                double length = Math
                    .copySign(g.kind() == Kind.FIELD ? Math.min(g.radius() * 0.9, 2.2) : 2, g.strength());
                t.startDrawing(GL11.GL_LINES);
                t.setColorOpaque_I(color);
                arrow(t, Vec3d.ZERO, new Vec3d(0, 0, length), 0.45);
                t.draw();
                tint(color, 1);
                if (g.kind() == Kind.COIL) {
                    if (torus[i] == 0) torus[i] = GL11.glGenLists(1);
                    if (radii[i] != g.radius()) {
                        GL11.glNewList(torus[i], GL11.GL_COMPILE);
                        build(t, 3, g.radius());
                        GL11.glEndList();
                        radii[i] = g.radius();
                    }
                    GL11.glCallList(torus[i]);
                } else {
                    GL11.glDepthMask(false);
                    GL11.glScaled(g.radius(), g.radius(), g.radius());
                    tint(color, highlight ? 0.13f : 0.075f);
                    GL11.glCallList(meshes[0]);
                    GL11.glLineWidth(1);
                    tint(color, 0.3f);
                    GL11.glCallList(meshes[1]);
                    GL11.glDepthMask(true);
                }
            }
            GL11.glPopMatrix();
        }
        GL11.glColor4f(1, 1, 1, 1);
    }

    private static void tint(int rgb, float alpha) {
        GL11.glColor4f((rgb >> 16) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, alpha);
    }

    private static void arrow(Tessellator t, Vec3d base, Vec3d vector, double length) {
        Vec3d end = base.add(vector);
        Vec3d n = vector.normalize();
        Vec3d u = Vec3d.rightOf(n)
            .scale(length * 0.38);
        Vec3d v = n.cross(u);
        Vec3d stem = end.subtract(n.scale(length));
        segment(t, base, end);
        segment(t, end, stem.add(u));
        segment(t, end, stem.subtract(u));
        segment(t, end, stem.add(v));
        segment(t, end, stem.subtract(v));
    }

    private static void segment(Tessellator t, Vec3d a, Vec3d b) {
        t.addVertex(a.x(), a.y(), a.z());
        t.addVertex(b.x(), b.y(), b.z());
    }

    private static void build(Tessellator t, int mesh, double radius) {
        int columns = switch (mesh) {
            case 0 -> 24;
            case 1 -> 14;
            case 2 -> 12;
            case 4 -> 8;
            default -> 36;
        };
        int rows = switch (mesh) {
            case 0 -> 18;
            case 1 -> 10;
            case 2 -> 1;
            case 4 -> 6;
            default -> 12;
        };
        t.startDrawing(mesh == 1 ? GL11.GL_LINES : GL11.GL_QUADS);
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                for (int k = 0; k < (mesh == 1 ? 6 : 4); k++) {
                    int corner = mesh == 1 ? (k % 2 == 0 ? 0 : (k + 1) / 2) : k;
                    double a = 2 * Math.PI * (column + (corner == 1 || corner == 2 ? 1 : 0)) / columns;
                    double v = (row + (corner >= 2 ? 1.0 : 0)) / rows;
                    double b = mesh == 3 ? v * Math.PI * 2 : (v - 0.5) * Math.PI;
                    double r = mesh == 2 ? 0.14 : mesh == 3 ? radius + 0.16 * Math.cos(b) : Math.cos(b);
                    double z = mesh == 2 ? 14 * v - 7 : (mesh == 3 ? 0.16 : 1) * Math.sin(b);
                    t.addVertex(r * Math.cos(a), r * Math.sin(a), z);
                }
            }
        }
        t.draw();
    }
}
