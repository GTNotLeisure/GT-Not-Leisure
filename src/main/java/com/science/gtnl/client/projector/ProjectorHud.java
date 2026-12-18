package com.science.gtnl.client.projector;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widget.sizer.Area;
import com.cleanroommc.modularui.widget.sizer.StandardResizer;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.structureanimation.StructureAnimations;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.packet.ProjectorActionPacket;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ConfigRegistry;
import com.science.gtnl.config.MachineConfig;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class ProjectorHud {

    public static final String LANG = "gtnl.projector.hud.", ELLIPSIS = "...";
    public static final int WIDTH = 164, PAD = 6, LINE = 12, FIELD = 14, SMALL = 24, AXIS = 8, GAP = 2, BUTTON = 16,
        SHIFT_STEP = 10, HELP_LINES = 6, HIDDEN_MOUSE = -10_000, WORLD_EDGE = 30_000_000,
        BODY = VerticalButtonBar.WIDTH - VerticalButtonBar.OVERLAP, INNER = WIDTH - PAD * 2,
        NAME = INNER - SMALL * 2 - GAP, COORDINATE = INNER - AXIS - SMALL * 2 - GAP * 3;
    public static final KeyBinding HOLD = new KeyBinding(
        "key.gtnl.projector_hud",
        Keyboard.KEY_LMENU,
        ProjectorInput.CATEGORY);

    private static ModularScreen floating;
    private static String floatingTheme;
    private static int floatingWidth, floatingHeight;
    private static boolean wasHeld, moved;

    private ProjectorHud() {}

    public static void register() {
        ClientRegistry.registerKeyBinding(HOLD);
    }

    public static boolean shown() {
        Minecraft mc = Minecraft.getMinecraft();
        ProjectorPlan plan = ProjectorClient.plan;
        if (mc.thePlayer == null || plan == null || !plan.hasMachine() || plan.state == ProjectorPlan.State.IDLE)
            return false;
        return !plan.isPlaced() || plan.dimension == mc.thePlayer.dimension;
    }

    // A short tap can begin and end between client ticks.
    @SubscribeEvent
    public static void key(InputEvent.KeyInputEvent event) {
        if (!ClientConfig.projector.toggleHud || !Keyboard.getEventKeyState() || Keyboard.isRepeatEvent()) return;
        int code = HOLD.getKeyCode();
        if (code > 0 && Keyboard.getEventKey() == code && Minecraft.getMinecraft().currentScreen == null && shown())
            open();
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        boolean held = held();
        if (held && !wasHeld && (!ClientConfig.projector.toggleHud || HOLD.getKeyCode() < 0)) {
            if (mc.currentScreen == null && shown()) open();
            else if (ClientConfig.projector.toggleHud && ModularScreen.getCurrent() instanceof Interactive hud)
                hud.close();
        }
        wasHeld = held;
        if (floating != null && mc.currentScreen == null && shown()) floating.onUpdate();
    }

    @SubscribeEvent
    public static void overlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo || !shown()) return;
        draw(event.resolution, event.partialTicks);
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) floating = null;
    }

    private static void draw(ScaledResolution resolution, float partialTicks) {
        String theme = ScreenThemes.projector();
        int width = resolution.getScaledWidth(), height = resolution.getScaledHeight();
        if (floating == null || !Objects.equals(theme, floatingTheme)) {
            floating = new ModularScreen(ScienceNotLeisure.MODID, panel(null)).useTheme(theme);
            floating.constructOverlay(new GuiScreen());
            floatingTheme = theme;
            floatingWidth = -1;
        }
        if (width != floatingWidth || height != floatingHeight) {
            floating.onResize(width, height);
            floatingWidth = width;
            floatingHeight = height;
        }
        floating.getContext()
            .updateState(HIDDEN_MOUSE, HIDDEN_MOUSE, partialTicks);
        // A screen leaves lighting, depth and blending set for the GUI that normally follows it, not for the HUD.
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glColor4f(1, 1, 1, 1);
            floating.drawScreen();
            floating.drawForeground();
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void open() {
        ClientGUI.open(new Interactive(ScreenThemes.projector()));
    }

    private static boolean held() {
        int code = HOLD.getKeyCode();
        if (code == Keyboard.KEY_NONE) return false;
        return code < 0 ? Mouse.isButtonDown(code + 100) : Keyboard.isKeyDown(code);
    }

    private static ModularPanel panel(ProjectorSettings settings) {
        boolean interactive = settings != null;
        int muted = AE2Look.ofTheme(ScreenThemes.projector())
            .listMuted();
        ModularPanel panel = new ModularPanel(interactive ? "projector_hud" : "projector_hud_floating");
        panel.background(AE2PanelPainter.panelBackground(panel, BODY, 0))
            .disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .width(BODY + WIDTH)
            .paddingBottom(3)
            .coverChildrenHeight();
        panel.transform(
            (widget, stack) -> PanelScale.scaleAround(
                stack,
                hudScale(widget),
                (float) ClientConfig.projector.hudX * widget.getArea().width,
                (float) ClientConfig.projector.hudY * widget.getArea().height));
        Flow content = Flow.column()
            .crossAxisAlignment(Alignment.CrossAxis.START)
            .pos(BODY, 0)
            .width(WIDTH)
            .coverChildrenHeight()
            .padding(PAD)
            .childPadding(GAP)
            .child(
                row(LINE).child(
                    IKey.dynamic(ProjectorHud::machineName)
                        .asWidget()
                        .size(NAME, LINE))
                    .child(
                        IKey.dynamic(ProjectorHud::stateLabel)
                            .asWidget()
                            .alignment(Alignment.CenterRight)
                            .size(SMALL * 2, LINE)))
            .child(
                row(LINE).child(label(LANG + "position", muted).size(AXIS + GAP + COORDINATE, LINE))
                    .child(
                        label(LANG + "stack_count", muted).alignment(Alignment.Center)
                            .size(SMALL, LINE))
                    .child(
                        label(LANG + "stack_gap", muted).alignment(Alignment.Center)
                            .size(SMALL, LINE)));
        String[] axes = { "X", "Y", "Z" };
        for (int axis = 0; axis < 3; axis++) content.child(axisRow(axis, axes[axis]));
        content.child(
            IKey.dynamic(ProjectorHud::stackSummary)
                .asWidget()
                .color(muted)
                .alignment(Alignment.Center)
                .widthRel(1f)
                .height(LINE - 2))
            .child(
                buttons(
                    explained(
                        ProjectorWidgets.mode(ProjectorHud::lockLabel, step -> toggleLock())
                            .available(ProjectorHud::movable),
                        null,
                        ProjectorHud::moveBlocked),
                    new AE2Button(() -> StatCollector.translateToLocal(LANG + "full"), ProjectorClient::open)))
            .child(
                buttons(
                    explained(
                        new AE2Button(
                            () -> StatCollector.translateToLocal(ProjectorGui.LANG + "build"),
                            ProjectorHud::build).available(ProjectorHud::canBuild),
                        null,
                        ProjectorHud::buildBlocked),
                    ProjectorWidgets.mode(ProjectorHud::styleLabel, ProjectorHud::cycleStyle)
                        .available(ProjectorHud::editable)))
            .child(
                row(BUTTON).child(action(ProjectorActionPacket.UNDO, "undo"))
                    .child(action(ProjectorActionPacket.DISMANTLE, "dismantle"))
                    .child(action(ProjectorActionPacket.CANCEL, "cancel")));
        if (interactive) {
            content
                .child(
                    row(BUTTON).child(
                        new AE2Button(ProjectorHud::snapClearLabel, ProjectorHud::clearSnap).expanded()
                            .height(BUTTON))
                        .setEnabledIf(w -> hasChunkSnap()))
                .child(hintLine(ProjectorHud::nextStep, muted).setEnabledIf(w -> !hasChunkSnap()));
        } else {
            content.child(hintLine(ProjectorHud::nextStep, muted))
                .child(hintLine(ProjectorHud::keyHint, muted));
        }
        DragBar drag = new DragBar().pos(BODY, 0)
            .size(WIDTH, PAD + LINE);
        if (interactive) drag.addTooltipLine(StatCollector.translateToLocal(LANG + "drag"));
        Flow options = null;
        if (interactive) {
            options = ProjectorWidgets.column()
                .pos(BODY, 0)
                .width(WIDTH)
                .coverChildrenHeight()
                .padding(PAD)
                .childPadding(6)
                .child(
                    IKey.lang(ProjectorGui.LANG + "settings")
                        .asWidget()
                        .size(INNER, LINE))
                .child(settings);
            options.setEnabled(false);
            panel.child(options);
        }
        panel.child(toolbar(content, options))
            .child(content)
            .child(drag);
        place(panel);
        return panel;
    }

    private static Flow row(int height) {
        return Flow.row()
            .widthRel(1f)
            .height(height)
            .childPadding(GAP);
    }

    private static AE2Button action(int action, String key) {
        AE2Button button = new AE2Button(
            () -> StatCollector.translateToLocal(LANG + (ProjectorBuildRequest.armed(action) ? "confirm" : key)),
            () -> ProjectorBuildRequest.act(action));
        if (action != ProjectorActionPacket.CANCEL) button.available(ProjectorBuildRequest::canDismantle);
        return explained(
            button,
            LANG + key + ".tooltip",
            action == ProjectorActionPacket.CANCEL ? () -> null : ProjectorHud::dismantleBlocked).expanded()
                .height(BUTTON);
    }

    // A greyed-out button says why it cannot be used right now.
    static AE2Button explained(AE2Button button, String description, Supplier<String> blocked) {
        button.tooltipAutoUpdate(true)
            .tooltipBuilder(tooltip -> {
                if (description != null) tooltip.addLine(StatCollector.translateToLocal(description));
                String reason = blocked.get();
                if (reason != null) tooltip
                    .addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "blocked." + reason));
            });
        return button;
    }

    private static String commonBlocked() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (!MachineConfig.projector.buildEnabled) return "disabled";
        if (plan == null || !plan.isPlaced()) return "not_placed";
        return StructureAnimations.ownActive() ? "running" : null;
    }

    static String buildBlocked() {
        String common = commonBlocked();
        if (common != null) return common;
        ProjectorCheck check = ProjectorClient.CHECK;
        if (!check.isActive() || !check.scanned) return "checking";
        if (check.missing == 0 && check.wrong == 0) return "complete";
        return check.buildable() ? null : "kept";
    }

    private static String dismantleBlocked() {
        return commonBlocked();
    }

    private static String moveBlocked() {
        ProjectorPlan plan = ProjectorClient.plan;
        return plan != null && plan.state == ProjectorPlan.State.ANCHORED ? "anchored" : null;
    }

    private static Flow buttons(AE2Button first, AE2Button second) {
        return row(BUTTON).child(
            first.expanded()
                .height(BUTTON))
            .child(
                second.expanded()
                    .height(BUTTON));
    }

    private static TextWidget<?> label(String key, int color) {
        return IKey.lang(key)
            .asWidget()
            .color(color);
    }

    private static Flow axisRow(int axis, String name) {
        NumberEntryWidget position = entry()
            .bounds(axis == 1 ? 0 : -WORLD_EDGE, axis == 1 ? ProjectorPlan.MAX_Y : WORLD_EDGE)
            .fineStep(() -> positionStep(axis))
            .follow(() -> coordinate(axis))
            .onChange(value -> move(axis, (int) value));
        NumberEntryWidget count = entry().arrows(false)
            .bounds(-ProjectorPlan.MAX_STACK, ProjectorPlan.MAX_STACK)
            .follow(() -> stackCount(axis))
            .onChange(value -> setStack(axis, nextCount(axis, (int) value), stackGap(axis)));
        NumberEntryWidget gap = entry().arrows(false)
            .bounds(-ProjectorPlan.MAX_STACK_GAP, ProjectorPlan.MAX_STACK_GAP)
            .follow(() -> stackGap(axis))
            .onChange(value -> setStack(axis, stackCount(axis), (int) value));
        return row(FIELD).child(
            IKey.str(name)
                .asWidget()
                .size(AXIS, FIELD))
            .child(position.size(COORDINATE, FIELD))
            .child(count.size(SMALL, FIELD))
            .child(gap.size(SMALL, FIELD));
    }

    private static NumberEntryWidget entry() {
        NumberEntryWidget entry = new NumberEntryWidget().wheel(true)
            .textAlignment(Alignment.Center);
        entry.available(ProjectorHud::movable);
        return entry;
    }

    private static long positionStep(int axis) {
        ProjectorStructure structure = ProjectorClient.structure;
        if (GuiScreen.isCtrlKeyDown() && structure != null) {
            int[] bounds = structure.worldBounds(ProjectorClient.facing);
            return bounds[axis + 3] - bounds[axis] + 1;
        }
        return GuiScreen.isShiftKeyDown() ? SHIFT_STEP : 1;
    }

    private static int stackCount(int axis) {
        ProjectorPlan plan = ProjectorClient.plan;
        return plan == null ? 1 : plan.stackCount[axis];
    }

    private static int stackGap(int axis) {
        ProjectorPlan plan = ProjectorClient.plan;
        return plan == null ? 0 : plan.stackGap[axis];
    }

    // 1 and -1 both mean a single copy, so one step down from 1 goes straight to two copies the other way.
    private static int nextCount(int axis, int value) {
        if (value != 0 && value != -1) return value;
        return value == 0 && stackCount(axis) == 1 ? -2 : 1;
    }

    private static void setStack(int axis, int count, int gap) {
        if (!movable()) return;
        ProjectorPlan check = ProjectorClient.plan.copy();
        if (!check.setStack(axis, count, gap)) {
            ProjectorInput.hint(LANG + "stack_limit");
            return;
        }
        ProjectorStructure structure = ProjectorClient.structure;
        if (structure != null) {
            int[] single = structure.worldBounds(ProjectorClient.facing);
            if (!ProjectorBuilder.fits(structure, single, check.stackOffsets(single))) {
                ProjectorInput.hint(LANG + "stack_too_big");
                return;
            }
        }
        ProjectorInput.edit(copy -> copy.setStack(axis, count, gap));
    }

    private static void clearStack() {
        if (movable() && ProjectorClient.plan.isStacked()) ProjectorInput.edit(ProjectorPlan::clearStack);
    }

    private static boolean hasChunkSnap() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null) return false;
        for (ProjectorPlan.ChunkSnap snap : plan.chunkSnap) {
            if (snap != ProjectorPlan.ChunkSnap.OFF) return true;
        }
        return false;
    }

    private static String snapClearLabel() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null) return "";
        StringBuilder axes = new StringBuilder();
        String[] names = { "X", "Y", "Z" };
        for (int i = 0; i < 3; i++) {
            if (plan.chunkSnap[i] != ProjectorPlan.ChunkSnap.OFF) axes.append(names[i]);
        }
        return StatCollector.translateToLocalFormatted(LANG + "snap_active", axes.toString());
    }

    private static void clearSnap() {
        if (!movable() || !hasChunkSnap()) return;
        ProjectorInput.edit(copy -> { for (int i = 0; i < 3; i++) copy.chunkSnap[i] = ProjectorPlan.ChunkSnap.OFF; });
    }

    public static void resetFloating() {
        floating = null;
    }

    private static String stackSummary() {
        ProjectorPlan plan = ProjectorClient.plan;
        ProjectorStructure structure = ProjectorClient.structure;
        if (plan == null || structure == null) return "";
        if (ProjectorClient.stackShrunk())
            return EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "stack_shrunk");
        int[] bounds = structure.worldBounds(ProjectorClient.facing);
        return StatCollector.translateToLocalFormatted(
            LANG + "stack_summary",
            plan.copies(),
            bounds[3] - bounds[0] + 1,
            bounds[4] - bounds[1] + 1,
            bounds[5] - bounds[2] + 1);
    }

    private static VerticalButtonBar toolbar(Flow content, Flow options) {
        return ProjectorWidgets
            .poseButtons(new VerticalButtonBar(), () -> ProjectorClient.facing.getDirection(), ProjectorHud::turn)
            .add(
                ProjectorWidgets
                    .mode(
                        () -> AE2Icon.DOWNLOAD,
                        () -> StatCollector.translateToLocal(ProjectorGui.LANG + "ground_snap"),
                        step -> toggleGround())
                    .selected(() -> ProjectorClient.plan != null && ProjectorClient.plan.groundSnap))
            .button(
                () -> AE2Icon.CLOSE,
                () -> StatCollector.translateToLocal(LANG + "stack_clear"),
                ProjectorHud::clearStack)
            .button(() -> AE2Icon.HELP, tooltip -> {
                if (!content.isEnabled()) {
                    tooltip.addLine(IKey.lang(LANG + "back"));
                    return;
                }
                tooltip.addLine(IKey.lang(ProjectorGui.LANG + "settings"));
                for (int line = 0; line < HELP_LINES; line++) {
                    String key = line == 1 && ClientConfig.projector.toggleHud ? "help.toggle" : "help." + line;
                    tooltip.addLine(line == 1 ? boundHint(key) : StatCollector.translateToLocal(LANG + key));
                }
            }, mouse -> {
                if (options == null || mouse != 0 && mouse != 1) return false;
                options.setEnabled(content.isEnabled());
                content.setEnabled(!options.isEnabled());
                return true;
            })
            // MUI2 refuses recipe viewer exclusion areas on screens drawn as overlays, which the floating panel is.
            .excludeAreaInRecipeViewer(options != null)
            .pos(0, 0);
    }

    private static float hudScale(ModularPanel panel) {
        return PanelScale.fit(panel, ClientConfig.projector.hudScale);
    }

    public static void place(ModularPanel panel) {
        float x = (float) ClientConfig.projector.hudX, y = (float) ClientConfig.projector.hudY;
        panel.resizer(StandardResizer::resetPosition)
            .leftRelAnchor(x, x)
            .topRelAnchor(y, y);
    }

    private static boolean editable() {
        return ProjectorClient.plan != null && ProjectorClient.plan.hasMachine()
            && ProjectorClient.plan.state != ProjectorPlan.State.IDLE;
    }

    private static boolean movable() {
        return editable() && ProjectorClient.plan.state != ProjectorPlan.State.ANCHORED;
    }

    // A placed plan is moved by editing it, and the shown position only catches up on the next client tick.
    private static int coordinate(int axis) {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan != null && plan.isPlaced()) return axis == 0 ? plan.x : axis == 1 ? plan.y : plan.z;
        return axis == 0 ? ProjectorClient.x : axis == 1 ? ProjectorClient.y : ProjectorClient.z;
    }

    private static void move(int axis, int value) {
        if (!movable()) return;
        int previous = coordinate(axis);
        if (value == previous) return;
        ProjectorPlan plan = ProjectorClient.plan;
        Minecraft mc = Minecraft.getMinecraft();
        int step = ModularScreen.getCurrent()
            .getContext()
            .isFocused() ? 0 : value - previous;
        ProjectorInput.edit(axis, step, copy -> {
            if (plan.state == ProjectorPlan.State.FOLLOW) {
                copy.facing = ProjectorClient.facing;
                copy.dimension = mc.thePlayer.dimension;
                copy.x = ProjectorClient.x;
                copy.y = ProjectorClient.y;
                copy.z = ProjectorClient.z;
                copy.state = ProjectorPlan.State.LOCKED;
            }
            if (axis == 0) copy.x = value;
            else if (axis == 1) copy.y = ProjectorPlan.clampY(value);
            else copy.z = value;
        });
    }

    private static void turn(ProjectorWidgets.Turn turn) {
        if (editable()) ProjectorInput.turn(facing -> turn.apply(facing, ProjectorClient.validFacings()));
    }

    private static boolean canBuild() {
        ProjectorPlan plan = ProjectorClient.plan;
        return plan != null && plan.hasMachine() && plan.isPlaced() && ProjectorBuildRequest.canBuild();
    }

    private static void build() {
        if (canBuild()) ProjectorBuildRequest.send(ProjectorClient.location);
    }

    private static String styleLabel() {
        ProjectorPlan plan = ProjectorClient.plan;
        return ProjectorWidgets.styleName(plan == null ? StructureAnimationStyle.REVEAL : plan.buildStyle);
    }

    private static void cycleStyle(int step) {
        if (editable()) ProjectorInput.edit(copy -> copy.buildStyle = ProjectorPlan.cycle(copy.buildStyle, step));
    }

    private static void toggleGround() {
        if (movable()) ProjectorInput.edit(ProjectorPlan::toggleGroundSnap);
    }

    private static void toggleLock() {
        if (!movable()) return;
        ProjectorClient.lockKey(ProjectorClient.plan.state == ProjectorPlan.State.LOCKED);
    }

    private static String lockLabel() {
        ProjectorPlan plan = ProjectorClient.plan;
        boolean locked = plan != null && plan.state == ProjectorPlan.State.LOCKED;
        return StatCollector.translateToLocal(LANG + (locked ? "follow" : "lock"));
    }

    private static String machineName() {
        ProjectorPlan plan = ProjectorClient.plan;
        ItemStack stack = plan == null || !plan.hasMachine() ? null : ProjectorMachines.stackOf(plan.machine);
        if (stack == null) return "";
        return fit(stack.getDisplayName(), NAME);
    }

    private static String fit(String text, int width) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        if (font.getStringWidth(text) <= width) return text;
        return font.trimStringToWidth(text, width - font.getStringWidth(ELLIPSIS)) + ELLIPSIS;
    }

    private static String stateLabel() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null) return "";
        EnumChatFormatting color = plan.state == ProjectorPlan.State.FOLLOW ? EnumChatFormatting.YELLOW
            : EnumChatFormatting.GREEN;
        return color + StatCollector.translateToLocal(
            LANG + "state."
                + plan.state.name()
                    .toLowerCase(Locale.ROOT));
    }

    // Each hint keeps to one line, as a wrapped line would run into the next one.
    private static TextWidget<?> hintLine(Supplier<String> text, int color) {
        return IKey.dynamic(() -> fit(text.get(), INNER))
            .asWidget()
            .color(color)
            .alignment(Alignment.Center)
            .widthRel(1f)
            .height(LINE - 2);
    }

    public static String keyHint() {
        return boundHint(ClientConfig.projector.toggleHud ? "hint_toggle" : "hint");
    }

    private static String boundHint(String key) {
        int code = HOLD.getKeyCode();
        return code == Keyboard.KEY_NONE ? StatCollector.translateToLocal(LANG + "hint_unbound")
            : StatCollector.translateToLocalFormatted(LANG + key, GameSettings.getKeyDisplayString(code));
    }

    // What to do next for the projection as it stands.
    private static String nextStep() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null) return "";
        ProjectorCheck check = ProjectorClient.CHECK;
        String step;
        if (plan.state == ProjectorPlan.State.FOLLOW) step = "follow";
        else if (plan.state == ProjectorPlan.State.ANCHORED) step = "anchored";
        else if (!check.isActive() || !check.scanned) step = "checking";
        else if (check.missing == 0 && check.wrong == 0) step = "complete";
        else if (!check.buildable()) step = "kept";
        else if (check.missing == 0) step = "blocked";
        else step = "build";
        return StatCollector.translateToLocal(LANG + "next." + step);
    }

    public static class DragBar extends Widget<DragBar> implements Interactable {

        private int grabX, grabY;
        private boolean dragging;

        @Override
        public @NotNull Result onMousePressed(int mouseButton) {
            if (mouseButton != 0) return Result.IGNORE;
            ModularPanel panel = getPanel();
            float scale = hudScale(panel);
            grabX = Math.round(getContext().getMouseX() * scale);
            grabY = Math.round(getContext().getMouseY() * scale);
            dragging = true;
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int mouseButton, long timeSinceClick) {
            if (!dragging) return;
            ModularPanel panel = getPanel();
            Area screen = panel.getScreen()
                .getScreenArea();
            float scale = hudScale(panel);
            ClientConfig.projector.hudX = fraction(
                getContext().getAbsMouseX() - grabX,
                screen.width - Math.round(panel.getArea().width * scale));
            ClientConfig.projector.hudY = fraction(
                getContext().getAbsMouseY() - grabY,
                screen.height - Math.round(panel.getArea().height * scale));
            place(panel);
            panel.scheduleResize();
            moved = true;
        }

        @Override
        public boolean onMouseRelease(int mouseButton) {
            if (!dragging) return false;
            dragging = false;
            saveConfig(false);
            return true;
        }

        private static double fraction(int position, int room) {
            return room <= 0 ? 0 : Math.max(0, Math.min(1, (double) position / room));
        }
    }

    public static class Interactive extends ModularScreen {

        private final ProjectorSettings settings;

        public Interactive(String theme) {
            this(theme, new ProjectorSettings(INNER, () -> {
                if (ModularScreen.getCurrent() instanceof Interactive hud) {
                    place(hud.getMainPanel());
                    hud.getMainPanel()
                        .scheduleResize();
                }
                floating = null;
            }));
        }

        private Interactive(String theme, ProjectorSettings settings) {
            super(ScienceNotLeisure.MODID, panel(settings));
            this.settings = settings;
            useTheme(theme);
            drawDarkBackground(false);
            pausesGame(false);
        }

        // MUI2 only tells the widget under the mouse about a release, so a drag that ends off the title bar is saved
        // here.
        @Override
        public void onUpdate() {
            super.onUpdate();
            if (!getContext().isFocused()) ProjectorHistory.finishTyping();
            if (moved && !Mouse.isButtonDown(0)) saveConfig(false);
            if (!shown() || !ClientConfig.projector.toggleHud && !held() && !getContext().isFocused()) close();
        }

        @Override
        public boolean onKeyPressed(char typedChar, int keyCode) {
            if (!getContext().isFocused() && ProjectorInput.historyKey(keyCode)) {
                ProjectorInput.restore(keyCode);
                return true;
            }
            if (keyCode == Keyboard.KEY_ESCAPE) {
                if (Keyboard.isRepeatEvent()) return true;
                if (getContext().isFocused()) {
                    // Let the field apply its own Escape policy before the screen handles a second press.
                    super.onKeyPressed(typedChar, keyCode);
                    return true;
                }
                close();
                return true;
            }
            if (ClientConfig.projector.toggleHud && keyCode > 0 && keyCode == HOLD.getKeyCode()) {
                if (!Keyboard.isRepeatEvent()) close();
                return true;
            }
            return super.onKeyPressed(typedChar, keyCode);
        }

        @Override
        public void onClose() {
            super.onClose();
            ProjectorHistory.finishTyping();
            saveConfig(settings.changed());
        }
    }

    private static void saveConfig(boolean settingsChanged) {
        if (!moved && !settingsChanged) return;
        if (moved) floating = null;
        moved = false;
        ConfigRegistry.save(ClientConfig.class);
    }
}
