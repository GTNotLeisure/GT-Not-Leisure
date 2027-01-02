package com.science.gtnl.client.wireless;

import static com.science.gtnl.common.wireless.WirelessCardActions.HIGHLIGHT;
import static com.science.gtnl.common.wireless.WirelessCardActions.OPEN_DEVICE;
import static com.science.gtnl.common.wireless.WirelessCardActions.RENAME_DEVICE;
import static com.science.gtnl.common.wireless.WirelessCardActions.TELEPORT;
import static com.science.gtnl.common.wireless.WirelessCardActions.TOGGLE_GROUPING;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.screen.RichTooltip;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.science.gtnl.common.wireless.WirelessCardBinding;
import com.science.gtnl.common.wireless.WirelessCardContainer;
import com.science.gtnl.common.wireless.remote.RemoteDeviceState;
import com.science.gtnl.config.WirelessCardClientConfig;
import com.science.gtnl.config.WirelessCardClientConfig.Layout;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@SideOnly(Side.CLIENT)
public class WirelessCardController {

    public static final int MAX_NAME = 32;
    private static final String PLANNER_KEY = "item.gtnl.me_routing_terminal.planner.";

    private final WirelessCardGui panel;
    private final WirelessCardContainer container;
    private WirelessCardMenu menu;
    private Subject menuSubject;
    private Edit edit;
    private long settingsVersion;

    public record Subject(WirelessCardPlace place, String group, long part) {

        private static final long WHOLE = 0;

        public static Subject of(WirelessCardPlace place, Object subject) {
            return subject instanceof WirelessCardPart part ? new Subject(place, part.group.key, part.displayId)
                : new Subject(place, ((WirelessCardGroup) subject).key, WHOLE);
        }

        public boolean is(WirelessCardPlace place, Object subject) {
            if (this.place != place) return false;
            if (subject instanceof WirelessCardPart shown)
                return part == shown.displayId && group.equals(shown.group.key);
            return part == WHOLE && group.equals(((WirelessCardGroup) subject).key);
        }
    }

    public record Edit(Subject subject, WirelessCardGroup.Target target, String text) {}

    public WirelessCardController(WirelessCardGui panel, WirelessCardContainer container) {
        this.panel = panel;
        this.container = container;
    }

    public WirelessCardClientView view() {
        return container.clientView();
    }

    public WirelessCardState state() {
        return view().state();
    }

    public long settingsVersion() {
        return settingsVersion;
    }

    public void settingsChanged() {
        settingsVersion++;
        panel.settingsChanged();
    }

    public boolean split() {
        return WirelessCardClientConfig.layout == Layout.SPLIT;
    }

    public void request(int action, long target, String text) {
        if (view().summary()
            .received()) container.sync.request(action, target, text);
    }

    public void open(WirelessCardPart part) {
        if (part.remote == RemoteDeviceState.OPEN) view().memory()
            .opened(part);
        RemoteDeviceClient.rememberCard(
            view().state()
                .copy(),
            container.card);
        request(OPEN_DEVICE, part.targetId, "");
    }

    public void teleport(Object subject) {
        request(
            TELEPORT,
            subject instanceof WirelessCardPart part ? part.targetId : ((WirelessCardGroup) subject).targetId,
            "");
    }

    public void highlight(Object subject) {
        Minecraft mc = Minecraft.getMinecraft();
        WirelessCardPart part = subject instanceof WirelessCardPart shown ? shown : null;
        WirelessCardGroup group = part == null ? (WirelessCardGroup) subject : part.group;
        GuiScreen.setClipboardString(part == null ? group.location : part.location);
        mc.thePlayer.addChatMessage(new ChatComponentTranslation(WirelessCardGui.KEY_PREFIX + "copied"));
        int dimension = part == null ? group.dimension : part.dimension;
        if (dimension == mc.thePlayer.dimension)
            request(HIGHLIGHT, part == null ? group.highlightTarget() : part.targetId, "");
    }

    public void toggleFavorite(WirelessCardGroup group) {
        view().toggleFavorite(group);
    }

    public void pause(WirelessCardGroup group) {
        view().holdPlace(group);
        request(
            group.pause()
                .action(),
            group.pause()
                .id(),
            "");
    }

    public void setMode(Object subject, int mode) {
        List<WirelessCardPart> parts = subject instanceof WirelessCardPart part ? List.of(part)
            : ((WirelessCardGroup) subject).parts;
        if (!view().setMode(parts, mode)) panel.receive(
            new ChatComponentTranslation(
                WirelessCardGui.KEY_PREFIX + "display.limit",
                WirelessCardBinding.MAX_DISPLAY_ENTRIES));
    }

    public int mode(Object subject) {
        if (subject instanceof WirelessCardPart part) return view().mode(part);
        int mode = -1;
        for (WirelessCardPart part : ((WirelessCardGroup) subject).parts) {
            int own = view().mode(part);
            if (mode >= 0 && mode != own) return -1;
            mode = own;
        }
        return mode;
    }

    public void toggleGrouping() {
        request(TOGGLE_GROUPING, 0, "");
    }

    public boolean opened(WirelessCardPlace place, WirelessCardGroup group) {
        WirelessCardState state = state();
        if (split()) return state.from == place && state.selected.equals(group.key);
        return (place == WirelessCardPlace.FAVORITE ? state.favorite : state.machine).equals(group.key);
    }

    public boolean opened(WirelessCardKind kind) {
        if (!split()) return state().kind.equals(kind.key);
        WirelessCardGroup chosen = selected();
        return chosen != null && state().from == WirelessCardPlace.KIND && chosen.kindKey.equals(kind.key);
    }

    public WirelessCardGroup selected() {
        return split() ? view().group(state().selected) : null;
    }

    public void select(WirelessCardPlace from, WirelessCardGroup group) {
        WirelessCardState state = state();
        state.selected = state.machine = group.key;
        state.from = from;
        cancelEdit();
        state.touch();
        panel.arrange();
    }

    private void revealMate(WirelessCardGroup group) {
        WirelessCardKind kind = view().kindOf(group);
        state().matesScroll = kind == null ? 0 : Math.max(0, kind.groups.indexOf(group) - 1) * WirelessCardRows.LINE;
    }

    public void shut() {
        panel.holdSelected();
        state().selected = "";
        cancelEdit();
        state().touch();
        panel.arrange();
    }

    public void click(WirelessCardPlace place, WirelessCardGroup group) {
        if (split()) {
            if (place == WirelessCardPlace.MATE && selected() == group) {
                state().machine = state().machine.equals(group.key) ? "" : group.key;
                state().touch();
            } else if (place == WirelessCardPlace.MATE)
                select(state().from == WirelessCardPlace.KIND ? WirelessCardPlace.KIND : WirelessCardPlace.MATE, group);
            else if (opened(place, group)) shut();
            else {
                select(place, group);
                revealMate(group);
            }
            return;
        }
        if (group.parts.size() > 1) unfold(place, group);
        else if (!group.parts.isEmpty()) open(group.parts.get(0));
    }

    private void unfold(WirelessCardPlace place, WirelessCardGroup group) {
        String next = opened(place, group) ? "" : group.key;
        if (place == WirelessCardPlace.FAVORITE) state().favorite = next;
        else state().machine = next;
        state().touch();
    }

    public void click(WirelessCardKind kind) {
        boolean open = opened(kind);
        if (split()) {
            if (open) shut();
            else {
                select(WirelessCardPlace.KIND, kind.groups.get(0));
                state().matesScroll = 0;
            }
            return;
        }
        state().kind = open ? "" : kind.key;
        state().machine = "";
        state().touch();
    }

    public boolean menuOpen() {
        return menu != null && menu.isOpen();
    }

    public boolean menuFrom(WirelessCardPlace place, Object subject) {
        return menuSubject != null && menuOpen() && menuSubject.is(place, subject);
    }

    public void openMenu(WirelessCardMenu next) {
        closeMenu();
        menu = next;
        menuSubject = null;
        panel.openMenu(next);
    }

    public boolean closeMenu() {
        if (!menuOpen()) return false;
        menu.closeIfOpen();
        menu = null;
        return true;
    }

    public void openMenu(WirelessCardPlace place, Object subject, int right, int top) {
        var items = new ObjectArrayList<WirelessCardMenu.Item>();
        WirelessCardGroup group = subject instanceof WirelessCardGroup whole ? whole : null;
        if (group != null) {
            items.add(WirelessCardMenu.Item.of(AE2Icon.MOVE_TO, "go", () -> teleport(group)));
            items.add(WirelessCardMenu.Item.of(AE2Icon.VISIBLE, "mark", () -> highlight(group)));
            items.add(
                new WirelessCardMenu.Item(
                    WirelessCardSkin.star(),
                    WirelessCardGui.tr(group.favorite ? "favorite.remove" : "favorite.add"),
                    WirelessCardGui.tr("right_button"),
                    () -> toggleFavorite(group),
                    List.of()));
        }
        if (subject instanceof WirelessCardPart part ? part.renameable : group.rename != null)
            items.add(WirelessCardMenu.Item.of(AE2Icon.EDIT, "rename", () -> startEdit(place, subject)));
        if (subject instanceof WirelessCardPart part ? part.varied : group.varied) items.add(modeMenu(subject));
        if (group != null) {
            items.add(null);
            items.add(
                WirelessCardMenu.Item.of(
                    group.allPaused() ? AE2Icon.PLAY : AE2Icon.PAUSE,
                    group.allPaused() ? "resume" : "pause",
                    () -> pause(group)));
        }
        openMenu(new WirelessCardMenu(panel, items, right, top, true));
        menuSubject = Subject.of(place, subject);
    }

    private WirelessCardMenu.Item modeMenu(Object subject) {
        int current = mode(subject);
        var modes = new ObjectArrayList<WirelessCardMenu.Item>();
        for (int mode = 0; mode < WirelessCardBinding.DISPLAY_MODES; mode++) {
            int chosen = mode;
            modes.add(
                new WirelessCardMenu.Item(
                    mode == current ? AE2Icon.CHECKMARK : null,
                    WirelessCardGui.tr("display.mode." + mode),
                    "",
                    () -> setMode(subject, chosen),
                    List.of()));
        }
        return new WirelessCardMenu.Item(AE2Icon.THEME, WirelessCardGui.tr("icon"), "", null, modes);
    }

    public void startEdit(WirelessCardPlace place, Object subject) {
        WirelessCardGroup.Target target = subject instanceof WirelessCardPart part
            ? part.renameable ? new WirelessCardGroup.Target(RENAME_DEVICE, part.targetId) : null
            : ((WirelessCardGroup) subject).rename;
        if (target == null) return;
        String text = subject instanceof WirelessCardPart part ? part.name : ((WirelessCardGroup) subject).editText;
        edit = new Edit(Subject.of(place, subject), target, text);
        panel.editor()
            .start(text);
    }

    public boolean editing() {
        return edit != null;
    }

    public boolean editing(WirelessCardPlace place, Object subject) {
        return edit != null && edit.subject()
            .is(place, subject);
    }

    public void finishEdit(String text) {
        Edit finished = edit;
        cancelEdit();
        if (finished == null || finished.text()
            .equals(text.strip())) return;
        if (view().hasTarget(
            finished.target()
                .id()))
            request(
                finished.target()
                    .action(),
                finished.target()
                    .id(),
                text.strip());
        else panel.receive(new ChatComponentTranslation(WirelessCardGui.KEY_PREFIX + "stale"));
    }

    public void cancelEdit() {
        edit = null;
    }

    public void placeEditor(WirelessCardCanvas<?> canvas, int x, int y, int width) {
        panel.editor()
            .place(canvas.getArea().x - panel.getArea().x + x, canvas.getArea().y - panel.getArea().y + y, width);
    }

    public String cause(WirelessCardStatus status) {
        return switch (status) {
            case NO_CHANNEL -> plannerCause();
            case CONFLICT, TOO_LARGE, WAITING -> WirelessCardGui.tr(status.langKey("cause"));
            default -> "";
        };
    }

    public String remedy(WirelessCardStatus status) {
        return switch (status) {
            case NO_CHANNEL -> view().summary()
                .planner()
                .equals("no_candidate") ? WirelessCardGui.tr(status.langKey("remedy")) : "";
            case CONFLICT, TOO_LARGE -> WirelessCardGui.tr(status.langKey("remedy"));
            default -> "";
        };
    }

    private String plannerCause() {
        String planner = view().summary()
            .planner();
        return switch (planner) {
            case "", "satisfied", "disabled" -> "";
            default -> StatCollector.translateToLocal(PLANNER_KEY + planner);
        };
    }

    public void describe(WirelessCardGroup group, RichTooltip tooltip) {
        String title = view().title(group);
        tooltip.addLine(title.isEmpty() ? group.kindName : title);
        if (!title.isEmpty()) gray(tooltip, group.kindName);
        gray(tooltip, group.position);
        if (!group.energy.isEmpty()) tooltip.addLine(group.energy);
        gray(tooltip, WirelessCardGui.tr("online_metric", group.online, group.parts.size()));
        describe(group.status, tooltip);
        if (!group.entrances.isEmpty()) {
            gray(tooltip, WirelessCardGui.tr("row_entrances", group.entrances.size()));
            int shown = Math.min(6, group.entrances.size());
            for (int i = 0; i < shown; i++) {
                WirelessCardGroup.Entrance entrance = group.entrances.get(i);
                gray(
                    tooltip,
                    "  " + entrance.position()
                        + " · "
                        + (entrance.usedChannels() < 0 ? WirelessCardGui.tr("entrance_waiting")
                            : WirelessCardGui.tr("entrance_channels", entrance.usedChannels())));
            }
            if (shown < group.entrances.size())
                gray(tooltip, "  " + WirelessCardGui.tr("entrances_more", group.entrances.size() - shown));
        }
        gray(tooltip, WirelessCardGui.tr(group.favorite ? "favorite.remove_hint" : "favorite.add_hint"));
    }

    public void describe(WirelessCardPart part, RichTooltip tooltip) {
        String label = view().label(part);
        if (part.remote == RemoteDeviceState.OPEN) tooltip.addLine(WirelessCardGui.tr("open_named", label));
        else {
            tooltip.addLine(label);
            tooltip.addLine(EnumChatFormatting.RED + WirelessCardGui.tr("remote." + part.remote.key()));
        }
        gray(tooltip, label.equals(part.selfName) ? part.position : part.selfName + " · " + part.position);
        describe(part.status, tooltip);
    }

    private void describe(WirelessCardStatus status, RichTooltip tooltip) {
        if (status == WirelessCardStatus.ONLINE) return;
        String cause = cause(status), remedy = remedy(status);
        tooltip.addLine(EnumChatFormatting.YELLOW + status.label() + (cause.isEmpty() ? "" : " · " + cause));
        if (!remedy.isEmpty()) gray(tooltip, remedy);
    }

    public static void gray(RichTooltip tooltip, String line) {
        tooltip.addLine(EnumChatFormatting.GRAY + line);
    }
}
