package com.science.gtnl.common.machine.multiblock.sigma;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.utils.Vec3d;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Generator;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Kind;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Puzzle;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Route;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Settings;
import com.science.gtnl.config.DebugConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public class SigmaCalibration {

    public static final String KEY = "gtnl.machine.sigma_bec_fabry_perot_resonator.";
    public static final int LIMIT = 8;
    private static final Kind[] KINDS = Kind.values();
    private final List<Generator> sources = new ArrayList<>();
    private final List<Generator> view = Collections.unmodifiableList(sources);
    private long seed;
    private Settings settings = new Settings(0, -1, -1, false);
    private int attempts;
    private Launch launch = Launch.NONE;
    private final Deque<Change> undo = new ArrayDeque<>();
    private final Deque<Change> redo = new ArrayDeque<>();
    private UUID editor;

    private record Launch(long tick, int number) {

        private static final Launch NONE = new Launch(-1, 0);

        private static Launch read(NBTTagCompound tag, String timeKey, String numberKey) {
            if (!tag.hasKey(timeKey) || tag.getLong(timeKey) < 0) return NONE;
            return new Launch(tag.getLong(timeKey), Math.max(1, tag.getInteger(numberKey)));
        }
    }

    private record Layout(List<Generator> sources, Launch launch) {}

    private record Change(int index, Generator before, Generator after, Layout original, Launch previousLaunch) {}

    private Layout suspended;

    public boolean hasReference() {
        return suspended != null;
    }

    public static boolean canDebug(EntityPlayer player) {
        return DebugConfig.enableDebugMode || player.capabilities.isCreativeMode;
    }

    private Puzzle puzzle;
    private Route route;
    private long lastEdit = Long.MIN_VALUE;

    private int revision;

    public enum Action {
        STOCK,
        PLACE,
        MOVE,
        ROTATE,
        STRENGTH,
        RADIUS,
        REMOVE,
        POSITION,
        ANGLE,
        TRANSLATE,
        LAUNCH,
        UNDO,
        REDO,
        CLEAR,
        REFRESH,
        REFERENCE,
        RESTOCK
    }

    public record Edit(Action action, int index, int axis, int value, int revision, int y, int z) {

        public Edit(Action action, int index, int axis, int value, int revision) {
            this(action, index, axis, value, revision, 0, 0);
        }
    }

    public Settings settings() {
        return settings;
    }

    public long launchedAt() {
        return launch.tick();
    }

    public int attempts() {
        return attempts;
    }

    public int nextAttempt() {
        return attempts == Integer.MAX_VALUE ? attempts : attempts + 1;
    }

    public Route applied() {
        return launch.tick() < 0 ? Route.BASE : route();
    }

    public int revision() {
        return revision;
    }

    public List<Generator> sources() {
        return view;
    }

    public Puzzle puzzle() {
        if (puzzle == null) puzzle = MagneticTrack.generate(seed, settings);
        return puzzle;
    }

    public Route route() {
        if (route == null) {
            int number = launch.tick() < 0 ? nextAttempt() : launch.number();
            route = MagneticTrack.trace(puzzle(), sources)
                .forAttempt(number);
        }
        return route;
    }

    public static Vec3d origin(IGregTechTileEntity tile, ExtendedFacing facing) {
        return new Vec3d(tile.getXCoord() + 0.5, tile.getYCoord() + 0.5, tile.getZCoord() + 0.5)
            .add(
                Vec3d.of(facing.getRelativeUpInWorld())
                    .scale(SigmaStructure.UP))
            .add(
                Vec3d.of(facing.getRelativeBackInWorld())
                    .scale(SigmaStructure.BACK));
    }

    private static Vec3d local(Vec3d v, ExtendedFacing facing) {
        return new Vec3d(
            v.dot(Vec3d.of(facing.getRelativeRightInWorld())),
            v.dot(Vec3d.of(facing.getRelativeUpInWorld())),
            v.dot(Vec3d.of(facing.getRelativeBackInWorld())));
    }

    public boolean touchesNoise(EntityPlayer player, IGregTechTileEntity tile, ExtendedFacing facing) {
        Vec3d eye = local(
            Vec3d.eye(player)
                .subtract(origin(tile, facing)),
            facing);
        Vec3d ray = local(Vec3d.look(player), facing).scale(52);
        return puzzle().obstruction(eye, ray) <= 1;
    }

    public static Vec3d eye(EntityPlayer player, IGregTechTileEntity tile, ExtendedFacing facing) {
        return local(
            Vec3d.eye(player)
                .subtract(origin(tile, facing)),
            facing);
    }

    public boolean visible(Vec3d eye, Vec3d point) {
        return puzzle().obstruction(eye, point.subtract(eye)) > 1;
    }

    public boolean edit(EntityPlayerMP player, IGregTechTileEntity tile, ExtendedFacing facing, Edit edit) {
        long tick = player.worldObj.getTotalWorldTime();
        Vec3d eye = eye(player, tile, facing);
        if (!MagneticTrack.inside(eye) || tick == lastEdit || edit.revision() != revision) return false;
        int index = edit.index();
        if (index < 0 || edit.axis() < 0 || edit.axis() > 2) return false;
        lastEdit = tick;
        if (edit.action() == Action.LAUNCH) {
            // A successful, unchanged layout replays its flight without repricing it.
            if (applied().score() == 0) {
                attempts = nextAttempt();
                launch = new Launch(tick, attempts);
            } else {
                launch = new Launch(tick, launch.number());
            }
            revision++;
            return true;
        }
        if (edit.action() == Action.REFERENCE) {
            if (!canDebug(player) || suspended != null) return false;
            Layout original = new Layout(List.copyOf(sources), launch);
            replace(original, false);
            remember(player, new Change(-1, null, null, original, original.launch()));
        } else if (edit.action() == Action.UNDO || edit.action() == Action.REDO) {
            boolean back = edit.action() == Action.UNDO;
            Deque<Change> from = back ? undo : redo;
            if (from.isEmpty() || !player.getUniqueID()
                .equals(editor)) {
                if (!back || suspended == null) return false;
                Layout original = suspended;
                clearHistory();
                editor = player.getUniqueID();
                replace(original, true);
                redo.push(new Change(-1, null, null, original, original.launch()));
            } else {
                Change change = from.peek();
                if (change.original() != null) {
                    if (!back && !canDebug(player)) return false;
                    replace(change.original(), back);
                } else {
                    if (!apply(
                        player,
                        change.index(),
                        back ? change.before() : change.after(),
                        back ? change.after() : change.before())) return false;
                    launch = back ? change.previousLaunch() : Launch.NONE;
                }
                (back ? redo : undo).push(from.pop());
            }
        } else {
            Generator before = null;
            Generator after;
            if (edit.action() == Action.PLACE) {
                if (suspended != null || index >= KINDS.length || sources.size() >= LIMIT) return false;
                Vec3d feet = local(
                    new Vec3d(player.posX, player.boundingBox.minY, player.posZ).subtract(origin(tile, facing)),
                    facing);
                Vec3d position = new Vec3d(round(feet.x()), round(feet.y()), round(feet.z()));
                if (!validPosition(eye, position, -1)) return false;
                after = new Generator(KINDS[index], position, Vec3d.ZERO, 0.2, 4, !player.capabilities.isCreativeMode);
                index = sources.size();
            } else {
                if (index >= sources.size()) return false;
                before = sources.get(index);
                if (!visible(eye, before.center())) return false;
                after = switch (edit.action()) {
                    case REMOVE -> null;
                    case TRANSLATE -> new Generator(
                        before.kind(),
                        new Vec3d(edit.value() / 1000.0, edit.y() / 1000.0, edit.z() / 1000.0),
                        before.angles(),
                        before.strength(),
                        before.radius(),
                        before.paid());
                    default -> transform(before, edit.action(), edit.axis(), edit.value());
                };
                if (before.equals(after) || after != null && !validPosition(eye, after.center(), index)) return false;
            }
            if (!apply(player, index, after, before)) return false;
            remember(player, new Change(index, before, after, null, launch));
            launch = Launch.NONE;
        }
        revision++;
        route = null;
        return true;
    }

    // Keep paid sources separate from temporary debug sources, even across a save or a block drop.
    private void replace(Layout original, boolean restore) {
        suspended = restore ? null : original;
        sources.clear();
        sources.addAll(restore ? original.sources() : puzzle().reference());
        launch = restore ? original.launch() : Launch.NONE;
    }

    private void remember(EntityPlayerMP player, Change change) {
        if (!player.getUniqueID()
            .equals(editor)) clearHistory();
        editor = player.getUniqueID();
        if (undo.size() >= 64) undo.removeLast();
        undo.push(change);
        redo.clear();
    }

    private boolean apply(EntityPlayerMP player, int index, Generator after, Generator before) {
        if (before == null) {
            if (after.paid() == player.capabilities.isCreativeMode) return false;
            if (after.paid() && !new SigmaSupply(player).pay(after.kind())) return false;
            sources.add(index, after);
        } else if (after == null) {
            sources.remove(index);
            if (before.paid()) SigmaSupply.materials(before.kind())
                .forEach(stack -> SigmaSupply.give(player, stack));
        } else {
            sources.set(index, after);
        }
        return true;
    }

    private void clearHistory() {
        undo.clear();
        redo.clear();
        editor = null;
    }

    public boolean validPosition(Vec3d eye, Vec3d position, int except) {
        if (!MagneticTrack.inside(position) || !visible(eye, position)) return false;
        for (int i = 0; i < sources.size(); i++) {
            if (i != except && sources.get(i)
                .center()
                .distanceToSqr(position) < 0.25) return false;
        }
        return true;
    }

    private static final Vec3d[] AXES = { new Vec3d(1, 0, 0), new Vec3d(0, 1, 0), new Vec3d(0, 0, 1) };

    public static Vec3d axis(int axis) {
        return AXES[axis];
    }

    public static double component(Vec3d v, int axis) {
        return axis == 0 ? v.x() : axis == 1 ? v.y() : v.z();
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private static Vec3d with(Vec3d vector, int axis, double value) {
        return new Vec3d(
            axis == 0 ? value : vector.x(),
            axis == 1 ? value : vector.y(),
            axis == 2 ? value : vector.z());
    }

    public static Generator transform(Generator g, Action action, int axis, int value) {
        Vec3d position = g.center(), angles = g.angles();
        double strength = g.strength(), radius = g.radius();
        double units = value / 1000.0;
        switch (action) {
            case MOVE -> position = with(position, axis, round(component(position, axis) + units));
            case POSITION -> position = with(position, axis, units);
            case ROTATE -> angles = g.rotated(axis, units);
            case ANGLE -> angles = with(angles, axis, Math.max(-180, Math.min(180, units)));
            case STRENGTH -> strength = Math.max(-4.5, Math.min(4.5, units));
            case RADIUS -> {
                if (g.kind() == Kind.WIRE) return g;
                radius = Math.max(0.8, Math.min(6, units));
            }
            default -> {
                return g;
            }
        }
        return new Generator(g.kind(), position, angles, strength, radius, g.paid());
    }

    public int difficulty() {
        return settings.level();
    }

    public void refresh(Random random, Settings next, Consumer<ItemStack> output) {
        if (next != null) {
            attempts = 0;
            settings = next;
            seed = random.nextLong();
            puzzle = null;
        }
        List<Generator> previous = suspended == null ? List.copyOf(sources) : suspended.sources();
        suspended = null;
        sources.clear();
        clearHistory();
        launch = Launch.NONE;
        revision++;
        route = null;
        for (Generator g : previous) {
            if (g.paid()) SigmaSupply.materials(g.kind())
                .forEach(output);
        }
    }

    public NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("seed", seed);
        tag.setInteger("revision", revision);
        tag.setInteger("difficulty", difficulty());
        tag.setInteger("target", settings.target());
        tag.setInteger("rings", settings.rings());
        tag.setInteger("walls", settings.walls());
        tag.setBoolean("flexible", settings.flexible());
        tag.setLong("launchedAt", launch.tick());
        tag.setInteger("launchNumber", launch.number());
        tag.setInteger("attempts", attempts);
        tag.setTag("generators", saveSources(sources));
        if (suspended != null) {
            tag.setTag("reserved", saveSources(suspended.sources()));
            tag.setLong(
                "reservedLaunch",
                suspended.launch()
                    .tick());
            tag.setInteger(
                "reservedNumber",
                suspended.launch()
                    .number());
        }
        return tag;
    }

    private static NBTTagList saveSources(List<Generator> sources) {
        NBTTagList list = new NBTTagList();
        for (Generator g : sources) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(
                "kind",
                g.kind()
                    .ordinal());
            entry.setDouble(
                "rx",
                g.angles()
                    .x());
            entry.setDouble(
                "ry",
                g.angles()
                    .y());
            entry.setDouble(
                "rz",
                g.angles()
                    .z());
            entry.setDouble("strength", g.strength());
            entry.setDouble("radius", g.radius());
            entry.setBoolean("paid", g.paid());
            entry.setDouble(
                "x",
                g.center()
                    .x());
            entry.setDouble(
                "y",
                g.center()
                    .y());
            entry.setDouble(
                "z",
                g.center()
                    .z());
            list.appendTag(entry);
        }
        return list;
    }

    public void load(NBTTagCompound tag) {
        seed = tag.getLong("seed");
        revision = tag.getInteger("revision");
        settings = tag.hasKey("target")
            ? new Settings(
                Math.max(0, Math.min(100, tag.getInteger("target"))),
                Math.max(-1, Math.min(2, tag.getInteger("rings"))),
                Math.max(-1, Math.min(5, tag.getInteger("walls"))),
                tag.getBoolean("flexible"))
            : new Settings(Math.max(0, Math.min(5, tag.getInteger("difficulty"))) * 20, -1, -1, false);
        launch = Launch.read(tag, "launchedAt", "launchNumber");
        attempts = Math.max(launch.number(), tag.getInteger("attempts"));
        clearHistory();
        sources.clear();
        sources.addAll(readSources(tag.getTagList("generators", 10)));
        suspended = tag.hasKey("reserved")
            ? new Layout(
                readSources(tag.getTagList("reserved", 10)),
                Launch.read(tag, "reservedLaunch", "reservedNumber"))
            : null;
        if (suspended != null) attempts = Math.max(
            attempts,
            suspended.launch()
                .number());
        puzzle = null;
        route = null;
    }

    private static List<Generator> readSources(NBTTagList list) {
        List<Generator> sources = new ArrayList<>();
        for (int i = 0; i < Math.min(list.tagCount(), LIMIT); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            Vec3d center = new Vec3d(entry.getDouble("x"), entry.getDouble("y"), entry.getDouble("z"));
            int kind = entry.getInteger("kind");
            Vec3d angles = new Vec3d(entry.getDouble("rx"), entry.getDouble("ry"), entry.getDouble("rz"));
            double radius = entry.getDouble("radius"), strength = entry.getDouble("strength");
            if (kind < 0 || kind >= KINDS.length
                || !angles.finite()
                || !(radius >= 0.8 && radius <= 6)
                || !(Math.abs(strength) <= 4.5)
                || !MagneticTrack.inside(center)) continue;
            sources.add(new Generator(KINDS[kind], center, angles, strength, radius, entry.getBoolean("paid")));
        }
        return List.copyOf(sources);
    }
}
