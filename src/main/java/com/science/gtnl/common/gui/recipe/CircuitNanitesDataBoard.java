package com.science.gtnl.common.gui.recipe;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizons.modularui.api.drawable.IDrawable;
import com.gtnewhorizons.modularui.api.math.Pos2d;
import com.science.gtnl.common.circuit.CircuitTarget;
import com.science.gtnl.common.circuit.nanite.CircuitNanitePolicy;
import com.science.gtnl.common.circuit.nanite.CircuitNaniteRegistry;
import com.science.gtnl.common.circuit.nanite.NaniteEffects;
import com.science.gtnl.common.circuit.nanite.NaniteMaintenancePolicy;
import com.science.gtnl.common.circuit.nanite.NaniteMaintenanceRequirement;
import com.science.gtnl.common.circuit.nanite.NaniteParticipation;
import com.science.gtnl.common.circuit.nanite.NaniteProfile;
import com.science.gtnl.common.gui.modularui.TreeDiagramTheme;
import com.science.gtnl.common.gui.recipe.NaniteGauge.Range;
import com.science.gtnl.common.recipe.gtnl.CircuitNanitesDataRecipes;
import com.science.gtnl.utils.recipes.data.CircuitNanitesRecipeData;
import com.science.gtnl.utils.recipes.metadata.CircuitNanitesDataMetadata;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import gregtech.api.enums.GTValues;
import gregtech.api.util.GTRecipe;
import gregtech.nei.GTNEIDefaultHandler;

@EventBusSubscriber(side = Side.CLIENT)
public class CircuitNanitesDataBoard implements IDrawable {

    public static final int WIDTH = NaniteGaugePanel.WIDTH, HEIGHT = NaniteGaugePanel.HEIGHT;
    public static final int MIN_PARALLEL = CircuitNaniteRegistry.PARALLELS[0],
        MAX_PARALLEL = CircuitNaniteRegistry.PARALLELS[CircuitNaniteRegistry.PARALLELS.length - 1];

    private static final int ENTRY_MILLIS = 700;
    private static final NaniteGauge[] GAUGES = NaniteGauge.values();
    private static long frame;
    private static NaniteMaintenancePolicy maintenance;
    private static long[] tierFluids;

    private final Supplier<GTNEIDefaultHandler.CachedDefaultRecipe> recipe;
    private final Map<GTRecipe, Reading> readings = new IdentityHashMap<>();
    private CircuitNaniteRegistry registry;

    public CircuitNanitesDataBoard(Supplier<GTNEIDefaultHandler.CachedDefaultRecipe> recipe) {
        this.recipe = recipe;
    }

    @Desugar
    public record Sheet(String name, NaniteProfile profile, double failure, int[] support, List<String> fluidNames,
        long[] fluids, long fluidTotal, int highestTier) {}

    public static Sheet sheet(GTRecipe recipe) {
        if (recipe == null || recipe.mInputs == null || recipe.mInputs.length == 0 || recipe.mInputs[0] == null)
            return null;
        ItemStack stack = recipe.mInputs[0];
        CircuitNaniteRegistry registry = CircuitNanitesDataRecipes.loadedRegistry;
        NaniteProfile profile = registry == null ? null : registry.profile(stack);
        String name = stack.getDisplayName();
        if (profile == null) return new Sheet(name, null, 0, new int[3], List.of(), new long[3], 0, -1);
        CircuitNanitePolicy policy = new CircuitNanitePolicy();
        NaniteEffects support = policy
            .select(new NaniteProfile[] { profile, profile, profile, profile }, 1, Integer.MAX_VALUE);
        int[] contributions = new int[3];
        for (NaniteParticipation participant : support.participants()) {
            if (participant.slot() > 0) contributions[participant.slot() - 1] = participant.parallelContribution();
        }
        NaniteEffects alone = policy.select(new NaniteProfile[] { profile, null, null, null }, 1, Integer.MAX_VALUE);
        List<String> fluidNames = maintenance().fluids();
        long[] fluids = new long[fluidNames.size()];
        long total = 0;
        for (NaniteMaintenanceRequirement requirement : maintenance().requirements(alone)) {
            int index = fluidNames.indexOf(requirement.fluidName());
            if (index >= 0) fluids[index] = requirement.milliBucketsPerSecond();
            total += requirement.milliBucketsPerSecond();
        }
        return new Sheet(
            name,
            profile,
            alone.lossChance(),
            contributions,
            fluidNames,
            fluids,
            total,
            CircuitTarget.highestCircuitTier(profile.tier()));
    }

    public static NaniteMaintenancePolicy maintenance() {
        if (maintenance == null) maintenance = new NaniteMaintenancePolicy();
        return maintenance;
    }

    public static long tierFluids(int tier) {
        if (tierFluids == null) {
            long[] totals = new long[CircuitNaniteRegistry.PARALLELS.length];
            for (int k = 1; k <= totals.length; k++) {
                NaniteEffects effects = new NaniteEffects(null, List.of(new NaniteParticipation(0, k, 1)), 1, 0);
                for (NaniteMaintenanceRequirement requirement : maintenance().requirements(effects))
                    totals[k - 1] += requirement.milliBucketsPerSecond();
            }
            tierFluids = totals;
        }
        return tierFluids[tier - 1];
    }

    public static double logScale(double value, double low, double high) {
        return value <= low ? 0 : Math.log(value / low) / Math.log(high / low);
    }

    public static double parallelScale(int parallel) {
        return logScale(parallel, MIN_PARALLEL, MAX_PARALLEL);
    }

    public static double fluidScale(long amount) {
        return logScale(amount, tierFluids(1), tierFluids(CircuitNaniteRegistry.PARALLELS.length));
    }

    @SubscribeEvent
    public static void renderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) frame++;
    }

    @Override
    public void draw(float x, float y, float width, float height, float partialTicks) {
        GTNEIDefaultHandler.CachedDefaultRecipe cached = recipe.get();
        if (cached == null) return;
        CircuitNaniteRegistry current = CircuitNanitesDataRecipes.loadedRegistry;
        if (current != registry) {
            readings.clear();
            registry = current;
        }
        long now = Minecraft.getSystemTime();
        Reading reading = readings.get(cached.mRecipe);
        // NEI shares this drawable across all visible recipes, including stacked pages.
        if (reading == null || frame - reading.lastFrame > 1) {
            Sheet sheet = sheet(cached.mRecipe);
            if (sheet == null) return;
            reading = new Reading(sheet, cached.mRecipe.getMetadata(CircuitNanitesDataMetadata.INSTANCE), now);
            readings.put(cached.mRecipe, reading);
        }
        reading.lastFrame = frame;
        double t = Math.min(1, (now - reading.opened) / (double) ENTRY_MILLIS);
        double progress = 1 - (1 - t) * (1 - t) * (1 - t);
        float phase = now % TreeDiagramNEIBoard.LOOP_MILLIS / (float) TreeDiagramNEIBoard.LOOP_MILLIS;
        NaniteGaugePanel.current()
            .draw(x, y, reading.fractions, reading.ranges, progress, phase);
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int ink = TreeDiagramTheme.textColor(0xFF202A38);
        int muted = TreeDiagramTheme.textColor(0xFF45566A);
        centered(font, reading.footer, x + WIDTH / 2f, y + HEIGHT - 11, WIDTH - 12, ink);
        for (NaniteGauge gauge : GAUGES) {
            int i = gauge.ordinal();
            Pos2d center = gauge.center();
            String detail = "";
            String value = reading.finalText[i];
            if (reading.fractions != null) {
                if (gauge == NaniteGauge.TIER) {
                    detail = reading.voltageTier;
                } else {
                    if (t < 1) value = gauge.display(reading.targets[i] * progress);
                    if (gauge == NaniteGauge.MAINTENANCE) detail = NumberFormatUtil.getFluidUnit() + "/s";
                }
            }
            centered(font, value, x + center.x, y + center.y - (detail.isEmpty() ? 4 : 8), 27, ink);
            if (!detail.isEmpty()) centered(font, detail, x + center.x, y + center.y + 1, 22, muted);
            centered(font, reading.captions[i], x + center.x, y + gauge.captionY(), NaniteGauge.CAPTION_WIDTH, muted);
        }
    }

    private static void centered(FontRenderer font, String text, float cx, float y, int maxWidth, int color) {
        int width = font.getStringWidth(text);
        if (width == 0) return;
        float scale = Math.min(1, maxWidth / (float) width);
        GL11.glPushMatrix();
        GL11.glTranslatef(cx - width * scale / 2, y + (1 - scale) * 4, 0);
        GL11.glScalef(scale, scale, 1);
        font.drawString(text, 0, 0, color);
        GL11.glPopMatrix();
    }

    private static class Reading {

        private final long opened;
        private final String footer, voltageTier;
        private final String[] captions = new String[GAUGES.length], finalText = new String[GAUGES.length];
        private final double[] targets = new double[GAUGES.length], fractions;
        private final Range[] ranges = new Range[GAUGES.length];
        private long lastFrame;

        private Reading(Sheet sheet, CircuitNanitesRecipeData data, long opened) {
            this.opened = opened;
            boolean rated = sheet.profile() != null;
            voltageTier = rated ? GTValues.VN[sheet.highestTier()] : "";
            footer = rated ? sheet.name() : sheet.name() + " · " + tr("unrated");
            fractions = rated ? new double[GAUGES.length] : null;
            for (NaniteGauge gauge : GAUGES) {
                int i = gauge.ordinal();
                captions[i] = gauge.caption();
                if (rated) {
                    targets[i] = gauge.target(sheet);
                    Range range = gauge.range(data);
                    ranges[i] = range;
                    fractions[i] = range == null ? gauge.fraction(targets[i]) : range.fraction(targets[i]);
                    finalText[i] = gauge.display(targets[i]);
                } else {
                    finalText[i] = "—";
                }
            }
        }
    }

    public static String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("gtnl.tree_diagram.pool." + key, args);
    }

    public static String format(double value, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", value);
    }

    public static String percent(double multiplier) {
        return format(multiplier * 100, 1) + "%";
    }

}
