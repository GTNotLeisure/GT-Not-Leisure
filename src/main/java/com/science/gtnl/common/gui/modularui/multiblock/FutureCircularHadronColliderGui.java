package com.science.gtnl.common.gui.modularui.multiblock;

import static gregtech.api.enums.Mods.GregTech;
import static gregtech.api.metatileentity.BaseTileEntity.TOOLTIP_DELAY;
import static gregtech.common.gui.modularui.multiblock.MTELargeHadronColliderGui.format;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.fluids.FluidStack;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.value.IIntValue;
import com.cleanroommc.modularui.api.value.IStringValue;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.DynamicDrawable;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.IntValue;
import com.cleanroommc.modularui.value.LongValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.FluidDisplayWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.science.gtnl.common.gui.modularui.GTNLMultiBlockBaseGui;
import com.science.gtnl.common.machine.beam.ColliderBeam;
import com.science.gtnl.common.machine.beam.ColliderBeam.Booster;
import com.science.gtnl.common.machine.beam.ColliderProducts;
import com.science.gtnl.common.machine.multiblock.FutureCircularHadronCollider;

import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.modularui2.GTWidgetThemes;
import gregtech.common.tileentities.machines.multi.beamcrafting.LHCModule;
import gtnhlanth.common.beamline.Particle;

public class FutureCircularHadronColliderGui extends GTNLMultiBlockBaseGui<FutureCircularHadronCollider> {

    private static final String LHC = "GT5U.gui.text.LHC.";
    private static final String GUI = "gtnl.gui.lambda.";
    private final IntSyncValue[] targets = new IntSyncValue[ColliderProducts.MODULES.size()];
    private final IntSyncValue[] reaction = new IntSyncValue[3];
    private final LongValue collisionEV = new LongValue(2 * ColliderBeam.MAX_EV);
    private final Calculator calculator = new Calculator();
    private final DecimalFormat percent = new DecimalFormat("0.00%", DecimalFormatSymbols.getInstance(Locale.US));
    private LongSyncValue targetEV;
    private IntSyncValue cycles;
    private IntSyncValue booster;
    private IntSyncValue active;
    private LongSyncValue energy;
    private IntSyncValue rate;
    private LongSyncValue power;
    private IntSyncValue completed;
    private IntSyncValue mode;
    private IntSyncValue installedPorts;
    private IntSyncValue sendingPorts;
    private LongSyncValue output;
    private LongSyncValue converted;
    private int slot;

    public FutureCircularHadronColliderGui(FutureCircularHadronCollider machine) {
        super(machine);
    }

    @Override
    protected void registerSyncValues(PanelSyncManager sync) {
        super.registerSyncValues(sync);
        targetEV = new LongSyncValue(multiblock::getTargetEV, multiblock::setTargetEV).allowC2S();
        cycles = new IntSyncValue(multiblock::getMaxCycles, multiblock::setMaxCycles).allowC2S();
        booster = new IntSyncValue(
            () -> multiblock.getBooster()
                .ordinal(),
            multiblock::setBooster).allowC2S();
        active = new IntSyncValue(
            () -> multiblock.getActiveBooster()
                .ordinal());
        energy = new LongSyncValue(
            () -> (long) (multiblock.getBeam()
                .energyKeV() * 1000));
        rate = new IntSyncValue(
            () -> multiblock.getBeam()
                .rate());
        power = new LongSyncValue(() -> -multiblock.lEUt);
        completed = new IntSyncValue(
            () -> multiblock.getBeam()
                .cycles());
        mode = new IntSyncValue(() -> multiblock.isColliding() ? 1 : 0);
        ColliderProducts products = multiblock.getProducts();
        installedPorts = new IntSyncValue(() -> multiblock.mAdvancedOutputBeamline.size());
        sync.syncValue("installedPorts", installedPorts);
        sendingPorts = new IntSyncValue(products::sendingPorts);
        output = new LongSyncValue(products::total);
        converted = new LongSyncValue(products::converted);
        sync.syncValue("targetEV", targetEV);
        sync.syncValue("cycles", cycles);
        sync.syncValue("booster", booster);
        sync.syncValue("activeBooster", active);
        sync.syncValue("beamEV", energy);
        sync.syncValue("beamRate", rate);
        sync.syncValue("beamPower", power);
        sync.syncValue("completedCycles", completed);
        sync.syncValue("colliding", mode);
        sync.syncValue("sendingPorts", sendingPorts);
        sync.syncValue("outputRate", output);
        sync.syncValue("converted", converted);
        for (int i = 0; i < targets.length; i++) {
            int module = i;
            targets[i] = new IntSyncValue(() -> products.target(module), id -> products.target(module, id)).allowC2S();
            sync.syncValue("target" + i, targets[i]);
        }
        for (int i = 0; i < reaction.length; i++) {
            int index = i;
            reaction[i] = new IntSyncValue(() -> products.selection(index), id -> products.select(index, id))
                .allowC2S();
            sync.syncValue("reaction" + i, reaction[i]);
        }
        if (!sync.isClient()) {
            Runnable save = multiblock::markDirty;
            targetEV.setChangeListener(save);
            cycles.setChangeListener(save);
            booster.setChangeListener(save);
            for (IntSyncValue target : targets) target.setChangeListener(save);
            for (IntSyncValue value : reaction) value.setChangeListener(save);
        }
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager sync, ModularPanel parent) {
        return super.createTerminalTextWidget(sync, parent)
            .child(
                line(
                    () -> translateToLocalFormatted(
                        LHC + "beamenergykeV",
                        (energy.getLongValue() >= targetEV.getLongValue() ? EnumChatFormatting.GREEN
                            : EnumChatFormatting.RED) + format(energy.getLongValue()))).marginBottom(3))
            .child(
                line(() -> translateToLocal(LHC + "beamrate") + ": " + EnumChatFormatting.YELLOW + rate.getIntValue())
                    .marginBottom(3))
            .child(
                line(
                    () -> translateToLocalFormatted(
                        LHC + "powercost",
                        EnumChatFormatting.GOLD + format(power.getLongValue()))).marginBottom(3)
                            .tooltipDynamic(t -> t.addLine(IKey.str(power.getLongValue() + " EU/t")))
                            .tooltipAutoUpdate(true))
            .child(
                line(
                    () -> translateToLocal(LHC + "completedcycles") + ": "
                        + EnumChatFormatting.GRAY
                        + completed.getIntValue()
                        + "/"
                        + cycles.getIntValue()).marginBottom(3))
            .child(
                line(
                    () -> translateToLocalFormatted(
                        LHC + "status",
                        EnumChatFormatting.AQUA + translateToLocal(
                            LHC + (rate.getIntValue() == 0 ? "off"
                                : mode.getIntValue() == 0 ? "acceleratormode" : "collidermode")))));
    }

    private TextWidget<?> line(Supplier<String> text) {
        return new TextWidget<>(IKey.dynamic(text)).widgetTheme(GTWidgetThemes.DISPLAY_TEXT_WHITE)
            .setEnabledIf(w -> multiblock.mMachine);
    }

    @Override
    protected Flow createButtonColumn(ModularPanel parent, PanelSyncManager sync) {
        return super.createButtonColumn(parent, sync).child(
            toggle(sync, "settings", LHC + "setparams", icon("fluid_regulation_panel"), () -> settings(parent))
                .topRel(0));
    }

    @Override
    protected Flow createLeftPanelGapRow(ModularPanel parent, PanelSyncManager sync) {
        return Flow.row()
            .coverChildrenWidth()
            .fullHeight()
            .child(
                new TextWidget<>(
                    IKey.dynamic(
                        () -> translateToLocalFormatted(
                            GUI + "throughput",
                            sendingPorts.getIntValue(),
                            installedPorts.getIntValue(),
                            format(output.getLongValue()))))
                                .tooltipDynamic(t -> t.addLine(IKey.str(output.getLongValue() + "/s")))
                                .tooltipAutoUpdate(true));
    }

    @Override
    protected Flow createRightPanelGapRow(ModularPanel parent, PanelSyncManager sync) {
        return Flow.row()
            .coverChildrenWidth()
            .fullHeight()
            .child(
                toggle(
                    sync,
                    "fusion",
                    GUI + "fusion",
                    GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_COLLIDER,
                    () -> fusion(parent)))
            .child(
                toggle(
                    sync,
                    "probability",
                    "GT5U.gui.button.probtable",
                    icon("lhc_probtable"),
                    () -> probabilities(parent)))
            .child(
                toggle(
                    sync,
                    "calculator",
                    "GT5U.gui.button.calculator",
                    icon("lhc_calculator"),
                    () -> calculator.panel(parent)).marginLeft(4));
    }

    private static UITexture icon(String name) {
        return UITexture.fullImage(GregTech.ID, "gui/overlay_button/" + name);
    }

    private ButtonWidget<?> toggle(PanelSyncManager sync, String name, String key, IDrawable icon,
        Supplier<ModularPanel> factory) {
        IPanelHandler handler = sync.syncedPanel(name, true, (manager, data) -> factory.get());
        return new ButtonWidget<>().size(18)
            .overlay(icon)
            .onMousePressed(mouse -> {
                if (handler.isPanelOpen()) {
                    handler.closePanel();
                } else {
                    handler.openPanel();
                }
                return true;
            })
            .tooltipBuilder(t -> t.addLine(IKey.lang(key)))
            .tooltipShowUpTimer(TOOLTIP_DELAY);
    }

    private static ModularPanel popup(String name, ModularPanel parent) {
        return new ModularPanel(name).relative(parent)
            .coverChildren()
            .padding(6)
            .widgetTheme("backgroundPopup");
    }

    private static Flow column(String title) {
        return Flow.column()
            .coverChildren()
            .childPadding(2)
            .child(label(title));
    }

    private static TextWidget<?> label(String key) {
        return new TextWidget<>(IKey.lang(key)).textAlign(Alignment.CENTER);
    }

    private static TextFieldWidget number(IStringValue<?> value, long min, long max, int width) {
        return new TextFieldWidget().setTextAlignment(Alignment.CenterRight)
            .numbersLong(() -> min, () -> max)
            .size(width, 14)
            .value(value)
            .defaultNumber(min);
    }

    private ModularPanel settings(ModularPanel parent) {
        Flow form = parameters(column(LHC + "setparams"), targetEV, cycles, booster);
        form.child(new TextWidget<>(IKey.dynamic(() -> {
            if (rate.getIntValue() > 0 && active.getIntValue() != booster.getIntValue()) {
                return EnumChatFormatting.RED + translateToLocal(GUI + "boostmode.restart");
            }
            return format(
                Booster.at(booster.getIntValue())
                    .liters(rate.getIntValue()))
                + " L/s";
        })));
        return popup("settings", parent).leftRel(1)
            .topRel(0.5f, -44, 1f)
            .child(form);
    }

    private static Flow parameters(Flow form, IStringValue<?> target, IStringValue<?> count, IIntValue<?> selection) {
        Flow fluids = Flow.row()
            .coverChildren()
            .childPadding(2);
        for (Booster option : Booster.values()) {
            ButtonWidget<?> button = choice(
                () -> selection.getIntValue() == option.ordinal(),
                () -> selection.setIntValue(option.ordinal())).size(16);
            FluidStack fluid = option.required(1);
            if (fluid == null) {
                button.overlay(GTGuiTextures.OVERLAY_BUTTON_CROSS)
                    .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + "boostmode.none")));
            } else {
                button.child(
                    new FluidDisplayWidget().value(fluid)
                        .displayAmount(false)
                        .disableThemeBackground(true)
                        .disableHoverThemeBackground(true)
                        .size(16))
                    .tooltipBuilder(t -> {
                        t.addLine(IKey.str(fluid.getLocalizedName()));
                        t.addLine(IKey.lang(GUI + "boost", option.startGeV, option.exponent, option.divisor));
                    });
            }
            fluids.child(button);
        }
        return form.child(label(LHC + "targetbeamenergyeV"))
            .child(number(target, 1, ColliderBeam.MAX_EV, 126))
            .child(label(LHC + "maxaccelerationcycles"))
            .child(number(count, 0, ColliderBeam.MAX_CYCLES, 56))
            .child(label(GUI + "boostmode"))
            .child(fluids);
    }

    private static ButtonWidget<?> choice(BooleanSupplier selected, Runnable action) {
        return new ButtonWidget<>().size(18)
            .background(
                new DynamicDrawable(
                    () -> selected.getAsBoolean() ? GTGuiTextures.BUTTON_STANDARD_PRESSED
                        : GTGuiTextures.BUTTON_STANDARD))
            .onMousePressed(mouse -> {
                action.run();
                return true;
            });
    }

    private ModularPanel probabilities(ModularPanel parent) {
        Flow header = Flow.row()
            .coverChildren()
            .child(new TextWidget<>(IKey.str("")).size(18, 14));
        for (String name : new String[] { "E", "W", "S", "G" }) {
            header.child(
                new TextWidget<>(IKey.str(name)).size(40, 14)
                    .textAlign(Alignment.CENTER));
        }
        ListWidget<IWidget, ?> table = new ListWidget<>();
        for (Particle particle : Particle.VALUES) {
            Flow row = Flow.row()
                .coverChildren()
                .child(
                    new ButtonWidget<>().size(18)
                        .overlay(particle.getTexture())
                        .tooltipBuilder(t -> t.addLine(IKey.str(particle.getLocalisedName()))));
            for (int module = 0; module < targets.length; module++) {
                row.child(probability(module, particle));
            }
            table.child(row);
        }
        return popup("probability", parent).leftRel(1)
            .topRel(0.5f, -42, 0f)
            .child(
                column(LHC + "probtable.title").child(label(LHC + "probtable.collisionenergyeV"))
                    .child(number(collisionEV, 0, 2 * ColliderBeam.MAX_EV, 126))
                    .child(header)
                    .child(table.size(190, 126))
                    .child(label(GUI + "target")));
    }

    private IWidget probability(int module, Particle particle) {
        if (!ColliderProducts.MODULES.get(module).acceptedParticles.contains(particle)) {
            return new TextWidget<>(IKey.str("--")).size(40, 18)
                .textAlign(Alignment.CENTER);
        }
        IntSyncValue target = targets[module];
        BooleanSupplier selected = () -> target.getIntValue() == particle.getId();
        return choice(selected, () -> target.setIntValue(selected.getAsBoolean() ? -1 : particle.getId())).size(40, 18)
            .overlay(IKey.dynamic(new Supplier<>() {

                private int lastTarget;
                private long lastEnergy;
                private String text;

                @Override
                public String get() {
                    if (text == null || lastTarget != target.getIntValue()
                        || lastEnergy != collisionEV.getLongValue()) {
                        lastTarget = target.getIntValue();
                        lastEnergy = collisionEV.getLongValue();
                        text = (selected.getAsBoolean() ? EnumChatFormatting.DARK_GREEN.toString() : "") + percent
                            .format(ColliderProducts.probability(module, particle, lastTarget, lastEnergy / 1000D));
                    }
                    return text;
                }
            }))
            .tooltipBuilder(t -> t.addLine(IKey.str(particle.getLocalisedName())));
    }

    private ModularPanel fusion(ModularPanel parent) {
        Flow formula = Flow.row()
            .coverChildren()
            .childPadding(4);
        for (int i = 0; i < reaction.length; i++) {
            int index = i;
            if (i > 0) formula.child(new TextWidget<>(IKey.str(i == 1 ? "+" : "→")));
            formula.child(choice(() -> slot == index, () -> slot = index).overlay(new DynamicDrawable(() -> {
                int id = reaction[index].getIntValue();
                return id < 0 ? IKey.str("?") : Particle.VALUES[id].getTexture();
            })));
        }
        Flow content = column(GUI + "fusion").child(formula)
            .child(new TextWidget<>(IKey.dynamic(() -> translateToLocal(GUI + "slot." + slot))));
        Flow row = Flow.row()
            .coverChildren();
        int count = 0;
        for (Particle p : LHCModule.AllParticles.acceptedParticles) {
            row.child(
                choice(() -> reaction[slot].getIntValue() == p.getId(), () -> choose(p))
                    .overlay(
                        new DynamicDrawable(() -> allowed(p) ? p.getTexture() : GTGuiTextures.OVERLAY_BUTTON_CROSS))
                    .tooltipBuilder(
                        t -> t.addLine(IKey.lang(GUI + "grade", p.getLocalisedName(), ColliderProducts.grade(p)))));
            if (++count % 5 == 0) {
                content.child(row);
                row = Flow.row()
                    .coverChildren();
            }
        }
        if (count % 5 != 0) content.child(row);
        return popup("fusion", parent).rightRel(1)
            .topRel(0.5f, 10, 0f)
            .child(
                content.child(label(GUI + "ratio"))
                    .child(
                        new TextWidget<>(
                            IKey.dynamic(
                                () -> translateToLocalFormatted(
                                    GUI + "output",
                                    format(output.getLongValue()),
                                    format(converted.getLongValue())))))
                    .child(
                        new ButtonWidget<>().size(94, 16)
                            .overlay(IKey.lang(GUI + "clear"))
                            .onMousePressed(mouse -> {
                                for (IntSyncValue value : reaction) value.setIntValue(-1);
                                slot = 0;
                                return true;
                            })));
    }

    private boolean allowed(Particle particle) {
        return ColliderProducts.allowed(slot, particle, reaction[0].getIntValue(), reaction[1].getIntValue());
    }

    private void choose(Particle particle) {
        if (!allowed(particle)) return;
        reaction[slot].setIntValue(particle.getId());
        slot = reaction[0].getIntValue() < 0 ? 0 : reaction[1].getIntValue() < 0 ? 1 : 2;
    }

    private static class Calculator {

        private final LongValue input = new LongValue(100_000_000);
        private final IntValue rate = new IntValue(1000);
        private final LongValue target = new LongValue(1_000_000_000);
        private final IntValue count = new IntValue(10);
        private final IntValue booster = new IntValue(0);
        private Forecast last;
        private String result;

        private ModularPanel panel(ModularPanel parent) {
            Flow form = column(LHC + "calc.title").child(label(LHC + "calc.inputbeamenergyeV"))
                .child(number(input, 1, ColliderBeam.MAX_EV, 126))
                .child(label(LHC + "calc.inputbeamrate"))
                .child(number(rate, 1, ColliderBeam.MAX_RATE, 86));
            return popup("calculator", parent).rightRel(1)
                .topRel(0.5f, 8, 1f)
                .child(
                    parameters(form, target, count, booster).child(label(GUI + "forecast"))
                        .child(new TextWidget<>(IKey.dynamic(this::forecast)).textAlign(Alignment.CENTER)));
        }

        private String forecast() {
            Booster selected = Booster.at(booster.getIntValue());
            if (last == null || last.input() != input.getLongValue()
                || last.rate() != rate.getIntValue()
                || last.target() != target.getLongValue()
                || last.cycles() != count.getIntValue()
                || last.booster() != selected) {
                last = new Forecast(
                    input.getLongValue(),
                    rate.getIntValue(),
                    target.getLongValue(),
                    count.getIntValue(),
                    selected);
                result = last.calculate();
            }
            return result;
        }
    }

    private record Forecast(long input, int rate, long target, int cycles, Booster booster) {

        private String calculate() {
            ColliderBeam beam = ColliderBeam.start(input / 1000D, rate, booster);
            for (int i = 0; i < cycles; i++) beam = beam.advance(target, booster);
            long draw = beam.power();
            String power = draw == Long.MAX_VALUE ? ">" + format(Long.MAX_VALUE) : format(draw);
            return EnumChatFormatting.DARK_GREEN + format((long) (beam.energyKeV() * 2000))
                + "eV | "
                + format(beam.rate())
                + "\n"
                + EnumChatFormatting.GOLD
                + power
                + " EU/t | "
                + format(booster.liters(beam.rate()))
                + " L/s";
        }
    }
}
