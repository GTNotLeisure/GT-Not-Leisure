package com.science.gtnl.client.wireless;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.item.ItemStack;

import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.core.mixins.early.minecraft.GuiScreenAccessor;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.utils.GlStateManager;
import com.gtnllib.gui.theme.ae2.AE2ButtonDrawable.State;
import com.gtnllib.gui.theme.ae2.AE2Colors;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.theme.ae2.IconSource;
import com.science.gtnl.ScienceNotLeisure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardSkin {

    public static final int ITEM = 16, SIGN = 7, KEY_WIDTH = 18;
    public static final Glyph STAR = new Glyph(0, 8, 9, 9), GLOBE = new Glyph(12, 8, 11, 11),
        STACKED = new Glyph(72, 8, 11, 11), SPLIT = new Glyph(84, 8, 11, 11);
    private static final Glyph PLATE = new Glyph(0, 20, 7, 7), MISSING_MARK = new Glyph(8, 20, 3, 5),
        CONFLICT_MARK = new Glyph(12, 20, 3, 5);
    private static final Glyph[] SIGNS = new Glyph[WirelessCardStatus.COUNT], COLUMNS = new Glyph[4];
    private static final int STAR_COLOR = 0xFFF3B947, WHITE = 0xFFFFFFFF;
    private static final double READABLE_LUMINANCE = 0.088;
    private static final String DOTS = "…";
    private static WirelessCardSkin last;

    static {
        for (int i = 0; i < SIGNS.length; i++) SIGNS[i] = new Glyph(i * 8, 0, SIGN, SIGN);
        for (int i = 0; i < COLUMNS.length; i++) COLUMNS[i] = new Glyph(24 + i * 12, 8, 11, 11);
    }

    public record Glyph(UITexture texture, int width, int height) {

        private Glyph(int x, int y, int width, int height) {
            this(
                UITexture.builder()
                    .location(ScienceNotLeisure.RESOURCE_ROOT_ID, "gui/me_routing_terminal/glyphs")
                    .imageSize(128, 64)
                    .xy(x, y, width, height)
                    .build(),
                width,
                height);
        }
    }

    public final AE2Look look;
    public final boolean dark;
    public final int text, sub, panelText, panelSub, line, edge, tree, good, bad, warning, highlight, highlightText;
    public final int wash, nest, hover, recessed, recessedTop, recessedBottom, divider;
    private final int outline, lampOff, chip, veil, hoveredVeil, iconInk, iconShadow;
    private final int[] inks = new int[WirelessCardStatus.COUNT], lamps = new int[WirelessCardStatus.COUNT],
        panelInks = new int[WirelessCardStatus.COUNT], litInks = new int[WirelessCardStatus.COUNT];
    private final FontRenderer font = Minecraft.getMinecraft().fontRenderer;

    private WirelessCardSkin(AE2Look look) {
        this.look = look;
        AE2Variant variant = look.variant();
        AE2Colors colors = variant == null ? null : variant.colors;
        dark = variant == null || variant.dark;
        text = look.listText();
        sub = variant == null ? 0xFFD0D0D0 : dark ? 0xFF85879A : 0xFF4A5068;
        panelText = look.panelText(true);
        panelSub = variant == null ? 0xFF606060 : sub;
        line = variant == null ? 0xFF555555 : colors.line();
        edge = variant == null ? 0xFFFFFFFF : colors.edge();
        tree = variant == null ? 0xFFC6C6C6 : 0xFF000000 | edge;
        good = look.good();
        bad = look.bad();
        warning = variant == null ? 0xFFFFAA00 : colors.warning();
        highlight = variant == null ? 0xFFFFFFFF : variant.highlight;
        highlightText = look.selectedText();
        outline = variant == null ? 0xFF373737 : colors.outline();
        lampOff = dark ? 0x8C4A4C5C : 0x8C7D829A;
        chip = dark ? 0xFF15161E : 0xFF3A3A4C;
        wash = dark ? 0x18FFFFFF : 0x38FFFFFF;
        nest = dark ? 0x2AFFFFFF : alpha(0x1A, line);
        hover = dark ? 0x20FFFFFF : 0x50FFFFFF;
        recessed = dark ? 0x38000000 : 0x1E000000;
        recessedTop = dark ? 0x60000000 : 0x38000000;
        recessedBottom = dark ? 0x18FFFFFF : 0x70FFFFFF;
        divider = dark ? 0x30FFFFFF : 0x50000000;
        veil = dark ? 0xB0242631 : 0xB0868FA6;
        hoveredVeil = 0xB89CD3FF;
        iconInk = dark ? 0xFF8E8E8E : 0xFFF2F2F2;
        iconShadow = dark ? 0xFF0D0D13 : 0xFF4D4D67;
        for (int i = 0; i < WirelessCardStatus.COUNT; i++) {
            WirelessCardStatus status = WirelessCardStatus.at(i);
            boolean online = status == WirelessCardStatus.ONLINE;
            lamps[i] = online ? good : shade(status.lamp, 1.12F);
            inks[i] = online ? good : dark ? lamps[i] : readable(status.lamp);
            litInks[i] = luminance(highlightText) < READABLE_LUMINANCE ? readable(lamps[i]) : lamps[i];
            panelInks[i] = variant == null ? readable(lamps[i]) : inks[i];
        }
    }

    public static WirelessCardSkin of(IWidget widget) {
        return of(AE2Look.of(widget));
    }

    public static WirelessCardSkin of(AE2Look look) {
        WirelessCardSkin skin = last;
        if (skin == null || skin.look != look) last = skin = new WirelessCardSkin(look);
        return skin;
    }

    public static int shade(int color, float factor) {
        int shaded = color & 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int part = color >>> shift & 255;
            shaded |= (int) (factor <= 1 ? part * factor : part + (255 - part) * (factor - 1)) << shift;
        }
        return shaded;
    }

    private static int readable(int color) {
        float factor = 1;
        while (factor > 0 && luminance(shade(color, factor)) > READABLE_LUMINANCE) factor -= 0.01F;
        return shade(color, factor);
    }

    private static double luminance(int color) {
        return 0.2126 * linear(color >>> 16 & 255) + 0.7152 * linear(color >>> 8 & 255) + 0.0722 * linear(color & 255);
    }

    private static double linear(int part) {
        double value = part / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    public static int alpha(int alpha, int color) {
        return alpha << 24 | color & 0xFFFFFF;
    }

    public static int faint(int color) {
        return alpha(0xBC, color);
    }

    public int ink(WirelessCardStatus status) {
        return inks[status.ordinal()];
    }

    public int litInk(WirelessCardStatus status) {
        return litInks[status.ordinal()];
    }

    public int panelInk(WirelessCardStatus status) {
        return panelInks[status.ordinal()];
    }

    public int width(String text) {
        return font.getStringWidth(text);
    }

    public String trim(String text, int room) {
        if (width(text) <= room) return text;
        return font.trimStringToWidth(text, Math.max(0, room - width(DOTS))) + DOTS;
    }

    public int text(String text, int x, int y, int color) {
        if (text.isEmpty()) return 0;
        AE2Draw.text(text, x, y, color, look.listShadow());
        return width(text);
    }

    public int text(String text, int x, int y, int color, int room) {
        return room <= 0 ? 0 : text(trim(text, room), x, y, color);
    }

    public int textLeftOf(String text, int right, int y, int color) {
        int width = width(text);
        text(text, right - width, y, color);
        return width;
    }

    public int label(String text, int x, int y, int color) {
        AE2Draw.text(text, x, y, color, false);
        return width(text);
    }

    public void rect(int x, int y, int width, int height, int color) {
        if (width > 0 && height > 0) GuiDraw.drawRect(x, y, width, height, color);
    }

    public void frame(int x, int y, int width, int height, int color) {
        rect(x, y, width, 1, color);
        rect(x, y + height - 1, width, 1, color);
        rect(x, y + 1, 1, height - 2, color);
        rect(x + width - 1, y + 1, 1, height - 2, color);
    }

    public void separator(int x, int y, int width) {
        rect(x, y, width, 1, line);
        rect(x, y + 1, width, 1, alpha(0x40, edge));
    }

    public void row(int x, int y, int width, int height, boolean lit) {
        if (look.isAE2() || lit) AE2PanelPainter.drawListRow(look, lit, x, y, width, height);
        else rect(x, y, width, height - 1, 0x28000000);
    }

    public void glyph(Glyph glyph, int x, int y, int color) {
        GlStateManager.color(
            (color >>> 16 & 255) / 255F,
            (color >>> 8 & 255) / 255F,
            (color & 255) / 255F,
            (color >>> 24) / 255F);
        AE2Draw.drawBlended(glyph.texture(), x, y, glyph.width(), glyph.height());
        GlStateManager.color(1, 1, 1, 1);
    }

    public void sign(WirelessCardStatus status, int x, int y, boolean live) {
        Glyph glyph = SIGNS[status.ordinal()];
        if (!live) {
            glyph(glyph, x, y, lampOff);
            return;
        }
        if (status != WirelessCardStatus.ONLINE) glyph(glyph, x, y + 1, outline);
        glyph(glyph, x, y, lamps[status.ordinal()]);
    }

    public void panelSign(WirelessCardStatus status, int x, int y, boolean live) {
        if (live && status == WirelessCardStatus.ONLINE) glyph(SIGNS[status.ordinal()], x, y, panelInk(status));
        else sign(status, x, y, live);
    }

    public void star(int x, int y) {
        glyph(STAR, x, y + 1, outline);
        glyph(STAR, x, y, STAR_COLOR);
    }

    public void plate(WirelessCardStatus status, int x, int y) {
        glyph(PLATE, x, y, status.lamp);
        glyph(status == WirelessCardStatus.NO_CHANNEL ? MISSING_MARK : CONFLICT_MARK, x + 2, y + 1, WHITE);
    }

    public int tier(String energy, int x, int y) {
        int width = width(energy) + 5;
        rect(x, y - 1, width, 10, chip);
        AE2Draw.text(energy, x + 3, y, WHITE, false);
        return width;
    }

    public void caret(int x, int y, boolean open, int color) {
        if (open) AE2PanelPainter.drawCaret(x, y + 1, false, color);
        else for (int i = 0; i < 3; i++) rect(x + i, y + i, 1, 5 - i * 2, color);
    }

    public void key(GuiContext context, AE2Icon icon, int x, int y, int height, boolean lit, boolean on) {
        AE2Variant variant = look.variant();
        int sink = 0;
        if (variant == null) look.drawButton(context, lit || on ? State.HOVER : State.NORMAL, x, y, KEY_WIDTH, height);
        else {
            sink = lit ? 1 : 0;
            UITexture frame = lit ? variant.iconButtonHover : on ? variant.iconButtonSelected : variant.iconButton;
            GlStateManager.color(1, 1, 1, 1);
            frame.draw(x, y + sink, KEY_WIDTH, height);
        }
        AE2Draw.drawSprite(icon.texture(look), x + 1, y + Math.max(0, (height - 16) / 2 - 1) + sink, true);
    }

    public void veil(int x, int y, int size, boolean hovered) {
        rect(x, y, size, size, hovered ? hoveredVeil : veil);
    }

    public static IconSource icon(Glyph glyph) {
        return (context, theme, look, x, y, enabled) -> {
            WirelessCardSkin skin = of(look);
            skin.glyph(glyph, x + 2, y + 3, skin.iconShadow);
            skin.glyph(glyph, x + 2, y + 2, skin.iconInk);
        };
    }

    public static IconSource star() {
        return (context, theme, look, x, y, enabled) -> of(look).star(x + 3, y + 3);
    }

    public static Glyph columns(int count) {
        return COLUMNS[count - 1];
    }

    public static void item(GuiContext context, ItemStack icon, int x, int y) {
        if (icon == null) return;
        float brightnessX = OpenGlHelper.lastBrightnessX, brightnessY = OpenGlHelper.lastBrightnessY;
        var itemRender = GuiScreenAccessor.getItemRender();
        float renderZ = itemRender.zLevel;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glColor4f(1, 1, 1, 1);
            // Isolate custom item renderers while retaining MUI's item layer and Forge glint cleanup.
            GuiDraw.drawItem(icon, x, y, ITEM, ITEM, context.getCurrentDrawingZ());
        } finally {
            itemRender.zLevel = renderZ;
            GL11.glPopAttrib();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, brightnessX, brightnessY);
        }
    }
}
