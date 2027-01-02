package com.science.gtnl.client.wireless;

import java.util.List;

import net.minecraft.item.ItemStack;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.Stencil;
import com.cleanroommc.modularui.integration.recipeviewer.RecipeViewerIngredientProvider;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@SideOnly(Side.CLIENT)
public abstract class WirelessCardCanvas<W extends WirelessCardCanvas<W>> extends Widget<W>
    implements Interactable, RecipeViewerIngredientProvider {

    private static final int OUTSIDE = Integer.MIN_VALUE;

    protected final WirelessCardController controller;
    protected final WirelessCardScroll scroll = new WirelessCardScroll();
    protected WirelessCardSkin skin;
    protected ModularGuiContext context;
    private final List<WirelessCardZone> zones = new ObjectArrayList<>();
    private int zoneCount, mouseX = OUTSIDE, mouseY = OUTSIDE;
    private int clipLeft, clipTop, clipRight, clipBottom;

    protected WirelessCardCanvas(WirelessCardController controller) {
        this.controller = controller;
        tooltipAutoUpdate(true);
        tooltipBuilder(this::describe);
    }

    /** Draws the widget and registers its zones. Called once per frame with the origin at the widget's corner. */
    protected abstract void paint(int width, int height);

    /** Runs a click on a zone; returns whether anything happened. */
    protected abstract boolean press(WirelessCardZone zone, int button);

    /** Adds the tooltip of a zone. */
    protected abstract void describe(WirelessCardZone zone, RichTooltip tooltip);

    public WirelessCardScroll scroll() {
        return scroll;
    }

    @Override
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
        this.context = context;
        skin = WirelessCardSkin.of(this);
        zoneCount = 0;
        boolean hovered = isHovering() && !controller.menuOpen();
        mouseX = hovered ? context.getMouseX() : OUTSIDE;
        mouseY = hovered ? context.getMouseY() : OUTSIDE;
        int width = getArea().width, height = getArea().height;
        unclip(width, height);
        scroll.advance();
        paint(width, height);
    }

    protected void clip(int left, int top, int right, int bottom, Runnable content) {
        clipLeft = left;
        clipTop = top;
        clipRight = right;
        clipBottom = bottom;
        Stencil.apply(left, top, right - left, bottom - top, context);
        try {
            content.run();
        } finally {
            Stencil.remove();
            unclip(getArea().width, getArea().height);
        }
    }

    private void unclip(int width, int height) {
        clipLeft = 0;
        clipTop = 0;
        clipRight = width;
        clipBottom = height;
    }

    protected boolean clipped(int y, int height) {
        return y < clipTop || y + height > clipBottom;
    }

    protected boolean lit(int x, int y, int width, int height) {
        return mouseX >= Math.max(x, clipLeft) && mouseX < Math.min(x + width, clipRight)
            && mouseY >= Math.max(y, clipTop)
            && mouseY < Math.min(y + height, clipBottom);
    }

    protected void zone(WirelessCardHit hit, WirelessCardPlace place, Object subject, int x, int y, int width,
        int height) {
        int left = Math.max(x, clipLeft), top = Math.max(y, clipTop);
        int right = Math.min(x + width, clipRight), bottom = Math.min(y + height, clipBottom);
        if (right <= left || bottom <= top) return;
        if (zoneCount == zones.size()) zones.add(new WirelessCardZone());
        zones.get(zoneCount++)
            .set(hit, place, subject, left, top, right, bottom);
    }

    protected @Nullable WirelessCardZone zoneAt(int x, int y) {
        for (int i = zoneCount - 1; i >= 0; i--) {
            WirelessCardZone zone = zones.get(i);
            if (zone.contains(x, y)) return zone;
        }
        return null;
    }

    private @Nullable WirelessCardZone hovered() {
        return isHovering() ? zoneAt(mouseX, mouseY) : null;
    }

    private void describe(RichTooltip tooltip) {
        WirelessCardZone zone = controller.menuOpen() ? null : hovered();
        if (zone != null) describe(zone, tooltip);
    }

    @Override
    public @NotNull Result onMousePressed(int button) {
        if (button != 0 && button != 1) return Result.IGNORE;
        WirelessCardZone zone = zoneAt(getContext().getMouseX(), getContext().getMouseY());
        if (zone == null || !press(zone, button)) return Result.ACCEPT;
        Interactable.playButtonClickSound();
        return Result.SUCCESS;
    }

    @Override
    public boolean onMouseScroll(UpOrDown direction, int amount) {
        if (scroll.max() == 0) return false;
        scroll.wheel(direction, amount);
        return true;
    }

    @Override
    public ItemStack getStackForRecipeViewer() {
        WirelessCardZone zone = hovered();
        if (zone == null) return null;
        if (zone.subject instanceof WirelessCardPart part) return controller.view()
            .icon(part);
        if (zone.subject instanceof WirelessCardGroup group) return group.kindIcon;
        return zone.subject instanceof WirelessCardKind kind ? kind.icon : null;
    }

    @Override
    public boolean canHover() {
        return true;
    }

    @Override
    public boolean canClickThrough() {
        return false;
    }

    @Override
    public boolean canHoverThrough() {
        return false;
    }
}
