package com.science.gtnl.client.projector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.joml.Intersectiond;
import org.joml.Vector2d;

import com.cleanroommc.modularui.api.drawable.ITextLine;
import com.cleanroommc.modularui.drawable.text.RichText;
import com.cleanroommc.modularui.drawable.text.TextRenderer;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.RichTooltipEvent;
import com.gtnewhorizon.gtnhlib.compat.BaublesCompat;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.event.BlockChangeNotifier;
import com.gtnllib.client.fx.screen.FxSnapshot;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.packet.OpenProjectorPacket;
import com.science.gtnl.common.packet.ProjectorPlanPacket;
import com.science.gtnl.common.packet.ProjectorReadPacket;
import com.science.gtnl.common.packet.ProjectorTaskPacket;
import com.science.gtnl.common.projector.ProjectorBatches;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorRemoteLight;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.ProjectorSimulation;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.config.ClientConfig;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class ProjectorClient {

    public static final String LANG = "gtnl.projector.";
    public static final int REACH = 128, SEGMENT = 64, FLOAT_WARNING = 3, COMPLETE_TICKS = 40, HUD_TICKS = 10,
        BLOCK_PREVIEW_LIMIT = 20_000;
    private static final int MAX_IN_FLIGHT = 16, SPOT_TICKS = 40, SETTLE_TICKS = 5, NOTICE_TICKS = 60;
    private static final int[] SINGLE = new int[3];
    private static final Vector2d HIT_RANGE = new Vector2d();
    private static final Deque<NBTTagCompound> inFlight = new ArrayDeque<>();

    public static int location = Integer.MIN_VALUE;
    public static ProjectorPlan plan;
    public static ProjectorStructure structure;
    public static ExtendedFacing facing = ExtendedFacing.DEFAULT;
    public static int x, y, z;
    public static int[] offsets = SINGLE;
    public static boolean visible, placed, followed, unloadedGround, tooHigh, tooLow;
    public static int floating, settledTicks;
    public static int completeTicks;
    public static String status;
    public static int[] focus = new int[0];
    public static int focusColor;
    public static final ProjectorCheck CHECK = new ProjectorCheck();
    public static final ProjectorGround GROUND = new ProjectorGround();
    private static NBTTagCompound planTag;
    private static int activeSlot = Integer.MIN_VALUE;
    private static boolean listening, connected, awaitingUseRelease;
    private static int brokenTicks;
    private static long ticks, spotTick;
    private static int[] spot;
    private static int spotMachine;
    private static Layout layout;
    private static Aim lastAim;
    private static float aimYaw, aimPitch;

    private record Layout(ProjectorPlan plan, ProjectorStructure structure, int quadrant, int limit, int[] bounds) {}

    private ProjectorClient() {}

    public static void registerListener() {
        if (listening) return;
        listening = true;
        BlockChangeNotifier
            .addListener((world, chunk, blockX, blockY, blockZ, oldBlock, newBlock, oldMeta, newMeta) -> {
                if (!world.isRemote || world != Minecraft.getMinecraft().theWorld) return;
                CHECK.blockChanged(world, blockX, blockY, blockZ);
                GROUND.invalidate(blockX, blockZ);
            });
    }

    @SubscribeEvent
    public static void tooltipWidth(RichTooltipEvent.Pre event) {
        ModularScreen screen = ModularScreen.getCurrent();
        if (screen == null || !(event.getTooltip() instanceof RichText text)) return;
        if (!(screen instanceof ProjectorHud.Interactive || screen.getMainPanel() instanceof ProjectorGui
            || screen.getMainPanel() instanceof ProjectorStationGui)) return;
        // MUI measures before flipping, then wraps again using the entire space left of the pointer.
        // Freeze the rich lines on the per-frame copy so both passes and Chromatic Tooltips see the same layout.
        int width = Math.min(event.getMaxWidth(), Math.min(240, event.getScreenWidth() / 2 - 20));
        if (event.getX() + width + 20 <= event.getScreenWidth()) {
            event.setMaxWidth(width);
            return;
        }
        TextRenderer renderer = TextRenderer.SHARED;
        text.setupRenderer(renderer, 0, 0, width, -1, 0xFFFFFFFF, false);
        List<ITextLine> lines = text.compileAndDraw(renderer, screen.getContext(), true);
        if (lines.size() < 2) return;
        text.clearText();
        for (ITextLine line : lines) text.addLine(line);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null) {
            if (connected) disconnected();
            return;
        }
        connected = true;
        if (!mc.gameSettings.keyBindUseItem.getIsKeyPressed()) awaitingUseRelease = false;
        if (!mc.isGamePaused()) ProjectorRemoteLight.tick(mc.theWorld);
        ticks++;
        ProjectorStructures.tick();
        ProjectorMesh.releaseUnused();
        findActive(mc.thePlayer);
        ProjectorInput.tickQuick(mc);
        visible = false;
        if (plan == null || !plan.hasMachine()
            || plan.state == ProjectorPlan.State.IDLE
            || plan.isPlaced() && plan.dimension != mc.thePlayer.dimension) {
            layout = null;
            CHECK.clear();
            ProjectorRenderer.release();
            completeTicks = 0;
            followed = false;
            status = location == 0 && plan != null && plan.state == ProjectorPlan.State.IDLE
                ? StatCollector.translateToLocal(LANG + "idle")
                : null;
            return;
        }
        structure = ProjectorStructures.get(plan.settings());
        int lastX = x, lastY = y, lastZ = z;
        ExtendedFacing lastFacing = facing;
        updatePlacement(mc);
        boolean still = x == lastX && y == lastY && z == lastZ && facing == lastFacing;
        settledTicks = still ? settledTicks + 1 : 0;
        // The relative index survives a move, but the new world positions still need a fresh survey.
        if (structure == null || structure.isTooBig()) CHECK.clear();
        else if (followed && settledTicks < SETTLE_TICKS) CHECK.suspend();
        else {
            CHECK.update(mc.theWorld, structure, facing, x, y, z, offsets);
            if (placed) {
                if (!StructureAnimations.ownActive()) CHECK.askHidden();
                updateCompletion();
            }
        }
        if (status == null || ticks % HUD_TICKS == 0) status = statusText();
    }

    // The preview would stutter while the shader compiles.
    @SubscribeEvent
    public static void load(WorldEvent.Load event) {
        if (event.world.isRemote) FxSnapshot.prepare();
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) reset();
    }

    private static void disconnected() {
        connected = false;
        reset();
        ProjectorDesigns.leftWorld();
        ProjectorSimulation.clearShared();
    }

    private static void reset() {
        ProjectorRemoteLight.clear();
        ProjectorBuildRequest.task(ProjectorTaskPacket.IDLE, 0);
        switchSlot(Integer.MIN_VALUE, Integer.MIN_VALUE);
        ProjectorHistory.clear();
        awaitingUseRelease = false;
        focus = new int[0];
        facing = ExtendedFacing.DEFAULT;
        ProjectorHud.resetFloating();
        CHECK.clear();
        GROUND.clear();
        ProjectorStructures.clear();
        ProjectorHatchPage.forget();
        ProjectorRenderer.release();
        ProjectorMesh.releaseAll();
    }

    private static void switchSlot(int slot, int resolved) {
        ProjectorInput.cancelQuick();
        location = slot;
        activeSlot = resolved;
        plan = null;
        planTag = null;
        inFlight.clear();
        ProjectorBuildRequest.reset();
        ProjectorShortage.clear();
        spot = null;
        status = null;
        structure = null;
        offsets = SINGLE;
        layout = null;
        lastAim = null;
        visible = placed = followed = false;
        completeTicks = brokenTicks = settledTicks = 0;
    }

    private static void findActive(EntityPlayer player) {
        int slot = projectorSlot(player, false);
        ItemStack stack = slot == 0 ? player.getCurrentEquippedItem()
            : slot == Integer.MIN_VALUE ? null : ProjectorServer.projectorAt(player, slot);
        if (stack == null) slot = Integer.MIN_VALUE;
        int resolved = slot == 0 ? player.inventory.currentItem + 1 : slot;
        if (resolved != activeSlot) switchSlot(slot, resolved);
        if (stack != null) use(stack);
    }

    public static int projectorSlot(EntityPlayer player, boolean anyIdle) {
        ItemStack held = player.getCurrentEquippedItem();
        if (held != null && held.getItem() instanceof MultiblockProjector) return 0;
        IInventory worn = BaublesCompat.getBaubles(player);
        if (worn == null) return Integer.MIN_VALUE;
        for (int slot = 0; slot < worn.getSizeInventory(); slot++) {
            ItemStack stack = worn.getStackInSlot(slot);
            if (stack != null && stack.getItem() instanceof MultiblockProjector
                && (anyIdle || !ProjectorPlan.isIdle(stack))) return -slot - 1;
        }
        return Integer.MIN_VALUE;
    }

    /** Stable inventory or bauble address for requests that may run after a hotbar switch. */
    public static int activeSlot() {
        return activeSlot;
    }

    private static void use(ItemStack stack) {
        NBTTagCompound root = stack.getTagCompound();
        NBTTagCompound tag = root == null || !root.hasKey(ProjectorPlan.TAG) ? null
            : root.getCompoundTag(ProjectorPlan.TAG);
        if (plan != null && tag == planTag) return;
        boolean unchanged = plan != null && (isEcho(tag) || tag != null && tag.equals(planTag));
        if (!unchanged) {
            ProjectorBuildRequest.reset();
            plan = ProjectorPlan.read(stack);
        }
        planTag = tag;
    }

    // The server echoes every edit. Acknowledgements leave the current local plan and its caches intact.
    private static boolean isEcho(NBTTagCompound tag) {
        if (tag == null) inFlight.clear();
        if (inFlight.isEmpty()) return false;
        if (tag.equals(inFlight.getLast())) {
            inFlight.clear();
            return true;
        }
        while (!inFlight.isEmpty()) {
            if (inFlight.removeFirst()
                .equals(tag)) return true;
        }
        return false;
    }

    public static boolean send(ProjectorPlan next) {
        return send(location, next);
    }

    public static boolean send(int slot, ProjectorPlan next) {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null || slot == Integer.MIN_VALUE) return false;
        if (slot == 0) {
            if (player.inventory.currentItem + 1 != activeSlot) return false;
            slot = activeSlot;
        }
        ItemStack stack = ProjectorServer.projectorAt(player, slot);
        if (stack == null) return false;
        if (!next.write(stack)) {
            player.addChatMessage(new ChatComponentTranslation("gtnl.projector.plan_too_big"));
            return false;
        }
        NBTTagCompound written = stack.getTagCompound()
            .getCompoundTag(ProjectorPlan.TAG);
        NBTTagCompound snapshot = (NBTTagCompound) written.copy();
        if (slot == activeSlot) {
            ProjectorBuildRequest.reset();
            plan = next;
            planTag = written;
            inFlight.addLast(snapshot);
            if (inFlight.size() > MAX_IN_FLIGHT) inFlight.removeFirst();
        }
        ScienceNotLeisure.network.sendToServer(new ProjectorPlanPacket(slot, snapshot));
        return true;
    }

    public static String frontLabel(ForgeDirection front) {
        String side = front == ForgeDirection.UP ? "up" : front == ForgeDirection.DOWN ? "down" : "horizontal";
        return StatCollector.translateToLocalFormatted(
            LANG + "pose.front",
            StatCollector.translateToLocal(LANG + "pose.front." + side));
    }

    public static Predicate<ExtendedFacing> validFacings() {
        return ProjectorMachines.validFacings(plan.machine);
    }

    public static int quadrant(EntityPlayer player) {
        return MathHelper.floor_double(player.rotationYaw * 4.0 / 360.0 + 0.5) & 3;
    }

    public static ExtendedFacing followFacing(ExtendedFacing stored, EntityPlayer player) {
        return ProjectorOrientation.rotateY(stored, quadrant(player), validFacings());
    }

    // Round each middle on its own; rounding their difference drifts on every full turn of odd by even sides.
    public static void reorient(ProjectorPlan next, ExtendedFacing target, ProjectorStructure shape) {
        if (next.state == ProjectorPlan.State.LOCKED && next.centerPivot && shape != null) {
            int[] before = shape.worldBounds(next.facing), after = shape.worldBounds(target);
            next.x += middle(before, 0) - middle(after, 0);
            next.y = ProjectorPlan.clampY(next.y + middle(before, 1) - middle(after, 1));
            next.z += middle(before, 2) - middle(after, 2);
        }
        next.facing = target;
    }

    private static int middle(int[] bounds, int axis) {
        return Math.floorDiv(bounds[axis] + bounds[axis + 3], 2);
    }

    public static ExtendedFacing initialFacing(int machine) {
        Predicate<ExtendedFacing> valid = ProjectorMachines.validFacings(machine);
        return ProjectorOrientation.withFront(ProjectorOrientation.canonical(valid), ForgeDirection.NORTH, valid);
    }

    public static void rightClick(boolean sneaking) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.thePlayer;
        if (player == null || awaitingUseRelease) return;
        // Minecraft repeats use while held. Preview and construction require separate presses.
        awaitingUseRelease = true;
        findActive(player);
        if (location != 0 || plan == null || ProjectorInput.adjusting()) return;
        // The player's movement state can lag a sneak key press by one tick.
        if (quick() && (sneaking || mc.gameSettings.keyBindSneak.getIsKeyPressed())) {
            ProjectorPlan next = plan.copy();
            next.setQuick(false);
            next.state = ProjectorPlan.State.IDLE;
            if (send(next)) placed = false;
            return;
        }
        if (alignToController(player, sneaking)) return;
        act(player, sneaking);
    }

    public static boolean quick() {
        return location == 0 && plan != null && plan.isQuick();
    }

    private static boolean alignToController(EntityPlayer player, boolean sneaking) {
        MovingObjectPosition hit = Minecraft.getMinecraft().objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return false;
        if (!sneaking && plan.state != ProjectorPlan.State.IDLE) {
            boolean sameSite = plan.dimension == player.dimension && hit.blockX == plan.x
                && hit.blockY == plan.y
                && hit.blockZ == plan.z;
            if (quick()) {
                if (sameSite && plan.matchesController(player.worldObj)) {
                    ProjectorBuildRequest.quickBuild();
                    return true;
                }
            } else if (sameSite || !canContinueBuild()) return false;
        }
        TileEntity controller = player.worldObj.getTileEntity(hit.blockX, hit.blockY, hit.blockZ);
        int id = ProjectorMachines.controllerId(controller);
        if (id == 0) return false;
        ExtendedFacing facing = ProjectorMachines.controllerFacing(controller);
        // Reading a machine the projection already stands on would replace the tiers and hatches chosen for it.
        if (plan.machine == id && isMarked(player, hit, facing)) return false;
        ProjectorPlan next = plan.copy();
        if (sneaking || plan.state == ProjectorPlan.State.IDLE || plan.machine != id) {
            next.clearDesign();
            next.machine = id;
            if (!sneaking) ProjectorDesigns.get()
                .restoreBuilt(next);
        }
        next.facing = facing;
        next.dimension = player.dimension;
        next.x = hit.blockX;
        next.y = hit.blockY;
        next.z = hit.blockZ;
        next.state = ProjectorPlan.State.LOCKED;
        next.setQuick(!sneaking);
        if (!send(next)) return true;
        ProjectorHistory.forget(activeSlot);
        if (!sneaking) {
            ProjectorInput.hint(LANG + "quick.start");
            return true;
        }
        ScienceNotLeisure.network.sendToServer(new ProjectorReadPacket(activeSlot, hit.blockX, hit.blockY, hit.blockZ));
        ItemStack stack = ProjectorMachines.stackOf(id);
        ProjectorInput.show(
            StatCollector.translateToLocalFormatted(LANG + "aligned", stack == null ? "?" : stack.getDisplayName()),
            NOTICE_TICKS);
        return true;
    }

    // A completed single projection can hand off to another controller without a saved quick binding.
    private static boolean canContinueBuild() {
        return plan.isPlaced() && !plan.isStacked() && CHECK.isComplete() && CHECK.covers(plan);
    }

    private static boolean isMarked(EntityPlayer player, MovingObjectPosition hit, ExtendedFacing facing) {
        if (!plan.isPlaced() || plan.dimension != player.dimension
            || facing != plan.facing && facing.getDuplicate() != plan.facing) return false;
        for (int copy = 0; copy < offsets.length; copy += 3) {
            if (hit.blockX == plan.x + offsets[copy] && hit.blockY == plan.y + offsets[copy + 1]
                && hit.blockZ == plan.z + offsets[copy + 2]) return true;
        }
        return false;
    }

    public static void lockKey(boolean sneaking) {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null) return;
        findActive(player);
        if (location == Integer.MIN_VALUE || plan == null) return;
        act(player, sneaking);
    }

    private static void act(EntityPlayer player, boolean sneaking) {
        ProjectorPlan next = plan.copy();
        switch (plan.state) {
            case IDLE -> {
                if (!sneaking) open();
            }
            case FOLLOW -> {
                if (sneaking) {
                    next.state = ProjectorPlan.State.IDLE;
                    send(next);
                } else {
                    structure = ProjectorStructures.get(plan.settings());
                    if (structure == null) return;
                    // Input runs before the end-of-tick preview update. Resolve the click's actual block face now.
                    updatePlacement(Minecraft.getMinecraft());
                    if (tooHigh || tooLow) return;
                    next.facing = facing;
                    next.dimension = player.dimension;
                    next.x = x;
                    next.y = y;
                    next.z = z;
                    next.state = ProjectorPlan.State.LOCKED;
                    ProjectorHistory.open(location, plan)
                        .record(next);
                    send(next);
                }
            }
            case LOCKED -> {
                if (sneaking) {
                    next.facing = ProjectorOrientation.rotateY(plan.facing, -quadrant(player), validFacings());
                    next.state = ProjectorPlan.State.FOLLOW;
                    ProjectorHistory.open(location, plan)
                        .record(next);
                    send(next);
                } else open();
            }
        }
    }

    public static void open() {
        if (activeSlot != Integer.MIN_VALUE)
            ScienceNotLeisure.network.sendToServer(new OpenProjectorPacket(activeSlot));
    }

    public static void openAt(ProjectorStructure shown, int cell) {
        spot = new int[] { shown.a[cell], shown.b[cell], shown.c[cell] };
        spotMachine = plan.machine;
        spotTick = ticks;
        open();
    }

    public static int[] takeSpot(int machine) {
        int[] taken = ticks - spotTick <= SPOT_TICKS && machine == spotMachine ? spot : null;
        spot = null;
        return taken;
    }

    private static void updatePlacement(Minecraft mc) {
        placed = plan.isPlaced();
        followed = !placed;
        visible = true;
        lastAim = null;
        if (followed) {
            followFrame(mc, 1f);
            return;
        }
        updateLayout(0);
        x = plan.x;
        y = plan.y;
        z = plan.z;
        floating = 0;
        unloadedGround = false;
        tooHigh = y + layout.bounds[4] > ProjectorPlan.MAX_Y;
        tooLow = y + layout.bounds[1] < 0;
    }

    // Edits replace the active plan. Moving the crosshair alone never changes a stack's shape.
    private static void updateLayout(int quadrant) {
        int limit = ProjectorBatches.limit();
        if (layout != null && layout.plan == plan
            && layout.structure == structure
            && layout.quadrant == quadrant
            && layout.limit == limit) return;
        facing = quadrant == 0 ? plan.facing : ProjectorOrientation.rotateY(plan.facing, quadrant, validFacings());
        int[] single = structure == null ? new int[6] : structure.worldBounds(facing);
        int[] next = shownOffsets(plan, structure, single);
        if (!Arrays.equals(next, offsets)) offsets = next;
        int[] bounds = offsets.length == 3 ? single : ProjectorPlan.stackedBounds(single, offsets);
        layout = new Layout(plan, structure, quadrant, limit, bounds);
        lastAim = null;
    }

    // Follow the rendered crosshair between ticks. Only the tick handler scans the structure.
    static void followFrame(Minecraft mc, float partialTicks) {
        EntityPlayer player = mc.thePlayer;
        ExtendedFacing before = facing;
        updateLayout(quadrant(player));
        // Ticks and clicks always refresh. Between them a stationary camera has the same block ray.
        if (lastAim != null && player.posX == player.prevPosX
            && player.posY == player.prevPosY
            && player.posZ == player.prevPosZ
            && player.rotationYaw == player.prevRotationYaw
            && player.rotationPitch == player.prevRotationPitch
            && player.rotationYaw == aimYaw
            && player.rotationPitch == aimPitch) return;
        aimYaw = player.rotationYaw;
        aimPitch = player.rotationPitch;
        Aim aim = aim(mc, plan, partialTicks);
        if (aim.equals(lastAim)) return;
        lastAim = aim;
        Placement target = followTarget(mc, plan, layout.bounds, aim);
        if (x != target.x || y != target.y || z != target.z || facing != before) {
            settledTicks = 0;
            CHECK.suspend();
        }
        x = target.x;
        y = target.y;
        z = target.z;
        floating = target.floating;
        unloadedGround = target.unloadedGround;
        tooHigh = y + layout.bounds[4] > ProjectorPlan.MAX_Y;
        tooLow = y + layout.bounds[1] < 0;
    }

    public static int[] shownOffsets(ProjectorPlan plan, ProjectorStructure structure, int[] single) {
        if (!plan.isStacked()) return SINGLE;
        int[] stacked = plan.stackOffsets(single);
        return structure == null || ProjectorBuilder.fits(structure, single, stacked) ? stacked : SINGLE;
    }

    public record Placement(int x, int y, int z, int floating, boolean unloadedGround) {}

    public record Aim(int x, int y, int z, boolean ground) {}

    public static Aim aim(Minecraft mc, ProjectorPlan plan, float partialTicks) {
        EntityPlayer player = mc.thePlayer;
        Vec3 start = player.getPosition(partialTicks);
        int reach = ClientConfig.projector.reach;
        MovingObjectPosition hit = mc.objectMouseOver;
        // Keep vanilla's exact hit face. Extend the block ray past entities and beyond normal interaction range.
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
            || start.squareDistanceTo(hit.hitVec) > reach * reach) {
            Vec3 look = player.getLook(partialTicks);
            Vec3 end = start.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach);
            hit = mc.theWorld.rayTraceBlocks(start, end);
            if (hit == null) return new Aim(
                MathHelper.floor_double(end.xCoord),
                MathHelper.floor_double(end.yCoord),
                MathHelper.floor_double(end.zCoord),
                false);
        }
        int x = hit.blockX, y = hit.blockY, z = hit.blockZ;
        if (mc.theWorld.getBlock(x, y, z)
            .isReplaceable(mc.theWorld, x, y, z)) return new Aim(x, y, z, false);
        ForgeDirection side = ForgeDirection.getOrientation(hit.sideHit);
        boolean ground = plan.groundSnap && side == ForgeDirection.UP;
        return new Aim(x + side.offsetX, y + side.offsetY, z + side.offsetZ, ground);
    }

    public static Placement followTarget(Minecraft mc, ProjectorPlan plan, int[] bounds) {
        return followTarget(mc, plan, bounds, aim(mc, plan, 1f));
    }

    private static Placement followTarget(Minecraft mc, ProjectorPlan plan, int[] bounds, Aim aim) {
        int x = plan.chunkSnap[0].align(aim.x + plan.offsetX, bounds[0], bounds[3]);
        int z = plan.chunkSnap[2].align(aim.z + plan.offsetZ, bounds[2], bounds[5]);
        if (aim.ground) return snap(mc, x, z, aim.y - 1, bounds, plan);
        int y = plan.chunkSnap[1].align(aim.y + plan.verticalOffset, bounds[1], bounds[4]);
        return new Placement(x, y, z, 0, false);
    }

    private static Placement snap(Minecraft mc, int column, int row, int hitY, int[] bounds, ProjectorPlan plan) {
        GROUND.survey(
            mc.theWorld,
            mc.thePlayer,
            column + bounds[0],
            row + bounds[2],
            column + bounds[3],
            row + bounds[5],
            hitY);
        int base = GROUND.highest + 1 - bounds[1];
        int y = plan.chunkSnap[1].align(base + Math.max(0, plan.verticalOffset), bounds[1], bounds[4]);
        if (y < base) y += 16;
        return new Placement(column, y, row, y + bounds[1] - (GROUND.lowest + 1), GROUND.unloaded);
    }

    public static void chunkReceived(int chunkX, int chunkZ) {
        CHECK.chunkReceived(chunkX, chunkZ);
        GROUND.invalidateChunk(chunkX, chunkZ);
    }

    public static Vec3 eye(EntityPlayer player) {
        return player.getPosition(1f);
    }

    public static MovingObjectPosition trace(World world, EntityPlayer player) {
        return trace(world, eye(player), player.getLook(1f), REACH);
    }

    // The HUD only needs cells in the projection. Keep the full ray for picking a channel from a real block.
    static int projectionReach(Vec3 eye, Vec3 look) {
        if (layout == null || layout.plan != plan) return REACH;
        int[] box = layout.bounds;
        boolean hit = Intersectiond.intersectRayAab(
            eye.xCoord - x,
            eye.yCoord - y,
            eye.zCoord - z,
            look.xCoord,
            look.yCoord,
            look.zCoord,
            box[0] - 1,
            box[1] - 1,
            box[2] - 1,
            box[3] + 2,
            box[4] + 2,
            box[5] + 2,
            HIT_RANGE);
        return hit && HIT_RANGE.x <= REACH ? Math.min(REACH, (int) HIT_RANGE.y + 1) : 0;
    }

    static MovingObjectPosition trace(World world, Vec3 start, Vec3 look, int reach) {
        for (int from = 0; from < reach; from += SEGMENT) {
            Vec3 segmentStart = start.addVector(look.xCoord * from, look.yCoord * from, look.zCoord * from);
            int to = Math.min(reach, from + SEGMENT);
            Vec3 segmentEnd = start.addVector(look.xCoord * to, look.yCoord * to, look.zCoord * to);
            MovingObjectPosition hit = world.func_147447_a(segmentStart, segmentEnd, false, true, false);
            if (hit != null) return hit;
        }
        return null;
    }

    private static void updateCompletion() {
        // A chunk coming back shows its machines as wrong for a moment, which must not earn a second notice.
        brokenTicks = CHECK.missing > 0 || CHECK.wrong > 0 ? brokenTicks + 1 : 0;
        if (brokenTicks >= COMPLETE_TICKS) CHECK.announced = false;
        if (!CHECK.isComplete() || StructureAnimations.ownActive()) {
            completeTicks = 0;
            return;
        }
        if (++completeTicks < COMPLETE_TICKS || CHECK.announced) return;
        CHECK.announced = true;
        if (quick()) {
            ProjectorInput.hint(LANG + "quick.complete");
            return;
        }
        ProjectorInput
            .show(EnumChatFormatting.GREEN + ProjectorInput.lockHint(LANG + "complete", location != 0), NOTICE_TICKS);
    }

    private static String statusText() {
        String text;
        if (structure == null) {
            ProjectorSimulation running = ProjectorStructures.running(plan.settings());
            text = StatCollector.translateToLocalFormatted(LANG + "simulating", running == null ? 0 : running.rounds);
        } else if (!structure.failure.isEmpty()) {
            text = EnumChatFormatting.RED + StatCollector
                .translateToLocalFormatted(LANG + "failure", StatCollector.translateToLocal(structure.failure));
        } else if (tooHigh || tooLow) {
            text = EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + (tooHigh ? "too_high" : "too_low"));
        } else if (!placed) {
            text = ProjectorInput.followHint(location != 0);
            if (floating >= FLOAT_WARNING)
                text = joined(text, StatCollector.translateToLocalFormatted(LANG + "floating", floating));
            if (unloadedGround) text = joined(text, StatCollector.translateToLocal(LANG + "unloaded_ground"));
            if (CHECK.scanned && CHECK.wrong > CHECK.kept) text = warned(text, "overlaps", CHECK.wrong - CHECK.kept);
            if (CHECK.scanned && CHECK.kept > 0) text = warned(text, "overlaps_kept", CHECK.kept);
        } else if (structure.isTooBig()) {
            text = StatCollector.translateToLocal(ProjectorHud.LANG + "blocked.too_big");
        } else if (!CHECK.scanned) {
            text = StatCollector.translateToLocal(LANG + "checking");
        } else if (CHECK.isComplete()) {
            text = EnumChatFormatting.GREEN + StatCollector.translateToLocal(LANG + "all_placed");
        } else {
            text = counted("", "locked.missing", CHECK.missing);
            text = counted(text, "locked.wrong", CHECK.wrong);
            text = counted(text, "locked.unloaded", CHECK.unloaded);
        }
        if (stackShrunk()) text = joined(
            text,
            EnumChatFormatting.RED + StatCollector.translateToLocal(ProjectorHud.LANG + "stack_shrunk")
                + EnumChatFormatting.WHITE);
        return text;
    }

    private static String counted(String text, String key, int count) {
        if (count == 0) return text;
        String part = StatCollector.translateToLocalFormatted(LANG + key, count);
        return text.isEmpty() ? part : joined(text, part);
    }

    private static String warned(String text, String key, int count) {
        return joined(
            text,
            EnumChatFormatting.RED + StatCollector.translateToLocalFormatted(LANG + key, count)
                + EnumChatFormatting.WHITE);
    }

    public static String joined(String first, String second) {
        return StatCollector.translateToLocalFormatted(LANG + "joined", first, second);
    }

    public static boolean stackShrunk() {
        return plan != null && plan.isStacked() && offsets.length == 3;
    }

    public static List<ItemStack> carried(EntityPlayer player) {
        List<ItemStack> stacks = new ArrayList<>();
        if (player == null) return stacks;
        for (ItemStack stack : player.inventory.mainInventory) {
            if (stack != null && stack.getItem() != null) stacks.add(stack);
        }
        IInventory worn = BaublesCompat.getBaubles(player);
        if (worn != null) {
            for (int slot = 0; slot < worn.getSizeInventory(); slot++) {
                ItemStack stack = worn.getStackInSlot(slot);
                if (stack != null && stack.getItem() != null) stacks.add(stack);
            }
        }
        return stacks;
    }

    public static Int2IntOpenHashMap inventory(EntityPlayer player) {
        Int2IntOpenHashMap have = new Int2IntOpenHashMap();
        for (ItemStack stack : carried(player)) have.addTo(Choice.idOf(stack), stack.stackSize);
        return have;
    }
}
