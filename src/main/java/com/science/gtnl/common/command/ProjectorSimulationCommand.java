package com.science.gtnl.common.command;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import net.minecraft.block.Block;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorSimulation;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.HatchSlot;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public class ProjectorSimulationCommand extends CommandBase {

    public static final String PROBE_ENVIRONMENT = "GTNL_PROJECTOR_PROBE", REPORT = "projector-probe",
        TIER_REPORT = "projector-tiers", TIERS = "tiers", SLICES = "slices";
    public static final int MAX_LISTED_CELLS = 3;

    private record Row(int id, String name, ProjectorStructure structure) {}

    @Override
    public String getCommandName() {
        return "gtnl_projector_sim";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/gtnl_projector_sim <machine id|all> [hatch tier] | /gtnl_projector_sim tiers <machine id|all>"
            + " | /gtnl_projector_sim slices";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length < 1) throw new WrongUsageException(getCommandUsage(sender));
        if (TIERS.equals(args[0])) {
            if (args.length < 2) throw new WrongUsageException(getCommandUsage(sender));
            sender.addChatMessage(
                new ChatComponentText(
                    "all".equals(args[1]) ? checkAllTiers() : tierLine(tierProblems(parseInt(sender, args[1])))));
            return;
        }
        if (SLICES.equals(args[0])) {
            sender.addChatMessage(new ChatComponentText(checkSlices()));
            return;
        }
        int tier = args.length > 1 ? parseIntBounded(sender, args[1], 0, ProjectorPlan.MAX_HATCH_TIER)
            : ProjectorPlan.DEFAULT_HATCH_TIER;
        if ("all".equals(args[0])) {
            sender.addChatMessage(new ChatComponentText(runAll(tier)));
            return;
        }
        int id = parseInt(sender, args[0]);
        if (!ProjectorMachines.isSupported(id)) {
            sender.addChatMessage(new ChatComponentText("machine " + id + " has no structure definition"));
            return;
        }
        String line = describe(simulate(id, tier));
        ScienceNotLeisure.LOG.info("[projector-probe] {}", line);
        sender.addChatMessage(new ChatComponentText(line));
    }

    public static void scheduleProbe() {
        if (System.getenv(PROBE_ENVIRONMENT) == null) return;
        FMLCommonHandler.instance()
            .bus()
            .register(new Probe());
    }

    public static class Probe {

        private boolean done;

        @SubscribeEvent
        public void onServerTick(TickEvent.ServerTickEvent event) {
            if (done || event.phase != TickEvent.Phase.END) return;
            done = true;
            String mode = System.getenv(PROBE_ENVIRONMENT);
            String result = TIERS.equals(mode) ? checkAllTiers()
                : SLICES.equals(mode) ? checkSlices() : runAll(ProjectorPlan.DEFAULT_HATCH_TIER);
            ScienceNotLeisure.LOG.info("[projector-probe] {}", result);
            MinecraftServer.getServer()
                .initiateShutdown();
        }
    }

    private static Row simulate(int id, int tier) {
        ProjectorPlan plan = new ProjectorPlan();
        plan.selectMachine(id);
        plan.hatchTier = tier;
        return new Row(
            id,
            ProjectorMachines.stackOf(id)
                .getDisplayName(),
            ProjectorSimulation.run(plan.settings()));
    }

    private static String runAll(int tier) {
        List<Row> rows = new ArrayList<>();
        long start = System.nanoTime();
        for (int id : ProjectorMachines.supported()) rows.add(simulate(id, tier));
        long total = System.nanoTime() - start;
        int failures = 0, slots = 0, empty = 0;
        for (Row row : rows) {
            if (!row.structure().failure.isEmpty()) failures++;
            if (!row.structure().hatchSlots.isEmpty()) slots++;
            if (row.structure().emptyCells.length > 0) empty++;
        }
        String summary = String.format(
            Locale.ROOT,
            "simulated %d machines in %.1f s: failures %d, with hatch slots %d, with empty cells %d",
            rows.size(),
            total / 1e9,
            failures,
            slots,
            empty);
        File file = MinecraftServer.getServer()
            .getFile(REPORT + ".tsv");
        rows.sort(Comparator.comparingInt(Row::id));
        try (PrintWriter writer = new PrintWriter(file, StandardCharsets.UTF_8.name())) {
            writer.println(summary);
            for (Row row : rows) writer.println(describe(row));
        } catch (IOException e) {
            ScienceNotLeisure.LOG.error("[projector-probe] cannot write {}", file, e);
        }
        return summary + " -> " + file.getAbsolutePath();
    }

    private static String checkSlices() {
        List<Integer> different = new ArrayList<>();
        int machines = 0;
        for (int id : ProjectorMachines.supported()) {
            machines++;
            ProjectorPlan plan = new ProjectorPlan();
            plan.selectMachine(id);
            ProjectorStructure whole = ProjectorSimulation.run(plan.settings());
            ProjectorSimulation sliced = new ProjectorSimulation(plan.settings(), Integer.MAX_VALUE);
            while (!sliced.step(1)) {}
            ProjectorStructure result = sliced.result();
            if (signature(whole) != signature(result) || whole.formed != result.formed
                || !whole.failure.equals(result.failure)) different.add(id);
        }
        return "compared " + machines + " machines, different when sliced: " + different;
    }

    private static String tierLine(List<String> problems) {
        return problems.isEmpty() ? "ok" : String.join("; ", problems);
    }

    private static String checkAllTiers() {
        long start = System.nanoTime();
        int machines = 0, problems = 0;
        File file = MinecraftServer.getServer()
            .getFile(TIER_REPORT + ".tsv");
        try (PrintWriter writer = new PrintWriter(file, StandardCharsets.UTF_8.name())) {
            for (int id : ProjectorMachines.supported()) {
                machines++;
                List<String> found = tierProblems(id);
                if (found.isEmpty()) continue;
                problems++;
                writer.println(
                    id + "\t"
                        + ProjectorMachines.stackOf(id)
                            .getDisplayName()
                        + "\t"
                        + String.join("\t", found));
            }
        } catch (IOException e) {
            ScienceNotLeisure.LOG.error("[projector-probe] cannot write {}", file, e);
        }
        return String.format(
            Locale.ROOT,
            "checked tiers of %d machines in %.1f s: %d with problems -> %s",
            machines,
            (System.nanoTime() - start) / 1e9,
            problems,
            file.getAbsolutePath());
    }

    private static List<String> tierProblems(int id) {
        List<String> problems = new ArrayList<>();
        if (!ProjectorMachines.isSupported(id)) {
            problems.add("machine " + id + " has no structure definition");
            return problems;
        }
        ProjectorPlan plan = new ProjectorPlan();
        plan.selectMachine(id);
        ProjectorStructure base = ProjectorSimulation.run(plan.settings());
        if (!base.failure.isEmpty()) {
            problems.add("simulation failed: " + base.failure);
            return problems;
        }
        Map<String, TreeSet<Integer>> tiers = new TreeMap<>();
        for (Choice choice : base.choices) {
            if (choice.channel() == null) continue;
            TreeSet<Integer> values = tiers.computeIfAbsent(choice.channel(), k -> new TreeSet<>());
            for (int tier : choice.tiers()) values.add(tier);
        }
        for (Map.Entry<String, TreeSet<Integer>> channel : tiers.entrySet()) {
            for (int tier : channel.getValue()) {
                ProjectorPlan tiered = plan.copy();
                tiered.setChannel(channel.getKey(), tier);
                String problem = compare(base, ProjectorSimulation.run(tiered.settings()));
                if (problem != null) problems.add(channel.getKey() + "=" + tier + ": " + problem);
            }
        }
        return problems;
    }

    private static String compare(ProjectorStructure base, ProjectorStructure tiered) {
        if (!tiered.failure.isEmpty()) return "simulation failed: " + tiered.failure;
        int outside = 0, rejected = 0;
        List<String> examples = new ArrayList<>();
        for (int cell = 0; cell < tiered.size; cell++) {
            if (tiered.machines[cell] > 0 || tiered.items[cell] == null) continue;
            int at = base.indexOf(tiered.a[cell], tiered.b[cell], tiered.c[cell]);
            if (at < 0) {
                outside++;
                continue;
            }
            if (accepts(base, at, tiered, cell)) continue;
            rejected++;
            if (examples.size() < MAX_LISTED_CELLS) examples.add(
                tiered.items[cell]
                    .getDisplayName() + " at " + tiered.a[cell] + "," + tiered.b[cell] + "," + tiered.c[cell]);
        }
        if (outside == 0 && rejected == 0) return null;
        return String.format(Locale.ROOT, "%d not taken %s, %d outside the base shape", rejected, examples, outside);
    }

    private static boolean accepts(ProjectorStructure base, int at, ProjectorStructure tiered, int cell) {
        if (base.blocks[at] == tiered.blocks[cell]
            && (base.metas[at] == tiered.metas[cell] || base.metas[at] == ProjectorStructure.ANY_META)) return true;
        Choice choice = base.choiceAt(at);
        return choice != null && choice.accepts(tiered.items[cell].getItem(), tiered.items[cell].getItemDamage());
    }

    private static String describe(Row row) {
        ProjectorStructure structure = row.structure();
        return String.format(
            Locale.ROOT,
            "%d\t%s\t%d blocks\t%dx%dx%d\t%d rounds\t%.1f ms\tlimit=%s\tslots=%d\tempty=%d\tchannels=%s\tmaterials=%d\tshown=%d\taccepted=%d\tchoices=%d\tsig=%08x\t%s",
            row.id(),
            row.name(),
            structure.size,
            structure.maxA - structure.minA + 1,
            structure.maxB - structure.minB + 1,
            structure.maxC - structure.minC + 1,
            structure.rounds,
            structure.nanos / 1e6,
            structure.limit,
            structure.hatchSlots.size(),
            structure.emptyCells.length,
            structure.channels,
            structure.materials.size(),
            count(structure, true),
            count(structure, false),
            structure.choices.size(),
            signature(structure),
            structure.failure);
    }

    private static int count(ProjectorStructure structure, boolean shown) {
        int total = 0;
        for (HatchSlot slot : structure.hatchSlots) total += (shown ? slot.candidates() : slot.accepted()).length;
        return total;
    }

    private static int signature(ProjectorStructure structure) {
        int sig = 1;
        for (int[] values : new int[][] { structure.a, structure.b, structure.c, structure.metas, structure.machines,
            structure.slots, structure.choiceOf }) sig = 31 * sig + Arrays.hashCode(values);
        for (Block block : structure.blocks) sig = 31 * sig + Block.getIdFromBlock(block);
        sig = 31 * sig + Arrays.hashCode(structure.emptyCells);
        for (HatchSlot slot : structure.hatchSlots)
            sig = 31 * (31 * sig + Arrays.hashCode(slot.candidates())) + Arrays.hashCode(slot.accepted());
        for (Choice choice : structure.choices) sig = 31 * (31 * sig + choice.key()
            .hashCode()) + Arrays.hashCode(choice.tiers());
        return sig;
    }
}
