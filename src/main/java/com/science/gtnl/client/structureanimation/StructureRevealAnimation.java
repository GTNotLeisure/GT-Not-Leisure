package com.science.gtnl.client.structureanimation;

import static com.science.gtnl.common.structureanimation.StructureAnimationStyle.TICKS_PER_SECOND;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import com.gtnllib.utils.MathUtils;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;

// Every dismantle uses this. Modelled on the construction effect of PrototypeEngineering (Circulate233, LGPL-3.0).
@SideOnly(Side.CLIENT)
public class StructureRevealAnimation extends StructureAnimationTask {

    public static final float HOLD = 0.1f, MESH_DELAY = 0.15f, CLEAR_DELAY = 0.3f, MIN_FADE = 0.15f, ABORT_FADE = 0.3f,
        OUTLINE_FADE = 1f, FILL = 0.07f, LINE = 0.9f, GLOW = 0.9f, PIECE_WHITE = 0.25f, PIECE_FADE = 0.3f;

    public final float blinkFrom, blinkFade, solidAt;
    public final CompletableFuture<StructureRevealShape> shape;
    public final FloatArrayList progressTimes = new FloatArrayList();
    public final IntArrayList progressValues = new IntArrayList();
    public float endAt = -1, whiteAt = -1, clearedAt = -1;
    public int compiled;
    public int[] shellLists = new int[0], pieceOutlineLists = new int[0];
    public int outlineList;
    public boolean faded;
    private float outlineLeft = 1;
    private float[] groupProcessed, covers;
    private boolean[] chosen;
    private int[] groupCursor, turnOf, groupOfTurn;
    private int controllerGroup = -1, turns;

    public StructureRevealAnimation(Start start, ByteBuf extra) {
        this(start, 0, extra.readFloat(), extra.readFloat());
    }

    private StructureRevealAnimation(Start start, float blinkFrom, float blinkFade, float hold) {
        super(start);
        this.blinkFrom = blinkFrom;
        this.blinkFade = blinkFade;
        solidAt = blinkFade + hold;
        int sizeX = start.sizeX(), sizeY = start.sizeY(), sizeZ = start.sizeZ();
        byte[] kinds = start.kinds(), kindLayers = StructurePlaceLayers.ofKinds(start.items());
        boolean byPiece = reversed, placedByPiece = start.style() == StructureAnimationStyle.REVEAL;
        shape = CompletableFuture.supplyAsync(() -> {
            try {
                return new StructureRevealShape(sizeX, sizeY, sizeZ, kinds, kindLayers, byPiece, placedByPiece);
            } catch (Exception failure) {
                ScienceNotLeisure.LOG.error("Projector build shape could not be read", failure);
                return null;
            }
        });
    }

    public static StructureRevealAnimation standIn(Start start, float blinkFrom) {
        float blinkFade = StructureAnimationStyle.revealTicks(start.cells()) / 2f / TICKS_PER_SECOND;
        return new StructureRevealAnimation(
            start,
            blinkFrom,
            blinkFade,
            start.placingTick() / (float) TICKS_PER_SECOND - blinkFade);
    }

    public float seconds() {
        return (now() - startTick) / (float) TICKS_PER_SECOND;
    }

    public float solid() {
        return placingTick >= 0 ? Math.min(solidAt, (placingTick - startTick) / (float) TICKS_PER_SECOND) : solidAt;
    }

    public StructureRevealShape ready() {
        StructureRevealShape built = shape.getNow(null);
        return built != null && compiled >= lists(built) ? built : null;
    }

    private static int lists(StructureRevealShape built) {
        return built.groups + 1 + built.pieceOutlines.length;
    }

    @Override
    public void state(int state, int processed) {
        super.state(state, processed);
        float now = seconds();
        boolean done = state == StructureAnimationStatePacket.DONE;
        int reports = reversed ? StructureAnimationStatePacket.BUILT : StructureAnimationStatePacket.PROGRESS;
        if (done || state == reports) {
            progressTimes.add(now);
            progressValues.add(done ? Integer.MAX_VALUE : processed);
        }
        if (state == StructureAnimationStatePacket.DONE || state == StructureAnimationStatePacket.ABORTED) endAt = now;
    }

    // aborted and timedOut() are left out on purpose: such a build fades out instead of vanishing.
    @Override
    public boolean expired(Minecraft minecraft) {
        return shape.isDone() && shape.getNow(null) == null || minecraft.theWorld == null
            || minecraft.theWorld.provider.dimensionId != start.dimension();
    }

    @Override
    public boolean finished() {
        return faded;
    }

    @Override
    protected void tick(Minecraft minecraft) {
        if (endAt < 0 && timedOut()) {
            aborted = true;
            endAt = seconds();
        }
    }

    public float cover(StructureRevealShape built, int group, float t) {
        if (reversed) return dismantleCover(built, group, t);
        float fadeStart = solid() + HOLD, processed = processedAt(built, group);
        float slot = built.fadeTotal / built.groups, cover = 1;
        if (processed >= 0) {
            float begin = Math.max(fadeStart, processed + MESH_DELAY);
            float end = Math.max(fadeStart + slot * (group + 1), begin + MIN_FADE);
            cover = 1 - MathUtils.clampUnit((t - begin) / (end - begin));
        }
        return aborted ? Math.min(cover, abortCover(t)) : cover;
    }

    private float dismantleCover(StructureRevealShape built, int group, float t) {
        int turn = dismantleTurn(built, group);
        float from = turn == 0 ? whiteAt : processedAt(built, groupOfTurn[turn - 1]);
        float processed = processedAt(built, group);
        if (from < 0 || processed >= 0 && processed <= whiteAt) return 0;
        float cover = MathUtils.clampUnit((t - from) / PIECE_WHITE);
        if (processed >= 0) cover *= 1 - MathUtils.clampUnit((t - processed - CLEAR_DELAY) / PIECE_FADE);
        return aborted ? Math.min(cover, abortCover(t)) : cover;
    }

    private float abortCover(float t) {
        return 1 - MathUtils.clampUnit((t - endAt) / ABORT_FADE);
    }

    // Must match the order in which the server takes the pieces: from the last one down, skipping empty ones.
    private int dismantleTurn(StructureRevealShape built, int group) {
        if (turnOf == null) {
            turnOf = new int[built.groups];
            groupOfTurn = new int[built.groups];
            for (int g = built.groups - 1; g >= 0; g--) {
                turnOf[g] = turns;
                if (built.last[g] >= 0) groupOfTurn[turns++] = g;
            }
        }
        return turnOf[group];
    }

    // The server places the controller last whatever the order, so the piece holding it waits for DONE.
    private float processedAt(StructureRevealShape built, int group) {
        if (groupProcessed == null) {
            groupProcessed = new float[built.groups];
            Arrays.fill(groupProcessed, -1);
            groupCursor = new int[built.groups];
            controllerGroup = built.groupAt(
                start.controllerX() - start.originX(),
                start.controllerY() - start.originY(),
                start.controllerZ() - start.originZ());
        }
        if (groupProcessed[group] >= 0) return groupProcessed[group];
        if (group == controllerGroup && doneTick < 0 && !reversed) return -1;
        int last = reversed ? built.cells - 1 - built.first[group] : built.last[group];
        for (int i = groupCursor[group]; i < progressValues.size(); i++) {
            if (progressValues.getInt(i) > last) return groupProcessed[group] = progressTimes.getFloat(i);
        }
        groupCursor[group] = progressValues.size();
        return -1;
    }

    @Override
    public void release() {
        for (int list : shellLists) if (list > 0) GL11.glDeleteLists(list, 1);
        for (int list : pieceOutlineLists) if (list > 0) GL11.glDeleteLists(list, 1);
        if (outlineList > 0) GL11.glDeleteLists(outlineList, 1);
        shellLists = new int[0];
        pieceOutlineLists = new int[0];
        outlineList = 0;
    }

    @Override
    public boolean prepared() {
        return ready() != null && whiteAt >= 0 && seconds() - whiteAt >= PIECE_WHITE;
    }

    // The fade is worked out here and not in render, so it goes on and ends while the player looks away.
    @Override
    protected void frame(double age, double cameraX, double cameraY, double cameraZ) {
        compileStep();
        StructureRevealShape built = ready();
        if (built == null) return;
        float t = (float) (age / TICKS_PER_SECOND);
        if (reversed && whiteAt < 0) whiteAt = seconds();
        if (reversed || aborted || t >= solid()) faded = fade(built, t);
    }

    @Override
    protected void render(Minecraft minecraft, double age, float partial, double cameraX, double cameraY,
        double cameraZ) {
        StructureRevealShape built = ready();
        if (built == null) return;
        float t = (float) (age / TICKS_PER_SECOND);
        GL11.glTranslated(start.originX() - cameraX, start.originY() - cameraY, start.originZ() - cameraZ);
        prepare();
        if (!reversed && t < solid()) hologram(t);
        else covered(built);
    }

    @Override
    public float glow(double age) {
        float t = (float) (age / TICKS_PER_SECOND);
        return !reversed && !aborted && ready() != null && t < solid() ? blink(t) * GLOW : 0;
    }

    @Override
    protected void drawGlow(double cameraX, double cameraY, double cameraZ) {
        if (reversed || ready() == null || blink(seconds()) <= 0) return;
        GL11.glPushMatrix();
        GL11.glTranslated(start.originX() - cameraX, start.originY() - cameraY, start.originZ() - cameraZ);
        for (int list : shellLists) GL11.glCallList(list);
        GL11.glPopMatrix();
    }

    private static void prepare() {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_CONSTANT_COLOR, GL11.GL_ONE);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
    }

    private float blink(float t) {
        return Math.max(0, 1 - Math.max(0, t - blinkFrom) / blinkFade);
    }

    private static void depthOnly(int[] lists, boolean[] include) {
        GL11.glColorMask(false, false, false, false);
        GL11.glDepthMask(true);
        for (int g = 0; g < lists.length; g++) if (include == null || include[g]) GL11.glCallList(lists[g]);
        GL11.glColorMask(true, true, true, true);
        GL11.glDepthMask(false);
    }

    private static void constant(float value) {
        GL14.glBlendColor(value, value, value, 1);
    }

    // Depth goes first so that every pixel is whitened once; overlapping faces would add up otherwise.
    private void hologram(float t) {
        GL11.glPolygonOffset(1, 1);
        depthOnly(shellLists, null);
        float left = aborted ? abortCover(t) : 1;
        constant((FILL + blink(t)) * left);
        for (int list : shellLists) GL11.glCallList(list);
        outline(LINE * left);
    }

    private boolean fade(StructureRevealShape built, float t) {
        boolean any = false;
        for (int g = 0; g < built.groups; g++) {
            covers[g] = cover(built, g, t);
            any |= covers[g] > 0;
        }
        if (!reversed || aborted) return !any && endAt >= 0;
        if (!any && endAt >= 0 && clearedAt < 0) clearedAt = t;
        outlineLeft = clearedAt < 0 ? 1 : 1 - MathUtils.clampUnit((t - clearedAt) / OUTLINE_FADE);
        return outlineLeft <= 0;
    }

    private void covered(StructureRevealShape built) {
        boolean any = false;
        for (int g = 0; g < built.groups; g++) {
            chosen[g] = covers[g] > 0;
            any |= chosen[g];
        }
        if (any) {
            GL11.glPolygonOffset(-1, -1);
            depthOnly(shellLists, chosen);
            for (int g = 0; g < built.groups; g++) {
                if (!chosen[g]) continue;
                constant(covers[g]);
                GL11.glCallList(shellLists[g]);
            }
        }
        if (!reversed || aborted || outlineLeft <= 0) return;
        for (int g = 0; g < built.groups; g++) chosen[g] = processedAt(built, g) >= 0;
        GL11.glPolygonOffset(1, 1);
        depthOnly(shellLists, chosen);
        GL11.glLineWidth(2f);
        for (int g = 0; g < built.groups; g++) {
            if (!chosen[g]) continue;
            constant(LINE * outlineLeft * (1 - covers[g]));
            GL11.glCallList(pieceOutlineLists[g]);
        }
    }

    private void outline(float strength) {
        constant(strength);
        GL11.glLineWidth(2f);
        GL11.glCallList(outlineList);
    }

    private void compileStep() {
        StructureRevealShape built = shape.getNow(null);
        if (built == null) return;
        while (compiled < lists(built) && StructureAnimations.compileBudget() > 0) compileList(built);
    }

    private void compileList(StructureRevealShape built) {
        if (shellLists.length == 0) {
            covers = new float[built.groups];
            chosen = new boolean[built.groups];
            shellLists = new int[built.groups];
            pieceOutlineLists = new int[built.pieceOutlines.length];
        }
        if (compiled < built.groups) shellLists[compiled] = compile(built.shells[compiled], GL11.GL_QUADS);
        else if (compiled == built.groups) outlineList = compile(built.outline, GL11.GL_LINES);
        else {
            int piece = compiled - built.groups - 1;
            pieceOutlineLists[piece] = compile(built.pieceOutlines[piece], GL11.GL_LINES);
        }
        compiled++;
    }

    private static int compile(FloatArrayList vertices, int mode) {
        return displayList(mode, tessellator -> {
            for (int i = 0; i < vertices.size(); i += 3)
                tessellator.addVertex(vertices.getFloat(i), vertices.getFloat(i + 1), vertices.getFloat(i + 2));
        });
    }
}
