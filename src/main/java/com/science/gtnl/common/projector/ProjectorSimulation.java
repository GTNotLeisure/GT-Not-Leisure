package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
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

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.structurelib.StructureEvent.StructureElementVisitedEvent;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.constructable.ChannelDataAccessor;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.mojang.authlib.GameProfile;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.me.InterfaceNameControllerContext;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;
import com.science.gtnl.common.projector.ProjectorStructure.Problem;
import com.science.gtnl.mixins.early.gregtech.AccessorPositionedStructureError;
import com.science.gtnl.utils.enums.GTNLStructureChannels;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.structure.error.StructureError;
import gregtech.common.misc.GTStructureChannels;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

@EventBusSubscriber
public class ProjectorSimulation {

    public static final int CONTROLLER_X = 0, CONTROLLER_Y = 128, CONTROLLER_Z = 0, MAX_ROUNDS = 2000,
        STABLE_ROUNDS = 3, MAX_BLOCKS = 250_000, ROUND_BUDGET = 4096, LEAST_BUDGET = 500;
    public static final String CHANNEL_TAG = "channels";
    public static final int CLOCK_MASK = 63;
    public static final long SLOW_ROUND_NANOS = 15_000_000;
    private static final int NO_GOAL = -1;
    private static final GameProfile PROFILE = new GameProfile(
        UUID.nameUUIDFromBytes("gtnl_projector_simulation".getBytes()),
        "[GTNL Projector]");

    public enum Stage {
        SETUP,
        BUILD,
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
    public Actor actor;
    public IMetaTileEntity machine;
    public ItemStack trigger;
    public ProjectorItemSource source;
    public final Long2ObjectOpenHashMap<IStructureElement<Object>> elements = new Long2ObjectOpenHashMap<>();
    public final List<IStructureElement<Object>> spotElements = new ArrayList<>();
    public long[] spots = {};
    public final Map<IStructureElement<Object>, Integer> slotOfElement = new IdentityHashMap<>();
    public final Map<IStructureElement<Object>, Integer> choiceOfElement = new IdentityHashMap<>();
    private int elementBudget;
    private double nanosPerBlock = Double.MAX_VALUE;
    private boolean placingHatches;
    private final int[] offset = new int[3], relative = new int[3];
    private final Set<String> queried = new LinkedHashSet<>();
    private int stableRounds;
    private Stage stage = Stage.SETUP;
    private IGregTechTileEntity base;
    private ISurvivalBuildEnvironment environment;
    private ProjectorHatchProbe hatchProbe;
    private ProjectorChoiceProbe choiceProbe;
    private ProjectorPlanApplier applier;
    private int cursor, tierGoal = NO_GOAL, triedTier;
    private ProjectorStructure result;
    private static final Object LOCK = new Object();
    private static final int SHARED_RESULTS = 4;
    private static final Map<ProjectorPlan.Settings, ProjectorStructure> SHARED = Collections
        .synchronizedMap(new LinkedHashMap<>(8, 0.75f, true) {

            @Override
            protected boolean removeEldestEntry(Map.Entry<ProjectorPlan.Settings, ProjectorStructure> eldest) {
                return size() > SHARED_RESULTS;
            }
        });

    public ProjectorSimulation(ProjectorPlan.Settings settings, int elementBudget) {
        this.settings = settings;
        this.elementBudget = elementBudget;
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
        boolean updates = ProjectorMachineUpdates.pause();
        try {
            do {
                progress++;
                advance(deadline);
            } while (stage != Stage.DONE && System.nanoTime() < deadline);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        } finally {
            ProjectorMachineUpdates.resume(updates);
            nanos += System.nanoTime() - start;
            if (result != null) result.nanos = nanos;
        }
        return stage == Stage.DONE;
    }

    private void advance(long deadline) {
        switch (stage) {
            case SETUP -> setup();
            case BUILD -> buildRound();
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
            }
            default -> {}
        }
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
        finishBuild(Stage.COLLECT);
    }

    private void finishBuild(Stage next) {
        cursor = 0;
        spotElements.clear();
        spots = new long[elements.size()];
        for (Long2ObjectMap.Entry<IStructureElement<Object>> entry : elements.long2ObjectEntrySet()) {
            spots[spotElements.size()] = entry.getLongKey();
            spotElements.add(entry.getValue());
        }
        hatchProbe = new ProjectorHatchProbe(this);
        choiceProbe = new ProjectorChoiceProbe(this);
        applier = new ProjectorPlanApplier(this);
        stage = next;
    }

    private void setup() {
        world = new ProjectorSimulationWorld();
        actor = new Actor(world);
        canonical = ProjectorOrientation.canonical(ProjectorMachines.validFacings(settings.machine()));
        ItemStack controller = ProjectorMachines.stackOf(settings.machine());
        if (controller != null) place(controller, CONTROLLER_X, CONTROLLER_Y, CONTROLLER_Z);
        TileEntity tile = world.getTileEntity(CONTROLLER_X, CONTROLLER_Y, CONTROLLER_Z);
        if (!(tile instanceof IGregTechTileEntity controllerTile)
            || !(controllerTile.getMetaTileEntity() instanceof ISurvivalConstructable)) {
            failure = "gtnl.projector.failure.no_controller";
            finishBuild(Stage.COLLECT);
            return;
        }
        base = controllerTile;
        machine = controllerTile.getMetaTileEntity();
        base.setFrontFacing(canonical.getDirection());
        if (machine instanceof IAlignment alignment) alignment.setExtendedFacing(canonical);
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
        source = new ProjectorItemSource(settings.hatchTier());
        environment = ISurvivalBuildEnvironment.create(source, actor);
        world.consumeChanged();
        stage = Stage.BUILD;
    }

    // A placed hatch ends a round and takes the place of a casing, so only a round after a stuck one may place one.
    private void buildRound() {
        int placedBefore = world.placed, result;
        // Some machines raise a small budget to 500, which would cut a huge structure at a different block each time.
        int left = MAX_BLOCKS - placedBefore, budget = left - elementBudget < LEAST_BUDGET ? left : elementBudget;
        long began = System.nanoTime();
        allowHatches(placingHatches);
        boolean instrument = !StructureLibAPI.isInstrumentEnabled();
        if (instrument) StructureLibAPI.enableInstrument(this);
        try {
            result = ((ISurvivalConstructable) machine).survivalConstruct(trigger, budget, environment);
        } finally {
            if (instrument) StructureLibAPI.disableInstrument();
        }
        rounds++;
        weighRound(System.nanoTime() - began, world.placed - placedBefore);
        boolean complete = placingHatches && result == -1;
        // Blocks that break themselves after placement (portals without a frame) would otherwise loop forever.
        if (world.placed != placedBefore) stableRounds = 0;
        else if (placingHatches) stableRounds++;
        placingHatches = !placingHatches && world.placed == placedBefore;
        // Some machines add up the results of their pieces, so without hatches -1 can also mean one piece is stuck.
        boolean changed = world.consumeChanged();
        boolean building = (changed || !complete) && stableRounds < STABLE_ROUNDS;
        if (world.outOfHeight) limit = "height";
        else if (world.placed >= MAX_BLOCKS) limit = "size";
        else if (building && rounds >= MAX_ROUNDS) limit = "rounds";
        if (building && limit.isEmpty()) return;
        allowHatches(true);
        for (String channel : queried) {
            if (!channel.equals(GTStructureChannels.HATCH.get())
                && !channel.equals(GTNLStructureChannels.STRUCTURE_RENDER.get())
                && !channel.equals(StructureLibAPI.CHANNEL_SHOW_ERROR)) channels.add(channel);
        }
        finishBuild(Stage.FIND_SLOTS);
    }

    // Every round walks past all that stands already, so a slow one should spend as much time on placing.
    private void weighRound(long took, int placed) {
        if (placed <= 0) return;
        nanosPerBlock = Math.min(nanosPerBlock, (double) took / placed);
        if (took > SLOW_ROUND_NANOS && took > 2 * nanosPerBlock * placed && elementBudget < MAX_BLOCKS)
            elementBudget *= 2;
    }

    private void allowHatches(boolean allowed) {
        String channel = GTStructureChannels.HATCH.get();
        if (allowed) ChannelDataAccessor.setChannelData(trigger, channel, 1);
        else ChannelDataAccessor.unsetChannelData(trigger, channel);
    }

    @SubscribeEvent
    public static void visited(StructureElementVisitedEvent event) {
        if (!(event.getInstrumentIdentifier() instanceof ProjectorSimulation simulation)
            || event.getWorld() != simulation.world) return;
        // The machine's own structure check walks past the built structure; only placement visits belong to it.
        if (InterfaceNameControllerContext.current() == simulation.machine) return;
        @SuppressWarnings("unchecked")
        IStructureElement<Object> element = (IStructureElement<Object>) event.getElement();
        simulation.elements.put(ProjectorPlan.pack(event.getX(), event.getY(), event.getZ()), element);
    }

    private void check() {
        if (!(machine instanceof MTEMultiBlockBase)) {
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
            multiblock.checkMachine(base, multiblock.mInventory[1], found);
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
                    Collections.emptyList()));
        }
        for (StructureError error : found) {
            Problem problem = problemOf(error);
            if (!problems.contains(problem)) problems.add(problem);
        }
    }

    private Problem problemOf(StructureError error) {
        if (error instanceof AccessorPositionedStructureError wrong) {
            int x = wrong.gtnl$errorX(), y = wrong.gtnl$errorY(), z = wrong.gtnl$errorZ();
            long position = relativePosition(x, y, z);
            errorPositions.add(position);
            IStructureElement<Object> element = elements.get(ProjectorPlan.pack(x, y, z));
            return new Problem(null, position, element == null ? Collections.emptyList() : describe(element));
        }
        String line;
        try {
            line = error.getDisplayString();
        } catch (RuntimeException | LinkageError e) {
            line = error.getId()
                .name();
        }
        return new Problem(line, 0, Collections.emptyList());
    }

    // Some machines give their hatches the texture of the chosen casing only in this check.
    private void fullCheck() {
        stage = Stage.COLLECT;
        if (settings.hatches()
            .isEmpty()) return;
        MTEMultiBlockBase multiblock = (MTEMultiBlockBase) machine;
        try {
            multiblock.checkStructure(true, base);
        } catch (RuntimeException | LinkageError e) {
            ScienceNotLeisure.LOG.debug("Projector structure check of {} failed to finish", multiblock, e);
        }
    }

    public List<String> describe(IStructureElement<Object> element) {
        try {
            List<String> description = element.getDescription(machine);
            return description == null ? Collections.emptyList() : description;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    public Choice choiceFor(IStructureElement<Object> element) {
        Integer index = choiceOfElement.get(element);
        Choice choice = index == null ? null : choices.get(index);
        return choice == null || choice.channel() != null ? null : choice;
    }

    public void relative(int x, int y, int z, int[] out) {
        offset[0] = x - CONTROLLER_X;
        offset[1] = y - CONTROLLER_Y;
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
        if (world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile) tile.setFrontFacing(outward(x, y, z));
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

    private ForgeDirection outward(int x, int y, int z) {
        ForgeDirection vertical = ForgeDirection.UNKNOWN;
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            int nx = x + direction.offsetX, ny = y + direction.offsetY, nz = z + direction.offsetZ;
            if (!world.isAirBlock(nx, ny, nz) || elements.containsKey(ProjectorPlan.pack(nx, ny, nz))) continue;
            if (direction.offsetY == 0) return direction;
            if (vertical == ForgeDirection.UNKNOWN) vertical = direction;
        }
        return vertical == ForgeDirection.UNKNOWN ? canonical.getDirection() : vertical;
    }

    public boolean checks(IStructureElement<Object> element, int x, int y, int z) {
        try {
            return element.check(machine, world, x, y, z);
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
