package com.science.gtnl.client.wireless;

import java.util.Comparator;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.cleanroommc.modularui.screen.RichTooltip;
import com.science.gtnl.config.WirelessCardClientConfig;
import com.science.gtnl.config.WirelessCardClientConfig.Order;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;

@SideOnly(Side.CLIENT)
public class WirelessCardList extends WirelessCardRows<WirelessCardList> {

    private static final int RECENT = 20, MESSAGE = 40, TOP = 2, BOTTOM = 1, WIDE_CELL = 300, WIDE_LIST = 450;
    private static final int SHORT_STRIP = 6, LONG_STRIP = 9, SIGNS = 56, NARROWEST_CELL = 116;
    private static final String HALF_MACHINES = ":gt", HALF_DEVICES = ":me", FOUND = ":found";

    private enum Type {

        RECENT(WirelessCardList.RECENT),
        BAND(WirelessCardRows.BAND),
        KINDS(LINE),
        FAVORITES(LINE),
        EDGE(1),
        MACHINE(LINE),
        PART(LINE),
        ROW(WirelessCardRows.ROW),
        MESSAGE(WirelessCardList.MESSAGE);

        private final int height;

        Type(int height) {
            this.height = height;
        }
    }

    private record Band(String title, String tail, int[] counts, boolean open, String[] keys) {}

    private static class Line {

        private final Type type;
        private final Object subject;
        private final int y;
        private WirelessCardPlace place = WirelessCardPlace.LINE;
        private List<?> cells;
        private int from, to;
        private boolean washed, last, nested, trunk, far;

        private Line(Type type, Object subject, int y) {
            this.type = type;
            this.subject = subject;
            this.y = y;
        }

        private boolean holds(WirelessCardPlace place, String key) {
            if (cells == null)
                return this.place == place && subject instanceof WirelessCardGroup group && group.key.equals(key);
            for (int i = from; i < to; i++) {
                Object cell = cells.get(i);
                if (place == WirelessCardPlace.KIND && cell instanceof WirelessCardKind kind && kind.key.equals(key))
                    return true;
                if (place == WirelessCardPlace.FAVORITE && cell instanceof WirelessCardGroup group
                    && group.key.equals(key)) return true;
            }
            return false;
        }
    }

    private final ObjectList<Line> lines = new ObjectArrayList<>();
    private final ObjectList<WirelessCardPart> recents = new ObjectArrayList<>();
    private final Runnable content = this::paintLines;
    private long shownData = -1, shownState = -1, shownSettings = -1;
    private int shownWidth, height, columns, half, slots, stateWidth, written;
    private int favoritePlaces, favoriteWords;
    private boolean slim, moveAnchor;
    private WirelessCardPlace anchorPlace;
    private String anchor = "";
    private int anchorY;

    public WirelessCardList(WirelessCardController controller) {
        super(controller);
    }

    @Override
    protected void paint(int width, int height) {
        begin();
        skin.look.drawWell(0, 0, width, height);
        WirelessCardState state = controller.state();
        refresh(width, state);
        scroll.limit(this.height, height - TOP - BOTTOM);
        if (moveAnchor) {
            moveAnchor = false;
            keepAnchor();
        } else if (state.scroll != written) scroll.jump(state.scroll);
        if (controller.view()
            .summary()
            .received()) state.scroll = written = scroll.position();
        clip(1, TOP, width - 1, height - BOTTOM, content);
    }

    public static int columns(int width, int wanted) {
        return Math.max(1, Math.min(wanted, (width - 1) / (NARROWEST_CELL + 1)));
    }

    private void refresh(int width, WirelessCardState state) {
        WirelessCardClientView view = controller.view();
        if (shownData == view.version() && shownState == state.version()
            && shownSettings == controller.settingsVersion()
            && shownWidth == width) return;
        shownData = view.version();
        shownState = state.version();
        shownSettings = controller.settingsVersion();
        shownWidth = width;
        slim = controller.selected() != null;
        columns = columns(width, WirelessCardClientConfig.columns - (slim ? 1 : 0));
        half = (width - 2 - columns + 1) / columns;
        slots = width < WIDE_LIST ? SHORT_STRIP : LONG_STRIP;
        stateWidth = SIGNS;
        for (int i = 0; i < WirelessCardStatus.COUNT; i++) stateWidth = Math.max(
            stateWidth,
            skin.width(
                WirelessCardStatus.at(i)
                    .label()));
        height = 0;
        lines.clear();
        build(view, state);
    }

    private Line add(Type type, Object subject) {
        Line line = new Line(type, subject, height);
        lines.add(line);
        height += type.height;
        return line;
    }

    private void build(WirelessCardClientView view, WirelessCardState state) {
        if (state.searching()) {
            addResults(view, state, true);
            return;
        }
        addRecents(view);
        addFavorites(view, state);
        if (!view.summary()
            .grouped()) {
            addResults(view, state, false);
            return;
        }
        int before = lines.size();
        for (WirelessCardDimension place : view.dimensions())
            if (state.dimension == null || state.dimension == place.id) addDimension(view, state, place);
        if (lines.size() == before) add(Type.MESSAGE, emptyText(view));
    }

    private static String emptyText(WirelessCardClientView view) {
        WirelessCardSummary summary = view.summary();
        if (!summary.received() || summary.initializing()) return WirelessCardGui.tr("initializing");
        return WirelessCardGui.tr(view.isEmpty() ? "empty" : "no_matches");
    }

    private void addRecents(WirelessCardClientView view) {
        recents.clear();
        if (!WirelessCardClientConfig.showRecent) return;
        LongList ids = view.memory()
            .recent();
        for (int i = 0; i < ids.size(); i++) {
            WirelessCardPart part = view.part(ids.getLong(i));
            if (part != null) recents.add(part);
        }
        recents.sort(Comparator.comparing(part -> !part.group.favorite));
        if (!recents.isEmpty()) add(Type.RECENT, recents);
    }

    private void addFavorites(WirelessCardClientView view, WirelessCardState state) {
        ObjectList<WirelessCardGroup> mine = new ObjectArrayList<>();
        int[] counts = new int[WirelessCardStatus.COUNT];
        favoritePlaces = favoriteWords = 0;
        for (WirelessCardGroup group : view.favorites()) {
            if (state.dimension != null && state.dimension != group.dimension) continue;
            mine.add(group);
            counts[group.status.ordinal()]++;
            favoritePlaces = Math.max(favoritePlaces, skin.width(group.place));
            favoriteWords = Math.max(favoriteWords, skin.width(name(group)) + skin.width(kindText(group)));
        }
        if (mine.isEmpty()) return;
        boolean open = !state.folded(WirelessCardState.FAVORITES, false);
        addBand(
            WirelessCardGui.tr("favorites"),
            WirelessCardGui.tr("groups_count", mine.size()),
            counts,
            open,
            WirelessCardState.FAVORITES);
        if (!open) return;
        for (int i = 0; i < mine.size(); i += columns) {
            int end = Math.min(mine.size(), i + columns);
            addCells(Type.FAVORITES, mine, i, end);
            if (controller.split()) continue;
            for (int n = i; n < end; n++) {
                WirelessCardGroup group = mine.get(n);
                if (!state.favorite.equals(group.key)) continue;
                add(Type.EDGE, null).washed = true;
                addParts(group, WirelessCardPlace.FAVORITE, true, false, false);
                add(Type.EDGE, null).washed = true;
            }
        }
    }

    private void addCells(Type type, List<?> cells, int from, int to) {
        Line line = add(type, null);
        line.cells = cells;
        line.from = from;
        line.to = to;
    }

    private void addBand(String title, String tail, int[] counts, boolean open, String... keys) {
        add(Type.BAND, new Band(title, tail, counts, open, keys));
    }

    private void addParts(WirelessCardGroup group, WirelessCardPlace place, boolean washed, boolean nested,
        boolean trunk) {
        for (int i = 0; i < group.parts.size(); i++) {
            Line line = add(Type.PART, group.parts.get(i));
            line.place = place;
            line.washed = washed;
            line.nested = nested;
            line.trunk = trunk;
            line.last = i == group.parts.size() - 1;
        }
    }

    private void addDimension(WirelessCardClientView view, WirelessCardState state, WirelessCardDimension place) {
        boolean away = view.dimensions()
            .get(0) != place, known = !state.folded(place.id + HALF_MACHINES, away);
        boolean devices = !state.folded(place.id + HALF_DEVICES, away);
        boolean machinesOpen = known && !place.gregtech.isEmpty(),
            devicesOpen = devices && !place.appliedEnergistics.isEmpty();
        if (!machinesOpen && !devicesOpen) {
            addBand(
                place.name,
                WirelessCardGui.tr("kinds_count", place.kindCount()),
                place.counts,
                false,
                place.id + HALF_MACHINES,
                place.id + HALF_DEVICES);
            return;
        }
        addHalf(state, place, true, machinesOpen);
        addHalf(state, place, false, devicesOpen);
    }

    private void addHalf(WirelessCardState state, WirelessCardDimension place, boolean machines, boolean open) {
        ObjectList<WirelessCardKind> kinds = place.half(machines);
        if (kinds.isEmpty()) return;
        int[] counts = new int[WirelessCardStatus.COUNT];
        if (!open)
            for (WirelessCardKind kind : kinds) for (int i = 0; i < counts.length; i++) counts[i] += kind.counts[i];
        addBand(
            place.name + " · " + WirelessCardGui.tr(machines ? "gt_machines" : "me_devices"),
            WirelessCardGui.tr("kinds_count", kinds.size()),
            counts,
            open,
            place.id + (machines ? HALF_MACHINES : HALF_DEVICES));
        if (!open) return;
        for (int i = 0; i < kinds.size(); i += columns) {
            int end = Math.min(kinds.size(), i + columns);
            addCells(Type.KINDS, kinds, i, end);
            if (controller.split()) continue;
            for (int n = i; n < end; n++) if (state.kind.equals(kinds.get(n).key)) addMachines(state, kinds.get(n));
        }
    }

    private void addMachines(WirelessCardState state, WirelessCardKind kind) {
        add(Type.EDGE, null).washed = true;
        for (int i = 0; i < kind.groups.size(); i++) {
            WirelessCardGroup group = kind.groups.get(i);
            Line line = add(Type.MACHINE, group);
            line.washed = true;
            line.last = i == kind.groups.size() - 1;
            if (state.machine.equals(group.key)) addParts(group, WirelessCardPlace.LINE, true, true, !line.last);
        }
        add(Type.EDGE, null).washed = true;
    }

    private void addResults(WirelessCardClientView view, WirelessCardState state, boolean apart) {
        ObjectList<WirelessCardGroup> favorites = new ObjectArrayList<>();
        int before = lines.size();
        if (apart) for (WirelessCardGroup group : view.favorites()) if (shown(view, state, group)) favorites.add(group);
        if (!favorites.isEmpty())
            addSection(WirelessCardGui.tr("favorites"), "found_count", WirelessCardState.FAVORITES, favorites, true);
        for (WirelessCardDimension place : view.dimensions()) {
            if (state.dimension != null && state.dimension != place.id) continue;
            ObjectList<WirelessCardGroup> here = new ObjectArrayList<>();
            for (boolean machines : new boolean[] { true, false })
                for (WirelessCardKind kind : place.half(machines)) for (WirelessCardGroup group : kind.groups)
                    if (!(apart && group.favorite) && shown(view, state, group)) here.add(group);
            if (here.isEmpty()) continue;
            Comparator<WirelessCardGroup> order = Comparator.comparing(group -> !group.favorite);
            if (WirelessCardClientConfig.order == Order.TROUBLE) order = order.thenComparingInt(group -> group.rank);
            here.sort(order);
            addSection(place.name, apart ? "found_count" : "groups_count", place.id + FOUND, here, false);
        }
        if (lines.size() == before) add(Type.MESSAGE, emptyText(view));
    }

    private static boolean shown(WirelessCardClientView view, WirelessCardState state, WirelessCardGroup group) {
        return view.listed(group) && (state.filter == null || group.status == state.filter);
    }

    private void addSection(String title, String tail, String key, ObjectList<WirelessCardGroup> groups, boolean far) {
        int[] counts = new int[WirelessCardStatus.COUNT];
        for (WirelessCardGroup group : groups) counts[group.status.ordinal()]++;
        WirelessCardState state = controller.state();
        boolean open = !state.folded(key, false);
        addBand(title, WirelessCardGui.tr(tail, groups.size()), counts, open, key);
        if (!open) return;
        for (WirelessCardGroup group : groups) {
            Line line = add(Type.ROW, group);
            line.place = WirelessCardPlace.ROW;
            line.far = far;
            if (!controller.split() && state.machine.equals(group.key))
                addParts(group, WirelessCardPlace.ROW, true, false, false);
        }
    }

    private void paintLines() {
        int top = TOP - scroll.position(), bottom = getArea().height - BOTTOM;
        for (int i = firstVisible(); i < lines.size(); i++) {
            Line line = lines.get(i);
            int y = top + line.y;
            if (y >= bottom) return;
            paint(line, y, 1, getArea().width - 1);
        }
    }

    private int firstVisible() {
        int low = 0, high = lines.size(), position = scroll.position();
        while (low < high) {
            int middle = low + high >>> 1;
            Line line = lines.get(middle);
            if (line.y + line.type.height <= position) low = middle + 1;
            else high = middle;
        }
        return low;
    }

    private void paint(Line line, int y, int left, int right) {
        if (line.washed) skin.rect(left, y, right - left, line.type.height, line.nested ? skin.nest : skin.wash);
        switch (line.type) {
            case RECENT -> paintRecents(left + 4, right - 4, y);
            case BAND -> paintBand((Band) line.subject, left + 3, right - 4, y);
            case EDGE -> skin.rect(left, y, right - left, 1, skin.highlight);
            case KINDS -> {
                for (int i = line.from; i < line.to; i++)
                    kind((WirelessCardKind) line.cells.get(i), left + (i - line.from) * (half + 1), y, half);
            }
            case FAVORITES -> {
                for (int i = line.from; i < line.to; i++)
                    paintFavorite((WirelessCardGroup) line.cells.get(i), left + (i - line.from) * (half + 1), y, half);
            }
            case MACHINE -> paintMachine((WirelessCardGroup) line.subject, line, left, right, y);
            case ROW -> {
                if (slim) paintSlim((WirelessCardGroup) line.subject, line, left, right, y);
                else paintRow((WirelessCardGroup) line.subject, line, left, right, y);
            }
            case PART -> {
                if (line.trunk) treeLine(left + 6, y, LINE);
                part((WirelessCardPart) line.subject, line.place, left + (line.nested ? 16 : 0), right, y, line.last);
            }
            case MESSAGE -> {
                String text = (String) line.subject;
                skin.text(text, left + Math.max(4, (right - left - skin.width(text)) / 2), y + 16, skin.sub);
            }
        }
    }

    private void paintRecents(int x, int right, int y) {
        x += skin.text(WirelessCardGui.tr("recent"), x, y + 6, skin.sub) + 6;
        for (WirelessCardPart part : recents) {
            String label = name(part.group);
            int width = Math.min(skin.width(label), 96) + 24;
            if (x + width > right) return;
            boolean lit = lit(x, y + 1, width, LINE);
            if (lit) skin.row(x, y + 1, width, LINE, true);
            else {
                skin.rect(x, y + 1, width, LINE - 1, skin.dark ? 0x0EFFFFFF : 0x1EFFFFFF);
                skin.rect(x, y + LINE, width, 1, skin.dark ? 0x60000000 : 0x30000000);
            }
            WirelessCardSkin.item(
                context,
                controller.view()
                    .icon(part),
                x + 2,
                y + 2);
            skin.text(label, x + 20, y + 6, lit ? skin.highlightText : skin.sub, 96);
            zone(WirelessCardHit.RECENT, WirelessCardPlace.LINE, part, x, y + 1, width, LINE);
            x += width + 3;
        }
    }

    private void paintBand(Band band, int x, int right, int y) {
        boolean lit = lit(x - 3, y, right - x + 6, BAND);
        int stop = right, step = SIGN_STEP + 3 + numbers;
        skin.caret(x, y + 7, band.open, skin.text);
        if (!band.open) for (int i = WirelessCardStatus.ONLINE.ordinal() - 1; i >= 0; i--) {
            if (band.counts[i] == 0) continue;
            stop -= step;
            state(WirelessCardStatus.at(i), Integer.toString(band.counts[i]), stop + 3, y + 5, false);
        }
        if (stop < right) stop--;
        int end = x + 14 + skin.text(band.title, x + 9, y + 5, skin.text, stop - x - 9);
        if (skin.width(band.tail) + 7 <= stop - end) stop -= skin.textLeftOf(band.tail, stop, y + 5, skin.sub) + 4;
        if (stop > end) {
            skin.rect(end, y + 9, stop - end, 1, lit ? skin.text : skin.line);
            skin.rect(end, y + 10, stop - end, 1, WirelessCardSkin.alpha(0x40, skin.edge));
        }
        zone(WirelessCardHit.BAND, WirelessCardPlace.LINE, band, x - 3, y, right - x + 6, BAND);
    }

    private String kindText(WirelessCardGroup group) {
        return group.varied || group.parts.size() < 2 ? group.kindName : group.kindName + " ×" + group.parts.size();
    }

    private int stripLeft(int edge) {
        return edge - SIGNS - slots * STRIP_STEP - 20;
    }

    private void paintFavorite(WirelessCardGroup group, int x, int y, int width) {
        WirelessCardPlace place = WirelessCardPlace.FAVORITE;
        boolean open = controller.opened(place, group), hovered = rowLit(place, group, x, y, width, LINE);
        boolean lit = open || hovered;
        int ink = lit ? skin.highlightText : skin.text, sub = lit ? skin.highlightText : skin.sub, stop = x + width - 3;
        skin.row(x, y, width, LINE, lit);
        WirelessCardSkin.item(context, group.kindIcon, x + 3, y + 1);
        if (edited(place, group, x + 21, y, width - 23, LINE)) return;
        zone(WirelessCardHit.GROUP, place, group, x, y, width, LINE);
        if (hovered) {
            tools(group, place, stop, y, 17);
            stop -= TOOLS + 2;
        } else if (group.status != WirelessCardStatus.ONLINE) {
            stop -= SIGN_STEP + numbers;
            state(group.status, group.amount, stop, y + 5, lit);
        }
        boolean named = named(group);
        if (width > WIDE_CELL) {
            int strip = stripLeft(x + width - 5), places = strip - 8 - favoritePlaces;
            if (group.varied && !open) strip(group, place, strip, y, slots, lit);
            stop = Math.min(stop, strip - 4);
            if (WirelessCardClientConfig.showCoordinates && named && x + 33 + favoriteWords < places)
                skin.text(group.place, places, y + 5, WirelessCardSkin.faint(sub));
        }
        int next = x + 27 + skin.text(name(group), x + 22, y + 5, ink, stop - x - 25);
        if (stop - next > 23) skin.text(kindText(group), next, y + 5, sub, stop - next - 3);
    }

    private void paintMachine(WirelessCardGroup group, Line line, int left, int right, int y) {
        WirelessCardPlace place = WirelessCardPlace.LINE;
        boolean open = controller.opened(place, group), several = group.parts.size() > 1;
        boolean lit = rowLit(place, group, left + 14, y, right - left - 14, LINE);
        int ink = lit ? skin.highlightText : skin.text, sub = lit ? skin.highlightText : skin.sub, edge = right - 5;
        int stop = stripLeft(edge), x = left + 28;
        if (lit) skin.row(left + 14, y, right - left - 14, LINE, true);
        branch(left + 6, y, LINE, line.last && !(open && several));
        if (several) skin.caret(left + 18, y + 7, open, ink);
        zone(WirelessCardHit.GROUP, place, group, left + 14, y, right - left - 14, LINE);
        if (group.varied && !open) strip(group, place, stop, y, slots, lit);
        if (!edited(place, group, x - 1, y, stop - x - 3, LINE)) {
            x += skin.text(name(group), x, y + 5, ink, stop - x - 50) + 6;
            if (group.favorite) {
                skin.star(x - 2, y + 4);
                x += 12;
            }
            if (!group.energy.isEmpty()) x += skin.tier(group.energy, x, y + 5) + 6;
            if (WirelessCardClientConfig.showCoordinates && named(group) && x + skin.width(group.place) < stop - 4)
                skin.text(group.place, x, y + 5, WirelessCardSkin.faint(sub));
        }
        if (lit) tools(group, place, edge, y, 17);
        else state(group.status, group.amount, edge - SIGN_STEP - numbers, y + 5, false);
    }

    private void paintRow(WirelessCardGroup group, Line line, int left, int right, int y) {
        WirelessCardPlace place = WirelessCardPlace.ROW;
        boolean several = !controller.split() && group.parts.size() > 1,
            lit = rowLit(place, group, left, y, right - left, ROW);
        int ink = lit ? skin.highlightText : skin.text, sub = lit ? skin.highlightText : skin.sub, edge = right - 5;
        int states = edge - stateWidth, strip = states - 20 - slots * STRIP_STEP, x = left + 31;
        int stop = group.varied ? strip : states;
        skin.row(left, y, right - left, ROW, lit);
        zone(WirelessCardHit.GROUP, place, group, left, y, right - left, ROW);
        boolean open = several && controller.opened(place, group);
        if (several) skin.caret(left + 4, y + 9, open, ink);
        WirelessCardSkin.item(context, group.kindIcon, left + 12, y + 3);
        if (group.varied && !open) strip(group, place, strip, y, slots, lit);
        if (!edited(place, group, x, y, stop - 4 - x, ROW)) paintNames(group, line.far, x, stop - 4, y, ink, sub);
        if (lit) {
            tools(group, place, edge, y + 2, 20);
            return;
        }
        if (group.status == WirelessCardStatus.ONLINE) {
            state(group.status, group.amount, states, y + 8, false);
            return;
        }
        state(group.status, group.amount, states, y + 3, false);
        skin.text(group.status.label(), states, y + 13, skin.ink(group.status));
    }

    private void paintNames(WirelessCardGroup group, boolean far, int left, int stop, int y, int ink, int sub) {
        boolean named = named(group);
        int x = left + skin.text(heading(group), left, y + 3, ink, stop - left - (group.favorite ? 13 : 0));
        if (group.favorite) {
            skin.star(x + 4, y + 2);
            x += 12;
        }
        String place = named && !WirelessCardClientConfig.showCoordinates ? "" : group.place;
        if (far) place = controller.view()
            .dimensionName(group.dimension) + (place.isEmpty() ? "" : "  " + place);
        int width = skin.width(place);
        if (named && x + 6 + width < stop) skin.text(place, x + 6, y + 3, WirelessCardSkin.faint(sub));
        x = left;
        int chip = group.energy.isEmpty() ? 0 : skin.width(group.energy) + 9;
        if (named) x += skin.text(group.kindName, x, y + 13, sub, stop - left - chip) + 4;
        if (chip > 0) x += skin.tier(group.energy, x, y + 13) + 4;
        if (!named && x + width < stop) skin.text(place, x, y + 13, sub);
    }

    private void paintSlim(WirelessCardGroup group, Line line, int left, int right, int y) {
        WirelessCardPlace place = WirelessCardPlace.ROW;
        boolean lit = controller.opened(place, group) || rowLit(place, group, left, y, right - left, ROW);
        int ink = lit ? skin.highlightText : skin.text, sub = lit ? skin.highlightText : skin.sub;
        int stop = right - 5 - SIGN_STEP - numbers, room = stop - left - 28;
        skin.row(left, y, right - left, ROW, lit);
        zone(WirelessCardHit.GROUP, place, group, left, y, right - left, ROW);
        WirelessCardSkin.item(context, group.kindIcon, left + 4, y + 3);
        int width = skin.text(heading(group), left + 24, y + 3, ink, room - (group.favorite ? 13 : 0));
        if (group.favorite) skin.star(left + 28 + width, y + 2);
        String below = named(group) ? group.kindName : group.place;
        if (line.far) below = controller.view()
            .dimensionName(group.dimension) + " · "
            + below;
        skin.text(below, left + 24, y + 13, sub, room);
        state(group.status, group.amount, stop, y + 8, lit);
    }

    public void showDimension(@Nullable Integer id) {
        WirelessCardState state = controller.state();
        state.dimension = id;
        state.scroll = 0;
        state.page = 0;
        if (id != null) {
            state.fold(id + HALF_MACHINES, false);
            state.fold(id + HALF_DEVICES, false);
        }
        state.touch();
    }

    private void keepAnchor() {
        for (Line line : lines) {
            if (!line.holds(anchorPlace, anchor)) continue;
            scroll.jump(line.y - anchorY + TOP);
            return;
        }
    }

    private void holdAnchor(WirelessCardZone zone) {
        WirelessCardPlace place = zone.hit == WirelessCardHit.KIND ? WirelessCardPlace.KIND : zone.place;
        anchorPlace = place;
        anchor = zone.subject instanceof WirelessCardKind kind ? kind.key : zone.group().key;
        int top = TOP - scroll.position();
        for (Line line : lines) {
            if (!line.holds(place, anchor)) continue;
            anchorY = top + line.y;
            moveAnchor = true;
            return;
        }
    }

    public void holdSelected() {
        WirelessCardState state = controller.state();
        WirelessCardGroup group = controller.selected();
        if (group == null) return;
        anchorPlace = state.from;
        anchor = state.from == WirelessCardPlace.KIND ? group.kindKey : group.key;
        for (Line line : lines) {
            if (!line.holds(anchorPlace, anchor)) continue;
            anchorY = TOP - scroll.position() + line.y;
            moveAnchor = anchorY > -ROW && anchorY < getArea().height;
            return;
        }
    }

    @Nullable
    private static Band band(WirelessCardZone zone) {
        return zone.subject instanceof Band band ? band : null;
    }

    @Override
    protected boolean press(WirelessCardZone zone, int button) {
        Band band = band(zone);
        if (band != null) {
            if (button != 0) return false;
            for (String key : band.keys) controller.state()
                .fold(key, band.open);
            return true;
        }
        if (button == 0 && (zone.hit == WirelessCardHit.GROUP || zone.hit == WirelessCardHit.KIND)) holdAnchor(zone);
        return super.press(zone, button);
    }

    @Override
    protected void describe(WirelessCardZone zone, RichTooltip tooltip) {
        if (band(zone) == null) super.describe(zone, tooltip);
    }
}
