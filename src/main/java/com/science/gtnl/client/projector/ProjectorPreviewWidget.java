package com.science.gtnl.client.projector;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.util.glu.GLU;

import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.client.fx.world.FxBlockMesh;
import com.gtnllib.client.fx.world.FxVoxelOutline;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.widget.IconButton;
import com.science.gtnl.client.projector.ProjectorClient.Placement;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.ChunkSnap;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ClientConfig.Projector.LayerStart;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

@SideOnly(Side.CLIENT)
public class ProjectorPreviewWidget extends Widget<ProjectorPreviewWidget> implements Interactable {

    public static final int ALL_LAYERS = Integer.MIN_VALUE;
    private static final int[] SINGLE_COPY = new int[3];
    private static final float ISOMETRIC_PITCH = 30f, MIN_ZOOM = 1f, MAX_ZOOM = 2000f, ZOOM_STEP = 1.12f,
        FRAME_PADDING = 23f, EYE_MARGIN = 16f;
    private static final int LEFT = 1, RIGHT = 2, MIDDLE = 4;
    private static final long COMPILE_NANOS = 6_000_000L;
    private static final int BACKGROUND = 0xFF101016, DRAG_THRESHOLD = 5, PLAIN_TEXT = 0xFFFFFFFF;
    private static final int STRUCTURE_COLOR = 0x7BDBFF, CHUNK_COLOR = 0x9CBED4;
    private static final int DIMENSION_ALPHA = 200, X_COLOR = 0xE86464, Y_COLOR = 0x64C864, Z_COLOR = 0xE8C850;
    private static final double DIMENSION_GAP = 6, DIMENSION_OVERSHOOT = 3, DIMENSION_LABEL_GAP = 12;
    private static final int SELECTED = 0xFFD040, HOVERED = 0xFFFFFF, OVERRIDDEN = 0xFFB54A, FOCUSED = 0xFF60E0;

    private final Supplier<ProjectorStructure> source;
    private final FxBlockMesh mesh = new ProjectorMesh();
    private final FloatBuffer modelview = BufferUtils.createFloatBuffer(16),
        projection = BufferUtils.createFloatBuffer(16), point = BufferUtils.createFloatBuffer(3),
        labelView = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private ProjectorStructure structure;
    private IntSupplier selection = () -> -1, focusKind = () -> -1;
    // Match BlockRenderer's dot order, with brighter dark shades for the preview background.
    private static final int[] HINT_COLORS = { 0xFF5050, 0x48F878, 0x518CFF, 0xFFF350, 0xFF55FF, 0x42F5FF, 0xFFA02F,
        0xB078FA, 0x19AD55, 0xC54454, 0x5558E8, 0x15B5B5 };
    private final OutlineList slots = new OutlineList(), focus = new OutlineList();
    private int focusedKind = -1;
    private IntConsumer onSelect = cell -> {};
    private BooleanSupplier showOutlines = () -> false;
    private ProjectorPlan plan = new ProjectorPlan();
    private ProjectorPlan.Settings markedSettings;
    private boolean markersShown, markersMerged;
    private Supplier<ExtendedFacing> facingSource = () -> null;
    private final FloatBuffer orientation = BufferUtils.createFloatBuffer(16);
    private ExtendedFacing facing, storedFacing, followedFacing;
    private int followedMachine, followedQuadrant;
    private int[] rotation = { 1, 0, 0, 0, 1, 0, 0, 0, 1 };
    private Supplier<String> hoverText = () -> "";
    private float yaw, pitch, targetYaw, targetPitch, zoom = 10f, centerX, centerY, centerZ;
    private long lastFrame;
    private int[] bounds, canonicalBounds;
    private Guides guides = Guides.SIZE;
    private boolean chunks;
    private ProjectorHistory history;
    private final ProjectorChunkControls controls = new ProjectorChunkControls();
    private final int[] chunkBounds = new int[6];
    private int[] frame, volume;
    private final int[] controller = new int[3], unsnapped = new int[3];
    private ChunkTarget target;

    private boolean[] layerMask;

    private record ChunkTarget(int[] bounds, int x, int y, int z, boolean placed, boolean ground, boolean pivot,
        int offsetX, int offsetY, int offsetZ, int reach, int playerX, int playerY, int playerZ, ChunkSnap snapX,
        ChunkSnap snapY, ChunkSnap snapZ) {}

    private enum Guides {

        SIZE(AE2Icon.DIMENSIONS),
        GRID(AE2Icon.GRID),
        OFF(AE2Icon.GUIDES_OFF);

        private final AE2Icon icon;

        Guides(AE2Icon icon) {
            this.icon = icon;
        }
    }

    private int layer = ALL_LAYERS, restoredLayer = ALL_LAYERS, hovered = -1, edge;
    private int heldButtons, lastX, lastY, pressedCell = -1;
    private boolean dragging;
    private final float[] dimensionX = new float[3], dimensionY = new float[3];
    private final String[] dimensionText = new String[3];
    private final int[] dimensionColors = new int[3];
    private int dimensions;

    public ProjectorPreviewWidget(Supplier<ProjectorStructure> source) {
        this.source = source;
    }

    public ProjectorPreviewWidget hoverText(Supplier<String> hoverText) {
        this.hoverText = hoverText;
        return this;
    }

    public ProjectorPreviewWidget focusKind(IntSupplier focusKind) {
        this.focusKind = focusKind;
        return this;
    }

    public ProjectorPreviewWidget selection(IntSupplier selection, IntConsumer onSelect) {
        this.selection = selection;
        this.onSelect = onSelect;
        return this;
    }

    public ProjectorPreviewWidget markers(BooleanSupplier showOutlines, ProjectorPlan plan) {
        this.showOutlines = showOutlines;
        this.plan = plan;
        return this;
    }

    public ProjectorPreviewWidget facing(Supplier<ExtendedFacing> facingSource) {
        this.facingSource = facingSource;
        return this;
    }

    public int hovered() {
        return hovered;
    }

    public int layer() {
        return layer;
    }

    public ProjectorPreviewWidget restoreLayer(int wanted) {
        restoredLayer = wanted;
        return this;
    }

    public void release() {
        heldButtons = 0;
        mesh.release();
        slots.release();
        focus.release();
        markedSettings = null;
        structure = null;
    }

    public void stepLayer(int step) {
        if (structure == null || structure.isEmpty()) return;
        int count = layerCount();
        if (layer == ALL_LAYERS) layer = step > 0 ? 1 : count;
        else layer += step;
        if (layer < 1 || layer > count) layer = ALL_LAYERS;
        applyLayer();
    }

    private int layerCount() {
        int axis = ClientConfig.projector.layerStart.axis;
        return bounds[axis + 3] - bounds[axis] + 1;
    }

    public void showAllLayers() {
        restoredLayer = ALL_LAYERS;
        if (layer == ALL_LAYERS) return;
        layer = ALL_LAYERS;
        applyLayer();
    }

    public void ensureCellVisible(int cell) {
        if (layer == ALL_LAYERS || structure == null || cell < 0 || cell >= structure.size || visible(cell)) return;
        LayerStart start = ClientConfig.projector.layerStart;
        int axis = start.axis;
        int coord = rotation[axis] * relativeX(cell) + rotation[axis + 3] * relativeY(cell)
            + rotation[axis + 6] * relativeZ(cell);
        int target = start.fromMax ? bounds[axis + 3] - coord + 1 : coord - bounds[axis] + 1;
        if (target >= 1 && target <= layerCount()) {
            layer = target;
            applyLayer();
        }
    }

    public boolean showsChunks() {
        return chunks;
    }

    public ProjectorPreviewWidget history(ProjectorHistory history) {
        this.history = history;
        return this;
    }

    private void finishMove() {
        if (!controls.moving()) return;
        controls.end();
        history.recordSnap(plan, unsnapped);
    }

    public void finishDrag() {
        finishMove();
        heldButtons = 0;
    }

    public void restorePlacement() {
        target = null;
        onUpdateFrame();
    }

    public void toggleChunks() {
        finishDrag();
        chunks = !chunks;
        target = null;
        if (structure == null || structure.isEmpty()) return;
        ExtendedFacing wanted = previewFacing();
        if (wanted != facing) {
            orient(wanted);
            showAllLayers();
        }
        updateFrame();
        recenter();
        zoom = fittedZoom();
    }

    public IconButton guidesButton() {
        return ProjectorWidgets.mode(
            () -> guides.icon,
            () -> StatCollector.translateToLocal(ProjectorGui.LANG + "guides." + guides.name()),
            step -> guides = ProjectorPlan.cycle(guides, step));
    }

    public void clearViewState() {
        guides = Guides.SIZE;
        finishMove();
        chunks = false;
        showAllLayers();
    }

    public void resetCamera() {
        if (structure == null) return;
        ExtendedFacing wanted = previewFacing();
        if (wanted != facing) {
            orient(wanted);
            showAllLayers();
        }
        updateFrame();
        recenter();
        yaw = targetYaw = frontYaw();
        pitch = targetPitch = ISOMETRIC_PITCH;
        lastFrame = System.nanoTime();
        zoom = fittedZoom();
    }

    private float frontYaw() {
        ForgeDirection front = facing.getDirection();
        return front.offsetY != 0 ? 45f
            : (float) Math.toDegrees(Math.atan2(front.offsetZ - front.offsetX, front.offsetX + front.offsetZ));
    }

    private float fittedZoom() {
        double yawRadians = Math.toRadians(yaw), pitchRadians = Math.toRadians(pitch);
        double sinYaw = Math.sin(yawRadians), cosYaw = Math.cos(yawRadians), sinPitch = Math.sin(pitchRadians),
            cosPitch = Math.cos(pitchRadians);
        double across = 0, up = 0;
        for (int corner = 0; corner < 8; corner++) {
            double x = ((corner & 1) == 0 ? frame[0] : frame[3] + 1) - centerX;
            double y = ((corner & 2) == 0 ? frame[1] : frame[4] + 1) - centerY;
            double z = ((corner & 4) == 0 ? frame[2] : frame[5] + 1) - centerZ;
            across = Math.max(across, Math.abs(x * sinYaw - z * cosYaw));
            up = Math.max(up, Math.abs(-x * sinPitch * cosYaw + y * cosPitch - z * sinPitch * sinYaw));
        }
        float width = getArea().width - 2 * edge, height = getArea().height - 2 * edge;
        // Reserve space for the rulers and their labels even on long, narrow structures.
        double horizontal = across / Math.max(1, width - 2 * FRAME_PADDING);
        double vertical = up / Math.max(1, height - 2 * FRAME_PADDING);
        return Math.max(MIN_ZOOM, (float) (Math.max(horizontal, vertical) * height));
    }

    private float eyeDistance() {
        return frame[3] - frame[0] + frame[4] - frame[1] + frame[5] - frame[2] + EYE_MARGIN;
    }

    private void recenter() {
        centerX = (frame[0] + frame[3] + 1) / 2f;
        centerY = (frame[1] + frame[4] + 1) / 2f;
        centerZ = (frame[2] + frame[5] + 1) / 2f;
    }

    private int relativeX(int cell) {
        return mesh.x(cell) - structure.originX;
    }

    private int relativeY(int cell) {
        return mesh.y(cell) - structure.originY;
    }

    private int relativeZ(int cell) {
        return mesh.z(cell) - structure.originZ;
    }

    private void orient(ExtendedFacing next) {
        facing = next;
        bounds = structure.worldBounds(next);
        volume = bounds;
        if (plan.isStacked()) {
            int[] offsets = plan.stackOffsets(bounds);
            if (ProjectorBuilder.fits(structure, bounds, offsets))
                volume = ProjectorPlan.stackedBounds(bounds, offsets);
        }
        rotation = ProjectorOrientation.matrix(structure.canonical, next);
        ProjectorRenderer.fillMatrix(orientation, rotation);
    }

    private void applyLayer() {
        markedSettings = null;
        focusedKind = Integer.MIN_VALUE;
        pressedCell = hovered = -1;
        if (structure.size > FxBlockMesh.MAX_BLOCKS) return;
        if (layer == ALL_LAYERS) {
            mesh.show(null);
            return;
        }
        LayerStart start = ClientConfig.projector.layerStart;
        int axis = start.axis;
        int coordinate = layerCoordinate(start);
        if (layerMask == null || layerMask.length != structure.size) layerMask = new boolean[structure.size];
        for (int cell = 0; cell < structure.size; cell++) {
            layerMask[cell] = rotation[axis] * relativeX(cell) + rotation[axis + 3] * relativeY(cell)
                + rotation[axis + 6] * relativeZ(cell) == coordinate;
        }
        mesh.show(layerMask);
    }

    private int layerCoordinate(LayerStart start) {
        return start.fromMax ? bounds[start.axis + 3] - layer + 1 : bounds[start.axis] + layer - 1;
    }

    @Override
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
        AE2Variant variant = AE2Theme.active(context);
        edge = variant == null ? 0 : AE2Theme.INSET_EDGE;
        dimensions = 0;
        if (variant == null) GuiDraw.drawRect(0, 0, getArea().width, getArea().height, BACKGROUND);
        else variant.inset.draw(0, 0, getArea().width, getArea().height);
        if (heldButtons != 0) pollDrag();
        drawStructure(context);
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        for (int i = 0; i < dimensions; i++) {
            int textWidth = font.getStringWidth(dimensionText[i]);
            int x = Math.round(dimensionX[i] - textWidth * 0.5f);
            int y = Math.round(dimensionY[i] - font.FONT_HEIGHT * 0.5f);
            x = Math.max(edge, Math.min(x, getArea().width - edge - textWidth));
            y = Math.max(edge, Math.min(y, getArea().height - edge - font.FONT_HEIGHT));
            AE2Draw.text(dimensionText[i], x, y, 0xFF000000 | dimensionColors[i], false);
        }
        int textColor = variant == null ? PLAIN_TEXT : variant.colors.text();
        if (chunks && structure != null && !structure.isEmpty() && structure.size <= FxBlockMesh.MAX_BLOCKS) {
            controls.draw(
                context.getMouseX(),
                context.getMouseY(),
                volume,
                chunkBounds,
                textColor,
                plan.state == ProjectorPlan.State.ANCHORED);
        }
        if (structure != null && structure.size > FxBlockMesh.MAX_BLOCKS) {
            String tooBig = font.trimStringToWidth(
                StatCollector.translateToLocalFormatted(ProjectorGui.LANG + "preview_too_big", structure.size),
                getArea().width - 8);
            AE2Draw.text(
                tooBig,
                (getArea().width - font.getStringWidth(tooBig)) / 2,
                (getArea().height - font.FONT_HEIGHT) / 2,
                textColor,
                variant == null);
        }
        String text = hoverText.get();
        if (!text.isEmpty()) {
            int maxWidth = Math.max(0, getArea().width - 28);
            String shown = font.trimStringToWidth(text, maxWidth);
            int labelWidth = font.getStringWidth(shown);
            int y = AE2Theme.INSET_TOP + 2;
            GuiDraw.drawRect(3, y - 1, labelWidth + 4, font.FONT_HEIGHT + 2, variant == null ? 0x99000000 : 0x77000000);
            AE2Draw.text(shown, 5, y, variant == null ? PLAIN_TEXT : 0xFFF0F4FA, false);
        }
    }

    private void drawStructure(ModularGuiContext context) {
        ProjectorStructure next = source.get();
        if (next != structure) {
            finishMove();
            boolean sameMachine = structure != null && next != null
                && structure.settings.machine() == next.settings.machine();
            structure = next;
            hovered = -1;
            if (!sameMachine) layer = ALL_LAYERS;
            if (next == null) {
                mesh.release();
            } else {
                canonicalBounds = next.worldBounds(next.canonical);
                int[][] positions = next.simulationPositions();
                mesh.prepare(next, next.world, positions[0], positions[1], positions[2]);
                orient(previewFacing());
                if (sameMachine) {
                    updateFrame();
                    recenter();
                    if (chunks) zoom = fittedZoom();
                } else {
                    resetCamera();
                    layer = restoredLayer;
                    restoredLayer = ALL_LAYERS;
                }
                if (layer < 1 || layer > layerCount()) layer = ALL_LAYERS;
                applyLayer();
            }
        }
        if (structure == null || structure.isEmpty() || structure.size > FxBlockMesh.MAX_BLOCKS) return;
        ExtendedFacing wanted = previewFacing();
        if (wanted != facing) {
            orient(wanted);
            updateFrame();
            recenter();
            if (chunks) zoom = fittedZoom();
            showAllLayers();
        }
        mesh.compile(COMPILE_NANOS);
        render(context);
    }

    private void render(ModularGuiContext context) {
        Minecraft mc = Minecraft.getMinecraft();
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastFrame) * 1e-9);
        lastFrame = now;
        float blend = (float) -Math.expm1(-22 * dt);
        yaw = approach(yaw, targetYaw, blend);
        pitch = approach(pitch, targetPitch, blend);

        // Project both widget corners through the active GUI transform, including panel animation and UI scaling.
        viewport.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        captureCamera();
        GLU.gluProject(edge, edge, 0, modelview, projection, viewport, point);
        int windowX = Math.round(point.get(0)), top = Math.round(point.get(1));
        GLU.gluProject(getArea().width - edge, getArea().height - edge, 0, modelview, projection, viewport, point);
        int windowY = Math.round(point.get(1)), windowWidth = Math.round(point.get(0)) - windowX,
            windowHeight = top - windowY;
        if (windowWidth < 1 || windowHeight < 1) return;
        float aspect = windowWidth / (float) windowHeight, depth = eyeDistance();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(-zoom * aspect, zoom * aspect, -zoom, zoom, 0.05, depth * 2);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        try {
            GL11.glViewport(windowX, windowY, windowWidth, windowHeight);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(windowX, windowY, windowWidth, windowHeight);
            GL11.glDepthMask(true);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            double yawRadians = Math.toRadians(yaw), pitchRadians = Math.toRadians(pitch);
            float eyeX = centerX + (float) (depth * Math.cos(pitchRadians) * Math.cos(yawRadians));
            float eyeY = centerY + (float) (depth * Math.sin(pitchRadians));
            float eyeZ = centerZ + (float) (depth * Math.cos(pitchRadians) * Math.sin(yawRadians));
            GLU.gluLookAt(eyeX, eyeY, eyeZ, centerX, centerY, centerZ, 0f, 1f, 0f);
            GL11.glPushMatrix();
            GL11.glTranslatef(0.5f, 0.5f, 0.5f);
            GL11.glMultMatrix(orientation);
            GL11.glTranslatef(-0.5f, -0.5f, -0.5f);
            viewport.put(0, windowX)
                .put(1, windowY)
                .put(2, windowWidth)
                .put(3, windowHeight);
            captureCamera();
            mc.entityRenderer.disableLightmap(0);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_CULL_FACE);
            // A mirrored orientation reverses the winding of every face.
            GL11.glFrontFace(ProjectorOrientation.mirrors(rotation) ? GL11.GL_CW : GL11.GL_CCW);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            mc.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            GL11.glPushMatrix();
            GL11.glTranslatef(-structure.originX, -structure.originY, -structure.originZ);
            if (!controls.moving()) mesh.draw();
            GL11.glPopMatrix();
            hovered = !chunks && isHovering() ? pick(context) : -1;
            if (!chunks) drawMarkers();
            if (!controls.moving() && ClientConfig.projector.controllerHighlight) drawController();
            GL11.glPopMatrix();
            if (chunks) {
                controls.project(
                    getArea().width,
                    getArea().height,
                    (getArea().height - 2 * edge) / (2.0 * zoom),
                    yawRadians,
                    pitchRadians,
                    centerX,
                    centerY,
                    centerZ,
                    volume);
                drawChunks();
            } else {
                if (guides == Guides.GRID) drawGrid();
                if (guides != Guides.OFF) drawDimensions();
            }
            LayerStart start = ClientConfig.projector.layerStart;
            boolean sliced = layer != ALL_LAYERS;
            ProjectorRenderer.drawErrors(
                structure,
                facing,
                SINGLE_COPY,
                sliced ? start.axis : -1,
                sliced ? layerCoordinate(start) : 0);
            GL11.glDepthMask(true);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        } finally {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopAttrib();
        }
    }

    private static float approach(float current, float target, float blend) {
        return Math.abs(target - current) < 0.01f ? target : current + (target - current) * blend;
    }

    private void captureCamera() {
        modelview.clear();
        projection.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelview);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        onUpdateFrame();
    }

    private void onUpdateFrame() {
        if (chunks && !controls.moving() && structure != null && !structure.isEmpty() && updateFrame()) {
            recenter();
            zoom = fittedZoom();
        }
    }

    private boolean updateFrame() {
        frame = chunks ? chunkBounds : bounds;
        if (!chunks || structure.isEmpty()) return false;
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        ChunkTarget next = new ChunkTarget(
            bounds,
            plan.x,
            plan.y,
            plan.z,
            plan.isPlaced(),
            plan.groundSnap,
            plan.centerPivot,
            plan.offsetX,
            plan.verticalOffset,
            plan.offsetZ,
            ClientConfig.projector.reach,
            plan.isPlaced() ? 0 : (int) Math.floor(player.posX),
            plan.isPlaced() ? 0 : (int) Math.floor(player.posY),
            plan.isPlaced() ? 0 : (int) Math.floor(player.posZ),
            plan.chunkSnap[0],
            plan.chunkSnap[1],
            plan.chunkSnap[2]);
        if (next.equals(target)) return false;
        target = next;
        if (plan.isPlaced()) {
            alignChunks(plan.x, plan.y, plan.z);
        } else {
            Placement position = ProjectorClient.followTarget(Minecraft.getMinecraft(), plan, volume);
            alignChunks(position.x(), position.y(), position.z());
        }
        return true;
    }

    private void alignChunks(int x, int y, int z) {
        alignAxis(0, x);
        alignAxis(1, y);
        alignAxis(2, z);
    }

    public void cycleSnap(int axis, int step) {
        if (plan.state == ProjectorPlan.State.ANCHORED) return;
        onUpdateFrame();
        history.origin(unsnapped);
        ChunkSnap mode = ProjectorPlan.cycle(plan.chunkSnap[axis], step);
        plan.chunkSnap[axis] = mode;
        if (plan.state == ProjectorPlan.State.LOCKED && structure != null) {
            int value = mode.align(unsnapped[axis], volume[axis], volume[axis + 3]);
            switch (axis) {
                case 0 -> plan.x = value;
                case 1 -> plan.y = ProjectorPlan.clampY(value);
                case 2 -> plan.z = value;
            }
        }
        history.recordSnap(plan, unsnapped);
        onUpdateFrame();
    }

    public boolean canMove() {
        return chunks && target != null
            && structure != null
            && !structure.isEmpty()
            && plan.state != ProjectorPlan.State.ANCHORED;
    }

    public int coordinate(int axis) {
        return controller[axis];
    }

    public boolean setCoordinate(int axis, int value) {
        if (!canMove() || controller[axis] == value) return false;
        if (!plan.isPlaced()) {
            plan.facing = previewFacing();
            plan.dimension = Minecraft.getMinecraft().thePlayer.dimension;
            plan.x = controller[0];
            plan.y = ProjectorPlan.clampY(controller[1]);
            plan.z = controller[2];
            plan.state = ProjectorPlan.State.LOCKED;
        }
        // An explicit coordinate takes precedence over snapping on that axis.
        plan.chunkSnap[axis] = ChunkSnap.OFF;
        switch (axis) {
            case 0 -> plan.x = value;
            case 1 -> plan.y = ProjectorPlan.clampY(value);
            case 2 -> plan.z = value;
        }
        onUpdateFrame();
        return true;
    }

    public String spans(boolean sections) {
        if (target == null || structure == null || structure.isEmpty()) return "–";
        int[] box = sections ? chunkBounds : volume;
        int unit = sections ? 16 : 1;
        return EnumChatFormatting.RED.toString() + (box[3] - box[0] + 1) / unit
            + EnumChatFormatting.RESET
            + " × "
            + EnumChatFormatting.GREEN
            + (box[4] - box[1] + 1) / unit
            + EnumChatFormatting.RESET
            + " × "
            + EnumChatFormatting.YELLOW
            + (box[5] - box[2] + 1) / unit;
    }

    private void alignAxis(int axis, int origin) {
        controller[axis] = origin;
        chunkBounds[axis] = Math.floorDiv(origin + volume[axis], 16) * 16 - origin;
        chunkBounds[axis + 3] = Math.floorDiv(origin + volume[axis + 3], 16) * 16 + 15 - origin;
    }

    private void drawStructureVolume(Tessellator t) {
        int x0 = volume[0], y0 = volume[1], z0 = volume[2], x1 = volume[3] + 1, y1 = volume[4] + 1, z1 = volume[5] + 1;
        // A single tint with different face opacities blends in either order, including mirrored views.
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(-1f, -1f);
        t.startDrawingQuads();
        for (int side = 0; side < 2; side++) {
            int x = side == 0 ? x0 : x1, y = side == 0 ? y0 : y1, z = side == 0 ? z0 : z1;
            t.setColorRGBA_I(STRUCTURE_COLOR, 38);
            t.addVertex(x, y0, z0);
            t.addVertex(x, y1, z0);
            t.addVertex(x, y1, z1);
            t.addVertex(x, y0, z1);
            t.setColorRGBA_I(STRUCTURE_COLOR, 60);
            t.addVertex(x0, y, z0);
            t.addVertex(x1, y, z0);
            t.addVertex(x1, y, z1);
            t.addVertex(x0, y, z1);
            t.setColorRGBA_I(STRUCTURE_COLOR, 48);
            t.addVertex(x0, y0, z);
            t.addVertex(x1, y0, z);
            t.addVertex(x1, y1, z);
            t.addVertex(x0, y1, z);
        }
        t.draw();
        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
    }

    // Draw only the outer faces of the occupied sections. Line count grows with the sum of the three spans.
    private void drawChunks() {
        int x0 = frame[0], y0 = frame[1], z0 = frame[2], x1 = frame[3] + 1, y1 = frame[4] + 1, z1 = frame[5] + 1;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(1.5f);
        Tessellator t = Tessellator.instance;
        drawStructureVolume(t);
        t.startDrawing(GL11.GL_LINES);
        t.setColorRGBA_I(STRUCTURE_COLOR, 195);
        FxVoxelOutline.box(t, volume[0], volume[1], volume[2], volume[3] + 1, volume[4] + 1, volume[5] + 1);
        t.setColorRGBA_I(CHUNK_COLOR, 140);
        FxVoxelOutline.box(t, x0, y0, z0, x1, y1, z1);
        t.setColorRGBA_I(CHUNK_COLOR, 75);
        int margin = 16 * Math.max(1, (int) Math.ceil(zoom / 16));
        for (int x = x0 - margin; x <= x1 + margin; x += 16) line(t, x, y0, z0 - margin, x, y0, z1 + margin);
        for (int z = z0 - margin; z <= z1 + margin; z += 16) line(t, x0 - margin, y0, z, x1 + margin, y0, z);
        for (int side = 0; side < 2; side++) {
            int sx = side == 0 ? x0 : x1, sy = side == 0 ? y0 : y1, sz = side == 0 ? z0 : z1;
            for (int x = x0 + 16; x < x1; x += 16) {
                line(t, x, y0, sz, x, y1, sz);
                line(t, x, sy, z0, x, sy, z1);
            }
            for (int y = y0 + 16; y < y1; y += 16) {
                line(t, x0, y, sz, x1, y, sz);
                line(t, sx, y, z0, sx, y, z1);
            }
            for (int z = z0 + 16; z < z1; z += 16) {
                line(t, x0, sy, z, x1, sy, z);
                line(t, sx, y0, z, sx, y1, z);
            }
        }
        t.draw();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glLineWidth(2f);
        t.startDrawing(GL11.GL_LINES);
        t.setColorRGBA_I(0xFF529A, 255);
        FxVoxelOutline.box(t, -0.15, -0.15, -0.15, 1.15, 1.15, 1.15);
        t.draw();
        GL11.glDepthMask(true);
    }

    private void drawGrid() {
        double floor = bounds[1] - 0.005;
        int maxX = bounds[3] + 1, maxZ = bounds[5] + 1;
        int stride = Math.max(1, (int) Math.ceil(5 * zoom / (getArea().height - 2 * edge)));
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glLineWidth(1f);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawing(GL11.GL_LINES);
        tessellator.setColorRGBA_I(0xAABBD0, 150);
        for (int x = bounds[0]; x < maxX; x += stride) line(tessellator, x, floor, bounds[2], x, floor, maxZ);
        for (int z = bounds[2]; z < maxZ; z += stride) line(tessellator, bounds[0], floor, z, maxX, floor, z);
        line(tessellator, maxX, floor, bounds[2], maxX, floor, maxZ);
        line(tessellator, bounds[0], floor, maxZ, maxX, floor, maxZ);
        tessellator.draw();
        GL11.glDepthMask(true);
    }

    private void drawDimensions() {
        double minX = bounds[0], minY = bounds[1], minZ = bounds[2], maxX = bounds[3] + 1, maxY = bounds[4] + 1,
            maxZ = bounds[5] + 1;
        double yawRadians = Math.toRadians(yaw);
        int towardX = Math.cos(yawRadians) >= 0 ? 1 : -1, towardZ = Math.sin(yawRadians) >= 0 ? 1 : -1;
        double nearX = towardX > 0 ? maxX : minX, nearZ = towardZ > 0 ? maxZ : minZ, farZ = towardZ > 0 ? minZ : maxZ,
            floor = minY;
        double perPixel = 2 * zoom / Math.max(1, getArea().height - 2 * edge);
        double gap = DIMENSION_GAP * perPixel, overshoot = DIMENSION_OVERSHOOT * perPixel,
            labelGap = DIMENSION_LABEL_GAP * perPixel;
        double lineX = nearX + towardX * gap, lineZ = nearZ + towardZ * gap;
        Tessellator tessellator = Tessellator.instance;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glLineWidth(1.5f);
        tessellator.startDrawing(GL11.GL_LINES);
        tessellator.setColorRGBA_I(X_COLOR, DIMENSION_ALPHA);
        line(tessellator, minX, floor, lineZ, maxX, floor, lineZ);
        for (double x : new double[] { minX, maxX })
            line(tessellator, x, floor, nearZ, x, floor, lineZ + towardZ * overshoot);
        tessellator.setColorRGBA_I(Z_COLOR, DIMENSION_ALPHA);
        line(tessellator, lineX, floor, minZ, lineX, floor, maxZ);
        for (double z : new double[] { minZ, maxZ })
            line(tessellator, nearX, floor, z, lineX + towardX * overshoot, floor, z);
        tessellator.setColorRGBA_I(Y_COLOR, DIMENSION_ALPHA);
        line(tessellator, lineX, minY, farZ, lineX, maxY, farZ);
        for (double y : new double[] { minY, maxY })
            line(tessellator, nearX, y, farZ, lineX + towardX * overshoot, y, farZ);
        tessellator.draw();
        labelView.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, labelView);
        label(minX, floor, lineZ, maxX, floor, lineZ, 0, 0, towardZ * labelGap, X_COLOR);
        label(lineX, floor, minZ, lineX, floor, maxZ, towardX * labelGap, 0, 0, Z_COLOR);
        label(lineX, minY, farZ, lineX, maxY, farZ, towardX * labelGap, 0, 0, Y_COLOR);
    }

    private static void line(Tessellator tessellator, double x1, double y1, double z1, double x2, double y2,
        double z2) {
        tessellator.addVertex(x1, y1, z1);
        tessellator.addVertex(x2, y2, z2);
    }

    // Keep the label near the ruler midpoint until that point leaves the visible segment.
    private void label(double x, double y, double z, double endX, double endY, double endZ, double gapX, double gapY,
        double gapZ, int color) {
        if (!project(x, y, z)) return;
        float x0 = point.get(0), y0 = point.get(1);
        if (!project(endX, endY, endZ)) return;
        float dx = point.get(0) - x0, dy = point.get(1) - y0;
        float start = 0, end = 1;
        for (int axis = 0; axis < 2; axis++) {
            float origin = (axis == 0 ? x0 : y0) - viewport.get(axis);
            float delta = axis == 0 ? dx : dy, limit = viewport.get(axis + 2);
            if (Math.abs(delta) < 0.001f) {
                if (origin < 0 || origin > limit) return;
                continue;
            }
            float first = -origin / delta, last = (limit - origin) / delta;
            start = Math.max(start, Math.min(first, last));
            end = Math.min(end, Math.max(first, last));
            if (start > end) return;
        }
        double t = Math.max(start, Math.min(end, 0.5));
        if (!project(x + (endX - x) * t + gapX, y + (endY - y) * t + gapY, z + (endZ - z) * t + gapZ)) return;
        dimensionX[dimensions] = edge
            + (point.get(0) - viewport.get(0)) / viewport.get(2) * (getArea().width - 2 * edge);
        dimensionY[dimensions] = edge
            + (1 - (point.get(1) - viewport.get(1)) / viewport.get(3)) * (getArea().height - 2 * edge);
        dimensionColors[dimensions] = color;
        dimensionText[dimensions++] = Integer.toString((int) Math.round(endX - x + endY - y + endZ - z));
    }

    private boolean project(double x, double y, double z) {
        return GLU.gluProject((float) x, (float) y, (float) z, labelView, projection, viewport, point);
    }

    private void drawMarkers() {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(false);
        if (ClientConfig.projector.outlinesThroughBlocks) GL11.glDisable(GL11.GL_DEPTH_TEST);
        else GL11.glEnable(GL11.GL_DEPTH_TEST);
        updateMarkers();
        Tessellator tessellator = Tessellator.instance;
        if (markersShown) {
            // At overview scale many edges project onto the same pixel.
            GL11.glLineWidth(zoom > 65f ? 1f : 2f);
            if (zoom > 65f && ClientConfig.projector.outlinesThroughBlocks) {
                GL11.glEnable(GL11.GL_BLEND);
                GL14.glBlendColor(1f, 1f, 1f, 0.32f);
                GL11.glBlendFunc(GL11.GL_CONSTANT_ALPHA, GL11.GL_ONE_MINUS_CONSTANT_ALPHA);
            }
            slots.draw();
            GL11.glDisable(GL11.GL_BLEND);
        }
        GL11.glLineWidth(2f);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        updateFocus();
        if (focusedKind >= 0) focus.draw();
        tessellator.startDrawing(GL11.GL_LINES);
        int selected = selection.getAsInt();
        if (selected >= 0 && selected < structure.size && visible(selected)) box(tessellator, selected, SELECTED, 0.02);
        if (hovered >= 0) box(tessellator, hovered, HOVERED, 0.0);
        tessellator.draw();
    }

    private void drawController() {
        int cell = structure.indexOf(0, 0, 0);
        if (cell < 0 || !visible(cell)) return;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glLineWidth(3f);
        Tessellator lines = Tessellator.instance;
        lines.startDrawing(GL11.GL_LINES);
        float hue = Minecraft.getSystemTime() % 4800L / 4800f;
        box(lines, cell, Color.HSBtoRGB(hue, 0.8f, 1f), -0.07);
        lines.draw();
        GL11.glDepthMask(true);
    }

    private void updateMarkers() {
        markersShown = showOutlines.getAsBoolean();
        if (!markersShown) return;
        boolean merge = ClientConfig.projector.mergeOutlines;
        ProjectorPlan.Settings settings = plan.settings();
        if (markedSettings == settings && markersMerged == merge) return;
        markedSettings = settings;
        markersMerged = merge;
        Int2ObjectLinkedOpenHashMap<LongOpenHashSet> groups = new Int2ObjectLinkedOpenHashMap<>();
        LongOpenHashSet changed = new LongOpenHashSet();
        markChanged(
            settings.cellChoices()
                .keySet(),
            changed);
        boolean hasHatches = !settings.hatches()
            .isEmpty(),
            hasChoices = !settings.choices()
                .isEmpty();
        for (int cell = 0; cell < structure.size; cell++) {
            if (!visible(cell)) continue;
            HatchSlot slot = structure.slotAt(cell);
            Choice choice = hasChoices ? structure.choiceAt(cell) : null;
            if (hasHatches && slot != null && plan.hasHatch(slot.role(), structure.rankOf(cell))
                || choice != null && choice.channel() == null
                    && settings.choices()
                        .containsKey(choice.key())) {
                changed.add(outlineKey(cell));
            } else if (slot != null) {
                long key = outlineKey(cell);
                if (changed.contains(key)) continue;
                int hint = slot.hint() > 0 ? slot.hint()
                    : slot.role()
                        .hashCode();
                int color = HINT_COLORS[Math.floorMod(hint, HINT_COLORS.length)];
                groups.computeIfAbsent(color, ignored -> new LongOpenHashSet())
                    .add(key);
            }
        }
        slots.compile(() -> {
            for (var group : groups.int2ObjectEntrySet()) OutlineList.emit(group.getValue(), group.getIntKey(), merge);
            OutlineList.emit(changed, OVERRIDDEN, merge);
        });
    }

    private void updateFocus() {
        int kind = focusKind.getAsInt();
        if (focusedKind == kind) return;
        focusedKind = kind;
        if (kind < 0) return;
        LongOpenHashSet cells = new LongOpenHashSet();
        for (int cell = 0; cell < structure.size; cell++) {
            ItemStack item = structure.items[cell];
            if (item != null && Choice.idOf(item) == kind && visible(cell)) cells.add(outlineKey(cell));
        }
        focus.compile(() -> OutlineList.emit(cells, FOCUSED, true));
    }

    // Keep the vertices on the GPU between layer or plan changes, even while the camera rotates.
    private static class OutlineList {

        private int id;

        private void compile(Runnable build) {
            if (id == 0) id = GL11.glGenLists(1);
            GL11.glNewList(id, GL11.GL_COMPILE);
            try {
                build.run();
            } finally {
                GL11.glEndList();
            }
        }

        private static void emit(LongOpenHashSet cells, int color, boolean merge) {
            if (cells.isEmpty()) return;
            Tessellator lines = Tessellator.instance;
            if (merge) {
                FxVoxelOutline.merged(lines, cells, color, 255);
                return;
            }
            lines.startDrawing(GL11.GL_LINES);
            lines.setColorRGBA_I(color, 255);
            var iterator = cells.iterator();
            while (iterator.hasNext()) {
                long cell = iterator.nextLong();
                int x = FxVoxelOutline.unpackX(cell), y = FxVoxelOutline.unpackY(cell),
                    z = FxVoxelOutline.unpackZ(cell);
                FxVoxelOutline.box(lines, x - 0.003, y - 0.003, z - 0.003, x + 1.003, y + 1.003, z + 1.003);
            }
            lines.draw();
        }

        private void draw() {
            GL11.glCallList(id);
        }

        private void release() {
            if (id != 0) GL11.glDeleteLists(id, 1);
            id = 0;
        }
    }

    private void markChanged(Iterable<Long> keys, LongOpenHashSet changedCells) {
        for (long key : keys) {
            int cell = structure
                .indexOf(ProjectorPlan.unpackA(key), ProjectorPlan.unpackB(key), ProjectorPlan.unpackC(key));
            if (cell >= 0 && visible(cell)) changedCells.add(outlineKey(cell));
        }
    }

    private long outlineKey(int cell) {
        return FxVoxelOutline.pack(relativeX(cell), relativeY(cell), relativeZ(cell));
    }

    public boolean isCellVisible(int cell) {
        return visible(cell);
    }

    private boolean visible(int cell) {
        return layer == ALL_LAYERS || layerMask[cell];
    }

    public ExtendedFacing previewFacing() {
        ExtendedFacing wanted = facingSource.get();
        if (wanted == null) return structure == null ? plan.facing : structure.canonical;
        if (!chunks || plan.isPlaced()) return wanted;
        int quadrant = ProjectorClient.quadrant(Minecraft.getMinecraft().thePlayer);
        if (quadrant == 0) return wanted;
        if (storedFacing != wanted || followedMachine != plan.machine || followedQuadrant != quadrant) {
            storedFacing = wanted;
            followedMachine = plan.machine;
            followedQuadrant = quadrant;
            followedFacing = ProjectorOrientation
                .rotateY(wanted, quadrant, ProjectorMachines.validFacings(plan.machine));
        }
        return followedFacing;
    }

    private void box(Tessellator tessellator, int cell, int color, double inset) {
        tessellator.setColorRGBA_I(color, 255);
        double minX = relativeX(cell) + inset, minY = relativeY(cell) + inset, minZ = relativeZ(cell) + inset;
        FxVoxelOutline
            .box(tessellator, minX, minY, minZ, minX + 1 - 2 * inset, minY + 1 - 2 * inset, minZ + 1 - 2 * inset);
    }

    private int pick(ModularGuiContext context) {
        float u = (context.getMouseX() - edge + 0.5f) / (getArea().width - 2 * edge);
        float v = (context.getMouseY() - edge + 0.5f) / (getArea().height - 2 * edge);
        float mouseX = viewport.get(0) + u * viewport.get(2), mouseY = viewport.get(1) + (1 - v) * viewport.get(3);
        float[] near = unproject(mouseX, mouseY, 0f), far = unproject(mouseX, mouseY, 1f);
        if (near == null || far == null) return -1;
        double dx = far[0] - near[0], dy = far[1] - near[1], dz = far[2] - near[2];
        double[] range = clip(near, dx, dy, dz, canonicalBounds);
        if (range == null) return -1;
        return march(near, dx, dy, dz, range[0], range[1]);
    }

    private float[] unproject(float x, float y, float depth) {
        point.clear();
        if (!GLU.gluUnProject(x, y, depth, modelview, projection, viewport, point)) return null;
        return new float[] { point.get(0), point.get(1), point.get(2) };
    }

    private static double[] clip(float[] origin, double dx, double dy, double dz, int[] bounds) {
        double enter = 0, exit = 1;
        double[] direction = { dx, dy, dz };
        for (int axis = 0; axis < 3; axis++) {
            double low = bounds[axis], high = bounds[axis + 3] + 1;
            if (Math.abs(direction[axis]) < 1e-9) {
                if (origin[axis] < low || origin[axis] > high) return null;
                continue;
            }
            double first = (low - origin[axis]) / direction[axis], second = (high - origin[axis]) / direction[axis];
            enter = Math.max(enter, Math.min(first, second));
            exit = Math.min(exit, Math.max(first, second));
        }
        return enter <= exit ? new double[] { enter, exit } : null;
    }

    private int march(float[] origin, double dx, double dy, double dz, double enter, double exit) {
        double startX = origin[0] + dx * (enter + 1e-6), startY = origin[1] + dy * (enter + 1e-6),
            startZ = origin[2] + dz * (enter + 1e-6);
        int x = (int) Math.floor(startX), y = (int) Math.floor(startY), z = (int) Math.floor(startZ);
        int stepX = dx > 0 ? 1 : -1, stepY = dy > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
        double deltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1 / dx),
            deltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1 / dy),
            deltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double maxX = dx == 0 ? Double.MAX_VALUE : ((dx > 0 ? x + 1 - startX : startX - x) * deltaX) + enter,
            maxY = dy == 0 ? Double.MAX_VALUE : ((dy > 0 ? y + 1 - startY : startY - y) * deltaY) + enter,
            maxZ = dz == 0 ? Double.MAX_VALUE : ((dz > 0 ? z + 1 - startZ : startZ - z) * deltaZ) + enter;
        while (true) {
            int cell = mesh.cellAt(x + structure.originX, y + structure.originY, z + structure.originZ);
            if (cell >= 0) return cell;
            if (maxX < maxY && maxX < maxZ) {
                if (maxX > exit) return -1;
                x += stepX;
                maxX += deltaX;
            } else if (maxY < maxZ) {
                if (maxY > exit) return -1;
                y += stepY;
                maxY += deltaY;
            } else {
                if (maxZ > exit) return -1;
                z += stepZ;
                maxZ += deltaZ;
            }
        }
    }

    @Override
    public @NotNull Result onMousePressed(int mouseButton) {
        if (mouseButton < 0 || mouseButton > 2) return Result.IGNORE;
        if (chunks && mouseButton == 0
            && heldButtons == 0
            && target != null
            && structure != null
            && !structure.isEmpty()
            && structure.size <= FxBlockMesh.MAX_BLOCKS) {
            history.origin(unsnapped);
            controls.begin(getContext().getMouseX(), getContext().getMouseY(), controller, unsnapped, volume, plan);
            if (controls.moving()) {
                targetYaw = yaw;
                targetPitch = pitch;
            }
        }
        if (heldButtons == 0) {
            lastX = getContext().getAbsMouseX();
            lastY = getContext().getAbsMouseY();
            dragging = false;
            pressedCell = !chunks && mouseButton == 0
                && structure != null
                && !structure.isEmpty()
                && structure.size <= FxBlockMesh.MAX_BLOCKS ? pick(getContext()) : -1;
        } else {
            drag();
            finishMove();
            dragging = true;
        }
        heldButtons |= 1 << mouseButton;
        return Result.SUCCESS;
    }

    // ModularUI dispatches drags to the last pressed button only. Keep the other buttons alive across releases.
    private void pollDrag() {
        for (int button = 0; button < 3; button++) {
            if ((heldButtons & (1 << button)) != 0 && !Mouse.isButtonDown(button)) onMouseRelease(button);
        }
        if (heldButtons != 0) drag();
    }

    @Override
    public void onMouseDrag(int mouseButton, long timeSinceClick) {
        if (heldButtons != 0) drag();
    }

    private void drag() {
        int mouseX = getContext().getAbsMouseX(), mouseY = getContext().getAbsMouseY();
        int dx = mouseX - lastX, dy = mouseY - lastY;
        if (dx == 0 && dy == 0) return;
        float scale = PanelScale.fit(getPanel(), ClientConfig.projector.guiScale);
        if (!dragging) {
            // Keep the press point fixed until the pointer leaves the click radius.
            float radius = chunks ? 3f : DRAG_THRESHOLD * Math.max(1f, scale);
            if (dx * dx + dy * dy < radius * radius) return;
            dragging = true;
        }
        if (controls.moving() && heldButtons == LEFT) {
            moveBox();
            lastX = mouseX;
            lastY = mouseY;
            return;
        }
        if ((heldButtons & (chunks ? LEFT | RIGHT : LEFT)) != 0) {
            targetYaw += dx / scale;
            targetPitch = Math.max(-89f, Math.min(89f, targetPitch + dy / scale));
        }
        if ((heldButtons & (chunks ? MIDDLE : RIGHT | MIDDLE)) != 0) {
            float step = 2 * zoom / (scale * Math.max(1, getArea().height - 2 * edge));
            double yawRadians = Math.toRadians(yaw), pitchRadians = Math.toRadians(pitch);
            double sinYaw = Math.sin(yawRadians), cosYaw = Math.cos(yawRadians), sinPitch = Math.sin(pitchRadians);
            centerX += (float) ((-sinYaw * dx - sinPitch * cosYaw * dy) * step);
            centerY += (float) (Math.cos(pitchRadians) * dy * step);
            centerZ += (float) ((cosYaw * dx - sinPitch * sinYaw * dy) * step);
        }
        lastX = mouseX;
        lastY = mouseY;
    }

    private void moveBox() {
        int x = controller[0], y = controller[1], z = controller[2];
        controls.move(getContext().getMouseX(), getContext().getMouseY(), volume, plan, unsnapped);
        if (updateFrame()) {
            // Keep the camera fixed in world space while the controller moves relative to the grid.
            centerX += x - controller[0];
            centerY += y - controller[1];
            centerZ += z - controller[2];
        }
    }

    @Override
    public boolean onMouseRelease(int mouseButton) {
        if (mouseButton < 0 || mouseButton > 2 || (heldButtons & (1 << mouseButton)) == 0) return false;
        drag();
        heldButtons &= ~(1 << mouseButton);
        if (mouseButton == 0) finishMove();
        if (!chunks && mouseButton == 0 && !dragging && pressedCell >= 0 && isHovering()) onSelect.accept(pressedCell);
        return true;
    }

    @Override
    public boolean onMouseScroll(UpOrDown scrollDirection, int amount) {
        if (controls.moving()) return true;
        if (heldButtons != 0) dragging = true;
        zoom = Math
            .max(MIN_ZOOM, Math.min(MAX_ZOOM, scrollDirection.modifier > 0 ? zoom / ZOOM_STEP : zoom * ZOOM_STEP));
        return true;
    }
}
