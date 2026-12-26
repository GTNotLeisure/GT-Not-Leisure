package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.ROW;
import static com.science.gtnl.client.projector.ProjectorWidgets.column;

import java.text.CollationKey;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.NotNull;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.widget.GhostItemSlot;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.config.ClientConfig;

import codechicken.nei.SearchField;
import codechicken.nei.api.ItemFilter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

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
        .scrollLabels(true);
    private Int2IntLinkedOpenHashMap carried = new Int2IntLinkedOpenHashMap();
    private String search = "";
    private int version, rowsAbove;
    private boolean keepPlace;
    private MachineRowsKey machineRowsKey;
    private Int2ObjectLinkedOpenHashMap<Machine> matchingMachines;
    private List<Row> machineRows = Collections.emptyList();

    private record Machine(int id, ItemStack stack, String name, CollationKey order, boolean retired, String tag,
        String aliases) {}

    private record MachineRowsKey(ItemFilter filter, int machine, int version) {}

    public ProjectorMachineTab(ProjectorGui gui) {
        this.gui = gui;
    }

    public Flow build() {
        machineSlot.clearable(false)
            .filter(this::acceptsController)
            .onChange(item -> gui.selectMachine(ProjectorMachines.supportedIdOf(item.toStack())));
        showMachine();
        TextFieldWidget field = new TextFieldWidget() {

            @Override
            public @NotNull Result onMousePressed(int mouseButton) {
                if (mouseButton == 1 && isHovering()) {
                    handler.clear();
                    getScrollData().scrollTo(getScrollArea(), 0);
                    lastClickTime = 0;
                    Interactable.playButtonClickSound();
                    return Result.SUCCESS;
                }
                return super.onMousePressed(mouseButton);
            }
        }.setMaxLength(256)
            .hintText(StatCollector.translateToLocal(LANG + "search"));
        field.autoUpdateOnChange(true)
            .value(new StringValue.Dynamic(() -> search, text -> {
                if (search.equals(text)) return;
                search = text;
                machineList.scrollToTop();
            }));
        int width = ProjectorGui.RIGHT_WIDTH, height = ProjectorGui.PAGE_HEIGHT;
        return column().size(width, height)
            .childPadding(4)
            .child(
                Flow.row()
                    .size(width, ROW)
                    .childPadding(4)
                    .child(machineSlot)
                    .child(
                        column().size(width - ROW - 4, ROW)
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
                                    .height(ROW / 2))))
            .child(
                field.width(gui.wellWidth)
                    .height(AE2Theme.TEXT_FIELD_HEIGHT))
            .child(machineList.size(width, height - ROW - AE2Theme.TEXT_FIELD_HEIGHT - 8));
    }

    public void showMachine() {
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
        List<Machine> machines = new ArrayList<>();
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
        IntArrayList recent = new IntArrayList(ClientConfig.projector.recentMachines);
        if (id <= 0 || !recent.isEmpty() && recent.getInt(0) == id) return;
        recent.rem(id);
        recent.add(0, id);
        if (recent.size() > RECENT_KEPT) recent.size(RECENT_KEPT);
        ClientConfig.projector.recentMachines = recent.toIntArray();
        gui.configChanged = true;
    }

    private void toggleFavorite(int id, boolean keepPlace) {
        IntArrayList favorites = new IntArrayList(ClientConfig.projector.favoriteMachines);
        if (!favorites.rem(id)) favorites.add(id);
        ClientConfig.projector.favoriteMachines = favorites.toIntArray();
        gui.configChanged = true;
        this.keepPlace = keepPlace;
        version++;
    }

    private Int2ObjectLinkedOpenHashMap<Machine> filterMachines(ItemFilter filter) {
        Int2ObjectLinkedOpenHashMap<Machine> machines = machineOrder();
        if (filter == null) return machines;
        boolean plain = !SearchField.searchParser.hasRedefinedPrefix(search.charAt(0)) && search.chars()
            .allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '.');
        String alias = search.toLowerCase(Locale.ROOT);
        boolean metaId = plain && search.chars()
            .allMatch(Character::isDigit);
        Int2ObjectLinkedOpenHashMap<Machine> matches = new Int2ObjectLinkedOpenHashMap<>();
        for (Machine machine : machines.values()) {
            boolean local = metaId ? machine.aliases()
                .contains(alias)
                : plain && machine.tag()
                    .equalsIgnoreCase(alias);
            if (local || filter.matches(machine.stack())) matches.put(machine.id(), machine);
        }
        // Translation keys often share a long prefix. Only consult them if a plain query had no hits.
        if (matches.isEmpty() && plain && !metaId) {
            for (Machine machine : machines.values()) {
                if (machine.aliases()
                    .contains(alias)) matches.put(machine.id(), machine);
            }
        }
        return matches;
    }

    private List<Row> machineRows() {
        // NEI replaces cached filters when search settings or external aliases change.
        ItemFilter filter = search.isEmpty() ? null : SearchField.getFilter(search);
        MachineRowsKey key = new MachineRowsKey(filter, gui.working.machine, version);
        if (key.equals(machineRowsKey)) return machineRows;
        if (machineRowsKey == null || machineRowsKey.filter() != filter) matchingMachines = filterMachines(filter);
        machineRowsKey = key;
        IntOpenHashSet favorites = new IntOpenHashSet(ClientConfig.projector.favoriteMachines);
        IntOpenHashSet listed = new IntOpenHashSet(carried.keySet());
        listed.addAll(favorites);
        List<Row> carriedRows = new ArrayList<>(), favoriteRows = new ArrayList<>(), recentRows = new ArrayList<>(),
            allRows = new ArrayList<>();
        for (Int2IntLinkedOpenHashMap.Entry entry : carried.int2IntEntrySet()) {
            Machine machine = matchingMachines.get(entry.getIntKey());
            if (machine != null)
                carriedRows.add(row(machine, "x" + entry.getIntValue(), favorites.contains(machine.id()), false));
        }
        for (int id : ClientConfig.projector.recentMachines) {
            Machine machine = matchingMachines.get(id);
            if (recentRows.size() < RECENT_SHOWN && !listed.contains(id) && machine != null)
                recentRows.add(row(machine, "", false, false));
        }
        for (Machine machine : matchingMachines.values()) {
            boolean favorite = favorites.contains(machine.id());
            if (favorite) favoriteRows.add(row(machine, "", true, false));
            allRows.add(row(machine, "", favorite, true));
        }
        List<Row> rows = new ArrayList<>();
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
        int id = machine.id();
        String detail = (machine.tag() + " " + count + " " + (favorite ? STAR : "")).trim();
        String tooltip = machine.name() + "\n"
            + (machine.retired() ? line("retired_hint") : "")
            + line("open_hint")
            + line(favorite ? "favorite_remove" : "favorite_add");
        return Row.item(machine.stack(), machine.name(), detail, id == gui.working.machine, () -> gui.selectMachine(id))
            .onDoubleClick(() -> {
                gui.selectMachine(id);
                gui.openParameters();
            })
            .onRightClick(() -> toggleFavorite(id, keepPlace))
            .withTooltip(tooltip.trim());
    }

    private static String line(String key) {
        return EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + key) + "\n";
    }
}
