package com.science.gtnl.client.projector;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.DynamicDrawable;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.drawable.Stencil;
import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.GlStateManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widget.sizer.Area;
import com.cleanroommc.modularui.widget.sizer.StandardResizer;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.packet.ProjectorActionPacket;
import com.science.gtnl.common.projector.ProjectorBuilder;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ConfigRegistry;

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
        SHIFT_STEP = 10, ICON = 16, HEAD = ICON + 6, HELP_LINES = 5, GUIDE_STEPS = 3, CHANGE_TOP = 12,
        CHANGE_COLOR = 0xFFFFFF, HIDDEN_MOUSE = -10_000, WORLD_EDGE = 30_000_000,
        BODY = VerticalButtonBar.WIDTH - VerticalButtonBar.OVERLAP, INNER = WIDTH - PAD * 2,
        COORDINATE = INNER - AXIS - SMALL * 2 - GAP * 3;
    private static final int HEADER_TEXT = INNER - HEAD - ICON;
    public static final KeyBinding HOLD = new KeyBinding(
        "key.gtnl.projector_hud",
        Keyboard.KEY_LMENU,
        ProjectorInput.CATEGORY);

    private static ModularScreen floating;
    private static ModularScreen quickOverlay;
    private static ProjectorQuickAdjust adjusting;
    private static int quickRows;
    private static String floatingTheme;
    private static int floatingWidth, floatingHeight;
    private static double floatingScale;
    private static boolean wasHeld, moved, stale;
    private static Framebuffer picture;
    private static String change;
    private static PanelState pictured;
    private static int pictureRevision;

    private record PanelState(ProjectorPlan plan, ProjectorStructure structure, ExtendedFacing facing, int x, int y,
        int z, int location, int revision, boolean scanned, boolean shrunk, boolean build, boolean dismantle,
        boolean undoArmed, boolean dismantleArmed, String task, boolean toggle, int key) {

        private static PanelState current() {
            ProjectorCheck check = ProjectorClient.CHECK;
            return new PanelState(
                ProjectorClient.plan,
                ProjectorClient.structure,
                ProjectorClient.facing,
                coordinate(0),
                coordinate(1),
                coordinate(2),
                ProjectorClient.location,
                check.revision,
                check.scanned,
                ProjectorClient.stackShrunk(),
                canBuild(),
                ProjectorBuildRequest.canDismantle(),
                ProjectorBuildRequest.armed(ProjectorActionPacket.UNDO),
                ProjectorBuildRequest.armed(ProjectorActionPacket.DISMANTLE),
                ProjectorBuildRequest.taskStatus(),
                ClientConfig.projector.toggleHud,
                HOLD.getKeyCode());
        }
    }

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

    // A short tap can begin and end between client ticks, so the tick handler would miss it.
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
        boolean visible = shown(), active = visible && mc.currentScreen == null;
        if (picture != null) {
            if (!visible) forgetPicture();
            else if (!active) stale = true;
            else {
                PanelState state = PanelState.current();
                if (!state.equals(pictured)) {
                    floatingWidth = -1;
                    pictured = state;
                    pictureRevision++;
                    stale = true;
                }
            }
        }
        if (active && ClientConfig.projector.compactHud) {
            boolean hadShortage = ProjectorShortage.kinds() > 0;
            if (ProjectorShortage.update()) {
                stale = true;
                if (hadShortage != (ProjectorShortage.kinds() > 0)) floatingWidth = -1;
            }
        }
        if (floating != null && active) floating.onUpdate();
        if (!ProjectorInput.adjusting()) {
            quickOverlay = null;
            adjusting = null;
        }
        change = active && ProjectorInput.canChangeTarget() ? ProjectorInput.changeHint() : null;
    }

    @SubscribeEvent
    public static void overlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo || !shown()) return;
        draw(event.resolution, event.partialTicks);
        ProjectorQuickAdjust quick = ProjectorInput.quickPanel();
        if (quick != null) {
            drawQuick(quick, event.resolution, event.partialTicks);
            return;
        }
        if (change == null) return;
        FontRenderer font = mc.fontRenderer;
        int left = (event.resolution.getScaledWidth() - font.getStringWidth(change)) / 2,
            top = event.resolution.getScaledHeight() / 2 + CHANGE_TOP;
        font.drawStringWithShadow(change, left, top, CHANGE_COLOR);
    }

    private static void draw(ScaledResolution resolution, float partialTicks) {
        String theme = ScreenThemes.projector();
        int width = resolution.getScaledWidth(), height = resolution.getScaledHeight();
        if (floating == null || !Objects.equals(theme, floatingTheme)) {
            floating = new ModularScreen(ScienceNotLeisure.MODID, panel(null)).useTheme(theme);
            floating.constructOverlay(new GuiScreen());
            floatingTheme = theme;
            floatingWidth = -1;
            stale = true;
        }
        double scale = ClientConfig.projector.hudScale;
        if (width != floatingWidth || height != floatingHeight || scale != floatingScale) {
            floating.onResize(width, height);
            floatingWidth = width;
            floatingHeight = height;
            floatingScale = scale;
            stale = true;
        }
        if (OpenGlHelper.isFramebufferEnabled()) showPicture(resolution, partialTicks);
        else paint(floating, partialTicks);
    }

    private static void paint(ModularScreen screen, float partialTicks) {
        screen.getContext()
            .updateState(HIDDEN_MOUSE, HIDDEN_MOUSE, partialTicks);
        // A screen leaves lighting, depth and blending set for the GUI that normally follows it, not for the HUD.
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glColor4f(1, 1, 1, 1);
            screen.drawScreen();
            screen.drawForeground();
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void drawQuick(ProjectorQuickAdjust quick, ScaledResolution resolution, float partialTicks) {
        if (adjusting != quick || quickRows != quick.rows()) {
            adjusting = quick;
            quickRows = quick.rows();
            quickOverlay = new ModularScreen(ScienceNotLeisure.MODID, quickPanel(quick))
                .useTheme(ScreenThemes.projector());
            quickOverlay.constructOverlay(new GuiScreen());
            quickOverlay.onResize(resolution.getScaledWidth(), resolution.getScaledHeight());
        }
        paint(quickOverlay, partialTicks);
    }

    private static ModularPanel quickPanel(ProjectorQuickAdjust quick) {
        int rowHeight = 15, height = PAD * 2 + ICON + GAP + quick.rows() * rowHeight;
        AE2Look look = AE2Look.ofTheme(ScreenThemes.projector());
        ModularPanel panel = new ModularPanel("projector_quick").size(WIDTH, height)
            .leftRel(0.5f, -12, 1f)
            .topRel(0.5f, 0, 0.5f);
        panel.transform((widget, stack) -> {
            float room = (widget.getScreen()
                .getScreenArea().width / 2f - 14) / WIDTH;
            PanelScale.scaleAround(stack, Math.min(room, hudScale(widget)), WIDTH, height / 2f);
        });
        ItemDrawable item = new ItemDrawable();
        panel.child(
            new DynamicDrawable(() -> item.setItem(quick.icon())).asWidget()
                .pos(PAD, PAD)
                .size(ICON));
        panel.child(
            IKey.dynamic(() -> fit(quick.name(), INNER - HEAD))
                .asWidget()
                .textAlign(Alignment.CenterLeft)
                .pos(PAD + HEAD, PAD)
                .size(INNER - HEAD, ICON));
        for (int i = 0; i < quick.rows(); i++) {
            int row = i, top = PAD + ICON + GAP + i * rowHeight, half = INNER / 2 - 4;
            Flow line = Flow.row()
                .pos(PAD, top)
                .size(INNER, rowHeight)
                .padding(4, 0);
            line.background(AE2PanelPainter.listRow(line, () -> quick.selected(row)));
            line.child(
                IKey.dynamic(() -> fit(quick.title(row), half - GAP))
                    .asWidget()
                    .color(() -> quick.selected(row) ? look.selectedText() : look.listText())
                    .textAlign(Alignment.CenterLeft)
                    .size(half, rowHeight));
            line.child(
                IKey.dynamic(() -> fit(EnumChatFormatting.getTextWithoutFormattingCodes(quick.value(row)), half))
                    .asWidget()
                    .color(() -> quick.selected(row) ? look.selectedText() : look.listText())
                    .textAlign(Alignment.CenterRight)
                    .size(half, rowHeight));
            panel.child(line);
        }
        return panel;
    }

    // Repaint only when the panel changes. Keep the screen viewport for fractional GUI scale and MUI clipping.
    private static void showPicture(ScaledResolution resolution, float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        int width = mc.displayWidth, height = mc.displayHeight;
        if (picture != null && (picture.framebufferWidth != width || picture.framebufferHeight != height))
            forgetPicture();
        if (picture == null || stale) {
            int bound = GL11.glGetInteger(EXTFramebufferObject.GL_FRAMEBUFFER_BINDING_EXT);
            if (picture == null) {
                picture = new Framebuffer(width, height, true);
                picture.setFramebufferColor(0, 0, 0, 0);
            }
            try {
                picture.framebufferClear();
                picture.bindFramebuffer(false);
                Stencil.reset();
                paint(floating, partialTicks);
                stale = false;
            } finally {
                OpenGlHelper.func_153171_g(OpenGlHelper.field_153198_e, bound);
            }
        }
        ModularPanel panel = floating.getMainPanel();
        Area area = panel.getArea();
        float scale = hudScale(panel), left = area.x + (float) ClientConfig.projector.hudX * area.width * (1 - scale),
            top = area.y + (float) ClientConfig.projector.hudY * area.height * (1 - scale),
            right = left + area.width * scale, bottom = top + area.height * scale;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glColor4f(1, 1, 1, 1);
        picture.bindFramebufferTexture();
        double perWidth = 1.0 / resolution.getScaledWidth_double(),
            perHeight = 1.0 / resolution.getScaledHeight_double();
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV(left, bottom, 0, left * perWidth, 1 - bottom * perHeight);
        tessellator.addVertexWithUV(right, bottom, 0, right * perWidth, 1 - bottom * perHeight);
        tessellator.addVertexWithUV(right, top, 0, right * perWidth, 1 - top * perHeight);
        tessellator.addVertexWithUV(left, top, 0, left * perWidth, 1 - top * perHeight);
        tessellator.draw();
        picture.unbindFramebufferTexture();
        GL11.glPopAttrib();
    }

    private static void forgetPicture() {
        picture.deleteFramebuffer();
        picture = null;
        pictured = null;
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
                Flow.row()
                    .width(INNER)
                    .coverChildrenHeight()
                    .childPadding(HEAD - ICON)
                    .child(machineIcon())
                    .child(
                        Flow.column()
                            .width(HEADER_TEXT)
                            .coverChildrenHeight()
                            .crossAxisAlignment(Alignment.CrossAxis.START)
                            .collapseDisabledChild()
                            .child(headLine(() -> nameLine(0)))
                            .childIf(
                                !interactive || !nameLine(1).isEmpty(),
                                () -> headLine(() -> nameLine(1)).setEnabledIf(w -> !nameLine(1).isEmpty()))
                            .child(headLine(ProjectorHud::stateLine).color(ProjectorHud::stateColor))));
        if (!interactive && ClientConfig.projector.compactHud) {
            content.child(hintLine(() -> stepLine(0), muted).color(() -> stepColor(muted)))
                .child(
                    hintLine(() -> stepLine(1), muted).color(() -> stepColor(muted))
                        .setEnabledIf(w -> !stepLine(1).isEmpty()))
                .child(
                    hintLine(ProjectorHud::shortLine, muted).color(() -> variant().colors.warning())
                        .setEnabledIf(w -> ProjectorShortage.kinds() > 0))
                .child(new ProjectorShortage().setEnabledIf(w -> ProjectorShortage.kinds() > 0))
                .child(hintLine(ProjectorHud::keyHint, muted))
                .collapseDisabledChild();
            panel.child(content)
                .child(
                    new PanelShape().pos(0, 0)
                        .full());
            place(panel);
            return panel;
        }
        content.child(
            row(LINE).child(label(LANG + "position", muted).size(AXIS + GAP + COORDINATE, LINE))
                .child(
                    label(LANG + "stack_count", muted).textAlign(Alignment.Center)
                        .size(SMALL, LINE))
                .child(
                    label(LANG + "stack_gap", muted).textAlign(Alignment.Center)
                        .size(SMALL, LINE)));
        String[] axes = { "X", "Y", "Z" };
        for (int axis = 0; axis < 3; axis++) content.child(axisRow(axis, axes[axis]));
        content.child(
            IKey.dynamic(new CachedText(ProjectorHud::stackSummary))
                .asWidget()
                .color(muted)
                .textAlign(Alignment.Center)
                .widthRel(1f)
                .height(LINE - 2))
            .child(
                buttons(
                    ProjectorWidgets.mode(ProjectorHud::lockLabel, step -> toggleLock())
                        .available(ProjectorHud::editable),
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
                        .tooltipBuilder(
                            lines -> lines.addLine(IKey.lang(ProjectorGui.LANG + "build_style"))
                                .addLine(IKey.lang(ProjectorGui.LANG + "mode_hint")))
                        .available(ProjectorHud::editable)))
            .child(
                row(BUTTON).child(action(ProjectorActionPacket.UNDO, "undo"))
                    .child(action(ProjectorActionPacket.DISMANTLE, "dismantle"))
                    .child(action(ProjectorActionPacket.CANCEL, "cancel")));
        if (interactive) {
            Flow snaps = row(BUTTON).setEnabledIf(w -> hasChunkSnap());
            for (int i = 0; i < axes.length; i++) {
                int axis = i;
                snaps.child(
                    new AE2Button(() -> axes[axis], () -> clearSnap(axis)).available(() -> snapped(axis))
                        .addTooltipLine(StatCollector.translateToLocalFormatted(LANG + "snap_clear_axis", axes[axis]))
                        .size(BUTTON, BUTTON));
            }
            snaps.child(
                new AE2Button(new CachedText(ProjectorHud::snapClearLabel), () -> clearSnap(-1)).expanded()
                    .height(BUTTON));
            // As high as the two hint lines of the floating panel, so it stays in place when it takes the mouse.
            content.child(
                new ParentWidget<>().widthRel(1f)
                    .height(2 * (LINE - 2) + GAP)
                    .child(snaps)
                    .child(
                        hintLine(() -> stepLine(0), muted).color(() -> stepColor(muted))
                            .setEnabledIf(w -> !hasChunkSnap()))
                    .child(
                        hintLine(() -> stepLine(1), muted).color(() -> stepColor(muted))
                            .top(LINE)
                            .setEnabledIf(w -> !hasChunkSnap())));
        } else {
            content.child(hintLine(ProjectorHud::nextStep, muted).color(() -> stepColor(muted)))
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
        if (!interactive) panel.child(
            new PanelShape().pos(0, 0)
                .full());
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
        Supplier<String> blocked = switch (action) {
            case ProjectorActionPacket.CANCEL -> ProjectorBuildRequest::cancelBlocked;
            case ProjectorActionPacket.UNDO -> () -> ProjectorBuildRequest.commonBlocked(ProjectorClient.plan);
            default -> () -> ProjectorBuildRequest.structureBlocked(ProjectorClient.plan, false);
        };
        button.available(() -> blocked.get() == null);
        return explained(button, LANG + key + ".tooltip", blocked).expanded()
            .height(BUTTON);
    }

    public static AE2Button explained(AE2Button button, String description, Supplier<String> blocked) {
        button.tooltipAutoUpdate(true)
            .tooltipBuilder(tooltip -> {
                if (description != null) tooltip.addLine(StatCollector.translateToLocal(description));
                String reason = blocked.get();
                if (reason != null) tooltip
                    .addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "blocked." + reason));
            });
        return button;
    }

    public static String buildBlocked() {
        return buildBlocked(ProjectorClient.plan);
    }

    public static String buildBlocked(ProjectorPlan plan) {
        return ProjectorBuildRequest.blocked(plan);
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
        NumberEntryWidget position = entry().rightClickReset(false)
            .bounds(axis == 1 ? 0 : -WORLD_EDGE, axis == 1 ? ProjectorPlan.MAX_Y : WORLD_EDGE)
            .fineStep(() -> positionStep(axis, ProjectorClient.structure, ProjectorClient.facing))
            .follow(() -> coordinate(axis))
            .onChange(value -> move(axis, (int) value));
        NumberEntryWidget count = entry().arrows(false)
            .resetValue(1)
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
        entry.available(ProjectorHud::editable);
        return entry;
    }

    public static long positionStep(int axis, ProjectorStructure structure, ExtendedFacing facing) {
        if (GuiScreen.isCtrlKeyDown() && structure != null) {
            int[] bounds = structure.worldBounds(facing);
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

    // 1 and -1 both mean a single copy, so one step down from 1 goes straight to -2.
    private static int nextCount(int axis, int value) {
        if (value != 0 && value != -1) return value;
        return value == 0 && stackCount(axis) == 1 ? -2 : 1;
    }

    private static void setStack(int axis, int count, int gap) {
        if (!editable()) return;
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
        if (editable() && ProjectorClient.plan.isStacked()) ProjectorInput.edit(ProjectorPlan::clearStack);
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

    private static boolean snapped(int axis) {
        return ProjectorClient.plan != null && ProjectorClient.plan.chunkSnap[axis] != ProjectorPlan.ChunkSnap.OFF;
    }

    private static void clearSnap(int axis) {
        if (!editable() || !hasChunkSnap()) return;
        ProjectorInput.edit(
            copy -> {
                for (int i = 0; i < 3; i++) if (axis < 0 || axis == i) copy.chunkSnap[i] = ProjectorPlan.ChunkSnap.OFF;
            });
    }

    public static void resetFloating() {
        quickOverlay = null;
        adjusting = null;
        floating = null;
        pictured = null;
    }

    private static String stackSummary() {
        ProjectorPlan plan = ProjectorClient.plan;
        ProjectorStructure structure = ProjectorClient.structure;
        if (plan == null || structure == null) return "";
        if (ProjectorClient.stackShrunk())
            return EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "stack_shrunk");
        int[] bounds = structure.worldBounds(ProjectorClient.facing);
        String size = StatCollector.translateToLocalFormatted(
            LANG + "machine_size",
            bounds[3] - bounds[0] + 1,
            bounds[4] - bounds[1] + 1,
            bounds[5] - bounds[2] + 1);
        return plan.copies() == 1 ? size
            : ProjectorClient.joined(StatCollector.translateToLocalFormatted(LANG + "copies", plan.copies()), size);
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
            .add(
                new IconButton(() -> AE2Icon.CLOSE, ProjectorHud::clearStack)
                    .addTooltipLine(StatCollector.translateToLocal(LANG + "stack_clear"))
                    .setEnabledIf(w -> ProjectorClient.plan != null && ProjectorClient.plan.isStacked()))
            .add(new IconButton(() -> AE2Icon.GEAR, () -> {
                if (options == null) return;
                options.setEnabled(content.isEnabled());
                content.setEnabled(!options.isEnabled());
            }).selected(() -> !content.isEnabled())
                .tooltipAutoUpdate(true)
                .tooltipBuilder(
                    lines -> lines
                        .addLine(IKey.lang(content.isEnabled() ? ProjectorGui.LANG + "settings" : LANG + "back"))))
            .button(
                () -> AE2Icon.HELP,
                tooltip -> { for (int line = 0; line < HELP_LINES; line++) tooltip.addLine(helpLine(line)); },
                mouse -> false)
            // MUI2 refuses recipe viewer exclusion areas on screens drawn as overlays, which the floating panel is.
            .excludeAreaInRecipeViewer(options != null)
            .pos(0, 0);
    }

    private static String helpLine(int line) {
        if (line == 0) return StatCollector
            .translateToLocalFormatted(LANG + "help.0", ProjectorInput.rotateKey(), ProjectorInput.displayKey());
        if (line == 1) return boundHint(ClientConfig.projector.toggleHud ? "help.toggle" : "help.1");
        return StatCollector.translateToLocal(LANG + "help." + line);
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

    // The shown position follows a placed plan only on the next client tick, so read the plan itself.
    private static int coordinate(int axis) {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan != null && plan.isPlaced()) return axis == 0 ? plan.x : axis == 1 ? plan.y : plan.z;
        return axis == 0 ? ProjectorClient.x : axis == 1 ? ProjectorClient.y : ProjectorClient.z;
    }

    private static void move(int axis, int value) {
        if (!editable()) return;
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
            copy.setCoordinate(axis, value);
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
        if (canBuild()) ProjectorBuildRequest.send();
    }

    private static String styleLabel() {
        ProjectorPlan plan = ProjectorClient.plan;
        return ProjectorWidgets.styleName(plan == null ? StructureAnimationStyle.REVEAL : plan.buildStyle);
    }

    private static void cycleStyle(int step) {
        if (editable()) ProjectorInput.edit(copy -> copy.buildStyle = ProjectorPlan.cycle(copy.buildStyle, step));
    }

    private static void toggleGround() {
        if (editable()) ProjectorInput.edit(ProjectorPlan::toggleGroundSnap);
    }

    private static void toggleLock() {
        if (!editable()) return;
        ProjectorClient.lockKey(ProjectorClient.plan.state == ProjectorPlan.State.LOCKED);
    }

    private static String lockLabel() {
        ProjectorPlan plan = ProjectorClient.plan;
        boolean locked = plan != null && plan.state == ProjectorPlan.State.LOCKED;
        return StatCollector.translateToLocal(LANG + (locked ? "follow" : "lock"));
    }

    private static ItemStack machine() {
        ProjectorPlan plan = ProjectorClient.plan;
        return plan == null || !plan.hasMachine() ? null : ProjectorMachines.stackOf(plan.machine);
    }

    private static Widget<?> machineIcon() {
        ItemDrawable icon = new ItemDrawable();
        return new DynamicDrawable(() -> icon.setItem(machine())).asWidget()
            .size(ICON);
    }

    private static String fit(String text, int width) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        if (font.getStringWidth(text) <= width) return text;
        return font.trimStringToWidth(text, width - font.getStringWidth(ELLIPSIS)) + ELLIPSIS;
    }

    private static TextWidget<?> headLine(Supplier<String> text) {
        return IKey.dynamic(new CachedText(text))
            .asWidget()
            .size(HEADER_TEXT, LINE);
    }

    private static String nameLine(int line) {
        ItemStack machine = machine();
        return machine == null ? "" : wrapped(machine.getDisplayName(), HEADER_TEXT, line);
    }

    private static String wrapped(String text, int width, int line) {
        List<String> lines = Minecraft.getMinecraft().fontRenderer.listFormattedStringToWidth(text, width);
        return line >= lines.size() ? ""
            : line == 0 ? lines.get(0) : fit(String.join(" ", lines.subList(1, lines.size())), width);
    }

    private static String stateLine() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null) return "";
        return ProjectorWidgets.enumLabel(LANG + "projection.", plan.state);
    }

    private static String shortLine() {
        return StatCollector.translateToLocalFormatted(LANG + "short", ProjectorShortage.kinds());
    }

    private static String stepLine(int line) {
        return wrapped(nextStep(), INNER, line);
    }

    private static int stepColor(int normal) {
        String missing = missingHatches();
        return missing.isEmpty() || !missing.equals(nextStep()) ? normal : variant().colors.warning();
    }

    private static AE2Variant variant() {
        AE2Variant variant = AE2Look.ofTheme(ScreenThemes.projector())
            .variant();
        return variant == null ? AE2Variant.LIGHT : variant;
    }

    private static int stateColor() {
        ProjectorPlan plan = ProjectorClient.plan;
        return plan != null && plan.state == ProjectorPlan.State.FOLLOW ? variant().colors.warning()
            : variant().colors.good();
    }

    private static TextWidget<?> hintLine(Supplier<String> text, int color) {
        return IKey.dynamic(new CachedText(() -> fit(text.get(), INNER)))
            .asWidget()
            .color(color)
            .textAlign(Alignment.Center)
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

    public static String guideLine(int step) {
        int code = HOLD.getKeyCode();
        String key = LANG + "guide." + step;
        return step < GUIDE_STEPS ? StatCollector.translateToLocal(key)
            : code == Keyboard.KEY_NONE ? StatCollector.translateToLocal(key + "_unbound")
                : StatCollector.translateToLocalFormatted(key, GameSettings.getKeyDisplayString(code));
    }

    private static String missingHatches() {
        return ProjectorHatchPage.missingLine(ProjectorClient.structure);
    }

    private static String nextStep() {
        ProjectorPlan plan = ProjectorClient.plan;
        if (plan == null) return "";
        ProjectorCheck check = ProjectorClient.CHECK;
        String task = ProjectorBuildRequest.taskStatus();
        if (task != null) return StatCollector
            .translateToLocal(LANG + "blocked." + (ProjectorBuildRequest.canCancel() ? task : "other_tool"));
        if (ProjectorClient.tooHigh || ProjectorClient.tooLow)
            return StatCollector.translateToLocal(LANG + "blocked.height");
        if (plan.state == ProjectorPlan.State.FOLLOW)
            return ProjectorInput.lockHint(LANG + "next.follow", ProjectorClient.location != 0);
        String reason = ProjectorBuildRequest.structureBlocked(plan, true);
        if (reason != null) return StatCollector.translateToLocal(LANG + "blocked." + reason);
        String step;
        if (!check.isActive() || !check.scanned) step = "checking";
        else if (check.missing == 0 && check.wrong == 0) step = check.unloaded > 0 ? "unloaded" : "complete";
        else if (!check.buildable()) step = "kept";
        else if (check.missing == 0) step = ProjectorClient.quick() ? "kept" : "blocked";
        else {
            String hatches = missingHatches();
            if (!hatches.isEmpty()) return hatches;
            if (ProjectorClient.quick()) return StatCollector.translateToLocal(ProjectorClient.LANG + "quick.ready");
            step = "ready";
        }
        return StatCollector.translateToLocal(LANG + "next." + step);
    }

    public static class CachedText implements Supplier<String> {

        private static final int TICKS = 4;
        private final Supplier<String> build;
        private ProjectorPlan plan;
        private String text;
        private int builtAt, revision;

        public CachedText(Supplier<String> build) {
            this.build = build;
        }

        @Override
        public String get() {
            int now = Minecraft.getMinecraft().ingameGUI.getUpdateCounter();
            if (text == null || plan != ProjectorClient.plan
                || revision != pictureRevision
                || now - builtAt >= TICKS
                || now < builtAt) {
                revision = pictureRevision;
                plan = ProjectorClient.plan;
                builtAt = now;
                text = build.get();
            }
            return text;
        }
    }

    // Half transparent text would leave holes in the picture, so the panel writes its own opacity over them.
    public static class PanelShape extends Widget<PanelShape> {

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            GlStateManager.colorMask(false, false, false, true);
            AE2PanelPainter.panelBackground(this, BODY, 0)
                .draw(context, 0, 0, getArea().width, getArea().height, widgetTheme.getTheme());
            GlStateManager.colorMask(true, true, true, true);
        }
    }

    public static class DragBar extends Widget<DragBar> implements Interactable {

        private int grabX, grabY;
        private boolean dragging;

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            AE2Icon.DRAG_HANDLE.drawIcon(
                context,
                widgetTheme.getTheme(),
                AE2Look.of(this),
                WIDTH - PAD - ICON,
                PAD + (LINE - ICON) / 2,
                true);
        }

        @Override
        public @NotNull Result onMousePressed(int mouseButton) {
            if (mouseButton != 0) return Result.IGNORE;
            ModularPanel panel = getPanel();
            float scale = hudScale(panel);
            Area area = panel.getArea();
            grabX = getContext().getAbsMouseX() - area.x
                - Math.round((float) ClientConfig.projector.hudX * area.width * (1 - scale));
            grabY = getContext().getAbsMouseY() - area.y
                - Math.round((float) ClientConfig.projector.hudY * area.height * (1 - scale));
            dragging = true;
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int mouseButton, long timeSinceClick) {
            if (!dragging || mouseButton != 0) return;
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
            if (!dragging || mouseButton != 0) return false;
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
        private boolean waitForHold = ClientConfig.projector.toggleHud;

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

        // MUI2 only tells the widget under the mouse about a release, so a drag that ends elsewhere is saved here.
        @Override
        public void onUpdate() {
            super.onUpdate();
            if (!getContext().isFocused()) ProjectorHistory.finishTyping();
            if (moved && !Mouse.isButtonDown(0)) saveConfig(false);
            boolean pressed = held();
            if (ClientConfig.projector.toggleHud) waitForHold = true;
            else if (pressed) waitForHold = false;
            if (!shown() || !waitForHold && !pressed && !getContext().isFocused()) close();
        }

        @Override
        public boolean onKeyPressed(char typedChar, int keyCode) {
            if (ProjectorInput.historyKey(keyCode)) {
                if (getContext().isFocused()) super.onKeyPressed(typedChar, keyCode);
                else ProjectorInput.restore(keyCode);
                return true;
            }
            if (keyCode == Keyboard.KEY_ESCAPE) {
                if (Keyboard.isRepeatEvent()) return true;
                if (getContext().isFocused()) {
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
            ProjectorBuildRequest.reset();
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
