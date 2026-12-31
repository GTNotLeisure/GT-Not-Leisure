package com.science.gtnl.client.projector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;

import com.gtnllib.client.fx.world.FxBlockCells;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorSimulation;
import com.science.gtnl.common.projector.ProjectorStructure;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorStructures {

    private static final long TICK_NANOS = 8_000_000L, FRAME_NANOS = 12_000_000L, MIN_NANOS = 1_000_000L;
    private static final int QUEUED = 3, UNWANTED_TICKS = 3, MANY_BLOCKS = 20_000;
    private static final Map<ProjectorPlan.Settings, ProjectorStructure> CACHE = new ProjectorSimulation.Results();

    private record Request(ProjectorPlan.Settings settings, int tick) {}

    private static final Deque<Request> QUEUE = new ArrayDeque<>();
    private static ProjectorSimulation running;
    private static CompletableFuture<FxBlockCells> runningCells;
    private static int ticks, unwantedTicks;
    private static ProjectorPlan.Settings lastAsked;
    private static ProjectorStructure lastFound;
    private static boolean askedThisTick, steppedInFrame;

    private ProjectorStructures() {}

    public static ProjectorStructure get(ProjectorPlan.Settings settings) {
        if (settings.machine() <= 0) return null;
        if (runningCells != null && runningCells.isDone()) publish();
        // The GUI asks many times a frame, and hashing a plan with many changes is not free.
        if (settings == lastAsked && (lastFound != null || askedThisTick)) return lastFound;
        ProjectorStructure structure = CACHE.get(settings);
        // A giant preview can displace the active projection from the simulation cache while its mesh is still in use.
        if (structure == null) structure = ProjectorMesh.cached(settings);
        if (structure == null) request(settings);
        lastAsked = settings;
        lastFound = structure;
        askedThisTick = true;
        return structure;
    }

    public static boolean isCutOff(ProjectorPlan plan) {
        ProjectorStructure structure = get(plan.settings());
        return structure != null && !structure.limit.isEmpty();
    }

    public static ProjectorSimulation running(ProjectorPlan.Settings settings) {
        return running != null && running.settings.equals(settings) ? running : null;
    }

    private static void request(ProjectorPlan.Settings settings) {
        if (running != null && running.settings.equals(settings)) {
            unwantedTicks = 0;
            return;
        }
        Request last = QUEUE.peekLast();
        if (last != null && last.tick == ticks && last.settings == settings) return;
        QUEUE.removeIf(request -> request.settings.equals(settings));
        QUEUE.addLast(new Request(settings, ticks));
        while (QUEUE.size() > QUEUED) QUEUE.removeFirst();
    }

    public static void tick() {
        askedThisTick = false;
        ticks++;
        while (!QUEUE.isEmpty() && ticks - QUEUE.getFirst().tick > UNWANTED_TICKS) QUEUE.removeFirst();
        if (running != null && ++unwantedTicks > UNWANTED_TICKS) stop();
        if (!steppedInFrame) step(TICK_NANOS);
        steppedInFrame = false;
    }

    // Mesh compilation and structure simulation share a frame, including when a previous preview is still visible.
    public static void stepFrame(long frameStart) {
        steppedInFrame = true;
        step(Math.max(MIN_NANOS, FRAME_NANOS - (System.nanoTime() - frameStart)));
    }

    private static void step(long budgetNanos) {
        if (running == null) {
            unwantedTicks = 0;
            Request next = QUEUE.pollLast();
            if (next == null) return;
            running = new ProjectorSimulation(
                next.settings,
                ProjectorSimulation.ROUND_BUDGET,
                ProjectorSimulation.PREVIEW_BLOCKS);
        }
        if (runningCells == null) {
            if (!running.step(budgetNanos)) return;
            ProjectorStructure result = running.result();
            FxBlockCells before = ProjectorMesh.lastCells(result.settings.machine());
            // Sorting a big structure into the cubes of its mesh would hold up a frame.
            runningCells = CompletableFuture.supplyAsync(() -> {
                FxBlockCells cells = ProjectorMesh.cellsOf(result);
                if (before != null) cells.compare(before);
                cells.findEnclosed();
                return cells;
            }, result.size > MANY_BLOCKS ? ForkJoinPool.commonPool() : Runnable::run);
        }
        if (runningCells.isDone()) publish();
    }

    private static void publish() {
        ProjectorStructure result = running.result();
        ProjectorMesh.offer(result, runningCells.join());
        CACHE.put(running.settings, result);
        ProjectorSimulation.share(result);
        lastAsked = null;
        stop();
    }

    private static void stop() {
        if (runningCells != null && !runningCells.isDone()) runningCells.cancel(false);
        running = null;
        runningCells = null;
    }

    public static void clear() {
        CACHE.clear();
        lastAsked = null;
        lastFound = null;
        QUEUE.clear();
        stop();
    }
}
