package com.science.gtnl.common.gui.modularui.multiblock;

import static gregtech.api.metatileentity.BaseTileEntity.TOOLTIP_DELAY;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable.DrawableWidget;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.DynamicLinkedSyncHandler;
import com.cleanroommc.modularui.value.sync.GenericListSyncHandler;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.sizer.Unit;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.DynamicSyncedWidget;
import com.cleanroommc.modularui.widgets.FluidDisplayWidget;
import com.cleanroommc.modularui.widgets.ItemDisplayWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.SlotGroupWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.layout.Grid;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.gtnhlib.util.numberformatting.options.CompactOptions;
import com.gtnewhorizons.modularui.api.NumberFormatMUI;
import com.gtnewhorizons.modularui.common.internal.network.NetworkUtils;
import com.science.gtnl.common.gui.modularui.GTNLMultiBlockBaseGui;
import com.science.gtnl.common.machine.multiblock.ZetaBeamSynthesisTower;

import gregtech.api.enums.GTValues;
import gregtech.api.metatileentity.implementations.gui.ItemDisplayKey;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.modularui2.GTGuis;
import gregtech.api.modularui2.GTWidgetThemes;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.GTUtility;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gtnhlanth.common.beamline.Particle;

public class ZetaBeamSynthesisTowerGui extends GTNLMultiBlockBaseGui<ZetaBeamSynthesisTower> {

    private static final String PREFIX = "gtnl.gui.zeta_beam_synthesis.";
    private static final String PARTICLE_PANEL = "synthesisParticlePanel";
    private static final String CLEAR_PARTICLE = "synthesisClearParticle";
    private static final CompactOptions COUNT_FORMAT = new CompactOptions().setDecimalPlaces(1)
        .disableExponentialFormatting();
    private static final String[] STATES = { "running", "waiting_beam", "waiting_computation", "waiting_power",
        "output_blocked", "paused" };
    private final int[][] workerValues = new int[ZetaBeamSynthesisTower.WORKER_COUNT][5];
    private final long[][] workerResources = new long[ZetaBeamSynthesisTower.WORKER_COUNT][4];
    private final NumberFormatMUI timeFormat = new NumberFormatMUI();
    private final NumberFormatMUI percentFormat = new NumberFormatMUI();
    private int totalParallel;
    private long usedParallel;
    private long suppliedComputation;
    private long reservedComputation;
    private long usedComputation;

    public ZetaBeamSynthesisTowerGui(ZetaBeamSynthesisTower multiblock) {
        super(multiblock);
        for (int[] values : workerValues) values[3] = -1;
        timeFormat.setMinimumFractionDigits(2);
        timeFormat.setMaximumFractionDigits(2);
        percentFormat.setMinimumFractionDigits(1);
        percentFormat.setMaximumFractionDigits(1);
    }

    @Override
    protected int getBasePanelWidth() {
        return 340;
    }

    @Override
    protected int getBasePanelHeight() {
        return getTerminalRowHeight() + 109;
    }

    @Override
    protected int getTerminalRowWidth() {
        return getBasePanelWidth() - 8;
    }

    @Override
    protected int getTerminalRowHeight() {
        return 300;
    }

    @Override
    protected ModularPanel getBasePanel(PosGuiData guiData, PanelSyncManager syncManager, UISettings uiSettings) {
        ModularPanel panel = super.getBasePanel(guiData, syncManager, uiSettings);
        return panel.width(
            () -> Math.min(
                getBasePanelWidth(),
                panel.getScreen()
                    .getScreenArea().width - 48),
            Unit.Measure.PIXEL)
            .height(
                () -> Math.min(
                    getBasePanelHeight(),
                    panel.getScreen()
                        .getScreenArea().height - 32),
                Unit.Measure.PIXEL);
    }

    @Override
    public Flow createMainColumn(ModularPanel panel, PanelSyncManager syncManager) {
        return super.createMainColumn(panel, syncManager).sizeRel(1, 1);
    }

    @Override
    protected Flow createTerminalRow(ModularPanel panel, PanelSyncManager syncManager) {
        return Flow.row()
            .fullWidth()
            .expanded()
            .child(createTerminalParentWidget(panel, syncManager));
    }

    @Override
    protected ParentWidget<?> createTerminalParentWidget(ModularPanel panel, PanelSyncManager syncManager) {
        return new ParentWidget<>().sizeRel(1, 1)
            .padding(4)
            .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
            .child(
                createTerminalTextWidget(syncManager, panel).sizeRel(1, 1)
                    .collapseDisabledChild())
            .childIf(
                multiblock.supportsTerminalRightCornerColumn(),
                () -> createTerminalRightCornerColumn(panel, syncManager))
            .childIf(
                multiblock.supportsTerminalLeftCornerColumn(),
                () -> createTerminalLeftCornerColumn(panel, syncManager));
    }

    @Override
    protected IWidget createInventoryRow(ModularPanel panel, PanelSyncManager syncManager) {
        return Flow.row()
            .fullWidth()
            .height(76)
            .childIf(
                multiblock.doesBindPlayerInventory(),
                () -> SlotGroupWidget.playerInventory(false)
                    .leftRel(0.5f))
            .child(createButtonColumn(panel, syncManager));
    }

    @Override
    protected ButtonWidget<?> createPowerPanelButton(PanelSyncManager syncManager, ModularPanel parent) {
        return super.createPowerPanelButton(syncManager, parent).onUpdateListener(button -> {
            ModularPanel powerPanel = parent.getScreen()
                .getPanelManager()
                .getOpenPanel("powerPanel");
            if (powerPanel == null || powerPanel.getArea()
                .ex()
                <= parent.getScreen()
                    .getScreenArea().width)
                return;
            // The native panel opens to the right of a standard-width controller.
            powerPanel.left(
                () -> Math.min(
                    parent.getArea().width,
                    parent.getScreen()
                        .getScreenArea().width - parent.getArea().x
                        - powerPanel.getArea().width),
                Unit.Measure.PIXEL);
            powerPanel.scheduleResize();
        });
    }

    @Override
    protected Flow createButtonColumn(ModularPanel parent, PanelSyncManager syncManager) {
        IPanelHandler infoPanel = syncManager.syncedPanel(PARTICLE_PANEL, true, (manager, handler) -> {
            manager.registerSyncedAction(CLEAR_PARTICLE, false, true, buffer -> {
                int id = buffer.readVarIntFromBuffer();
                if (id >= 0 && id < Particle.VALUES.length)
                    multiblock.clearBufferedParticle(Particle.getParticleFromId(id));
            });
            Grid grid = new Grid().gridOfWidthElements(
                5,
                Arrays.asList(Particle.VALUES),
                (x, y, index, particle) -> new ButtonWidget<>().overlay(particle.getTexture())
                    .onMousePressed(button -> {
                        manager
                            .callSyncedAction(CLEAR_PARTICLE, buffer -> buffer.writeVarIntToBuffer(particle.getId()));
                        return true;
                    }))
                .coverChildren()
                .minElementMarginBottom(2);
            return GTGuis.createPopUpPanel(PARTICLE_PANEL)
                .size(110, 160)
                .child(
                    Flow.column()
                        .coverChildren()
                        .horizontalCenter()
                        .marginTop(20)
                        .childPadding(10)
                        .child(
                            IKey.lang("gt.blockmachines.multimachine.beamcrafting.beamcrafter.dumpbuffer")
                                .asWidget()
                                .textAlign(Alignment.CENTER))
                        .child(grid));
        });
        return super.createButtonColumn(parent, syncManager).child(
            new ButtonWidget<>().overlay(GTGuiTextures.OVERLAY_BUTTON_CYCLIC)
                .onMousePressed(button -> {
                    if (infoPanel.isPanelOpen()) infoPanel.closePanel();
                    else infoPanel.openPanel();
                    return true;
                })
                .tooltipBuilder(tooltip -> tooltip.addLine(IKey.lang("GT5U.gui.button.machineinfo")))
                .tooltipShowUpTimer(TOOLTIP_DELAY));
    }

    @Override
    protected void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        syncManager.syncValue(
            "synthesisTotalParallel",
            new IntSyncValue(multiblock::getGuiTotalParallel, value -> totalParallel = value));
        syncManager.syncValue(
            "synthesisUsedParallel",
            new LongSyncValue(multiblock::getGuiUsedParallel, value -> usedParallel = value));
        syncManager.syncValue(
            "synthesisSupply",
            new LongSyncValue(multiblock::getGuiAvailableComputation, value -> suppliedComputation = value));
        syncManager.syncValue(
            "synthesisDemand",
            new LongSyncValue(multiblock::getGuiReservedComputation, value -> reservedComputation = value));
        syncManager.syncValue(
            "synthesisConsumption",
            new LongSyncValue(multiblock::getGuiUsedComputation, value -> usedComputation = value));
        for (Particle particle : Particle.VALUES) {
            int id = particle.getId();
            syncManager
                .syncValue("synthesisParticle", id, new LongSyncValue(() -> multiblock.getGuiBufferedParticle(id)));
        }
        for (int index = 0; index < ZetaBeamSynthesisTower.WORKER_COUNT; index++) {
            int slot = index;
            registerWorkerOutputs(syncManager, slot);
            syncManager
                .syncValue("synthesisPowerLoss", slot, new BooleanSyncValue(() -> multiblock.hasWorkerPowerLoss(slot)));
            syncManager.syncValue(
                "synthesisParticleA",
                slot,
                new IntSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .particleA()));
            syncManager.syncValue(
                "synthesisParticleB",
                slot,
                new IntSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .particleB()));
            syncManager.syncValue(
                "synthesisEnergy" + slot,
                new LongSyncValue(
                    () -> multiblock.getGuiWorkerEnergyPerTick(slot),
                    value -> workerResources[slot][3] = value));
            syncManager.syncValue(
                "synthesisParallel" + slot,
                new IntSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .parallel(),
                    value -> workerValues[slot][0] = value));
            syncManager.syncValue(
                "synthesisProgress" + slot,
                new IntSyncValue(() -> multiblock.getGuiWorkerProgress(slot), value -> workerValues[slot][1] = value));
            syncManager.syncValue(
                "synthesisDuration" + slot,
                new IntSyncValue(() -> multiblock.getGuiWorkerDuration(slot), value -> workerValues[slot][2] = value));
            syncManager.syncValue(
                "synthesisState" + slot,
                new IntSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .state(),
                    value -> workerValues[slot][3] = value));
            syncManager.syncValue(
                "synthesisTier" + slot,
                new IntSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .voltageTier(),
                    value -> workerValues[slot][4] = value));
            syncManager.syncValue(
                "synthesisComputation" + slot,
                new LongSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .computation(),
                    value -> workerResources[slot][0] = value));
            syncManager.syncValue(
                "synthesisBeamA" + slot,
                new LongSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .remainingA(),
                    value -> workerResources[slot][1] = value));
            syncManager.syncValue(
                "synthesisBeamB" + slot,
                new LongSyncValue(
                    () -> multiblock.getWorkerView(slot)
                        .remainingB(),
                    value -> workerResources[slot][2] = value));
        }
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        ListWidget<IWidget, ?> terminal = super.createTerminalTextWidget(syncManager, parent)
            .child(
                IKey.dynamic(
                    () -> text(
                        "parallel",
                        highlight(usedParallel, EnumChatFormatting.GOLD),
                        highlight(totalParallel, EnumChatFormatting.YELLOW)))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .tooltip(
                        tooltip -> tooltip
                            .addLine(IKey.dynamic(() -> text("parallel", exact(usedParallel), exact(totalParallel)))))
                    .fullWidth())
            .child(
                IKey.dynamic(
                    () -> text(
                        "computation",
                        highlight(reservedComputation, EnumChatFormatting.AQUA),
                        highlight(
                            suppliedComputation,
                            suppliedComputation < reservedComputation ? EnumChatFormatting.RED
                                : EnumChatFormatting.AQUA),
                        highlight(usedComputation, EnumChatFormatting.GREEN)))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .scale(0.9f)
                    .tooltip(
                        tooltip -> tooltip.addLine(
                            IKey.dynamic(
                                () -> text(
                                    "computation",
                                    exact(reservedComputation),
                                    exact(suppliedComputation),
                                    exact(usedComputation)))))
                    .fullWidth());
        for (int row = 0; row < ZetaBeamSynthesisTower.WORKER_COUNT / 2; row++) {
            terminal.child(
                Flow.row()
                    .fullWidth()
                    .coverChildrenHeight(0)
                    .child(workerCard(syncManager, row * 2).marginRight(4))
                    .child(workerCard(syncManager, row * 2 + 1)));
        }
        addParticleBuffer(terminal, syncManager);
        return terminal;
    }

    private void addParticleBuffer(ListWidget<IWidget, ?> terminal, PanelSyncManager syncManager) {
        terminal.child(
            IKey.lang("GT5U.gui.text.beamcrafter.guiheaderbuffer")
                .style(EnumChatFormatting.GOLD)
                .asWidget()
                .marginTop(4)
                .marginBottom(4)
                .fullWidth());
        for (Particle particle : Particle.VALUES) {
            LongSyncValue amount = syncManager
                .findSyncHandler("synthesisParticle", particle.getId(), LongSyncValue.class);
            terminal.child(new DrawableWidget(particle.getTexture()).setEnabledIf(widget -> amount.getLongValue() > 0));
            terminal.child(
                IKey.dynamic(
                    () -> particle.getLocalisedName() + ": "
                        + highlight(amount.getLongValue(), EnumChatFormatting.AQUA))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .fullWidth()
                    .tooltip(
                        tooltip -> tooltip.addLine(
                            IKey.dynamic(() -> particle.getLocalisedName() + ": " + exact(amount.getLongValue()))))
                    .setEnabledIf(widget -> amount.getLongValue() > 0));
        }
    }

    private void registerWorkerOutputs(PanelSyncManager syncManager, int slot) {
        GenericListSyncHandler<ItemStack> items = new GenericListSyncHandler<>(
            () -> multiblock.getGuiWorkerItemOutputs(slot),
            null,
            NetworkUtils::readItemStack,
            NetworkUtils::writeItemStack,
            (a, b) -> a.isItemEqual(b) && a.stackSize == b.stackSize && ItemStack.areItemStackTagsEqual(a, b),
            ItemStack::copy);
        GenericListSyncHandler<FluidStack> fluids = new GenericListSyncHandler<>(
            () -> multiblock.getGuiWorkerFluidOutputs(slot),
            null,
            NetworkUtils::readFluidStack,
            NetworkUtils::writeFluidStack,
            (a, b) -> a.isFluidEqual(b) && a.amount == b.amount,
            FluidStack::copy);
        syncManager.syncValue("synthesisItemOutputs" + slot, items);
        syncManager.syncValue("synthesisFluidOutputs" + slot, fluids);
        syncManager.syncValue(
            "synthesisItemOutputWidget" + slot,
            new DynamicLinkedSyncHandler<>(items)
                .widgetProvider((manager, value) -> itemOutputRows(slot, value.getValue())));
        syncManager.syncValue(
            "synthesisFluidOutputWidget" + slot,
            new DynamicLinkedSyncHandler<>(fluids)
                .widgetProvider((manager, value) -> fluidOutputRows(slot, value.getValue())));
    }

    private Flow workerCard(PanelSyncManager syncManager, int slot) {
        BooleanSyncValue powerLoss = syncManager.findSyncHandler("synthesisPowerLoss", slot, BooleanSyncValue.class);
        return Flow.column()
            .widthRelOffset(0.5f, -2)
            .fullHeight()
            .collapseDisabledChild()
            .padding(2)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .background(GTGuiTextures.BACKGROUND_TEXT_FIELD)
            .child(
                IKey.dynamic(() -> text("worker", slot + 1, state(slot)))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .fullWidth())
            .child(
                IKey.dynamic(
                    () -> powerLoss.getBoolValue() ? ShutDownReasonRegistry.POWER_LOSS.getDisplayString()
                        : CheckRecipeResultRegistry.NO_RECIPE.getDisplayString())
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .scale(0.8f)
                    .fullWidth()
                    .setEnabledIf(widget -> workerValues[slot][2] == 0))
            .child(workerRecipeDetails(syncManager, slot).setEnabledIf(widget -> workerValues[slot][2] > 0));
    }

    private Flow workerRecipeDetails(PanelSyncManager syncManager, int slot) {
        return Flow.column()
            .fullWidth()
            .coverChildrenHeight(0)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        "GT5U.gui.text.progress_recipe",
                        timeFormat.format(workerValues[slot][1] / 20.0),
                        timeFormat.format(workerValues[slot][2] / 20.0),
                        EnumChatFormatting.GREEN + percentFormat.format(progress(slot) * 100)
                            + EnumChatFormatting.WHITE))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .scale(0.8f)
                    .fullWidth())
            .child(
                IKey.dynamic(
                    () -> text(
                        "worker_resources",
                        highlight(workerValues[slot][0], EnumChatFormatting.GOLD),
                        EnumChatFormatting.AQUA + tier(slot) + EnumChatFormatting.WHITE,
                        highlight(workerResources[slot][0], EnumChatFormatting.AQUA)))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .scale(0.8f)
                    .tooltip(
                        tooltip -> tooltip
                            .addLine(
                                IKey.dynamic(
                                    () -> text(
                                        "worker_resources",
                                        exact(workerValues[slot][0]),
                                        tier(slot),
                                        exact(workerResources[slot][0]))))
                            .addLine(
                                IKey.dynamic(
                                    () -> text(
                                        "worker_beams",
                                        exact(workerResources[slot][1]),
                                        exact(workerResources[slot][2])))))
                    .fullWidth())
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        "GT5U.gui.text.usage_line",
                        highlight(workerResources[slot][3], EnumChatFormatting.GOLD)))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .scale(0.8f)
                    .textAlign(Alignment.CenterLeft)
                    .fullWidth()
                    .tooltip(
                        tooltip -> tooltip.addLine(
                            IKey.dynamic(
                                () -> StatCollector.translateToLocalFormatted(
                                    "GT5U.gui.text.usage_line",
                                    exact(workerResources[slot][3]))))))
            .child(
                IKey.lang("GT5U.gui.text.beamcrafter.guiheadercrafting")
                    .style(EnumChatFormatting.GOLD)
                    .asWidget()
                    .scale(0.8f)
                    .textAlign(Alignment.CenterLeft)
                    .fullWidth())
            .child(
                requiredParticleRow(
                    syncManager.findSyncHandler("synthesisParticleA", slot, IntSyncValue.class),
                    () -> workerResources[slot][1]))
            .child(
                requiredParticleRow(
                    syncManager.findSyncHandler("synthesisParticleB", slot, IntSyncValue.class),
                    () -> workerResources[slot][2]))
            .child(
                new ListWidget<>().fullWidth()
                    .height(22)
                    .child(
                        new DynamicSyncedWidget<>().fullWidth()
                            .coverChildrenHeight(0)
                            .syncHandler("synthesisItemOutputWidget" + slot))
                    .child(
                        new DynamicSyncedWidget<>().fullWidth()
                            .coverChildrenHeight(0)
                            .syncHandler("synthesisFluidOutputWidget" + slot)));
    }

    private IWidget requiredParticleRow(IntSyncValue particleId, LongSupplier remaining) {
        return IKey.dynamic(() -> {
            int id = particleId.getIntValue();
            if (id < 0) return "";
            return Particle.getParticleFromId(id)
                .getLocalisedName() + ": "
                + number(remaining.getAsLong());
        })
            .style(EnumChatFormatting.AQUA)
            .asWidget()
            .scale(0.8f)
            .textAlign(Alignment.CenterLeft)
            .fullWidth()
            .tooltip(tooltip -> tooltip.addLine(IKey.dynamic(() -> exact(remaining.getAsLong()))));
    }

    private Flow itemOutputRows(int slot, List<ItemStack> outputs) {
        Flow rows = Flow.column()
            .fullWidth()
            .coverChildrenHeight(0);
        Map<ItemDisplayKey, Long> amounts = new HashMap<>();
        for (ItemStack item : outputs) {
            amounts.merge(
                new ItemDisplayKey(item.getItem(), item.getItemDamage(), item.getTagCompound()),
                (long) item.stackSize,
                Long::sum);
        }
        amounts.entrySet()
            .stream()
            .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
            .forEach(entry -> {
                ItemDisplayKey key = entry.getKey();
                ItemStack item = new ItemStack(key.item(), 1, key.damage());
                item.setTagCompound(key.nbt());
                long amount = entry.getValue();
                rows.child(
                    Flow.row()
                        .fullWidth()
                        .height(15)
                        .child(
                            new ItemDisplayWidget().disableThemeBackground(true)
                                .disableHoverThemeBackground(true)
                                .displayAmount(false)
                                .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
                                .item(item)
                                .size(14)
                                .marginRight(2))
                        .child(outputText(slot, false, item.getDisplayName(), amount)));
            });
        return rows;
    }

    private Flow fluidOutputRows(int slot, List<FluidStack> outputs) {
        Flow rows = Flow.column()
            .fullWidth()
            .coverChildrenHeight(0);
        Map<FluidStack, Long> amounts = new HashMap<>();
        for (FluidStack fluid : outputs) {
            FluidStack key = fluid.copy();
            key.amount = 1;
            amounts.merge(key, (long) fluid.amount, Long::sum);
        }
        amounts.entrySet()
            .stream()
            .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
            .forEach(entry -> {
                FluidStack fluid = entry.getKey();
                long amount = entry.getValue();
                rows.child(
                    Flow.row()
                        .fullWidth()
                        .height(15)
                        .child(
                            new FluidDisplayWidget().disableThemeBackground(true)
                                .disableHoverThemeBackground(true)
                                .displayAmount(false)
                                .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
                                .value(fluid)
                                .size(14)
                                .marginRight(2))
                        .child(outputText(slot, true, fluid.getLocalizedName(), amount)));
            });
        return rows;
    }

    private Flow outputText(int slot, boolean fluid, String name, long amount) {
        return Flow.column()
            .expanded()
            .coverChildrenHeight(0)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .child(
                IKey.str(EnumChatFormatting.AQUA + name)
                    .asWidget()
                    .height(8)
                    .scale(0.75f)
                    .fullWidth()
                    .textAlign(Alignment.CenterLeft))
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        fluid ? "GT5U.gui.text.fluid_amount_display" : "GT5U.gui.text.item_amount_display",
                        "",
                        GTUtility.formatShortenedLong(amount))
                        + (showOutputRates()
                            ? GTUtility.appendRate(fluid, amount, true, Math.max(1, workerValues[slot][2]))
                            : ""))
                    .asWidget()
                    .height(6)
                    .scale(0.6f)
                    .fullWidth()
                    .textAlign(Alignment.CenterLeft))
            .tooltipBuilder(
                tooltip -> { if (showOutputRates()) tooltip.addLine(outputDetails(slot, fluid, name, amount)); })
            .tooltipAutoUpdate(true);
    }

    private String outputDetails(int slot, boolean fluid, String name, long amount) {
        return EnumChatFormatting.AQUA + name
            + "\n"
            + GTUtility.appendRate(fluid, amount, false, Math.max(1, workerValues[slot][2]));
    }

    private String state(int slot) {
        int state = workerValues[slot][3];
        EnumChatFormatting color = switch (state) {
            case 0 -> EnumChatFormatting.GREEN;
            case 1, 2 -> EnumChatFormatting.YELLOW;
            case 3, 4 -> EnumChatFormatting.RED;
            default -> EnumChatFormatting.GRAY;
        };
        return color + text("state." + (state < 0 || state >= STATES.length ? "idle" : STATES[state]))
            + EnumChatFormatting.WHITE;
    }

    private String tier(int slot) {
        if (workerValues[slot][0] == 0) return "-";
        return GTValues.VN[Math.max(0, Math.min(GTValues.VN.length - 1, workerValues[slot][4]))];
    }

    private double progress(int slot) {
        return Math.min(1, (double) workerValues[slot][1] / Math.max(1, workerValues[slot][2]));
    }

    private static String number(long value) {
        return NumberFormatUtil.formatNumberCompact(value, COUNT_FORMAT);
    }

    private static String highlight(long value, EnumChatFormatting color) {
        return color + number(value) + EnumChatFormatting.WHITE;
    }

    private static String exact(long value) {
        return NumberFormatUtil.formatNumber(value);
    }

    private static String text(String key, Object... args) {
        return StatCollector.translateToLocalFormatted(PREFIX + key, args);
    }
}
