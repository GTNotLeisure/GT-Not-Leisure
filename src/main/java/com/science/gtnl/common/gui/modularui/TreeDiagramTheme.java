package com.science.gtnl.common.gui.modularui;

import com.cleanroommc.modularui.api.IJsonSerializable;
import com.cleanroommc.modularui.api.IThemeApi;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.drawable.DrawableSerialization;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.theme.SelectableTheme;
import com.cleanroommc.modularui.theme.ThemeBuilder;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.theme.WidgetThemeKey;
import com.google.gson.JsonObject;
import com.gtnewhorizons.angelica.client.font.DarkModeUtils;
import com.gtnllib.mod.ModList;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard.Net;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard.Palette;
import com.science.gtnl.common.gui.modularui.TreeDiagramBoard.Trace;

import cpw.mods.fml.common.Optional;
import gregtech.api.enums.Dyes;
import gregtech.api.modularui2.GTGuiThemes;
import gregtech.api.modularui2.GTWidgetThemes;

public class TreeDiagramTheme {

    public static final String ID = "gtnl:tree_diagram";
    private static final Trace FOOTER_TRACE = new Trace(0, 2, 15, 2, 17, 0, 34, 0);
    private static final long NO_RECOLOR = -1L;
    private static boolean unsupportedAngelica;

    private TreeDiagramTheme() {}

    public static void register() {
        DrawableSerialization.registerDrawableType(
            ID,
            Surface.class,
            json -> Surface.valueOf(
                json.get("part")
                    .getAsString()));
        ThemeBuilder<?> theme = new ThemeBuilder<>(ID).parent(GTGuiThemes.STANDARD.getId())
            .defaultTextColor(TreeDiagramBoard.DARK.text())
            .textColor(GTWidgetThemes.TEXT_TITLE, 0xFF000000)
            .background(IThemeApi.BUTTON, Surface.BUTTON)
            .hoverBackground(IThemeApi.BUTTON, Surface.ACTIVE)
            .widgetTheme(IThemeApi.TOGGLE_BUTTON, toggle(Surface.BUTTON, Surface.ACTIVE))
            .widgetThemeHover(IThemeApi.TOGGLE_BUTTON, toggle(Surface.ACTIVE, Surface.ACTIVE))
            .widgetTheme(GTWidgetThemes.TOGGLE_BUTTON_DISABLED, toggle(Surface.DISABLED, Surface.DISABLED))
            .widgetThemeHover(GTWidgetThemes.TOGGLE_BUTTON_DISABLED, toggle(Surface.DISABLED, Surface.DISABLED))
            .background(GTWidgetThemes.BUTTON_COVER_TAB_ENABLED, Surface.BUTTON)
            .hoverBackground(GTWidgetThemes.BUTTON_COVER_TAB_ENABLED, Surface.ACTIVE);
        background(theme, IThemeApi.PANEL, Surface.PANEL);
        background(theme, GTWidgetThemes.BACKGROUND_TITLE, Surface.TITLE);
        background(theme, GTWidgetThemes.BACKGROUND_TERMINAL, Surface.TERMINAL);
        background(theme, IThemeApi.ITEM_SLOT, Surface.SLOT);
        background(theme, GTWidgetThemes.BUTTON_DISABLED, Surface.DISABLED);
        background(theme, GTWidgetThemes.BUTTON_COVER_TAB_DISABLED, Surface.DISABLED);
        IThemeApi.get()
            .registerTheme(theme);
    }

    private static void background(ThemeBuilder<?> theme, WidgetThemeKey<?> key, Surface surface) {
        theme.background(key, surface)
            .hoverBackground(key, surface);
    }

    private static SelectableTheme.Builder<SelectableTheme, ?> toggle(Surface normal, Surface selected) {
        return new SelectableTheme.Builder<>().background(normal)
            .selectedBackground(selected);
    }

    private enum Surface implements IDrawable, IJsonSerializable {

        PANEL,
        TITLE,
        TERMINAL,
        SLOT,
        BUTTON,
        ACTIVE,
        DISABLED;

        @Override
        public boolean saveToJson(JsonObject json) {
            json.addProperty("part", name());
            return true;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme theme) {
            // GregTech terminal messages include fixed white and aqua text.
            Palette palette = this == TERMINAL ? TreeDiagramBoard.DARK : TreeDiagramBoard.palette();
            int tint = palette == TreeDiagramBoard.LIGHT ? Dyes.GUI_METAL.toInt() | 0xFF000000 : 0xFFFFFFFF;
            TreeDiagramBoard board = new TreeDiagramBoard(palette, x, y, tint);
            switch (this) {
                case PANEL -> {
                    board.panel(0, 0, width, height);
                    board.flush();
                    board = new TreeDiagramBoard(palette, x + 8, y + height - 7, tint);
                    board.trace(FOOTER_TRACE, Net.CU, false);
                    board.pad(0, 2, Net.CU, false);
                    board.pad(34, 0, Net.CU, false);
                }
                case TITLE -> board.panel(0, 0, width, height);
                case TERMINAL -> {
                    board.rect(0, 0, width, height, palette.screenEdge());
                    board.rect(1, 1, width - 2, height - 2, palette.screen());
                    board.rect(1, 0, width - 2, 1, palette.screenEdgeHi());
                }
                case SLOT -> board.slot(0, 0, width, 0);
                case BUTTON, ACTIVE -> board.button(0, 0, width, height, Net.CU, this == ACTIVE);
                case DISABLED -> board.button(0, 0, width, height, Net.GRAY, false);
            }
            board.flush();
        }
    }

    public static boolean dark() {
        return recolor(0xFF000000) != NO_RECOLOR;
    }

    public static int textColor(int color) {
        long recolored = recolor(color);
        return recolored == NO_RECOLOR ? color : (int) recolored;
    }

    private static long recolor(int color) {
        if (unsupportedAngelica || !ModList.Angelica.isModLoaded()) return NO_RECOLOR;
        try {
            return angelicaColor(color);
        } catch (LinkageError failure) {
            unsupportedAngelica = true;
            ScienceNotLeisure.LOG.warn("Angelica dark-mode API is unavailable; using the light theme", failure);
            return NO_RECOLOR;
        }
    }

    @Optional.Method(modid = "angelica")
    private static long angelicaColor(int color) {
        long recolored = DarkModeUtils.computeGuiFontRecolor(color);
        return recolored == DarkModeUtils.NO_RECOLOR ? NO_RECOLOR
            : Integer.toUnsignedLong(DarkModeUtils.unpackColor(recolored));
    }
}
