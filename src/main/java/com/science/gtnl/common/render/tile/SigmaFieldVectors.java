package com.science.gtnl.common.render.tile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.renderer.Tessellator;

import org.joml.Vector3d;
import org.lwjgl.opengl.GL11;

import com.gtnllib.utils.Vec3d;
import com.science.gtnl.client.SigmaTrackInput;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Field;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Generator;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class SigmaFieldVectors {

    private static final Map<SigmaCalibration, Lattice> CACHE = new WeakHashMap<>();
    private static final double LOG_RANGE = Math.log(7);

    private static final Vec3d[] GRID = new Vec3d[9 * 5 * 9];

    static {
        int i = 0;
        for (int x = -12; x <= 12; x += 3) {
            for (int y = -6; y <= 6; y += 3) {
                for (int z = -12; z <= 12; z += 3) GRID[i++] = new Vec3d(x, y, z);
            }
        }
    }

    private static class Lattice {

        private final float[] vertices = new float[GRID.length * 18];
        private final int[] colors = new int[GRID.length];
        private final boolean[] sparse = new boolean[GRID.length];
        private final Vector3d p = new Vector3d();
        private final Vector3d b = new Vector3d();
        private final Vector3d u = new Vector3d();
        private final Vector3d v = new Vector3d();
        private int revision = -1;
        private Generator preview;
        private long updated;

        private void refresh(SigmaCalibration track, int selected, Generator next) {
            if (revision == track.revision()) {
                if (preview == next) return;
                // Keep the manipulator responsive while throttling only the background field during a drag.
                if (next != null && System.nanoTime() - updated < 33_333_333L) return;
            }
            List<Generator> sources = track.sources();
            if (next != null) {
                sources = new ArrayList<>(sources);
                sources.set(selected, next);
            }
            Field field = new Field(track.puzzle(), sources);
            for (int i = 0; i < GRID.length; i++) {
                Vec3d center = GRID[i];
                colors[i] = 0;
                if (!field.sample(p.set(center.x(), center.y(), center.z()), b)) continue;
                double strength = b.length();
                if (strength < 1e-8 || track.puzzle()
                    .obstruction(center, Vec3d.ZERO) <= 1) continue;
                sparse[i] = i % (strength < 0.03 ? 5 : 3) == 0;
                for (int k = 0; !sparse[i] && k < sources.size(); k++) {
                    Generator source = sources.get(k);
                    double radius = Math.max(4, source.radius());
                    sparse[i] = center.distanceToSqr(source.center()) <= radius * radius;
                }
                arrow(i, strength);
            }
            preview = next;
            revision = track.revision();
            updated = System.nanoTime();
        }

        private void arrow(int i, double magnitude) {
            double t = Math.min(1, Math.log1p(12 * magnitude) / LOG_RANGE);
            double length = 0.6 + t;
            b.div(magnitude);
            if (Math.abs(b.y) > 0.95) u.set(0, -b.z, b.y);
            else u.set(-b.z, 0, b.x);
            u.normalize(0.13 * length);
            b.cross(u, v);
            int base = i * 18;
            vertex(base, b, -0.5 * length);
            vertex(base + 3, b, 0.5 * length);
            p.fma(0.2 * length, b);
            vertex(base + 6, u, 1);
            vertex(base + 9, u, -1);
            vertex(base + 12, v, 1);
            vertex(base + 15, v, -1);
            colors[i] = (magnitude < 0.03 ? 160 : 225) << 24 | (int) (44 + 147 * t) << 16
                | (int) (74 + 150 * t) << 8
                | (int) (128 + 127 * t);
        }

        private void vertex(int offset, Vector3d direction, double scale) {
            vertices[offset] = (float) (p.x + direction.x * scale);
            vertices[offset + 1] = (float) (p.y + direction.y * scale);
            vertices[offset + 2] = (float) (p.z + direction.z * scale);
        }

        private void emit(Tessellator t, int index) {
            t.addVertex(vertices[index], vertices[index + 1], vertices[index + 2]);
        }
    }

    public static void draw(SigmaCalibration track, Vec3d eye) {
        int density = SigmaTrackInput.fieldDensity();
        if (density == 0) return;
        int selected = SigmaTrackInput.selected(track);
        Generator preview = null;
        if (selected >= 0 && selected < track.sources()
            .size()) {
            Generator source = SigmaTrackInput.preview(selected, track);
            if (source != track.sources()
                .get(selected)) preview = source;
        }
        Lattice lattice = CACHE.computeIfAbsent(track, ignored -> new Lattice());
        lattice.refresh(track, selected, preview);
        GL11.glDepthMask(false);
        GL11.glLineWidth(2);
        Tessellator t = Tessellator.instance;
        t.startDrawing(GL11.GL_LINES);
        for (int i = 0; i < GRID.length; i++) {
            int color = lattice.colors[i];
            if (color == 0 || density == 1 && !lattice.sparse[i]) continue;
            double distance = eye.distanceToSqr(GRID[i]);
            if (distance < 6.25) continue;
            int alpha = (int) ((color >>> 24) * Math.min(1, (distance - 6.25) / 18));
            t.setColorRGBA_I(color & 0xffffff, alpha);
            int base = i * 18;
            lattice.emit(t, base);
            lattice.emit(t, base + 3);
            for (int k = 6; k < 18; k += 3) {
                lattice.emit(t, base + 3);
                lattice.emit(t, base + k);
            }
        }
        t.draw();
        GL11.glDepthMask(true);
    }
}
