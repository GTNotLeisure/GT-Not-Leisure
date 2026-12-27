package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.ROW;
import static com.science.gtnl.client.projector.ProjectorWidgets.column;

import java.text.CollationKey;
import java.text.Collator;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.widget.GhostItemSlot;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.gtnllib.gui.widget.SearchInputWidget;
import com.gtnllib.gui.widget.SearchResults;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.config.ClientConfig;

import codechicken.nei.ItemList;
import codechicken.nei.SearchField;
import codechicken.nei.api.ItemFilter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorMachineTab {

    private static final String LANG = ProjectorGui.LANG, STAR = "\u2605";
    private static final int RECENT_KEPT = 10, RECENT_SHOWN = 5;
    private static Int2ObjectLinkedOpenHashMap<Machine> machineOrder;
    private static String machineLanguage;

    private final ProjectorGui gui;
    private final GhostItemSlot machineSlot = new GhostItemSlot();
    private final IconRowList machineList = new IconRowList(this::machineRows).reuseRows()
        .smoothScroll()
        .scrollLabels(true)
        .readyWhen(this::ready);
    private Int2IntLinkedOpenHashMap carried = new Int2IntLinkedOpenHashMap();
    private final SearchResults<Machine> results;
    private ItemFilter currentFilter;
    private int version, rowsAbove, cursor = -1;
    private boolean keepPlace;
    private MachineRowsKey machineRowsKey;
    private List<Row> machineRows = Collections.emptyList();

    private record Machine(int id, ItemStack stack, String name, CollationKey order, boolean retired, String tag,
        String aliases) {}

    private record MachineRowsKey(int machine, int version) {}

    public ProjectorMachineTab(ProjectorGui gui) {
        this.gui = gui;
        results = new SearchResults<>(
            StatCollector.translateToLocal(LANG + "search"),
            this::search,
            matches -> resetSearch(),
            machine -> {
                selectMachine(machine.id());
                gui.openParameters();
            });
    }

    public Flow build() {
        machineSlot.clearable(false)
            .filter(this::acceptsController)
            .onChange(item -> selectMachine(ProjectorMachines.supportedIdOf(item.toStack())));
        showMachine();
        SearchInputWidget field = results.input()
            .onNavigate(this::navigate)
            .onSubmit(() -> results.submit(selectedIndex()));
        int width = ProjectorGui.RIGHT_WIDTH, height = ProjectorGui.PAGE_HEIGHT;
        return column().size(width, height)
            .childPadding(4)
            .child(
                Flow.row()
                    .size(width, ROW)
                    .childPadding(4)
                    .child(machineSlot)
                    .child(
                        column().size(width - 2 * ROW - 8, ROW)
                            .mainAxisAlignment(Alignment.MainAxis.CENTER)
                            .collapseDisabledChild()
                            .child(
                                IKey.dynamic(this::machineName)
                                    .asWidget()
                                    .textAlign(Alignment.CenterLeft)
                                    .widthRel(1f)
                                    .height(ROW / 2))
                            .child(
                                IKey.lang(LANG + "drag_hint")
                                    .asWidget()
                                    .color(gui.muted)
                                    .setEnabledIf(widget -> !gui.working.hasMachine())
                                    .textAlign(Alignment.CenterLeft)
                                    .widthRel(1f)
                                    .height(ROW / 2)))
                    .child(
                        gui.clearButton()
                            .size(ROW, ROW)
                            .setEnabledIf(widget -> gui.working.hasMachine())))
            .child(
                field.width(gui.wellWidth)
                    .height(AE2Theme.TEXT_FIELD_HEIGHT))
            .child(machineList.size(width, height - ROW - AE2Theme.TEXT_FIELD_HEIGHT - 8));
    }

    private boolean ready() {
        return !results.pending();
    }

    private void resetSearch() {
        version++;
        cursor = -1;
        machineList.scrollToTop();
    }

    private CompletableFuture<List<Machine>> search(String query, List<Machine> options) {
        resetSearch();
        ItemFilter filter = SearchField.getFilter(query);
        currentFilter = filter;
        Int2ObjectLinkedOpenHashMap<Machine> snapshot = machineOrder();
        boolean plain = !SearchField.searchParser.hasRedefinedPrefix(query.charAt(0)) && query.chars()
            .allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '.');
        return CompletableFuture
            .supplyAsync(() -> filterMachines(snapshot, filter, query, plain), ItemList.forkJoinPool);
    }

    private int selectedIndex() {
        if (cursor >= 0) return cursor;
        List<Machine> matches = results.visible();
        for (int i = 0; i < matches.size(); i++) {
            if (matches.get(i)
                .id() == gui.working.machine) return i;
        }
        return 0;
    }

    private void selectMachine(int id) {
        // Clicking the active machine also cancels a keyboard selection on another row.
        if (cursor >= 0) {
            cursor = -1;
            version++;
        }
        gui.selectMachine(id);
    }

    private void navigate(int direction) {
        int size = results.visible()
            .size();
        if (size == 0) return;
        cursor = Math.floorMod(selectedIndex() + direction, size);
        version++;
        machineList.revealSelected();
    }

    public void close() {
        results.cancel();
    }

    public void showMachine() {
        cursor = -1;
        ItemStack stack = ProjectorMachines.stackOf(gui.working.machine);
        machineSlot.item(stack == null ? null : ItemId.createWithoutNBT(stack));
    }

    public void refreshCarried(EntityPlayer player) {
        Int2IntLinkedOpenHashMap found = new Int2IntLinkedOpenHashMap();
        for (ItemStack stack : ProjectorClient.carried(player)) {
            int id = ProjectorMachines.supportedIdOf(stack);
            if (id > 0) found.addTo(id, stack.stackSize);
        }
        if (found.equals(carried)) return;
        carried = found;
        version++;
    }

    public int firstCarried() {
        return carried.isEmpty() ? 0 : carried.firstIntKey();
    }

    private boolean acceptsController(ItemStack stack) {
        if (ProjectorMachines.supportedIdOf(stack) > 0) return true;
        gui.notice("not_controller");
        return false;
    }

    private String machineName() {
        ItemStack stack = ProjectorMachines.stackOf(gui.working.machine);
        if (stack == null) return EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "no_machine");
        return stack.getDisplayName();
    }

    private static Int2ObjectLinkedOpenHashMap<Machine> machineOrder() {
        String language = Minecraft.getMinecraft()
            .getLanguageManager()
            .getCurrentLanguage()
            .getLanguageCode();
        if (machineOrder == null || !language.equals(machineLanguage)) {
            machineOrder = readMachines(Collator.getInstance(Locale.forLanguageTag(language.replace('_', '-'))));
            machineLanguage = language;
        }
        return machineOrder;
    }

    private static Int2ObjectLinkedOpenHashMap<Machine> readMachines(Collator collator) {
        List<Machine> machines = new ObjectArrayList<>();
        for (int id : ProjectorMachines.supported()) {
            ItemStack stack = ProjectorMachines.stackOf(id);
            String name = stack.getDisplayName();
            boolean own = ProjectorMachines.isOwn(id), retired = !own && ProjectorMachines.isRetired(id);
            String tag = retired ? StatCollector.translateToLocal(LANG + "retired")
                : own ? StatCollector.translateToLocal(LANG + "own") : "";
            String aliases = (id + " " + stack.getUnlocalizedName() + " " + tag).toLowerCase(Locale.ROOT);
            machines.add(
                new Machine(
                    id,
                    stack,
                    name,
                    collator.getCollationKey(EnumChatFormatting.getTextWithoutFormattingCodes(name)),
                    retired,
                    tag,
                    aliases));
        }
        machines.sort(
            Comparator.comparing(Machine::order)
                .thenComparing(Machine::retired)
                .thenComparing(Machine::tag));
        Int2ObjectLinkedOpenHashMap<Machine> ordered = new Int2ObjectLinkedOpenHashMap<>(machines.size());
        for (Machine machine : machines) ordered.put(machine.id(), machine);
        return ordered;
    }

    public void remember(int id) {
        String[] recent = ClientConfig.projector.recentMachines;
        String key = ProjectorMachines.keyOf(id);
        if (id <= 0 || recent.length > 0 && recent[0].equals(key)) return;
        ClientConfig.projector.recentMachines = Stream.concat(
            Stream.of(key),
            Arrays.stream(recent)
                .filter(other -> !other.equals(key)))
            .limit(RECENT_KEPT)
            .toArray(String[]::new);
        gui.configChanged = true;
    }

    private void toggleFavorite(int id, boolean keepPlace) {
        List<String> favorites = new ObjectArrayList<>(Arrays.asList(ClientConfig.projector.favoriteMachines));
        String key = ProjectorMachines.keyOf(id);
        if (!favorites.remove(key)) favorites.add(key);
        ClientConfig.projector.favoriteMachines = favorites.toArray(new String[0]);
        gui.configChanged = true;
        this.keepPlace = keepPlace;
        version++;
    }

    private static List<Machine> filterMachines(Int2ObjectLinkedOpenHashMap<Machine> machines, ItemFilter filter,
        String search, boolean plain) {
        String alias = search.toLowerCase(Locale.ROOT);
        boolean metaId = plain && search.chars()
            .allMatch(Character::isDigit);
        List<Machine> matches = new ObjectArrayList<>();
        for (Machine machine : machines.values()) {
            boolean local = metaId ? machine.aliases()
                .contains(alias)
                : plain && machine.tag()
                    .equalsIgnoreCase(alias);
            if (local || filter.matches(machine.stack())) matches.add(machine);
        }
        // Translation keys often share a long prefix. Only consult them if a plain query had no hits.
        if (matches.isEmpty() && plain && !metaId) {
            for (Machine machine : machines.values()) {
                if (machine.aliases()
                    .contains(alias)) matches.add(machine);
            }
        }
        return matches;
    }

    private List<Row> machineRows() {
        // NEI replaces cached filters when search settings or external aliases change.
        String query = results.query();
        if (!query.isEmpty() && SearchField.getFilter(query) != currentFilter) results.refresh();
        MachineRowsKey key = new MachineRowsKey(gui.working.machine, version);
        if (key.equals(machineRowsKey)) return machineRows;
        machineRowsKey = key;
        if (results.pending())
            return machineRows = List.of(Row.header(StatCollector.translateToLocal(LANG + "searching")));
        IntOpenHashSet favorites = new IntOpenHashSet();
        for (String name : ClientConfig.projector.favoriteMachines) favorites.add(ProjectorMachines.byKey(name));
        if (!query.isEmpty()) {
            List<Machine> visible = results.visible();
            List<Row> matches = new ObjectArrayList<>(visible.size());
            int selectedRow = selectedIndex();
            for (Machine machine : visible) {
                int count = carried.get(machine.id());
                boolean selected = selectedRow == matches.size();
                matches
                    .add(row(machine, count > 0 ? "x" + count : "", favorites.contains(machine.id()), false, selected));
            }
            if (matches.isEmpty()) matches.add(Row.header(StatCollector.translateToLocal(LANG + "no_matches")));
            return machineRows = matches;
        }
        Int2ObjectLinkedOpenHashMap<Machine> matchingMachines = machineOrder();
        IntOpenHashSet listed = new IntOpenHashSet(carried.keySet());
        listed.addAll(favorites);
        List<Row> carriedRows = new ObjectArrayList<>(), favoriteRows = new ObjectArrayList<>(),
            recentRows = new ObjectArrayList<>(), allRows = new ObjectArrayList<>();
        for (Int2IntLinkedOpenHashMap.Entry entry : carried.int2IntEntrySet()) {
            Machine machine = matchingMachines.get(entry.getIntKey());
            if (machine != null)
                carriedRows.add(row(machine, "x" + entry.getIntValue(), favorites.contains(machine.id()), false));
        }
        for (String name : ClientConfig.projector.recentMachines) {
            int id = ProjectorMachines.byKey(name);
            Machine machine = matchingMachines.get(id);
            if (recentRows.size() < RECENT_SHOWN && !listed.contains(id) && machine != null)
                recentRows.add(row(machine, "", false, false));
        }
        for (Machine machine : matchingMachines.values()) {
            boolean favorite = favorites.contains(machine.id());
            if (favorite) favoriteRows.add(row(machine, "", true, false));
            allRows.add(row(machine, "", favorite, true));
        }
        List<Row> rows = new ObjectArrayList<>();
        addSection(rows, "carried", carriedRows);
        addSection(rows, "favorites", favoriteRows);
        addSection(rows, "recent", recentRows);
        // A machine marked in the full list stays under the cursor while the sections above it grow or shrink.
        if (keepPlace) machineList.scrollBy(rows.size() - rowsAbove);
        keepPlace = false;
        rowsAbove = rows.size();
        rows.add(Row.header(StatCollector.translateToLocal(LANG + "all_machines")));
        rows.addAll(allRows);
        return machineRows = rows;
    }

    private static void addSection(List<Row> rows, String key, List<Row> section) {
        if (section.isEmpty()) return;
        rows.add(Row.header(StatCollector.translateToLocal(LANG + key)));
        rows.addAll(section);
    }

    private Row row(Machine machine, String count, boolean favorite, boolean keepPlace) {
        return row(machine, count, favorite, keepPlace, machine.id() == gui.working.machine);
    }

    private Row row(Machine machine, String count, boolean favorite, boolean keepPlace, boolean selected) {
        int id = machine.id();
        String detail = (machine.tag() + " " + count + " " + (favorite ? STAR : "")).trim();
        String tooltip = machine.name() + "\n"
            + (machine.retired() ? line("retired_hint") : "")
            + line("open_hint")
            + line(favorite ? "favorite_remove" : "favorite_add");
        return Row.item(machine.stack(), machine.name(), detail, selected, () -> selectMachine(id))
            .withKey(id)
            .onDoubleClick(gui::openParameters)
            .onRightClick(() -> toggleFavorite(id, keepPlace))
            .withTooltip(tooltip.trim());
    }

    private static String line(String key) {
        return EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + key) + "\n";
    }
}
