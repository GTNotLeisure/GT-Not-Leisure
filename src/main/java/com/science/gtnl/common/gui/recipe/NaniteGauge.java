package com.science.gtnl.common.gui.recipe;

import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.fluidScale;
import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.parallelScale;
import static com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.percent;

import java.util.Locale;

import com.github.bsideup.jabel.Desugar;
import com.gtnewhorizons.modularui.api.math.Pos2d;
import com.science.gtnl.common.circuit.nanite.CircuitNaniteRegistry;
import com.science.gtnl.common.circuit.nanite.NaniteEffects;
import com.science.gtnl.common.gui.recipe.CircuitNanitesDataBoard.Sheet;
import com.science.gtnl.utils.recipes.data.CircuitNanitesRecipeData;

public enum NaniteGauge {

    PARALLEL("nanite"),
    SPEED("cu"),
    POWER("power"),
    SUCCESS("success"),
    BONUS("item"),
    MAINTENANCE("fluid"),
    TIER("tier");

    public static final int RADIUS = 17;
    public static final int SCALE_RADIUS = RADIUS + 5;
    public static final int CAPTION_WIDTH = 44;
    public static final double SPEED_FULL_SCALE = 2.5;
    private static final int ORBIT_RADIUS = 60;
    private static final Pos2d[] CENTERS = layout();
    public final String net;
    private final String captionKey;

    private NaniteGauge(String net) {
        this.net = net;
        captionKey = "row." + name().toLowerCase(Locale.ROOT);
    }

    private static Pos2d[] layout() {
        int count = values().length;
        Pos2d[] centers = new Pos2d[count];
        for (int i = 0; i < count; i++) {
            double angle = 2 * Math.PI * i / count;
            centers[i] = new Pos2d(
                NaniteGaugePanel.CENTER_X + (int) Math.round(ORBIT_RADIUS * Math.sin(angle)),
                NaniteGaugePanel.CENTER_Y - (int) Math.round(ORBIT_RADIUS * Math.cos(angle)));
        }
        return centers;
    }

    public Pos2d center() {
        return CENTERS[ordinal()];
    }

    public String caption() {
        return CircuitNanitesDataBoard.tr(captionKey);
    }

    public int captionY() {
        int y = center().y;
        return y < NaniteGaugePanel.CENTER_Y ? y - SCALE_RADIUS - 11 : y + SCALE_RADIUS + 2;
    }

    public boolean contains(int mouseX, int mouseY) {
        Pos2d center = center();
        int dx = mouseX - center.x, dy = mouseY - center.y;
        return dx * dx + dy * dy <= SCALE_RADIUS * SCALE_RADIUS
            || Math.abs(dx) <= CAPTION_WIDTH / 2 && mouseY >= captionY() && mouseY < captionY() + 9;
    }

    public double target(Sheet sheet) {
        return switch (this) {
            case PARALLEL -> sheet.profile()
                .parallel();
            case SPEED -> 1 / sheet.profile()
                .durationMultiplier();
            case POWER -> sheet.profile()
                .euMultiplier();
            case SUCCESS -> NaniteEffects.successChance(sheet.failure()) * 100;
            case BONUS -> sheet.profile()
                .bonusChance() * 100;
            case MAINTENANCE -> sheet.fluidTotal();
            case TIER -> sheet.profile()
                .tier();
        };
    }

    public String display(double value) {
        return switch (this) {
            case PARALLEL, MAINTENANCE -> Long.toString(Math.round(value));
            case SPEED, POWER -> percent(value);
            case SUCCESS, BONUS -> Math.round(value) + "%";
            case TIER -> "T" + (int) value;
        };
    }

    public double fraction(double target) {
        double fraction = switch (this) {
            case PARALLEL -> Math.max(0.02, parallelScale((int) target));
            case SPEED -> target / SPEED_FULL_SCALE;
            case POWER -> target;
            case SUCCESS, BONUS -> target / 100;
            case MAINTENANCE -> target > 0 ? Math.max(0.03, fluidScale((long) target)) : 0;
            case TIER -> target / CircuitNaniteRegistry.PARALLELS.length;
        };
        return Math.max(0, Math.min(1, fraction));
    }

    public Range range(CircuitNanitesRecipeData data) {
        if (data == null || data.nantiesTier <= 0) return null;
        return switch (this) {
            case SPEED -> Range.of(1 / data.speedBoostMax, 1 / data.speedBoostMin, SPEED_FULL_SCALE);
            case POWER -> Range.of(data.euModifierMin, data.euModifierMax, 1);
            default -> null;
        };
    }

    @Desugar
    public record Range(double minimum, double maximum, double fullScale) {

        private static Range of(double minimum, double maximum, double standardScale) {
            if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum < 0 || maximum < minimum) return null;
            double fullScale = maximum > standardScale ? Math.ceil(maximum * 10) / 10 : standardScale;
            return new Range(minimum, maximum, fullScale);
        }

        public double fraction(double value) {
            return Math.max(0, Math.min(1, value / fullScale));
        }
    }
}
