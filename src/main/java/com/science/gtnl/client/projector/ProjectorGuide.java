package com.science.gtnl.client.projector;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.common.util.ForgeDirection;

import org.joml.Vector2d;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.screen.RichTooltip;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.gui.widget.IconButton;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorGuide {

    public enum Action {
        TURN,
        ROLL,
        MIRROR,
        FRONT,
        PIVOT,
        UP,
        DOWN,
        GROUND,
        LAYER,
        HIGHER,
        LOWER
    }

    private static final int MIN_TOOLTIP_SPACE = 104;
    private static final int CYAN = 0x64EEFF, GOLD = 0xFFCE60, VIOLET = 0xE0A4FF, INK = 0x0A1029;
    private final Map<Action, IconButton> buttons = new EnumMap<>(Action.class);
    private final Vector2d[] axes = { new Vector2d(), new Vector2d(), new Vector2d() };
    private final Vector2d[] path = new Vector2d[33];
    private float alpha;

    public ProjectorGuide() {
        for (int i = 0; i < path.length; i++) path[i] = new Vector2d();
    }

    public IconButton bind(Action action, IconButton button) {
        buttons.put(action, button);
        return button;
    }

    public void draw(ExtendedFacing facing, boolean centered, int[] bounds, double x, double y, double z, double yaw,
        double pitch, int width, int height, int top, float zoom) {
        for (var entry : buttons.entrySet()) {
            IconButton button = entry.getValue();
            if (!button.isHovering() || !button.isAvailable()) continue;
            Action action = entry.getKey();
            if (action != Action.HIGHER && action != Action.LOWER) {
                // Prefer the outside of the toolbar. A narrow window may leave no space to its left.
                int space = button.getContext()
                    .getAbsMouseX();
                button.tooltipPos(space >= MIN_TOOLTIP_SPACE ? RichTooltip.Pos.LEFT : RichTooltip.Pos.VERTICAL);
            }
            if (action == Action.LOWER && GuiScreen.isShiftKeyDown()) return;
            axes[0].set(Math.sin(yaw), Math.sin(pitch) * Math.cos(yaw));
            axes[1].set(0, -Math.cos(pitch));
            axes[2].set(-Math.cos(yaw), Math.sin(pitch) * Math.sin(yaw));
            double scale = height / (2.0 * zoom);
            Vector2d controller = new Vector2d(width * .5, (height + top) * .5).fma((.5 - x) * scale, axes[0])
                .fma((.5 - y) * scale, axes[1])
                .fma((.5 - z) * scale, axes[2]);
            Vector2d center = new Vector2d(controller);
            for (int i = 0; i < 3; i++) center.fma((bounds[i] + bounds[i + 3]) * .5 * scale, axes[i]);
            Vector2d pivot = centered ? center : controller;
            double r = Math.max(
                20,
                Math.min(
                    52,
                    Math.min(Math.min(width - pivot.x, pivot.x), Math.min(height - pivot.y, pivot.y - top)) - 6));
            alpha = (float) (.84 + .16 * Math.sin(System.nanoTime() * 3.8e-9));
            // The preview already owns the viewport, scissor, matrices and GL state until render returns.
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, width, height, 0, -1, 1);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            paint(action, facing, pivot, center, centered ? controller : center, r);
            return;
        }
    }

    private Vector2d axis(ForgeDirection d) {
        return new Vector2d().fma(d.offsetX, axes[0])
            .fma(d.offsetY, axes[1])
            .fma(d.offsetZ, axes[2]);
    }

    private void paint(Action action, ExtendedFacing facing, Vector2d pivot, Vector2d center, Vector2d target,
        double r) {
        int sign = Mouse.isButtonDown(1) ? -1 : 1;
        ForgeDirection front = facing.getDirection();
        switch (action) {
            case TURN, ROLL -> {
                boolean turn = action == Action.TURN;
                Vector2d a = axis(turn ? ForgeDirection.EAST : facing.getRelativeLeftInWorld());
                Vector2d b = axis(
                    turn ? ForgeDirection.SOUTH
                        : ProjectorOrientation.nextRotation(facing, candidate -> true)
                            .getRelativeLeftInWorld());
                Vector2d n = axis(turn ? ForgeDirection.UP : front);
                dashed(new Vector2d(pivot).fma(-r * .75, n), new Vector2d(pivot).fma(r * .75, n), 0xFFFFFF);
                // Keep the rotation ellipse readable even when looking along its plane.
                double det = a.x * b.y - a.y * b.x;
                double lift = Math.copySign(Math.max(0, .3 - Math.abs(det)), det);
                double ax = a.x, ay = a.y;
                a.add(lift * b.y, -lift * b.x);
                b.add(-lift * ay, lift * ax);
                for (int side = -1; side <= 1; side += 2) {
                    for (int i = 0; i < path.length; i++) {
                        double angle = .16 + sign * i * 2.55 / (path.length - 1);
                        path[i].set(pivot)
                            .fma(side * r * Math.cos(angle), a)
                            .fma(side * r * Math.sin(angle), b);
                    }
                    arrow(path.length - 1, turn ? CYAN : GOLD);
                }
            }
            case MIRROR -> {
                Vector2d normal = axis(
                    GuiScreen.isShiftKeyDown() ? ForgeDirection.UP : facing.getRelativeLeftInWorld());
                Vector2d line = new Vector2d(-normal.y, normal.x);
                dashed(new Vector2d(pivot).fma(-r, line), new Vector2d(pivot).fma(r, line), VIOLET);
                for (int side = -1; side <= 1; side += 2) straight(pivot, normal, side * 5, side * r, VIOLET);
            }
            case FRONT -> {
                dashed(pivot, new Vector2d(pivot).fma(r, axis(front)), 0xFFFFFF);
                straight(pivot, axis(ProjectorOrientation.nextFront(front, sign)), 0, r, CYAN);
            }
            case PIVOT -> {
                dashed(pivot, target, GOLD);
                marker(target, 7, GOLD);
            }
            default -> {
                var start = ClientConfig.projector.layerStart;
                boolean layer = action == Action.LAYER || action == Action.HIGHER || action == Action.LOWER;
                Vector2d dir = new Vector2d(axes[layer ? start.axis : 1]);
                if (layer ? start.fromMax != (action == Action.LOWER) : action != Action.UP) dir.negate();
                if (dir.lengthSquared() < .001) dir.set(0, -1);
                dir.normalize();
                for (int side = -1; side <= 1; side += 2) {
                    straight(new Vector2d(center).add(-dir.y * side * 38, dir.x * side * 38), dir, -18, 23, GOLD);
                }
                if (action == Action.GROUND)
                    dashed(new Vector2d(center).add(-50, 28), new Vector2d(center).add(50, 28), GOLD);
                return;
            }
        }
        marker(pivot, 3, 0xFFFFFF);
    }

    private void straight(Vector2d origin, Vector2d dir, double start, double end, int color) {
        if (dir.lengthSquared() < .001) {
            marker(origin, 6, color);
            return;
        }
        dir.normalize();
        path[0].set(origin)
            .fma(start, dir);
        path[1].set(origin)
            .fma(end, dir);
        arrow(1, color);
    }

    private void arrow(int last, int color) {
        Vector2d tip = path[last];
        double length = Math.min(10, tip.distance(path[0]) * .45);
        int i = last - 1;
        while (i > 0 && tip.distanceSquared(path[i]) <= length * length) i--;
        Vector2d dir = new Vector2d(tip).sub(path[i])
            .normalize();
        Vector2d base = new Vector2d(tip).fma(-length, dir);
        for (int border = 1; border >= 0; border--) {
            color(border == 1 ? INK : color);
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int j = 0; j <= i; j++) {
                Vector2d a = path[Math.max(0, j - 1)], b = path[j + 1];
                double size = (1.45 + border) / a.distance(b);
                pair(path[j], (a.y - b.y) * size, (b.x - a.x) * size);
            }
            pair(base, -dir.y * (1.45 + border), dir.x * (1.45 + border));
            GL11.glEnd();
            GL11.glBegin(GL11.GL_TRIANGLES);
            double half = length * .55 + border * 1.6;
            pair(new Vector2d(base).fma(-border, dir), -dir.y * half, dir.x * half);
            GL11.glVertex2d(tip.x + dir.x * border * 2, tip.y + dir.y * border * 2);
            GL11.glEnd();
        }
    }

    private static void pair(Vector2d p, double x, double y) {
        GL11.glVertex2d(p.x + x, p.y + y);
        GL11.glVertex2d(p.x - x, p.y - y);
    }

    private void color(int rgb) {
        GL11.glColor4f((rgb >> 16) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, alpha);
    }

    private void dashed(Vector2d a, Vector2d b, int rgb) {
        double length = a.distance(b);
        if (length < 1) return;
        Vector2d step = new Vector2d(b).sub(a)
            .normalize();
        color(rgb);
        GL11.glLineWidth(2);
        GL11.glBegin(GL11.GL_LINES);
        for (int i = 0; i < length; i += 7) {
            GL11.glVertex2d(a.x + i * step.x, a.y + i * step.y);
            GL11.glVertex2d(a.x + (i + 4) * step.x, a.y + (i + 4) * step.y);
        }
        GL11.glEnd();
    }

    private void marker(Vector2d p, int r, int rgb) {
        color(rgb);
        GL11.glLineWidth(3);
        GL11.glBegin(GL11.GL_LINE_LOOP);
        GL11.glVertex2d(p.x, p.y - r);
        GL11.glVertex2d(p.x + r, p.y);
        GL11.glVertex2d(p.x, p.y + r);
        GL11.glVertex2d(p.x - r, p.y);
        GL11.glEnd();
    }
}
