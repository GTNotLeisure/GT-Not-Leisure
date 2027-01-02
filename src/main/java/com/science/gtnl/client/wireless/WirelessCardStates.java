package com.science.gtnl.client.wireless;

import com.cleanroommc.modularui.screen.RichTooltip;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardStates extends WirelessCardCanvas<WirelessCardStates> {

    private static final int HEIGHT = 15, PAD = 6;

    private final int[] counts = new int[WirelessCardStatus.COUNT];
    private long shown = -1;
    private Integer shownDimension;

    public WirelessCardStates(WirelessCardController controller) {
        super(controller);
    }

    private static int cell(WirelessCardSkin skin, WirelessCardStatus status, int count, boolean labelled) {
        int width = 2 * PAD + WirelessCardSkin.SIGN;
        if (count == 0) return width;
        if (labelled) width += skin.width(status.label()) + 3;
        return width + skin.width(Integer.toString(count)) + 3;
    }

    private static int width(WirelessCardSkin skin, int[] counts, WirelessCardStatus chosen, int dropped) {
        int width = -1;
        for (int i = 0; i < WirelessCardStatus.COUNT; i++) {
            WirelessCardStatus status = WirelessCardStatus.shownAt(i);
            width += cell(skin, status, counts[status.ordinal()], labelled(status, chosen, dropped)) + 1;
        }
        return width;
    }

    private static boolean labelled(WirelessCardStatus status, WirelessCardStatus chosen, int dropped) {
        return dropped == 0 || status != WirelessCardStatus.ONLINE && (dropped == 1 || status == chosen);
    }

    private static int dropped(WirelessCardSkin skin, int[] counts, WirelessCardStatus chosen, int room) {
        int dropped = 0;
        while (dropped < 2 && width(skin, counts, chosen, dropped) > room) dropped++;
        return dropped;
    }

    public static int usualWidth(WirelessCardSkin skin, WirelessCardClientView view, int room) {
        int[] counts = new int[WirelessCardStatus.COUNT];
        for (WirelessCardGroup group : view.groups()) counts[group.status.ordinal()]++;
        return width(skin, counts, null, dropped(skin, counts, null, room));
    }

    @Override
    protected void paint(int width, int height) {
        WirelessCardClientView view = controller.view();
        WirelessCardState state = controller.state();
        if (shown != view.version() || shownDimension != state.dimension) {
            shown = view.version();
            shownDimension = state.dimension;
            view.countStates(counts);
        }
        WirelessCardStatus chosen = state.filter;
        int dropped = dropped(skin, counts, chosen, width), total = width(skin, counts, chosen, dropped), x = 0;
        skin.rect(0, 0, total, HEIGHT, skin.recessed);
        skin.rect(0, 0, total, 1, skin.recessedTop);
        skin.rect(0, HEIGHT, total, 1, skin.recessedBottom);
        WirelessCardStatus before = null;
        for (int i = 0; i < WirelessCardStatus.COUNT; i++) {
            WirelessCardStatus status = WirelessCardStatus.shownAt(i);
            int count = counts[status.ordinal()];
            boolean labelled = labelled(status, chosen, dropped), picked = status == chosen;
            int cell = cell(skin, status, count, labelled);
            if (before != null && !picked && before != chosen) skin.rect(x - 1, 3, 1, 9, skin.divider);
            if (picked) skin.row(x, 0, cell, HEIGHT, true);
            else if (count > 0 && lit(x, 0, cell, HEIGHT)) skin.rect(x, 0, cell, HEIGHT, skin.hover);
            paint(status, count, labelled, picked, x);
            zone(WirelessCardHit.STATUS, WirelessCardPlace.LINE, status, x, 0, cell, HEIGHT);
            before = status;
            x += cell + 1;
        }
    }

    private void paint(WirelessCardStatus status, int count, boolean labelled, boolean picked, int x) {
        skin.panelSign(status, x + PAD, 4, count > 0);
        if (count == 0) return;
        int ink = picked ? skin.highlightText : status == WirelessCardStatus.ONLINE ? skin.panelSub : skin.panelText;
        int at = x + PAD + WirelessCardSkin.SIGN + 3;
        if (labelled) at += skin.label(status.label(), at, 4, ink) + 3;
        skin.label(Integer.toString(count), at, 4, ink);
    }

    @Override
    protected boolean press(WirelessCardZone zone, int button) {
        WirelessCardState state = controller.state();
        WirelessCardStatus status = (WirelessCardStatus) zone.subject;
        if (button != 0 || state.filter != status && counts[status.ordinal()] == 0) return false;
        state.filter = state.filter == status ? null : status;
        state.scroll = 0;
        state.touch();
        return true;
    }

    @Override
    protected void describe(WirelessCardZone zone, RichTooltip tooltip) {
        WirelessCardStatus status = (WirelessCardStatus) zone.subject;
        tooltip.addLine(status.label() + " " + counts[status.ordinal()]);
        WirelessCardController
            .gray(tooltip, WirelessCardGui.tr(controller.state().filter == status ? "filter.clear" : "filter.apply"));
    }
}
