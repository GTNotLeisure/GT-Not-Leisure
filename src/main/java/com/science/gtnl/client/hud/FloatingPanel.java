package com.science.gtnl.client.hud;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;

import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.IconSource;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.ScienceNotLeisure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class FloatingPanel {

    public static final int SIDEBAR = VerticalButtonBar.WIDTH - VerticalButtonBar.OVERLAP;
    private static final int HIDDEN_MOUSE = -10_000;
    private static FloatingPanel exclusive;
    private ModularScreen floating;
    private String floatingTheme;
    private int floatingWidth, floatingHeight;

    public static ModularPanel panel(String name, int body, int width) {
        ModularPanel panel = new ModularPanel(name);
        return panel.background(AE2PanelPainter.panelBackground(panel, body, 0))
            .disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .width(body + width)
            .paddingBottom(3)
            .coverChildrenHeight();
    }

    public static IconButton page(IconSource icon, String nameKey, BooleanSupplier selected, Runnable open) {
        return new IconButton(() -> icon, open).selected(selected)
            .tooltipShowUpTimer(0)
            .tooltipBuilder(tooltip -> tooltip.addLine(IKey.lang(nameKey)));
    }

    public static NumberEntryWidget number() {
        return new NumberEntryWidget().wheel(true)
            .textAlignment(Alignment.Center);
    }

    public static Flow row(int height) {
        return Flow.row()
            .widthRel(1f)
            .height(height)
            .childPadding(2);
    }

    public void takeFocus() {
        exclusive = this;
    }

    public boolean hasFocus() {
        return exclusive == null || exclusive == this;
    }

    public void invalidate() {
        if (exclusive == this) exclusive = null;
        floating = null;
    }

    public void update() {
        if (floating != null) floating.onUpdate();
    }

    public void draw(ScaledResolution resolution, float partialTicks, String theme, Supplier<ModularPanel> factory) {
        int width = resolution.getScaledWidth(), height = resolution.getScaledHeight();
        if (floating == null || !Objects.equals(theme, floatingTheme)) {
            floating = new ModularScreen(ScienceNotLeisure.MODID, factory.get()).useTheme(theme);
            floating.constructOverlay(new GuiScreen());
            floatingTheme = theme;
            floatingWidth = -1;
        }
        if (width != floatingWidth || height != floatingHeight) {
            floating.onResize(width, height);
            floatingWidth = width;
            floatingHeight = height;
        }
        floating.getContext()
            .updateState(HIDDEN_MOUSE, HIDDEN_MOUSE, partialTicks);
        // A screen leaves lighting, depth and blending set for the GUI that normally follows it, not for the HUD.
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glColor4f(1, 1, 1, 1);
            floating.drawScreen();
            floating.drawForeground();
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
