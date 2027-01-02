package com.science.gtnl.client.projector;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.Entity;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.client.fx.world.FxBlockMesh;
import com.gtnllib.client.fx.world.FxBlockMesh.Section;
import com.gtnllib.client.fx.world.FxCamera;
import com.gtnllib.client.fx.world.FxVoxelOutline;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.Display;
import com.science.gtnl.common.projector.ProjectorSite;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class ProjectorRenderer {

    private static final double STRIPE = 0.5, ARROW = 1.5, INSET = 0.02;
    private static final double SECTION_CENTER = 8, SECTION_RADIUS = 14;
    private static final int YELLOW = 0xFFD200, BLACK = 0x202020, RED = 0xE02020, GREEN = 0x30E040, CYAN = 0x40D8FF;
    private static final int MAX_WRONG_BOXES = 4096, MAX_FOCUS_BOXES = 4096, MAX_ERROR_BOXES = 1024,
        FOCUS_ALPHA_MIN = 110, FOCUS_ALPHA_RANGE = 145;
    private static final double PULSE_MILLIS = 160;
    private static final float GHOST_ALPHA = 0.45f, GHOST_OFFSET = 2f;
    private static final long COMPILE_NANOS = 4_000_000L;
    private static final List<FxBlockMesh> GHOSTS = new ArrayList<>();
    private static final List<CopyView> VIEWS = new ArrayList<>(), BLENDED = new ArrayList<>();
    private static final Comparator<CopyView> BACK_TO_FRONT = Comparator.comparingDouble(view -> -view.distance);
    private static int firstMesh;
    private static final FloatBuffer MATRIX = BufferUtils.createFloatBuffer(16);
    private static final int[] ERROR_CELL = new int[3], ERROR_OFFSET = new int[3];
    private static ProjectorStructure projected;
    private static ExtendedFacing orientation;
    private static int[] bounds = new int[6], rotation;
    private static double copyRadius;
    private static int mirrorAxis, outlineList, outlineAccent;
    private static Display outlineDisplay;
    private static boolean outlineController;
    private static int checkRevision = -1, wrongRevision = -1, wrongList, focusList;
    private static int[] focused;
    private static ProjectorSite focusedSite;

    private ProjectorRenderer() {}

    public static void release() {
        for (FxBlockMesh mesh : GHOSTS) mesh.release();
        GHOSTS.clear();
        VIEWS.clear();
        BLENDED.clear();
        firstMesh = 0;
        releaseOutline();
        if (wrongList != 0) GL11.glDeleteLists(wrongList, 1);
        if (focusList != 0) GL11.glDeleteLists(focusList, 1);
        wrongList = focusList = 0;
        checkRevision = wrongRevision = -1;
        focused = null;
        focusedSite = null;
        projected = null;
        orientation = null;
    }

    @SubscribeEvent
    public static void texturesReloaded(TextureStitchEvent.Post event) {
        if (event.map.getTextureType() != 0) return;
        release();
        ProjectorHud.resetFloating();
        ProjectorMesh.releaseAll();
    }

    @SubscribeEvent
    public static void render(RenderWorldLastEvent event) {
        ProjectorPlan plan = ProjectorClient.plan;
        if (!ProjectorClient.visible || plan == null || StructureAnimations.ownActive()) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.renderViewEntity;
        if (camera == null) return;
        if (ProjectorClient.followed && plan.state == ProjectorPlan.State.FOLLOW)
            ProjectorClient.followFrame(mc, event.partialTicks);
        double cameraX = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * event.partialTicks;
        double cameraY = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * event.partialTicks;
        double cameraZ = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * event.partialTicks;
        ProjectorStructure structure = ProjectorClient.structure;
        ProjectorCheck check = ProjectorClient.CHECK;
        int x = ProjectorClient.x, y = ProjectorClient.y, z = ProjectorClient.z;
        if (projected != structure || orientation != ProjectorClient.facing) {
            releaseOutline();
            projected = structure;
            orientation = ProjectorClient.facing;
            bounds = structure == null ? new int[6] : structure.worldBounds(orientation);
            if (structure != null) {
                rotation = ProjectorOrientation.matrix(structure.canonical, orientation);
                mirrorAxis = ProjectorMesh.separateMirror(structure, rotation);
                fillMatrix(MATRIX, rotation);
                double dx = bounds[3] - bounds[0], dy = bounds[4] - bounds[1], dz = bounds[5] - bounds[2];
                // Include the outer sections' centres and their entire culling spheres.
                copyRadius = Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.5 + 2 * SECTION_RADIUS;
            }
        }
        int[] offsets = ProjectorClient.offsets;
        boolean ghosts = structure != null && !structure.isEmpty() && plan.display != Display.BOX;
        // Capture before the translation below, or the camera seems to stand elsewhere and visible parts are culled.
        if (ghosts) FxCamera.capture();
        GL11.glPushMatrix();
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_POLYGON_BIT);
        try {
            GL11.glTranslated(x - cameraX, y - cameraY, z - cameraZ);
            if (ghosts)
                drawGhosts(structure, plan.display == Display.DIFFERENCE && ProjectorClient.placed, check, offsets);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            int accent = ProjectorClient.completeTicks > 0 ? GREEN
                : check.wrong > 0 || ProjectorClient.tooHigh || ProjectorClient.tooLow ? RED : YELLOW;
            boolean highlight = ClientConfig.projector.controllerHighlight;
            if (outlineList == 0 || outlineAccent != accent
                || outlineController != highlight
                || outlineDisplay != plan.display) compileOutline(accent, highlight, plan.display);
            GL11.glDepthMask(false);
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 0) GL11.glDisable(GL11.GL_DEPTH_TEST);
                else GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glLineWidth(pass == 0 ? 2f : 3f);
                for (int copy = 0; copy < offsets.length; copy += 3) {
                    GL11.glPushMatrix();
                    GL11.glTranslatef(offsets[copy], offsets[copy + 1], offsets[copy + 2]);
                    GL11.glCallList(outlineList + pass);
                    GL11.glPopMatrix();
                }
            }
            if (plan.display == Display.BOX) return;
            drawWrong(check);
            if (ProjectorClient.placed) drawFocus(check);
            if (structure != null) drawErrors(structure, orientation, offsets, -1, 0, 0);
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    // Callers must have translated to the controller and pushed the line, depth and enable state.
    public static void drawErrors(ProjectorStructure structure, ExtendedFacing facing, int[] offsets, int axis,
        int layerCoordinate, int first) {
        if (!ClientConfig.projector.errorOutlines || structure.errorPositions.length == 0) return;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glLineWidth(4f);
        GL11.glLineStipple(4, (short) 0xAAAA);
        GL11.glEnable(GL11.GL_LINE_STIPPLE);
        Tessellator lines = Tessellator.instance;
        lines.startDrawing(GL11.GL_LINES);
        lines.setColorRGBA_I(0xFF2424, 255);
        long[] errors = structure.errorPositions;
        int drawn = 0;
        for (int iError = 0; iError < errors.length && drawn < MAX_ERROR_BOXES; iError++) {
            int error = first + iError;
            if (error >= errors.length) error -= errors.length;
            ERROR_CELL[0] = ProjectorPlan.unpackA(errors[error]);
            ERROR_CELL[1] = ProjectorPlan.unpackB(errors[error]);
            ERROR_CELL[2] = ProjectorPlan.unpackC(errors[error]);
            facing.getWorldOffset(ERROR_CELL, ERROR_OFFSET);
            if (axis >= 0 && ERROR_OFFSET[axis] != layerCoordinate) continue;
            for (int i = 0; i < offsets.length && drawn < MAX_ERROR_BOXES; i += 3, drawn++) {
                int x = ERROR_OFFSET[0] + offsets[i], y = ERROR_OFFSET[1] + offsets[i + 1],
                    z = ERROR_OFFSET[2] + offsets[i + 2];
                FxVoxelOutline.box(lines, x - INSET, y - INSET, z - INSET, x + 1 + INSET, y + 1 + INSET, z + 1 + INSET);
            }
        }
        lines.draw();
        GL11.glDisable(GL11.GL_LINE_STIPPLE);
    }

    private static void releaseOutline() {
        if (outlineList != 0) GL11.glDeleteLists(outlineList, 2);
        outlineList = 0;
    }

    private static void compileOutline(int accent, boolean highlight, Display display) {
        outlineDisplay = display;
        if (outlineList == 0) outlineList = GL11.glGenLists(2);
        outlineAccent = accent;
        outlineController = highlight;
        for (int pass = 0; pass < 2; pass++) {
            int alpha = pass == 0 ? 90 : 255;
            GL11.glNewList(outlineList + pass, GL11.GL_COMPILE);
            try {
                Tessellator tessellator = Tessellator.instance;
                tessellator.startDrawing(GL11.GL_LINES);
                if (display != Display.BLOCKS) drawHazardBox(tessellator, bounds, accent, alpha);
                if (display != Display.BOX) {
                    tessellator.setColorRGBA_I(CYAN, alpha);
                    if (highlight) FxVoxelOutline.box(tessellator, 0.1, 0.1, 0.1, 0.9, 0.9, 0.9);
                    drawArrow(tessellator, orientation.getDirection());
                }
                tessellator.draw();
            } finally {
                GL11.glEndList();
            }
        }
    }

    private static void drawGhosts(ProjectorStructure structure, boolean difference, ProjectorCheck check,
        int[] offsets) {
        int copies = offsets.length / 3;
        while (VIEWS.size() < copies) VIEWS.add(new CopyView());
        while (VIEWS.size() > copies) VIEWS.remove(VIEWS.size() - 1);
        BLENDED.clear();
        boolean inRange = false;
        for (int copy = 0; copy < copies; copy++) {
            CopyView view = VIEWS.get(copy);
            view.prepare(offsets, copy * 3);
            inRange |= view.inRange;
        }
        if (!inRange) return;
        int meshes = difference ? copies : 1;
        if (GHOSTS.size() != meshes) checkRevision = -1;
        while (GHOSTS.size() < meshes) GHOSTS.add(new ProjectorMesh());
        while (GHOSTS.size() > meshes) GHOSTS.remove(GHOSTS.size() - 1)
            .release();
        FxBlockMesh whole = ProjectorMesh.of(structure, mirrorAxis);
        for (FxBlockMesh mesh : GHOSTS) {
            if (mesh.slice(whole)) checkRevision = -1;
        }
        if (whole.view.cells == null) return;
        boolean current = check.structure == structure && check.copies() == copies;
        if (!difference || !current) {
            for (FxBlockMesh mesh : GHOSTS) mesh.show(null);
            checkRevision = -1;
        } else if (check.projectionRevision() != checkRevision) {
            for (int copy = 0; copy < meshes; copy++) {
                if (check.maskChanged(copy, checkRevision)) GHOSTS.get(copy)
                    .hide(check.excludedFromProjection(copy));
            }
            checkRevision = check.projectionRevision();
        }
        long deadline = System.nanoTime() + COMPILE_NANOS;
        firstMesh = (firstMesh + 1) % meshes;
        for (int n = 0; n < meshes; n++) {
            int i = (firstMesh + n) % meshes;
            if (difference && !VIEWS.get(i).inRange) continue;
            Predicate<Section> ready = difference || copies == 1 ? VIEWS.get(i) : ProjectorRenderer::inAnyView;
            GHOSTS.get(i)
                .compile(Math.max(0, deadline - System.nanoTime()), ready);
        }
        // Depth and colour must use the exact same sections. Test visibility once for all passes.
        boolean drawable = false;
        for (int copy = 0; copy < copies; copy++) {
            CopyView view = VIEWS.get(copy);
            if (!view.inRange) continue;
            if (GHOSTS.get(difference ? copy : 0)
                .collectVisible(view.visible, view)) BLENDED.add(view);
            drawable |= !view.visible.isEmpty();
        }
        if (!drawable) return;
        boolean translucent = !BLENDED.isEmpty();
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(TextureMap.locationBlocksTexture);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        if (translucent) GL11.glAlphaFunc(GL11.GL_GEQUAL, 1f);
        else GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glFrontFace(GL11.GL_CCW);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(GHOST_OFFSET, GHOST_OFFSET);
        GL11.glColorMask(false, false, false, false);
        GL11.glDepthMask(true);
        drawCopies(structure, difference, offsets, false);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL14.glBlendColor(1f, 1f, 1f, GHOST_ALPHA);
        GL11.glBlendFunc(GL11.GL_CONSTANT_ALPHA, GL11.GL_ONE_MINUS_CONSTANT_ALPHA);
        drawCopies(structure, difference, offsets, false);
        if (translucent) {
            GL11.glAlphaFunc(GL11.GL_LESS, 1f);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (BLENDED.size() > 1) BLENDED.sort(BACK_TO_FRONT);
            drawCopies(structure, difference, offsets, true);
        }
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
        GL11.glDepthMask(true);
        GL11.glFrontFace(GL11.GL_CCW);
        GL11.glPolygonOffset(0, 0);
        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
    }

    private static void drawCopies(ProjectorStructure structure, boolean difference, int[] offsets, boolean alpha) {
        Predicate<Section> include = alpha ? Section::hasTranslucentBlocks : section -> true;
        List<CopyView> views = alpha ? BLENDED : VIEWS;
        for (int i = 0; i < views.size(); i++) {
            CopyView view = views.get(i);
            int copy = view.copy;
            List<Section> visible = view.visible;
            if (visible.isEmpty()) continue;
            int offset = copy * 3;
            GL11.glPushMatrix();
            GL11.glTranslated(offsets[offset] + 0.5, offsets[offset + 1] + 0.5, offsets[offset + 2] + 0.5);
            GL11.glMultMatrix(MATRIX);
            GL11.glTranslatef(-structure.originX - 0.5f, -structure.originY - 0.5f, -structure.originZ - 0.5f);
            GHOSTS.get(difference ? copy : 0)
                .draw(visible, include, alpha);
            GL11.glPopMatrix();
        }
    }

    private static boolean inAnyView(Section section) {
        for (int i = 0; i < VIEWS.size(); i++) if (VIEWS.get(i)
            .test(section)) return true;
        return false;
    }

    private static class CopyView implements Predicate<Section> {

        private final List<Section> visible = new ArrayList<>();
        private double baseX, baseY, baseZ, reachSquared, distance;
        private boolean inRange;
        private int copy;
        private Entity camera;

        private void prepare(int[] offsets, int offset) {
            baseX = ProjectorClient.x + offsets[offset] + 0.5;
            baseY = ProjectorClient.y + offsets[offset + 1] + 0.5;
            baseZ = ProjectorClient.z + offsets[offset + 2] + 0.5;
            Minecraft mc = Minecraft.getMinecraft();
            camera = mc.renderViewEntity;
            copy = offset / 3;
            double x = baseX + (bounds[0] + bounds[3]) * 0.5, y = baseY + (bounds[1] + bounds[4]) * 0.5,
                z = baseZ + (bounds[2] + bounds[5]) * 0.5;
            distance = camera.getDistanceSq(x, y, z);
            double reach = mc.gameSettings.renderDistanceChunks * 16;
            reachSquared = (reach + SECTION_RADIUS) * (reach + SECTION_RADIUS);
            inRange = distance <= (reach + copyRadius) * (reach + copyRadius) && FxCamera.inView(x, y, z, copyRadius);
            if (!inRange) visible.clear();
        }

        @Override
        public boolean test(Section section) {
            if (!inRange) return false;
            int[] m = rotation;
            double sx = section.x + SECTION_CENTER - projected.originX - 0.5,
                sy = section.y + SECTION_CENTER - projected.originY - 0.5,
                sz = section.z + SECTION_CENTER - projected.originZ - 0.5;
            double wx = baseX + m[0] * sx + m[3] * sy + m[6] * sz, wy = baseY + m[1] * sx + m[4] * sy + m[7] * sz,
                wz = baseZ + m[2] * sx + m[5] * sy + m[8] * sz;
            if (camera.getDistanceSq(wx, wy, wz) > reachSquared) return false;
            return FxCamera.inView(wx, wy, wz, SECTION_RADIUS);
        }
    }

    public static void fillMatrix(FloatBuffer buffer, int[] rotation) {
        buffer.clear();
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) buffer.put(rotation[column * 3 + row]);
            buffer.put(0f);
        }
        buffer.put(0f)
            .put(0f)
            .put(0f)
            .put(1f);
        buffer.flip();
    }

    public static void drawHazardBox(Tessellator tessellator, int[] bounds, int accent, int alpha) {
        double minX = bounds[0] - INSET, minY = bounds[1] - INSET, minZ = bounds[2] - INSET;
        double maxX = bounds[3] + 1 + INSET, maxY = bounds[4] + 1 + INSET, maxZ = bounds[5] + 1 + INSET;
        for (int corner = 0; corner < 4; corner++) {
            double x = (corner & 1) == 0 ? minX : maxX;
            double y = (corner & 2) == 0 ? minY : maxY;
            double z = (corner & 1) == 0 ? minZ : maxZ;
            stripe(tessellator, minX, y, z, maxX, y, z, accent, alpha);
            stripe(tessellator, x, y, minZ, x, y, maxZ, accent, alpha);
            z = (corner & 2) == 0 ? minZ : maxZ;
            stripe(tessellator, x, minY, z, x, maxY, z, accent, alpha);
        }
    }

    private static void stripe(Tessellator tessellator, double x1, double y1, double z1, double x2, double y2,
        double z2, int accent, int alpha) {
        double length = Math.abs(x2 - x1) + Math.abs(y2 - y1) + Math.abs(z2 - z1);
        int segments = Math.max(1, (int) Math.ceil(length / STRIPE));
        for (int i = 0; i < segments; i++) {
            double from = (double) i / segments, to = (double) (i + 1) / segments;
            tessellator.setColorRGBA_I((i & 1) == 0 ? accent : BLACK, alpha);
            tessellator.addVertex(x1 + (x2 - x1) * from, y1 + (y2 - y1) * from, z1 + (z2 - z1) * from);
            tessellator.addVertex(x1 + (x2 - x1) * to, y1 + (y2 - y1) * to, z1 + (z2 - z1) * to);
        }
    }

    private static void drawArrow(Tessellator tessellator, ForgeDirection front) {
        double startX = 0.5 + front.offsetX * 0.5, startY = 0.5 + front.offsetY * 0.5,
            startZ = 0.5 + front.offsetZ * 0.5;
        double tipX = startX + front.offsetX * ARROW, tipY = startY + front.offsetY * ARROW,
            tipZ = startZ + front.offsetZ * ARROW;
        tessellator.addVertex(startX, startY, startZ);
        tessellator.addVertex(tipX, tipY, tipZ);
        ForgeDirection side = front.offsetY == 0 ? ForgeDirection.UP : ForgeDirection.EAST;
        for (int sign = -1; sign <= 1; sign += 2) {
            tessellator.addVertex(tipX, tipY, tipZ);
            tessellator.addVertex(
                tipX - front.offsetX * 0.4 + side.offsetX * 0.3 * sign,
                tipY - front.offsetY * 0.4 + side.offsetY * 0.3 * sign,
                tipZ - front.offsetZ * 0.4 + side.offsetZ * 0.3 * sign);
        }
    }

    private static void drawWrong(ProjectorCheck check) {
        if (!check.isActive() || check.wrong == 0) return;
        if (wrongList == 0) wrongList = GL11.glGenLists(1);
        if (check.wrongRevision != wrongRevision) {
            wrongRevision = check.wrongRevision;
            LongOpenHashSet cells = new LongOpenHashSet(Math.min(check.wrong, MAX_WRONG_BOXES));
            for (int cell = check.nextWrongCell(0); cell >= 0
                && cells.size() < MAX_WRONG_BOXES; cell = check.nextWrongCell(cell + 1)) {
                cells.add(
                    FxVoxelOutline.pack(
                        check.site.x(cell) - check.originX,
                        check.site.y(cell) - check.originY,
                        check.site.z(cell) - check.originZ));
            }
            float[] lines = FxVoxelOutline.mergedLines(cells);
            GL11.glNewList(wrongList, GL11.GL_COMPILE);
            try {
                FxVoxelOutline.draw(Tessellator.instance, lines, RED, 220);
            } finally {
                GL11.glEndList();
            }
        }
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glLineWidth(2f);
        GL11.glCallList(wrongList);
    }

    private static void drawFocus(ProjectorCheck check) {
        int[] cells = ProjectorClient.focus;
        if (cells.length == 0 || !check.isActive()) return;
        if (focusList == 0) focusList = GL11.glGenLists(1);
        if (focused != cells || focusedSite != check.site) {
            focused = cells;
            focusedSite = check.site;
            compileFocus(check, cells);
        }
        double pulse = (Math.sin(Minecraft.getSystemTime() / PULSE_MILLIS) + 1) / 2;
        int color = ProjectorClient.focusColor;
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glLineWidth(3f);
        GL11.glColor4f(
            (color >> 16 & 255) / 255f,
            (color >> 8 & 255) / 255f,
            (color & 255) / 255f,
            (float) (FOCUS_ALPHA_MIN + FOCUS_ALPHA_RANGE * pulse) / 255f);
        GL11.glCallList(focusList);
    }

    private static void compileFocus(ProjectorCheck check, int[] cells) {
        Tessellator tessellator = Tessellator.instance;
        GL11.glNewList(focusList, GL11.GL_COMPILE);
        try {
            tessellator.startDrawing(GL11.GL_LINES);
            int drawn = 0;
            for (int first = 0; first < check.site.total() && drawn < MAX_FOCUS_BOXES; first += check.site.perCopy) {
                for (int i = 0; i < cells.length && drawn < MAX_FOCUS_BOXES; i++) {
                    int cell = first + cells[i];
                    if (cells[i] >= check.site.perCopy || cell >= check.site.total()) continue;
                    drawn++;
                    double minX = check.site.x(cell) - check.originX - INSET,
                        minY = check.site.y(cell) - check.originY - INSET,
                        minZ = check.site.z(cell) - check.originZ - INSET;
                    FxVoxelOutline.box(
                        tessellator,
                        minX,
                        minY,
                        minZ,
                        minX + 1 + 2 * INSET,
                        minY + 1 + 2 * INSET,
                        minZ + 1 + 2 * INSET);
                }
            }
            tessellator.draw();
        } finally {
            GL11.glEndList();
        }
    }
}
