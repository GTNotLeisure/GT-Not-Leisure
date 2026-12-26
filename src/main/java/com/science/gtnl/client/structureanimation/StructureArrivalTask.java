package com.science.gtnl.client.structureanimation;

import com.gtnllib.client.fx.world.FxBlockMesh;
import com.gtnllib.client.fx.world.FxVoxelOutline;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** A build animation that brings the whole machine to its place at one moment. */
@SideOnly(Side.CLIENT)
public abstract class StructureArrivalTask extends StructureMeshTask {

    public static final int OUTLINE_CELL_LIMIT = 20_000;
    // The clock of a viewer who comes late starts below zero, so no tick below zero can stand for "not yet".
    public static final long NEVER = Long.MIN_VALUE;

    public final int tailTicks;
    public long arrivedTick = NEVER;
    public double lastAge;
    public FxBlockMesh mesh;

    protected StructureArrivalTask(Start start, int tailTicks) {
        super(start);
        this.tailTicks = tailTicks;
        if (start.elapsed() >= length()) arrivedTick = startTick + length();
    }

    @Override
    protected void layOut() {
        super.layOut();
        mesh = mesh(StructurePlaceLayers.identity(code.length));
    }

    // Mesh cells are listed in placement order, so a part may be compiled once its last cell is in the copy.
    @Override
    protected boolean compileMeshes() {
        return mesh.compile(
            StructureAnimations.compileBudget(),
            section -> section.cells.getInt(section.cells.size() - 1) < placedInCopy);
    }

    @Override
    protected void frame(double age, double cameraX, double cameraY, double cameraZ) {
        lastAge = age;
        super.frame(age, cameraX, cameraY, cameraZ);
    }

    @Override
    protected void releaseOwn() {
        if (laidOut) mesh.release();
    }

    @Override
    protected boolean settled(long section) {
        return arrived();
    }

    @Override
    protected boolean busy() {
        return !arrived() || now() - arrivedTick < tailTicks;
    }

    public boolean arrived() {
        return arrivedTick != NEVER;
    }

    public double sinceArrival(double age) {
        return age - (arrivedTick - startTick);
    }

    public double progress(double age, double from, double ticks) {
        return hurried(age, Math.max(0, Math.min(1, (age - from) / ticks)));
    }

    public double hurried(double age, double progress) {
        return placingTick < 0 ? progress : Math.max(progress, Math.min(1, (age - (placingTick - startTick)) / 2));
    }

    public void drawSolid() {
        FxBlockMesh.solidState();
        mesh.draw(visible);
    }

    public void flash(double age, double ticks, float strength) {
        if (!arrived()) return;
        float flash = 1 - (float) (sinceArrival(age) / ticks);
        if (flash > 0) mesh.drawFlash(flash * strength, visible);
    }

    public float[] outline() {
        if (code.length > OUTLINE_CELL_LIMIT) return null;
        LongOpenHashSet cells = new LongOpenHashSet(code.length);
        for (int i = 0; i < code.length; i++)
            cells.add(FxVoxelOutline.pack(wx[i] - offsetX, wy[i] - offsetY, wz[i] - offsetZ));
        return FxVoxelOutline.mergedLines(cells);
    }
}
