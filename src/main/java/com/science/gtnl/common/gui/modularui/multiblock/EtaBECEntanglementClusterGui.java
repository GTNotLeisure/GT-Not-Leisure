package com.science.gtnl.common.gui.modularui.multiblock;

import static com.science.gtnl.common.machine.multiblock.EtaBECEntanglementCluster.DURATION_TICKS;
import static com.science.gtnl.common.machine.multiblock.EtaBECEntanglementCluster.WORKERS;
import static net.minecraft.util.EnumChatFormatting.AQUA;
import static net.minecraft.util.EnumChatFormatting.GOLD;
import static net.minecraft.util.EnumChatFormatting.GRAY;
import static net.minecraft.util.EnumChatFormatting.GREEN;
import static net.minecraft.util.EnumChatFormatting.WHITE;
import static net.minecraft.util.EnumChatFormatting.YELLOW;

import java.util.Arrays;
import java.util.function.Supplier;

import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.GenericSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.sizer.Unit;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.SlotGroupWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizons.modularui.api.NumberFormatMUI;
import com.science.gtnl.common.machine.multiblock.EtaBECEntanglementCluster;
import com.science.gtnl.common.machine.multiblock.EtaBECEntanglementCluster.WorkerView;

import gregtech.api.enums.CondensateType;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import tectech.thing.gui.bec.MTEBECMultiblockBaseGui;

public class EtaBECEntanglementClusterGui extends MTEBECMultiblockBaseGui<EtaBECEntanglementCluster> {

    private static final String PREFIX = "gtnl.gui.eta_bec_entanglement_cluster.";
    private final WorkerView[] workers = new WorkerView[WORKERS];
    private final NumberFormatMUI timeFormat = new NumberFormatMUI();
    private final NumberFormatMUI percentFormat = new NumberFormatMUI();
    private int limit;
    private long availablePower;
    private long usedPower;

    public EtaBECEntanglementClusterGui(EtaBECEntanglementCluster multiblock) {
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

    @Override
    protected void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        syncManager.syncValue("becLimit", new IntSyncValue(multiblock::parallelLimit, value -> limit = value));
        syncManager
            .syncValue("becSupply", new LongSyncValue(multiblock::getMaxInputEu, value -> availablePower = value));
        syncManager.syncValue("becUsage", new LongSyncValue(() -> -multiblock.lEUt, value -> usedPower = value));
        for (int i = 0; i < WORKERS; i++) {
            int slot = i;
            syncManager.syncValue(
                "becWorker",
                slot,
                GenericSyncValue.builder(WorkerView.class)
                    .getter(() -> multiblock.getWorkerView(slot))
                    .setter(view -> workers[slot] = view)
                    .copyImmutable()
                    .serializer((buffer, view) -> {
                        buffer.writeInt(view.fluidId());
                        buffer.writeLong(view.amount());
                        buffer.writeInt(view.parallel());
                        buffer.writeLong(view.power());
                        buffer.writeInt(view.progress());
                    })
                    .deserializer(
                        buffer -> new WorkerView(
                            buffer.readInt(),
                            buffer.readLong(),
                            buffer.readInt(),
                            buffer.readLong(),
                            buffer.readInt()))
                    .build());
        }
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        ListWidget<IWidget, ?> terminal = super.createTerminalTextWidget(syncManager, parent)
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        PREFIX + "parallel",
                        GOLD + NumberFormatUtil.formatNumber(usedParallel()) + WHITE,
                        YELLOW + NumberFormatUtil.formatNumber(limit) + WHITE))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .fullWidth())
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        PREFIX + "power",
                        GREEN + NumberFormatUtil.formatNumber(usedPower) + WHITE,
                        AQUA + NumberFormatUtil.formatNumber(availablePower) + WHITE))
                    .color(Color.WHITE.main)
                    .asWidget()
                    .fullWidth());
        for (int row = 0; row < WORKERS / 2; row++) {
            terminal.child(
                Flow.row()
                    .fullWidth()
                    .coverChildrenHeight(0)
                    .child(workerCard(row * 2).marginRight(4))
                    .child(workerCard(row * 2 + 1)));
        }
        return terminal;
    }

    private int usedParallel() {
        int total = 0;
        for (WorkerView worker : workers) total += worker.parallel();
        return total;
    }

    private Flow workerCard(int slot) {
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
                    .child(line(() -> resources(workers[slot])))
                    .child(line(() -> output(workers[slot])))
                    .setEnabledIf(widget -> workers[slot].parallel() > 0));
    }

    private static IWidget line(Supplier<String> text) {
        return IKey.dynamic(text)
            .color(Color.WHITE.main)
            .asWidget()
            .textAlign(Alignment.CenterLeft)
            .fullWidth();
    }

    private static String state(WorkerView worker) {
        if (worker.parallel() == 0) return GRAY + StatCollector.translateToLocal(PREFIX + "state.idle");
        if (worker.progress() >= DURATION_TICKS)
            return YELLOW + StatCollector.translateToLocal(PREFIX + "state.output_blocked");
        return GREEN + StatCollector.translateToLocal(PREFIX + "state.running");
    }

    private String progress(WorkerView worker) {
        return StatCollector.translateToLocalFormatted(
            PREFIX + "progress",
            timeFormat.format(worker.progress() / 20.0),
            timeFormat.format(DURATION_TICKS / 20.0),
            GREEN + percentFormat.format(100.0 * worker.progress() / DURATION_TICKS) + WHITE);
    }

    private static String resources(WorkerView worker) {
        return StatCollector.translateToLocalFormatted(
            PREFIX + "resources",
            GOLD + NumberFormatUtil.formatNumber(worker.parallel()) + WHITE,
            AQUA + NumberFormatUtil.formatNumber(worker.progress() >= DURATION_TICKS ? 0 : worker.power()) + WHITE);
    }

    private static String output(WorkerView worker) {
        Fluid fluid = FluidRegistry.getFluid(worker.fluidId());
        if (fluid == null) return "";
        return CondensateType.getCondensateName(fluid) + GRAY
            + " × "
            + GOLD
            + NumberFormatUtil.formatFluid(worker.amount());
    }
}
