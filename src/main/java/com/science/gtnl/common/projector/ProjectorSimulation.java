package com.science.gtnl.common.projector;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.collect.Table;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.mojang.authlib.GameProfile;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;
import com.science.gtnl.common.projector.ProjectorStructure.Problem;
import com.science.gtnl.mixins.early.gregtech.AccessorLangText;
import com.science.gtnl.mixins.early.gregtech.AccessorPositionedStructureError;
import com.science.gtnl.utils.enums.GTNLStructureChannels;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.GTMod;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.INEIPreviewModifier;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.TranslatableStructureError;
import gregtech.api.structure.error.TranslatableText;
import gregtech.common.misc.GTStructureChannels;
import gregtech.common.tileentities.machines.multi.nanochip.util.VacuumConveyorHatchMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

public class ProjectorSimulation {

    // The preview may finish larger structures even when the server will not admit them for construction.
    public static final int CONTROLLER_X = 0, CONTROLLER_Y = 128, CONTROLLER_Z = 0, MAX_ROUNDS = 2000,
        STABLE_ROUNDS = 3, MAX_BLOCKS = 2_500_000, PREVIEW_BLOCKS = 4_000_000, ROUND_BUDGET = 4096, LEAST_BUDGET = 500;
    public static final String TOO_BIG = "build", CUT_OFF = "size";
    public static final String CHANNEL_TAG = "channels";
    public static final int CLOCK_MASK = 63;
    private static final int NO_GOAL = -1;
    private static final Set<String> MISSING_HATCH_KEYS = Set
        .of("GT5U.gui.text.structure_error.missing_hatch", "GT5U.gui.text.structure_error.too_few_hatch");
    private static final String EXACT_HATCHES_KEY = "GT5U.gui.text.structure_error.not_match_hatch";
    private static final GameProfile PROFILE = new GameProfile(
        UUID.nameUUIDFromBytes("gtnl_projector_simulation".getBytes()),
        "[GTNL Projector]");

    public enum Stage {
        SETUP,
        RESUME,
        BUILD,
        MEASURE,
        FIND_SLOTS,
        FILL_SPOTS,
        SHOW_CASINGS,
        FIND_CHOICES,
        APPLY_CHOICES,
        APPLY_HATCHES,
        APPLY_CELLS,
        CHECK,
        FIT_TIER,
        FULL_CHECK,
        COLLECT,
        DONE
    }

    public final ProjectorPlan.Settings settings;
    public ExtendedFacing canonical = ExtendedFacing.DEFAULT;
    public ProjectorSimulationWorld world;
    public final List<HatchSlot> hatchSlots = new ArrayList<>();
    public final List<Choice> choices = new ArrayList<>();
    public final LongArrayList emptyCells = new LongArrayList();
    public final List<Problem> problems = new ArrayList<>();
    public final LongLinkedOpenHashSet errorPositions = new LongLinkedOpenHashSet();
    public boolean formed, checked;
    public final List<String> channels = new ArrayList<>();
    public String limit = "";
    public String failure = "";
    public int rounds;
    // Grows with every piece of work, so a caller can tell a long simulation from a stuck one.
    public int progress;
    public long nanos;
    public final int[] bounds = new int[6];
    public int controllerY = CONTROLLER_Y;
    public Actor actor;
    public IMetaTileEntity machine;
    public ItemStack trigger;
    public ProjectorItemSource source;
    public ProjectorWalk.Spots spots;
    public final BitSet airSpots = new BitSet();
    public final Reference2IntMap<IStructureElement<Object>> slotOfElement = new Reference2IntOpenHashMap<>();
    public final Reference2IntMap<IStructureElement<Object>> choiceOfElement = new Reference2IntOpenHashMap<>();
    private final int roundBlocks, maxBlocks;
    private boolean measured;
    private long roundNanos;
    private boolean placingHatches;
    private final int[] offset = new int[3], relative = new int[3];
    private final Set<String> queried = new LinkedHashSet<>();
    private int stableRounds;
    private Stage stage = Stage.SETUP;
    private IGregTechTileEntity base;
    private TileEntity controller;
    private IConstructable constructable;
    private ISurvivalBuildEnvironment environment;
    private ProjectorHatchProbe hatchProbe;
    private ProjectorChoiceProbe choiceProbe;
    private ProjectorPlanApplier applier;
    private List<Field> ownFields;
    private int cursor, tierGoal = NO_GOAL, triedTier;
    private ProjectorStructure result;
    private static final Object LOCK = new Object();

    private record Previous(ProjectorPlan.Settings settings, int maxBlocks, int controllerY, ProjectorWalk walk,
        Set<String> queried) {}

    private static Previous latest;
    // A new player goes through all crafting recipes, so the simulations take turns with one.
    private static Actor sharedActor;
    private static final Map<ProjectorPlan.Settings, ProjectorStructure> SHARED = Collections
        .synchronizedMap(new Results());

    public static class Results extends LinkedHashMap<ProjectorPlan.Settings, ProjectorStructure> {

        private static final int KEPT = 4, KEPT_BLOCKS = 1_500_000;

        public Results() {
            super(8, 0.75f, true);
        }

        @Override
        public ProjectorStructure put(ProjectorPlan.Settings key, ProjectorStructure value) {
            ProjectorStructure previous = super.put(key, value);
            int cells = 0;
            for (ProjectorStructure structure : values()) cells += structure.size + structure.emptyCells.length;
            var oldest = values().iterator();
            while (size() > KEPT || size() > 1 && cells > KEPT_BLOCKS) {
                ProjectorStructure evicted = oldest.next();
                cells -= evicted.size + evicted.emptyCells.length;
                oldest.remove();
            }
            return previous;
        }
    }

    public ProjectorSimulation(ProjectorPlan.Settings settings, int roundBlocks) {
        this(settings, roundBlocks, ProjectorBatches.limit());
    }

    public ProjectorSimulation(ProjectorPlan.Settings settings, int roundBlocks, int maxBlocks) {
        this.settings = settings;
        this.roundBlocks = roundBlocks;
        // One sentinel distinguishes an exactly full structure from a truncated one.
        this.maxBlocks = Math.min(maxBlocks, PREVIEW_BLOCKS) + 1;
    }

    public static ProjectorStructure run(ProjectorPlan.Settings settings) {
        ProjectorSimulation simulation = new ProjectorSimulation(settings, Integer.MAX_VALUE);
        while (!simulation.step(Long.MAX_VALUE / 4)) {}
        return simulation.result();
    }

    public ProjectorStructure result() {
        return result;
    }

    // GT and StructureLib code runs in here; the client and an integrated server must never run it at once.
    public boolean step(long budgetNanos) {
        synchronized (LOCK) {
            return stepLocked(budgetNanos);
        }
    }

    public static void locked(Runnable work) {
        synchronized (LOCK) {
            work.run();
        }
    }

    private boolean stepLocked(long budgetNanos) {
        long start = System.nanoTime();
        long deadline = start + budgetNanos;
        var updateManager = GTMod.proxy.getRunnableUpdateManager();
        boolean updates = updateManager.isCurrentThreadEnabled();
        updateManager.setCurrentThreadEnabled(false);
        try {
            if (actor != null) actor.setWorld(world);
            do {
                progress++;
                advance(deadline);
                // A full GT check cannot yield. Give large structures a fresh slice after probing choices.
                if (stage == Stage.CHECK && world.placed > roundBlocks) break;
                // A round cannot stop halfway, so one that would not fit waits for the next step.
            } while (stage != Stage.DONE && System.nanoTime() + (stage == Stage.BUILD ? roundNanos : 0) < deadline);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        } finally {
            updateManager.setCurrentThreadEnabled(updates);
            if (actor != null) actor.setWorld(null);
            nanos += System.nanoTime() - start;
            if (result != null) result.nanos = nanos;
        }
        return stage == Stage.DONE;
    }

    private void advance(long deadline) {
        switch (stage) {
            case SETUP -> setup();
            case RESUME -> then(Stage.BUILD, !world.walk.copyNext());
            case BUILD -> buildRound();
            case MEASURE -> {
                if (!fitHeight()) stage = Stage.BUILD;
            }
            case FIND_SLOTS -> then(Stage.FILL_SPOTS, hatchProbe.findSlots(deadline));
            case FILL_SPOTS -> then(Stage.SHOW_CASINGS, hatchProbe.fillHatchOnlySpots(deadline));
            case SHOW_CASINGS -> then(Stage.FIND_CHOICES, hatchProbe.replaceHatchesWithCasings(deadline));
            case FIND_CHOICES -> then(Stage.APPLY_CHOICES, choiceProbe.findChoices(deadline));
            case APPLY_CHOICES -> then(Stage.APPLY_HATCHES, applier.applyChoices(deadline));
            case APPLY_HATCHES -> then(Stage.APPLY_CELLS, applier.applyHatches(deadline));
            case APPLY_CELLS -> then(Stage.CHECK, applier.applyCellChoices(deadline));
            case CHECK -> check();
            case FIT_TIER -> fitTier();
            case FULL_CHECK -> fullCheck();
            case COLLECT -> {
                result = applier.collect(deadline);
                then(Stage.DONE, result != null);
                if (result != null) keepBuild();
            }
            default -> {}
        }
    }

    // Another hatch or block choice needs the same build, so the next simulation can start with this one's.
    private void keepBuild() {
        world.trackChanges(false);
        if (latest != null) latest.walk.forget();
        latest = (limit.isEmpty() || isTooBig()) && failure.isEmpty()
            ? new Previous(settings, maxBlocks, controllerY, world.walk, queried)
            : null;
        if (latest == null) world.walk.forget();
    }

    private boolean buildsLike(Previous other) {
        ProjectorPlan.Settings wanted = other.settings;
        return maxBlocks == other.maxBlocks && settings.machine() == wanted.machine()
            && settings.master() == wanted.master()
            && settings.hatchTier() == wanted.hatchTier()
            && settings.channels()
                .equals(wanted.channels());
    }

    private void then(Stage next, boolean finished) {
        if (finished) stage = next;
    }

    public boolean pass(int count, IntPredicate work, long deadline) {
        while (cursor < count) {
            boolean slow = work.test(cursor++);
            if ((slow || (cursor & CLOCK_MASK) == 0) && System.nanoTime() >= deadline) return false;
        }
        cursor = 0;
        return true;
    }

    // A finished result is only read from then on, so the client's result serves an integrated server too.
    public static void share(ProjectorStructure structure) {
        if (structure.failure.isEmpty()) SHARED.put(structure.settings, structure);
    }

    public static ProjectorStructure shared(ProjectorPlan.Settings settings) {
        return SHARED.get(settings);
    }

    public static void clearShared() {
        SHARED.clear();
        locked(() -> {
            if (latest != null) latest.walk.forget();
            latest = null;
            sharedActor = null;
        });
    }

    private void fail(Throwable error) {
        if (!failure.isEmpty()) {
            Arrays.fill(bounds, 0);
            result = new ProjectorStructure(this, 0);
            stage = Stage.DONE;
            return;
        }
        failure = error.getClass()
            .getSimpleName() + ": "
            + error.getMessage();
        ScienceNotLeisure.LOG.warn("Projector simulation of machine {} failed", settings.machine(), error);
        world.trackChanges(false);
        finishBuild(Stage.COLLECT);
    }

    private void finishBuild(Stage next) {
        cursor = 0;
        spots = world.walk.spots;
        world.walk.finishPieces();
        hatchProbe = new ProjectorHatchProbe(this);
        choiceProbe = new ProjectorChoiceProbe(this);
        applier = new ProjectorPlanApplier(this);
        stage = next;
    }

    public boolean isTooBig() {
        return limit.equals(TOO_BIG) || limit.equals(CUT_OFF);
    }

    private void setup() {
        Previous like = !measured && latest != null && buildsLike(latest) ? latest : null;
        if (like != null) controllerY = like.controllerY;
        measured |= like != null;
        world = new ProjectorSimulationWorld();
        if (sharedActor == null) sharedActor = new Actor(world);
        actor = sharedActor;
        actor.setWorld(world);
        canonical = ProjectorOrientation.canonical(ProjectorMachines.validFacings(settings.machine()));
        ItemStack stack = ProjectorMachines.stackOf(settings.machine());
        if (stack != null) place(stack, CONTROLLER_X, controllerY, CONTROLLER_Z);
        controller = world.getTileEntity(CONTROLLER_X, controllerY, CONTROLLER_Z);
        if (controller instanceof IGregTechTileEntity tile && tile.getMetaTileID() == settings.machine()
            && tile.getMetaTileEntity() instanceof IConstructable definition) {
            base = tile;
            machine = tile.getMetaTileEntity();
            constructable = definition;
            ProjectorBlocks.face(base, canonical);
        } else if (settings.machine() >= ProjectorContainers.FIRST_ID) {
            constructable = ProjectorContainers.bind(settings.machine(), controller, canonical);
            if (constructable != null) ProjectorContainers.face(controller, canonical, null);
        } else constructable = null;
        if (constructable == null) {
            failure = "gtnl.projector.failure.no_controller";
            finishBuild(Stage.COLLECT);
            return;
        }
        trigger = new ItemStack(StructureLibAPI.getDefaultHologramItem(), settings.master());
        trigger.setTagCompound(new NBTTagCompound());
        trigger.getTagCompound()
            .setTag(CHANNEL_TAG, new ProjectorChannelTrace(queried));
        for (Map.Entry<String, Integer> channel : settings.channels()
            .entrySet()) {
            if (channel.getValue() >= 1)
                ChannelDataAccessor.setChannelData(trigger, channel.getKey(), channel.getValue());
        }
        ChannelDataAccessor.setChannelData(trigger, GTNLStructureChannels.STRUCTURE_RENDER.get(), 1);
        queried.clear();
        if (machine instanceof INEIPreviewModifier modifier) modifier.onPreviewConstruct(trigger);
        source = new ProjectorItemSource(settings.hatchTier());
        environment = ISurvivalBuildEnvironment.create(source, actor);
        if (like != null) {
            world.walk.resume(like.walk);
            queried.addAll(like.queried);
        }
        world.consumeChanged();
        stage = Stage.RESUME;
    }

    public Object context() {
        return machine != null ? machine : controller;
    }

    private int construct(int budget) {
        if (constructable instanceof ISurvivalConstructable survival)
            return survival.survivalConstruct(trigger, budget, environment);
        // Older machines only describe the structure. Real placement still goes through the survival placer.
        constructable.construct(trigger, false);
        return -1;
    }

    // Most structures fit around the middle of the world. For the others, start again at a height that takes all.
    private boolean fitHeight() {
        if (measured) return false;
        measured = true;
        world.walk.beginMeasuring(controllerY);
        try {
            construct(maxBlocks);
        } finally {
            world.walk.finish();
        }
        int fitting = world.walk.fittingHeight(controllerY);
        if (fitting < 0 || fitting == controllerY) return false;
        controllerY = fitting;
        placingHatches = false;
        stableRounds = 0;
        stage = Stage.SETUP;
        return true;
    }

    // A placed hatch ends a round and takes the place of a casing, so only a round after a stuck one may place one.
    private void buildRound() {
        int placedBefore = world.placed, result;
        long began = System.nanoTime();
        allowHatches(placingHatches);
        world.walk.begin(roundBlocks, maxBlocks);
        try {
            result = construct(maxBlocks - placedBefore);
        } finally {
            world.walk.finish();
        }
        rounds++;
        roundNanos = System.nanoTime() - began;
        boolean unfinished = world.walk.isUnfinished(world.placed != placedBefore);
        if (world.outOfHeight && fitHeight()) return;
        // A structure with more than one round may be a big one, whose height takes a step of its own to find out.
        if (unfinished && !measured) stage = Stage.MEASURE;
        if (unfinished && rounds < MAX_ROUNDS && world.placed < maxBlocks && !world.outOfHeight) {
            if (world.placed == placedBefore) return;
            stableRounds = 0;
            placingHatches = false;
            return;
        }
        boolean complete = placingHatches && result == -1 && !unfinished;
        // Blocks that break themselves after placement (portals without a frame) would otherwise loop forever.
        if (world.placed != placedBefore) stableRounds = 0;
        else if (placingHatches) stableRounds++;
        placingHatches = !placingHatches && world.placed == placedBefore;
        // Some machines add up the results of their pieces, so without hatches -1 can also mean one piece is stuck.
        boolean changed = world.consumeChanged();
        boolean building = (changed || !complete) && stableRounds < STABLE_ROUNDS;
        if (world.outOfHeight) limit = "height";
        else if (world.placed >= maxBlocks) limit = CUT_OFF;
        else if (building && rounds >= MAX_ROUNDS) limit = "rounds";
        if (building && limit.isEmpty()) return;
        if (limit.isEmpty() && world.placed > ProjectorBatches.limit()) limit = TOO_BIG;
        allowHatches(true);
        for (String channel : queried) {
            if (!channel.equals(GTStructureChannels.HATCH.get())
                && !channel.equals(GTNLStructureChannels.STRUCTURE_RENDER.get())
                && !channel.equals(StructureLibAPI.CHANNEL_SHOW_ERROR)) channels.add(channel);
        }
        if (world.placed <= 1 && world.walk.spots.size() == 0) failure = "gtnl.projector.failure.no_controller";
        finishBuild(machine == null ? Stage.FIND_CHOICES : Stage.FIND_SLOTS);
    }

    private void allowHatches(boolean allowed) {
        String channel = GTStructureChannels.HATCH.get();
        if (allowed) ChannelDataAccessor.setChannelData(trigger, channel, 1);
        else ChannelDataAccessor.unsetChannelData(trigger, channel);
    }

    private void check() {
        if (!(machine instanceof MTEMultiBlockBase) || isTooBig()) {
            stage = Stage.COLLECT;
            return;
        }
        runCheck();
        boolean fit = !formed && settings.hatchTier() != ProjectorPlan.DEFAULT_HATCH_TIER;
        stage = fit ? Stage.FIT_TIER : Stage.FULL_CHECK;
    }

    private void fitTier() {
        int wanted = settings.hatchTier(), fallback = ProjectorPlan.DEFAULT_HATCH_TIER;
        if (tierGoal == NO_GOAL) {
            int before = problems.size();
            tryTier(fallback);
            if (problems.size() < before) {
                tierGoal = problems.size();
                triedTier = wanted;
            } else {
                tryTier(wanted);
                stage = Stage.FULL_CHECK;
            }
            return;
        }
        triedTier += triedTier > fallback ? -1 : 1;
        tryTier(triedTier);
        if (triedTier == fallback || problems.size() <= tierGoal) stage = Stage.FULL_CHECK;
    }

    private void tryTier(int tier) {
        if (hatchProbe.placeTier(tier)) runCheck();
    }

    private void runCheck() {
        MTEMultiBlockBase multiblock = (MTEMultiBlockBase) machine;
        List<StructureError> found = new ArrayList<>();
        problems.clear();
        errorPositions.clear();
        multiblock.clearHatches();
        checked = true;
        try {
            world.keepingBlocks(() -> multiblock.checkMachine(base, multiblock.mInventory[1], found));
            formed = found.isEmpty();
        } catch (RuntimeException | LinkageError e) {
            // A check may fail while it words an error, such as for a glass tier without a name.
            formed = false;
            ScienceNotLeisure.LOG.warn("Structure check of simulated machine {} threw", settings.machine(), e);
            problems.add(
                new Problem(
                    StatCollector.translateToLocalFormatted(
                        "gtnl.projector.gui.check_crashed",
                        e.getClass()
                            .getSimpleName()),
                    0,
                    Collections.emptyList(),
                    null,
                    0));
        }
        if (found.isEmpty()) return;
        Set<Problem> seen = new HashSet<>(problems);
        for (StructureError error : found) {
            Problem problem = problemOf(error);
            if (seen.add(problem)) problems.add(problem);
        }
    }

    private Problem problemOf(StructureError error) {
        if (error instanceof AccessorPositionedStructureError wrong) {
            int x = wrong.gtnl$errorX(), y = wrong.gtnl$errorY(), z = wrong.gtnl$errorZ();
            long position = relativePosition(x, y, z);
            errorPositions.add(position);
            IStructureElement<Object> element = spots.at(x, y, z);
            return new Problem(null, position, element == null ? Collections.emptyList() : describe(element), null, 0);
        }
        String line, hatch = null;
        int count = 0;
        try {
            line = error.getDisplayString();
            hatch = missingHatch(error);
            if (hatch != null) count = missingCount((TranslatableStructureError) error, hatch);
            if (count <= 0) hatch = null;
        } catch (RuntimeException | LinkageError e) {
            hatch = null;
            line = error.getId()
                .name();
        }
        return new Problem(line, 0, Collections.emptyList(), hatch, count);
    }

    private String missingHatch(StructureError error) {
        if (!(error instanceof TranslatableStructureError translatable)
            || !(translatable.message() instanceof AccessorLangText text)) return null;
        boolean exact = EXACT_HATCHES_KEY.equals(text.gtnl$key());
        if (!exact && !MISSING_HATCH_KEYS.contains(text.gtnl$key())) return null;
        TranslatableText[] args = text.gtnl$args();
        String name = args[exact ? 1 : 0].translate();
        // Several kinds joined into one have no name of their own.
        return name.startsWith("hatch_type_") ? null : name;
    }

    private int missingCount(TranslatableStructureError error, String name) {
        AccessorLangText text = (AccessorLangText) error.message();
        TranslatableText[] args = text.gtnl$args();
        if (EXACT_HATCHES_KEY.equals(text.gtnl$key()))
            return Integer.parseInt(args[0].translate()) - placedHatches(name);
        return args.length < 3 ? 1 : Integer.parseInt(args[1].translate()) - Integer.parseInt(args[2].translate());
    }

    private int placedHatches(String name) {
        int placed = 0;
        for (Object tile : world.loadedTileEntityList) {
            if (tile == base || !(tile instanceof IGregTechTileEntity hatch) || hatch.getMetaTileEntity() == null)
                continue;
            HatchElement kind = ProjectorMachines.kindOf(hatch.getMetaTileID());
            if (kind != null && name.equals(kind.getDisplayName()) || name.equals(
                ProjectorMachines.stackOf(hatch.getMetaTileID())
                    .getDisplayName()))
                placed++;
        }
        return placed;
    }

    // Some machines give their hatches the texture of the chosen casing only in this check.
    private void fullCheck() {
        stage = Stage.COLLECT;
        if (machine instanceof INEIPreviewModifier modifier) modifier.onPreviewStructureComplete(trigger);
        if (settings.hatches()
            .isEmpty()) return;
        MTEMultiBlockBase multiblock = (MTEMultiBlockBase) machine;
        try {
            multiblock.checkStructure(true, base);
        } catch (RuntimeException | LinkageError e) {
            ScienceNotLeisure.LOG.debug("Projector structure check of {} failed to finish", multiblock, e);
        }
    }

    /**
     * Makes the machine forget all hatches. Many machines keep some in fields of their own, which GT leaves alone, and
     * then refuse others or stop to ask for them.
     */
    public void clearHatches() {
        if (!(machine instanceof MTEMultiBlockBase multiblock)) return;
        multiblock.clearHatches();
        if (ownFields == null) ownFields = ownFields(machine.getClass());
        for (Field field : ownFields) {
            try {
                Object value = field.get(machine);
                if (value instanceof MTEHatch) field.set(machine, null);
                else dropHatches(value);
            } catch (IllegalAccessException | RuntimeException ignored) {
                // A list that cannot change holds no hatch that was only tried out.
            }
        }
    }

    private static List<Field> ownFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (; type != null && type != MTEMultiBlockBase.class; type = type.getSuperclass()) {
            for (Field field : readableFields(type)) {
                Class<?> kind = field.getType();
                boolean single = MTEHatch.class.isAssignableFrom(kind) && !Modifier.isFinal(field.getModifiers());
                boolean many = Collection.class.isAssignableFrom(kind) || Map.class.isAssignableFrom(kind)
                    || Table.class.isAssignableFrom(kind)
                    || kind == VacuumConveyorHatchMap.class;
                if (Modifier.isStatic(field.getModifiers()) || !single && !many) continue;
                field.setAccessible(true);
                fields.add(field);
            }
        }
        return fields;
    }

    // A field of a client class keeps a dedicated server from reading any field next to it. The client then leaves the
    // same ones out, as both sides have to find the same hatches.
    private static Field[] readableFields(Class<?> type) {
        Field[] none = {};
        try {
            Field[] fields = type.getDeclaredFields();
            for (Field field : fields) {
                if (isClientOnly(field)) continue;
                for (Class<?> kind = field.getType(); kind != null; kind = kind.getSuperclass())
                    if (isClientOnly(kind)) return none;
            }
            return fields;
        } catch (LinkageError e) {
            return none;
        }
    }

    private static boolean isClientOnly(AnnotatedElement element) {
        SideOnly only = element.getAnnotation(SideOnly.class);
        return only != null && only.value() == Side.CLIENT;
    }

    private static void dropHatches(Object kept) {
        if (kept instanceof Collection<?>all) {
            all.removeIf(one -> one instanceof MTEHatch);
            all.forEach(ProjectorSimulation::dropHatches);
        } else if (kept instanceof Map<?, ?>map) dropHatches(map.values());
        else if (kept instanceof Table<?, ?, ?>table) dropHatches(table.values());
        else if (kept instanceof VacuumConveyorHatchMap<?>conveyors) conveyors.clear();
    }

    public List<String> describe(IStructureElement<Object> element) {
        try {
            List<String> description = element.getDescription(context());
            return description == null ? Collections.emptyList() : description;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    public Choice choiceFor(IStructureElement<Object> element) {
        int index = choiceOfElement.getOrDefault(element, -1);
        Choice choice = index < 0 ? null : choices.get(index);
        return choice == null || choice.channel() != null ? null : choice;
    }

    public void relative(int x, int y, int z, int[] out) {
        offset[0] = x - CONTROLLER_X;
        offset[1] = y - controllerY;
        offset[2] = z - CONTROLLER_Z;
        canonical.getOffsetABC(offset, out);
    }

    public long relativePosition(int x, int y, int z) {
        relative(x, y, z, relative);
        return ProjectorPlan.pack(relative[0], relative[1], relative[2]);
    }

    public ItemStack itemOf(Block block, int meta, int x, int y, int z) {
        // Block.getPickBlock calls the client-only getItem, so both sides use the block item instead.
        Item item = Item.getItemFromBlock(block);
        if (item == null) return null;
        return new ItemStack(item, 1, ProjectorStructure.damageOf(world, block, meta, x, y, z));
    }

    public void placeMachine(int id, int x, int y, int z) {
        ItemStack stack = ProjectorMachines.stackOf(id);
        if (stack == null || !place(stack, x, y, z)) return;
        if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile)
            tile.setFrontFacing(outward(tile, x, y, z));
    }

    public boolean place(ItemStack stack, int x, int y, int z) {
        if (!(stack.getItem() instanceof ItemBlock itemBlock)) return false;
        return itemBlock.placeBlockAt(
            stack.copy(),
            actor,
            world,
            x,
            y,
            z,
            ForgeDirection.UP.ordinal(),
            0.5f,
            0.5f,
            0.5f,
            itemBlock.getMetadata(stack.getItemDamage()));
    }

    private ForgeDirection outward(IGregTechTileEntity tile, int x, int y, int z) {
        int allowed = hatchProbe.allowedFaces(x, y, z);
        ForgeDirection vertical = null, fallback = null;
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            if ((direction.flag & allowed) == 0 || !tile.isValidFacing(direction)) continue;
            if (fallback == null || direction == canonical.getDirection()) fallback = direction;
            int nx = x + direction.offsetX, ny = y + direction.offsetY, nz = z + direction.offsetZ;
            if (!world.isAirBlock(nx, ny, nz) || spots.at(nx, ny, nz) != null) continue;
            if (direction.offsetY == 0) return direction;
            if (vertical == null) vertical = direction;
        }
        if (vertical != null) return vertical;
        return fallback != null ? fallback : tile.getFrontFacing();
    }

    public boolean checks(IStructureElement<Object> element, int x, int y, int z) {
        try {
            return element.check(context(), world, x, y, z);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static class Actor extends EntityPlayer {

        public Actor(World world) {
            super(world, PROFILE);
        }

        @Override
        public void addChatMessage(IChatComponent message) {}

        @Override
        public void addChatComponentMessage(IChatComponent message) {}

        @Override
        public boolean canCommandSenderUseCommand(int level, String command) {
            return false;
        }

        @Override
        public ChunkCoordinates getPlayerCoordinates() {
            return new ChunkCoordinates(0, 0, 0);
        }
    }
}
