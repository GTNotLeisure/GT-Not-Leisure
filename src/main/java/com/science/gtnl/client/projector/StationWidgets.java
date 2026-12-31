package com.science.gtnl.client.projector;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2ListRowPainter;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorPlan.Display;
import com.science.gtnl.common.projector.ProjectorStructure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class StationWidgets {

    private static final int ICON = 16, TEXT = ICON + 3;

    private StationWidgets() {}

    public static Widget<?> player(UUID id, String name, int width) {
        return new Label(new PlayerHead(id), name, width);
    }

    public static Widget<?> machine(int machine, int width) {
        return item(ProjectorMachines.stackOf(machine), width);
    }

    public static Widget<?> item(ItemStack stack, int width) {
        return new Label(new ItemDrawable(stack), stack == null ? "?" : stack.getDisplayName(), width);
    }

    public static Widget<?> preview(ProjectorPlan plan, int width, int height) {
        return new Preview(plan.copy()).size(width, height);
    }

    static void styleRow(ParentWidget<?> row, BooleanSupplier highlighted) {
        for (var child : row.getChildren()) {
            if (child instanceof Label label) label.highlighted = highlighted;
            else if (child instanceof TextWidget<?>text) {
                IntSupplier normal = text.getColor();
                text.color(() -> {
                    AE2Look look = AE2Look.of(text);
                    if (highlighted.getAsBoolean()) return look.selectedText();
                    return normal == null ? look.listText() : normal.getAsInt();
                });
            }
        }
    }

    private static class Label extends Widget<Label> {

        private final IDrawable icon;
        private final String text;
        private BooleanSupplier highlighted = () -> false;

        private Label(IDrawable icon, String name, int width) {
            this.icon = icon;
            size(width, ICON);
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            int room = width - TEXT;
            if (font.getStringWidth(name) <= room) {
                text = name;
            } else {
                String dots = "...";
                int available = room - font.getStringWidth(dots);
                text = available < 0 ? "" : font.trimStringToWidth(name, available) + dots;
                tooltipStatic(lines -> lines.addLine(name));
            }
        }

        @Override
        public boolean canHoverThrough() {
            return true;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            icon.drawAtZero(context, ICON, ICON, widgetTheme.getTheme());
            AE2Look look = AE2Look.of(this);
            int color = highlighted.getAsBoolean() ? look.selectedText() : look.listText();
            AE2Draw.text(text, TEXT, AE2ListRowPainter.textTop(ICON), color, look.listShadow());
        }
    }

    private static class PlayerHead implements IDrawable {

        private final UUID id;
        private ResourceLocation skin;
        private float textureHeight;
        private long nextCheck;

        private PlayerHead(UUID id) {
            this.id = id;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme theme) {
            Minecraft mc = Minecraft.getMinecraft();
            long now = Minecraft.getSystemTime();
            if (now >= nextCheck) {
                nextCheck = now + 1000;
                ResourceLocation current = mc.theWorld != null
                    && mc.theWorld.func_152378_a(id) instanceof AbstractClientPlayer player ? player.getLocationSkin()
                        : AbstractClientPlayer.locationStevePng;
                if (!current.equals(skin)) {
                    skin = current;
                    textureHeight = 0;
                }
            }
            GL11.glColor4f(1, 1, 1, 1);
            mc.getTextureManager()
                .bindTexture(skin);
            if (textureHeight == 0) {
                // Normalize both legacy and square skins to the 64-pixel face coordinates.
                int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
                int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
                textureHeight = w == h ? 64 : 32;
            }
            Gui.func_152125_a(x, y, 8, 8, 8, 8, width, height, 64, textureHeight);
            Gui.func_152125_a(x, y, 40, 8, 8, 8, width, height, 64, textureHeight);
        }
    }

    private static class Preview extends ProjectorPreviewWidget {

        private Preview(ProjectorPlan snapshot) {
            super(() -> ProjectorStructures.get(snapshot.settings()));
            markers(() -> false, snapshot);
            facing(() -> snapshot.facing);
            hoverText(() -> {
                int cell = hovered();
                if (cell < 0) return "";
                ProjectorStructure structure = ProjectorStructures.get(snapshot.settings());
                if (structure == null || cell >= structure.size) return "";
                return structure.items[cell] == null ? structure.blocks[cell].getLocalizedName()
                    : structure.items[cell].getDisplayName();
            });
        }

        @Override
        protected Display display() {
            return Display.BLOCKS;
        }

        @Override
        protected boolean rememberCamera() {
            return false;
        }

        @Override
        public void dispose() {
            release();
            super.dispose();
        }
    }
}
