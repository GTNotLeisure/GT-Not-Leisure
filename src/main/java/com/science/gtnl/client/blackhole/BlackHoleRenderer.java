package com.science.gtnl.client.blackhole;

import java.util.ArrayList;
import java.util.List;

import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.alignment.enumerable.Rotation;
import com.gtnllib.client.shader.ShaderEffect;
import com.gtnllib.mod.ModList;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT, phase = Phase.PRE)
public class BlackHoleRenderer {

    private static final BlackHoleScene SCENE = new BlackHoleScene();
    private static final List<PendingDraw> PENDING = new ArrayList<>();
    private static final ShaderEffect CORE = shader("core");
    private static final ShaderEffect DUST = shader("dust");
    private static final ShaderEffect FRACTURES = shader("fractures");
    private static final RingDetail FULL_RINGS = new RingDetail(6, 2, 16, true);
    private static final RingDetail LOW_RINGS = new RingDetail(2, 1, 8, false);
    private static final float EXTENT = 3.6f;

    private BlackHoleRenderer() {}

    private static ShaderEffect shader(String name) {
        String path = "shaders/blackhole/" + name;
        return new ShaderEffect(
            new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, path + ".vert.glsl"),
            new ResourceLocation(ScienceNotLeisure.RESOURCE_ROOT_ID, path + ".frag.glsl"));
    }

    @SubscribeEvent
    public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        PENDING.clear();
        SCENE.beginFrame();
    }

    private record PendingDraw(double x, double y, double z, ExtendedFacing facing, double angle, float scale,
        boolean steam, boolean reduced) {}

    // Iris resolves the world into the main framebuffer immediately before this event.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void afterWorld(RenderWorldLastEvent event) {
        if (PENDING.isEmpty()) return;
        try {
            for (int i = 0; i < PENDING.size(); i++) {
                var p = PENDING.get(i);
                draw(p.x, p.y, p.z, event.partialTicks, p.facing, p.angle, p.scale, p.steam, p.reduced, false);
            }
        } finally {
            PENDING.clear();
        }
    }

    @SubscribeEvent
    public static void load(WorldEvent.Load event) {
        if (!event.world.isRemote || ClientConfig.blackHoleQuality == 0) return;
        if (CORE.begin()) CORE.end();
        if (DUST.begin()) DUST.end();
        if (FRACTURES.begin()) FRACTURES.end();
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) release();
    }

    @SubscribeEvent
    public static void reload(TextureStitchEvent.Post event) {
        if (event.map.getTextureType() == 0) release();
    }

    private static void release() {
        PENDING.clear();
        SCENE.release();
        BlackHoleMeshes.release();
    }

    public static void renderSteam(double x, double y, double z, float partialTicks, ExtendedFacing facing,
        float scale) {
        if (scale > 0.01f) render(x, y, z, partialTicks, facing, 0, scale, true);
    }

    public static void renderKerr(double x, double y, double z, float partialTicks, ExtendedFacing facing,
        double angle) {
        render(x, y, z, partialTicks, facing, angle, 1, false);
    }

    private static void render(double x, double y, double z, float partialTicks, ExtendedFacing facing, double angle,
        float scale, boolean steam) {
        if (ClientConfig.blackHoleQuality == 0) return;
        double distanceSq = x * x + y * y + z * z;
        if (distanceSq > 128 * 128) return;
        boolean reduced = ClientConfig.blackHoleQuality == 1 || distanceSq > 80 * 80;
        boolean fallback = !OpenGlHelper.shadersSupported;
        if (ModList.Angelica.isModLoaded()) {
            var iris = IrisApi.getInstance();
            if (iris.isRenderingShadowPass()) return;
            if (iris.isShaderPackInUse()) {
                if (!fallback && MinecraftForgeClient.getRenderPass() >= 0) {
                    PENDING.add(new PendingDraw(x, y, z, facing, angle, scale, steam, reduced));
                    return;
                }
                // Inventory and structure previews have no world composition event.
                fallback = true;
            }
        }
        draw(x, y, z, partialTicks, facing, angle, scale, steam, reduced, fallback);
    }

    private static void draw(double x, double y, double z, float partialTicks, ExtendedFacing facing, double angle,
        float scale, boolean steam, boolean reduced, boolean fallback) {
        float radius = steam ? 1.65f * scale : 4.5f;
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_LIGHTING_BIT
                | GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(x, y, z);
            orient(facing.getRelativeBackInWorld(), facing.getRotation());
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glShadeModel(GL11.GL_SMOOTH);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

            var world = Minecraft.getMinecraft().theWorld;
            float time = world == null ? 0 : ((world.getTotalWorldTime() % 72000) + partialTicks) * 0.05f;
            if (steam) BlackHoleMeshes.lasers(scale);
            else drawRings(angle, reduced, fallback, time, radius);
            if (!fallback && !SCENE.project(radius, 4.8f)) return;
            if (!steam) BlackHoleMeshes.polarBeams(angle);
            if (fallback || !SCENE.isPerspective()) {
                BlackHoleMeshes.fallback(radius, steam);
            } else {
                drawCore(radius, steam, reduced, time);
                drawDust(radius, steam, reduced, time);
            }
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            OpenGlHelper.setActiveTexture(active);
        }
    }

    private static void orient(ForgeDirection back, Rotation rotation) {
        switch (back) {
            case NORTH -> GL11.glRotatef(180, 0, 1, 0);
            case EAST -> GL11.glRotatef(90, 0, 1, 0);
            case WEST -> GL11.glRotatef(-90, 0, 1, 0);
            case UP -> GL11.glRotatef(-90, 1, 0, 0);
            case DOWN -> GL11.glRotatef(90, 1, 0, 0);
            default -> {}
        }
        switch (rotation) {
            case CLOCKWISE -> GL11.glRotatef(90, 0, 0, 1);
            case COUNTER_CLOCKWISE -> GL11.glRotatef(-90, 0, 0, 1);
            case UPSIDE_DOWN -> GL11.glRotatef(180, 0, 0, 1);
            default -> {}
        }
    }

    private record RingDetail(int crystals, int arcs, int segments, boolean glow) {

        private void draw() {
            // One sector contains octahedral shards, ribbon segments and an optional halo quad.
            int shardVertices = 24 * crystals;
            int arcVertices = 6 * arcs * segments;
            int sectorVertices = shardVertices + arcVertices + (glow ? 6 : 0);
            int inner = 16, middle = 20, outer = 24;
            FRACTURES.uniform3f("sectors", inner, middle, outer);
            FRACTURES.uniform3f("budget", sectorVertices, arcVertices, shardVertices);
            FRACTURES.uniform1i("segments", segments);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, (inner + middle + outer) * sectorVertices);
        }
    }

    private static void drawRings(double angle, boolean reduced, boolean fallback, float time, float radius) {
        if (fallback || !FRACTURES.begin()) {
            BlackHoleMeshes.fallbackRings(angle);
            return;
        }
        try {
            FRACTURES.uniform1f("time", time);
            FRACTURES.uniform1f("radius", radius);
            FRACTURES.uniform1f("angle", (float) Math.toRadians(angle % 36000));
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            (reduced ? LOW_RINGS : FULL_RINGS).draw();
        } finally {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            FRACTURES.end();
        }
    }

    private static void drawCore(float radius, boolean steam, boolean reduced, float time) {
        if (!CORE.begin()) {
            BlackHoleMeshes.fallback(radius, steam);
            return;
        }
        try {
            boolean lensing = !reduced && SCENE.capture(CORE);
            CORE.uniform1i("lensing", lensing ? 1 : 0);
            CORE.uniform1i("steam", steam ? 1 : 0);
            CORE.uniform1f("radius", radius);
            CORE.uniform1f("time", time);
            CORE.uniform1i("reduced", reduced || SCENE.radiusPixels() < 42 ? 1 : 0);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glVertex2f(-EXTENT, -EXTENT);
            GL11.glVertex2f(EXTENT, -EXTENT);
            GL11.glVertex2f(EXTENT, EXTENT);
            GL11.glVertex2f(-EXTENT, EXTENT);
            GL11.glEnd();
            BlackHoleMeshes.writeHorizonDepth();
        } finally {
            CORE.end();
        }
    }

    private static void drawDust(float radius, boolean steam, boolean reduced, float time) {
        float size = SCENE.radiusPixels();
        if (size < 12 || !DUST.begin()) return;
        try {
            DUST.uniform1f("time", time);
            DUST.uniform1f("radius", radius);
            DUST.uniform1i("steam", steam ? 1 : 0);
            DUST.uniform1f("size", size);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            BlackHoleMeshes.dust(reduced || size < 54);
        } finally {
            DUST.end();
        }
    }
}
