package com.science.gtnl.common.gui.modularui;

import static net.minecraft.util.StatCollector.translateToLocal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.sync.DynamicLinkedSyncHandler;
import com.cleanroommc.modularui.value.sync.GenericListSyncHandler;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.DynamicSyncedWidget;
import com.cleanroommc.modularui.widgets.FluidDisplayWidget;
import com.cleanroommc.modularui.widgets.ItemDisplayWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.gtnhlib.util.numberformatting.options.CompactOptions;
import com.gtnewhorizon.gtnhlib.util.numberformatting.options.FormatOptions;
import com.gtnewhorizons.modularui.common.internal.network.NetworkUtils;
import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.modularui2.GTWidgetThemes;
import gregtech.api.util.GTUtility;

public class MachineOutputGui {

    private static final FormatOptions FULL_NUMBERS = new FormatOptions().disableExponentialFormatting();
    private static final CompactOptions COMPACT_NUMBERS = new CompactOptions().disableExponentialFormatting();

    private final IntSupplier duration;
    private final BooleanSupplier showRates;

    public MachineOutputGui(IntSupplier duration, BooleanSupplier showRates) {
        this.duration = duration;
        this.showRates = showRates;
    }

    public static GenericListSyncHandler<MachineOutput<ItemStack>> items(
        Supplier<List<MachineOutput<ItemStack>>> getter) {
        return new GenericListSyncHandler<>(
            getter,
            null,
            buffer -> new MachineOutput<>(NetworkUtils.readItemStack(buffer), buffer.readLong()),
            (buffer, output) -> {
                NetworkUtils.writeItemStack(buffer, output.stack());
                buffer.writeLong(output.amount());
            },
            (a, b) -> a.amount() == b.amount() && ItemStack.areItemStacksEqual(a.stack(), b.stack()),
            output -> output);
    }

    public static GenericListSyncHandler<MachineOutput<FluidStack>> fluids(
        Supplier<List<MachineOutput<FluidStack>>> getter) {
        return new GenericListSyncHandler<>(
            getter,
            null,
            buffer -> new MachineOutput<>(NetworkUtils.readFluidStack(buffer), buffer.readLong()),
            (buffer, output) -> {
                NetworkUtils.writeFluidStack(buffer, output.stack());
                buffer.writeLong(output.amount());
            },
            (a, b) -> a.amount() == b.amount() && a.stack()
                .isFluidEqual(b.stack()),
            output -> output);
    }

    public static IWidget recipeInfo(PanelSyncManager manager, BooleanSupplier showRates) {
        IntSyncValue ticks = manager.findSyncHandler("maxProgressTime", IntSyncValue.class);
        MachineOutputGui gui = new MachineOutputGui(ticks::getIntValue, showRates);
        return Flow.column()
            .widthRel(0.85f)
            .coverChildrenHeight(0)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(gui.rows(manager, "itemOutput", 0))
            .child(gui.rows(manager, "fluidOutput", 0));
    }

    @SuppressWarnings("unchecked")
    public DynamicSyncedWidget<?> rows(PanelSyncManager manager, String name, int id) {
        GenericListSyncHandler<MachineOutput<?>> outputs = manager
            .findSyncHandler(name, id, GenericListSyncHandler.class);
        return new DynamicSyncedWidget<>().fullWidth()
            .coverChildrenHeight(0)
            .syncHandler(new DynamicLinkedSyncHandler<>(outputs).widgetProvider((panel, value) -> {
                Flow rows = Flow.column()
                    .fullWidth()
                    .coverChildrenHeight(0);
                if (panel.isClient()) {
                    value.getValue()
                        .stream()
                        .sorted(
                            Comparator.comparingLong(MachineOutput<?>::amount)
                                .reversed()
                                .thenComparing(output -> name(output.stack())))
                        .forEach(output -> rows.child(row(output)));
                }
                return rows;
            }));
    }

    private static String name(Object stack) {
        return stack instanceof ItemStack item ? item.getDisplayName() : ((FluidStack) stack).getLocalizedName();
    }

    private IWidget row(MachineOutput<?> output) {
        boolean fluid = output.stack() instanceof FluidStack;
        String name = EnumChatFormatting.AQUA + name(output.stack());
        long amount = output.amount();
        String quantity = StatCollector.translateToLocalFormatted(
            fluid ? "GT5U.gui.text.fluid_amount_display" : "GT5U.gui.text.item_amount_display",
            "",
            GTUtility.formatShortenedLong(amount));
        IWidget icon = output.stack() instanceof ItemStack item ? new ItemDisplayWidget().item(item)
            .disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .displayAmount(false)
            .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
            .size(14)
            .marginRight(2)
            : new FluidDisplayWidget().value((FluidStack) output.stack())
                .disableThemeBackground(true)
                .disableHoverThemeBackground(true)
                .displayAmount(false)
                .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
                .size(14)
                .marginRight(2);
        return Flow.row()
            .fullWidth()
            .height(15)
            .child(icon)
            .child(
                Flow.column()
                    .expanded()
                    .coverChildrenHeight(0)
                    .crossAxisAlignment(Alignment.CrossAxis.START)
                    .child(
                        IKey.str(name)
                            .asWidget()
                            .height(8)
                            .scale(0.75f)
                            .fullWidth()
                            .textAlign(Alignment.CenterLeft))
                    .child(
                        IKey.dynamic(() -> quantity + shortRate(fluid, amount))
                            .asWidget()
                            .height(6)
                            .scale(0.6f)
                            .fullWidth()
                            .textAlign(Alignment.CenterLeft))
                    .tooltipDynamic(
                        tooltip -> addOutputTooltip(
                            tooltip,
                            name,
                            fluid,
                            amount,
                            showRates.getAsBoolean() ? duration.getAsInt() : 0))
                    .tooltipAutoUpdate(true));
    }

    public static void addOutputTooltip(RichTooltip tooltip, String name, boolean fluid, long amount, int ticks) {
        boolean full = Interactable.hasShiftDown();
        String unit = fluid ? " L" : "";
        tooltip.addLine(name);
        addQuantity(tooltip, "GT5U.gui.text.amount", amount, unit, full);
        if (ticks > 0) {
            BigDecimal total = BigDecimal.valueOf(amount);
            BigDecimal duration = BigDecimal.valueOf(ticks);
            addRate(tooltip, "GT5U.gui.text.per_tick", total, duration, 1, unit, full);
            addRate(tooltip, "GT5U.gui.text.per_second", total, duration, 20, unit, full);
            addRate(tooltip, "GT5U.gui.text.per_minute", total, duration, 1_200, unit, full);
            addRate(tooltip, "GT5U.gui.text.per_hour", total, duration, 72_000, unit, full);
            addRate(tooltip, "GT5U.gui.text.per_day", total, duration, 1_728_000, unit, full);
        }
        if (!full) tooltip.addLine(IKey.lang("modularui2.tooltip.shift"));
    }

    private static void addRate(RichTooltip tooltip, String label, BigDecimal total, BigDecimal duration, int ticks,
        String unit, boolean full) {
        BigDecimal rate = total.multiply(BigDecimal.valueOf(ticks))
            .divide(duration, 2, RoundingMode.HALF_UP);
        addQuantity(tooltip, label, rate, unit, full);
    }

    private static void addQuantity(RichTooltip tooltip, String label, Number value, String unit, boolean full) {
        String text = full ? NumberFormatUtil.formatNumber(value, FULL_NUMBERS)
            : NumberFormatUtil.formatNumberCompact(value, COMPACT_NUMBERS);
        tooltip.addLine(translateToLocal(label) + " " + EnumChatFormatting.GOLD + text + unit);
    }

    private String shortRate(boolean fluid, long amount) {
        int ticks = duration.getAsInt();
        return showRates.getAsBoolean() && ticks > 0 ? GTUtility.appendRate(fluid, amount, true, ticks) : "";
    }
}
