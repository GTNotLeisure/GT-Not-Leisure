package com.science.gtnl.client.structureanimation;

import java.util.EnumMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.gtnllib.client.fx.screen.FxGlow;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationReadyPacket;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ClientConfig.OtherAnimations;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT, phase = Phase.PRE)
public class StructureAnimations {

    public interface Factory {

        /** Builds the client half of a style from the common start header and the style's own bytes. */
        StructureAnimationTask create(Start start, ByteBuf extra);
    }

    public static final int MAX_TASKS = 4;
    public static final long PLACE_BUDGET_NANOS = 4_000_000L, COMPILE_BUDGET_NANOS = 4_000_000L,
        COMPILE_BUDGET_MAX_NANOS = 10_000_000L;
    public static final float GLOW_SPREAD = 1.5f;
    private static final Map<StructureAnimationStyle, Factory> FACTORIES = new EnumMap<>(StructureAnimationStyle.class);
    private static final Int2ObjectLinkedOpenHashMap<StructureAnimationTask> TASKS = new Int2ObjectLinkedOpenHashMap<>();
    private static final FxGlow GLOW_FX = new FxGlow();
    private static long clientTicks, placeBudget, compileDeadline, lastFrame;
    private static int modelviewDepth, projectionDepth, attribDepth;

    private StructureAnimations() {}

    public static void registerStyles() {
        FACTORIES.put(StructureAnimationStyle.REVEAL, StructureRevealAnimation::new);
        FACTORIES.put(StructureAnimationStyle.SUMMON, StructureSummonAnimation::new);
        FACTORIES.put(StructureAnimationStyle.FLIGHT, StructureFlightAnimation::new);
        FACTORIES.put(StructureAnimationStyle.PRINT, StructurePrintAnimation::new);
        FACTORIES.put(StructureAnimationStyle.RISE, StructureRiseAnimation::new);
        FACTORIES.put(StructureAnimationStyle.SINGULARITY, StructureSingularityAnimation::new);
        FACTORIES.put(StructureAnimationStyle.WARP_IN, StructureWarpInAnimation::new);
        FACTORIES.put(StructureAnimationStyle.ORBITAL, StructureOrbitalAnimation::new);
    }

    public static long clientTicks() {
        return clientTicks;
    }

    public static long compileBudget() {
        return Math.max(0, compileDeadline - System.nanoTime());
    }

    public static long placeBudget() {
        return placeBudget;
    }

    public static void spendPlacing(long nanos) {
        placeBudget -= nanos;
    }

    public static boolean ownActive() {
        return ownTask() != null;
    }

    public static StructureAnimationTask ownTask() {
        for (StructureAnimationTask task : TASKS.values()) if (task.start.own()) return task;
        return null;
    }

    public static void start(Start start, byte[] extra) {
        OtherAnimations shown = start.own() ? OtherAnimations.FULL : ClientConfig.structureAnimationsOfOthers;
        Factory factory = FACTORIES.get(start.style());
        World world = Minecraft.getMinecraft().theWorld;
        if (factory == null || shown == OtherAnimations.OFF
            || world == null
            || world.provider.dimensionId != start.dimension()) return;
        StructureAnimationTask running = TASKS.get(start.job());
        if (running != null && !running.aborted && !running.timedOut()) {
            // The server lost sight of this player and starts over; what already plays goes on.
            running.lastPacketTick = clientTicks;
            return;
        }
        if (running != null) release(TASKS.remove(start.job()));
        if (!makeRoom(start.own())) return;
        try {
            StructureAnimationTask task = shown == OtherAnimations.SIMPLE
                && start.style() != StructureAnimationStyle.REVEAL ? StructureRevealAnimation.standIn(start, 0)
                    : factory.create(start, Unpooled.wrappedBuffer(extra));
            if (start.own()) TASKS.putAndMoveToFirst(start.job(), task);
            else TASKS.putAndMoveToLast(start.job(), task);
        } catch (RuntimeException | LinkageError failure) {
            report(start, failure);
            if (start.reversed() && start.own()) ready(start.job());
        }
    }

    private static boolean makeRoom(boolean own) {
        if (TASKS.size() < MAX_TASKS) return true;
        for (StructureAnimationTask task : TASKS.values()) if (!task.start.own()) {
            TASKS.remove(task.start.job());
            drop(task);
            return true;
        }
        return own;
    }

    // The server holds a dismantle until the owner reports ready, so a task dropped before that must report too.
    private static void drop(StructureAnimationTask task) {
        if (task.waitsForServer() && task.start.own() && !task.readySent) {
            task.readySent = true;
            ready(task.start.job());
        }
        release(task);
    }

    private static void release(StructureAnimationTask task) {
        try {
            task.release();
        } catch (RuntimeException | LinkageError failure) {
            report(task.start, failure);
        }
    }

    private static void report(Start start, Throwable failure) {
        ScienceNotLeisure.LOG
            .error("The {} animation of projector build {} was stopped", start.style(), start.job(), failure);
    }

    private static void ready(int job) {
        ScienceNotLeisure.network.sendToServer(new StructureAnimationReadyPacket(job));
    }

    public static void state(int id, int state, int processed, int[] skipped) {
        StructureAnimationTask task = TASKS.get(id);
        if (task == null) return;
        if (skipped.length > 0) task.drop(skipped);
        task.state(state, processed);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (event.phase != TickEvent.Phase.END || TASKS.isEmpty() || minecraft.isGamePaused()) return;
        clientTicks++;
        placeBudget = PLACE_BUDGET_NANOS;
        boolean ownOnly = ClientConfig.structureAnimationsOfOthers == OtherAnimations.OFF;
        Iterator<StructureAnimationTask> iterator = TASKS.values()
            .iterator();
        while (iterator.hasNext()) {
            StructureAnimationTask task = iterator.next();
            if ((task.start.own() || !ownOnly) && advance(minecraft, task)) continue;
            iterator.remove();
            drop(task);
        }
    }

    private static boolean advance(Minecraft minecraft, StructureAnimationTask task) {
        try {
            if (task.expired(minecraft)) return false;
            task.tick(minecraft);
            if (task.waitsForServer() && task.start.own() && !task.readySent && task.prepared()) {
                task.readySent = true;
                ready(task.start.job());
            }
            if (!task.tooSlow()) return !task.finished();
            standIn(task);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            report(task.start, failure);
            return false;
        }
    }

    private static void standIn(StructureAnimationTask slow) {
        Start start = slow.start;
        int elapsed = (int) (clientTicks - slow.startTick);
        StructureAnimationTask task = StructureRevealAnimation
            .standIn(start.as(start.own(), elapsed), elapsed / (float) StructureAnimationStyle.TICKS_PER_SECOND);
        if (slow.placingTick >= 0) task.state(StructureAnimationStatePacket.PLACING, 0);
        if (slow.processed > 0) task.state(StructureAnimationStatePacket.PROGRESS, slow.processed);
        if (slow.built > 0) task.state(StructureAnimationStatePacket.BUILT, slow.built);
        if (slow.doneTick >= 0) task.state(StructureAnimationStatePacket.DONE, 0);
        TASKS.put(start.job(), task);
        release(slow);
    }

    // The first animation would stutter while the shader compiles.
    @SubscribeEvent
    public static void load(WorldEvent.Load event) {
        if (event.world.isRemote) FxGlow.prepare();
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        if (!event.world.isRemote) return;
        for (StructureAnimationTask task : TASKS.values()) release(task);
        TASKS.clear();
        GLOW_FX.close();
        StructureSummonAnimation.releaseTexture();
    }

    @SubscribeEvent
    public static void render(RenderWorldLastEvent event) {
        if (TASKS.isEmpty()) return;
        Minecraft minecraft = Minecraft.getMinecraft();
        Entity camera = minecraft.renderViewEntity;
        if (camera == null || minecraft.theWorld == null) return;
        long frame = System.nanoTime();
        compileDeadline = frame
            + Math.max(COMPILE_BUDGET_NANOS, Math.min(COMPILE_BUDGET_MAX_NANOS, (frame - lastFrame) / 4));
        lastFrame = frame;
        double cameraX = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * event.partialTicks;
        double cameraY = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * event.partialTicks;
        double cameraZ = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * event.partialTicks;
        Frustrum view = new Frustrum();
        view.setPosition(cameraX, cameraY, cameraZ);
        modelviewDepth = GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
        projectionDepth = GL11.glGetInteger(GL11.GL_PROJECTION_STACK_DEPTH);
        attribDepth = GL11.glGetInteger(GL11.GL_ATTRIB_STACK_DEPTH);
        int dimension = minecraft.theWorld.provider.dimensionId;
        float glow = 0;
        Iterator<StructureAnimationTask> iterator = TASKS.values()
            .iterator();
        while (iterator.hasNext()) {
            StructureAnimationTask task = iterator.next();
            if (task.start.dimension() != dimension) continue;
            if (draw(minecraft, task, view, event.partialTicks, cameraX, cameraY, cameraZ)) {
                glow = Math.max(glow, task.glowing);
                continue;
            }
            iterator.remove();
            drop(task);
        }
        if (glow > 0) drawGlow(cameraX, cameraY, cameraZ, glow);
    }

    private static boolean draw(Minecraft minecraft, StructureAnimationTask task, Frustrum view, float partial,
        double cameraX, double cameraY, double cameraZ) {
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            double age = task.age(partial);
            task.frame(age, cameraX, cameraY, cameraZ);
            task.glowing = 0;
            if (!task.inView(view)) return true;
            task.render(minecraft, age, partial, cameraX, cameraY, cameraZ);
            task.glowing = task.glow(age);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            report(task.start, failure);
            unwind(1);
            return false;
        } finally {
            GL11.glDisable(GL11.GL_CLIP_PLANE0);
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void drawGlow(double cameraX, double cameraY, double cameraZ, float strength) {
        if (!GLOW_FX.begin()) return;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_LINE_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            Iterator<StructureAnimationTask> iterator = TASKS.values()
                .iterator();
            while (iterator.hasNext()) {
                StructureAnimationTask task = iterator.next();
                if (task.glowing <= 0 || glow(task, cameraX, cameraY, cameraZ)) continue;
                iterator.remove();
                drop(task);
            }
        } finally {
            GL11.glPopAttrib();
            GLOW_FX.end(strength, GLOW_SPREAD, 2);
        }
    }

    private static boolean glow(StructureAnimationTask task, double cameraX, double cameraY, double cameraZ) {
        try {
            GL11.glColor4f(1, 1, 1, 1);
            task.drawGlow(cameraX, cameraY, cameraZ);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            report(task.start, failure);
            unwind(0);
            return false;
        }
    }

    // A failed task may leave pushed matrices and an open Tessellator batch, which would break all later drawing.
    private static void unwind(int matrices) {
        for (int i = GL11.glGetInteger(GL11.GL_ATTRIB_STACK_DEPTH) - attribDepth; i > 1; i--) GL11.glPopAttrib();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        for (int i = GL11.glGetInteger(GL11.GL_PROJECTION_STACK_DEPTH) - projectionDepth; i > 0; i--)
            GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        for (int i = GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH) - modelviewDepth; i > matrices; i--)
            GL11.glPopMatrix();
        GL11.glDepthMask(false);
        GL11.glColorMask(false, false, false, false);
        try {
            Tessellator.instance.draw();
        } catch (IllegalStateException closed) {
            ScienceNotLeisure.LOG.debug("The stopped animation had no open batch");
        }
        GL11.glColorMask(true, true, true, true);
    }
}
