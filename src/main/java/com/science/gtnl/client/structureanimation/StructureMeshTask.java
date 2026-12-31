package com.science.gtnl.client.structureanimation;

import java.nio.DoubleBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.zip.DataFormatException;

import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.client.fx.world.FxBlockMesh;
import com.gtnllib.client.fx.world.FxCameraShake;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.StructureAnimationStartPacket.Start;
import com.science.gtnl.common.projector.ProjectorSimulation;
import com.science.gtnl.common.projector.ProjectorSimulationWorld;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** A build animation drawn from a private copy of the world, which gives way to the real blocks section by section. */
@SideOnly(Side.CLIENT)
public abstract class StructureMeshTask extends StructureAnimationTask {

    public static final int HANDOFF_WAIT = 2, HANDOFF_REBUILD = 6, HANDOFF_FALLBACK = 40, READY_MARGIN = 6;
    public static final double SHAKE_REACH = 48;
    public static final String SOUND = "sciencenotleisure:armory.";
    public static final Random RANDOM = new Random();
    private static final DoubleBuffer CLIP = BufferUtils.createDoubleBuffer(4);

    public final int offsetX, offsetY, offsetZ;
    public final double centerX, centerZ, radius;
    public final LongOpenHashSet handed = new LongOpenHashSet();
    public final Long2IntOpenHashMap sectionLast = new Long2IntOpenHashMap(), matchedCells = new Long2IntOpenHashMap();
    public final Long2ObjectOpenHashMap<IntArrayList> sectionCells = new Long2ObjectOpenHashMap<>();
    public final Long2LongOpenHashMap coveredAt = new Long2LongOpenHashMap(), matchedAt = new Long2LongOpenHashMap();
    public final Int2ByteOpenHashMap fronts = new Int2ByteOpenHashMap();
    public final Predicate<FxBlockMesh.Section> visible = section -> !handed
        .contains(sectionKey(section.x, section.y, section.z));
    public int[] wx, wy, wz, code, placeOrder;
    public int placedInCopy;
    public boolean laidOut, compiled;
    public ProjectorSimulationWorld copy;
    public ProjectorSimulation.Actor actor;
    private final byte[] kindLayers;
    private final List<int[]> droppedEarly = new ArrayList<>();
    private CompletableFuture<Void> layout;
    private int fillTicks, bestFill;
    private boolean placeFailed;

    protected StructureMeshTask(Start start) {
        super(start);
        offsetX = start.originX() & ~15;
        offsetY = start.originY() & ~15;
        offsetZ = start.originZ() & ~15;
        centerX = start.originX() + start.sizeX() / 2.0;
        centerZ = start.originZ() + start.sizeZ() / 2.0;
        radius = Math.hypot(start.sizeX(), start.sizeZ()) / 2 + 0.25;
        kindLayers = StructurePlaceLayers.ofKinds(start.items());
        sectionLast.defaultReturnValue(-1);
        copy = new ProjectorSimulationWorld();
        actor = new ProjectorSimulation.Actor(copy);
    }

    // Runs on a worker thread: no GL or world access, and nothing it fills may be read before laidOut is set.
    protected void layOut() {
        short[] kinds = kinds(start);
        for (int i = 0; i < start.frontCells().length; i++) fronts.put(start.frontCells()[i], start.fronts()[i]);
        int count = 0;
        for (short kind : kinds) if (kind != 0) count++;
        wx = new int[count];
        wy = new int[count];
        wz = new int[count];
        code = new int[count];
        byte[] cellLayers = new byte[count];
        int n = 0;
        for (int y = 0; y < start.sizeY(); y++)
            for (int z = 0; z < start.sizeZ(); z++) for (int x = 0; x < start.sizeX(); x++) {
                int kind = kinds[(y * start.sizeZ() + z) * start.sizeX() + x] & 0xFFFF;
                if (kind == 0) continue;
                wx[n] = start.originX() + x;
                wy[n] = start.originY() + y;
                wz[n] = start.originZ() + z;
                code[n] = kind;
                cellLayers[n] = kind < kindLayers.length ? kindLayers[kind] : StructurePlaceLayers.SOLID;
                sectionCells.computeIfAbsent(sectionOf(n), k -> new IntArrayList())
                    .add(n);
                n++;
            }
        // Must match the server's order, which puts falling blocks and fluids after everything else.
        int[] order = StructurePlaceLayers.byLayer(StructurePlaceLayers.identity(count), cellLayers);
        StructurePlaceLayers.orderFluids(order, cellLayers, wy);
        for (int k = 0; k < order.length; k++) sectionLast.put(sectionOf(order[k]), k);
    }

    private long sectionOf(int cell) {
        return sectionKey(wx[cell] - offsetX, wy[cell] - offsetY, wz[cell] - offsetZ);
    }

    public static long sectionKey(int x, int y, int z) {
        return ((long) (x >> 4) & 0x1FFFFF) << 42 | ((long) (y >> 4) & 0x1FFFFF) << 21 | ((long) (z >> 4) & 0x1FFFFF);
    }

    private static short[] kinds(Start start) {
        try {
            return StructureRevealShape.inflate(start.kinds(), start.sizeX() * start.sizeY() * start.sizeZ());
        } catch (DataFormatException failure) {
            throw new IllegalArgumentException("Projector build shape could not be read", failure);
        }
    }

    /** Advances the timeline and effects; called every client tick after the copy has grown. */
    protected abstract void animate(Minecraft minecraft, double age);

    /** Compiles more of the meshes within the frame's budget; returns whether all of them are compiled. */
    protected abstract boolean compileMeshes();

    /** Whether this section of the copy has reached its final place, so it may give way to the real blocks. */
    protected abstract boolean settled(long section);

    /** Whether effects that must finish before the task goes away are still running. */
    protected abstract boolean busy();

    protected void releaseOwn() {}

    @Override
    public void release() {
        releaseOwn();
        copy = null;
        actor = null;
    }

    @Override
    public boolean finished() {
        if (doneTick < 0 || busy()) return false;
        return !laidOut || handed.size() >= sectionLast.size() || now() - doneTick > HANDOFF_FALLBACK + HANDOFF_REBUILD;
    }

    @Override
    protected void tick(Minecraft minecraft) {
        if (layout == null) layout = CompletableFuture.runAsync(this::layOut);
        if (!laidOut && layout.isDone()) takeLayout();
        if (laidOut) buildCopy();
        animate(minecraft, age(0));
        if (laidOut) handoff(minecraft.theWorld);
    }

    // join() makes what the worker filled visible here and throws what went wrong there.
    private void takeLayout() {
        layout.join();
        laidOut = true;
        for (int[] cells : droppedEarly) drop(cells);
        droppedEarly.clear();
    }

    @Override
    protected void frame(double age, double cameraX, double cameraY, double cameraZ) {
        if (laidOut && !compiled) compiled = compileMeshes();
    }

    // The first ticks run cold, so judge by the fastest one and only after a fifth of the time has gone.
    @Override
    public boolean tooSlow() {
        if (compiled || start.elapsed() >= length() - 2 * READY_MARGIN) return false;
        if (placingTick >= 0) return true;
        double left = length() - READY_MARGIN - age(0);
        if (!laidOut) return left <= 0;
        return fillTicks * 4 >= left && (double) (code.length - placedInCopy) / Math.max(1, bestFill) > left;
    }

    @Override
    public void drop(int[] boxCells) {
        if (!laidOut) {
            droppedEarly.add(boxCells);
            return;
        }
        LongOpenHashSet dropped = new LongOpenHashSet(boxCells.length);
        for (int boxCell : boxCells) dropped.add(boxCell);
        for (Long2ObjectOpenHashMap.Entry<IntArrayList> entry : sectionCells.long2ObjectEntrySet()) {
            IntArrayList cells = entry.getValue();
            int kept = 0;
            for (int c = 0; c < cells.size(); c++) {
                int i = cells.getInt(c);
                long boxCell = ((long) (wy[i] - start.originY()) * start.sizeZ() + (wz[i] - start.originZ()))
                    * start.sizeX() + (wx[i] - start.originX());
                if (!dropped.contains(boxCell)) cells.set(kept++, i);
            }
            if (kept == cells.size()) continue;
            cells.size(kept);
            matchedCells.put(entry.getLongKey(), 0);
        }
    }

    public FxBlockMesh mesh(int[] cells) {
        int[] xs = new int[cells.length], ys = new int[cells.length], zs = new int[cells.length];
        for (int c = 0; c < cells.length; c++) {
            int i = cells[c];
            xs[c] = wx[i] - offsetX;
            ys[c] = wy[i] - offsetY;
            zs[c] = wz[i] - offsetZ;
        }
        FxBlockMesh mesh = new FxBlockMesh();
        mesh.prepare(mesh, copy, xs, ys, zs);
        return mesh;
    }

    public static void cutOrSeal(boolean landed, boolean keepAbove, double planeY) {
        if (landed) seal();
        else cut(keepAbove, planeY);
    }

    public static void cut(boolean keepAbove, double planeY) {
        double side = keepAbove ? 1 : -1;
        CLIP.clear();
        CLIP.put(0)
            .put(side)
            .put(0)
            .put(-side * planeY)
            .flip();
        GL11.glClipPlane(GL11.GL_CLIP_PLANE0, CLIP);
        GL11.glEnable(GL11.GL_CLIP_PLANE0);
    }

    public static void seal() {
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(-1, -1);
    }

    public static void uncut() {
        GL11.glDisable(GL11.GL_CLIP_PLANE0);
        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
    }

    private void buildCopy() {
        if (placedInCopy >= code.length || StructureAnimations.placeBudget() <= 0) return;
        int before = placedInCopy;
        ProjectorSimulation.locked(this::fillCopy);
        fillTicks++;
        bestFill = Math.max(bestFill, placedInCopy - before);
    }

    private void fillCopy() {
        long began = System.nanoTime(), deadline = began + StructureAnimations.placeBudget();
        while (placedInCopy < code.length && System.nanoTime() < deadline) {
            placeCell(placeOrder == null ? placedInCopy : placeOrder[placedInCopy]);
            placedInCopy++;
        }
        StructureAnimations.spendPlacing(System.nanoTime() - began);
    }

    private void placeCell(int i) {
        int kind = code[i] - 1;
        if (kind < 0 || kind >= start.items().length) return;
        if (!(Item.getItemById(start.items()[kind]) instanceof ItemBlock item)) return;
        int x = wx[i] - offsetX, y = wy[i] - offsetY, z = wz[i] - offsetZ;
        ItemStack stack = new ItemStack(item, 1, start.damages()[kind]);
        try {
            item.placeBlockAt(
                stack,
                actor,
                copy,
                x,
                y,
                z,
                ForgeDirection.UP.ordinal(),
                0.5f,
                0.5f,
                0.5f,
                item.getMetadata(stack.getItemDamage()));
            if (copy.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile) face(tile, i);
        } catch (RuntimeException | LinkageError failure) {
            if (!placeFailed) ScienceNotLeisure.LOG
                .warn("Could not place {} into the copy of projector build {}", item, start.job(), failure);
            placeFailed = true;
        }
    }

    private void face(IGregTechTileEntity tile, int i) {
        if (wx[i] == start.controllerX() && wy[i] == start.controllerY() && wz[i] == start.controllerZ()) {
            ExtendedFacing facing = ExtendedFacing.byIndex(start.facing());
            tile.setFrontFacing(facing.getDirection());
            if (tile.getMetaTileEntity() instanceof IAlignment alignment) alignment.setExtendedFacing(facing);
            return;
        }
        int cell = ((wy[i] - start.originY()) * start.sizeZ() + (wz[i] - start.originZ())) * start.sizeX()
            + (wx[i] - start.originX());
        if (fronts.containsKey(cell)) tile.setFrontFacing(ForgeDirection.getOrientation(fronts.get(cell)));
    }

    // The server places the controller and retried cells last, so the fallback may only count from DONE.
    private void handoff(World world) {
        if (world == null) return;
        for (Long2IntOpenHashMap.Entry entry : sectionLast.long2IntEntrySet()) {
            long section = entry.getLongKey();
            if (handed.contains(section) || processed <= entry.getIntValue() || !settled(section)) continue;
            long covered = coveredAt.containsKey(section) ? coveredAt.get(section) : now();
            coveredAt.put(section, covered);
            if (now() - covered < HANDOFF_WAIT) continue;
            if (!matchedAt.containsKey(section) && sectionMatches(world, section)) matchedAt.put(section, now());
            boolean rebuilt = matchedAt.containsKey(section) && now() - matchedAt.get(section) >= HANDOFF_REBUILD;
            if (rebuilt || doneTick >= 0 && now() - Math.max(covered, doneTick) >= HANDOFF_FALLBACK)
                handed.add(section);
        }
    }

    private boolean sectionMatches(World world, long section) {
        IntArrayList cells = sectionCells.get(section);
        if (cells == null) return true;
        for (int c = matchedCells.get(section); c < cells.size(); c++) {
            int i = cells.getInt(c);
            int kind = code[i] - 1;
            if (kind < 0 || kind >= start.items().length) continue;
            if (!(Item.getItemById(start.items()[kind]) instanceof ItemBlock item)) continue;
            if (world.getBlock(wx[i], wy[i], wz[i]) != item.field_150939_a) {
                matchedCells.put(section, c);
                return false;
            }
        }
        return true;
    }

    public void sound(double x, double y, double z, String name, float volume, float pitch) {
        play(x, y, z, name, volume * (float) Math.max(1, radius / 16), pitch);
    }

    public void play(double x, double y, double z, String name, float volume, float pitch) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.theWorld == null) return;
        minecraft.theWorld.playSound(x, y, z, name, volume, pitch, false);
    }

    public void shake(FxCameraShake.Source source, float strength, float rumble) {
        float falloff = shakeFalloff();
        if (falloff <= 0) return;
        source.kick(strength * falloff);
        source.rumble(strength * falloff * rumble);
    }

    public float shakeFalloff() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer == null || !ClientConfig.structureLandingShake) return 0;
        double dx = gap(minecraft.thePlayer.posX, start.originX(), start.originX() + start.sizeX());
        double dy = gap(minecraft.thePlayer.posY, start.originY(), start.originY() + start.sizeY());
        double dz = gap(minecraft.thePlayer.posZ, start.originZ(), start.originZ() + start.sizeZ());
        return (float) Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy + dz * dz) / (radius + SHAKE_REACH));
    }

    public static double gap(double value, double min, double max) {
        return value < min ? min - value : value > max ? value - max : 0;
    }

    public static int particles(int desired) {
        int setting = Minecraft.getMinecraft().gameSettings.particleSetting;
        return Math.max(1, desired / (setting == 2 ? 8 : setting == 1 ? 2 : 1));
    }
}
