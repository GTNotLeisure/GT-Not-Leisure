package com.science.gtnl.client.structureanimation;

import static com.science.gtnl.common.structureanimation.StructureAnimationStyle.TICKS_PER_SECOND;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import com.gtnllib.utils.MathUtils;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;

// Every dismantle uses this style, after the construction effect of PrototypeEngineering (Circulate233, LGPL-3.0):
// one piece at a time turns white over its real blocks, fades once they are taken, leaving its outline, and the
// outlines fade last.
@SideOnly(Side.CLIENT)
public class StructureRevealAnimation extends StructureAnimationTask {

    public static final float HOLD = 0.1f, MESH_DELAY = 0.15f, CLEAR_DELAY = 0.3f, MIN_FADE = 0.15f, ABORT_FADE = 0.3f,
        OUTLINE_FADE = 1f, FILL = 0.07f, LINE = 0.9f, GLOW = 0.9f, PIECE_WHITE = 0.25f, PIECE_FADE = 0.3f;

    public final float blinkFade, solidAt;
    public final CompletableFuture<StructureRevealShape> shape;
    public final FloatArrayList progressTimes = new FloatArrayList();
    public final IntArrayList progressValues = new IntArrayList();
    public float endAt = -1, whiteAt = -1, clearedAt = -1;
    public int compiled;
    public int[] shellLists = new int[0], pieceOutlineLists = new int[0];
    public int outlineList;
    public boolean faded;
    private float[] groupProcessed;
    private int[] groupCursor, turnOf, groupOfTurn;
    private int controllerGroup = -1, turns;

    public StructureRevealAnimation(Start start, ByteBuf extra) {
        super(start);
        blinkFade = extra.readFloat();
        solidAt = blinkFade + extra.readFloat();
        int sizeX = start.sizeX(), sizeY = start.sizeY(), sizeZ = start.sizeZ();
        byte[] kinds = start.kinds(), kindLayers = StructurePlaceLayers.ofKinds(start.items());
        boolean byPiece = reversed;
        shape = CompletableFuture.supplyAsync(() -> {
            try {
                return new StructureRevealShape(sizeX, sizeY, sizeZ, kinds, kindLayers, byPiece);
            } catch (Exception failure) {
                ScienceNotLeisure.LOG.error("Projector build shape could not be read", failure);
                return null;
            }
        });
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

    // A shell for each piece, the outline, then an outline for each piece when the shape has them.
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

    // An aborted or stalled build fades out rather than vanishing.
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

    // A piece starts fading once the progress packet covering its last cell has arrived, plus time for the client to
    // rebuild the chunk meshes under it, and the pieces finish one after another in the server's order even when it
    // was quicker.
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

    // A dismantle takes the pieces from the last one down, skipping empty ones as the server does, one at a time: a
    // piece turns white once the piece before it is gone, the server takes it while it is white, and it fades once
    // the blocks under it have had time to vanish. A piece taken before the shell could be drawn stays bare.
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

    // The place of a piece among the pieces with blocks, in the order the server takes them down.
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

    // When the server reported this piece placed, or -1. The piece holding the controller waits for the end, because
    // the server places the controller last whatever the order. A dismantle takes the cells in reverse order, so a
    // piece is gone once the count reaches its first cell. Each piece is looked up once.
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

    // The server starts taking blocks once the shell of the first piece has turned fully white.
    @Override
    public boolean prepared() {
        return ready() != null && whiteAt >= 0 && seconds() - whiteAt >= PIECE_WHITE;
    }

    @Override
    protected void render(Minecraft minecraft, double age, float partial, double cameraX, double cameraY,
        double cameraZ) {
        compileStep();
        StructureRevealShape built = ready();
        if (built == null) return;
        float t = (float) (age / TICKS_PER_SECOND);
        if (reversed && whiteAt < 0) whiteAt = seconds();
        GL11.glTranslated(start.originX() - cameraX, start.originY() - cameraY, start.originZ() - cameraZ);
        prepare();
        if (!reversed && t < solid()) hologram(t);
        else faded = solid(built, t);
    }

    @Override
    public float glow(double age) {
        float t = (float) (age / TICKS_PER_SECOND);
        return !reversed && ready() != null && t < solid() ? blink(t) * GLOW : 0;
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
        return Math.max(0, 1 - t / blinkFade);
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

    // No real blocks yet: shells sit slightly behind the outline so the lines pass the depth test, and every pixel is
    // covered once so the white fades evenly instead of lingering where faces overlap.
    private void hologram(float t) {
        GL11.glPolygonOffset(1, 1);
        depthOnly(shellLists, null);
        constant(FILL);
        for (int list : shellLists) GL11.glCallList(list);
        outline(LINE);
        float blink = blink(t);
        if (blink > 0) {
            constant(blink);
            for (int list : shellLists) GL11.glCallList(list);
        }
    }

    // Real blocks are being placed underneath: shells are pulled in front of their faces and added over them, so a
    // fading piece looks over-exposed rather than see-through.
    private boolean solid(StructureRevealShape built, float t) {
        float[] covers = new float[built.groups];
        boolean[] visible = new boolean[built.groups];
        boolean any = false;
        for (int g = 0; g < built.groups; g++) {
            covers[g] = cover(built, g, t);
            visible[g] = covers[g] > 0;
            any |= visible[g];
        }
        if (any) {
            GL11.glPolygonOffset(-1, -1);
            depthOnly(shellLists, visible);
            for (int g = 0; g < built.groups; g++) {
                if (!visible[g]) continue;
                constant(covers[g]);
                GL11.glCallList(shellLists[g]);
            }
        }
        if (!reversed || aborted) return !any && endAt >= 0;
        // A dismantle leaves each piece's outline where its shell has faded; once every shell has faded, the outlines
        // fade together.
        if (!any && endAt >= 0 && clearedAt < 0) clearedAt = t;
        float left = clearedAt < 0 ? 1 : 1 - MathUtils.clampUnit((t - clearedAt) / OUTLINE_FADE);
        if (left <= 0) return true;
        boolean[] gone = new boolean[built.groups];
        for (int g = 0; g < built.groups; g++) gone[g] = processedAt(built, g) >= 0;
        // As in the hologram, the gone pieces' shells sit just behind their outlines in depth alone, so only the near
        // lines show.
        GL11.glPolygonOffset(1, 1);
        depthOnly(shellLists, gone);
        GL11.glLineWidth(2f);
        for (int g = 0; g < built.groups; g++) {
            if (!gone[g]) continue;
            constant(LINE * left * (1 - covers[g]));
            GL11.glCallList(pieceOutlineLists[g]);
        }
        return false;
    }

    private void outline(float strength) {
        constant(strength);
        GL11.glLineWidth(2f);
        GL11.glCallList(outlineList);
    }

    private void compileStep() {
        StructureRevealShape built = shape.getNow(null);
        if (built == null) return;
        do compileList(built); while (compiled < lists(built) && StructureAnimations.compileBudget() > 0);
    }

    private void compileList(StructureRevealShape built) {
        if (compiled >= lists(built)) return;
        if (shellLists.length == 0) {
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
        Tessellator tessellator = Tessellator.instance;
        int list = GL11.glGenLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        tessellator.startDrawing(mode);
        for (int i = 0; i < vertices.size(); i += 3)
            tessellator.addVertex(vertices.getFloat(i), vertices.getFloat(i + 1), vertices.getFloat(i + 2));
        tessellator.draw();
        GL11.glEndList();
        return list;
    }
}
