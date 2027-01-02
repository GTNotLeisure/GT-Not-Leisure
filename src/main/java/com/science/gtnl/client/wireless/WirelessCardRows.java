package com.science.gtnl.client.wireless;

import java.util.List;

import com.cleanroommc.modularui.screen.RichTooltip;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.science.gtnl.config.WirelessCardClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public abstract class WirelessCardRows<W extends WirelessCardRows<W>> extends WirelessCardCanvas<W> {

    public static final int ROW = 24, LINE = 18, BAND = 15;
    protected static final int STRIP_STEP = 18, TOOLS = 3 * WirelessCardSkin.KEY_WIDTH, SIGN_STEP = 12;
    private static final int PICKED_FILL = 0xFF517497, WHITE = 0xFFFFFFFF, SLOT_FILL = 0x30000000;

    protected int numbers;
    private Object cut;

    protected WirelessCardRows(WirelessCardController controller) {
        super(controller);
    }

    protected void begin() {
        cut = null;
        numbers = controller.view()
            .numberDigits() * skin.width("0");
    }

    protected boolean rowLit(WirelessCardPlace place, Object subject, int x, int y, int width, int height) {
        return lit(x, y, width, height) || controller.menuFrom(place, subject);
    }

    protected void state(WirelessCardStatus status, String amount, int x, int y, boolean lit) {
        skin.sign(status, x, y, true);
        skin.text(amount, x + SIGN_STEP, y, lit ? skin.litInk(status) : skin.ink(status));
    }

    protected void treeLine(int x, int y, int height) {
        skin.rect(x, y, 1, height, skin.tree);
    }

    protected void branch(int x, int y, int height, boolean last) {
        treeLine(x, y, last ? 10 : height);
        skin.rect(x, y + 9, 6, 1, skin.tree);
    }

    protected void strip(WirelessCardGroup group, WirelessCardPlace place, int x, int y, int slots, boolean rowLit) {
        List<WirelessCardPart> parts = group.parts;
        boolean big = place == WirelessCardPlace.ROW;
        int match = controller.view()
            .searchActive() ? firstFound(parts) : -1, shown = Math.min(slots, parts.size());
        for (int n = 0; n < shown; n++) {
            WirelessCardPart part = parts.get(n == slots - 1 && match >= slots ? match : n);
            int left = x + n * STRIP_STEP, top = y + (big ? 3 : 1);
            boolean picked = lit(left, y, STRIP_STEP, big ? ROW : LINE);
            if (picked) {
                skin.rect(left - 1, top - 1, 18, 18, WHITE);
                skin.rect(left, top, 16, 16, PICKED_FILL);
            } else skin.rect(left, top, 16, 16, SLOT_FILL);
            WirelessCardSkin.item(
                context,
                controller.view()
                    .icon(part),
                left,
                top);
            if (match >= 0 && !part.found || part.status == WirelessCardStatus.PAUSED && !picked)
                skin.veil(left, top, 16, rowLit);
            else if (match >= 0) skin.frame(left - 1, top - 1, 18, 18, WHITE);
            if (part.status == WirelessCardStatus.NO_CHANNEL || part.status == WirelessCardStatus.CONFLICT)
                skin.plate(part.status, left + 10, top + 10);
            zone(WirelessCardHit.PART, place, part, left, y, STRIP_STEP, big ? ROW : LINE);
        }
        if (parts.size() > slots) skin.text(
            "+" + (parts.size() - slots),
            x + slots * STRIP_STEP + 1,
            y + (big ? 8 : 5),
            rowLit ? skin.highlightText : skin.sub);
    }

    private static int firstFound(List<WirelessCardPart> parts) {
        for (int i = 0; i < parts.size(); i++) if (parts.get(i).found) return i;
        return -1;
    }

    protected void tools(Object subject, WirelessCardPlace place, int right, int y, int height) {
        int x = right - TOOLS;
        tool(WirelessCardHit.TELEPORT, AE2Icon.MOVE_TO, subject, place, x, y, height);
        tool(WirelessCardHit.HIGHLIGHT, AE2Icon.VISIBLE, subject, place, x + WirelessCardSkin.KEY_WIDTH, y, height);
        tool(WirelessCardHit.MORE, AE2Icon.MORE, subject, place, x + 2 * WirelessCardSkin.KEY_WIDTH, y, height);
    }

    private void tool(WirelessCardHit hit, AE2Icon icon, Object subject, WirelessCardPlace place, int x, int y,
        int height) {
        boolean lit = lit(x, y, WirelessCardSkin.KEY_WIDTH, height)
            || hit == WirelessCardHit.MORE && controller.menuFrom(place, subject);
        skin.key(context, icon, x, y, height, lit, false);
        zone(hit, place, subject, x, y, WirelessCardSkin.KEY_WIDTH, height);
    }

    protected void kind(WirelessCardKind kind, int x, int y, int width) {
        boolean lit = controller.opened(kind) || lit(x, y, width, LINE);
        int ink = lit ? skin.highlightText : skin.text, step = SIGN_STEP + 3 + numbers, stop = x + width - 3;
        skin.row(x, y, width, LINE, lit);
        WirelessCardSkin.item(context, kind.icon, x + 3, y + 1);
        for (int i = WirelessCardStatus.ONLINE.ordinal() - 1; i >= 0; i--) {
            if (kind.counts[i] == 0) continue;
            stop -= step;
            state(WirelessCardStatus.at(i), Integer.toString(kind.counts[i]), stop + 1, y + 5, lit);
        }
        String amount = "×" + kind.groups.size();
        int room = stop - x - 28 - skin.width(amount);
        int end = x + 26 + skin.text(kind.name, x + 22, y + 5, ink, room);
        skin.text(amount, end, y + 5, lit ? ink : skin.sub);
        if (lit && skin.width(kind.name) > room) cut = kind;
        zone(WirelessCardHit.KIND, WirelessCardPlace.KIND, kind, x, y, width, LINE);
    }

    protected boolean edited(WirelessCardPlace place, Object subject, int x, int y, int width, int height) {
        if (!controller.editing(place, subject)) return false;
        if (!clipped(y, height)) controller.placeEditor(this, x, y + (height - LINE) / 2, width);
        return true;
    }

    protected String heading(WirelessCardGroup group) {
        String title = controller.view()
            .title(group);
        return title.isEmpty() ? group.kindName : title;
    }

    protected String name(WirelessCardGroup group) {
        String title = controller.view()
            .title(group);
        return title.isEmpty() ? group.place : title;
    }

    protected boolean named(WirelessCardGroup group) {
        return !controller.view()
            .title(group)
            .isEmpty();
    }

    protected void part(WirelessCardPart part, WirelessCardPlace place, int x, int right, int y, boolean last) {
        boolean lit = rowLit(place, part, x + 14, y, right - x - 14, LINE);
        int ink = lit ? skin.highlightText : skin.text, sub = lit ? skin.highlightText : skin.sub, edge = right - 5;
        if (lit) skin.row(x + 14, y, right - x - 14, LINE, true);
        branch(x + 6, y, LINE, last);
        WirelessCardSkin.item(
            context,
            controller.view()
                .icon(part),
            x + 17,
            y + 1);
        if (edited(place, part, x + 36, y, edge - x - 36, LINE)) return;
        zone(WirelessCardHit.PART, place, part, x + 14, y, right - x - 14, LINE);
        int stop = edge - TOOLS - 4;
        if (lit) tools(part, place, edge, y, 17);
        else {
            stop = edge - SIGN_STEP - numbers;
            skin.sign(part.status, stop, y + 5, true);
            if (part.status != WirelessCardStatus.ONLINE)
                stop -= skin.textLeftOf(part.status.label(), stop - 4, y + 5, skin.ink(part.status)) + 4;
        }
        String label = controller.view()
            .label(part);
        int next = x + 45 + skin.text(label, x + 37, y + 5, ink, stop - x - 41);
        String tail = label.equals(part.selfName) ? part.place
            : WirelessCardClientConfig.showCoordinates ? part.selfName + "  " + part.place : part.selfName;
        if (stop - next > 32) skin.text(tail, next, y + 5, sub, stop - next - 4);
    }

    @Override
    protected boolean press(WirelessCardZone zone, int button) {
        boolean recent = zone.hit == WirelessCardHit.RECENT;
        if (button == 1) {
            if (zone.hit != WirelessCardHit.GROUP && !recent) return false;
            controller.toggleFavorite(zone.group());
            return true;
        }
        switch (zone.hit) {
            case GROUP -> controller.click(zone.place, zone.group());
            case KIND -> controller.click((WirelessCardKind) zone.subject);
            case PART, RECENT -> {
                if (zone.place == WirelessCardPlace.MATE && controller.selected() != zone.group())
                    controller.click(zone.place, zone.group());
                controller.open((WirelessCardPart) zone.subject);
            }
            case TELEPORT -> controller.teleport(zone.subject);
            case HIGHLIGHT -> controller.highlight(zone.subject);
            case MORE -> controller
                .openMenu(zone.place, zone.subject, getArea().x + zone.right + 4, getArea().y + zone.bottom);
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void describe(WirelessCardZone zone, RichTooltip tooltip) {
        switch (zone.hit) {
            case GROUP -> controller.describe(zone.group(), tooltip);
            case KIND -> {
                if (cut == zone.subject) tooltip.addLine(((WirelessCardKind) zone.subject).name);
            }
            case PART -> controller.describe((WirelessCardPart) zone.subject, tooltip);
            case RECENT -> {
                controller.describe((WirelessCardPart) zone.subject, tooltip);
                WirelessCardController.gray(
                    tooltip,
                    WirelessCardGui.tr(zone.group().favorite ? "favorite.remove_hint" : "favorite.add_hint"));
            }
            case TELEPORT -> tooltip.addLine(WirelessCardGui.tr("go"));
            case HIGHLIGHT -> tooltip.addLine(WirelessCardGui.tr("mark"));
            case TEXT -> tooltip.addLine((String) zone.subject);
            default -> {}
        }
    }
}
