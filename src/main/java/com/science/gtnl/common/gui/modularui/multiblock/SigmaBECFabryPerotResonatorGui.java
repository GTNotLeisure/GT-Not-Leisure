package com.science.gtnl.common.gui.modularui.multiblock;

import static com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.KEY;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.ToggleButton;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaBECFabryPerotResonator;

import gregtech.api.modularui2.GTGuiTextures;
import tectech.thing.gui.bec.MTEBECAssemblerGui;

public class SigmaBECFabryPerotResonatorGui extends MTEBECAssemblerGui {

    private final SigmaBECFabryPerotResonator resonator;

    public SigmaBECFabryPerotResonatorGui(SigmaBECFabryPerotResonator resonator) {
        super(resonator);
        this.resonator = resonator;
    }

    @Override
    protected int getBasePanelWidth() {
        return 268;
    }

    @Override
    protected int getTerminalRowWidth() {
        return 260;
    }

    @Override
    protected int getBasePanelHeight() {
        return super.getBasePanelHeight() + 94;
    }

    @Override
    protected int getTerminalRowHeight() {
        return super.getTerminalRowHeight() + 94;
    }

    @Override
    protected Flow createLeftPanelGapRow(ModularPanel parent, PanelSyncManager manager) {
        var projection = new BooleanSyncValue(resonator::isProjectionEnabled, resonator::setProjectionEnabled)
            .allowC2S();
        return super.createLeftPanelGapRow(parent, manager).child(
            new ToggleButton().size(18, 18)
                .value(projection)
                .overlay(true, GuiTextures.VISIBLE)
                .overlay(false, GuiTextures.INVISIBLE)
                .addTooltip(true, IKey.lang(KEY + "projection.hide"))
                .addTooltip(false, IKey.lang(KEY + "projection.show"))
                .tooltipShowUpTimer(0));
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager manager, ModularPanel parent) {
        var physical = new LongSyncValue(resonator::physicalNanites);
        manager.syncValue("sigmaPhysical", physical);
        var demand = new LongSyncValue(resonator::computationDemand);
        var supply = new LongSyncValue(resonator::computationSupply);
        var speed = new LongSyncValue(
            () -> resonator.swarm()
                .speedPercent());
        manager.syncValue("sigmaDemand", demand);
        manager.syncValue("sigmaSupply", supply);
        manager.syncValue("sigmaSpeed", speed);
        var stored = new LongSyncValue(resonator::storedLitres);
        var capacity = new LongSyncValue(() -> (long) resonator.getCondensateCapacity());
        var draw = new LongSyncValue(resonator::storageEUt);
        manager.syncValue("sigmaDraw", draw);
        manager.syncValue("sigmaStored", stored);
        manager.syncValue("sigmaCapacity", capacity);
        manager.registerSyncedAction(
            "sigmaRefresh",
            false,
            true,
            buffer -> resonator.refresh(manager.getPlayer(), buffer.readUnsignedByte()));
        Flow levels = Flow.row()
            .height(18)
            .fullWidth();
        for (int i = 0; i <= 5; i++) {
            int level = i;
            levels.child(
                new ButtonWidget<>().size(32, 18)
                    .background(GTGuiTextures.BUTTON_STANDARD)
                    .overlay(IKey.str("Σ " + i))
                    .onMousePressed(button -> {
                        if (button != 0) return false;
                        manager.callSyncedAction("sigmaRefresh", buffer -> buffer.writeByte(level));
                        return true;
                    }));
        }
        return super.createTerminalTextWidget(manager, parent)
            .child(
                IKey.dynamic(
                    () -> "§b" + StatCollector.translateToLocalFormatted(KEY + "physical", physical.getLongValue()))
                    .asWidget()
                    .widthRel(1))
            .child(
                IKey.dynamic(
                    () -> (supply.getLongValue() < demand.getLongValue() ? "§6" : "§a")
                        + StatCollector.translateToLocalFormatted(
                            KEY + "computation",
                            supply.getLongValue(),
                            demand.getLongValue(),
                            speed.getLongValue()))
                    .asWidget()
                    .widthRel(1))
            .child(
                IKey.dynamic(
                    () -> "§b" + StatCollector.translateToLocalFormatted(
                        KEY + "stored",
                        stored.getLongValue(),
                        capacity.getLongValue(),
                        draw.getLongValue()))
                    .asWidget()
                    .widthRel(1))
            .child(IKey.dynamic(() -> {
                var track = resonator.calibration();
                var route = track.applied();
                return "§e" + StatCollector.translateToLocalFormatted(
                    KEY + "stats",
                    track.settings()
                        .target(),
                    route.grade(),
                    route.score(),
                    route.speedPercent(),
                    route.powerPercent(),
                    route.naniteCap(),
                    route.freeContaminants(),
                    route.tolerance(),
                    route.storageLitresPerEU());
            })
                .asWidget()
                .widthRel(1))
            .child(
                IKey.dynamic(() -> "§f" + StatCollector.translateToLocal(KEY + "refresh"))
                    .asWidget()
                    .widthRel(1))
            .child(levels);
    }
}
