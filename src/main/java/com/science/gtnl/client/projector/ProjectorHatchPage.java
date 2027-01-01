package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.IconRowList.Row;
import com.science.gtnl.common.projector.ProjectorEnergyHatches;
import com.science.gtnl.common.projector.ProjectorEnergyHatches.Flow;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;
import com.science.gtnl.common.projector.ProjectorStructure.Problem;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ClientConfig.Projector.LayerStart;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.util.GTUtility;
import it.unimi.dsi.fastutil.ints.Int2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntComparator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

@SideOnly(Side.CLIENT)
public class ProjectorHatchPage {

    public static final String CASING = "casing";
    private static final String LANG = ProjectorGui.LANG;
    public static final int NOTICE_TICKS = 60;
    private static final int GROUP_ARROW = 12, DETAIL_GAP = 4;
    private static final String ANY_INPUT = "GT5U.gui.text.structure_error.missing_any_input",
        ANY_OUTPUT = "GT5U.gui.text.structure_error.missing_any_output";
    private static final String[] DEPTH = { "back", "", "front" }, SIDE = { "left", "", "right" };
    private static final String VOLTAGES = String.join("|", GTValues.VN)
        .replace("+", "\\+");
    private static final Pattern RATING = Pattern
        .compile("(?<![a-z0-9@])(?:" + VOLTAGES + "|[0-9]+ *[kmg]?a)(?![a-z0-9+])", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIER_SUFFIX = Pattern
        .compile("[（(](?:" + VOLTAGES + ")[）)]$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Object2IntOpenHashMap<Object> REMEMBERED = new Object2IntOpenHashMap<>();

    private final Supplier<ProjectorStructure> structure;
    private final ProjectorPlan working;
    private final IntSupplier selected;
    private final IntConsumer select;
    private boolean configChanged, singleCell;
    private ProjectorStructure ordered;
    private int[] spots = new int[0];
    private Supplier<ExtendedFacing> facing;
    private Consumer<String> full = text -> ProjectorInput.show(text, NOTICE_TICKS);
    private int version, shownCell;
    private ProjectorStructure shownStructure;
    private ProjectorPlan.Settings shownSettings;
    private ExtendedFacing shownFacing;
    private LayerStart shownStart;
    private ExtendedFacing placedFor;
    private LayerStart orderedFrom;
    private int[] spotIndex = new int[0];
    private HatchSlot groupedFor;
    private final Map<Class<?>, String> owners = new IdentityHashMap<>();
    private final Int2ObjectOpenHashMap<String> sources = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<String> names = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<String> modelKeys = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<ItemStack> hatchIcons = new Int2ObjectOpenHashMap<>();
    private final Int2BooleanOpenHashMap retiredHatches = new Int2BooleanOpenHashMap();
    private final String retiredPrefix = StatCollector.translateToLocalFormatted("GT5U.MBTT.Deprecated", "");
    private ProjectorChoiceSearch<Integer> kindSearch, modelSearch;
    private ProjectorChoiceSearch<String> blockSearch;
    private HatchSlot levelSlot;
    private List<Integer> tierOptions = List.of(), ampereOptions = List.of();
    private int levelId = -1;
    private Choice indexedChoice;
    private final Map<String, ItemStack> blockIndex = new LinkedHashMap<>();
    private List<Choice> countedChoices;
    private final Object2IntOpenHashMap<String> groupSizes = new Object2IntOpenHashMap<>();
    private Map<Object, Map<String, IntArrayList>> grouped = Collections.emptyMap();
    private ProjectorStructure missingIn;
    private String missing = "";
    private ProjectorStructure kindsIn, lacksIn;
    private Map<Object, Map<String, IntArrayList>> machineKinds = Collections.emptyMap();
    private final List<Lack> lacks = new ArrayList<>();
    private boolean fillable;
    private ProjectorPlan.Settings checkedSettings;
    private boolean upToDate;

    private record Lack(String name, IntArrayList hatches, int count) {}

    private record FreeSpot(int cell, boolean enclosed, int height, long distance) {

        private static final Comparator<FreeSpot> ORDER = Comparator.comparing(FreeSpot::enclosed)
            .thenComparingInt(FreeSpot::height)
            .thenComparingLong(FreeSpot::distance)
            .thenComparingInt(FreeSpot::cell);
    }

    // All requests sharing a slot draw from the same bounded set of distinct positions.
    private static class Positions {

        private final PriorityQueue<FreeSpot> nearest = new PriorityQueue<>(FreeSpot.ORDER.reversed());
        private final IntArrayList occupied = new IntArrayList();
        private int limit;
        private FreeSpot[] sorted;
        private int next;

        private FreeSpot first() {
            if (sorted == null) {
                sorted = new FreeSpot[nearest.size()];
                for (int i = sorted.length - 1; i >= 0; i--) sorted[i] = nearest.remove();
            }
            return next < sorted.length ? sorted[next] : null;
        }
    }

    private static class Option {

        private static final Comparator<Option> ORDER = Comparator
            .comparing((Option option) -> option.positions.first().enclosed)
            .thenComparing(option -> option.substitute)
            .thenComparingInt(option -> option.used)
            .thenComparingInt(option -> option.kinds)
            .thenComparing(option -> option.positions.first(), FreeSpot.ORDER);

        private final Positions positions;
        private final int id, kinds;
        private final boolean substitute;
        private int used;

        private Option(Positions positions, int id, int kinds, boolean substitute) {
            this.positions = positions;
            this.id = id;
            this.kinds = kinds;
            this.substitute = substitute;
        }
    }

    private record Demand(Lack lack, List<Option> options) {}

    public static void forget() {
        REMEMBERED.clear();
    }

    public ProjectorHatchPage(Supplier<ProjectorStructure> structure, ProjectorPlan working, IntSupplier selected,
        IntConsumer select) {
        this.structure = structure;
        this.working = working;
        facing = () -> working.facing;
        this.selected = selected;
        this.select = select;
    }

    public ProjectorHatchPage facing(Supplier<ExtendedFacing> facing) {
        this.facing = facing;
        return this;
    }

    public ProjectorHatchPage onFull(Consumer<String> full) {
        this.full = full;
        return this;
    }

    public int version() {
        ProjectorStructure current = structure.get();
        ProjectorPlan.Settings settings = working.settings();
        int cell = selected.getAsInt();
        ExtendedFacing side = facing.get();
        LayerStart start = ClientConfig.projector.layerStart;
        if (current != shownStructure || settings != shownSettings
            || cell != shownCell
            || side != shownFacing
            || start != shownStart) {
            kindSearch = modelSearch = null;
            blockSearch = null;
            shownStructure = current;
            shownSettings = settings;
            shownCell = cell;
            shownFacing = side;
            shownStart = start;
            version++;
        }
        return version;
    }

    public void step(int direction) {
        ProjectorStructure current = structure.get();
        if (current == null || spots(current).length == 0) return;
        int index = indexOf(selected.getAsInt());
        int next = index < 0 ? (direction > 0 ? 0 : spots.length - 1) : Math.floorMod(index + direction, spots.length);
        select.accept(spots[next]);
    }

    public ItemStack icon() {
        ProjectorStructure current = structure.get();
        int cell = selected.getAsInt();
        if (current == null || cell < 0) return null;
        int id = heldId();
        if (id > 0) return id == current.machines[cell] ? current.items[cell] : ProjectorMachines.stackOf(id);
        if (choice() != null || channelCasing()) return stackOf(casingKey());
        return id == ProjectorPlan.CASING ? slot().casing() : current.items[cell];
    }

    public String placeLine() {
        ProjectorStructure current = structure.get();
        if (current == null) return "";
        int cell = selected.getAsInt();
        if (cell < 0) return StatCollector.translateToLocalFormatted(LANG + "spots", current.slotCells());
        return place(current, cell, "slot_place");
    }

    public boolean unselected() {
        ProjectorStructure current = structure.get();
        return current != null && selected.getAsInt() < 0 && current.slotCells() > 0;
    }

    public String missingLine() {
        ProjectorStructure current = structure.get();
        if (current != missingIn) {
            missingIn = current;
            missing = missingLine(current);
        }
        return missing;
    }

    public static String missingLine(ProjectorStructure structure) {
        return missingHatches(structure).keySet()
            .stream()
            .reduce((first, next) -> StatCollector.translateToLocalFormatted(LANG + "list", first, next))
            .map(all -> StatCollector.translateToLocalFormatted(LANG + "missing", all))
            .orElse("");
    }

    private static Object2IntLinkedOpenHashMap<String> missingHatches(ProjectorStructure structure) {
        Object2IntLinkedOpenHashMap<String> counts = new Object2IntLinkedOpenHashMap<>();
        if (structure != null) for (Problem problem : structure.problems)
            if (problem.hatch() != null && problem.count() > counts.getInt(problem.hatch()))
                counts.put(problem.hatch(), problem.count());
        return counts;
    }

    private Map<Object, Map<String, IntArrayList>> kindsOfMachine() {
        ProjectorStructure current = structure.get();
        if (current == kindsIn) return machineKinds;
        kindsIn = current;
        machineKinds = new LinkedHashMap<>();
        if (current == null) return machineKinds;
        IntOpenHashSet offered = new IntOpenHashSet();
        for (HatchSlot slot : current.hatchSlots) for (int id : slot.candidates()) offered.add(id);
        group(new IntArrayList(offered), machineKinds);
        return machineKinds;
    }

    private List<Lack> lacks(ProjectorStructure current) {
        if (current == lacksIn) return lacks;
        lacksIn = current;
        checkedSettings = null;
        lacks.clear();
        fillable = false;
        for (Object2IntMap.Entry<String> missing : missingHatches(current).object2IntEntrySet()) {
            IntArrayList hatches = hatchesNamed(missing.getKey());
            if (!hatches.isEmpty()) lacks.add(new Lack(missing.getKey(), hatches, missing.getIntValue()));
        }
        if (!lacks.isEmpty()) fillable = hasFreeSpot(current);
        return lacks;
    }

    private boolean hasFreeSpot(ProjectorStructure current) {
        if (working.settings()
            .hatches()
            .size() >= ProjectorPlan.MAX_HATCHES) return false;
        IntOpenHashSet wanted = new IntOpenHashSet();
        for (Lack lack : lacks) wanted.addAll(lack.hatches);
        boolean[] allowed = new boolean[current.hatchSlots.size()];
        for (int i = 0; i < allowed.length; i++) {
            for (int id : current.hatchSlots.get(i)
                .candidates()) {
                if (wanted.contains(id)) {
                    allowed[i] = true;
                    break;
                }
            }
        }
        for (int i = 0; i < current.slotCells(); i++) {
            int cell = current.slotCell(i), slot = current.slots[cell];
            if (slot >= 0 && allowed[slot]
                && effectiveId(current, cell, current.hatchSlots.get(slot)) <= 0
                && working.canSetHatch(current.positionOf(cell))) return true;
        }
        return false;
    }

    // A machine may ask for a kind of its own, for one model, or for a role that several kinds share.
    private IntArrayList hatchesNamed(String name) {
        IntArrayList result = new IntArrayList();
        for (Map<String, IntArrayList> variants : kindsOfMachine().values()) {
            if (name.equals(kindName(firstOf(variants)))) for (IntArrayList ids : variants.values()) result.addAll(ids);
        }
        if (!result.isEmpty()) return result;
        HatchElement role = null;
        for (HatchElement element : HatchElement.values()) if (name.equals(element.getDisplayName())) role = element;
        for (Map<String, IntArrayList> variants : machineKinds.values())
            for (IntArrayList ids : variants.values()) for (int id : ids) {
                if (role != null && role.matchesHatch(ProjectorMachines.prototype(id))
                    || name.equals(hatchIcon(id).getDisplayName())) result.add(id);
            }
        return result;
    }

    private boolean reports(String key) {
        String text = StatCollector.translateToLocal(key);
        for (Problem problem : structure.get().problems) if (text.equals(problem.text())) return true;
        return false;
    }

    public boolean canFill() {
        ProjectorStructure current = structure.get();
        if (current == null || !current.checked || current.formed) return false;
        lacks(current);
        if (!fillable) return false;
        ProjectorPlan.Settings settings = working.settings();
        if (checkedSettings != settings) {
            checkedSettings = settings;
            upToDate = current.settings == settings || current.settings.equals(settings);
        }
        return upToDate;
    }

    public void fill() {
        if (canFill()) place(lacksIn, lacks);
    }

    private void add(IntArrayList hatches) {
        ProjectorStructure current = structure.get();
        if (current != null) place(current, List.of(new Lack("", hatches, 1)));
    }

    private void place(ProjectorStructure current, List<Lack> requests) {
        Positions[] pools = new Positions[current.hatchSlots.size()];
        int remaining = ProjectorPlan.MAX_HATCHES - working.settings()
            .hatches()
            .size();
        if (remaining == 0) {
            report(1);
            return;
        }
        List<Demand> demands = new ArrayList<>();
        for (Lack lack : requests) {
            List<Option> options = new ArrayList<>();
            for (int i = 0; i < pools.length; i++) {
                HatchSlot slot = current.hatchSlots.get(i);
                IntArrayList fitting = new IntArrayList();
                for (int id : lack.hatches) if (slot.offers(id)) fitting.add(id);
                if (fitting.isEmpty()) continue;
                if (pools[i] == null) pools[i] = new Positions();
                pools[i].limit += Math.min(remaining - pools[i].limit, lack.count);
                boolean substitute = fitting.size() * 2 < lack.hatches.size();
                options.add(new Option(pools[i], preferred(fitting), slot.candidates().length, substitute));
            }
            if (!options.isEmpty()) demands.add(new Demand(lack, options));
        }
        collect(current, pools);
        // Give specialized hatches a chance before a general one takes their only compatible slot.
        for (Demand demand : demands) demand.options.removeIf(option -> option.positions.first() == null);
        demands.sort(Comparator.comparingInt(demand -> demand.options.size()));
        int last = -1, refused = 0;
        for (Demand demand : demands) {
            IntOpenHashSet wanted = new IntOpenHashSet(demand.lack.hatches);
            for (Option option : demand.options) {
                for (int id : option.positions.occupied) if (wanted.contains(id)) option.used++;
            }
            for (int n = 0; n < demand.lack.count; n++) {
                if (remaining == 0) {
                    refused += demand.lack.count - n;
                    break;
                }
                Option best = null;
                for (Option option : demand.options) {
                    if (option.positions.first() != null && (best == null || Option.ORDER.compare(option, best) < 0))
                        best = option;
                }
                if (best == null) break;
                Positions pool = best.positions;
                int cell = pool.first().cell;
                if (!put(current, cell, best.id)) {
                    remaining = 0;
                    refused += demand.lack.count - n;
                    break;
                }
                remaining--;
                pool.next++;
                pool.occupied.add(best.id);
                best.used++;
                last = cell;
            }
        }
        if (last >= 0) select.accept(last);
        if (refused > 0) report(refused);
        else if (last < 0) full.accept(StatCollector.translateToLocal(LANG + "no_free_spot"));
    }

    private int preferred(IntArrayList hatches) {
        int first = hatches.getInt(0);
        for (int id : hatches) if (ProjectorMachines.compareHatches(id, first, 0) < 0) first = id;
        Object kind = kindKey(first);
        int last = REMEMBERED.getInt(kind);
        String model = last != 0 && ProjectorMachines.prototype(last) != null ? modelKey(last) : null;
        IntArrayList similar = model == null ? null : new IntArrayList();
        int best = first;
        for (int id : hatches) {
            if (!kind.equals(kindKey(id))) continue;
            if (id == last) return last;
            if (model != null && model.equals(modelKey(id))) similar.add(id);
            if (ProjectorMachines.compareHatches(id, best, working.hatchTier) < 0) best = id;
        }
        return similar == null || similar.isEmpty() ? best : closest(similar, last);
    }

    private void collect(ProjectorStructure current, Positions[] pools) {
        boolean noOverrides = working.settings()
            .hatches()
            .isEmpty()
            && current.settings.hatches()
                .isEmpty();
        int[] local = new int[3], world = new int[3];
        ForgeDirection down = ForgeDirection.UNKNOWN;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            local[0] = side.offsetX;
            local[1] = side.offsetY;
            local[2] = side.offsetZ;
            working.facing.getWorldOffset(local, world);
            if (world[1] < 0) {
                down = side;
                break;
            }
        }
        for (int i = 0; i < current.slotCells(); i++) {
            int cell = current.slotCell(i), slot = current.slots[cell];
            if (slot < 0 || pools[slot] == null) continue;
            Positions pool = pools[slot];
            int held = noOverrides ? current.machines[cell] : effectiveId(current, cell, current.hatchSlots.get(slot));
            if (held > 0) {
                pool.occupied.add(held);
                continue;
            }
            // ExtendedFacing only permutes and reflects axes. Horizontal distance is invariant under yaw.
            int a = current.a[cell], b = current.b[cell], c = current.c[cell];
            int height = Math.abs(a * down.offsetX + b * down.offsetY + c * down.offsetZ);
            long distance = (long) a * a + (long) b * b + (long) c * c - (long) height * height;
            FreeSpot worst = pool.nearest.size() == pool.limit ? pool.nearest.element() : null;
            // A farther position cannot displace an accessible one, even if it is accessible too.
            if (worst != null && !worst.enclosed
                && (height > worst.height || height == worst.height && distance >= worst.distance)) continue;
            if (!working.canSetHatch(current.positionOf(cell))) continue;
            boolean enclosed = !isReachable(current, cell, down);
            if (worst != null) {
                if (enclosed && (!worst.enclosed || height > worst.height
                    || height == worst.height && distance >= worst.distance)) continue;
                pool.nearest.remove();
            }
            pool.nearest.add(new FreeSpot(cell, enclosed, height, distance));
        }
    }

    private static boolean isReachable(ProjectorStructure current, int cell, ForgeDirection down) {
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (side == down) continue;
            int a = current.a[cell], b = current.b[cell], c = current.c[cell];
            do {
                a += side.offsetX;
                b += side.offsetY;
                c += side.offsetZ;
                if (a < current.minA || a > current.maxA
                    || b < current.minB
                    || b > current.maxB
                    || c < current.minC
                    || c > current.maxC) return true;
            } while (current.indexOf(a, b, c) < 0);
        }
        return false;
    }

    public List<Row> addRows() {
        List<Row> rows = new ArrayList<>(), others = new ArrayList<>();
        if (structure.get() == null || kindsOfMachine().isEmpty()) return rows;
        rows.add(Row.header(StatCollector.translateToLocal(LANG + "add_hatches")));
        Set<String> named = new HashSet<>();
        for (Lack lack : lacks(structure.get())) {
            named.add(lack.name);
            rows.add(addRow(lack.name, lack.hatches, true));
        }
        boolean anyInput = named.isEmpty() && reports(ANY_INPUT), anyOutput = named.isEmpty() && reports(ANY_OUTPUT);
        kindsOfMachine().forEach((kind, models) -> {
            IntArrayList hatches = new IntArrayList();
            for (IntArrayList ids : models.values()) hatches.addAll(ids);
            String name = kindName(hatches.getInt(0));
            if (named.contains(name)) return;
            boolean asked = anyInput && (kind == HatchElement.InputHatch || kind == HatchElement.InputBus)
                || anyOutput && (kind == HatchElement.OutputHatch || kind == HatchElement.OutputBus);
            (asked ? rows : others).add(addRow(name, hatches, asked));
        });
        rows.addAll(others);
        return rows;
    }

    private Row addRow(String name, IntArrayList hatches, boolean asked) {
        return Row
            .item(
                hatchIcon(preferred(hatches)),
                name,
                asked ? StatCollector.translateToLocal(LANG + "lacks") : "+",
                false,
                () -> add(hatches))
            .withDetailColor(asked ? ProjectorWidgets.listWarning() : IconRowList.TEXT)
            .withTooltip(StatCollector.translateToLocal(LANG + "add_hint"));
    }

    public String countLine() {
        ProjectorStructure current = structure.get();
        int cell = selected.getAsInt();
        if (current == null || current.slotAt(cell) == null && choice() == null) return "";
        spots(current);
        return (indexOf(cell) + 1) + "/" + spots.length;
    }

    public String nameLine() {
        ProjectorStructure current = structure.get();
        int cell = selected.getAsInt();
        if (current == null || cell < 0) return "";
        ItemStack item = icon();
        if (item == null && (choice() != null || current.blocks[cell] == Blocks.air)) return StatCollector
            .translateToLocal(choice() != null ? ProjectorSpotScreen.LANG + "empty" : LANG + "empty_spot");
        String name = item == null ? current.blocks[cell].getLocalizedName() : item.getDisplayName();
        if (current.slotAt(cell) != null || choice() != null) return name;
        return ProjectorClient.joined(name, StatCollector.translateToLocal(LANG + "not_hatch"));
    }

    public ProjectorHatchPage singleCell() {
        singleCell = true;
        return this;
    }

    public boolean sameKind() {
        return !singleCell && ClientConfig.projector.sameKind;
    }

    public void toggleSameKind() {
        ClientConfig.projector.sameKind = !ClientConfig.projector.sameKind;
        configChanged = true;
        if (sameKind()) {
            int id = heldId();
            if (id > 0) setModel(structure.get(), selected.getAsInt(), id);
        }
    }

    public boolean configChanged() {
        return configChanged;
    }

    public boolean editable() {
        return slot() != null;
    }

    public Integer kindId() {
        int id = heldId();
        return id < 0 ? null : id;
    }

    public List<Integer> kindIds() {
        HatchSlot slot = slot();
        if (slot == null) return List.of();
        int held = heldId();
        Object active = kind();
        var kinds = groups(slot);
        IntArrayList ids = new IntArrayList(kinds.size());
        kinds
            .forEach((key, models) -> ids.add(key.equals(active) && slot.offers(held) ? held : preferred(key, models)));
        return ids;
    }

    public Object kind() {
        int id = heldId();
        if (id != 0) return id < 0 ? null : kindKey(id);
        HatchSlot slot = slot();
        return slot != null && slot.casing() != null ? CASING : null;
    }

    public String kindName(int id) {
        Object kind = kindKey(id);
        if (CASING.equals(kind)) return StatCollector.translateToLocal(LANG + "casing");
        if (kind instanceof Flow flow)
            return (flow == Flow.INPUT ? HatchElement.Energy : HatchElement.Dynamo).getDisplayName();
        if (kind instanceof HatchElement element) return element.getDisplayName();
        Map<String, IntArrayList> variants = kindsOfMachine().get(kind);
        return variants == null ? "" : nameOf(firstOf(variants));
    }

    public ItemStack hatchIcon(int id) {
        return id == ProjectorPlan.CASING ? casingStack() : hatchIcons.computeIfAbsent(id, ProjectorMachines::stackOf);
    }

    public void chooseKind(int id) {
        HatchSlot slot = slot();
        if (slot == null || id == heldId()) return;
        if (slot.offers(id)) setModel(structure.get(), selected.getAsInt(), id);
    }

    private int preferred(Object kind, Map<String, IntArrayList> variants) {
        int best = remembered(kind, variants);
        if (best == 0 && variants != null) {
            for (IntArrayList ids : variants.values()) {
                for (int i = 0; i < ids.size(); i++) {
                    int candidate = ids.getInt(i);
                    if (best == 0 || ProjectorMachines.compareHatches(candidate, best, working.hatchTier) < 0)
                        best = candidate;
                }
            }
        }
        return best;
    }

    private int remembered(Object kind, Map<String, IntArrayList> variants) {
        int last = REMEMBERED.getInt(kind);
        if (last == 0 || variants == null) return 0;
        IntArrayList ids = ProjectorMachines.prototype(last) == null ? null : variants.get(modelKey(last));
        return ids == null ? 0 : ids.contains(last) ? last : closest(ids, last);
    }

    private void updateLevels() {
        int held = heldId();
        HatchSlot slot = slot();
        if (levelId == held && levelSlot == slot) return;
        levelId = held;
        levelSlot = slot;
        IntArrayList model = modelOfHeld();
        if (model != null && energyHeld()) {
            tierOptions = ProjectorEnergyHatches.tierChoices(model, held);
            ampereOptions = ProjectorEnergyHatches.amperesChoices(model, held);
        } else {
            boolean tiered = model != null && (model.size() > 1 || ProjectorMachines.seriesOf(held) != null);
            tierOptions = tiered ? model : List.of();
            ampereOptions = List.of();
        }
    }

    public List<Integer> tiers() {
        updateLevels();
        return tierOptions;
    }

    public List<Integer> amperes() {
        updateLevels();
        return ampereOptions;
    }

    public boolean hasAmperes() {
        return amperes().size() > 1;
    }

    public String amperesLabel() {
        return energyHeld() ? amperesName(heldId()) : "";
    }

    public void stepAmperes(int step) {
        int id = heldId();
        stepWithin(
            amperes(),
            step,
            choice -> ProjectorEnergyHatches.amperes(choice) == ProjectorEnergyHatches.amperes(id)
                && ProjectorEnergyHatches.isLaser(choice) == ProjectorEnergyHatches.isLaser(id));
    }

    public void chooseAmperes(int id) {
        ProjectorStructure current = structure.get();
        if (current != null && amperes().contains(id) && id != heldId()) setModel(current, selected.getAsInt(), id);
    }

    public static String amperesName(int id) {
        String amperes = ProjectorEnergyHatches.amperesLabel(ProjectorEnergyHatches.amperes(id));
        return ProjectorEnergyHatches.isLaser(id)
            ? StatCollector.translateToLocalFormatted(LANG + "laser_amperes", amperes)
            : amperes;
    }

    private boolean energyHeld() {
        int id = heldId();
        return id > 0 && ProjectorEnergyHatches.flowOf(id) != null;
    }

    public int held() {
        return heldId();
    }

    public void chooseTier(int id) {
        ProjectorStructure current = structure.get();
        if (current != null && tiers().contains(id) && id != heldId()) setModel(current, selected.getAsInt(), id);
    }

    public boolean sameCasing() {
        return ClientConfig.projector.sameCasing;
    }

    public void toggleSameCasing() {
        ClientConfig.projector.sameCasing = !ClientConfig.projector.sameCasing;
        configChanged = true;
        if (sameCasing() && choice() != null) chooseCasing(casingKey());
    }

    public Choice choice() {
        ProjectorStructure current = structure.get();
        Choice choice = current == null ? null : current.choiceAt(selected.getAsInt());
        return choice == null || choice.channel() != null ? null : choice;
    }

    private Choice channelChoice() {
        ProjectorStructure current = structure.get();
        Choice choice = current == null || slot() == null ? null : current.choiceAt(selected.getAsInt());
        return choice == null || choice.channel() == null ? null : choice;
    }

    public String casingChannel() {
        Choice choice = channelChoice();
        return choice == null ? null : choice.channel();
    }

    public boolean channelCasing() {
        return CASING.equals(kind()) && casingChannel() != null;
    }

    public List<ItemStack> casings() {
        Choice channel = channelChoice();
        if (channel != null) return new ArrayList<>(
            ProjectorChannels.tiers(channel)
                .values());
        Choice choice = choice();
        if (choice != null) return choice.blocks();
        HatchSlot slot = slot();
        return slot == null || slot.casing() == null ? Collections.emptyList()
            : Collections.singletonList(slot.casing());
    }

    public String casingKey() {
        ProjectorStructure current = structure.get();
        Choice channel = channelChoice();
        if (current != null && channel != null) {
            ItemStack tier = ProjectorChannels.tiers(channel)
                .get(working.channel(channel.channel()));
            return ProjectorPlan.blockKey(tier != null ? tier : channel.base());
        }
        Choice choice = choice();
        if (current == null || choice == null) {
            HatchSlot slot = slot();
            return slot == null || slot.casing() == null ? null : ProjectorPlan.blockKey(slot.casing());
        }
        Map<Long, String> cells = working.settings()
            .cellChoices();
        String own = cells.isEmpty() ? null : cells.get(current.positionOf(selected.getAsInt()));
        return own != null ? own : working.chosenBlock(choice);
    }

    public ItemStack casingStack() {
        String key = casingKey();
        ItemStack chosen = key == null ? null : stackOf(key);
        if (chosen != null) return chosen;
        HatchSlot slot = slot();
        return slot == null ? null : slot.casing();
    }

    public void chooseCasing(String blockKey) {
        ProjectorStructure current = structure.get();
        Choice channel = channelChoice();
        if (channel != null) {
            for (var tier : ProjectorChannels.tiers(channel)
                .int2ObjectEntrySet()) {
                if (ProjectorPlan.blockKey(tier.getValue())
                    .equals(blockKey)) working.setChannel(channel.channel(), tier.getIntKey());
            }
            return;
        }
        Choice choice = choice();
        int cell = selected.getAsInt();
        if (current == null || choice == null) return;
        if (!ClientConfig.projector.sameCasing) {
            String group = working.settings()
                .choices()
                .get(choice.key());
            String key = blockKey.equals(group) ? null : blockKey;
            if (!working.chooseCell(current.positionOf(cell), key)) full
                .accept(StatCollector.translateToLocalFormatted(LANG + "cells_full", ProjectorPlan.MAX_CELL_CHOICES));
            return;
        }
        if (!chooseBlock(choice, blockKey)) return;
        for (long position : working.settings()
            .cellChoices()
            .keySet()) {
            Choice other = current.choiceAt(current.indexOf(position));
            if (sameGroup(choice, other)) working.chooseCell(position, null);
        }
    }

    public static boolean sameGroup(Choice group, Choice other) {
        return other != null && other.channel() == null
            && group.key()
                .equals(other.key());
    }

    public boolean blockCell() {
        return slot() == null && choice() != null;
    }

    public List<String> casingKeys() {
        List<String> keys = new ArrayList<>();
        for (ItemStack casing : casings()) keys.add(ProjectorPlan.blockKey(casing));
        return keys;
    }

    public List<String> blockKeys() {
        Choice choice = choice();
        List<String> keys = new ArrayList<>();
        if (choice == null) return keys;
        if (choice.air()) keys.add(ProjectorPlan.AIR);
        keys.addAll(index(choice).keySet());
        return keys;
    }

    private Map<String, ItemStack> index(Choice choice) {
        if (indexedChoice != choice) {
            indexedChoice = choice;
            blockIndex.clear();
            for (ItemStack block : choice.blocks()) blockIndex.putIfAbsent(ProjectorPlan.blockKey(block), block);
            if (choice.channel() != null && choice.tiers().length == 0) {
                for (ItemStack block : ProjectorChannels.tiers(choice)
                    .values()) blockIndex.putIfAbsent(ProjectorPlan.blockKey(block), block);
            }
        }
        return blockIndex;
    }

    public ItemStack stackOf(String key) {
        ProjectorStructure current = structure.get();
        Choice choice = current == null ? null : current.choiceAt(selected.getAsInt());
        if (choice != null) return index(choice).get(key);
        for (ItemStack casing : casings()) {
            if (ProjectorPlan.blockKey(casing)
                .equals(key)) return casing;
        }
        return null;
    }

    public String blockKey() {
        return casingKey();
    }

    public void chooseBlock(String key) {
        if (key != null) chooseCasing(key);
    }

    public boolean chooseBlock(Choice choice, String key) {
        if (working.chooseBlock(choice, key)) return true;
        full.accept(StatCollector.translateToLocalFormatted(LANG + "choices_full", ProjectorPlan.MAX_CHOICES));
        return false;
    }

    public int groupSize() {
        ProjectorStructure current = structure.get();
        Choice group = choice();
        return group == null ? 0 : groupSize(current, group);
    }

    private int groupSize(ProjectorStructure current, Choice group) {
        if (countedChoices != current.choices) {
            groupSizes.clear();
            for (int i = 0; i < current.choices.size(); i++) {
                Choice choice = current.choices.get(i);
                if (choice.channel() == null) groupSizes.addTo(choice.key(), current.countOf(i));
            }
            countedChoices = current.choices;
        }
        return groupSizes.getInt(group.key());
    }

    public List<Row> choiceRows() {
        List<Row> casings = new ArrayList<>(), blocks = new ArrayList<>();
        ProjectorStructure current = structure.get();
        if (current == null) return casings;
        int cell = selected.getAsInt();
        for (Map.Entry<Long, String> entry : working.settings()
            .cellChoices()
            .entrySet()) {
            long position = entry.getKey();
            int spot = current.indexOf(position);
            Choice choice = current.choiceAt(spot);
            if (choice == null) continue;
            (current.slots[spot] >= 0 ? casings : blocks).add(
                choiceRow(choice, entry.getValue(), place(current, spot, "slot_place_short"), spot, spot == cell)
                    .withTooltip(StatCollector.translateToLocal(LANG + "row_reset_hint"))
                    .onRightClick(() -> working.chooseCell(position, null)));
        }
        for (Map.Entry<String, String> entry : working.settings()
            .choices()
            .entrySet()) {
            int group = groupOf(current, entry.getKey());
            int first = group < 0 ? -1 : current.firstCellOf(group);
            if (first < 0) continue;
            String detail = StatCollector
                .translateToLocalFormatted(LANG + "whole_group", groupSize(current, current.choices.get(group)));
            boolean applies = sameGroup(current.choices.get(group), current.choiceAt(cell)) && !working.settings()
                .cellChoices()
                .containsKey(current.positionOf(cell));
            Row row = choiceRow(current.choices.get(group), entry.getValue(), detail, first, applies)
                .withTooltip(StatCollector.translateToLocal(LANG + "row_reset_hint"))
                .onRightClick(() -> working.clearChoice(entry.getKey()));
            (current.slots[first] >= 0 ? casings : blocks).add(row);
        }
        List<Row> rows = new ArrayList<>();
        if (!casings.isEmpty()) {
            rows.add(Row.header(StatCollector.translateToLocalFormatted(LANG + "changed_casings", casings.size())));
            rows.addAll(casings);
        }
        if (!blocks.isEmpty()) {
            rows.add(Row.header(StatCollector.translateToLocalFormatted(LANG + "changed_blocks", blocks.size())));
            rows.addAll(blocks);
        }
        return rows;
    }

    private Row choiceRow(Choice choice, String key, String detail, int spot, boolean selected) {
        ItemStack block = choice.find(key);
        String name = block == null ? StatCollector.translateToLocal(ProjectorSpotScreen.LANG + "empty")
            : block.getDisplayName();
        return Row.item(block, name, detail, selected, () -> select.accept(spot));
    }

    private static int groupOf(ProjectorStructure current, String key) {
        for (int group = 0; group < current.choices.size(); group++) {
            Choice choice = current.choices.get(group);
            if (choice.channel() == null && current.countOf(group) > 0
                && choice.key()
                    .equals(key))
                return group;
        }
        return -1;
    }

    public List<Integer> variants() {
        Map<String, IntArrayList> variants = variantsOfHeld();
        if (variants == null) return List.of();
        int held = heldId();
        IntArrayList options = new IntArrayList(variants.size());
        for (IntArrayList ids : variants.values()) options.add(ids.contains(held) ? held : closest(ids, held));
        options.sort((IntComparator) (a, b) -> Boolean.compare(isRetired(a), isRetired(b)));
        return options;
    }

    private boolean isRetired(int id) {
        return retiredHatches.computeIfAbsent(id, this::retired);
    }

    private boolean retired(int id) {
        return ProjectorMachines.isRetired(id) || !retiredPrefix.isEmpty() && hatchIcon(id).getDisplayName()
            .startsWith(retiredPrefix);
    }

    public Integer variant() {
        int held = heldId();
        return held > 0 ? held : null;
    }

    public void chooseVariant(int id) {
        int held = heldId();
        if (held > 0 && kindKey(held).equals(kindKey(id))) chooseKind(id);
    }

    public String variantLabel(int id) {
        String name = modelName(ProjectorEnergyHatches.modelOf(id), id);
        String source = sources.get(id);
        return source == null ? name : name + " [" + source + "]";
    }

    private String modelName(String model, int id) {
        if (ProjectorEnergyHatches.WIRED.equals(model) || ProjectorEnergyHatches.WIRELESS.equals(model))
            return StatCollector.translateToLocal(LANG + model);
        return nameOf(id);
    }

    private String nameOf(int id) {
        return names.computeIfAbsent(id, ProjectorHatchPage::variantName);
    }

    public String variantOption(int id) {
        String name = variantLabel(id);
        String tier = tierName(id);
        if (!tier.isEmpty()) name += " " + tier;
        if (ProjectorEnergyHatches.flowOf(id) != null) name += " " + EnumChatFormatting.RESET + amperesName(id);
        return name;
    }

    public CompletableFuture<List<String>> searchBlocks(String query, List<String> keys) {
        if (blockSearch == null) {
            blockSearch = new ProjectorChoiceSearch<>();
            for (String key : keys) {
                String label = ProjectorPlan.AIR.equals(key)
                    ? StatCollector.translateToLocal(ProjectorSpotScreen.LANG + "empty")
                    : "";
                blockSearch.add(key, stackOf(key), label);
            }
        }
        return blockSearch.find(query);
    }

    public CompletableFuture<List<Integer>> searchKinds(String query, List<Integer> options) {
        if (kindSearch == null) kindSearch = searchIndex(options, true);
        return searchHatches(kindSearch, query);
    }

    public CompletableFuture<List<Integer>> searchModels(String query, List<Integer> options) {
        if (modelSearch == null) modelSearch = searchIndex(options, false);
        return searchHatches(modelSearch, query);
    }

    // Resolve electrical ratings against actual slot IDs. Leave compound NEI expressions intact.
    private CompletableFuture<List<Integer>> searchHatches(ProjectorChoiceSearch<Integer> index, String query) {
        HatchSlot slot = slot();
        if (slot == null) return CompletableFuture.completedFuture(List.of());
        Matcher rating = RATING.matcher(query);
        if (!rating.find() || !query.chars()
            .allMatch(c -> Character.isLetterOrDigit(c) || c == ' ' || c == '@' || c == '+')) return index.find(query);
        String tier = null, amps = null;
        do {
            String value = rating.group()
                .replace(" ", "");
            if (Character.isDigit(value.charAt(0))) {
                if (amps != null) return index.find(query);
                amps = value;
            } else {
                if (tier != null) return index.find(query);
                tier = value;
            }
        } while (rating.find());
        String voltage = tier, current = amps;
        return index.find(
            rating.replaceAll("")
                .trim(),
            id -> matchesRating(id, voltage, current));
    }

    private static boolean matchesRating(int id, String tier, String amps) {
        if (id <= 0) return false;
        if (tier != null) {
            int level = ProjectorMachines.tier(id);
            if (level < 0 || level >= GTValues.VN.length || !tier.equalsIgnoreCase(GTValues.VN[level])) return false;
        }
        return amps == null || ProjectorEnergyHatches.matchesAmperes(id, amps);
    }

    // Snapshot one slot. Alternative order breaks ties between matches of the same model.
    private ProjectorChoiceSearch<Integer> searchIndex(List<Integer> options, boolean kinds) {
        ProjectorChoiceSearch<Integer> search = new ProjectorChoiceSearch<>();
        for (int preferred : options) {
            if (preferred == ProjectorPlan.CASING) {
                search.add(preferred, casingStack(), kindName(preferred));
                continue;
            }
            String prefix = kinds ? kindName(preferred) + " " : "";
            search.add(preferred, hatchIcon(preferred), prefix + variantOption(preferred));
            Map<String, IntArrayList> models = groups(slot()).get(kindKey(preferred));
            IntArrayList alternatives = new IntArrayList();
            if (kinds) {
                for (IntArrayList ids : models.values()) alternatives.addAll(ids);
            } else alternatives.addAll(models.get(modelKey(preferred)));
            int tier = ProjectorMachines.tier(preferred);
            alternatives.sort(
                ProjectorEnergyHatches.flowOf(preferred) != null
                    ? (a, b) -> ProjectorEnergyHatches.compareTierFirst(a, b, preferred)
                    : (a, b) -> Integer.compare(
                        Math.abs(ProjectorMachines.tier(a) - tier),
                        Math.abs(ProjectorMachines.tier(b) - tier)));
            for (int id : alternatives) {
                if (id != preferred) search.alternative(id, hatchIcon(id), prefix + variantOption(id));
            }
        }
        return search;
    }

    public boolean hasTiers() {
        return tiers().size() > 1;
    }

    public String tierLabel() {
        int id = heldId();
        return id > 0 ? tierName(id) : "";
    }

    public void stepTier(int step) {
        int tier = ProjectorMachines.tier(heldId());
        stepWithin(tiers(), step, choice -> ProjectorMachines.tier(choice) == tier);
    }

    // A hatch that copies another mod's hatch at the same parameters is not itself among the choices.
    private void stepWithin(List<Integer> choices, int step, IntPredicate sameAsHeld) {
        ProjectorStructure current = structure.get();
        int id = heldId();
        if (choices.isEmpty() || current == null || id <= 0) return;
        int index = choices.indexOf(id);
        for (int i = 0; index < 0 && i < choices.size(); i++) if (sameAsHeld.test(choices.get(i))) index = i;
        if (index < 0) return;
        int position = Math.max(0, Math.min(choices.size() - 1, index + step));
        if (position != index) setModel(current, selected.getAsInt(), choices.get(position));
    }

    public List<Row> spotRows(UnaryOperator<Row> header, int nameWidth) {
        List<Row> rows = new ArrayList<>();
        ProjectorStructure current = structure.get();
        if (current == null) return rows;
        Int2ObjectLinkedOpenHashMap<IntArrayList> kinds = new Int2ObjectLinkedOpenHashMap<>();
        int count = 0;
        for (int spot : chosenSpots(current)) {
            int id = effectiveId(current, spot, current.slotAt(spot));
            if (id <= 0) continue;
            kinds.computeIfAbsent(id, key -> new IntArrayList())
                .add(spot);
            count++;
        }
        if (count > 0)
            rows.add(header.apply(Row.header(StatCollector.translateToLocalFormatted(LANG + "chosen_slots", count))));
        for (var entry : kinds.int2ObjectEntrySet())
            rows.add(kindRow(current, entry.getIntKey(), entry.getValue(), nameWidth));
        return rows;
    }

    private Row kindRow(ProjectorStructure current, int kind, IntArrayList cells, int nameWidth) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int first = cells.getInt(0);
        ItemStack item = ProjectorMachines.stackOf(kind);
        String name = item == null ? current.blocks[first].getLocalizedName() : item.getDisplayName();
        if (cells.size() == 1) {
            String place = place(current, first, "slot_place_short");
            if (font.getStringWidth(name) + DETAIL_GAP + font.getStringWidth(place) > nameWidth + GROUP_ARROW)
                place = place(current, first, "slot_layer");
            return spotRow(current, first, item, name, place);
        }
        List<Row> places = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            int cell = cells.getInt(i);
            places.add(spotRow(current, cell, null, place(current, cell, "slot_place_short"), ""));
        }
        String count = StatCollector.translateToLocalFormatted(LANG + "same_hatches", cells.size());
        String shown = ProjectorWidgets.trim(name, nameWidth - font.getStringWidth(count));
        return Row.dropdown(item, shown + count, "", cells.contains(selected.getAsInt()), places)
            .keepOpen()
            .withKey(kind)
            .withTooltip(shown.equals(name) ? null : name);
    }

    private Row spotRow(ProjectorStructure current, int spot, ItemStack icon, String text, String detail) {
        return Row.item(icon, text, detail, spot == selected.getAsInt(), () -> select.accept(spot))
            .withTooltip(StatCollector.translateToLocal(LANG + "row_reset_hint"))
            .onRightClick(() -> put(current, spot, ProjectorPlan.CASING));
    }

    private HatchSlot slot() {
        ProjectorStructure current = structure.get();
        return current == null ? null : current.slotAt(selected.getAsInt());
    }

    private int heldId() {
        ProjectorStructure current = structure.get();
        int cell = selected.getAsInt();
        HatchSlot slot = current == null ? null : current.slotAt(cell);
        if (slot == null) return -1;
        int id = effectiveId(current, cell, slot);
        return id > 0 && ProjectorMachines.prototype(id) == null ? -1 : id;
    }

    // A previous simulation may still show a hatch that was removed or changed in the working plan.
    private int effectiveId(ProjectorStructure current, int cell, HatchSlot slot) {
        long position = current.positionOf(cell);
        int chosen = working.hatchAt(position);
        if (chosen > 0 && slot.accepts(chosen)) return chosen;
        return current.settings.hatches()
            .containsKey(position) ? ProjectorPlan.CASING : current.machines[cell];
    }

    private Map<String, IntArrayList> variantsOfHeld() {
        HatchSlot slot = slot();
        int id = heldId();
        return slot == null || id <= 0 ? null : groups(slot).get(kindKey(id));
    }

    private IntArrayList modelOfHeld() {
        Map<String, IntArrayList> variants = variantsOfHeld();
        int id = heldId();
        return variants == null ? null : variants.get(modelKey(id));
    }

    private int closest(IntArrayList ids, int id) {
        return ProjectorEnergyHatches.flowOf(id) != null ? ProjectorEnergyHatches.closest(ids, id)
            : closestTier(ids, ProjectorMachines.tier(id));
    }

    private int closestTier(IntArrayList ids, int tier) {
        int wanted = tier < 0 ? working.hatchTier : tier, best = ids.getInt(0);
        for (int i = 0; i < ids.size(); i++) {
            int candidate = ids.getInt(i);
            if (Math.abs(ProjectorMachines.tier(candidate) - wanted) < Math.abs(ProjectorMachines.tier(best) - wanted))
                best = candidate;
        }
        return best;
    }

    private void setModel(ProjectorStructure current, int cell, int id) {
        int previous = heldId();
        if (!put(current, cell, id)) {
            report(1);
            return;
        }
        if (id > 0) REMEMBERED.put(kindKey(id), id);
        int refused = 0;
        if (sameKind() && previous > 0) {
            Object kind = kindKey(previous);
            for (int i = 0; i < current.slotCells(); i++) {
                int spot = current.slotCell(i);
                HatchSlot slot = current.slotAt(spot);
                if (spot == cell || slot == null) continue;
                int held = effectiveId(current, spot, slot);
                if (held <= 0 || held == id || !kind.equals(kindKey(held))) continue;
                if (!slot.offers(id)) continue;
                if (!put(current, spot, id)) refused++;
            }
        }
        report(refused);
    }

    private boolean put(ProjectorStructure current, int cell, int id) {
        return working.setHatch(current.positionOf(cell), id);
    }

    private void report(int refused) {
        if (refused > 0) full
            .accept(StatCollector.translateToLocalFormatted(LANG + "hatches_full", ProjectorPlan.MAX_HATCHES, refused));
    }

    private Map<Object, Map<String, IntArrayList>> groups(HatchSlot slot) {
        if (slot == groupedFor) return grouped;
        sources.clear();
        Map<Object, Map<String, IntArrayList>> kinds = new LinkedHashMap<>();
        if (slot.casing() != null) kinds.put(CASING, null);
        group(new IntArrayList(slot.candidates()), kinds);
        for (Map.Entry<Object, Map<String, IntArrayList>> kind : kinds.entrySet()) {
            Map<String, IntArrayList> variants = kind.getValue();
            if (variants == null) continue;
            boolean energy = kind.getKey() instanceof Flow;
            for (IntArrayList ids : variants.values())
                ids.sort(energy ? ProjectorEnergyHatches.order() : Comparator.comparingInt(ProjectorMachines::tier));
            if (variants.size() > 1) distinguishNames(variants);
            if (energy) kind.setValue(plainModelsFirst(variants));
        }
        groupedFor = slot;
        grouped = kinds;
        return kinds;
    }

    private void group(IntArrayList ids, Map<Object, Map<String, IntArrayList>> kinds) {
        ids.sort((IntComparator) (first, second) -> ProjectorMachines.compareHatches(first, second, 0));
        for (int id : ids) {
            kinds.computeIfAbsent(kindKey(id), key -> new LinkedHashMap<>())
                .computeIfAbsent(modelKey(id), key -> new IntArrayList())
                .add(id);
        }
    }

    // All GT meta tiles share an item. Resolve the implementing mod only for colliding display names.
    private void distinguishNames(Map<String, IntArrayList> variants) {
        Map<String, IntArrayList> seen = new HashMap<>();
        variants.forEach((key, ids) -> {
            String name = EnumChatFormatting.getTextWithoutFormattingCodes(modelName(key, ids.getInt(0)));
            IntArrayList first = seen.putIfAbsent(name, ids);
            if (first == null) return;
            markSource(first);
            markSource(ids);
        });
    }

    private void markSource(IntArrayList ids) {
        int first = ids.getInt(0);
        Class<?> type = ProjectorMachines.prototype(first)
            .getClass();
        String source = ProjectorMachines.isOwn(first) ? StatCollector.translateToLocal(LANG + "own")
            : owners.computeIfAbsent(type, ProjectorHatchPage::owner);
        for (int id : ids) sources.put(id, source);
    }

    private static String owner(Class<?> type) {
        String pkg = type.getPackage()
            .getName();
        for (ModContainer mod : Loader.instance()
            .getActiveModList()) {
            if (mod.getOwnedPackages()
                .contains(pkg)) return mod.getModId();
        }
        return type.getSimpleName();
    }

    private static Map<String, IntArrayList> plainModelsFirst(Map<String, IntArrayList> variants) {
        Map<String, IntArrayList> ordered = new LinkedHashMap<>();
        for (String model : new String[] { ProjectorEnergyHatches.WIRED, ProjectorEnergyHatches.WIRELESS }) {
            if (variants.containsKey(model)) ordered.put(model, variants.get(model));
        }
        ordered.putAll(variants);
        return ordered;
    }

    private static Object kindKey(int id) {
        if (id == ProjectorPlan.CASING) return CASING;
        Flow flow = ProjectorEnergyHatches.flowOf(id);
        if (flow != null) return flow;
        HatchElement element = ProjectorMachines.kindOf(id);
        if (element != null) return element;
        IMetaTileEntity prototype = ProjectorMachines.prototype(id);
        return prototype == null ? Integer.valueOf(id) : prototype.getClass();
    }

    private String modelKey(int id) {
        return modelKeys.computeIfAbsent(id, this::resolveModel);
    }

    private String resolveModel(int id) {
        String energy = ProjectorEnergyHatches.modelOf(id);
        if (energy != null) return energy;
        String series = ProjectorMachines.seriesOf(id);
        if (series != null) return series;
        // A shared translation is not evidence that two distinct registrations are interchangeable.
        return Integer.toString(id);
    }

    private static int firstOf(Map<String, IntArrayList> variants) {
        return variants == null ? 0
            : variants.values()
                .iterator()
                .next()
                .getInt(0);
    }

    public static String tierName(int id) {
        return coloredTier(ProjectorMachines.tier(id));
    }

    public static String coloredTier(int tier) {
        return tier >= 0 && tier < GTValues.VN.length && tier < GTValues.TIER_COLORS.length
            ? GTUtility.getColoredTierNameFromTier((byte) tier)
            : "";
    }

    public static String variantName(int id) {
        ItemStack stack = ProjectorMachines.stackOf(id);
        if (stack == null) return "";
        String name = stack.getDisplayName();
        int tier = ProjectorMachines.tier(id);
        // A legacy display suffix can disagree with the registered voltage. The selector shows the real tier.
        if (ProjectorMachines.seriesOf(id) != null) name = TIER_SUFFIX.matcher(name)
            .replaceFirst("");
        if (tier >= 0 && tier < GTValues.VN.length) name = name.replace(GTValues.VN[tier], "");
        return SPACES.matcher(
            name.replace("()", "")
                .replace("（）", ""))
            .replaceAll(" ")
            .trim();
    }

    private int indexOf(int cell) {
        // The structure records editable cells in ascending order, independent of the current view.
        int low = 0, high = spotIndex.length - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            int candidate = ordered.slotCell(mid);
            if (candidate == cell) return spotIndex[mid];
            if (candidate < cell) low = mid + 1;
            else high = mid - 1;
        }
        return -1;
    }

    // The chosen list is usually tiny even when there are tens of thousands of possible positions.
    private int[] chosenSpots(ProjectorStructure current) {
        var choices = working.settings()
            .hatches();
        if (choices.isEmpty()) return new int[0];
        IntArrayList cells = new IntArrayList(choices.size());
        var positions = choices.keySet()
            .iterator();
        while (positions.hasNext()) {
            int cell = current.indexOf(positions.nextLong());
            if (current.slotAt(cell) != null) cells.add(cell);
        }
        return sorted(current, cells.toIntArray(), facing.get(), ClientConfig.projector.layerStart, null);
    }

    private int[] spots(ProjectorStructure current) {
        LayerStart start = ClientConfig.projector.layerStart;
        ExtendedFacing next = facing.get();
        if (current != ordered || next != placedFor || orderedFrom != start) {
            ordered = current;
            placedFor = next;
            orderedFrom = start;
            int[] cells = new int[current.slotCells()];
            for (int i = 0; i < cells.length; i++) cells[i] = current.slotCell(i);
            spotIndex = new int[cells.length];
            spots = sorted(current, cells, next, start, spotIndex);
        }
        return spots;
    }

    // Sort by layer, then by the remaining axes in Y, Z, X order.
    private static int[] sorted(ProjectorStructure current, int[] cells, ExtendedFacing facing, LayerStart start,
        int[] inverse) {
        if (cells.length < 2) return cells;
        int[] bounds = current.worldBounds(facing), local = new int[3], offset = new int[3];
        int second = start.axis == 1 ? 2 : 1, third = start.axis == 0 ? 2 : 0;
        int[] order = new int[cells.length];
        long[] keys = new long[cells.length];
        for (int i = 0; i < cells.length; i++) {
            int cell = cells[i];
            local[0] = current.a[cell];
            local[1] = current.b[cell];
            local[2] = current.c[cell];
            facing.getWorldOffset(local, offset);
            order[i] = i;
            keys[i] = ProjectorPlan
                .pack(layer(start, offset, bounds), offset[second] - bounds[second], offset[third] - bounds[third]);
        }
        LongArrays.radixSortIndirect(order, keys, false);
        for (int i = 0; i < order.length; i++) {
            if (inverse != null) inverse[order[i]] = i;
            order[i] = cells[order[i]];
        }
        return order;
    }

    private static int layer(LayerStart start, int[] offset, int[] bounds) {
        int axis = start.axis;
        return start.fromMax ? bounds[axis + 3] - offset[axis] + 1 : offset[axis] - bounds[axis] + 1;
    }

    private String place(ProjectorStructure current, int cell, String key) {
        if (cell < 0 || cell >= current.size) return "";
        ExtendedFacing side = facing.get();
        int[] bounds = current.worldBounds(side), offset = new int[3];
        side.getWorldOffset(new int[] { current.a[cell], current.b[cell], current.c[cell] }, offset);
        return StatCollector.translateToLocalFormatted(
            LANG + key,
            layer(ClientConfig.projector.layerStart, offset, bounds),
            placeWords(side.getDirection(), offset, bounds));
    }

    private static String placeWords(ForgeDirection front, int[] world, int[] bounds) {
        if (front.offsetY != 0) return StatCollector.translateToLocal(LANG + "place.center");
        double x = world[0] - (bounds[0] + bounds[3]) / 2.0, z = world[2] - (bounds[2] + bounds[5]) / 2.0;
        double depth = x * front.offsetX + z * front.offsetZ, side = x * front.offsetZ - z * front.offsetX;
        String depthWord = DEPTH[depth > 0.5 ? 2 : depth < -0.5 ? 0 : 1];
        String sideWord = SIDE[side > 0.5 ? 2 : side < -0.5 ? 0 : 1];
        String key = depthWord.isEmpty() ? sideWord.isEmpty() ? "center" : sideWord
            : sideWord.isEmpty() ? depthWord : depthWord + "_" + sideWord;
        return StatCollector.translateToLocal(LANG + "place." + key);
    }
}
