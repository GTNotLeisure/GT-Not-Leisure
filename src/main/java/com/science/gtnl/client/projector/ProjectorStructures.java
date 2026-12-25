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

    private static final long TICK_NANOS = 8_000_000L, FRAME_NANOS = 12_000_000L;
    private static final int QUEUED = 3, UNWANTED_TICKS = 10, MANY_BLOCKS = 20_000;
    private static final Map<ProjectorPlan.Settings, ProjectorStructure> CACHE = new ProjectorSimulation.Results();
    private static final Deque<ProjectorPlan.Settings> QUEUE = new ArrayDeque<>();
    private static ProjectorSimulation running;
    private static CompletableFuture<FxBlockCells> runningCells;
    private static int unwantedTicks;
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
        if (QUEUE.contains(settings)) return;
        QUEUE.addLast(settings);
        while (QUEUE.size() > QUEUED) QUEUE.removeFirst();
    }

    public static void tick() {
        askedThisTick = false;
        if (running != null && ++unwantedTicks > UNWANTED_TICKS && !QUEUE.isEmpty()) stop();
        if (!steppedInFrame) step(TICK_NANOS);
        steppedInFrame = false;
    }

    // For a screen that waits for its structure: it leaves a frame more time than the game does.
    public static void stepFrame() {
        steppedInFrame = true;
        step(FRAME_NANOS);
    }

    private static void step(long budgetNanos) {
        if (running == null) {
            unwantedTicks = 0;
            ProjectorPlan.Settings next = QUEUE.pollLast();
            if (next == null) return;
            running = new ProjectorSimulation(
                next,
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
