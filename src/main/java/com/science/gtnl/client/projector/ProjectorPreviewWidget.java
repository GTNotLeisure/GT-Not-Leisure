package com.science.gtnl.client.projector;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.BitSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.player.EntityPlayer;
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
import com.gtnllib.client.fx.screen.FxSnapshot;
import com.gtnllib.client.fx.world.FxBlockMesh;
import com.gtnllib.client.fx.world.FxBlockView;
import com.gtnllib.client.fx.world.FxVoxelOutline;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.widget.IconButton;
import com.science.gtnl.client.projector.ProjectorClient.Placement;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.ChunkSnap;
import com.science.gtnl.common.projector.ProjectorPlan.Display;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;
import com.science.gtnl.common.projector.ProjectorStructure.Material;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ClientConfig.Projector.LayerStart;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

@SideOnly(Side.CLIENT)
public class ProjectorPreviewWidget extends Widget<ProjectorPreviewWidget> implements Interactable {

    public static final int ALL_LAYERS = Integer.MIN_VALUE, STRIP_HEIGHT = 28;
    private static final int[] SINGLE_COPY = new int[3];
    private static final float ISOMETRIC_PITCH = 30f, MIN_ZOOM = 1f, MAX_ZOOM = 2000f, ZOOM_STEP = 1.12f,
        FRAME_PADDING = 23f, EYE_MARGIN = 16f;
    private static final int LEFT = 1, RIGHT = 2, MIDDLE = 4;
    private static final long COMPILE_NANOS = 10_000_000L, RATE_NANOS = 500_000_000L;
    // How long the blocks are shown without drawing them again, longer for the ones that take longer.
    private static final long PICTURE_NANOS = 50_000_000L, PICTURE_NANOS_PER_BLOCK = 100L;
    // Half a section and some room for models that stick out of their block.
    private static final int MANY_MARKERS = 8_192, SECTION_REACH = 12;
    private static final int BACKGROUND = 0xFF101016, DRAG_THRESHOLD = 5, PLAIN_TEXT = 0xFFFFFFFF;
    private static final int STRUCTURE_COLOR = 0x7BDBFF, CHUNK_COLOR = 0x9CBED4;
    private static final int DIMENSION_ALPHA = 200, X_COLOR = 0xE86464, Y_COLOR = 0x64C864, Z_COLOR = 0xE8C850;
    private static final double DIMENSION_GAP = 6, DIMENSION_OVERSHOOT = 3, DIMENSION_LABEL_GAP = 12;
    private static final int SELECTED = 0xFFD040, HOVERED = 0xFFFFFF, OVERRIDDEN = 0xFFB54A, FOCUSED = 0xFF60E0;
    private static final long RAINBOW_MILLIS = 4800L;
    private static final int RAINBOW_STEPS = 8;
    private static final double RAINBOW_BLOCKS = 2.8, CONTROLLER_BOX = 1.14;
    private static final int LABEL_PADDING = 2, NAME_HEIGHT = 8, DIGIT_HEIGHT = 7;

    protected final ProjectorGuide guide = new ProjectorGuide();
    private final Supplier<ProjectorStructure> source;
    private final FxBlockMesh mesh = new ProjectorMesh();
    private final FxSnapshot picture = new FxSnapshot();
    private final FloatBuffer savedView = FloatBuffer.allocate(16), savedProjection = FloatBuffer.allocate(16);
    private final float[] rows = new float[8];
    private final Predicate<FxBlockMesh.Section> inView = this::inView;
    private float reachX, reachY;
    private AE2Variant picturedTheme;
    private int picturedWidth, picturedHeight;
    private long picturedAt;
    private int picturedChanges;
    private boolean pictureTaken, frontFirst, visibleComplete;
    private final FloatBuffer modelview = BufferUtils.createFloatBuffer(16),
        projection = BufferUtils.createFloatBuffer(16), point = BufferUtils.createFloatBuffer(3),
        labelView = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private ProjectorStructure structure;
    private boolean released;
    private IntSupplier selection = () -> -1, focusKind = () -> -1;
    // Same order as the dot colors of BlockRenderer6343 (EnumColor), with brighter dark shades.
    private static final int[] HINT_COLORS = { 0xFF5050, 0x48F878, 0x518CFF, 0xFFF350, 0xFF55FF, 0x42F5FF, 0xFFA02F,
        0xB078FA, 0x19AD55, 0xC54454, 0x5558E8, 0x15B5B5 };
    private final OutlineList slots = new OutlineList(), focus = new OutlineList();
    private int focusedKind = -1;
    private IntConsumer onSelect = cell -> {};
    private BooleanSupplier showOutlines = () -> false, covered = () -> false;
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
    private long lastFrame, rateSince;
    private int frames, frameRate;
    private int[] bounds, canonicalBounds;
    private int mirrorAxis, checkRevision = -1;
    private Display shownDisplay;
    private Guides guides = Guides.SIZE;
    private boolean chunks;
    private ProjectorHistory history;
    private final ProjectorChunkControls controls = new ProjectorChunkControls();
    private final int[] chunkBounds = new int[6];
    private int[] frame, volume;
    private final int[] controller = new int[3], unsnapped = new int[3];
    private ChunkTarget target;

    private record ChunkTarget(int[] bounds, int x, int y, int z, boolean placed, boolean ground,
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
    private int focusedError;
    private int heldButtons, lastX, lastY, pressedCell = -1;
    private int clickedCell = -1;
    private long clickedAt;
    private static Camera previousCamera;

    private record Camera(int machine, ExtendedFacing facing, int[] bounds, float yaw, float pitch, float zoom, float x,
        float y, float z) {}

    private boolean dragging;
    private final float[] dimensionX = new float[3], dimensionY = new float[3];
    private final float[] near = new float[3], far = new float[3];
    private final double[] direction = new double[3], range = new double[2];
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

    public ProjectorPreviewWidget covered(BooleanSupplier covered) {
        this.covered = covered;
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

    protected boolean rememberCamera() {
        return true;
    }

    public void release() {
        if (rememberCamera() && !chunks && structure != null && !structure.isEmpty()) {
            previousCamera = new Camera(
                structure.settings.machine(),
                facing,
                bounds,
                targetYaw,
                targetPitch,
                zoom,
                centerX,
                centerY,
                centerZ);
        }
        heldButtons = 0;
        picture.close();
        pictureTaken = false;
        mesh.release();
        slots.release();
        focus.release();
        markedSettings = null;
        released = true;
    }

    public boolean canSlice() {
        return structure == null || structure.size <= FxBlockMesh.MAX_BLOCKS;
    }

    public void stepLayer(int step) {
        if (chunks || structure == null || structure.isEmpty() || !canSlice()) return;
        int count = layerCount();
        if (layer == ALL_LAYERS) layer = step > 0 ? 1 : count;
        else layer += step;
        if (layer < 1 || layer > count) layer = ALL_LAYERS;
        applyLayer();
    }

    public void showLayer(int value) {
        if (structure == null || structure.isEmpty() || !canSlice() || chunks) return;
        int next = value <= 0 ? ALL_LAYERS : Math.min(value, layerCount());
        if (next == layer) return;
        layer = next;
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
        if (display() == Display.BOX || mesh.view.cells == null
            || layer == ALL_LAYERS
            || structure == null
            || structure != source.get()
            || cell < 0
            || cell >= structure.size
            || visible(cell)) return;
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
        if (structure != null && !structure.isEmpty()) orient(facing);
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
        } else if (layer != ALL_LAYERS) applyLayer();
        updateFrame();
        recenter();
        zoom = fittedZoom();
    }

    public IconButton guidesButton() {
        return ProjectorWidgets.mode(
            () -> guides.icon,
            () -> ProjectorWidgets.enumLabel(ProjectorGui.LANG + "guides.", guides),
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

    private void initialCamera() {
        resetCamera();
        if (!rememberCamera()) return;
        Camera camera = previousCamera;
        previousCamera = null;
        if (camera == null || chunks
            || camera.machine != structure.settings.machine()
            || camera.facing != facing
            || !Arrays.equals(camera.bounds, bounds)) return;
        yaw = targetYaw = camera.yaw;
        pitch = targetPitch = camera.pitch;
        zoom = camera.zoom;
        centerX = camera.x;
        centerY = camera.y;
        centerZ = camera.z;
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
        double horizontal = across / Math.max(1, width - 2 * FRAME_PADDING);
        double vertical = up / Math.max(1, height - topRoom() - 2 * FRAME_PADDING);
        return Math.max(MIN_ZOOM, (float) (Math.max(horizontal, vertical) * height));
    }

    private int topRoom() {
        return chunks ? 0 : STRIP_HEIGHT;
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
        volume = ProjectorPlan.stackedBounds(bounds, ProjectorClient.shownOffsets(plan, structure, bounds));
        rotation = ProjectorOrientation.matrix(structure.canonical, next);
        mirrorAxis = ProjectorMesh.separateMirror(structure, rotation);
        canonicalBounds = structure.worldBounds(structure.canonical);
        if (mirrorAxis >= 0) {
            int min = canonicalBounds[mirrorAxis];
            canonicalBounds[mirrorAxis] = -canonicalBounds[mirrorAxis + 3];
            canonicalBounds[mirrorAxis + 3] = -min;
        }
        ProjectorRenderer.fillMatrix(orientation, rotation);
    }

    protected Display display() {
        return plan.display;
    }

    private void invalidateSelection() {
        pictureTaken = false;
        markedSettings = null;
        focusedKind = Integer.MIN_VALUE;
        pressedCell = hovered = -1;
    }

    private void applyLayer() {
        invalidateSelection();
        if (!canSlice()) {
            layer = ALL_LAYERS;
            return;
        }
        if (chunks || layer == ALL_LAYERS) {
            mesh.showBox(null);
            return;
        }
        LayerStart start = ClientConfig.projector.layerStart;
        int[] origin = { structure.originX, structure.originY, structure.originZ };
        int[] box = { Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE,
            Integer.MAX_VALUE };
        for (int axis = 0; axis < 3; axis++) {
            int turned = rotation[start.axis + 3 * axis];
            if (turned != 0) box[axis] = box[axis + 3] = origin[axis] + turned * layerCoordinate(start);
        }
        mesh.showBox(box);
    }

    private int layerCoordinate(LayerStart start) {
        return start.fromMax ? bounds[start.axis + 3] - layer + 1 : bounds[start.axis] + layer - 1;
    }

    @Override
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
        long frameStart = System.nanoTime();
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
        if (chunks && structure != null && !structure.isEmpty() && canSlice()) {
            controls.draw(context.getMouseX(), context.getMouseY());
        }
        if (!canSlice()) {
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
            int top = AE2Theme.INSET_TOP + (covered.getAsBoolean() ? STRIP_HEIGHT : 0);
            drawLabel(shown, AE2Theme.INSET_EDGE, top, labelWidth(font, shown), NAME_HEIGHT, variant);
        }
        drawFrameRate(font, variant);
        ProjectorStructures.stepFrame(frameStart);
    }

    private void drawFrameRate(FontRenderer font, AE2Variant variant) {
        long now = System.nanoTime(), passed = now - rateSince;
        frames++;
        if (passed >= RATE_NANOS) {
            if (rateSince != 0) frameRate = Math.round(frames * 1e9f / passed);
            frames = 0;
            rateSince = now;
        }
        if (frameRate == 0 || structure == null) return;
        String text = StatCollector.translateToLocalFormatted(ProjectorGui.LANG + "fps", frameRate);
        int width = labelWidth(font, text), border = Math.max(edge, 1) + 2 * LABEL_PADDING;
        int x = getArea().width - border - width, y = getArea().height - border - DIGIT_HEIGHT;
        drawLabel(text, x, y, width, DIGIT_HEIGHT, variant);
    }

    // The font counts the gap to a next letter, which the last one does not have.
    private static int labelWidth(FontRenderer font, String text) {
        return font.getStringWidth(text) - 1;
    }

    private static void drawLabel(String text, int x, int y, int width, int height, AE2Variant variant) {
        GuiDraw.drawRect(
            x,
            y,
            width + 2 * LABEL_PADDING,
            height + 2 * LABEL_PADDING,
            variant == null ? 0x99000000 : 0x77000000);
        AE2Draw.text(text, x + LABEL_PADDING, y + LABEL_PADDING, variant == null ? PLAIN_TEXT : 0xFFF0F4FA, false);
    }

    private void drawStructure(ModularGuiContext context) {
        ProjectorStructure next = source.get();
        if (next != structure || released && next != null) {
            finishMove();
            boolean returned = next == structure;
            released = false;
            boolean sameMachine = structure != null && next != null
                && structure.settings.machine() == next.settings.machine();
            int[] previousBounds = bounds;
            float fitted = sameMachine ? fittedZoom() : 0;
            structure = next;
            focusedError = 0;
            pressedCell = hovered = -1;
            if (!sameMachine) {
                clickedCell = -1;
                layer = ALL_LAYERS;
                slots.release();
            }
            if (next == null) {
                mesh.release();
            } else {
                orient(previewFacing());
                if (returned) {
                    updateFrame();
                } else if (sameMachine) {
                    updateFrame();
                    if (chunks || !Arrays.equals(previousBounds, bounds)) {
                        recenter();
                        zoom = chunks ? fittedZoom()
                            : Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * fittedZoom() / fitted));
                    }
                } else {
                    initialCamera();
                    layer = restoredLayer;
                    restoredLayer = ALL_LAYERS;
                }
                if (layer < 1 || layer > layerCount()) layer = ALL_LAYERS;
                applyLayer();
            }
        }
        if (structure == null || structure.isEmpty() || !canSlice()) return;
        ExtendedFacing wanted = previewFacing();
        if (wanted != facing) {
            orient(wanted);
            updateFrame();
            recenter();
            if (chunks) zoom = fittedZoom();
            showAllLayers();
        }
        Display mode = display();
        if (mode != shownDisplay) {
            if (mode == Display.BOX) {
                mesh.release();
                slots.release();
                focus.release();
            }
            invalidateSelection();
            shownDisplay = mode;
        }
        if (mode != Display.BOX) {
            if (mesh.slice(ProjectorMesh.of(structure, mirrorAxis))) {
                applyLayer();
                checkRevision = -1;
                frontFirst = true;
            }
            if (mesh.view.cells != null) updateMissing(mode);
        }
        render(context);
    }

    private void updateMissing(Display mode) {
        ProjectorCheck check = ProjectorClient.CHECK;
        if (mode != Display.DIFFERENCE || check.structure != structure || !check.covers(plan)) {
            if (checkRevision != -1) {
                mesh.show(null);
                checkRevision = -1;
                invalidateSelection();
            }
            return;
        }
        if (checkRevision == check.projectionRevision()) return;
        // A single preview represents all copies. Keep a block if any copy still needs it.
        BitSet hidden = check.excludedFromProjection(0);
        if (check.copies() > 1 && !hidden.isEmpty()) {
            hidden = (BitSet) hidden.clone();
            for (int i = 1; i < check.copies() && !hidden.isEmpty(); i++) hidden.and(check.excludedFromProjection(i));
        }
        int before = mesh.changes();
        mesh.hide(hidden);
        if (mesh.changes() != before) invalidateSelection();
        checkRevision = check.projectionRevision();
    }

    private void render(ModularGuiContext context) {
        Minecraft mc = Minecraft.getMinecraft();
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastFrame) * 1e-9);
        lastFrame = now;
        float blend = (float) -Math.expm1(-22 * dt);
        yaw = approach(yaw, targetYaw, blend);
        pitch = approach(pitch, targetPitch, blend);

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
        float lowered = zoom * topRoom() / (getArea().height - 2 * edge);
        GL11.glOrtho(-zoom * aspect, zoom * aspect, lowered - zoom, lowered + zoom, 0.05, depth * 2);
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
            GL11.glFrontFace(GL11.GL_CCW);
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
            if (shownDisplay == Display.BOX || mesh.view.cells == null || controls.moving()) pictureTaken = false;
            else {
                drawBlocks(context);
                hovered = !chunks && isHovering() ? pick(context) : -1;
                if (!chunks) drawMarkers();
                if (ClientConfig.projector.controllerHighlight) drawController();
            }
            GL11.glPopMatrix();
            if (guides == Guides.GRID) drawGrid(AE2Theme.active(context), eyeX, eyeY, eyeZ);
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
                if (shownDisplay != Display.BLOCKS) drawBoundary();
                if (guides != Guides.OFF) drawDimensions();
            }
            LayerStart start = ClientConfig.projector.layerStart;
            boolean sliced = !chunks && layer != ALL_LAYERS;
            if (shownDisplay != Display.BOX) ProjectorRenderer.drawErrors(
                structure,
                facing,
                SINGLE_COPY,
                sliced ? start.axis : -1,
                sliced ? layerCoordinate(start) : 0,
                focusedError);
            guide.draw(
                facing,
                plan.centerPivot,
                bounds,
                centerX,
                centerY,
                centerZ,
                yawRadians,
                pitchRadians,
                getArea().width - 2 * edge,
                getArea().height - 2 * edge,
                topRoom(),
                zoom);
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

    private void drawBlocks(ModularGuiContext context) {
        int width = viewport.get(2), height = viewport.get(3);
        AE2Variant theme = AE2Theme.active(context);
        boolean still = !frontFirst && width == picturedWidth
            && height == picturedHeight
            && theme == picturedTheme
            && savedView.equals(modelview)
            && savedProjection.equals(projection);
        if (!still) {
            picturedWidth = width;
            picturedHeight = height;
            picturedTheme = theme;
            for (int i = 0; i < 16; i++) {
                savedView.put(i, modelview.get(i));
                savedProjection.put(i, projection.get(i));
            }
            updateFrustum();
            if (frontFirst) mesh.compileFromFront(modelview);
            frontFirst = false;
        }
        if (!still || !visibleComplete || mesh.changes() != picturedChanges) {
            long left = Math.max(0, COMPILE_NANOS - (System.nanoTime() - lastFrame));
            visibleComplete = mesh.compileVisible(left, inView);
        }
        int changes = mesh.changes();
        long now = System.nanoTime(),
            shownFor = PICTURE_NANOS + (visibleComplete ? structure.size * PICTURE_NANOS_PER_BLOCK : 0);
        if (still && pictureTaken
            && now - picturedAt < shownFor
            && !(visibleComplete && changes != picturedChanges)
            && picture.draw()) return;
        GL11.glPushMatrix();
        GL11.glTranslatef(-structure.originX, -structure.originY, -structure.originZ);
        mesh.drawSorted(inView);
        GL11.glPopMatrix();
        // A turning camera needs no picture, the next frame is different anyway.
        pictureTaken = still && picture.take(viewport.get(0), viewport.get(1), width, height);
        picturedAt = now;
        picturedChanges = changes;
    }

    private void updateFrustum() {
        // The camera looks along parallel lines, so its matrices only turn, move and scale.
        float[] row = rows;
        for (int axis = 0; axis < 2; axis++) {
            float scale = projection.get(axis * 5);
            for (int column = 0; column < 4; column++)
                row[axis * 4 + column] = scale * modelview.get(column * 4 + axis);
        }
        reachX = SECTION_REACH * (Math.abs(row[0]) + Math.abs(row[1]) + Math.abs(row[2]));
        reachY = SECTION_REACH * (Math.abs(row[4]) + Math.abs(row[5]) + Math.abs(row[6]));
    }

    private boolean inView(FxBlockMesh.Section section) {
        float x = section.x - structure.originX + 8, y = section.y - structure.originY + 8,
            z = section.z - structure.originZ + 8;
        return Math.abs(rows[0] * x + rows[1] * y + rows[2] * z + rows[3]) <= 1 + reachX
            && Math.abs(rows[4] * x + rows[5] * y + rows[6] * z + rows[7]) <= 1 + reachY;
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
        return chunks && target != null && structure != null && !structure.isEmpty();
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
        plan.setCoordinate(axis, value);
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

    private void drawBoundary() {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glLineWidth(2f);
        Tessellator lines = Tessellator.instance;
        lines.startDrawing(GL11.GL_LINES);
        ProjectorRenderer.drawHazardBox(lines, bounds, 0xFFD200, 255);
        lines.draw();
        GL11.glDepthMask(true);
    }

    private void drawStructureVolume(Tessellator t) {
        int x0 = volume[0], y0 = volume[1], z0 = volume[2], x1 = volume[3] + 1, y1 = volume[4] + 1, z1 = volume[5] + 1;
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

    private void drawGrid(AE2Variant theme, float eyeX, float eyeY, float eyeZ) {
        int[] box = chunks ? volume : bounds;
        int axis = 1;
        double plane = box[1] - 0.005;
        if (!chunks && layer != ALL_LAYERS && shownDisplay != Display.BOX) {
            LayerStart start = ClientConfig.projector.layerStart;
            axis = start.axis;
            int coordinate = layerCoordinate(start);
            float eye = axis == 0 ? eyeX : axis == 1 ? eyeY : eyeZ;
            plane = coordinate + (eye >= coordinate + 0.5 ? 1.005 : -0.005);
        }
        // Leave a visible border even when a solid base covers the whole footprint.
        int stride = Math.max(1, (int) Math.ceil(5 * zoom / (getArea().height - 2 * edge)));
        int u = (axis + 1) % 3, v = (axis + 2) % 3;
        int u0 = box[u] - stride, u1 = box[u + 3] + 1 + stride;
        int v0 = box[v] - stride, v1 = box[v + 3] + 1 + stride;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(1.5f);
        Tessellator t = Tessellator.instance;
        t.startDrawing(GL11.GL_LINES);
        t.setColorRGBA_I(theme == null ? PLAIN_TEXT : theme.colors.text(), 135);
        for (int a = u0; a < u1; a += stride) gridLine(t, axis, plane, a, v0, a, v1);
        for (int b = v0; b < v1; b += stride) gridLine(t, axis, plane, u0, b, u1, b);
        gridLine(t, axis, plane, u1, v0, u1, v1);
        gridLine(t, axis, plane, u0, v1, u1, v1);
        t.draw();
        GL11.glDepthMask(true);
    }

    private static void gridLine(Tessellator t, int axis, double plane, int u0, int v0, int u1, int v1) {
        switch (axis) {
            case 0 -> line(t, plane, u0, v0, plane, u1, v1);
            case 1 -> line(t, v0, plane, u0, v1, plane, u1);
            case 2 -> line(t, u0, v0, plane, u1, v1, plane);
        }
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
        line(tessellator, minX, floor, nearZ, minX, floor, lineZ + towardZ * overshoot);
        line(tessellator, maxX, floor, nearZ, maxX, floor, lineZ + towardZ * overshoot);
        tessellator.setColorRGBA_I(Z_COLOR, DIMENSION_ALPHA);
        line(tessellator, lineX, floor, minZ, lineX, floor, maxZ);
        line(tessellator, nearX, floor, minZ, lineX + towardX * overshoot, floor, minZ);
        line(tessellator, nearX, floor, maxZ, lineX + towardX * overshoot, floor, maxZ);
        tessellator.setColorRGBA_I(Y_COLOR, DIMENSION_ALPHA);
        line(tessellator, lineX, minY, farZ, lineX, maxY, farZ);
        line(tessellator, nearX, minY, farZ, lineX + towardX * overshoot, minY, farZ);
        line(tessellator, nearX, maxY, farZ, lineX + towardX * overshoot, maxY, farZ);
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
        GL11.glShadeModel(GL11.GL_SMOOTH);
        Tessellator lines = Tessellator.instance;
        lines.startDrawing(GL11.GL_LINES);
        rainbowBox(lines, relativeX(cell) + 0.5, relativeY(cell) + 0.5, relativeZ(cell) + 0.5);
        lines.draw();
        GL11.glDepthMask(true);
    }

    // The rainbow runs across the screen and not along the edges, so edges that cross have the same color there.
    private void rainbowBox(Tessellator lines, double x, double y, double z) {
        double phase = Minecraft.getSystemTime() % RAINBOW_MILLIS / (double) RAINBOW_MILLIS;
        double[] at = new double[3];
        for (int axis = 0; axis < 3; axis++) for (int side = 0; side < 4; side++) {
            at[(axis + 1) % 3] = CONTROLLER_BOX * ((side & 1) - 0.5);
            at[(axis + 2) % 3] = CONTROLLER_BOX * ((side >> 1) - 0.5);
            for (int end = 0; end < 2 * RAINBOW_STEPS; end++) {
                at[axis] = CONTROLLER_BOX * ((end + 1) / 2 / (double) RAINBOW_STEPS - 0.5);
                double across = 0;
                for (int i = 0; i < 3; i++) across += at[i] * (modelview.get(i * 4) - modelview.get(i * 4 + 1));
                lines.setColorOpaque_I(Color.HSBtoRGB((float) (phase - across / RAINBOW_BLOCKS), 0.8f, 1f));
                lines.addVertex(x + at[0], y + at[1], z + at[2]);
            }
        }
    }

    private boolean markersOutdated() {
        return markedSettings != plan.settings() || markersMerged != ClientConfig.projector.mergeOutlines;
    }

    private void updateMarkers() {
        markersShown = showOutlines.getAsBoolean();
        if (!markersShown) return;
        if (markersOutdated()) gatherMarkers();
    }

    private FxBlockView layerView() {
        // Outline workers can outlive a frame. The box is replaced, but the missing-block mask changes in place.
        FxBlockView view = new FxBlockView();
        view.cells = mesh.view.cells;
        view.box = mesh.view.box;
        if (mesh.view.shown != null) view.shown = mesh.view.shown.clone();
        return view;
    }

    private void gatherMarkers() {
        boolean merge = ClientConfig.projector.mergeOutlines;
        ProjectorPlan.Settings settings = plan.settings();
        markedSettings = settings;
        markersMerged = merge;
        FxBlockView view = layerView();
        ProjectorStructure shape = structure;
        slots.request(shape.slotCells(), stale -> buildMarkers(shape, settings, view, merge, stale));
    }

    private static Int2ObjectMap<float[]> buildMarkers(ProjectorStructure structure, ProjectorPlan.Settings settings,
        FxBlockView view, boolean merge, BooleanSupplier stale) {
        Int2ObjectLinkedOpenHashMap<LongOpenHashSet> groups = new Int2ObjectLinkedOpenHashMap<>();
        LongOpenHashSet changed = new LongOpenHashSet();
        boolean pending = !structure.settings.equals(settings);
        if (pending) {
            for (long key : settings.cellChoices()
                .keySet()) {
                int cell = structure.indexOf(key);
                if (cell >= 0 && view.isShown(cell)) changed.add(outlineKey(structure, view, cell));
            }
        }
        boolean hasHatches = !settings.hatches()
            .isEmpty();
        for (int i = 0; i < structure.slotCells(); i++) {
            if ((i & 4095) == 0 && stale.getAsBoolean()) return null;
            int cell = structure.slotCell(i);
            if (!view.isShown(cell)) continue;
            HatchSlot slot = structure.slotAt(cell);
            long key = outlineKey(structure, view, cell);
            boolean overridden = !pending && structure.hasBlockOverride(cell);
            if (pending) {
                Choice choice = structure.choiceAt(cell);
                overridden = choice != null && choice.channel() == null
                    && settings.choices()
                        .containsKey(choice.key());
            }
            if (overridden || hasHatches && slot != null
                && settings.hatches()
                    .containsKey(structure.positionOf(cell))) {
                changed.add(key);
            } else {
                if (pending && changed.contains(key)) continue;
                int hint = slot == null ? structure.choiceOf[cell] + 1
                    : slot.hint() > 0 ? slot.hint()
                        : slot.role()
                            .hashCode();
                int color = HINT_COLORS[Math.floorMod(hint, HINT_COLORS.length)];
                groups.computeIfAbsent(color, ignored -> new LongOpenHashSet())
                    .add(key);
            }
        }
        groups.put(OVERRIDDEN, changed);
        Int2ObjectMap<float[]> lines = new Int2ObjectLinkedOpenHashMap<>();
        for (var group : groups.int2ObjectEntrySet()) {
            if (stale.getAsBoolean()) return null;
            lines.put(
                group.getIntKey(),
                merge ? FxVoxelOutline.mergedLines(group.getValue()) : FxVoxelOutline.boxLines(group.getValue()));
        }
        return lines;
    }

    private void updateFocus() {
        int kind = focusKind.getAsInt();
        if (focusedKind == kind) return;
        focusedKind = kind;
        ProjectorStructure shape = structure;
        Material material = kind < 0 ? null : shape.material(kind);
        if (material == null) {
            focus.release();
            return;
        }
        FxBlockView view = layerView();
        focus.request(material.count(), stale -> buildFocus(shape, view, material, stale));
    }

    private static Int2ObjectMap<float[]> buildFocus(ProjectorStructure shape, FxBlockView view, Material material,
        BooleanSupplier stale) {
        int initial = view.box == null ? material.count() : Math.min(MANY_MARKERS, material.count());
        LongOpenHashSet cells = new LongOpenHashSet(initial);
        for (int i = 0; i < material.count(); i++) {
            if ((i & 4095) == 0 && stale.getAsBoolean()) return null;
            int cell = material.cells()
                .getInt(i);
            if (view.isShown(cell)) cells.add(outlineKey(shape, view, cell));
        }
        return Int2ObjectMaps.singleton(FOCUSED, FxVoxelOutline.mergedLines(cells));
    }

    private static class OutlineList {

        private int id;
        private CompletableFuture<Int2ObjectMap<float[]>> pending;

        private volatile int revision;

        private void request(int cells, Function<BooleanSupplier, Int2ObjectMap<float[]>> build) {
            int requested = ++revision;
            if (pending != null) pending.cancel(false);
            pending = CompletableFuture.supplyAsync(
                () -> build.apply(() -> requested != revision),
                cells > MANY_MARKERS ? ForkJoinPool.commonPool() : Runnable::run);
        }

        private void compile(Int2ObjectMap<float[]> lines) {
            if (id == 0) id = GL11.glGenLists(1);
            GL11.glNewList(id, GL11.GL_COMPILE);
            for (var group : lines.int2ObjectEntrySet())
                FxVoxelOutline.draw(Tessellator.instance, group.getValue(), group.getIntKey(), 255);
            GL11.glEndList();
        }

        private void draw() {
            if (pending != null) {
                if (!pending.isDone()) return;
                compile(pending.join());
                pending = null;
            }
            if (id != 0) GL11.glCallList(id);
        }

        private void release() {
            revision++;
            if (pending != null) pending.cancel(false);
            pending = null;
            if (id != 0) GL11.glDeleteLists(id, 1);
            id = 0;
        }
    }

    private static long outlineKey(ProjectorStructure structure, FxBlockView view, int cell) {
        return FxVoxelOutline.pack(
            view.cells.x(cell) - structure.originX,
            view.cells.y(cell) - structure.originY,
            view.cells.z(cell) - structure.originZ);
    }

    public boolean isCellVisible(int cell) {
        return visible(cell);
    }

    private boolean visible(int cell) {
        return display() != Display.BOX && mesh.isShown(cell);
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
        if (display() == Display.BOX || mesh.view.cells == null) return -1;
        float u = (context.getMouseX() - edge + 0.5f) / (getArea().width - 2 * edge);
        float v = (context.getMouseY() - edge + 0.5f) / (getArea().height - 2 * edge);
        float mouseX = viewport.get(0) + u * viewport.get(2), mouseY = viewport.get(1) + (1 - v) * viewport.get(3);
        if (!unproject(mouseX, mouseY, 0f, near) || !unproject(mouseX, mouseY, 1f, far)) return -1;
        for (int axis = 0; axis < 3; axis++) direction[axis] = far[axis] - near[axis];
        if (!clip(near, canonicalBounds)) return -1;
        return march(near, direction[0], direction[1], direction[2], range[0], range[1]);
    }

    private boolean unproject(float x, float y, float depth, float[] out) {
        point.clear();
        if (!GLU.gluUnProject(x, y, depth, modelview, projection, viewport, point)) return false;
        for (int axis = 0; axis < 3; axis++) out[axis] = point.get(axis);
        return true;
    }

    private boolean clip(float[] origin, int[] bounds) {
        double enter = 0, exit = 1;
        for (int axis = 0; axis < 3; axis++) {
            double low = bounds[axis], high = bounds[axis + 3] + 1;
            if (Math.abs(direction[axis]) < 1e-9) {
                if (origin[axis] < low || origin[axis] > high) return false;
                continue;
            }
            double first = (low - origin[axis]) / direction[axis], second = (high - origin[axis]) / direction[axis];
            enter = Math.max(enter, Math.min(first, second));
            exit = Math.min(exit, Math.max(first, second));
        }
        range[0] = enter;
        range[1] = exit;
        return enter <= exit;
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
            && canSlice()) {
            history.origin(unsnapped);
            controls.begin(getContext().getMouseX(), getContext().getMouseY(), controller, unsnapped, plan);
            if (controls.moving()) {
                targetYaw = yaw;
                targetPitch = pitch;
            }
        }
        if (heldButtons == 0) {
            lastX = getContext().getAbsMouseX();
            lastY = getContext().getAbsMouseY();
            dragging = false;
            pressedCell = !chunks && mouseButton == 0 && structure != null && !structure.isEmpty() && canSlice()
                ? pick(getContext())
                : -1;
        } else {
            drag();
            finishMove();
            dragging = true;
        }
        heldButtons |= 1 << mouseButton;
        return Result.SUCCESS;
    }

    // ModularUI sends drags to the last pressed button only, so the other held buttons are polled here.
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
            pan(dx * step, dy * step);
        }
        lastX = mouseX;
        lastY = mouseY;
    }

    private void pan(float dx, float dy) {
        double yawRadians = Math.toRadians(yaw), pitchRadians = Math.toRadians(pitch);
        double sinYaw = Math.sin(yawRadians), cosYaw = Math.cos(yawRadians), sinPitch = Math.sin(pitchRadians);
        centerX += (float) (-sinYaw * dx - sinPitch * cosYaw * dy);
        centerY += (float) (Math.cos(pitchRadians) * dy);
        centerZ += (float) (cosYaw * dx - sinPitch * sinYaw * dy);
    }

    public void focusCell(int cell) {
        if (display() == Display.BOX || mesh.view.cells == null
            || chunks
            || structure == null
            || structure != source.get()
            || !canSlice()
            || cell < 0
            || cell >= structure.size) return;
        ensureCellVisible(cell);
        int x = relativeX(cell), y = relativeY(cell), z = relativeZ(cell);
        centerX = 0.5f + rotation[0] * x + rotation[3] * y + rotation[6] * z;
        centerY = 0.5f + rotation[1] * x + rotation[4] * y + rotation[7] * z;
        centerZ = 0.5f + rotation[2] * x + rotation[5] * y + rotation[8] * z;
        zoom = Math.min(zoom, 5f);
    }

    public void focusError(long position) {
        if (structure == null || structure != source.get() || !canSlice()) return;
        if (chunks) toggleChunks();
        long[] errors = structure.errorPositions;
        for (int i = 0; i < errors.length; i++) if (errors[i] == position) {
            focusedError = i;
            break;
        }
        int[] point = { ProjectorPlan.unpackA(position), ProjectorPlan.unpackB(position),
            ProjectorPlan.unpackC(position) };
        int[] offset = new int[3];
        facing.getWorldOffset(point, offset);
        if (layer != ALL_LAYERS) {
            LayerStart start = ClientConfig.projector.layerStart;
            int axis = start.axis;
            if (offset[axis] < bounds[axis] || offset[axis] > bounds[axis + 3]) showAllLayers();
            else showLayer(start.fromMax ? bounds[axis + 3] - offset[axis] + 1 : offset[axis] - bounds[axis] + 1);
        }
        centerX = offset[0] + 0.5f;
        centerY = offset[1] + 0.5f;
        centerZ = offset[2] + 0.5f;
        zoom = Math.min(zoom, 5f);
    }

    private void moveBox() {
        int x = controller[0], y = controller[1], z = controller[2];
        controls.move(getContext().getMouseX(), getContext().getMouseY(), volume, plan, unsnapped);
        if (updateFrame()) {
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
        if (!chunks && mouseButton == 0 && !dragging && pressedCell >= 0 && structure == source.get() && isHovering()) {
            long now = Minecraft.getSystemTime();
            if (pressedCell == clickedCell && now - clickedAt <= 300) {
                focusCell(pressedCell);
                clickedCell = -1;
            } else {
                clickedCell = pressedCell;
                clickedAt = now;
            }
            onSelect.accept(pressedCell);
        } else clickedCell = -1;
        return true;
    }

    @Override
    public boolean onMouseScroll(UpOrDown scrollDirection, int amount) {
        if (controls.moving()) return true;
        if (heldButtons != 0) dragging = true;
        float previous = zoom;
        zoom = Math
            .max(MIN_ZOOM, Math.min(MAX_ZOOM, scrollDirection.modifier > 0 ? zoom / ZOOM_STEP : zoom * ZOOM_STEP));
        float step = 2 * (zoom - previous) / Math.max(1, getArea().height - 2 * edge);
        pan(
            (getContext().getMouseX() + 0.5f - getArea().width / 2f) * step,
            (getContext().getMouseY() + 0.5f - getArea().height / 2f) * step);
        return true;
    }
}
