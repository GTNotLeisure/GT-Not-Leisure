package com.science.gtnl.client.projector;

import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.event.MouseEvent;

import org.lwjgl.input.Keyboard;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.gtnewhorizon.gtnhlib.util.AboveHotbarHUD;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.packet.OpenProjectorPacket;
import com.science.gtnl.common.projector.ProjectorOrientation;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT, phase = Phase.PRE)
public class ProjectorInput {

    public static final String CATEGORY = "key.categories.gtnl";
    private static final int SAY_TICKS = 40, MIDDLE_BUTTON = -98;
    private static final KeyBinding ROTATE = new KeyBinding("key.gtnl.projector_rotate", Keyboard.KEY_R, CATEGORY);
    private static final KeyBinding DISPLAY = new KeyBinding("key.gtnl.projector_display", Keyboard.KEY_N, CATEGORY);
    private static final KeyBinding OPEN = new KeyBinding("key.gtnl.projector_open", Keyboard.KEY_NONE, CATEGORY);
    private static final KeyBinding LOCK = new KeyBinding("key.gtnl.projector_lock", Keyboard.KEY_NONE, CATEGORY);
    private static ProjectorQuickAdjust adjustment;

    private ProjectorInput() {}

    public static void register() {
        ClientRegistry.registerKeyBinding(ROTATE);
        ClientRegistry.registerKeyBinding(DISPLAY);
        ClientRegistry.registerKeyBinding(OPEN);
        ClientRegistry.registerKeyBinding(LOCK);
        ProjectorHud.register();
        ProjectorClient.registerListener();
    }

    @SubscribeEvent
    public static void key(InputEvent.KeyInputEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        KeyBinding pickBlock = mc.gameSettings.keyBindPickBlock;
        if (adjusting() && !Keyboard.getEventKeyState() && Keyboard.getEventKey() == pickBlock.getKeyCode()) {
            finishQuick(mc);
            return;
        }
        if (mc.currentScreen == null && mc.thePlayer != null && Keyboard.getEventKeyState()) {
            int code = Keyboard.getEventKey();
            if (historyKey(code)) {
                ItemStack held = mc.thePlayer.getCurrentEquippedItem();
                if (held != null && held.getItem() instanceof MultiblockProjector && ProjectorClient.location == 0) {
                    dropPresses();
                    restore(code);
                    return;
                }
            }
            if (pickBlock.getKeyCode() > 0 && code == pickBlock.getKeyCode() && (adjusting() || pick(mc)))
                consume(pickBlock);
        }
        usePresses(mc);
    }

    // Presses of a binding on a mouse button only show up here; the key event handler never runs for them.
    @SubscribeEvent
    public static void mouse(InputEvent.MouseInputEvent event) {
        usePresses(Minecraft.getMinecraft());
    }

    private static void dropPresses() {
        consume(ROTATE);
        consume(DISPLAY);
        consume(OPEN);
        consume(LOCK);
    }

    private static void usePresses(Minecraft mc) {
        boolean rotate = pressed(ROTATE, mc), display = pressed(DISPLAY, mc), open = pressed(OPEN, mc),
            lock = pressed(LOCK, mc);
        if (mc.currentScreen != null || mc.thePlayer == null) return;
        if (open) openAnywhere(mc.thePlayer);
        if (lock) ProjectorClient.lockKey(mc.thePlayer.isSneaking());
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null || !plan.hasMachine()
            || plan.state == ProjectorPlan.State.IDLE
            || plan.isPlaced() && plan.dimension != mc.thePlayer.dimension) return;
        if (rotate) {
            if (isShiftDown()) turn(facing -> ProjectorOrientation.mirror(facing, ProjectorClient.validFacings()));
            else turn(facing -> ProjectorOrientation.rotateY(facing, 1, ProjectorClient.validFacings()));
        }
        if (display) cycleDisplay(plan);
    }

    // Some mods fire every binding of a shared button, so one sharing use, attack or pick block would act twice.
    private static boolean pressed(KeyBinding key, Minecraft mc) {
        int code = key.getKeyCode();
        return key.isPressed() && (code > 0
            || code != mc.gameSettings.keyBindUseItem.getKeyCode() && code != mc.gameSettings.keyBindAttack.getKeyCode()
                && code != mc.gameSettings.keyBindPickBlock.getKeyCode());
    }

    @SubscribeEvent
    public static void pickBlock(MouseEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.thePlayer == null) return;
        int key = event.button - 100;
        if (adjusting() && event.dwheel != 0) {
            adjustment.scroll(Integer.signum(event.dwheel), isShiftDown() || mc.thePlayer.isSneaking());
            event.setCanceled(true);
        } else if (event.button >= 0 && key == mc.gameSettings.keyBindPickBlock.getKeyCode()) {
            if (event.buttonstate ? pick(mc) : finishQuick(mc)) event.setCanceled(true);
        } else if (adjusting() && event.buttonstate && key == mc.gameSettings.keyBindUseItem.getKeyCode()) {
            Target target = target(mc, true);
            adjustment.paint(target == null ? -1 : target.cell());
            event.setCanceled(true);
        }
    }

    static boolean adjusting() {
        return adjustment != null;
    }

    static ProjectorQuickAdjust quickPanel() {
        return adjusting() && adjustment.visible() ? adjustment : null;
    }

    static void tickQuick(Minecraft mc) {
        if (adjusting() && (mc.currentScreen != null || !mc.inGameHasFocus || !adjustment.valid())) cancelQuick();
    }

    static void cancelQuick() {
        adjustment = null;
    }

    private static boolean finishQuick(Minecraft mc) {
        if (!adjusting()) return false;
        ProjectorQuickAdjust current = adjustment;
        cancelQuick();
        if (mc.currentScreen == null && mc.thePlayer != null) current.finish();
        return true;
    }

    private record Target(ProjectorStructure shown, int cell, MovingObjectPosition hit) {}

    // Without a cell the player looks at a block outside the projection; without a hit at a cell of the projection that
    // has no block yet.
    private static Target target(Minecraft mc, boolean projectionOnly) {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null || !plan.hasMachine() || plan.state == ProjectorPlan.State.IDLE || !ProjectorClient.visible)
            return null;
        EntityPlayer player = mc.thePlayer;
        Vec3 eye = ProjectorClient.eye(player), look = player.getLook(1f);
        int reach = projectionOnly ? ProjectorClient.projectionReach(eye, look) : ProjectorClient.REACH;
        if (reach == 0) return null;
        MovingObjectPosition hit = ProjectorClient.trace(mc.theWorld, eye, look, reach);
        boolean onBlock = hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK;
        ProjectorCheck check = ProjectorClient.CHECK;
        int hitIndex = onBlock ? check.indexAt(hit.blockX, hit.blockY, hit.blockZ) : -1;
        int ghost = check.firstCellAlong(eye, look, onBlock ? eye.distanceTo(hit.hitVec) : reach);
        if (ghost >= 0 && ghost != hitIndex) return new Target(check.structure, check.site.local(ghost), null);
        if (!onBlock || ProjectorClient.location != 0 && !player.isSneaking()) return null;
        if (hitIndex >= 0) return new Target(check.structure, check.site.local(hitIndex), hit);
        if (projectionOnly || ProjectorClient.structure == null) return null;
        return new Target(ProjectorClient.structure, -1, hit);
    }

    private static boolean pick(Minecraft mc) {
        Target target = target(mc, false);
        if (target == null) return false;
        ProjectorStructure shown = target.shown();
        if (ProjectorClient.quick() && ProjectorClient.CHECK.covers(ProjectorClient.plan)) {
            MovingObjectPosition hit = target.hit();
            boolean controller = hit != null
                && ProjectorClient.CHECK.site.isController(hit.blockX, hit.blockY, hit.blockZ);
            adjustment = ProjectorQuickAdjust.start(shown, target.cell(), controller, () -> pick(mc, target));
            if (adjusting()) return true;
        }
        return pick(mc, target);
    }

    private static boolean pick(Minecraft mc, Target target) {
        ProjectorStructure shown = target.shown();
        boolean ghost = target.hit() == null;
        ItemStack clicked = ghost ? null : pickedStack(mc.theWorld, mc.thePlayer, target.hit());
        if (target.cell() >= 0) return openSpot(shown, target.cell(), clicked, ghost);
        String channel = ProjectorChannels.channelOf(clicked, shown.channels);
        if (channel == null) return false;
        ProjectorSpotScreen.openChannel(shown, -1, channel, clicked);
        return true;
    }

    public static boolean canChangeTarget() {
        if (!ProjectorClient.CHECK.isActive() || !ProjectorClient.placed) return false;
        Target target = target(Minecraft.getMinecraft(), true);
        if (target == null || target.cell() < 0) return false;
        return target.shown()
            .slotAt(target.cell()) != null
            || target.shown()
                .choiceAt(target.cell()) != null;
    }

    public static String changeHint() {
        int code = Minecraft.getMinecraft().gameSettings.keyBindPickBlock.getKeyCode();
        String key = code == MIDDLE_BUTTON ? StatCollector.translateToLocal(ProjectorHud.LANG + "middle_button")
            : GameSettings.getKeyDisplayString(code);
        return StatCollector.translateToLocalFormatted(
            ProjectorClient.quick() ? ProjectorClient.LANG + "quick.change" : ProjectorHud.LANG + "change",
            key);
    }

    private static boolean openSpot(ProjectorStructure shown, int cell, ItemStack clicked, boolean ghost) {
        Choice choice = shown.choiceAt(cell);
        if (shown.slotAt(cell) != null) ProjectorSpotScreen.openHatch(shown, cell);
        else if (choice != null && choice.channel() != null)
            ProjectorSpotScreen.openChannel(shown, shown.choiceOf[cell], choice.channel(), clicked);
        else if (choice != null) ProjectorSpotScreen.openChoice(shown, cell);
        else if (!ghost) return false;
        else say(
            StatCollector.translateToLocalFormatted(
                ProjectorSpotScreen.LANG
                    + (shown.metas[cell] == ProjectorStructure.ANY_META ? "any_variant" : "only_block"),
                nameOf(shown, cell)));
        return true;
    }

    private static String nameOf(ProjectorStructure shown, int cell) {
        ItemStack item = shown.items[cell];
        return item != null ? ProjectorChannels.name(item) : shown.blocks[cell].getLocalizedName();
    }

    private static ItemStack pickedStack(World world, EntityPlayer player, MovingObjectPosition hit) {
        Block block = world.getBlock(hit.blockX, hit.blockY, hit.blockZ);
        try {
            return block.getPickBlock(hit, world, hit.blockX, hit.blockY, hit.blockZ, player);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String followHint(boolean worn) {
        if (!worn)
            return StatCollector.translateToLocalFormatted(ProjectorClient.LANG + "follow", rotateKey(), displayKey());
        if (LOCK.getKeyCode() == Keyboard.KEY_NONE)
            return StatCollector.translateToLocal(ProjectorClient.LANG + "follow_worn_unbound");
        return StatCollector
            .translateToLocalFormatted(ProjectorClient.LANG + "follow_worn", keyName(LOCK), rotateKey(), displayKey());
    }

    // Right-clicking does nothing for a worn projector.
    public static String lockHint(String key, boolean worn) {
        if (!worn) return StatCollector.translateToLocal(key);
        return LOCK.getKeyCode() == Keyboard.KEY_NONE ? StatCollector.translateToLocal(key + "_worn_unbound")
            : StatCollector.translateToLocalFormatted(key + "_worn", keyName(LOCK));
    }

    public static String rotateKey() {
        return keyName(ROTATE);
    }

    public static String displayKey() {
        return keyName(DISPLAY);
    }

    private static String keyName(KeyBinding key) {
        int code = key.getKeyCode();
        return code == Keyboard.KEY_NONE ? StatCollector.translateToLocal(ProjectorClient.LANG + "key_unbound")
            : GameSettings.getKeyDisplayString(code);
    }

    private static void consume(KeyBinding key) {
        while (key.isPressed()) {}
    }

    private static boolean isShiftDown() {
        return Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
    }

    private static void openAnywhere(EntityPlayer player) {
        int slot = ProjectorClient.projectorSlot(player, true);
        if (slot == 0) slot = player.inventory.currentItem + 1;
        if (slot != Integer.MIN_VALUE) ScienceNotLeisure.network.sendToServer(new OpenProjectorPacket(slot));
    }

    public static void turn(UnaryOperator<ExtendedFacing> change) {
        ProjectorPlan plan = ProjectorClient.plan;
        ExtendedFacing next = change.apply(plan.facing);
        if (next == plan.facing) {
            hint(ProjectorClient.LANG + "invalid_facing");
            return;
        }
        edit(copy -> ProjectorClient.reorient(copy, next, ProjectorClient.structure));
    }

    public static boolean historyKey(int code) {
        return (code == Keyboard.KEY_Z || code == Keyboard.KEY_Y) && GuiScreen.isCtrlKeyDown();
    }

    public static void restore(int code) {
        ProjectorPlan plan = ProjectorClient.plan;
        if (Keyboard.isRepeatEvent() || plan == null || !plan.hasMachine() || plan.isPlaced() && !ProjectorHud.shown())
            return;
        ProjectorHistory history = ProjectorHistory.open(ProjectorClient.location, plan);
        boolean forward = code == Keyboard.KEY_Y;
        ProjectorPlan next = plan.copy();
        if (history.restore(next, forward) && !ProjectorClient.send(next)) history.restore(next, !forward);
    }

    public static void edit(Consumer<ProjectorPlan> change) {
        edit(-1, 0, change);
    }

    public static void edit(int axis, int step, Consumer<ProjectorPlan> change) {
        ProjectorPlan plan = ProjectorClient.plan;
        ProjectorPlan next = plan.copy();
        change.accept(next);
        ProjectorHistory history = ProjectorHistory.open(ProjectorClient.location, plan);
        if (ProjectorClient.send(next)) history.recordMove(next, axis, step);
    }

    private static void cycleDisplay(ProjectorPlan plan) {
        ProjectorPlan.Display next = ProjectorPlan.next(plan.display);
        edit(copy -> copy.display = next);
        say(ProjectorWidgets.enumLabel(ProjectorClient.LANG + "display.", next));
    }

    public static void hint(String key) {
        say(StatCollector.translateToLocal(key));
    }

    private static void say(String text) {
        show(text, SAY_TICKS);
    }

    public static void show(String text, int ticks) {
        AboveHotbarHUD.renderTextAboveHotbar(EnumChatFormatting.WHITE + text, ticks, true, true);
    }
}
