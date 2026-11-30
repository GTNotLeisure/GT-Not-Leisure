package com.science.gtnl.common.gui.recipe;

import static com.science.gtnl.common.gui.recipe.NaniteGauge.RADIUS;
import static com.science.gtnl.common.gui.recipe.NaniteGauge.SCALE_RADIUS;
import static com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.mix;
import static com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.pathPixels;

import java.util.List;

import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizons.modularui.api.math.Pos2d;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard;
import com.science.gtnl.common.gui.recipe.NaniteGauge.Range;
import com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.Fibre;
import com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.Layer;
import com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.Ramp;
import com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.Style;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class NaniteGaugePanel {

    public static final int WIDTH = TreeDiagramNEIBoard.WIDTH, HEIGHT = 200;
    public static final int CENTER_X = WIDTH / 2, CENTER_Y = HEIGHT / 2;
    private static final int CORE_RADIUS = 15;
    private static final int SEGMENTS = 72;
    private static final double TICK_HALF_TURN = 0.55 / (2 * Math.PI * SCALE_RADIUS);
    private static final double[] DX = new double[SEGMENTS + 1], DY = new double[SEGMENTS + 1];
    private static final NaniteGauge[] GAUGES = NaniteGauge.values();
    private static final NaniteGaugePanel[] PANELS = new NaniteGaugePanel[2];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = 2 * Math.PI * i / SEGMENTS;
            DX[i] = Math.sin(angle);
            DY[i] = -Math.cos(angle);
        }
    }

    private final Layer layer;
    private final Style style;
    private final int[][] colors = new int[GAUGES.length][SEGMENTS];

    private NaniteGaugePanel(Style style) {
        this.style = style;
        List<Fibre> traces = new ObjectArrayList<>();
        for (NaniteGauge gauge : GAUGES) {
            traces
                .add(new Fibre(spoke(gauge.center()), style.ramp(gauge.net), gauge.ordinal() / (float) GAUGES.length));
        }
        layer = new Layer(style, traces, HEIGHT);
        paintSocket(CENTER_X, CENTER_Y, CORE_RADIUS);
        for (NaniteGauge gauge : GAUGES) {
            Pos2d center = gauge.center();
            paintSocket(center.x, center.y, RADIUS);
            paintScale(center);
            Ramp ramp = style.ramp(gauge.net);
            int start = gauge == NaniteGauge.FAILURE ? 0xFFCC5059 : ramp.at(1);
            int end = gauge == NaniteGauge.FAILURE ? (style.dark() ? 0xFFFFB3A6 : 0xFFA62E44) : ramp.at(3);
            for (int i = 0; i < SEGMENTS; i++) {
                colors[gauge.ordinal()][i] = mix(start, end, 0.5 + (DX[i] - DY[i]) * 0.35);
            }
        }
    }

    private static int[] spoke(Pos2d center) {
        double length = Math.hypot(center.x - CENTER_X, center.y - CENTER_Y);
        double ux = (center.x - CENTER_X) / length, uy = (center.y - CENTER_Y) / length;
        return pathPixels(
            new int[] { CENTER_X + (int) Math.round(CORE_RADIUS * ux), CENTER_Y + (int) Math.round(CORE_RADIUS * uy),
                center.x - (int) Math.round(RADIUS * ux), center.y - (int) Math.round(RADIUS * uy) });
    }

    private void paintScale(Pos2d center) {
        int origin = center.y * WIDTH + center.x;
        int color = mix(style.label(), style.frame(), 0.35);
        for (int r = RADIUS + 2; r < SCALE_RADIUS; r++) {
            layer.pixels[origin - r * WIDTH] = color;
            layer.pixels[origin + r * WIDTH] = color;
            layer.pixels[origin - r] = color;
            layer.pixels[origin + r] = color;
        }
    }

    private void paintSocket(int cx, int cy, int radius) {
        for (int dy = -radius - 1; dy <= radius + 1; dy++) {
            for (int dx = -radius - 1; dx <= radius + 1; dx++) {
                double r = Math.hypot(dx + 0.5, dy + 0.5);
                if (r > radius + 1) continue;
                int track = mix(style.socketUsed(), style.frame(), 0.45);
                int face = mix(style.socketUsed(), track, r - radius + 3);
                int index = (cy + dy) * WIDTH + cx + dx;
                layer.pixels[index] = mix(face, layer.pixels[index], r - radius);
            }
        }
    }

    public static NaniteGaugePanel current() {
        Style style = TreeDiagramNEIBoard.style();
        int index = style.dark() ? 1 : 0;
        if (PANELS[index] == null) PANELS[index] = new NaniteGaugePanel(style);
        return PANELS[index];
    }

    public void draw(float x, float y, double[] fractions, Range[] ranges, double progress, float phase) {
        layer.drawTexture(x, y);
        TreeDiagramBoard quads = new TreeDiagramBoard(x, y);
        layer.drawSignals(quads, style, phase);
        quads.slot(CENTER_X - 9, CENTER_Y - 9, 18, style.ringAccentDim());
        for (int i = 0; i < 3; i++) {
            int step = ((int) (phase * SEGMENTS) + i * SEGMENTS / 3) % SEGMENTS;
            quads.rect(
                CENTER_X + (float) DX[step] * CORE_RADIUS - 1,
                CENTER_Y + (float) DY[step] * CORE_RADIUS - 1,
                2,
                2,
                style.accent());
        }
        quads.flush();
        if (fractions == null) return;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        Tessellator mesh = Tessellator.instance;
        mesh.startDrawingQuads();
        for (NaniteGauge gauge : GAUGES) {
            Pos2d center = gauge.center();
            int index = gauge.ordinal();
            float cx = x + center.x, cy = y + center.y;
            Range range = ranges[index];
            if (range != null && range.minimum() < range.maximum()) {
                double from = range.fraction(range.minimum()), to = range.fraction(range.maximum());
                int color = style.ramp(gauge.net)
                    .at(style.dark() ? 2 : 3);
                mesh.setColorRGBA_I(color, 112);
                band(mesh, cx, cy, from, to, RADIUS + 1.5, SCALE_RADIUS - 0.5);
                mesh.setColorRGBA_I(color, 255);
                rangeTick(mesh, cx, cy, from);
                rangeTick(mesh, cx, cy, to);
            }
            double steps = fractions[index] * progress * SEGMENTS;
            for (int i = 0; i < steps; i++) {
                double part = Math.min(1, steps - i);
                double rightX = DX[i] + (DX[i + 1] - DX[i]) * part;
                double rightY = DY[i] + (DY[i + 1] - DY[i]) * part;
                int color = colors[index][i];
                mesh.setColorRGBA_I(color, 58);
                segment(mesh, cx, cy, DX[i], DY[i], rightX, rightY, RADIUS - 3.5, RADIUS + 1.5);
                mesh.setColorRGBA_I(color, 255);
                segment(mesh, cx, cy, DX[i], DY[i], rightX, rightY, RADIUS - 2.5, RADIUS);
            }
        }
        mesh.draw();
        GL11.glPopAttrib();
    }

    private static void band(Tessellator mesh, float cx, float cy, double from, double to, double inner, double outer) {
        double first = from * SEGMENTS, last = to * SEGMENTS;
        for (int step = (int) Math.floor(first); step < last; step++) {
            int i = Math.floorMod(step, SEGMENTS);
            double start = Math.max(0, first - step), end = Math.min(1, last - step);
            double dx = DX[i + 1] - DX[i], dy = DY[i + 1] - DY[i];
            segment(
                mesh,
                cx,
                cy,
                DX[i] + start * dx,
                DY[i] + start * dy,
                DX[i] + end * dx,
                DY[i] + end * dy,
                inner,
                outer);
        }
    }

    private static void rangeTick(Tessellator mesh, float cx, float cy, double fraction) {
        band(mesh, cx, cy, fraction - TICK_HALF_TURN, fraction + TICK_HALF_TURN, RADIUS + 1, SCALE_RADIUS + 0.5);
    }

    private static void segment(Tessellator mesh, float cx, float cy, double sx, double sy, double ex, double ey,
        double inner, double outer) {
        mesh.addVertex(cx + sx * outer, cy + sy * outer, 0);
        mesh.addVertex(cx + ex * outer, cy + ey * outer, 0);
        mesh.addVertex(cx + ex * inner, cy + ey * inner, 0);
        mesh.addVertex(cx + sx * inner, cy + sy * inner, 0);
    }
}
