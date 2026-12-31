package com.science.gtnl.client.structureanimation;

import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.Frustrum;

import org.lwjgl.opengl.GL11;

import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.packet.StructureAnimationStatePacket;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** One running build animation; its clock stops while the game is paused. */
@SideOnly(Side.CLIENT)
public abstract class StructureAnimationTask {

    public static final int TIMEOUT_TICKS = 300;

    public final Start start;
    public final long startTick;
    public final boolean reversed;
    public long placingTick = -1, doneTick = -1, lastPacketTick;
    public int processed, built;
    public boolean aborted, readySent;
    public float glowing;

    protected StructureAnimationTask(Start start) {
        this.start = start;
        reversed = start.reversed();
        startTick = StructureAnimations.clientTicks() - start.elapsed();
        lastPacketTick = StructureAnimations.clientTicks();
    }

    public long now() {
        return StructureAnimations.clientTicks();
    }

    public int length() {
        return start.placingTick();
    }

    public double age(float partial) {
        return now() - startTick + partial;
    }

    public boolean waitsForServer() {
        return reversed && doneTick < 0;
    }

    /** Whether everything the task draws is ready, so the server may start taking the real blocks it covers. */
    public boolean prepared() {
        return true;
    }

    public void state(int state, int processed) {
        lastPacketTick = StructureAnimations.clientTicks();
        switch (state) {
            case StructureAnimationStatePacket.PLACING -> {
                if (placingTick < 0) placingTick = now();
            }
            case StructureAnimationStatePacket.PROGRESS -> this.processed = Math.max(this.processed, processed);
            case StructureAnimationStatePacket.BUILT -> built = Math.max(built, processed);
            case StructureAnimationStatePacket.DONE -> {
                this.processed = Integer.MAX_VALUE;
                built = Integer.MAX_VALUE;
                doneTick = now();
                if (placingTick < 0) placingTick = now();
            }
            default -> aborted = true;
        }
    }

    public float animationProgress() {
        int length = length();
        if (reversed) return 1;
        return length <= 0 || placingTick >= 0 ? 1 : Math.min(1, (float) (now() - startTick) / length);
    }

    public float buildProgress() {
        int cells = start.cells();
        float server = cells <= 0 ? 1 : Math.min(1, (float) built / cells);
        return Math.min(animationProgress(), server);
    }

    public void drop(int[] boxCells) {}

    // After DONE no more packets come, while the animation may still have long to play.
    public boolean timedOut() {
        return doneTick < 0 && StructureAnimations.clientTicks() - lastPacketTick > TIMEOUT_TICKS;
    }

    public boolean expired(Minecraft minecraft) {
        return aborted || timedOut()
            || minecraft.theWorld == null
            || minecraft.theWorld.provider.dimensionId != start.dimension();
    }

    /** Whether the task has played out and can be dropped. */
    public abstract boolean finished();

    public boolean tooSlow() {
        return false;
    }

    /** Called every client tick while the game runs and the task has not expired. */
    protected abstract void tick(Minecraft minecraft);

    /** Prepares what the task draws; called every frame, also while the task is off screen. */
    protected void frame(double age, double cameraX, double cameraY, double cameraZ) {}

    protected boolean inView(Frustrum view) {
        return boxInView(view, 1, 1, 1);
    }

    public boolean boxInView(Frustrum view, double sides, double below, double above) {
        return view.isBoxInFrustum(
            start.originX() - sides,
            start.originY() - below,
            start.originZ() - sides,
            start.originX() + start.sizeX() + sides,
            start.originY() + start.sizeY() + above,
            start.originZ() + start.sizeZ() + sides);
    }

    /** Draws the task while it is on screen; the caller has pushed the matrix and all GL attributes. */
    protected abstract void render(Minecraft minecraft, double age, float partial, double cameraX, double cameraY,
        double cameraZ);

    public float glow(double age) {
        return 0;
    }

    protected void drawGlow(double cameraX, double cameraY, double cameraZ) {}

    /** Frees display lists, meshes, sounds and anything else the task holds. */
    public abstract void release();

    // Angelica swaps in its own Tessellator while a list is open, so fetch it only after glNewList.
    public static int displayList(int mode, Consumer<Tessellator> shape) {
        int list = GL11.glGenLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        try {
            Tessellator tessellator = Tessellator.instance;
            tessellator.startDrawing(mode);
            shape.accept(tessellator);
            tessellator.draw();
        } finally {
            GL11.glEndList();
        }
        return list;
    }
}
