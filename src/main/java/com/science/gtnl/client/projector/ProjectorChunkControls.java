package com.science.gtnl.client.projector;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.science.gtnl.client.projector.ProjectorClient.Aim;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.ChunkSnap;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorChunkControls {

    private static final int[] COLORS = { 0xE86464, 0x64C864, 0xE8C850 };
    private static final String[] AXES = { "X", "Y", "Z" };
    private static final int PLANE = -1, MISS = -2;
    private final double[] u = new double[3], v = new double[3], half = new double[3];
    private final double[] handleX = new double[3], handleY = new double[3];
    private double middleX, middleY, unit;
    private int width, height;
    private Drag drag;

    private record Drag(int axis, int x, int y, int[] position, int[] raw, int[] offsets, Aim aim, boolean ground) {}

    public void project(int width, int height, double unit, double yaw, double pitch, double cx, double cy, double cz,
        int[] box) {
        this.width = width;
        this.height = height;
        this.unit = unit;
        // Screen-space basis of the orthographic preview, with positive screen Y pointing down.
        u[0] = Math.sin(yaw);
        u[2] = -Math.cos(yaw);
        v[0] = Math.sin(pitch) * Math.cos(yaw);
        v[1] = -Math.cos(pitch);
        v[2] = Math.sin(pitch) * Math.sin(yaw);
        for (int i = 0; i < 3; i++) half[i] = (box[i + 3] + 1 - box[i]) * 0.5 * unit;
        double x = (box[0] + box[3] + 1) * 0.5 - cx;
        double y = (box[1] + box[4] + 1) * 0.5 - cy;
        double z = (box[2] + box[5] + 1) * 0.5 - cz;
        middleX = width * 0.5 + unit * (x * u[0] + z * u[2]);
        middleY = height * 0.5 + unit * (x * v[0] + y * v[1] + z * v[2]);
    }

    private double extent(double nx, double ny) {
        double distance = 0;
        for (int i = 0; i < 3; i++) distance += half[i] * Math.abs(nx * u[i] + ny * v[i]);
        return distance;
    }

    private int hit(double x, double y) {
        for (int i = 0; i < 3; i++) {
            if (Math.hypot(x - handleX[i], y - handleY[i]) <= 11) return i;
        }
        // The projected box is the intersection of the three strips parallel to its projected edges.
        for (int i = 0; i < 3; i++) {
            if (Math.abs((x - middleX) * v[i] - (y - middleY) * u[i]) > extent(v[i], -u[i])) return MISS;
        }
        return PLANE;
    }

    public void draw(int mouseX, int mouseY, int[] box, int[] sections, int color, boolean anchored) {
        if (!anchored) {
            for (int i = 0; i < 3; i++) drawHandle(i, mouseX, mouseY);
        }
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        drawSize(font, box, 1, "chunk_blocks", (int) middleY - 11, color);
        drawSize(font, sections, 16, "chunk_area", (int) middleY + 3, color);
    }

    private void drawHandle(int axis, int mouseX, int mouseY) {
        double dx = u[axis], dy = v[axis];
        if (axis != 1 && Math.abs(dx) < 0.22 && dy < 0) dx = axis == 0 ? 0.22 : -0.22;
        double length = Math.hypot(dx, dy);
        if (length < 0.1 && axis != 1) {
            handleX[axis] = handleY[axis] = Double.NaN;
            return;
        }
        dx /= length;
        dy /= length;
        double distance = Math.max(extent(dx, dy) + 17, Math.min(width, height) * 0.3);
        double x = Math.max(15, Math.min(width - 20, middleX + distance * dx));
        double y = Math.max(13, Math.min(height - 13, middleY + distance * dy));
        handleX[axis] = x;
        handleY[axis] = y;
        boolean active = drag != null ? drag.axis == axis : Math.hypot(mouseX - x, mouseY - y) <= 11;
        GL11.glPushMatrix();
        GL11.glTranslated(Math.round(x) - 3, Math.round(y), 0);
        GL11.glRotated(Math.toDegrees(Math.atan2(dx, -dy)), 0, 0, 1);
        AE2Draw.drawTintedIcon(AE2Icon.ARROW_UP, -8, -8, active ? 0xFFFFFF : COLORS[axis]);
        GL11.glPopMatrix();
        AE2Draw.text(AXES[axis], (int) x + 5, (int) y - 4, 0xFF000000 | COLORS[axis], false);
    }

    private void drawSize(FontRenderer font, int[] box, int unit, String key, int y, int color) {
        String label = " " + StatCollector.translateToLocal(ProjectorGui.LANG + key);
        String separator = " × ";
        int gap = font.getStringWidth(separator);
        String x = Integer.toString((box[3] - box[0] + 1) / unit);
        String z = Integer.toString((box[5] - box[2] + 1) / unit);
        String h = unit == 1 ? Integer.toString(box[4] - box[1] + 1) : "";
        int size = font.getStringWidth(x) + gap + font.getStringWidth(z) + font.getStringWidth(label);
        if (!h.isEmpty()) size += gap + font.getStringWidth(h);
        int left = (int) Math.round(middleX - size * 0.5);
        if (left + size <= 2 || left >= width - 2 || y + font.FONT_HEIGHT <= 2 || y >= height - 2) return;
        left = Math.max(2, Math.min(left, width - size - 2));
        y = Math.max(2, Math.min(y, height - font.FONT_HEIGHT - 2));
        for (int i = 0; i < 3; i++) {
            if (i == 1 && h.isEmpty()) continue;
            String value = i == 0 ? x : i == 1 ? h : z;
            AE2Draw.text(value, left, y, 0xFF000000 | COLORS[i], false);
            left += font.getStringWidth(value);
            AE2Draw.text(i == 2 ? label : separator, left, y, color, false);
            left += gap;
        }
    }

    public void begin(int x, int y, int[] controller, int[] raw, int[] box, ProjectorPlan plan) {
        int axis = hit(x, y);
        if (axis == MISS || plan.state == ProjectorPlan.State.ANCHORED) return;
        if (GuiScreen.isShiftKeyDown()) axis = 1;
        int[] offsets = { plan.offsetX, plan.verticalOffset, plan.offsetZ };
        Aim aim = plan.isPlaced() ? null : ProjectorClient.aim(Minecraft.getMinecraft(), plan, box);
        drag = new Drag(axis, x, y, controller.clone(), raw.clone(), offsets, aim, plan.groundSnap);
    }

    public boolean moving() {
        return drag != null;
    }

    public void end() {
        drag = null;
    }

    public void move(int x, int y, int[] box, ProjectorPlan plan, int[] raw) {
        double dx = x - drag.x, dy = y - drag.y;
        int axis = drag.axis;
        if (axis == PLANE) {
            double det = u[0] * v[2] - u[2] * v[0];
            // At the horizon only the screen-horizontal component is recoverable.
            double depth = Math.abs(det) < 0.12 ? 0 : dy / det;
            moveAxis(0, dx * u[0] - depth * u[2], box, plan, raw);
            moveAxis(2, dx * u[2] + depth * u[0], box, plan, raw);
        } else {
            if (axis == 1) {
                moveAxis(1, -dy / Math.max(0.25, -v[1]), box, plan, raw);
                return;
            }
            double length = u[axis] * u[axis] + v[axis] * v[axis];
            moveAxis(axis, (dx * u[axis] + dy * v[axis]) / Math.max(0.04, length), box, plan, raw);
        }
    }

    private void moveAxis(int axis, double pixels, int[] box, ProjectorPlan plan, int[] raw) {
        int min = box[axis], max = box[axis + 3];
        ChunkSnap mode = plan.chunkSnap[axis];
        double blocks = pixels / unit;
        int shift = (int) Math.round(blocks);
        if ((mode == ChunkSnap.BOUNDARY_CENTER || mode == ChunkSnap.CHUNK_CENTER) && (max - min) % 2 == 0
            && (Math.abs(blocks) < 1.5 || Math.abs(pixels) <= 6)) {
            shift = Math.abs(pixels) < 2 ? 0 : (int) Math.signum(pixels);
        }
        int wanted = drag.position[axis] + shift;
        if (drag.aim == null) {
            raw[axis] = shift == 0 ? drag.raw[axis] : wanted;
            int value = shift == 0 ? drag.position[axis] : mode.align(wanted, min, max);
            switch (axis) {
                case 0 -> plan.x = value;
                case 1 -> plan.y = ProjectorPlan.clampY(value);
                case 2 -> plan.z = value;
            }
            return;
        }
        int origin = axis == 0 ? drag.aim.x() : axis == 1 ? drag.aim.y() : drag.aim.z();
        if (axis == 1) {
            plan.groundSnap = drag.ground && shift == 0;
            if (drag.aim.ground()) {
                // Leaving ground mode also changes the ray target to the adjacent block.
                int side = shift == 0 ? 0 : 1;
                origin += side * drag.aim.side().offsetY;
                plan.offsetX = clampOffset(drag.offsets[0] - side * drag.aim.side().offsetX);
                plan.offsetZ = clampOffset(drag.offsets[2] - side * drag.aim.side().offsetZ);
            }
        }
        int offset = shift == 0 ? drag.offsets[axis] : clampOffset(wanted - origin);
        switch (axis) {
            case 0 -> plan.offsetX = offset;
            case 1 -> plan.verticalOffset = offset;
            case 2 -> plan.offsetZ = offset;
        }
    }

    private static int clampOffset(int offset) {
        return MathHelper.clamp_int(offset, -ProjectorPlan.MAX_OFFSET, ProjectorPlan.MAX_OFFSET);
    }
}
