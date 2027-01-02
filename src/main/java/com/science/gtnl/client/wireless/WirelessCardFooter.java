package com.science.gtnl.client.wireless;

import com.cleanroommc.modularui.screen.RichTooltip;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardFooter extends WirelessCardCanvas<WirelessCardFooter> {

    private static final int BAR = 90, BAR_HEIGHT = 4, TRACK_ALPHA = 0x4D;

    private enum Metric {
        CHANNELS,
        ENTRANCES,
        DEVICES
    }

    public WirelessCardFooter(WirelessCardController controller) {
        super(controller);
    }

    @Override
    protected void paint(int width, int height) {
        WirelessCardSummary summary = controller.view()
            .summary();
        int right = width;
        right = metric(
            Metric.DEVICES,
            "devices",
            summary.online() + "/" + summary.devices(),
            right,
            height,
            skin.panelText);
        boolean limited = summary.entranceLimit() > 0;
        right = metric(
            Metric.ENTRANCES,
            "entrances",
            limited ? summary.entrances() + "/" + summary.entranceLimit() : Integer.toString(summary.entrances()),
            right,
            height,
            limited && summary.entrances() >= summary.entranceLimit() ? skin.warning : skin.panelText);
        paintChannels(summary, right, height);
    }

    private int metric(Metric metric, String key, String value, int right, int height, int ink) {
        String label = WirelessCardGui.tr(key);
        int x = right - skin.width(value);
        skin.label(value, x, 0, ink);
        x -= skin.width(label) + 4;
        skin.label(label, x, 0, skin.panelSub);
        zone(WirelessCardHit.STATUS, WirelessCardPlace.LINE, metric, x, 0, right - x, height);
        return x - 14;
    }

    private void paintChannels(WirelessCardSummary summary, int right, int height) {
        String notice = summary.bound()
            ? summary.sourceLoaded() ? "" : summary.sourceSplit() ? "source_split" : "source_waiting"
            : "bind_hint";
        if (!notice.isEmpty()) {
            skin.label(
                skin.trim(WirelessCardGui.tr(notice), right),
                0,
                0,
                summary.sourceSplit() || !summary.bound() ? skin.bad : skin.warning);
            zone(WirelessCardHit.STATUS, WirelessCardPlace.LINE, Metric.CHANNELS, 0, 0, right, height);
            return;
        }
        int x = skin.label(WirelessCardGui.tr("channels"), 0, 0, skin.panelSub) + 5;
        String value = summary.channels() ? summary.usageKnown() ? summary.used() + "/" + summary.capacity() : "?"
            : "∞";
        boolean measured = summary.channels() && summary.usageKnown();
        int alarm = measured && summary.full() ? skin.bad : measured && summary.nearlyFull() ? skin.warning : 0;
        skin.rect(x, 2, BAR, BAR_HEIGHT, WirelessCardSkin.alpha(TRACK_ALPHA, skin.line));
        if (measured) skin.rect(
            x,
            2,
            (int) ((long) BAR * Math.min(summary.used(), summary.capacity()) / summary.capacity()),
            BAR_HEIGHT,
            alarm == 0 ? skin.good : alarm);
        int end = x + BAR + 5 + skin.label(value, x + BAR + 5, 0, alarm == 0 ? skin.panelText : alarm);
        zone(WirelessCardHit.STATUS, WirelessCardPlace.LINE, Metric.CHANNELS, 0, 0, end, height);
    }

    @Override
    protected boolean press(WirelessCardZone zone, int button) {
        return false;
    }

    @Override
    protected void describe(WirelessCardZone zone, RichTooltip tooltip) {
        WirelessCardSummary summary = controller.view()
            .summary();
        switch ((Metric) zone.subject) {
            case CHANNELS -> describeChannels(summary, tooltip);
            case ENTRANCES -> {
                tooltip.addLine(WirelessCardGui.tr("entrances") + " " + summary.entrances());
                if (summary.entranceLimit() > 0) WirelessCardController
                    .gray(tooltip, WirelessCardGui.tr("entrances.limit", summary.entranceLimit()));
                WirelessCardController.gray(tooltip, WirelessCardGui.tr("entrances.tip"));
            }
            case DEVICES -> {
                tooltip.addLine(WirelessCardGui.tr("online_metric", summary.online(), summary.devices()));
                if (summary.offline() > 0)
                    WirelessCardController.gray(tooltip, WirelessCardGui.tr("offline_metric", summary.offline()));
                if (summary.missing() > 0)
                    WirelessCardController.gray(tooltip, WirelessCardGui.tr("missing_metric", summary.missing()));
            }
        }
    }

    private static void describeChannels(WirelessCardSummary summary, RichTooltip tooltip) {
        if (!summary.bound()) {
            tooltip.addLine(WirelessCardGui.tr("unbound"));
            WirelessCardController.gray(tooltip, WirelessCardGui.tr("bind_hint"));
            return;
        }
        if (!summary.sourceLoaded())
            tooltip.addLine(WirelessCardGui.tr(summary.sourceSplit() ? "source_split" : "source_waiting"));
        else if (!summary.channels()) tooltip.addLine(WirelessCardGui.tr("unlimited"));
        else if (!summary.usageKnown()) tooltip.addLine(WirelessCardGui.tr("usage_unknown"));
        else {
            tooltip.addLine(WirelessCardGui.tr("used_metric", summary.used(), summary.capacity()));
            WirelessCardController
                .gray(tooltip, WirelessCardGui.tr("free_metric", Math.max(0, summary.capacity() - summary.used())));
        }
        if (!summary.sourceLabel()
            .isEmpty()) WirelessCardController.gray(tooltip, WirelessCardGui.tr("source", summary.sourceLabel()));
    }
}
