package com.science.gtnl.client.wireless;

import java.util.List;

import com.science.gtnl.common.wireless.remote.RemoteDeviceState;
import com.science.gtnl.config.WirelessCardClientConfig;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectLists;

@SideOnly(Side.CLIENT)
public class WirelessCardMates extends WirelessCardRows<WirelessCardMates> {

    private static final int MAX_NAME = 96, STAR = 13, MORE = 13, CARET = 12, NEST = 12, INSET = 5;
    private static final int STATE = 17, CAUSE = 12, REMEDY = 13;

    private final Runnable content = this::paintLines;
    private List<WirelessCardGroup> groups = ObjectLists.emptyList();
    private long shownData = -1;
    private int shownWidth, written;
    private int names, chips, signs, slots;
    private WirelessCardKind shownKind;

    public WirelessCardMates(WirelessCardController controller) {
        super(controller);
    }

    private static boolean unfolds(WirelessCardGroup group) {
        return group.listsParts() || group.status != WirelessCardStatus.ONLINE;
    }

    private static String stateText(WirelessCardGroup group) {
        return group.status.label() + " " + group.amount;
    }

    private static boolean beside(WirelessCardSkin skin, WirelessCardGroup group, String cause, int width) {
        return skin.width(cause) + skin.width(stateText(group)) + 18 < width;
    }

    private static int reasonHeight(WirelessCardSkin skin, WirelessCardController controller, WirelessCardGroup group,
        int width) {
        if (group.status == WirelessCardStatus.ONLINE) return 0;
        String cause = controller.cause(group.status);
        return STATE + (cause.isEmpty() || beside(skin, group, cause, width) ? 0 : CAUSE)
            + (controller.remedy(group.status)
                .isEmpty() ? 0 : REMEDY);
    }

    private static int nestHeight(WirelessCardSkin skin, WirelessCardController controller, WirelessCardGroup group,
        int width) {
        return reasonHeight(skin, controller, group, width - NEST - 2)
            + (group.listsParts() ? group.parts.size() * LINE : 0);
    }

    public static int height(WirelessCardSkin skin, WirelessCardController controller, WirelessCardKind kind,
        int width) {
        int nest = 0;
        for (WirelessCardGroup group : kind.groups) nest = Math.max(nest, nestHeight(skin, controller, group, width));
        return kind.groups.size() * LINE + nest;
    }

    private int openIndex() {
        WirelessCardGroup chosen = controller.selected();
        return chosen != null && controller.state().machine.equals(chosen.key) && unfolds(chosen)
            ? groups.indexOf(chosen)
            : -1;
    }

    private int top(int index, int open, int nest) {
        return index * LINE + (open >= 0 && index > open ? nest : 0);
    }

    private int nest(int open) {
        return open < 0 ? 0 : nestHeight(skin, controller, groups.get(open), getArea().width);
    }

    @Override
    protected void paint(int width, int height) {
        begin();
        WirelessCardGroup chosen = controller.selected();
        WirelessCardKind kind = chosen == null ? null
            : controller.view()
                .kindOf(chosen);
        if (kind == null) return;
        measure(kind, width);
        skin.look.drawWell(0, 0, width, height);
        WirelessCardState state = controller.state();
        scroll.limit(groups.size() * LINE + nest(openIndex()), height - 3);
        if (state.matesScroll != written) scroll.jump(state.matesScroll);
        state.matesScroll = written = scroll.position();
        clip(1, 2, width - 1, height - 1, content);
    }

    private void measure(WirelessCardKind kind, int width) {
        long version = controller.view()
            .version();
        if (kind == shownKind && version == shownData && width == shownWidth) return;
        shownKind = kind;
        shownData = version;
        shownWidth = width;
        groups = kind.groups;
        names = signs = chips = 0;
        int most = 0;
        for (WirelessCardGroup group : groups) {
            names = Math.max(names, skin.width(name(group)) + (group.favorite ? STAR : 0));
            if (group.status != WirelessCardStatus.ONLINE)
                signs = Math.max(signs, SIGN_STEP + 2 + skin.width(group.amount));
            if (!group.energy.isEmpty()) chips = Math.max(chips, skin.width(group.energy) + 9);
            if (group.varied) most = Math.max(most, group.parts.size());
        }
        names = Math.min(names, MAX_NAME);
        int free = width - CARET - names - 15 - signs;
        slots = fitting(free - chips, most);
        if (chips > 0 && slots < Math.min(2, most)) {
            chips = 0;
            slots = fitting(free, most);
        }
    }

    private static int fitting(int room, int most) {
        int fits = Math.max(0, room / STRIP_STEP);
        return fits >= most ? most : Math.max(0, (room - MORE) / STRIP_STEP);
    }

    public boolean showsEnergy() {
        return chips > 0;
    }

    private void paintLines() {
        int start = 2 - scroll.position(), left = 1, right = getArea().width - 1, bottom = getArea().height - 1;
        int open = openIndex(), nest = nest(open);
        for (int i = 0; i < groups.size(); i++) {
            int y = start + top(i, open, nest);
            if (y >= bottom) return;
            if (y + LINE > 2) paint(groups.get(i), left, right, y, i == open);
            if (i == open) paintNest(groups.get(i), left, right, y + LINE, nest, bottom);
        }
    }

    private void paint(WirelessCardGroup group, int left, int right, int y, boolean open) {
        WirelessCardPlace place = WirelessCardPlace.MATE;
        boolean lit = controller.selected() == group || lit(left, y, right - left, LINE);
        int ink = lit ? skin.highlightText : skin.text, sub = lit ? skin.highlightText : skin.sub;
        if (lit) skin.row(left, y, right - left, LINE, true);
        else skin.rect(left, y, right - left, LINE, skin.wash);
        if (unfolds(group)) skin.caret(left + 4, y + 7, open, ink);
        zone(WirelessCardHit.GROUP, place, group, left, y, right - left, LINE);
        int x = left + CARET;
        int width = skin.text(name(group), x, y + 5, ink, names - (group.favorite ? STAR : 0));
        if (group.favorite) skin.star(x + 4 + width, y + 4);
        x += names + 6;
        if (chips > 0 && !group.energy.isEmpty()) skin.tier(group.energy, x, y + 5);
        if (group.status != WirelessCardStatus.ONLINE) state(group.status, group.amount, right - 3 - signs, y + 5, lit);
        if (group.varied && !open) strip(group, place, x + chips, y, slots, lit);
        else if (!group.varied && group.parts.size() > 1 && group.status == WirelessCardStatus.ONLINE)
            skin.textLeftOf("×" + group.parts.size(), right - 5 - signs, y + 5, sub);
    }

    private void paintNest(WirelessCardGroup group, int left, int right, int y, int height, int bottom) {
        int inner = left + NEST;
        skin.rect(left, y, right - left, height, skin.nest);
        if (group.status != WirelessCardStatus.ONLINE) {
            int reason = reasonHeight(skin, controller, group, right - inner);
            if (group.listsParts()) treeLine(left + 5, y, reason);
            paintReason(group, inner + INSET, right - INSET, y);
            y += reason;
        }
        if (!group.listsParts()) return;
        List<WirelessCardPart> parts = group.parts;
        for (int i = Math.max(0, (2 - y) / LINE); i < parts.size() && y + i * LINE < bottom; i++) {
            branch(left + 5, y + i * LINE, LINE, i == parts.size() - 1);
            paint(group, parts.get(i), inner, right, y + i * LINE);
        }
    }

    private void paintReason(WirelessCardGroup group, int left, int right, int y) {
        String cause = controller.cause(group.status), remedy = controller.remedy(group.status);
        skin.text(stateText(group), left, y + 5, skin.ink(group.status));
        if (!cause.isEmpty() && beside(skin, group, cause, right - left + 2 * INSET))
            skin.textLeftOf(cause, right, y + 5, skin.text);
        else if (!cause.isEmpty()) {
            y += CAUSE;
            line(cause, left, right, y + 5, skin.text);
        }
        if (!remedy.isEmpty()) line(remedy, left, right, y + STATE + 1, skin.sub);
    }

    private void line(String text, int left, int right, int y, int color) {
        skin.text(text, left, y, color, right - left);
        if (skin.width(text) > right - left)
            zone(WirelessCardHit.TEXT, WirelessCardPlace.PANE, text, left, y - 1, right - left, 11);
    }

    private void paint(WirelessCardGroup group, WirelessCardPart part, int left, int right, int y) {
        WirelessCardPlace place = WirelessCardPlace.PANE;
        boolean lit = rowLit(place, part, left, y, right - left, LINE);
        int ink = lit ? skin.highlightText : skin.text,
            sub = lit ? skin.highlightText : WirelessCardSkin.faint(skin.sub);
        if (lit) skin.row(left, y, right - left, LINE, true);
        WirelessCardSkin.item(
            context,
            controller.view()
                .icon(part),
            left + 3,
            y + 1);
        if (part.status == WirelessCardStatus.PAUSED && !lit) skin.veil(left + 3, y + 1, 16, false);
        if (edited(place, part, left + 22, y, right - left - 23, LINE)) return;
        zone(WirelessCardHit.PART, place, part, left, y, right - left, LINE);
        int stop = right - INSET;
        if (lit) {
            tools(part, place, stop, y, 17);
            stop -= TOOLS + 2;
        } else if (part.status != WirelessCardStatus.ONLINE) {
            skin.sign(part.status, stop - 9, y + 5, true);
            stop -= 13;
        }
        String label = controller.view()
            .label(part);
        boolean told = group.varied || !part.name.isEmpty();
        int next = left + 29 + skin.text(told ? label : part.place, left + 23, y + 5, ink, stop - left - 25);
        if (!told) return;
        String more = !part.name.isEmpty() && group.varied ? part.selfName : part.place;
        boolean wanted = WirelessCardClientConfig.showCoordinates || !more.equals(part.place);
        if (wanted && next + skin.width(more) <= stop - 2 && part.remote != RemoteDeviceState.STALE)
            skin.text(more, next, y + 5, sub);
    }

    @Override
    protected boolean press(WirelessCardZone zone, int button) {
        int index = button == 0 && zone.hit == WirelessCardHit.GROUP ? groups.indexOf(zone.group()) : -1;
        int open = openIndex(), before = index < 0 ? 0 : top(index, open, nest(open));
        boolean done = super.press(zone, button);
        if (index < 0) return done;
        open = openIndex();
        // The clicked row stays under the cursor while the row opened before it closes.
        controller.state().matesScroll = Math.max(0, scroll.position() + top(index, open, nest(open)) - before);
        return done;
    }
}
