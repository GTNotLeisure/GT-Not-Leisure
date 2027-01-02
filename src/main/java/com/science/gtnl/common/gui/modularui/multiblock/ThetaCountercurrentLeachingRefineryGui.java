package com.science.gtnl.common.gui.modularui.multiblock;

import static com.science.gtnl.common.machine.refinery.RefineryProcess.WORKERS;
import static net.minecraft.util.EnumChatFormatting.AQUA;
import static net.minecraft.util.EnumChatFormatting.GOLD;
import static net.minecraft.util.EnumChatFormatting.GRAY;
import static net.minecraft.util.EnumChatFormatting.GREEN;
import static net.minecraft.util.EnumChatFormatting.WHITE;
import static net.minecraft.util.EnumChatFormatting.YELLOW;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.DynamicDrawable;
import com.cleanroommc.modularui.drawable.FluidDrawable;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.GenericSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.sizer.Unit;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.SlotGroupWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.ToggleButton;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.layout.Grid;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.cleanroommc.modularui.widgets.slot.PhantomItemSlot;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.gtnhlib.util.numberformatting.options.CompactOptions;
import com.gtnewhorizons.modularui.api.NumberFormatMUI;
import com.science.gtnl.common.gui.modularui.GTNLMultiBlockBaseGui;
import com.science.gtnl.common.gui.modularui.MachineOutputGui;
import com.science.gtnl.common.machine.multiblock.ThetaCountercurrentLeachingRefinery;
import com.science.gtnl.common.machine.refinery.RefineryProcess;

import gregtech.api.enums.ItemList;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;

public class ThetaCountercurrentLeachingRefineryGui extends GTNLMultiBlockBaseGui<ThetaCountercurrentLeachingRefinery> {

    private static final String PREFIX = "gtnl.gui.theta.";
    private static final CompactOptions COUNT_FORMAT = new CompactOptions().setDecimalPlaces(1)
        .disableExponentialFormatting();

    private record WorkerView(int parallel, long power, int progress, int duration, boolean paused) {

        private static final WorkerView IDLE = new WorkerView(0, 0, 0, 0, false);
    }

    private final WorkerView[] workers = new WorkerView[WORKERS];
    private final NumberFormatMUI timeFormat = new NumberFormatMUI();
    private final NumberFormatMUI percentFormat = new NumberFormatMUI();
    private int workerLimit = WORKERS;

    public ThetaCountercurrentLeachingRefineryGui(ThetaCountercurrentLeachingRefinery multiblock) {
        super(multiblock);
        Arrays.fill(workers, WorkerView.IDLE);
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
            .background(GTGuiTextures.BACKGROUND_TERMINAL)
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

    private WorkerView view(int slot) {
        var job = multiblock.worker(slot);
        if (job == null) return WorkerView.IDLE;
        return new WorkerView(
            job.parallel(),
            job.power(),
            job.progress(),
            job.duration(),
            !multiblock.isAllowedToWork());
    }

    @Override
    protected void registerSyncValues(PanelSyncManager manager) {
        super.registerSyncValues(manager);
        manager.syncValue("thetaLimit", new IntSyncValue(multiblock::workerLimit, n -> workerLimit = n));
        manager.syncValue("thetaCache", 0, MachineOutputGui.items(multiblock.storage()::view));
        manager.syncValue("thetaReturning", new BooleanSyncValue(multiblock.storage()::returning));
        for (int i = 0; i < WORKERS; i++) {
            int slot = i;
            manager.syncValue("thetaItems", i, MachineOutputGui.items(() -> {
                var job = multiblock.worker(slot);
                return job == null ? List.of() : job.itemView();
            }));
            manager.syncValue("thetaFluids", i, MachineOutputGui.fluids(() -> {
                var job = multiblock.worker(slot);
                return job == null ? List.of() : job.fluidView();
            }));
            manager.syncValue(
                "thetaJob",
                i,
                GenericSyncValue.builder(WorkerView.class)
                    .getter(() -> view(slot))
                    .setter(v -> workers[slot] = v)
                    .copyImmutable()
                    .serializer((buf, v) -> {
                        buf.writeInt(v.parallel());
                        buf.writeLong(v.power());
                        buf.writeInt(v.progress());
                        buf.writeInt(v.duration());
                        buf.writeBoolean(v.paused());
                    })
                    .deserializer(
                        buf -> new WorkerView(
                            buf.readInt(),
                            buf.readLong(),
                            buf.readInt(),
                            buf.readInt(),
                            buf.readBoolean()))
                    .build());
        }
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager manager, ModularPanel parent) {
        var terminal = super.createTerminalTextWidget(manager, parent);
        for (int row = 0; row < WORKERS; row += 2) {
            int first = row;
            terminal.child(
                Flow.row()
                    .fullWidth()
                    .coverChildrenHeight(0)
                    .child(workerCard(manager, first).marginRight(4))
                    .child(workerCard(manager, first + 1).setEnabledIf(w -> first + 1 < workerLimit))
                    .setEnabledIf(w -> first < workerLimit));
        }
        var returning = manager.findSyncHandler("thetaReturning", BooleanSyncValue.class);
        terminal.child(
            line(() -> YELLOW + StatCollector.translateToLocal(PREFIX + "cache"))
                .tooltip(t -> t.addLine(IKey.dynamic(this::totalParallel))));
        terminal.child(
            line(() -> YELLOW + StatCollector.translateToLocal(PREFIX + "state.output_blocked"))
                .setEnabledIf(w -> returning.getValue()));
        terminal.child(new MachineOutputGui(() -> 0, () -> false).rows(manager, "thetaCache", 0));
        return terminal;
    }

    private String totalParallel() {
        long total = 0;
        for (var worker : workers) total += worker.parallel();
        return StatCollector.translateToLocalFormatted(PREFIX + "total", exact(total));
    }

    private ButtonWidget<?> panelButton(IPanelHandler panel, IDrawable icon, String key) {
        return new ButtonWidget<>().size(18)
            .overlay(icon)
            .onMousePressed(button -> {
                if (panel.isPanelOpen()) panel.closePanel();
                else panel.openPanel();
                return true;
            })
            .tooltipBuilder(t -> t.addLine(IKey.lang(key)));
    }

    @Override
    protected Flow createLeftPanelGapRow(ModularPanel parent, PanelSyncManager manager) {
        var filter = manager.syncedPanel("thetaFilter", true, (sync, data) -> filterPanel(parent));
        return super.createLeftPanelGapRow(parent, manager)
            .child(panelButton(filter, GTGuiTextures.OVERLAY_SLOT_FILTER, PREFIX + "filter"))
            .child(
                new ButtonWidget<>().size(18)
                    .overlay(GTGuiTextures.OVERLAY_BUTTON_EXPORT)
                    .syncHandler(new InteractionSyncHandler().setOnMousePressed(data -> multiblock.exportBuffer()))
                    .tooltipBuilder(t -> t.addLine(IKey.lang(PREFIX + "export"))));
    }

    private ModularPanel filterPanel(ModularPanel parent) {
        var storage = multiblock.storage();
        var white = new BooleanSyncValue(storage::whitelist, storage::setWhitelist).allowC2S();
        return new ModularPanel("thetaFilter").relative(parent)
            .size(178, 196)
            .child(ButtonWidget.panelCloseButton())
            .child(
                new ToggleButton().value(white)
                    .pos(6, 4)
                    .size(18)
                    .overlay(true, GTGuiTextures.OVERLAY_BUTTON_WHITELIST)
                    .overlay(false, GTGuiTextures.OVERLAY_BUTTON_BLACKLIST)
                    .tooltipBuilder(
                        t -> t.addLine(
                            IKey.dynamic(
                                () -> StatCollector
                                    .translateToLocal(PREFIX + (white.getValue() ? "white" : "black"))))))
            .child(
                IKey.lang(PREFIX + "filter")
                    .asWidget()
                    .pos(26, 6)
                    .size(130, 14))
            .child(
                new Grid().coverChildren()
                    .pos(8, 26)
                    .gridOfWidthHeight(
                        9,
                        9,
                        (x, y, i) -> new PhantomItemSlot().slot(new ModularSlot(storage.filter(), i))
                            .background(GTGuiTextures.SLOT_ITEM_STANDARD, GTGuiTextures.OVERLAY_SLOT_FILTER)));
    }

    @Override
    protected Flow createButtonColumn(ModularPanel parent, PanelSyncManager manager) {
        var settings = manager.syncedPanel("thetaProcess", true, (sync, data) -> processPanel(parent, sync));
        return super.createButtonColumn(parent, manager)
            .child(panelButton(settings, GTGuiTextures.OVERLAY_BUTTON_CYCLIC, PREFIX + "settings"));
    }

    private ButtonWidget<?> processButton(int index, IDrawable icon, IntSyncValue mask) {
        return new ButtonWidget<>().size(18)
            .marginLeft(1)
            .marginRight(1)
            .overlay(
                icon,
                new DynamicDrawable(
                    () -> (mask.getIntValue() & (1 << index)) == 0 ? IDrawable.EMPTY
                        : GTGuiTextures.OVERLAY_BUTTON_CROSS))
            .syncHandler(new InteractionSyncHandler().setOnMousePressed(mouse -> multiblock.toggleProcess(index)));
    }

    private ButtonWidget<?> fluidButton(int index, IntSyncValue mask) {
        var fluid = RefineryProcess.fluid(index);
        var icon = new FluidDrawable(fluid).asIcon()
            .size(12);
        return processButton(index, icon, mask).tooltipAutoUpdate(true)
            .tooltipBuilder(tooltip -> {
                tooltip.addFromFluid(fluid);
                tooltip.addAdditionalInfoFromFluid(fluid);
                tooltip.addLine(IKey.lang(PREFIX + "option." + index));
            });
    }

    private ButtonWidget<?> machineButton(int index, ItemList machine, IntSyncValue mask) {
        var stack = machine.get(1);
        return processButton(index, new ItemDrawable(stack), mask)
            .tooltipBuilder(tooltip -> tooltip.addLine(stack.getDisplayName()));
    }

    private ModularPanel processPanel(ModularPanel parent, PanelSyncManager manager) {
        var mask = new IntSyncValue(
            () -> multiblock.process()
                .disabled());
        manager.syncValue("thetaMask", mask);
        var top = Flow.row()
            .coverChildren()
            .pos(48, 22);
        var lower = Flow.row()
            .coverChildren()
            .pos(78, 42);
        for (int i = 0; i < RefineryProcess.INLETS; i++) top.child(fluidButton(i, mask));
        lower.child(machineButton(RefineryProcess.CENTRIFUGE, ItemList.IndustrialCentrifuge, mask));
        lower.child(machineButton(RefineryProcess.ELECTROLYZER, ItemList.IndustrialElectrolyzer, mask));
        ModularPanel panel = new ModularPanel("thetaProcess").relative(parent)
            .size(196, 190)
            .child(ButtonWidget.panelCloseButton())
            .child(
                IKey.lang(PREFIX + "settings")
                    .asWidget()
                    .pos(5, 4)
                    .size(184, 14))
            .child(top)
            .child(lower);
        panel.child(
            label(
                66,
                () -> StatCollector.translateToLocalFormatted(
                    PREFIX + "yield",
                    new RefineryProcess(mask.getIntValue()).multiplier())));
        panel.child(
            label(
                81,
                () -> StatCollector.translateToLocalFormatted(
                    PREFIX + "time",
                    RefineryProcess.BASE_SECONDS,
                    new RefineryProcess(mask.getIntValue()).timePercent())));
        panel.child(
            label(
                96,
                () -> StatCollector.translateToLocalFormatted(
                    PREFIX + "power",
                    RefineryProcess.BASE_EUT,
                    new RefineryProcess(mask.getIntValue()).powerPercent())));
        for (int i = 0; i < RefineryProcess.INLETS; i++) {
            int index = i;
            var flow = new LongSyncValue(() -> multiblock.flow(index));
            manager.syncValue("thetaFlow", i, flow);
            String fluid = RefineryProcess.fluid(i)
                .getLocalizedName();
            panel.child(
                label(
                    112 + 14 * i,
                    () -> fluid + "  " + String.format(Locale.ROOT, "%.2f L/s", flow.getLongValue() / 100.0)));
        }
        return panel;
    }

    private IWidget label(int y, Supplier<String> text) {
        return IKey.dynamic(text)
            .asWidget()
            .pos(8, y)
            .size(180, 12)
            .textAlign(Alignment.CenterLeft);
    }

    @Override
    protected ButtonWidget<?> createPowerPanelButton(PanelSyncManager manager, ModularPanel parent) {
        var power = manager.syncedPanel("thetaPower", true, (sync, data) -> powerPanel(parent, sync));
        return panelButton(
            power,
            UITexture.fullImage("gregtech", "gui/overlay_button/power_panel"),
            "GT5U.gui.button.power_panel").marginLeft(4);
    }

    private ModularPanel powerPanel(ModularPanel parent, PanelSyncManager manager) {
        var editable = new BooleanSyncValue(multiblock::canConfigure);
        var maximum = new IntSyncValue(multiblock::getMaxParallelRecipes);
        var always = new BooleanSyncValue(multiblock::isAlwaysMaxParallel, multiblock::setAlwaysMaxParallel).allowC2S();
        var parallel = new IntSyncValue(multiblock::getTrueParallel, multiblock::setPowerPanelMaxParallel).allowC2S();
        var events = new BooleanSyncValue(multiblock::makesPowerfailEvents, multiblock::setPowerfailEventCreationStatus)
            .allowC2S();
        var threads = new IntSyncValue(multiblock::workerLimit, multiblock::setWorkerLimit).allowC2S();
        manager.syncValue("thetaEditable", editable);
        manager.syncValue("thetaMax", maximum);
        return new ModularPanel("thetaPower").relative(parent)
            .leftRel(1)
            .topRel(0)
            .size(144, 150)
            .child(
                new ParentWidget<>().pos(12, 3)
                    .size(120, 18)
                    .child(makeTitleTextWidget()))
            .child(
                IKey.lang(PREFIX + "parallel")
                    .asWidget()
                    .pos(5, 24)
                    .size(134, 12))
            .child(
                new ParentWidget<>().pos(20, 39)
                    .size(86, 18)
                    .child(makeParallelConfiguratorTextFieldWidget(maximum, always, parallel))
                    .setEnabledIf(w -> editable.getValue()))
            .child(
                toggle(always).pos(104, 37)
                    .tooltipBuilder(t -> t.addLine(IKey.lang("GT5U.gui.button.max_parallel")))
                    .setEnabledIf(w -> editable.getValue()))
            .child(
                IKey.dynamic(() -> exact(parallel.getIntValue()))
                    .asWidget()
                    .pos(5, 39)
                    .size(134, 14)
                    .setEnabledIf(w -> !editable.getValue()))
            .child(
                IKey.lang("GT5U.gui.text.powerfail_events")
                    .asWidget()
                    .pos(5, 60)
                    .size(105, 18))
            .child(
                toggle(events).pos(112, 60)
                    .setEnabledIf(w -> editable.getValue()))
            .child(
                IKey.lang(PREFIX + "workers")
                    .asWidget()
                    .pos(5, 84)
                    .size(134, 12))
            .child(
                new TextFieldWidget().value(threads)
                    .numbersInt(1, WORKERS)
                    .setScrollValues(1, 1, 1)
                    .setTextAlignment(Alignment.Center)
                    .pos(37, 100)
                    .size(70, 14)
                    .setEnabledIf(w -> editable.getValue()))
            .child(
                IKey.dynamic(() -> Integer.toString(threads.getIntValue()))
                    .asWidget()
                    .pos(37, 100)
                    .size(70, 14)
                    .setEnabledIf(w -> !editable.getValue()))
            .child(
                IKey.lang(PREFIX + "locked")
                    .asWidget()
                    .pos(5, 115)
                    .size(134, 30)
                    .scale(0.8f)
                    .setEnabledIf(w -> !editable.getValue()));
    }

    private ToggleButton toggle(BooleanSyncValue value) {
        return new ToggleButton().value(value)
            .overlay(true, GTGuiTextures.OVERLAY_BUTTON_CHECKMARK)
            .overlay(false, GTGuiTextures.OVERLAY_BUTTON_CROSS);
    }

    private Flow workerCard(PanelSyncManager syncManager, int slot) {
        MachineOutputGui outputs = new MachineOutputGui(() -> workers[slot].duration(), this::showOutputRates);
        return Flow.column()
            .widthRelOffset(0.5f, -2)
            .fullHeight()
            .collapseDisabledChild()
            .padding(2)
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .background(GTGuiTextures.BACKGROUND_TEXT_FIELD)
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(PREFIX + "worker", slot + 1, state(workers[slot])))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .fullWidth())
            .child(
                IKey.dynamic(() -> CheckRecipeResultRegistry.NO_RECIPE.getDisplayString())
                    .asWidget()
                    .textAlign(Alignment.CenterLeft)
                    .fullWidth()
                    .setEnabledIf(widget -> workers[slot].parallel() == 0))
            .child(
                Flow.column()
                    .fullWidth()
                    .coverChildrenHeight(0)
                    .child(line(() -> progress(workers[slot])))
                    .child(
                        line(() -> resources(workers[slot]))
                            .tooltip(tooltip -> tooltip.addLine(IKey.dynamic(() -> exactResources(workers[slot])))))
                    .child(outputs.rows(syncManager, "thetaItems", slot))
                    .child(outputs.rows(syncManager, "thetaFluids", slot))
                    .setEnabledIf(widget -> workers[slot].parallel() > 0));
    }

    private static TextWidget<?> line(Supplier<String> text) {
        return IKey.dynamic(text)
            .color(Color.WHITE.main)
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .fullWidth();
    }

    private static String state(WorkerView worker) {
        if (worker.parallel() == 0) return GRAY + StatCollector.translateToLocal(PREFIX + "state.idle");
        if (worker.progress() >= worker.duration())
            return YELLOW + StatCollector.translateToLocal(PREFIX + "state.output_blocked");
        if (worker.paused()) return GRAY + StatCollector.translateToLocal(PREFIX + "state.paused");
        return GREEN + StatCollector.translateToLocal(PREFIX + "state.running");
    }

    private String progress(WorkerView worker) {
        int duration = Math.max(1, worker.duration());
        return StatCollector.translateToLocalFormatted(
            PREFIX + "progress",
            timeFormat.format(worker.progress() / 20.0),
            timeFormat.format(duration / 20.0),
            GREEN + percentFormat.format(100.0 * worker.progress() / duration) + WHITE);
    }

    private static String resources(WorkerView worker) {
        return StatCollector.translateToLocalFormatted(
            PREFIX + "resources",
            highlight(worker.parallel(), GOLD),
            highlight(worker.progress() >= worker.duration() ? 0 : worker.power(), AQUA));
    }

    private static String exactResources(WorkerView worker) {
        return StatCollector.translateToLocalFormatted(
            PREFIX + "resources",
            exact(worker.parallel()),
            exact(worker.progress() >= worker.duration() ? 0 : worker.power()));
    }

    private static String number(long value) {
        return NumberFormatUtil.formatNumberCompact(value, COUNT_FORMAT);
    }

    private static String highlight(long value, EnumChatFormatting color) {
        return color + number(value) + WHITE;
    }

    private static String exact(long value) {
        return NumberFormatUtil.formatNumber(value);
    }
}
