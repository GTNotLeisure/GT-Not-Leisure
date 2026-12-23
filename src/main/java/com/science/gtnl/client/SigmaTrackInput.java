package com.science.gtnl.client;

import static com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.KEY;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.NumberEntryWidget;
import com.gtnllib.gui.widget.StepSlider;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.gtnllib.utils.Vec3d;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.hud.FloatingPanel;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Generator;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Kind;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Route;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaBECFabryPerotResonator;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.Action;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.Edit;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaSupply;
import com.science.gtnl.common.packet.SigmaTrackPacket;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class SigmaTrackInput {

    private static final FloatingPanel FLOATING = new FloatingPanel();
    private static final Kind[] TOOLS = Kind.values();
    private static final SigmaGizmo GIZMO = new SigmaGizmo();
    private static final int PANEL = 208;
    private static final String[] AXES = { "§cX", "§aY", "§bZ" };
    private static final Map<Control, Integer> edits = new LinkedHashMap<>();
    private static int editRevision, editAge;
    private static Control submitted;
    private static int submittedValue;

    private record Control(Action action, int index, int axis) {}

    private static WeakReference<SigmaBECFabryPerotResonator> focus = new WeakReference<>(null);
    private static int tool, timer, lastCount;
    private static long first, second;
    private static List<ItemStack> costs = List.of();
    private static boolean pending;
    private static int tab, target, rings, walls;
    private static boolean debug, flexible, showPath = true;
    private static int fieldDensity = 1;
    private static Generator cachedPreview;
    private static Route previewRoute;
    private static int previewRevision;

    public static boolean pathVisible() {
        return showPath;
    }

    public static int fieldDensity() {
        return fieldDensity;
    }

    public static int selected(SigmaCalibration track) {
        var machine = focus.get();
        return machine != null && machine.calibration() == track ? GIZMO.selected() : -1;
    }

    public static Route prediction(SigmaCalibration track) {
        int selected = selected(track);
        if (selected < 0 || selected >= track.sources()
            .size()) return track.route();
        Generator source = GIZMO.selectedSource(track);
        if (source == track.sources()
            .get(selected)) return track.route();
        if (source != cachedPreview || previewRevision != track.revision()) {
            List<Generator> temp = new ArrayList<>(track.sources());
            temp.set(selected, source);
            previewRoute = MagneticTrack.trace(track.puzzle(), temp)
                .forAttempt(track.nextAttempt());
            cachedPreview = source;
            previewRevision = track.revision();
        }
        return previewRoute;
    }

    public static void capture(SigmaBECFabryPerotResonator machine) {
        Minecraft client = Minecraft.getMinecraft();
        if (!MagneticTrack.inside(
            SigmaCalibration.eye(client.thePlayer, machine.getBaseMetaTileEntity(), machine.getExtendedFacing())))
            return;
        if (focus.get() != machine) {
            focus = new WeakReference<>(machine);
            GIZMO.select(-1);
            pending = false;
            FLOATING.invalidate();
            FLOATING.takeFocus();
            clearEdits();
            debug = machine.calibration()
                .hasReference();
            selectTool(0);
            tab = 0;
            var settings = machine.calibration()
                .settings();
            target = settings.target();
            rings = settings.rings();
            walls = settings.walls();
            flexible = settings.flexible();
        }
        if (ModularScreen.getCurrent() instanceof Editor) GIZMO.capture();
    }

    public static boolean active() {
        return current() != null;
    }

    private static SigmaBECFabryPerotResonator current() {
        Minecraft client = Minecraft.getMinecraft();
        SigmaBECFabryPerotResonator machine = focus.get();
        if (machine == null || !machine.isValid()
            || !machine.isProjecting()
            || client.thePlayer == null
            || machine.getBaseMetaTileEntity()
                .getWorld() != client.theWorld
            || !MagneticTrack.inside(
                SigmaCalibration.eye(client.thePlayer, machine.getBaseMetaTileEntity(), machine.getExtendedFacing())))
            return null;
        return machine;
    }

    private static Vec3d eye(SigmaBECFabryPerotResonator machine) {
        return SigmaCalibration.eye(SigmaCamera.viewer(), machine.getBaseMetaTileEntity(), machine.getExtendedFacing());
    }

    public static Generator preview(int index, SigmaCalibration track) {
        return index == selected(track) ? GIZMO.selectedSource(track)
            : track.sources()
                .get(index);
    }

    public static boolean hoveringNoise(SigmaBECFabryPerotResonator machine) {
        Minecraft client = Minecraft.getMinecraft();
        return ModularScreen.getCurrent() instanceof Editor && current() == machine
            && GIZMO.hovering(
                machine.calibration(),
                eye(machine),
                Mouse.getX() / (float) client.displayWidth,
                Mouse.getY() / (float) client.displayHeight);
    }

    public static void stock(int kind, long a, long b) {
        if (kind != tool) return;
        first = a;
        second = b;
    }

    private static void selectTool(int i) {
        tool = i;
        costs = SigmaSupply.materials(TOOLS[tool]);
        first = second = 0;
        timer = 0;
    }

    public static void send(Action action, int index, int axis, int value) {
        SigmaBECFabryPerotResonator machine = current();
        if (machine == null) return;
        var track = machine.calibration();
        ScienceNotLeisure.network.sendToServer(
            new SigmaTrackPacket(
                machine.getBaseMetaTileEntity(),
                new Edit(action, index, axis, value, track.revision())));
        if (action == Action.PLACE) {
            pending = true;
            lastCount = track.sources()
                .size();
        }
        if (action == Action.PLACE || action == Action.REMOVE) timer = 1;
    }

    @SubscribeEvent
    public static void key(InputEvent.KeyInputEvent event) {
        Minecraft client = Minecraft.getMinecraft();
        if (client.currentScreen == null && !Keyboard.isRepeatEvent()
            && Keyboard.getEventKeyState()
            && Keyboard.getEventKey() == Keyboard.KEY_LMENU
            && current() != null) {
            tab = 0;
            ClientGUI.open(new Editor());
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        SigmaBECFabryPerotResonator machine = current();
        if (machine == null) {
            clearEdits();
            focus.clear();
            FLOATING.invalidate();
            GIZMO.select(-1);
            pending = false;
            return;
        }
        if (Minecraft.getMinecraft().currentScreen == null) FLOATING.update();
        int count = machine.calibration()
            .sources()
            .size();
        if (pending && count > lastCount) {
            GIZMO.select(count - 1);
            tab = 0;
            pending = false;
        }
        if (GIZMO.selected() >= count) GIZMO.select(-1);
        flushEdits(machine.calibration());
        if (--timer <= 0) {
            timer = 20;
            send(Action.STOCK, tool, 0, 0);
        }
    }

    @SubscribeEvent
    public static void overlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft client = Minecraft.getMinecraft();
        if (client.currentScreen != null || client.gameSettings.hideGUI || client.gameSettings.showDebugInfo) return;
        SigmaBECFabryPerotResonator machine = current();
        if (machine != null)
            FLOATING.draw(event.resolution, event.partialTicks, ScreenThemes.projector(), () -> panel(machine, false));
    }

    private static String text(String key, Object... args) {
        return StatCollector.translateToLocalFormatted(KEY + key, args);
    }

    private static boolean enough() {
        return !costs.isEmpty() && first >= costs.get(0).stackSize
            && (costs.size() < 2 || second >= costs.get(1).stackSize);
    }

    public static void translate(int index, Vec3d position) {
        submit(
            Action.TRANSLATE,
            index,
            0,
            (int) Math.round(position.x() * 1000),
            (int) Math.round(position.y() * 1000),
            (int) Math.round(position.z() * 1000));
    }

    private static void submit(Action action, int index, int axis, int value, int y, int z) {
        var machine = current();
        if (machine == null) return;
        var edit = new Edit(
            action,
            index,
            axis,
            value,
            machine.calibration()
                .revision(),
            y,
            z);
        ScienceNotLeisure.network.sendToServer(new SigmaTrackPacket(machine.getBaseMetaTileEntity(), edit));
    }

    private static void command(Action action) {
        if (action == Action.CLEAR || action == Action.REFRESH) {
            clearEdits();
            GIZMO.select(-1);
            pending = false;
            tab = 0;
        }
        if (action == Action.REFERENCE) {
            GIZMO.select(-1);
            showPath = true;
        }
        if (action == Action.REFRESH) submit(action, target, rings, walls, flexible ? 1 : 0, 0);
        else send(action, 0, 0, 0);
    }

    private static AE2Button button(String key, Runnable callback) {
        return new AE2Button(() -> text(key), callback).expanded()
            .height(16);
    }

    private static Flow column() {
        return Flow.column()
            .width(PANEL - 12)
            .coverChildrenHeight()
            .childPadding(2)
            .crossAxisAlignment(Alignment.CrossAxis.START);
    }

    private static float scale(ModularPanel panel) {
        var area = panel.getScreen()
            .getScreenArea();
        return Math.min(1, Math.min(area.width * 0.39f / (PANEL + FloatingPanel.SIDEBAR), (area.height - 12f) / 248));
    }

    private static ModularPanel panel(SigmaBECFabryPerotResonator machine, boolean interactive) {
        var track = machine.calibration();
        int left = interactive ? FloatingPanel.SIDEBAR : 0;
        ModularPanel panel = FloatingPanel.panel("sigma_track", left, PANEL)
            .left(6)
            .top(6);
        panel.transform((widget, stack) -> PanelScale.scaleAround(stack, scale(panel), 0, 0));
        Flow content = Flow.column()
            .pos(left, 0)
            .width(PANEL)
            .coverChildrenHeight()
            .padding(6)
            .childPadding(2)
            .collapseDisabledChild()
            .crossAxisAlignment(Alignment.CrossAxis.START);
        content.child(IKey.dynamic(() -> {
            var route = prediction(track);
            return text(
                "hud",
                track.settings()
                    .target(),
                route.grade(),
                route.score(),
                route.passed(),
                track.puzzle()
                    .gates()
                    .size(),
                text(route.status()));
        })
            .asWidget()
            .widthRel(1)
            .height(12));
        if (!interactive) {
            content.child(
                IKey.lang(KEY + "hint")
                    .asWidget()
                    .widthRel(1)
                    .height(12));
            return panel.child(content);
        }
        panel.child(
            new VerticalButtonBar().add(FloatingPanel.page(AE2Icon.EDIT, KEY + "main", () -> tab == 0, () -> tab = 0))
                .add(FloatingPanel.page(AE2Icon.LAYERS, KEY + "sources", () -> tab == 1, () -> tab = 1))
                .add(FloatingPanel.page(AE2Icon.GEAR, KEY + "puzzle", () -> tab == 2, () -> tab = 2))
                .add(FloatingPanel.page(AE2Icon.VISIBLE, KEY + "view", () -> tab == 3, () -> tab = 3)));
        content.child(main(track).setEnabledIf(w -> tab == 0));
        content.child(sources(track).setEnabledIf(w -> tab == 1));
        content.child(settings(track).setEnabledIf(w -> tab == 2));
        content.child(view(track).setEnabledIf(w -> tab == 3));
        content.child(
            FloatingPanel.row(16)
                .child(button("undo", () -> command(Action.UNDO)))
                .child(button("redo", () -> command(Action.REDO)))
                .child(
                    new AE2Button(
                        () -> text(
                            track.applied()
                                .score() == 0 ? "launch" : "again"),
                        () -> command(Action.LAUNCH)).available(() -> edits.isEmpty() && submitted == null)
                            .size(95, 16)));
        return panel.child(content);
    }

    private static Flow main(SigmaCalibration track) {
        Flow content = column();
        content.child(IKey.dynamic(() -> {
            Route route = prediction(track);
            return text(
                "summary",
                route.speedPercent(),
                route.powerPercent(),
                route.naniteCap(),
                route.storageLitresPerEU());
        })
            .asWidget()
            .widthRel(1)
            .height(12));
        content.child(scoring(track));
        Flow tools = FloatingPanel.row(16);
        for (int i = 0; i < TOOLS.length; i++) {
            int index = i;
            tools.child(button("tool" + i, () -> selectTool(index)).selected(() -> tool == index));
        }
        content.child(tools);
        for (int i = 0; i < 2; i++) content.child(material(i));
        content.child(
            new AE2Button(
                () -> text(
                    "deploy",
                    track.sources()
                        .size()),
                () -> send(Action.PLACE, tool, 0, 0))
                    .available(
                        () -> !track.hasReference() && enough()
                            && track.sources()
                                .size() < SigmaCalibration.LIMIT)
                    .widthRel(1)
                    .height(16));
        addInspector(content, track);
        return content;
    }

    private static IWidget scoring(SigmaCalibration track) {
        return IKey.dynamic(() -> {
            Route route = prediction(track);
            String distance = route.score() == 0 ? "—"
                : Double.toString(Math.round(route.missDistance() * 1000) / 1000.0);
            return text("scoring", track.attempts(), distance, route.precision(), route.attemptBonus());
        })
            .asWidget()
            .widthRel(1)
            .height(12);
    }

    private static Flow sources(SigmaCalibration track) {
        Flow content = column();
        content.child(
            IKey.lang(KEY + "sources")
                .asWidget()
                .widthRel(1)
                .height(12));
        for (int row = 0; row < 2; row++) {
            Flow list = FloatingPanel.row(16);
            for (int i = row * 4; i < row * 4 + 4; i++) {
                int index = i;
                list.child(
                    new AE2Button(
                        () -> index >= track.sources()
                            .size() ? "—"
                                : "#" + (index + 1)
                                    + " "
                                    + text(
                                        "tool" + track.sources()
                                            .get(index)
                                            .kind()
                                            .ordinal()),
                        () -> {
                            GIZMO.select(index);
                            tab = 0;
                        }).available(
                            () -> index < track.sources()
                                .size())
                            .selected(() -> index == GIZMO.selected())
                            .expanded()
                            .height(16));
            }
            content.child(list);
        }
        content.child(
            FloatingPanel.row(16)
                .child(
                    button("clear", () -> command(Action.CLEAR)).available(
                        () -> !track.sources()
                            .isEmpty())));
        return content;
    }

    private static void addInspector(Flow content, SigmaCalibration track) {
        Flow modes = FloatingPanel.row(16);
        for (var mode : SigmaGizmo.Mode.values()) {
            modes.child(button(mode.key(), () -> GIZMO.mode(mode)).selected(() -> GIZMO.mode() == mode));
        }
        content.child(modes);
        content.child(
            FloatingPanel.row(16)
                .child(IKey.dynamic(() -> {
                    Generator source = GIZMO.selectedSource(track);
                    return source == null ? text("select")
                        : "#" + (GIZMO.selected() + 1)
                            + "  "
                            + text(
                                "tool" + source.kind()
                                    .ordinal());
                })
                    .asWidget()
                    .size(121, 16))
                .child(button("remove", () -> {
                    send(Action.REMOVE, GIZMO.selected(), 0, 0);
                    GIZMO.select(-1);
                }).available(() -> GIZMO.selectedSource(track) != null)));
        content.child(adjust(track, Action.STRENGTH, "strength", -4500, 4500, 10, 100));
        content.child(adjust(track, Action.RADIUS, "radius", 800, 6000, 100, 500));
        content.child(triple(track, Action.POSITION, "position"));
        content.child(triple(track, Action.ANGLE, "angles"));
    }

    private static Flow settings(SigmaCalibration track) {
        Flow content = column().collapseDisabledChild();
        content.child(
            IKey.dynamic(() -> text("target", target))
                .asWidget()
                .widthRel(1)
                .height(12));
        content.child(
            new StepSlider().range(0, 100, 100)
                .milestones(10)
                .wheel(true)
                .value(() -> target, v -> target = (int) Math.round(v))
                .format(v -> String.valueOf(Math.round(v)))
                .widthRel(1)
                .height(22));
        content.child(
            FloatingPanel.row(16)
                .child(
                    new AE2Button(
                        () -> text("rings", rings == -1 ? text("auto") : rings),
                        () -> rings = rings == 2 ? -1 : rings + 1).expanded()
                            .height(16))
                .child(
                    new AE2Button(
                        () -> text("walls", walls == -1 ? text("auto") : walls),
                        () -> walls = walls == 5 ? -1 : walls + 1).expanded()
                            .height(16)));
        content.child(
            FloatingPanel.row(16)
                .child(button("strict", () -> flexible = false).selected(() -> !flexible))
                .child(button("flexible", () -> flexible = true).selected(() -> flexible)));
        content.child(
            FloatingPanel.row(16)
                .child(button("generate", () -> command(Action.REFRESH))));
        var player = Minecraft.getMinecraft().thePlayer;
        if (SigmaCalibration.canDebug(player)) {
            Flow row = FloatingPanel.row(16)
                .child(button("debug", () -> debug = !debug).selected(() -> debug));
            row.child(
                button("reference", () -> command(Action.REFERENCE)).available(() -> debug && !track.hasReference()));
            if (player.capabilities.isCreativeMode)
                row.child(button("restock", () -> command(Action.RESTOCK)).available(() -> debug));
            content.child(row);
        }
        content.child(
            IKey.lang(KEY + "reserved")
                .asWidget()
                .widthRel(1)
                .height(14)
                .setEnabledIf(w -> track.hasReference()));
        return content;
    }

    private static Flow view(SigmaCalibration track) {
        Flow content = column();
        content.child(
            FloatingPanel.row(16)
                .child(button("preview", () -> showPath = !showPath).selected(() -> showPath))
                .child(
                    new AE2Button(() -> text("vectors" + fieldDensity), () -> fieldDensity = (fieldDensity + 1) % 3)
                        .selected(() -> fieldDensity != 0)
                        .expanded()
                        .height(16)));
        Flow cameras = FloatingPanel.row(16);
        for (var preset : SigmaCamera.View.values()) {
            cameras.child(
                button(preset.key(), () -> SigmaCamera.set(preset, current()))
                    .selected(() -> SigmaCamera.view() == preset));
        }
        content.child(cameras);
        content.child(IKey.dynamic(() -> {
            var p = track.puzzle();
            var route = prediction(track);
            double energy = 0;
            for (int i = 0; i < track.sources()
                .size(); i++) energy += preview(i, track).energy();
            return text(
                "metrics",
                p.noise()
                    .size(),
                Math.round(route.span() * 100) / 100.0,
                Math.round(route.seconds() * 100) / 100.0,
                Math.round(energy * 1000) / 1000.0);
        })
            .asWidget()
            .widthRel(1)
            .height(32));
        content.child(IKey.dynamic(() -> {
            var route = prediction(track);
            return text(
                "stats",
                track.settings()
                    .target(),
                route.grade(),
                route.score(),
                route.speedPercent(),
                route.powerPercent(),
                route.naniteCap(),
                route.freeContaminants(),
                route.tolerance(),
                route.storageLitresPerEU());
        })
            .asWidget()
            .widthRel(1)
            .height(38));
        content.child(scoring(track));
        content.child(IKey.dynamic(() -> {
            Route route = prediction(track);
            return text("boost", route.autonomousSpeedPercent(), route.computation(1024, 1));
        })
            .asWidget()
            .widthRel(1)
            .height(22));
        content.child(
            IKey.dynamic(
                () -> text(
                    "settled",
                    track.applied()
                        .grade(),
                    track.applied()
                        .score(),
                    track.applied()
                        .storageLitresPerEU()))
                .asWidget()
                .widthRel(1)
                .height(15));
        return content;
    }

    private static Flow material(int index) {
        IDrawable icon = (context, x, y, w, h, style) -> {
            if (costs.size() > index) new ItemDrawable(costs.get(index)).draw(context, x, y, w, h, style);
        };
        return FloatingPanel.row(16)
            .child(
                icon.asWidget()
                    .size(16))
            .child(
                IKey.dynamic(
                    () -> costs.size() > index ? costs.get(index)
                        .getDisplayName() : "")
                    .asWidget()
                    .size(119, 16))
            .child(IKey.dynamic(() -> {
                if (costs.size() <= index) return "";
                int required = costs.get(index).stackSize;
                long have = index == 0 ? first : second;
                return (have >= required ? "§a" : "§c") + text("stock", have, required);
            })
                .asWidget()
                .alignment(Alignment.CenterRight)
                .expanded()
                .height(16));
    }

    private static void clearEdits() {
        edits.clear();
        submitted = null;
    }

    // Collapse wheel bursts and partial text edits while the previous revision is in flight.
    private static void flushEdits(SigmaCalibration track) {
        if (submitted != null) {
            if (track.revision() == editRevision && ++editAge < 10) return;
            if (track.revision() != editRevision + 1) edits.clear();
            submitted = null;
        }
        while (!edits.isEmpty()) {
            Control next = edits.keySet()
                .iterator()
                .next();
            int value = edits.remove(next);
            if (next.index() != GIZMO.selected() || next.index() < 0
                || next.index() >= track.sources()
                    .size())
                continue;
            Generator source = track.sources()
                .get(next.index());
            if (units(source, next.action(), next.axis()) == value) continue;
            submitted = next;
            submittedValue = value;
            editRevision = track.revision();
            editAge = 0;
            send(next.action(), next.index(), next.axis(), value);
            break;
        }
    }

    private static int units(Generator source, Action action, int axis) {
        double value = switch (action) {
            case STRENGTH -> source.strength();
            case RADIUS -> source.radius();
            case POSITION -> SigmaCalibration.component(source.center(), axis);
            case ANGLE -> SigmaCalibration.component(source.angles(), axis);
            default -> throw new IllegalArgumentException("Invalid numeric control");
        };
        return (int) Math.round(value * 1000);
    }

    private static NumberEntryWidget entry(SigmaCalibration track, Action action, int axis, int min, int max, int step,
        int fast) {
        var field = FloatingPanel.number()
            .arrows(false)
            .decimalPlaces(3)
            .bounds(min, max)
            .fineStep(() -> GuiScreen.isShiftKeyDown() ? fast : step)
            .follow(() -> {
                Generator source = GIZMO.selectedSource(track);
                if (source == null) return Math.max(min, 0);
                Control key = new Control(action, GIZMO.selected(), axis);
                return edits.getOrDefault(
                    key,
                    key.equals(submitted) && track.revision() == editRevision ? submittedValue
                        : units(source, action, axis));
            })
            .onChange(v -> edits.put(new Control(action, GIZMO.selected(), axis), (int) v));
        field.available(() -> {
            Generator g = GIZMO.selectedSource(track);
            return g != null && (action != Action.RADIUS || g.kind() != Kind.WIRE);
        });
        return field;
    }

    private static Flow adjust(SigmaCalibration track, Action action, String label, int min, int max, int step,
        int fast) {
        var field = entry(track, action, 0, min, max, step, fast);
        return FloatingPanel.row(16)
            .child(
                IKey.lang(KEY + label)
                    .asWidget()
                    .size(41, 16))
            .child(
                new AE2Button(() -> "−", () -> field.step(-1)).repeat()
                    .available(field::isAvailable)
                    .size(16, 16))
            .child(field.size(115, 16))
            .child(
                new AE2Button(() -> "+", () -> field.step(1)).repeat()
                    .available(field::isAvailable)
                    .size(16, 16));
    }

    private static Flow triple(SigmaCalibration track, Action action, String label) {
        boolean position = action == Action.POSITION;
        Flow row = FloatingPanel.row(16)
            .child(
                IKey.lang(KEY + label)
                    .asWidget()
                    .size(32, 16)
                    .tooltipShowUpTimer(0)
                    .tooltipBuilder(tooltip -> tooltip.addLine(text("steps"))));
        for (int axis = 0; axis < 3; axis++) {
            int max = position ? (int) SigmaCalibration.component(MagneticTrack.BOUNDS, axis) * 1000 : 180000;
            row.child(
                IKey.str(AXES[axis])
                    .asWidget()
                    .size(7, 16));
            row.child(
                entry(track, action, axis, -max, max, position ? 500 : 15000, position ? 2000 : 45000).size(43, 16));
        }
        return row;
    }

    public static class Editor extends ModularScreen {

        private static final int MODE_BUTTON = 0;
        private static final int DRAG_BUTTON = 1;
        private int lastTab = -1;
        private boolean reference;

        public Editor() {
            super(ScienceNotLeisure.MODID, panel(current(), true));
            useTheme(ScreenThemes.projector());
            drawDarkBackground(false);
            pausesGame(false);
        }

        @Override
        public void onUpdate() {
            super.onUpdate();
            var machine = current();
            if (machine == null) {
                close();
                return;
            }
            boolean hasReference = machine.calibration()
                .hasReference();
            if (lastTab != tab || reference != hasReference) {
                lastTab = tab;
                reference = hasReference;
                getMainPanel().scheduleResize();
            }
        }

        @Override
        public boolean onKeyPressed(char c, int key) {
            if (key == Keyboard.KEY_ESCAPE && GIZMO.dragging()) {
                GIZMO.cancel();
                return true;
            }
            if (key == Keyboard.KEY_LMENU || key == Keyboard.KEY_ESCAPE && !getContext().isFocused()) {
                close();
                return true;
            }
            if (GuiScreen.isCtrlKeyDown() && (key == Keyboard.KEY_Z || key == Keyboard.KEY_Y)) {
                if (!Keyboard.isRepeatEvent()) command(key == Keyboard.KEY_Z ? Action.UNDO : Action.REDO);
                return true;
            }
            if (!getContext().isFocused() && !GuiScreen.isCtrlKeyDown()) {
                for (var mode : SigmaGizmo.Mode.values()) {
                    if (mode.code() != key) continue;
                    GIZMO.mode(mode);
                    tab = 0;
                    return true;
                }
            }
            return super.onKeyPressed(c, key);
        }

        @Override
        public void drawScreen() {
            SigmaBECFabryPerotResonator machine = current();
            if (machine == null) return;
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT);
            try {
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                GIZMO.draw(
                    machine.calibration(),
                    eye(machine),
                    Minecraft.getMinecraft().fontRenderer,
                    getScreenArea().width,
                    getScreenArea().height,
                    getContext().getAbsMouseX(),
                    getContext().getAbsMouseY());
            } finally {
                GL11.glPopAttrib();
            }
            super.drawScreen();
        }

        @Override
        public boolean onMousePressed(int button) {
            SigmaBECFabryPerotResonator machine = current();
            if (machine == null || getMainPanel().isAnyHovered()) return super.onMousePressed(button);
            if (button == MODE_BUTTON) {
                if (!GIZMO.dragging()) GIZMO.toggle();
                return true;
            }
            if (button != DRAG_BUTTON) return super.onMousePressed(button);
            GIZMO.press(machine.calibration(), eye(machine), getContext().getAbsMouseX(), getContext().getAbsMouseY());
            if (GIZMO.selected() >= 0) tab = 0;
            return true;
        }

        @Override
        public boolean onMouseDrag(int button, long elapsed) {
            SigmaBECFabryPerotResonator machine = current();
            if (button == DRAG_BUTTON && machine != null && GIZMO.dragging()) {
                GIZMO.drag(
                    machine.calibration(),
                    eye(machine),
                    getContext().getAbsMouseX(),
                    getContext().getAbsMouseY());
                return true;
            }
            return super.onMouseDrag(button, elapsed);
        }

        @Override
        public boolean onMouseRelease(int button) {
            var machine = current();
            if (button == DRAG_BUTTON && machine != null && GIZMO.dragging()) {
                GIZMO.release(machine.calibration());
                return true;
            }
            return super.onMouseRelease(button);
        }

        @Override
        public void onClose() {
            GIZMO.cancel();
            SigmaCamera.reset();
            super.onClose();
        }
    }
}
