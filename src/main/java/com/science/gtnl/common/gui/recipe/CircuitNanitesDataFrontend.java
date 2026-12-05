package com.science.gtnl.common.gui.recipe;

import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.HEIGHT;
import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.WIDTH;
import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.format;
import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.percent;
import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.tr;
import static com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.RECIPE_X;
import static com.science.gtnl.common.gui.recipe.TreeDiagramNEIBoard.RECIPE_Y;

import java.util.Collections;
import java.util.List;

import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizons.modularui.api.drawable.IDrawable;
import com.gtnewhorizons.modularui.api.math.Pos2d;
import com.gtnewhorizons.modularui.api.screen.ModularWindow;
import com.gtnewhorizons.modularui.common.widget.DrawableWidget;
import com.gtnewhorizons.modularui.common.widget.SlotWidget;
import com.science.gtnl.common.circuit.nanite.NaniteProfile;
import com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.Sheet;
import com.science.gtnl.common.gui.recipe.NaniteGauge.Range;
import com.science.gtnl.utils.recipes.metadata.CircuitNanitesDataMetadata;

import gregtech.api.enums.GTValues;
import gregtech.api.recipe.BasicUIPropertiesBuilder;
import gregtech.api.recipe.NEIRecipePropertiesBuilder;
import gregtech.api.util.GTRecipe;
import gregtech.nei.GTNEIDefaultHandler;
import gregtech.nei.RecipeDisplayInfo;

public class CircuitNanitesDataFrontend extends GTNLRecipeFrontend implements IRecipeAreaHandler {

    public static final int GAP = 7, TEMPLATE_X = 5, TEMPLATE_Y = 11;

    private static final Pos2d BOARD_POSITION = position(TEMPLATE_X + RECIPE_X, TEMPLATE_Y + RECIPE_Y);
    private static final NaniteGauge[] GAUGES = NaniteGauge.values();

    public CircuitNanitesDataFrontend(BasicUIPropertiesBuilder ui, NEIRecipePropertiesBuilder nei) {
        super(
            ui.maxItemInputs(1)
                .maxItemOutputs(0)
                .maxFluidInputs(0)
                .maxFluidOutputs(0)
                .clearNEITransferRects(),
            nei);
    }

    @Override
    protected @NotNull NEIRecipePropertiesBuilder modifyNEIProperties(NEIRecipePropertiesBuilder nei) {
        return nei.recipeBackgroundSize(size(WIDTH, HEIGHT))
            .recipeBackgroundOffset(BOARD_POSITION)
            .unificateOutput(false);
    }

    @Override
    protected List<Slot> itemInputSlots(int count) {
        return slots(
            BOARD_POSITION.x + NaniteGaugePanel.CENTER_X - 9,
            BOARD_POSITION.y + NaniteGaugePanel.CENTER_Y - 9);
    }

    @Override
    protected @NotNull List<Slot> fluidInputSlots(int count) {
        return Collections.emptyList();
    }

    @Override
    public ModularWindow.@NotNull Builder createNEITemplate(GTNEIDefaultHandler.@NotNull NEITemplateContext ctx) {
        ModularWindow.Builder builder = ModularWindow.builder(neiProperties.recipeBackgroundSize);
        builder.widget(
            new DrawableWidget().setDrawable(new CircuitNanitesDataBoard(ctx.recipeSupplier))
                .setSize(WIDTH, HEIGHT)
                .setPos(ctx.windowOffset.add(BOARD_POSITION)));
        builder.widget(
            SlotWidget.phantom(ctx.itemInputsInventory, 0)
                .setBackground(IDrawable.EMPTY)
                .setPos(
                    getItemInputPositions(1).get(0)
                        .add(ctx.windowOffset))
                .setSize(18, 18));
        return builder;
    }

    @Override
    public void addGregTechLogo(ModularWindow.@NotNull Builder builder, @NotNull Pos2d windowOffset) {}

    @Override
    public void drawDescription(@NotNull RecipeDisplayInfo recipeInfo) {}

    @Override
    public void addAreaTooltip(GTRecipe recipe, int mouseX, int mouseY, List<String> tooltip) {
        int boardX = mouseX - RECIPE_X, boardY = mouseY - RECIPE_Y;
        NaniteGauge gauge = null;
        for (NaniteGauge candidate : GAUGES) {
            if (candidate.contains(boardX, boardY)) {
                gauge = candidate;
                break;
            }
        }
        if (gauge == null) return;
        Sheet sheet = CircuitNanitesDataBoard.sheet(recipe);
        if (sheet == null || sheet.profile() == null) return;
        tooltip.add(EnumChatFormatting.WHITE + gauge.caption());
        NaniteProfile profile = sheet.profile();
        switch (gauge) {
            case PARALLEL -> {
                tooltip.add(EnumChatFormatting.GOLD + String.valueOf(profile.parallel()));
                tooltip.add(
                    EnumChatFormatting.GRAY
                        + tr("tip.support", sheet.support()[0], sheet.support()[1], sheet.support()[2]));
            }
            case SPEED -> {
                double duration = profile.durationMultiplier();
                tooltip.add(EnumChatFormatting.AQUA + tr("tip.speed", percent(1 / duration), percent(duration)));
            }
            case POWER -> {
                double energy = profile.euMultiplier();
                tooltip.add(
                    EnumChatFormatting.GOLD + tr(
                        energy > 1 ? "tip.power_increase" : "tip.power",
                        percent(energy),
                        percent(Math.abs(1 - energy))));
            }
            case SUCCESS -> {
                double success = gauge.target(sheet);
                EnumChatFormatting color = success == 100 ? EnumChatFormatting.GREEN : EnumChatFormatting.GOLD;
                tooltip.add(color + gauge.display(success));
                tooltip.add(EnumChatFormatting.GRAY + tr("tip.success"));
            }
            case BONUS -> {
                boolean bonus = profile.bonusChance() > 0;
                tooltip.add(
                    (bonus ? EnumChatFormatting.LIGHT_PURPLE : EnumChatFormatting.GRAY)
                        + format(profile.bonusChance() * 100, 0)
                        + "%");
                tooltip.add(
                    EnumChatFormatting.GRAY
                        + (bonus ? tr("tip.bonus_on", format(profile.bonusFraction() * 100, 0)) : tr("tip.bonus_off")));
            }
            case MAINTENANCE -> {
                for (int stage = 0; stage < sheet.fluids().length; stage++) {
                    if (sheet.fluids()[stage] <= 0) continue;
                    tooltip.add(
                        EnumChatFormatting.GREEN + tr(
                            "tip.fluid",
                            fluidName(
                                sheet.fluidNames()
                                    .get(stage)),
                            NumberFormatUtil.formatFluid(sheet.fluids()[stage])));
                }
            }
            case TIER -> {
                tooltip.add(EnumChatFormatting.WHITE + "T" + profile.tier());
                tooltip.add(
                    EnumChatFormatting.GRAY + tr("craftable_range", GTValues.VN[0], GTValues.VN[sheet.highestTier()]));
            }
        }
        Range range = gauge.range(recipe.getMetadata(CircuitNanitesDataMetadata.INSTANCE));
        if (range != null) {
            if (range.maximum() > range.minimum()) {
                tooltip
                    .add(EnumChatFormatting.GRAY + tr("tip.range", percent(range.minimum()), percent(range.maximum())));
            }
            if (range.fullScale() != 1) {
                tooltip.add(EnumChatFormatting.DARK_GRAY + tr("tip.full_scale", percent(range.fullScale())));
            }
        }
    }

    @Override
    public boolean clickArea(GTRecipe recipe, int mouseX, int mouseY, int button) {
        return false;
    }

    private static String fluidName(String name) {
        Fluid fluid = FluidRegistry.getFluid(name);
        return fluid == null ? name : fluid.getLocalizedName(new FluidStack(fluid, 1));
    }
}
