package com.science.gtnl.client;

import java.nio.FloatBuffer;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.Tessellator;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.gtnllib.utils.Vec3d;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Generator;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.Action;
import com.science.gtnl.common.render.tile.SigmaSources;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class SigmaGizmo {

    private static final int SEGMENTS = 72;
    private static final int[] COLORS = { 0xff6666, 0x7aff97, 0x61baff };
    private static final Vec3d[] PADS = new Vec3d[3];
    private static final Vec3d[][] CIRCLES = new Vec3d[3][SEGMENTS + 1];

    static {
        for (int axis = 0; axis < 3; axis++) {
            Vec3d a = SigmaCalibration.axis((axis + 1) % 3), b = SigmaCalibration.axis((axis + 2) % 3);
            PADS[axis] = a.add(b);
            for (int i = 0; i <= SEGMENTS; i++) {
                double angle = i * Math.PI * 2 / SEGMENTS;
                CIRCLES[axis][i] = a.scale(Math.cos(angle))
                    .add(b.scale(Math.sin(angle)));
            }
        }
    }

    private static final String[] LABELS = { "X", "Y", "Z" };
    private static final String[] NUMBERS = new String[SigmaCalibration.LIMIT];
    private static final int CENTER = 6;
    private static final int NONE = -1;
    private static final int GOLD = 0xffc15e;
    private static final int INK = 0x091727;
    private final float[] centerX = new float[SigmaCalibration.LIMIT];
    private final float[] centerY = new float[SigmaCalibration.LIMIT];
    private final float[] depths = new float[SigmaCalibration.LIMIT];
    private final float[] endX = new float[3], endY = new float[3];
    private final float[] padX = new float[3], padY = new float[3];
    private final float[][] ringX = new float[3][SEGMENTS + 1], ringY = new float[3][SEGMENTS + 1];
    private float focal, radius;
    private int revision;
    private long releaseTime;
    private boolean moved;

    static {
        for (int i = 0; i < NUMBERS.length; i++) NUMBERS[i] = "#" + (i + 1);
    }

    private final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private final Matrix4f transform = new Matrix4f();
    private final Matrix4f inverse = new Matrix4f();
    private final Matrix4f view = new Matrix4f();
    private final Vector4f point = new Vector4f();
    private int width, height, selected = -1, dragging = -1, startX, startY, delta;
    private float dx, dy;

    public enum Mode {

        MOVE("move", Keyboard.KEY_G),
        ROTATE("rotate", Keyboard.KEY_R),
        SCALE("scale", Keyboard.KEY_S);

        private final String key;
        private final int code;

        Mode(String key, int code) {
            this.key = key;
            this.code = code;
        }

        public String key() {
            return key;
        }

        public int code() {
            return code;
        }
    }

    private Mode mode = Mode.MOVE;
    private Vec3d anchor, normal;
    private Action operation;
    private Generator preview;

    public void capture() {
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, matrix);
        view.set(matrix);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, matrix);
        focal = Math.abs(matrix.get(5));
        transform.set(matrix)
            .mul(view);
        transform.invert(inverse);
    }

    public boolean hovering(SigmaCalibration track, Vec3d eye, float x, float y) {
        point.set(x * 2 - 1, y * 2 - 1, 0.9f, 1);
        inverse.transform(point);
        if (point.w == 0) return false;
        Vec3d ray = new Vec3d(point.x / point.w, point.y / point.w, point.z / point.w).subtract(eye)
            .normalize();
        double hit = track.puzzle()
            .obstruction(eye, ray.scale(52)) * 52;
        if (!Double.isFinite(hit)) return false;
        for (Generator g : track.sources()) {
            double d = g.center()
                .subtract(eye)
                .dot(ray);
            if (d >= 0 && d < hit
                && eye.add(ray.scale(d))
                    .distanceToSqr(g.center()) < 0.25)
                return false;
        }
        return true;
    }

    public void select(int index) {
        selected = index;
        cancel();
    }

    public int selected() {
        return selected;
    }

    public Mode mode() {
        return mode;
    }

    public void mode(Mode mode) {
        cancel();
        this.mode = mode;
    }

    public void toggle() {
        mode(mode == Mode.MOVE ? Mode.ROTATE : Mode.MOVE);
    }

    public void cancel() {
        dragging = -1;
        releaseTime = 0;
        moved = false;
        operation = null;
        preview = null;
        delta = 0;
    }

    public Generator selectedSource(SigmaCalibration track) {
        if (selected < 0 || selected >= track.sources()
            .size()) return null;
        if (preview != null
            && (track.revision() != revision || releaseTime != 0 && System.nanoTime() - releaseTime > 750_000_000L))
            cancel();
        return preview != null ? preview
            : track.sources()
                .get(selected);
    }

    private boolean project(Vec3d p) {
        return project(p, Vec3d.ZERO, 0);
    }

    private boolean project(Vec3d p, Vec3d offset, double scale) {
        point.set(
            (float) (p.x() + offset.x() * scale),
            (float) (p.y() + offset.y() * scale),
            (float) (p.z() + offset.z() * scale),
            1);
        transform.transform(point);
        if (point.w <= 0.05f) return false;
        point.x = (1 + point.x / point.w) * width / 2;
        point.y = (1 - point.y / point.w) * height / 2;
        return true;
    }

    // Render and hit-test the same projected geometry. Keep distant handles large enough to grab.
    private void layout(SigmaCalibration track, Vec3d eye) {
        for (int i = 0; i < track.sources()
            .size(); i++) {
            Vec3d p = (i == selected ? selectedSource(track)
                : track.sources()
                    .get(i)).center();
            depths[i] = 0;
            if (!project(p) || !track.visible(eye, p)) continue;
            centerX[i] = point.x;
            centerY[i] = point.y;
            depths[i] = point.w;
        }
        if (selected < 0 || selected >= track.sources()
            .size() || depths[selected] == 0) return;
        Vec3d p = selectedSource(track).center();
        float pixels = height * focal * 0.5f / depths[selected];
        radius = Math.max(36, Math.min(68, 2 * pixels)) / pixels;
        for (int a = 0; a < 3; a++) {
            if (mode == Mode.ROTATE) {
                for (int i = 0; i <= SEGMENTS; i++) {
                    boolean valid = project(p, CIRCLES[a][i], radius * 0.8);
                    ringX[a][i] = valid ? point.x : Float.NaN;
                    ringY[a][i] = point.y;
                }
            } else {
                boolean valid = project(p, SigmaCalibration.axis(a), radius);
                endX[a] = valid ? point.x : Float.NaN;
                endY[a] = point.y;
                valid = project(p, PADS[a], radius * 0.4);
                padX[a] = valid ? point.x : Float.NaN;
                padY[a] = point.y;
            }
        }
    }

    private static float distance(float x, float y, float px, float py) {
        float a = x - px, b = y - py;
        return a * a + b * b;
    }

    private int nearestCenter(SigmaCalibration track, int x, int y) {
        int closest = NONE;
        float best = 100;
        for (int i = 0; i < track.sources()
            .size(); i++) {
            if (depths[i] == 0) continue;
            float d = distance(x, y, centerX[i], centerY[i]);
            if (d < best || d == best && closest >= 0 && depths[i] < depths[closest]) {
                best = d;
                closest = i;
            }
        }
        return closest;
    }

    private int handle(int x, int y) {
        float cx = centerX[selected], cy = centerY[selected];
        float best = 36;
        int closest = NONE;
        for (int a = 0; a < 3; a++) {
            if (mode == Mode.ROTATE) {
                for (int i = 0; i < SEGMENTS; i++) {
                    float d = distance(x, y, ringX[a][i], ringY[a][i]);
                    if (d < best) {
                        best = d;
                        closest = a;
                    }
                }
            } else {
                if (mode == Mode.MOVE && distance(cx, cy, padX[a], padY[a]) >= 144
                    && distance(x, y, padX[a], padY[a]) <= 25) return a + 3;
                float u = endX[a] - cx, v = endY[a] - cy;
                float length = u * u + v * v;
                if (length < 144) continue;
                float f = Math.max(0, Math.min(1, ((x - cx) * u + (y - cy) * v) / length));
                float d = distance(x, y, cx + u * f, cy + v * f);
                if (d < best) {
                    best = d;
                    closest = a;
                }
            }
        }
        return closest;
    }

    public void draw(SigmaCalibration track, Vec3d eye, FontRenderer font, int width, int height, int x, int y) {
        this.width = width;
        this.height = height;
        layout(track, eye);
        boolean active = selectedSource(track) != null && depths[selected] > 0;
        int hover = nearestCenter(track, x, y);
        int hot = dragging >= 0 ? dragging : hover < 0 && active ? handle(x, y) : NONE;
        Tessellator t = Tessellator.instance;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LINE_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        if (active) drawHandles(t, hot);
        t.startDrawing(GL11.GL_TRIANGLES);
        for (int i = 0; i < track.sources()
            .size(); i++) {
            if (depths[i] == 0 || i == selected) continue;
            marker(
                t,
                track.sources()
                    .get(i),
                i,
                hover == i);
        }
        if (active) marker(t, selectedSource(track), selected, hover == selected || dragging == CENTER);
        t.draw();
        GL11.glPopAttrib();
        for (int i = 0; i < track.sources()
            .size(); i++) {
            if (depths[i] > 0) font.drawStringWithShadow(
                NUMBERS[i],
                (int) centerX[i] + 8,
                (int) centerY[i] - 14,
                i == selected ? GOLD : 0xe9f8ff);
        }
        if (!active) return;
        for (int a = 0; a < 3; a++) {
            float px = mode == Mode.ROTATE ? ringX[a][9] : endX[a];
            float py = mode == Mode.ROTATE ? ringY[a][9] : endY[a];
            float u = px - centerX[selected], v = py - centerY[selected];
            float length = (float) Math.hypot(u, v);
            if (!(length >= 12)) continue;
            font.drawStringWithShadow(
                LABELS[a],
                (int) (px + 9 * u / length) - 3,
                (int) (py + 9 * v / length) - 4,
                hot == a ? 0xffffff : COLORS[a]);
        }
    }

    private void marker(Tessellator t, Generator source, int index, boolean hover) {
        float x = centerX[index], y = centerY[index];
        int sides = switch (source.kind()) {
            case FIELD -> 24;
            case COIL -> 6;
            case WIRE -> 4;
        };
        int color = SigmaSources.color(source.kind());
        float r = hover ? 8 : index == selected ? 7 : 5;
        disc(t, x, y, sides, r + 1, INK);
        disc(t, x, y, sides, r, hover ? 0xffffff : index == selected ? GOLD : color);
        disc(t, x, y, sides, r - 1.5f, INK);
        disc(t, x, y, 12, 2, index == selected ? color : 0xffffff);
    }

    private static void disc(Tessellator t, float x, float y, int sides, float r, int color) {
        t.setColorOpaque_I(color);
        int step = SEGMENTS / sides;
        for (int i = 0; i < SEGMENTS; i += step) {
            Vec3d a = CIRCLES[2][i], b = CIRCLES[2][i + step];
            t.addVertex(x, y, 0);
            t.addVertex(x + r * a.x(), y + r * a.y(), 0);
            t.addVertex(x + r * b.x(), y + r * b.y(), 0);
        }
    }

    private void drawHandles(Tessellator t, int hot) {
        float x = centerX[selected], y = centerY[selected];
        GL11.glLineWidth(3);
        t.startDrawing(GL11.GL_LINES);
        for (int a = 0; a < 3; a++) {
            t.setColorOpaque_I(hot == a ? 0xffffff : COLORS[a]);
            if (mode == Mode.ROTATE) {
                for (int i = 0; i < SEGMENTS; i++) {
                    if (!Float.isFinite(ringX[a][i]) || !Float.isFinite(ringX[a][i + 1])) continue;
                    t.addVertex(ringX[a][i], ringY[a][i], 0);
                    t.addVertex(ringX[a][i + 1], ringY[a][i + 1], 0);
                }
            } else if (distance(x, y, endX[a], endY[a]) >= 144) {
                t.addVertex(x, y, 0);
                t.addVertex(endX[a], endY[a], 0);
            }
        }
        t.draw();
        if (mode == Mode.ROTATE) return;
        t.startDrawing(GL11.GL_TRIANGLES);
        for (int a = 0; a < 3; a++) {
            float px = endX[a], py = endY[a];
            float length = (float) Math.hypot(px - x, py - y);
            t.setColorOpaque_I(hot == a ? 0xffffff : COLORS[a]);
            if (length >= 12) {
                float u = (px - x) / length, v = (py - y) / length;
                if (mode == Mode.SCALE) square(t, px, py, 4);
                else {
                    t.addVertex(px, py, 0);
                    t.addVertex(px - 9 * u - 4 * v, py - 9 * v + 4 * u, 0);
                    t.addVertex(px - 9 * u + 4 * v, py - 9 * v - 4 * u, 0);
                }
            }
            if (mode == Mode.MOVE && distance(x, y, padX[a], padY[a]) >= 144) {
                t.setColorOpaque_I(hot == a + 3 ? 0xffffff : COLORS[a]);
                square(t, padX[a], padY[a], 3);
            }
        }
        t.draw();
    }

    private static void square(Tessellator t, float x, float y, float r) {
        t.addVertex(x - r, y - r, 0);
        t.addVertex(x + r, y - r, 0);
        t.addVertex(x + r, y + r, 0);
        t.addVertex(x - r, y - r, 0);
        t.addVertex(x + r, y + r, 0);
        t.addVertex(x - r, y + r, 0);
    }

    private Vec3d unproject(int x, int y, float z) {
        point.set(2f * x / width - 1, 1 - 2f * y / height, z, 1);
        inverse.transform(point);
        return new Vec3d(point.x / point.w, point.y / point.w, point.z / point.w);
    }

    private Vec3d intersect(Vec3d center, int x, int y) {
        Vec3d origin = unproject(x, y, -1);
        Vec3d ray = unproject(x, y, 0.9f).subtract(origin);
        double denom = normal.dot(ray);
        if (Math.abs(denom) < 1e-5) return null;
        double depth = center.subtract(origin)
            .dot(normal) / denom;
        return depth > 0 ? origin.add(ray.scale(depth)) : null;
    }

    public boolean dragging() {
        return dragging >= 0;
    }

    public void press(SigmaCalibration track, Vec3d eye, int x, int y) {
        cancel();
        if (width <= 0 || height <= 0) return;
        layout(track, eye);
        int hit = nearestCenter(track, x, y);
        if (hit >= 0) {
            select(hit);
            if (mode == Mode.ROTATE) return;
            dragging = CENTER;
        } else if (selectedSource(track) != null && depths[selected] > 0) dragging = handle(x, y);
        if (dragging < 0) {
            select(NONE);
            return;
        }
        revision = track.revision();
        startX = x;
        startY = y;
        Vec3d p = selectedSource(track).center();
        Vec3d facing = eye.subtract(p)
            .normalize();
        if (dragging == CENTER) {
            normal = facing;
        } else if (dragging >= 3) {
            normal = SigmaCalibration.axis(dragging - 3);
        } else {
            Vec3d axis = SigmaCalibration.axis(dragging);
            normal = mode == Mode.ROTATE ? axis
                : facing.subtract(axis.scale(facing.dot(axis)))
                    .normalize();
        }
        anchor = intersect(p, x, y);
        if (mode == Mode.ROTATE && (anchor == null || Math.abs(facing.dot(normal)) < 0.12)) {
            // An edge-on rotation ring has no stable ray-plane intersection. Use its projected tangent.
            int nearest = 0;
            float best = Float.POSITIVE_INFINITY;
            for (int i = 0; i < SEGMENTS; i++) {
                float d = distance(x, y, ringX[dragging][i], ringY[dragging][i]);
                if (d < best) {
                    nearest = i;
                    best = d;
                }
            }
            int next = (nearest + 1) % SEGMENTS, prev = (nearest + SEGMENTS - 1) % SEGMENTS;
            float u = ringX[dragging][next] - ringX[dragging][prev];
            float v = ringY[dragging][next] - ringY[dragging][prev];
            float length = (float) Math.hypot(u, v);
            dx = length > 0.5f ? u / length : 1;
            dy = length > 0.5f ? v / length : 0;
            anchor = null;
        } else if (anchor == null) cancel();
    }

    private static double snap(double value, double step) {
        return Math.round(value / step) * step;
    }

    public void drag(SigmaCalibration track, Vec3d eye, int x, int y) {
        if (selectedSource(track) == null || !dragging()) return;
        if (track.revision() != revision) {
            cancel();
            return;
        }
        if (!moved && distance(x, y, startX, startY) < 4) return;
        moved = true;
        Generator g = track.sources()
            .get(selected);
        Vec3d p = g.center();
        Vec3d hit = anchor == null ? null : intersect(p, x, y);
        if (anchor != null && hit == null) return;
        boolean grid = GuiScreen.isShiftKeyDown();
        if (mode == Mode.ROTATE) {
            double degrees;
            if (anchor == null) degrees = ((x - startX) * dx + (y - startY) * dy) * 1.5;
            else {
                Vec3d a = anchor.subtract(p), b = hit.subtract(p);
                degrees = Math.toDegrees(Math.atan2(normal.dot(a.cross(b)), a.dot(b)));
            }
            int value = (int) Math.round(snap(degrees, grid ? 15 : 0.5) * 1000);
            if (operation == Action.ROTATE && delta == value) return;
            operation = Action.ROTATE;
            delta = value;
            preview = SigmaCalibration.transform(g, operation, dragging, delta);
            return;
        }
        Vec3d offset = hit.subtract(anchor);
        if (mode == Mode.SCALE) {
            boolean strength = dragging == 1 || g.kind() == MagneticTrack.Kind.WIRE;
            double change = dragging == CENTER ? (startY - y) * 0.03 : SigmaCalibration.component(offset, dragging);
            double value = (strength ? g.strength() : g.radius()) + change * (strength ? 0.1 : 0.6);
            operation = strength ? Action.STRENGTH : Action.RADIUS;
            delta = (int) Math.round(snap(value, grid ? (strength ? 0.1 : 0.5) : 0.01) * 1000);
            Generator scaled = SigmaCalibration.transform(g, operation, 0, delta);
            if (!scaled.equals(preview)) preview = scaled;
            return;
        }
        if (dragging < 3) offset = SigmaCalibration.axis(dragging)
            .scale(SigmaCalibration.component(offset, dragging));
        double step = grid ? 0.5 : 0.01;
        Vec3d position = p.add(snap(offset.x(), step), snap(offset.y(), step), snap(offset.z(), step));
        if (position.equals(selectedSource(track).center()) || !track.validPosition(eye, position, selected)) return;
        preview = new Generator(g.kind(), position, g.angles(), g.strength(), g.radius(), g.paid());
        operation = Action.TRANSLATE;
    }

    public void release(SigmaCalibration track) {
        if (!dragging()) return;
        if (track.revision() != revision || preview == null
            || preview.equals(
                track.sources()
                    .get(selected))) {
            cancel();
            return;
        }
        if (operation == Action.TRANSLATE) SigmaTrackInput.translate(selected, preview.center());
        else SigmaTrackInput.send(operation, selected, dragging < 3 ? dragging : 0, delta);
        // Keep the visual result until the authoritative revision arrives, including on high-latency servers.
        releaseTime = System.nanoTime();
        dragging = NONE;
    }
}
