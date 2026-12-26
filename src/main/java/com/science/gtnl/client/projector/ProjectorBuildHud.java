package com.science.gtnl.client.projector;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.theme.ae2.PlainLook;
import com.science.gtnl.client.structureanimation.StructureAnimationTask;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.projector.ProjectorServer;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class ProjectorBuildHud {

    public static final int WIDTH = 182, PADDING = 6, BAR_HEIGHT = 8, GAP = 3, ABOVE_HOTBAR = 72, STATUS = 82;

    private ProjectorBuildHud() {}

    @SubscribeEvent
    public static void overlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer == null || minecraft.gameSettings.hideGUI || minecraft.gameSettings.showDebugInfo)
            return;
        StructureAnimationTask task = StructureAnimations.ownTask();
        String status = ProjectorClient.status;
        if (task == null && status == null) return;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDisable(GL11.GL_LIGHTING);
            if (task != null) drawProgress(minecraft.fontRenderer, event.resolution, task);
            else drawStatus(minecraft.fontRenderer, event.resolution, status);
        } finally {
            GL11.glPopAttrib();
        }
    }

    // Notices, some of them sent by the server, are drawn 70 above the bottom, so STATUS has to stay clear of them.
    private static void drawStatus(FontRenderer font, ScaledResolution resolution, String status) {
        font.drawStringWithShadow(
            status,
            (resolution.getScaledWidth() - font.getStringWidth(status)) / 2,
            resolution.getScaledHeight() - STATUS,
            0xFFFFFF);
    }

    private static void drawProgress(FontRenderer font, ScaledResolution resolution, StructureAnimationTask task) {
        AE2Look look = AE2Look.ofTheme(ScreenThemes.projector());
        AE2Variant variant = look.variant();
        int height = PADDING * 2 + font.FONT_HEIGHT + GAP + BAR_HEIGHT;
        int left = (resolution.getScaledWidth() - WIDTH) / 2;
        int top = resolution.getScaledHeight() - ABOVE_HOTBAR - height;
        int inner = WIDTH - PADDING * 2;
        GL11.glColor4f(1, 1, 1, 1);
        if (variant != null) variant.panel.draw(left, top, WIDTH, height);
        else GuiTextures.MC_BACKGROUND.draw(left, top, WIDTH, height);
        String label = label(task);
        font.drawString(
            label,
            left + (WIDTH - font.getStringWidth(label)) / 2,
            top + PADDING,
            look.panelText(true),
            false);
        int barTop = top + PADDING + font.FONT_HEIGHT + GAP;
        GL11.glColor4f(1, 1, 1, 1);
        look.drawWell(left + PADDING, barTop, inner, BAR_HEIGHT);
        int filled = (int) Math.round(task.buildProgress() * (inner - 2));
        if (filled > 0) GuiDraw.drawRect(
            left + PADDING + 1,
            barTop + 1,
            filled,
            BAR_HEIGHT - 2,
            variant != null ? variant.highlight : PlainLook.GOOD);
    }

    private static String label(StructureAnimationTask task) {
        return StatCollector.translateToLocalFormatted(
            ProjectorServer.LANG + (task.reversed ? "dismantle_progress" : "building"),
            Math.round(task.buildProgress() * 100));
    }
}
