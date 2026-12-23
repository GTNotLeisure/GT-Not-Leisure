package com.science.gtnl.common.render.tile;

import java.nio.FloatBuffer;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import com.gtnllib.client.fx.world.SpoceEffect;
import com.gtnllib.client.shader.ShaderEffect;
import com.gtnllib.utils.Vec3d;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.SigmaCamera;
import com.science.gtnl.client.SigmaTrackInput;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaBECFabryPerotResonator;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaStructure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class SigmaBECFabryPerotResonatorRenderer {

    private static final SpoceEffect SHELL = new SpoceEffect().speed(0.13f)
        .layer(26, 0x49efff, 0.32f)
        .layer(27, 0x937aff, 0.23f, false, -0.65f);
    private static final ShaderEffect PROJECTOR = new ShaderEffect(
        new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "shaders/bec/sigma_projection.vert.glsl"),
        new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, "shaders/bec/sigma_projection.frag.glsl"));
    private static final FloatBuffer BASIS = BufferUtils.createFloatBuffer(16);
    private static final Vec3d CORE = new Vec3d(0.48, 0.48, 0.48);
    private static final Vec3d BEAD = new Vec3d(0.14, 0.14, 0.14);
    private static final int[] FACES = { 0, 1, 3, 2, 4, 5, 7, 6, 0, 1, 5, 4, 2, 3, 7, 6, 0, 2, 6, 4, 1, 3, 7, 5 };
    private static final double[] SIN = new double[65];
    private static final double[] COS = new double[65];

    static {
        for (int i = 0; i <= 64; i++) {
            SIN[i] = Math.sin(i * Math.PI / 32);
            COS[i] = Math.cos(i * Math.PI / 32);
        }
    }

    private static void column(ForgeDirection d) {
        BASIS.put(d.offsetX)
            .put(d.offsetY)
            .put(d.offsetZ)
            .put(0);
    }

    public static void render(SigmaBECFabryPerotResonator machine, double x, double y, double z, float partial) {
        var world = machine.getBaseMetaTileEntity()
            .getWorld();
        var facing = machine.getExtendedFacing();
        float time = (world.getTotalWorldTime() % 240000 + partial) / 20f;
        float oldX = OpenGlHelper.lastBrightnessX, oldY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_LINE_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(x + 0.5, y + 0.5, z + 0.5);
            BASIS.clear();
            column(facing.getRelativeRightInWorld());
            column(facing.getRelativeUpInWorld());
            column(facing.getRelativeBackInWorld());
            BASIS.put(0)
                .put(0)
                .put(0)
                .put(1)
                .flip();
            GL11.glMultMatrix(BASIS);
            GL11.glTranslated(0, SigmaStructure.UP, SigmaStructure.BACK);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDepthMask(false);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            project(time);
            SHELL.renderAt(world, 0, 0, 0, partial);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            Vec3d eye = Vec3d
                .of(ActiveRenderInfo.projectViewFromEntity(Minecraft.getMinecraft().renderViewEntity, partial));
            double distance = eye.distanceToSqr(SigmaCalibration.origin(machine.getBaseMetaTileEntity(), facing));
            if (distance <= 27 * 27) {
                GL11.glDepthMask(true);
                drawTrack(machine, time);
            } else {
                MengerCore.render(time, distance > 96 * 96);
            }
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void project(float time) {
        boolean shader = PROJECTOR.begin();
        try {
            if (shader) PROJECTOR.uniform1f("time", time);
            Tessellator t = Tessellator.instance;
            t.startDrawing(GL11.GL_QUAD_STRIP);
            t.setColorRGBA(60, 200, 255, 32);
            for (int i = 0; i <= 64; i++) {
                t.addVertexWithUV(2.5 * COS[i], 3.5 - SigmaStructure.UP, 2.5 * SIN[i], i / 64.0, 0);
                t.addVertexWithUV(18 * COS[i], -15, 18 * SIN[i], i / 64.0, 1);
            }
            t.draw();
        } finally {
            if (shader) PROJECTOR.end();
        }
    }

    private static void drawTrack(SigmaBECFabryPerotResonator machine, float time) {
        var calibration = machine.calibration();
        var puzzle = calibration.puzzle();
        SigmaTrackInput.capture(machine);
        var route = SigmaTrackInput.prediction(calibration);
        Tessellator t = Tessellator.instance;
        List<Vec3d> path = route.points();
        GL11.glLineWidth(2);
        t.startDrawing(GL11.GL_LINES);
        t.setColorRGBA(67, 191, 255, 135);
        box(t, Vec3d.ZERO, MagneticTrack.BOUNDS, false);
        t.setColorRGBA(48, 245, 155, 255);
        box(
            t,
            puzzle.target()
                .center(),
            puzzle.target()
                .half(),
            false);
        for (int i = 0; i < puzzle.gates()
            .size(); i++) {
            t.setColorOpaque_I(i < route.passed() ? 0x54ffbc : i == 0 ? 0xffc553 : 0xe899ff);
            ring(
                t,
                puzzle.gates()
                    .get(i),
                2,
                puzzle.gateRadius());
            ring(
                t,
                puzzle.gates()
                    .get(i),
                2,
                puzzle.gateRadius() + 0.09);
        }
        t.draw();
        SigmaSources.render(
            calibration,
            SigmaCalibration.eye(SigmaCamera.viewer(), machine.getBaseMetaTileEntity(), machine.getExtendedFacing()));
        double elapsed = calibration.launchedAt() < 0 ? -1
            : (machine.getBaseMetaTileEntity()
                .getWorld()
                .getTotalWorldTime() - calibration.launchedAt()) / 20.0;
        boolean flying = elapsed >= 0 && elapsed <= route.seconds();
        int progress = flying ? Math.min(path.size() - 1, (int) (elapsed / 0.03)) : path.size() - 1;
        if (SigmaTrackInput.pathVisible() || flying) {
            GL11.glLineWidth(3);
            t.startDrawing(GL11.GL_LINE_STRIP);
            t.setColorOpaque_I(route.score() > 0 ? 0x68ffac : 0xffd26d);
            for (int i = 0; i <= progress; i++) {
                Vec3d p = path.get(i);
                t.addVertex(p.x(), p.y(), p.z());
            }
            t.draw();
        }
        t.startDrawingQuads();
        t.setColorRGBA(46, 187, 255, 245);
        box(t, puzzle.start(), CORE, true);
        t.setColorRGBA(52, 255, 144, 235);
        box(
            t,
            puzzle.target()
                .center(),
            CORE,
            true);
        t.setColorOpaque_I(0xfffbe0);
        if (flying) box(t, path.get(progress), BEAD, true);
        t.draw();
        GL11.glDepthMask(false);
        var player = Minecraft.getMinecraft().thePlayer;
        boolean touching = SigmaTrackInput.hoveringNoise(machine) || Minecraft.getMinecraft().currentScreen == null
            && calibration.touchesNoise(player, machine.getBaseMetaTileEntity(), machine.getExtendedFacing());
        if (SigmaNoiseRenderer.render(puzzle.noise(), time, touching)) return;
        t.startDrawingQuads();
        for (var wall : puzzle.noise()) {
            t.setColorRGBA(
                190,
                18,
                54,
                (int) (90 + 22 * Math.sin(
                    time * 4 + wall.center()
                        .x())));
            box(t, wall.center(), wall.half(), true);
        }
        t.draw();
    }

    private static void ring(Tessellator t, Vec3d center, int axis, double radius) {
        for (int i = 0; i < 64; i++) {
            for (int k = i; k <= i + 1; k++) {
                double a = COS[k] * radius, b = SIN[k] * radius;
                t.addVertex(
                    center.x() + (axis == 2 ? 0 : a),
                    center.y() + (axis == 1 ? 0 : b),
                    center.z() + (axis == 0 ? 0 : axis == 1 ? b : a));
            }
        }
    }

    public static void box(Tessellator t, Vec3d center, Vec3d half, boolean filled) {
        if (filled) {
            for (int corner : FACES) vertex(t, center, half, corner);
        } else {
            for (int i = 0; i < 8; i++) {
                for (int bit = 1; bit <= 4; bit <<= 1) {
                    if ((i & bit) != 0) continue;
                    vertex(t, center, half, i);
                    vertex(t, center, half, i | bit);
                }
            }
        }
    }

    private static void vertex(Tessellator t, Vec3d c, Vec3d h, int corner) {
        t.addVertex(
            c.x() + ((corner & 1) == 0 ? -h.x() : h.x()),
            c.y() + ((corner & 2) == 0 ? -h.y() : h.y()),
            c.z() + ((corner & 4) == 0 ? -h.z() : h.z()));
    }
}
