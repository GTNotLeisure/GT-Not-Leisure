package com.science.gtnl.common.render.tile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.client.shader.ShaderEffect;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.machine.multiblock.EpsilonBECEntanglementCluster;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

@SideOnly(Side.CLIENT)
public class EpsilonBECEntanglementClusterRenderer {

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float CORE_Z = 9.5f;
    private static final float TAIL_Z = 32.2f;
    private static final int HELIX_SEGMENTS = 96;
    private static final int ARC_SEGMENTS = 36;
    private static final int TUBE_SIDES = 12;
    private static final int SPARK_SIDES = 8;
    private static final int SPHERE_STACKS = 8;
    private static final int SPHERE_SLICES = 12;
    private static final int PARTICLE_COUNT = 128;

    private static final FloatBuffer BASIS_BUFFER = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer();

    private static final ShaderEffect FILAMENT_SHADER = new ShaderEffect(
        new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "shaders/bec/entanglement_filament.vert.glsl"),
        new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "shaders/bec/entanglement_filament.frag.glsl")) {};

    private record Vec3f(float x, float y, float z) {}

    private record Frame(Vec3f pos, Vec3f side, Vec3f up, float u) {}

    private record FluxSpec(Vec3f p0, Vec3f p1, Vec3f p2, Vec3f p3) {

        Vec3f sample(float u) {
            float inv = 1.0f - u;
            float b0 = inv * inv * inv;
            float b1 = 3.0f * inv * inv * u;
            float b2 = 3.0f * inv * u * u;
            float b3 = u * u * u;
            return new Vec3f(
                b0 * p0.x + b1 * p1.x + b2 * p2.x + b3 * p3.x,
                b0 * p0.y + b1 * p1.y + b2 * p2.y + b3 * p3.y,
                b0 * p0.z + b1 * p1.z + b2 * p2.z + b3 * p3.z);
        }
    }

    private static final Vec3f CORE = new Vec3f(0.0f, 0.0f, CORE_Z);
    private static final Vec3f[] SATELLITES = { new Vec3f(0.0f, 9.0f, CORE_Z), new Vec3f(0.0f, -9.0f, CORE_Z),
        new Vec3f(-9.0f, 0.0f, CORE_Z), new Vec3f(9.0f, 0.0f, CORE_Z) };

    // 4 Satellite -> Core magnetic dipole arches + 4 Satellite -> Satellite ring-hugging magnetic arcs
    private static final FluxSpec[] FLUX_SPECS = {
        new FluxSpec(SATELLITES[0], new Vec3f(2.2f, 7.2f, 5.5f), new Vec3f(-1.5f, 3.2f, 6.2f), CORE),
        new FluxSpec(SATELLITES[1], new Vec3f(-2.2f, -7.2f, 5.5f), new Vec3f(1.5f, -3.2f, 6.2f), CORE),
        new FluxSpec(SATELLITES[2], new Vec3f(-7.2f, 2.2f, 13.5f), new Vec3f(-3.2f, -1.5f, 12.8f), CORE),
        new FluxSpec(SATELLITES[3], new Vec3f(7.2f, -2.2f, 13.5f), new Vec3f(3.2f, 1.5f, 12.8f), CORE),
        new FluxSpec(SATELLITES[0], new Vec3f(-5.2f, 8.2f, 7.2f), new Vec3f(-8.2f, 5.2f, 11.8f), SATELLITES[2]),
        new FluxSpec(SATELLITES[2], new Vec3f(-8.2f, -5.2f, 7.2f), new Vec3f(-5.2f, -8.2f, 11.8f), SATELLITES[1]),
        new FluxSpec(SATELLITES[1], new Vec3f(5.2f, -8.2f, 7.2f), new Vec3f(8.2f, -5.2f, 11.8f), SATELLITES[3]),
        new FluxSpec(SATELLITES[3], new Vec3f(8.2f, 5.2f, 7.2f), new Vec3f(5.2f, 8.2f, 11.8f), SATELLITES[0]) };

    // Precomputed sin/cos tables and static curve frames so higher polygon counts cost almost zero CPU per frame
    private static final float[] COS_TUBE = new float[TUBE_SIDES];
    private static final float[] SIN_TUBE = new float[TUBE_SIDES];
    private static final float[] COS_SPARK = new float[SPARK_SIDES];
    private static final float[] SIN_SPARK = new float[SPARK_SIDES];
    private static final Frame[][] PRECOMPUTED_FLUX_FRAMES = new Frame[FLUX_SPECS.length][];
    private static final float[] UNIT_SPHERE_QUADS = new float[SPHERE_STACKS * SPHERE_SLICES * 12];

    static {
        for (int s = 0; s < TUBE_SIDES; s++) {
            float ang = s * TWO_PI / TUBE_SIDES;
            COS_TUBE[s] = (float) Math.cos(ang);
            SIN_TUBE[s] = (float) Math.sin(ang);
        }
        for (int s = 0; s < SPARK_SIDES; s++) {
            float ang = s * TWO_PI / SPARK_SIDES;
            COS_SPARK[s] = (float) Math.cos(ang);
            SIN_SPARK[s] = (float) Math.sin(ang);
        }
        for (int i = 0; i < FLUX_SPECS.length; i++) {
            Vec3f[] pts = new Vec3f[ARC_SEGMENTS + 1];
            for (int s = 0; s <= ARC_SEGMENTS; s++) {
                pts[s] = FLUX_SPECS[i].sample(s / (float) ARC_SEGMENTS);
            }
            PRECOMPUTED_FLUX_FRAMES[i] = buildFrames(pts);
        }
        int idx = 0;
        for (int i = 0; i < SPHERE_STACKS; i++) {
            double lat0 = Math.PI * (-0.5 + (double) i / SPHERE_STACKS);
            double lat1 = Math.PI * (-0.5 + (double) (i + 1) / SPHERE_STACKS);
            float y0 = (float) Math.sin(lat0);
            float r0 = (float) Math.cos(lat0);
            float y1 = (float) Math.sin(lat1);
            float r1 = (float) Math.cos(lat1);
            for (int j = 0; j < SPHERE_SLICES; j++) {
                double lon0 = TWO_PI * j / SPHERE_SLICES;
                double lon1 = TWO_PI * (j + 1) / SPHERE_SLICES;
                float c0 = (float) Math.cos(lon0);
                float s0 = (float) Math.sin(lon0);
                float c1 = (float) Math.cos(lon1);
                float s1 = (float) Math.sin(lon1);
                UNIT_SPHERE_QUADS[idx++] = c0 * r0;
                UNIT_SPHERE_QUADS[idx++] = y0;
                UNIT_SPHERE_QUADS[idx++] = s0 * r0;
                UNIT_SPHERE_QUADS[idx++] = c1 * r0;
                UNIT_SPHERE_QUADS[idx++] = y0;
                UNIT_SPHERE_QUADS[idx++] = s1 * r0;
                UNIT_SPHERE_QUADS[idx++] = c1 * r1;
                UNIT_SPHERE_QUADS[idx++] = y1;
                UNIT_SPHERE_QUADS[idx++] = s1 * r1;
                UNIT_SPHERE_QUADS[idx++] = c0 * r1;
                UNIT_SPHERE_QUADS[idx++] = y1;
                UNIT_SPHERE_QUADS[idx++] = s0 * r1;
            }
        }
    }

    private EpsilonBECEntanglementClusterRenderer() {}

    public static void renderTileEntityAt(EpsilonBECEntanglementCluster machine, double x, double y, double z,
        float partialTicks) {
        IGregTechTileEntity tile = machine.getBaseMetaTileEntity();
        if (tile == null || tile.getWorld() == null) return;

        int activeWorkers = machine.getClientActiveWorkers();
        float load = activeWorkers / (float) EpsilonBECEntanglementCluster.WORKERS;
        float time = (float) (((tile.getWorld()
            .getTotalWorldTime() % 240000L) + partialTicks) * 0.05);
        int seed = tile.getXCoord() * 73856093 ^ tile.getYCoord() * 19349663 ^ tile.getZCoord() * 83492791;

        float lastBrightnessX = OpenGlHelper.lastBrightnessX;
        float lastBrightnessY = OpenGlHelper.lastBrightnessY;

        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_LIGHTING_BIT);
        GL11.glPushMatrix();

        GL11.glTranslated(x + 0.5, y + 0.5, z + 0.5);
        applyBasisMatrix(machine.getExtendedFacing());

        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glDepthMask(false);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0f, 240.0f);

        // 1. Shader-driven Double-Helix BEC Superfluid Vortex + 8 Curved Magnetic-Flux Plasma Filaments
        boolean shaderActive = FILAMENT_SHADER.begin();
        try {
            if (shaderActive) {
                FILAMENT_SHADER.uniform1f("time", time);
                FILAMENT_SHADER.uniform1f("load", load);
            }
            float helixAlpha = 0.25f + 0.65f * load;
            renderDoubleHelix(time, load, helixAlpha);

            if (activeWorkers > 0) {
                int count = Math.min(activeWorkers, FLUX_SPECS.length);
                float arcAlpha = 0.35f + 0.60f * load;
                Tessellator tess = Tessellator.instance;

                // Batch all outer plasma sheaths into 1 draw call
                tess.startDrawingQuads();
                tess.setColorRGBA_F(0.25f, 0.85f, 1.0f, arcAlpha * 0.65f);
                for (int i = 0; i < count; i++) {
                    emitTubeQuads(tess, PRECOMPUTED_FLUX_FRAMES[i], 0.22f, COS_TUBE, SIN_TUBE);
                }
                tess.draw();

                // Batch all inner bright filaments into 1 draw call
                tess.startDrawingQuads();
                tess.setColorRGBA_F(0.85f, 0.96f, 1.0f, arcAlpha);
                for (int i = 0; i < count; i++) {
                    emitTubeQuads(tess, PRECOMPUTED_FLUX_FRAMES[i], 0.075f, COS_TUBE, SIN_TUBE);
                }
                tess.draw();
            }
        } finally {
            if (shaderActive) {
                FILAMENT_SHADER.end();
            }
        }

        // 2. Smooth UV-sphere energy knots + intermittent branching dendritic arcs + accretion particle stream
        if (activeWorkers > 0) {
            int count = Math.min(activeWorkers, FLUX_SPECS.length);
            Tessellator tess = Tessellator.instance;

            // Batch all traveling energy knot spheres into 1 draw call
            tess.startDrawingQuads();
            tess.setColorRGBA_F(0.88f, 0.97f, 1.0f, 0.92f);
            for (int i = 0; i < count; i++) {
                float u = fract(time * (0.45f + load * 0.75f) + i * 0.37f);
                Vec3f knot = FLUX_SPECS[i].sample(u);
                float pulse = (0.24f + 0.14f * (float) Math.sin(time * 9.0 + i * 1.7)) * (0.7f + 0.5f * load);
                emitSphereQuads(tess, knot.x, knot.y, knot.z, pulse);
            }
            tess.draw();

            for (int i = 0; i < count; i++) {
                renderIntermittentDendriticBurst(FLUX_SPECS[i], time, load, seed ^ (i * 0x9E3779B9));
            }
            renderAccretionParticles(time, load);
        }

        GL11.glPopMatrix();
        GL11.glPopAttrib();
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lastBrightnessX, lastBrightnessY);
    }

    private static void applyBasisMatrix(ExtendedFacing facing) {
        ForgeDirection right = facing.getRelativeRightInWorld();
        ForgeDirection up = facing.getRelativeUpInWorld();
        ForgeDirection back = facing.getRelativeBackInWorld();

        BASIS_BUFFER.clear();
        BASIS_BUFFER.put(right.offsetX)
            .put(right.offsetY)
            .put(right.offsetZ)
            .put(0.0f);
        BASIS_BUFFER.put(up.offsetX)
            .put(up.offsetY)
            .put(up.offsetZ)
            .put(0.0f);
        BASIS_BUFFER.put(back.offsetX)
            .put(back.offsetY)
            .put(back.offsetZ)
            .put(0.0f);
        BASIS_BUFFER.put(0.0f)
            .put(0.0f)
            .put(0.0f)
            .put(1.0f);
        BASIS_BUFFER.flip();
        GL11.glMultMatrix(BASIS_BUFFER);
    }

    private static void renderDoubleHelix(float time, float load, float alpha) {
        float spin = time * (0.8f + load * 2.6f);
        Frame[][] strands = new Frame[2][];
        for (int strand = 0; strand < 2; strand++) {
            float phase = strand == 0 ? 0.0f : (float) Math.PI;
            Vec3f[] pts = new Vec3f[HELIX_SEGMENTS + 1];
            for (int i = 0; i <= HELIX_SEGMENTS; i++) {
                float t = i / (float) HELIX_SEGMENTS;
                float lz = 2.0f + t * (TAIL_Z - 2.0f);
                float p = 7.5f / 33.0f;
                float rEnv = t <= p ? 0.9f + 2.3f * (float) Math.sin((t / p) * Math.PI * 0.5)
                    : 0.35f + 2.85f * (float) Math.pow(1.0 - (t - p) / (1.0 - p), 1.2);
                float ang = t * TWO_PI * 4.0f + phase + spin;
                pts[i] = new Vec3f((float) Math.cos(ang) * rEnv, (float) Math.sin(ang) * rEnv, lz);
            }
            strands[strand] = buildFrames(pts);
        }
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        tess.setColorRGBA_F(0.15f, 0.85f, 1.0f, alpha * 0.72f);
        emitTubeQuads(tess, strands[0], 0.21f, COS_TUBE, SIN_TUBE);
        emitTubeQuads(tess, strands[1], 0.21f, COS_TUBE, SIN_TUBE);
        tess.draw();

        tess.startDrawingQuads();
        tess.setColorRGBA_F(0.85f, 0.96f, 1.0f, alpha);
        emitTubeQuads(tess, strands[0], 0.08f, COS_TUBE, SIN_TUBE);
        emitTubeQuads(tess, strands[1], 0.08f, COS_TUBE, SIN_TUBE);
        tess.draw();
    }

    private static Frame[] buildFrames(Vec3f[] pts) {
        int n = pts.length - 1;
        Frame[] frames = new Frame[pts.length];
        for (int i = 0; i <= n; i++) {
            Vec3f tangent;
            if (i == 0) tangent = sub(pts[1], pts[0]);
            else if (i == n) tangent = sub(pts[n], pts[n - 1]);
            else tangent = sub(pts[i + 1], pts[i - 1]);
            tangent = normalize(tangent);

            Vec3f ref = Math.abs(tangent.y) < 0.9f ? new Vec3f(0.0f, 1.0f, 0.0f) : new Vec3f(1.0f, 0.0f, 0.0f);
            Vec3f side = normalize(cross(tangent, ref));
            Vec3f up = normalize(cross(side, tangent));
            frames[i] = new Frame(pts[i], side, up, i / (float) n);
        }
        return frames;
    }

    private static void emitTubeQuads(Tessellator tess, Frame[] frames, float radius, float[] cosTab, float[] sinTab) {
        int sides = cosTab.length;
        float invSides = 1.0f / sides;
        for (int i = 1; i < frames.length; i++) {
            Frame f0 = frames[i - 1];
            Frame f1 = frames[i];
            Vec3f p0 = f0.pos, s0 = f0.side, u0v = f0.up;
            Vec3f p1 = f1.pos, s1 = f1.side, u1v = f1.up;
            float u0 = f0.u, u1 = f1.u;

            for (int s = 0; s < sides; s++) {
                int sNext = (s + 1) == sides ? 0 : s + 1;
                float cA = cosTab[s] * radius, sA = sinTab[s] * radius;
                float cB = cosTab[sNext] * radius, sB = sinTab[sNext] * radius;
                float v0 = s * invSides, v1 = (s + 1) * invSides;

                tess.addVertexWithUV(
                    p0.x + s0.x * cA + u0v.x * sA,
                    p0.y + s0.y * cA + u0v.y * sA,
                    p0.z + s0.z * cA + u0v.z * sA,
                    u0,
                    v0);
                tess.addVertexWithUV(
                    p0.x + s0.x * cB + u0v.x * sB,
                    p0.y + s0.y * cB + u0v.y * sB,
                    p0.z + s0.z * cB + u0v.z * sB,
                    u0,
                    v1);
                tess.addVertexWithUV(
                    p1.x + s1.x * cB + u1v.x * sB,
                    p1.y + s1.y * cB + u1v.y * sB,
                    p1.z + s1.z * cB + u1v.z * sB,
                    u1,
                    v1);
                tess.addVertexWithUV(
                    p1.x + s1.x * cA + u1v.x * sA,
                    p1.y + s1.y * cA + u1v.y * sA,
                    p1.z + s1.z * cA + u1v.z * sA,
                    u1,
                    v0);
            }
        }
    }

    private static void emitSphereQuads(Tessellator tess, float cx, float cy, float cz, float radius) {
        for (int i = 0; i < UNIT_SPHERE_QUADS.length; i += 3) {
            tess.addVertex(
                cx + UNIT_SPHERE_QUADS[i] * radius,
                cy + UNIT_SPHERE_QUADS[i + 1] * radius,
                cz + UNIT_SPHERE_QUADS[i + 2] * radius);
        }
    }

    private static void renderIntermittentDendriticBurst(FluxSpec spec, float time, float load, int seed) {
        float period = 2.4f - load * 1.0f;
        float cycle = time / period + hash01(seed) * 3.0f;
        int burstId = (int) Math.floor(cycle);
        float phase = cycle - burstId;
        if (phase > 0.28f) return;

        float life = 1.0f - (phase / 0.28f);
        float alpha = life * life * (0.45f + 0.50f * load);
        int bSeed = seed ^ (burstId * 0x27D4EB2D);

        int segs = 12;
        Vec3f[] mainPts = new Vec3f[segs + 1];
        float ampScale = 0.55f * (0.7f + 0.5f * load);
        for (int s = 0; s <= segs; s++) {
            float u = s / (float) segs;
            Vec3f base = spec.sample(u);
            if (s == 0 || s == segs) {
                mainPts[s] = base;
            } else {
                float amp = (float) Math.sin(u * Math.PI) * ampScale;
                mainPts[s] = new Vec3f(
                    base.x + (hash01(bSeed + s * 17) - 0.5f) * amp,
                    base.y + (hash01(bSeed + s * 31) - 0.5f) * amp,
                    base.z + (hash01(bSeed + s * 53) - 0.5f) * amp);
            }
        }
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        tess.setColorRGBA_F(0.88f, 0.97f, 1.0f, alpha);
        emitTubeQuads(tess, buildFrames(mainPts), 0.055f, COS_SPARK, SIN_SPARK);
        tess.draw();

        // 2 natural dendritic side forks
        tess.startDrawingQuads();
        tess.setColorRGBA_F(0.65f, 0.93f, 1.0f, alpha * 0.82f);
        for (int f = 0; f < 2; f++) {
            int startIdx = 3 + (int) (hash01(bSeed + f * 97) * 5.0f);
            Vec3f origin = mainPts[Math.min(segs - 1, startIdx)];
            Vec3f dir = normalize(
                new Vec3f(
                    hash01(bSeed + f * 131 + 1) - 0.5f,
                    hash01(bSeed + f * 131 + 2) - 0.5f,
                    hash01(bSeed + f * 131 + 3) - 0.5f));
            Vec3f[] fork = new Vec3f[5];
            fork[0] = origin;
            Vec3f cur = origin;
            for (int k = 1; k < fork.length; k++) {
                cur = new Vec3f(
                    cur.x + dir.x * 0.62f + (hash01(bSeed + f * 211 + k * 7) - 0.5f) * 0.42f,
                    cur.y + dir.y * 0.62f + (hash01(bSeed + f * 211 + k * 13) - 0.5f) * 0.42f,
                    cur.z + dir.z * 0.62f + (hash01(bSeed + f * 211 + k * 29) - 0.5f) * 0.42f);
                fork[k] = cur;
            }
            emitTubeQuads(tess, buildFrames(fork), 0.03f, COS_SPARK, SIN_SPARK);
        }
        tess.draw();
    }

    private static void renderAccretionParticles(float time, float load) {
        float speedScale = 0.25f + load * 1.55f;
        float alpha = 0.35f + 0.50f * load;
        Tessellator tess = Tessellator.instance;
        tess.startDrawing(GL11.GL_TRIANGLES);
        tess.setColorRGBA_F(0.48f, 0.88f, 1.0f, alpha);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float speed = 0.16f + hash01(i * 19 + 3) * 0.24f;
            float t = fract(hash01(i * 37 + 11) + time * speed * speedScale);
            float ang0 = hash01(i * 53 + 7) * TWO_PI;
            float px, py, pz;
            if (i % 5 == 0) {
                Vec3f sat = SATELLITES[i % 4];
                float swirl = (1.0f - t) * 0.35f;
                float a = ang0 + time * 5.0f;
                px = sat.x + (CORE.x - sat.x) * t + (float) Math.cos(a) * swirl;
                py = sat.y + (CORE.y - sat.y) * t + (float) Math.sin(a) * swirl;
                pz = sat.z + (CORE.z - sat.z) * t;
            } else {
                float rFactor = 0.25f + hash01(i * 71 + 17) * 0.75f;
                float env = (float) Math.sin(t * Math.PI) * 3.5f * rFactor;
                float a = ang0 + t * 9.0f + time * (1.2f + load * 3.0f);
                px = (float) Math.cos(a) * env;
                py = (float) Math.sin(a) * env;
                pz = 1.5f + t * (TAIL_Z - 1.5f);
            }
            emitOctahedron(tess, px, py, pz, 0.12f);
        }
        tess.draw();
    }

    private static void emitOctahedron(Tessellator tess, float cx, float cy, float cz, float s) {
        tri(tess, cx, cy + s, cz, cx + s, cy, cz, cx, cy, cz + s);
        tri(tess, cx, cy + s, cz, cx, cy, cz + s, cx - s, cy, cz);
        tri(tess, cx, cy + s, cz, cx - s, cy, cz, cx, cy, cz - s);
        tri(tess, cx, cy + s, cz, cx, cy, cz - s, cx + s, cy, cz);
        tri(tess, cx, cy - s, cz, cx, cy, cz + s, cx + s, cy, cz);
        tri(tess, cx, cy - s, cz, cx - s, cy, cz, cx, cy, cz + s);
        tri(tess, cx, cy - s, cz, cx, cy, cz - s, cx - s, cy, cz);
        tri(tess, cx, cy - s, cz, cx + s, cy, cz, cx, cy, cz - s);
    }

    private static void tri(Tessellator tess, float x1, float y1, float z1, float x2, float y2, float z2, float x3,
        float y3, float z3) {
        tess.addVertex(x1, y1, z1);
        tess.addVertex(x2, y2, z2);
        tess.addVertex(x3, y3, z3);
    }

    private static Vec3f sub(Vec3f a, Vec3f b) {
        return new Vec3f(a.x - b.x, a.y - b.y, a.z - b.z);
    }

    private static Vec3f cross(Vec3f a, Vec3f b) {
        return new Vec3f(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x);
    }

    private static Vec3f normalize(Vec3f v) {
        float len = (float) Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
        if (len < 1e-5f) return new Vec3f(0.0f, 0.0f, 1.0f);
        return new Vec3f(v.x / len, v.y / len, v.z / len);
    }

    private static float fract(float v) {
        return v - (float) Math.floor(v);
    }

    private static float hash01(int n) {
        n = (n << 13) ^ n;
        int m = (n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff;
        return m / 2147483647.0f;
    }
}
