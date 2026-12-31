package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.GlStateManager;
import com.cleanroommc.modularui.widget.Widget;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Material;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorShortage extends Widget<ProjectorShortage> {

    private static final int COUNT_TICKS = 10, QUOTE_TICKS = 100, PITCH = 19, SHOWN = 8, LABEL_TOP = 9,
        LABEL_OVERHANG = 2, LABEL_COLOR = 0xFFFFFF;
    private static ProjectorStock stock = new ProjectorStock(QUOTE_TICKS);
    private static List<Lack> lacks = List.of();
    private static int waited, kinds, countedRevision = -1;

    private final ItemDrawable icon = new ItemDrawable();

    private record Lack(ItemStack stack, long count) {

        private String label() {
            return count < 1_000 ? Long.toString(count)
                : count < 1_000_000 ? count / 1_000 + "k" : count / 1_000_000 + "M";
        }
    }

    public ProjectorShortage() {
        size(ProjectorHud.INNER, ProjectorHud.ICON + LABEL_OVERHANG);
    }

    public static int kinds() {
        return kinds;
    }

    public static void clear() {
        stock = new ProjectorStock(QUOTE_TICKS);
        lacks = List.of();
        kinds = waited = 0;
        countedRevision = -1;
    }

    public static void quoted(int request, int[] kinds, int[] available, long reserved) {
        stock.quoted(request, kinds, available, reserved);
    }

    public static boolean update() {
        if (++waited < COUNT_TICKS) return false;
        waited = 0;
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        ProjectorPlan plan = ProjectorClient.plan;
        ProjectorStructure structure = ProjectorClient.structure;
        ProjectorCheck check = ProjectorClient.CHECK;
        if (player == null || player.capabilities.isCreativeMode
            || plan == null
            || plan.state != ProjectorPlan.State.LOCKED
            || structure == null
            || !check.scanned
            || check.materials.missing == 0 && check.materials.blocked == 0
            || check.structure != structure) return hide();
        stock.follow(plan, structure);
        if (!stock.onSite()) return hide();
        int location = ProjectorClient.activeSlot();
        stock.carry(player, location);
        if (stock.hasNetwork()) stock.ask(location);
        if (countedRevision == stock.revision()) return false;
        countedRevision = stock.revision();
        int total = 0;
        List<Lack> found = new ArrayList<>(SHOWN);
        for (Material material : structure.materials) {
            long shortfall = stock.shortfall(material);
            if (shortfall <= 0) continue;
            total++;
            // Keep ties in material order and count even the kinds beyond the visible row.
            int at = found.size();
            while (at > 0 && found.get(at - 1).count < shortfall) at--;
            if (at == SHOWN) continue;
            if (found.size() == SHOWN) found.remove(SHOWN - 1);
            found.add(at, new Lack(material.stack(), shortfall));
        }
        if (total == kinds && found.equals(lacks)) return false;
        kinds = total;
        lacks = found;
        return true;
    }

    private static boolean hide() {
        boolean visible = kinds > 0;
        if (countedRevision != -1) clear();
        return visible;
    }

    @Override
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int shown = lacks.size(), left = (getArea().width - (shown - 1) * PITCH - ProjectorHud.ICON) / 2;
        for (int i = 0; i < shown; i++) {
            Lack lack = lacks.get(i);
            int x = left + i * PITCH;
            icon.setItem(lack.stack())
                .draw(context, x, 0, ProjectorHud.ICON, ProjectorHud.ICON, widgetTheme.getTheme());
            GlStateManager.disableDepth();
            String label = i == SHOWN - 1 && kinds > SHOWN ? ProjectorHud.ELLIPSIS : lack.label();
            int right = x + ProjectorHud.ICON + LABEL_OVERHANG;
            font.drawStringWithShadow(label, right - font.getStringWidth(label), LABEL_TOP, LABEL_COLOR);
            GlStateManager.enableDepth();
        }
    }
}
