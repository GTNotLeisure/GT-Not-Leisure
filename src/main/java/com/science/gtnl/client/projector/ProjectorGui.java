package com.science.gtnl.client.projector;

import static com.science.gtnl.client.projector.ProjectorWidgets.BUTTON;
import static com.science.gtnl.client.projector.ProjectorWidgets.CONTROL;
import static com.science.gtnl.client.projector.ProjectorWidgets.LINE;
import static com.science.gtnl.client.projector.ProjectorWidgets.MENU;
import static com.science.gtnl.client.projector.ProjectorWidgets.SMALL;
import static com.science.gtnl.client.projector.ProjectorWidgets.WARNING;
import static com.science.gtnl.client.projector.ProjectorWidgets.column;
import static com.science.gtnl.client.projector.ProjectorWidgets.enumLabel;
import static com.science.gtnl.client.projector.ProjectorWidgets.text;
import static com.science.gtnl.client.projector.ProjectorWidgets.trim;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.factory.PlayerInventoryGuiData;
import com.cleanroommc.modularui.factory.inventory.InventoryTypes;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.RichTooltip;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.client.fx.world.FxBlockMesh;
import com.gtnllib.gui.layout.PanelScale;
import com.gtnllib.gui.theme.AE2Theme;
import com.gtnllib.gui.theme.PaletteThemes;
import com.gtnllib.gui.theme.ae2.AE2ButtonPainter;
import com.gtnllib.gui.theme.ae2.AE2Draw;
import com.gtnllib.gui.theme.ae2.AE2Icon;
import com.gtnllib.gui.theme.ae2.AE2Look;
import com.gtnllib.gui.theme.ae2.AE2PanelPainter;
import com.gtnllib.gui.theme.ae2.AE2Variant;
import com.gtnllib.gui.widget.AE2Button;
import com.gtnllib.gui.widget.FadingNotice;
import com.gtnllib.gui.widget.IconButton;
import com.gtnllib.gui.widget.IconRowList;
import com.gtnllib.gui.widget.ListRow;
import com.gtnllib.gui.widget.PageTabs;
import com.gtnllib.gui.widget.VerticalButtonBar;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.projector.ProjectorGuide.Action;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.item.items.MultiblockProjector;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorServer;
import com.science.gtnl.common.projector.ProjectorSimulation;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;
import com.science.gtnl.common.projector.ProjectorStructure.Material;
import com.science.gtnl.common.projector.ProjectorStructure.Problem;
import com.science.gtnl.config.ClientConfig;
import com.science.gtnl.config.ClientConfig.Projector.LayerStart;
import com.science.gtnl.config.ConfigRegistry;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorGui extends ModularPanel {

    public static final String LANG = "gtnl.projector.gui.";
    public static final int MACHINES = 0, PARAMETERS = 1, HATCHES = 2, MATERIALS = 3;
    private static final int SETTINGS = 4, CHUNKS = 5;
    private static final String NAME = "multiblock_projector", CUT = "...";
    private static final int WIDTH = MultiblockProjector.GUI_WIDTH, HEIGHT = MultiblockProjector.GUI_HEIGHT;
    private static final int BODY_LEFT = VerticalButtonBar.WIDTH - VerticalButtonBar.OVERLAP,
        BODY_RIGHT = AE2Theme.PAGE_TAB_SIZE - AE2Theme.PAGE_TAB_INSET, PAD = 8, TOP = 6, TABS_TOP = 22,
        STATUS_INSET = 5, REFRESH_TICKS = 20, NOTICE_MILLIS = 3000, SENT_KEPT = 4;
    private static final int CONTENT_WIDTH = WIDTH - BODY_LEFT - BODY_RIGHT - 2 * PAD,
        CONTENT_HEIGHT = HEIGHT - TOP - PAD, BODY_HEIGHT = CONTENT_HEIGHT - LINE - 4;
    public static final int RIGHT_WIDTH = 176, PAGE_HEIGHT = BODY_HEIGHT - LINE - BUTTON - 8;
    private static final int PREVIEW_WIDTH = CONTENT_WIDTH - RIGHT_WIDTH - 6;
    private static final String[] TAB_NAMES = { "tab_machines", "tab_parameters", "tab_hatches", "tab_materials",
        "settings", "tab_chunks" };
    private static final AE2Icon[] TAB_ICONS = { AE2Icon.BLOCK, AE2Icon.EDIT, AE2Icon.PROCESSOR, AE2Icon.FILE };
    private static LayerStart lastLayerStart;
    private static int lastPage = -1, lastLayerMachine, lastLayer = ProjectorPreviewWidget.ALL_LAYERS;

    public final ProjectorPlan working;
    public final ProjectorHatchPage hatches;
    public AE2Look look;
    public AE2Variant variant;
    public int muted, wellWidth;
    public boolean configChanged;
    private final int location;
    private ProjectorPlan stored;
    private ProjectorPlan placement;
    private final List<NBTTagCompound> sent = new ArrayList<>();
    private NBTTagCompound seen;
    private final ProjectorHistory history;
    private String themeId;
    private final ProjectorPreviewWidget preview;
    private final ProjectorMachineTab machines;
    private ProjectorParameterTab parameters;
    private final ProjectorSettings settings = new ProjectorSettings(RIGHT_WIDTH);
    private final ProjectorMaterialTab materials = new ProjectorMaterialTab(this);
    private ProjectorStructure shown;
    private int page, previousPage = PARAMETERS, ticks, positionedMachine;
    private final FadingNotice notice = new FadingNotice().duration(NOTICE_MILLIS);
    private boolean hasSelection, displayChosen, savedOnExit;
    private int selectedA, selectedB, selectedC;
    private int errorIndex = -1;
    private StatusStrip strip;

    private final StationRemote remote;

    public ProjectorGui(PlayerInventoryGuiData data, ProjectorStationSync sync) {
        super(NAME);
        remote = new StationRemote(this, sync);
        size(WIDTH, HEIGHT);
        PanelScale.bindCentered(this, () -> ClientConfig.projector.guiScale);
        background(AE2PanelPainter.panelBackground(this, BODY_LEFT, BODY_RIGHT)).disableThemeBackground(true)
            .disableHoverThemeBackground(true);
        EntityPlayer player = data.getPlayer();
        int index = data.getSlotIndex();
        location = data.getInventoryType() == InventoryTypes.BAUBLES ? -index - 1 : index + 1;
        stored = ProjectorPlan.read(data.getUsedItemStack());
        working = stored.copy();
        seen = planTag(data.getUsedItemStack());
        history = ProjectorHistory.open(location, working);
        positionedMachine = stored.machine;
        machines = new ProjectorMachineTab(this);
        refreshInventory(player);
        if (!working.hasMachine() && machines.firstCarried() > 0) switchMachine(machines.firstCarried());
        page = !working.hasMachine() ? MACHINES : lastPage >= 0 ? lastPage : PARAMETERS;
        int[] spot = ProjectorClient.takeSpot(working.machine);
        if (spot != null) {
            hasSelection = true;
            selectedA = spot[0];
            selectedB = spot[1];
            selectedC = spot[2];
            page = HATCHES;
        }
        preview = new ProjectorPreviewWidget(this::structure).selection(this::selectedCell, this::select)
            .history(history)
            .markers(() -> ClientConfig.projector.hatchOutlines || activePage() == HATCHES, working)
            .facing(() -> working.hasMachine() ? working.facing : null)
            .focusKind(() -> activePage() == MATERIALS ? materials.focusKind : -1);
        if (working.machine == lastLayerMachine && ClientConfig.projector.layerStart == lastLayerStart)
            preview.restoreLayer(lastLayer);
        hatches = new ProjectorHatchPage(this::structure, working, this::selectedCell, this::select)
            .facing(preview::previewFacing)
            .onFull(this::warn);
        buildContent();
    }

    private void buildContent() {
        themeId = ScreenThemes.projector();
        look = AE2Look.ofTheme(themeId);
        variant = look.variant();
        muted = look.listMuted();
        wellWidth = look.isAE2() ? RIGHT_WIDTH - IconRowList.AE2_SCROLL_COLUMN : RIGHT_WIDTH;
        child(
            column().pos(BODY_LEFT + PAD, TOP)
                .size(CONTENT_WIDTH, CONTENT_HEIGHT)
                .childPadding(4)
                .child(titleRow())
                .child(
                    Flow.row()
                        .size(CONTENT_WIDTH, BODY_HEIGHT)
                        .childPadding(6)
                        .child(previewColumn())
                        .child(sideColumn())));
        buildTabs();
        child(toolbar());
    }

    private void themeMenus() {
        int channelMenus = ProjectorParameterTab.CHANNEL_MENUS;
        String[] menus = new String[channelMenus + 6];
        for (int i = 0; i < channelMenus; i++) menus[i] = MENU + "channel_" + i;
        menus[channelMenus] = MENU + "hatch_tier";
        menus[channelMenus + 1] = MENU + "kind";
        menus[channelMenus + 2] = MENU + "variant";
        menus[channelMenus + 3] = MENU + "casing";
        menus[channelMenus + 4] = MENU + "block";
        menus[channelMenus + 5] = MENU + "build_style";
        AE2Theme.useMenuTheme(themeId, ScienceNotLeisure.MODID, NAME, menus);
    }

    public ModularScreen screen() {
        themeMenus();
        return new ModularScreen(ScienceNotLeisure.MODID, this) {

            @Override
            public void onClose() {
                super.onClose();
                closed();
            }
        }.useTheme(themeId);
    }

    public IDrawable well() {
        return AE2PanelPainter.well(this, wellWidth);
    }

    public IDrawable fullWell() {
        return AE2PanelPainter.well(this, RIGHT_WIDTH);
    }

    public int parameterRowWidth() {
        return Math.min(wellWidth, RIGHT_WIDTH - look.scrollbarWidth());
    }

    public ListRow controlRow(String key, Widget<?> control) {
        return new ListRow(() -> StatCollector.translateToLocal(key)).width(parameterRowWidth())
            .control(control, CONTROL, SMALL);
    }

    public ListRow header(String key) {
        return ListRow.header(() -> StatCollector.translateToLocal(key))
            .width(parameterRowWidth());
    }

    private IWidget titleRow() {
        return Flow.row()
            .size(CONTENT_WIDTH, LINE)
            .childPadding(8)
            .child(text(StatCollector.translateToLocal(LANG + "title")))
            .child(
                IKey.dynamic(this::summaryLine)
                    .asWidget()
                    .color(muted)
                    .textAlign(Alignment.CenterLeft)
                    .expanded()
                    .height(LINE));
    }

    private IWidget previewColumn() {
        strip = new StatusStrip();
        preview.covered(strip::shows);
        return column().size(PREVIEW_WIDTH, BODY_HEIGHT)
            .childPadding(4)
            .child(
                new ParentWidget<>().size(PREVIEW_WIDTH, BODY_HEIGHT - BUTTON - 4)
                    .child(
                        preview.hoverText(this::hoverLine)
                            .sizeRel(1f))
                    .child(
                        notice.left(4)
                            .right(4)
                            .bottom(4)
                            .height(12))
                    .child(guide().setEnabledIf(w -> !working.hasMachine()))
                    .child(statusIcon().setEnabledIf(w -> !strip.shows()))
                    .child(strip))
            .child(
                Flow.row()
                    .size(PREVIEW_WIDTH, BUTTON)
                    .childPadding(2)
                    .child(layerButton(AE2Icon.REMOVE, () -> {
                        if (GuiScreen.isShiftKeyDown()) preview.showAllLayers();
                        else preview.stepLayer(-1);
                    }).tooltipBuilder(lines -> lines.addLine(IKey.lang(LANG + "all_layers_hint"))))
                    .child(new LayerLabel())
                    .child(layerButton(AE2Icon.ADD, () -> preview.stepLayer(1)))
                    .child(
                        ProjectorWidgets
                            .mode(
                                () -> enumLabel(ProjectorClient.LANG + "display.", working.display),
                                this::cycleDisplay)
                            .expanded()
                            .height(BUTTON)));
    }

    private Widget<?> guide() {
        Flow lines = column().childPadding(4)
            .coverChildren()
            .center();
        for (int step = 1; step <= ProjectorHud.GUIDE_STEPS; step++) {
            int line = step;
            lines.child(
                IKey.dynamic(() -> ProjectorHud.guideLine(line))
                    .asWidget()
                    .color(muted)
                    .height(LINE));
        }
        return lines;
    }

    private IconButton layerButton(AE2Icon icon, Runnable step) {
        return preview.guide.bind(icon == AE2Icon.ADD ? Action.HIGHER : Action.LOWER, new IconButton(() -> icon, step))
            .repeat()
            .available(this::canStepLayers)
            .tooltipAutoUpdate(true)
            .tooltipBuilder(lines -> {
                if (!preview.canSlice()) lines.addLine(
                    EnumChatFormatting.RED
                        + StatCollector.translateToLocalFormatted(LANG + "too_big_to_slice", FxBlockMesh.MAX_BLOCKS));
            });
    }

    private boolean canStepLayers() {
        return working.display != ProjectorPlan.Display.BOX && !preview.showsChunks()
            && preview.canSlice()
            && shown != null
            && !shown.isEmpty();
    }

    private IWidget sideColumn() {
        ParentWidget<?> pages = new ParentWidget<>().size(RIGHT_WIDTH, PAGE_HEIGHT);
        pages.child(onPage(machines.build(), MACHINES));
        parameters = new ProjectorParameterTab(this);
        pages.child(onPage(parameters.build(), PARAMETERS));
        pages.child(onPage(new ProjectorHatchTab(this).build(), HATCHES));
        pages.child(onPage(materials.build(), MATERIALS));
        pages.child(onPage(settings, SETTINGS));
        pages.child(onPage(new ProjectorChunkTab(this, preview), CHUNKS));
        return column().size(RIGHT_WIDTH, BODY_HEIGHT)
            .childPadding(4)
            .child(
                new ParentWidget<>().size(RIGHT_WIDTH, LINE)
                    .child(
                        IKey.dynamic(this::pageTitle)
                            .asWidget()
                            .textAlign(Alignment.CenterLeft)
                            .sizeRel(1f)))
            .child(pages)
            .child(
                Flow.row()
                    .size(RIGHT_WIDTH, BUTTON)
                    .childPadding(2)
                    .child(
                        new AE2Button(this::projectLabel, this::project).expanded()
                            .addTooltipLine(StatCollector.translateToLocal(LANG + "save_hint"))
                            .height(BUTTON))
                    .child(
                        new AE2Button(this::buildLabel, this::build).available(this::canBuild)
                            .tooltipAutoUpdate(true)
                            .tooltipBuilder(lines -> {
                                if (remote.available()) lines.addLine(ProjectorStationGui.tr("direct_hint"));
                                String reason = guiBuildBlocked(GuiScreen.isShiftKeyDown());
                                if (reason != null) lines.addLine(
                                    EnumChatFormatting.RED
                                        + StatCollector.translateToLocal(ProjectorHud.LANG + "blocked." + reason));
                            })
                            .expanded()
                            .height(BUTTON)));
    }

    public Widget<?> clearButton() {
        return new IconButton(
            () -> ProjectorBuildRequest.armed(ProjectorBuildRequest.CLEAR_PLAN) ? AE2Icon.CHECKMARK : AE2Icon.CLOSE,
            this::clearPlan).selected(() -> ProjectorBuildRequest.armed(ProjectorBuildRequest.CLEAR_PLAN))
                .tooltipAutoUpdate(true)
                .tooltipBuilder(
                    lines -> lines.addLine(
                        StatCollector.translateToLocal(
                            ProjectorBuildRequest.armed(ProjectorBuildRequest.CLEAR_PLAN)
                                ? ProjectorHud.LANG + "confirm"
                                : LANG + "clear")));
    }

    private String pageTitle() {
        return StatCollector.translateToLocal(LANG + TAB_NAMES[activePage()]);
    }

    private void buildTabs() {
        PageTabs tabs = new PageTabs(this::activePage, this::openPage).excludeAreaInRecipeViewer(false);
        for (int i = 0; i < TAB_ICONS.length; i++) {
            int index = i;
            tabs.tab(() -> TAB_ICONS[index], () -> StatCollector.translateToLocal(LANG + TAB_NAMES[index]));
        }
        int x = WIDTH - BODY_RIGHT - AE2Theme.PAGE_TAB_INSET;
        child(tabs.pos(x, TABS_TOP));
        int top = TABS_TOP + TAB_ICONS.length * AE2Theme.PAGE_TAB_PITCH + 8;
        PageTabs tools = new PageTabs(() -> -1, index -> remote.open()).excludeAreaInRecipeViewer(false);
        tools.child(
            option(
                AE2Icon.CHUNKS,
                () -> StatCollector.translateToLocal(LANG + (preview.showsChunks() ? "hide_chunks" : "chunks")),
                step -> preview.toggleChunks(),
                preview::showsChunks).tooltipBuilder(lines -> {
                    lines.addLine(IKey.lang(LANG + "chunk_drag"));
                    lines.addLine(IKey.lang(LANG + "chunk_camera"));
                }));
        tools.child(option(AE2Icon.THEME, this::themeLabel, step -> {
            ClientConfig.projector.theme = ProjectorPlan.cycle(ClientConfig.projector.theme, step);
            configChanged = true;
        }, () -> false));
        tools.child(
            option(
                AE2Icon.GEAR,
                () -> StatCollector.translateToLocal(LANG + "settings"),
                step -> toggleSettings(),
                () -> activePage() == SETTINGS));
        tools.tab(() -> AE2Icon.REMOTE_TERMINAL, () -> ProjectorStationGui.tr("remote"));
        Widget<?> station = (Widget<?>) tools.getChildren()
            .get(
                tools.getChildren()
                    .size() - 1);
        station.setEnabledIf(widget -> remote.available());
        child(tools.pos(x, top));
    }

    private static IconButton option(AE2Icon icon, Supplier<String> tooltip, IntConsumer action,
        BooleanSupplier selected) {
        IconButton button = ProjectorWidgets.mode(() -> icon, tooltip, action);
        IDrawable frame = AE2ButtonPainter.pageTab(button, () -> icon, selected);
        return button.background(frame)
            .hoverBackground(frame)
            .disableHoverThemeBackground(true);
    }

    private String themeLabel() {
        String key = themeId == null ? "gtnllib.widget_gallery.theme.plain" : PaletteThemes.configurationValue(themeId);
        return StatCollector.translateToLocalFormatted(LANG + "theme", StatCollector.translateToLocal(key));
    }

    private class LayerLabel extends TextFieldWidget {

        private LayerLabel() {
            size(56, BUTTON);
            setTextAlignment(Alignment.Center);
            setPattern(Pattern.compile("[0-9]*"));
            setMaxLength(6);
            hintText(StatCollector.translateToLocal(LANG + "all_layers"));
            addTooltipLine(IKey.lang(LANG + "layer_input"));
            value(
                new StringValue.Dynamic(
                    () -> !canStepLayers() || preview.layer() == ProjectorPreviewWidget.ALL_LAYERS ? ""
                        : Integer.toString(preview.layer()),
                    text -> {}));
        }

        @Override
        protected void onTextChanged() {
            super.onTextChanged();
            if (canStepLayers()) preview.showLayer(getText().isEmpty() ? 0 : Integer.parseInt(getText()));
        }

        @Override
        public Result onMousePressed(int button) {
            return canStepLayers() ? super.onMousePressed(button) : Result.IGNORE;
        }

        @Override
        public void onFocus(ModularGuiContext context) {
            super.onFocus(context);
            handler.markAll();
        }

        @Override
        public boolean onMouseScroll(UpOrDown direction, int amount) {
            if (!canStepLayers()) return false;
            if (isFocused()) getContext().removeFocus();
            preview.stepLayer(direction.modifier);
            return true;
        }
    }

    private void resetView() {
        if (GuiScreen.isShiftKeyDown()) {
            hasSelection = false;
            materials.focusKind = -1;
            working.clearOffsets();
            if (working.hasMachine()) {
                ExtendedFacing initial = ProjectorClient.initialFacing(working.machine);
                if (initial != working.facing) ProjectorClient.reorient(working, initial, structure());
            }
            history.record(working);
            preview.clearViewState();
        }
        preview.resetCamera();
    }

    private IWidget toolbar() {
        VerticalButtonBar bar = new VerticalButtonBar().excludeAreaInRecipeViewer(false)
            .add(
                ProjectorWidgets
                    .mode(
                        () -> ClientConfig.projector.outlinesThroughBlocks ? AE2Icon.VISIBLE : AE2Icon.INVISIBLE,
                        () -> StatCollector.translateToLocal(LANG + "outline_through_blocks"),
                        step -> toggleSeeThrough())
                    .selected(() -> ClientConfig.projector.outlinesThroughBlocks))
            .add(
                new IconButton(() -> AE2Icon.MAXIMIZE, this::resetView).tooltipAutoUpdate(true)
                    .tooltipBuilder(lines -> {
                        String title = GuiScreen.isShiftKeyDown() ? "reset_state" : "reset_view";
                        lines.addLine(IKey.lang(LANG + title));
                        lines.addLine(IKey.lang(LANG + "reset_hint"));
                    }))
            .add(preview.guidesButton())
            .add(
                preview.guide.bind(
                    Action.LAYER,
                    ProjectorWidgets.mode(
                        () -> AE2Icon.LAYERS,
                        () -> enumLabel(LANG + "layer_start.", ClientConfig.projector.layerStart),
                        step -> {
                            ClientConfig.projector.layerStart = ProjectorPlan
                                .cycle(ClientConfig.projector.layerStart, step);
                            preview.showAllLayers();
                            configChanged = true;
                        })
                        .selected(() -> preview.layer() != ProjectorPreviewWidget.ALL_LAYERS)))
            .gap()
            .add(heightButton(AE2Icon.ARROW_UP, 1, "raise_one"))
            .add(heightButton(AE2Icon.ARROW_DOWN, -1, "lower_one"))
            .add(
                preview.guide.bind(
                    Action.GROUND,
                    ProjectorWidgets.mode(
                        () -> AE2Icon.DOWNLOAD,
                        () -> StatCollector.translateToLocal(LANG + "ground_snap"),
                        step -> {
                            working.toggleGroundSnap();
                            history.record(working);
                        })
                        .selected(() -> working.groundSnap)));
        return ProjectorWidgets
            .poseButtons(bar, () -> working.facing.getDirection(), this::turnMachine, preview.guide::bind)
            .add(
                preview.guide.bind(
                    Action.PIVOT,
                    ProjectorWidgets.mode(
                        () -> AE2Icon.MINIMIZE,
                        () -> StatCollector.translateToLocal(LANG + "center_pivot"),
                        step -> {
                            working.centerPivot = !working.centerPivot;
                            history.record(working);
                        })
                        .selected(() -> working.centerPivot)))
            .pos(0, 0);
    }

    private IconButton heightButton(AE2Icon icon, int step, String hint) {
        return preview.guide
            .bind(step > 0 ? Action.UP : Action.DOWN, new IconButton(() -> icon, () -> setHeight(height() + step)) {

                @Override
                public Result onMousePressed(int button) {
                    if (button != 1) return super.onMousePressed(button);
                    setHeight(
                        working.isPlaced() ? MathHelper.floor_double(Minecraft.getMinecraft().thePlayer.posY) : 0);
                    Interactable.playButtonClickSound();
                    return Result.SUCCESS;
                }
            })
            .repeat()
            .tooltipAutoUpdate(true)
            .tooltipBuilder(lines -> {
                lines.addLine(StatCollector.translateToLocal(LANG + hint));
                lines.addLine(
                    EnumChatFormatting.GRAY + StatCollector
                        .translateToLocalFormatted(LANG + (working.isPlaced() ? "height" : "raise"), height()));
            });
    }

    public void openParameters() {
        openPage(PARAMETERS);
    }

    private void toggleSettings() {
        if (activePage() == SETTINGS) openPage(previousPage);
        else {
            if (page != SETTINGS) previousPage = page;
            openPage(SETTINGS);
        }
    }

    public void focusMaterial(int kind) {
        materials.focusKind = materials.focusKind == kind ? -1 : kind;
        if (materials.focusKind < 0 || preview.layer() == ProjectorPreviewWidget.ALL_LAYERS) return;
        ProjectorStructure structure = structure();
        Material material = structure == null ? null : structure.material(kind);
        if (material == null) return;
        for (int i = 0; i < material.count(); i++) {
            if (preview.isCellVisible(
                material.cells()
                    .getInt(i)))
                return;
        }
        preview.showAllLayers();
    }

    private int activePage() {
        return preview.showsChunks() ? CHUNKS : page;
    }

    private void openPage(int index) {
        if (preview.showsChunks()) preview.toggleChunks();
        page = index;
    }

    @Override
    public boolean onKeyPressed(char typedChar, int keyCode) {
        if (getContext().isFocused() && (keyCode == Keyboard.KEY_ESCAPE || ProjectorInput.historyKey(keyCode))) {
            super.onKeyPressed(typedChar, keyCode);
            return true;
        }
        if (ProjectorInput.historyKey(keyCode)) {
            if (getScreen().getPanelManager()
                .getTopMostPanel() != this) return true;
            if (!Keyboard.isRepeatEvent()) {
                preview.finishDrag();
                history.recordDesign(working);
                boolean sameKind = hatches.sameKind(), sameCasing = hatches.sameCasing();
                if (history.restoreEditor(working, keyCode == Keyboard.KEY_Y)) {
                    configChanged |= sameKind != hatches.sameKind() || sameCasing != hatches.sameCasing();
                    preview.restorePlacement();
                }
            }
            return true;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (Keyboard.isRepeatEvent()) return true;
            if (getScreen().getPanelManager()
                .getTopMostPanel() != this) {
                getScreen().getPanelManager()
                    .closeTopPanel();
            } else if (GuiScreen.isShiftKeyDown()) {
                savedOnExit = true;
                ProjectorHistory.forget(location);
                getScreen().close();
            } else if (preview.showsChunks()) preview.toggleChunks();
            else return super.onKeyPressed(typedChar, keyCode);
            return true;
        }
        return super.onKeyPressed(typedChar, keyCode);
    }

    private Widget<?> onPage(Widget<?> widget, int index) {
        return widget.setEnabledIf(w -> activePage() == index);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!getContext().isFocused()) ProjectorHistory.finishTyping();
        // Rebuild here and not in the theme switch: a widget must not be removed while it handles its own click.
        if (!Objects.equals(themeId, ScreenThemes.projector())) {
            removeAll();
            getScreen().useTheme(ScreenThemes.projector());
            themeOverride(ScreenThemes.projector());
            buildContent();
            themeMenus();
            scheduleResize();
        }
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        takeServerEdits(player);
        String refusal = remote.update();
        if (refusal != null) warn(StatCollector.translateToLocal(ProjectorServer.LANG + refusal));
        history.recordDesign(working);
        if (++ticks % REFRESH_TICKS == 0) refreshInventory(player);
        if (activePage() == MATERIALS) materials.tick();
    }

    @Override
    public void closeIfOpen() {
        if (!isOpen()) return;
        if (!savedOnExit && !saveOnExit()) return;
        savedOnExit = true;
        super.closeIfOpen();
    }

    private boolean saveOnExit() {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null || ProjectorServer.projectorAt(player, location) == null) return true;
        preview.finishDrag();
        if (working.isPlaced() && working.machine != positionedMachine) working.state = ProjectorPlan.State.FOLLOW;
        takeServerEdits(player);
        history.recordDesign(working);
        return sendEdits();
    }

    private void closed() {
        if (!savedOnExit) saveOnExit();
        ProjectorBuildRequest.reset();
        lastPage = page;
        machines.close();
        machines.remember(working.machine);
        lastLayerMachine = working.machine;
        lastLayer = preview.layer();
        lastLayerStart = ClientConfig.projector.layerStart;
        ProjectorHistory.finishTyping();
        preview.finishDrag();
        preview.release();
        if (configChanged || hatches.configChanged() || settings.changed()) ConfigRegistry.save(ClientConfig.class);
    }

    private static NBTTagCompound planTag(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag == null || !tag.hasKey(ProjectorPlan.TAG) ? null : tag.getCompoundTag(ProjectorPlan.TAG);
    }

    // A machine reading may end while this is open; without the merge the next edit would undo its result.
    private void takeServerEdits(EntityPlayer player) {
        ItemStack stack = ProjectorServer.projectorAt(player, location);
        NBTTagCompound tag = planTag(stack);
        if (tag == null || tag == seen) return;
        ProjectorPlan read = sent.contains(tag) ? stored : ProjectorPlan.read(stack);
        boolean changed = read.machine == stored.machine && !read.settings()
            .equals(stored.settings());
        // While another machine is selected the reading waits for the one it belongs to.
        if (changed && working.machine != stored.machine) return;
        seen = tag;
        if (!changed) return;
        working.merge(stored, read);
        history.reset(working);
        stored = read;
        info("read_in");
    }

    public static void quoted(int request, int[] kinds, int[] available, long reserved) {
        ModularScreen screen = ModularScreen.getCurrent();
        if (screen != null && screen.getMainPanel() instanceof ProjectorGui gui)
            gui.materials.quoted(request, kinds, available, reserved);
        ProjectorShortage.quoted(request, kinds, available, reserved);
    }

    public ProjectorStructure structure() {
        if (!working.hasMachine()) return shown = null;
        ProjectorStructure current = ProjectorStructures.get(working.settings());
        if (current != null) {
            if (shown != current) errorIndex = -1;
            shown = current;
        } else if (shown != null && shown.settings.machine() != working.machine) shown = null;
        return shown;
    }

    private boolean simulating() {
        return working.hasMachine() && ProjectorStructures.get(working.settings()) == null;
    }

    public void selectMachine(int id) {
        if (id != working.machine && switchMachine(id)) info("design_restored");
    }

    private boolean switchMachine(int id) {
        ProjectorBuildRequest.reset();
        if (working.machine == stored.machine) placement = working.copy();
        ProjectorDesigns designs = ProjectorDesigns.get();
        designs.edited(working);
        ProjectorPlan known = designs.find(id);
        if (known == null) working.selectMachine(id);
        else working.useDesign(known);
        if (id == stored.machine && placement != null) {
            working.usePlacement(placement);
            positionedMachine = id;
        } else {
            working.facing = ProjectorClient.initialFacing(id);
            if (working.isPlaced()) working.state = ProjectorPlan.State.FOLLOW;
        }
        history.reset(working);
        hasSelection = false;
        machines.showMachine();
        return known != null && known.hasDesign();
    }

    public int location() {
        return location;
    }

    public void notice(String key) {
        warn(StatCollector.translateToLocal(LANG + key));
    }

    private void warn(String text) {
        notice.show(text, look.bad() & 0xFFFFFF);
    }

    public void info(String key) {
        notice.show(StatCollector.translateToLocal(LANG + key), look.good() & 0xFFFFFF);
    }

    public void setCoordinate(int axis, int value) {
        int step = value - preview.coordinate(axis);
        if (!preview.setCoordinate(axis, value)) return;
        positionedMachine = working.machine;
        history.recordMove(working, axis, getContext().isFocused() ? 0 : step);
    }

    private void project() {
        if (!working.hasMachine()) {
            notice("no_machine");
            return;
        }
        if (!working.isPlaced() || working.machine != positionedMachine) {
            if (working.state == ProjectorPlan.State.IDLE || working.machine != stored.machine) {
                ProjectorStructure structure = structure();
                if (!displayChosen)
                    working.display = structure != null && structure.size > ProjectorClient.BLOCK_PREVIEW_LIMIT
                        ? ProjectorPlan.Display.BOX
                        : ProjectorPlan.Display.DIFFERENCE;
            }
            working.state = ProjectorPlan.State.FOLLOW;
            history.record(working);
        }
        if (sendWorking()) getScreen().close();
    }

    private boolean canBuild() {
        return guiBuildBlocked(GuiScreen.isShiftKeyDown()) == null;
    }

    private String guiBuildBlocked(boolean delegate) {
        if (remote.deploying()) return "checking";
        if (delegate && !remote.available()) return "station_unavailable";
        if (!working.hasMachine() || !working.isPlaced()
            || working.machine != stored.machine
            || location != ProjectorClient.activeSlot()) return "not_placed";
        return ProjectorBuildRequest.blocked(working, delegate);
    }

    private String buildLabel() {
        if (GuiScreen.isShiftKeyDown())
            return ProjectorStationGui.tr(GuiScreen.isCtrlKeyDown() ? "su.delegate" : "delegate");
        return StatCollector.translateToLocal(LANG + "build");
    }

    private void build() {
        boolean delegate = GuiScreen.isShiftKeyDown();
        if (guiBuildBlocked(delegate) != null) return;
        ProjectorPlan next = ProjectorBuildRequest.forBuild(working);
        if (next != working) {
            if (!sendWorking(next)) return;
            working.clearOffsets();
            history.record(working);
        } else if (!sendEdits()) return;
        if (delegate) {
            remote.deploy(GuiScreen.isCtrlKeyDown());
            return;
        }
        ProjectorBuildRequest.send(location);
        getScreen().close();
    }

    // Call before any server action: the server acts on the plan it knows, without the edits made here.
    public boolean sendEdits() {
        return working.writeToNBT()
            .equals(stored.writeToNBT()) || sendWorking();
    }

    private boolean sendWorking() {
        // The client keeps the plan it is given, so it gets a copy; working is edited further.
        return sendWorking(working.copy());
    }

    private boolean sendWorking(ProjectorPlan next) {
        if (!ProjectorClient.send(location, next)) {
            warn(StatCollector.translateToLocal("gtnl.projector.plan_too_big"));
            return false;
        }
        stored = next;
        seen = planTag(ProjectorServer.projectorAt(Minecraft.getMinecraft().thePlayer, location));
        sent.add(seen);
        if (sent.size() > SENT_KEPT) sent.remove(0);
        return true;
    }

    private void cycleDisplay(int step) {
        working.display = ProjectorPlan.cycle(working.display, step);
        displayChosen = true;
    }

    private void clearPlan() {
        if (!ProjectorBuildRequest.confirm(ProjectorBuildRequest.CLEAR_PLAN)) return;
        ProjectorDesigns.get()
            .remove(working.machine);
        working.clear();
        history.reset(working);
        hasSelection = false;
        machines.showMachine();
        sendWorking();
    }

    private void toggleSeeThrough() {
        ClientConfig.projector.outlinesThroughBlocks = !ClientConfig.projector.outlinesThroughBlocks;
        configChanged = true;
    }

    private int height() {
        return working.isPlaced() ? working.y : working.verticalOffset;
    }

    private void setHeight(int value) {
        int previous = height();
        if (working.isPlaced()) {
            if (previous == ProjectorPlan.clampY(value)) return;
            working.setCoordinate(1, value);
        } else {
            working.verticalOffset = Math
                .max(working.groundSnap ? 0 : -ProjectorPlan.MAX_OFFSET, Math.min(ProjectorPlan.MAX_OFFSET, value));
            if (previous == working.verticalOffset) return;
            working.chunkSnap[1] = ProjectorPlan.ChunkSnap.OFF;
        }
        history.recordMove(working, 1, height() - previous);
    }

    private String projectLabel() {
        return StatCollector.translateToLocal(
            LANG + (working.isPlaced() && working.machine == positionedMachine ? "apply" : "project"));
    }

    private void refreshInventory(EntityPlayer player) {
        materials.refreshInventory(player);
        machines.refreshCarried(player);
    }

    private void turnMachine(ProjectorWidgets.Turn turn) {
        if (working.hasMachine()) turn(turn.apply(working.facing, ProjectorMachines.validFacings(working.machine)));
    }

    private void turn(ExtendedFacing next) {
        if (next == working.facing) {
            notice("invalid_facing");
        } else {
            ProjectorClient.reorient(working, next, structure());
            history.record(working);
        }
    }

    private int selectedCell() {
        ProjectorStructure structure = structure();
        return structure == null || !hasSelection ? -1 : structure.indexOf(selectedA, selectedB, selectedC);
    }

    private void select(int cell) {
        ProjectorStructure structure = structure();
        if (structure == null || cell < 0 || cell >= structure.size) return;
        hasSelection = true;
        selectedA = structure.a[cell];
        selectedB = structure.b[cell];
        selectedC = structure.c[cell];
        if (preview.showsChunks()) return;
        Choice choice = structure.choiceAt(cell);
        if (structure.slotAt(cell) != null || choice != null && choice.channel() == null) page = HATCHES;
        else if (choice != null) {
            page = PARAMETERS;
            parameters.reveal(choice.channel());
        }
        preview.ensureCellVisible(cell);
    }

    private String summaryLine() {
        if (!working.hasMachine()) return "";
        ItemStack stack = ProjectorMachines.stackOf(working.machine);
        String name = stack == null ? "?" : stack.getDisplayName();
        ProjectorStructure structure = structure();
        String state;
        if (structure == null || simulating()) {
            ProjectorSimulation running = ProjectorStructures.running(working.settings());
            state = StatCollector.translateToLocalFormatted(LANG + "simulating", running == null ? 0 : running.rounds);
        } else {
            state = StatCollector.translateToLocalFormatted(
                LANG + "summary",
                structure.size,
                structure.maxA - structure.minA + 1,
                structure.maxB - structure.minB + 1,
                structure.maxC - structure.minC + 1);
        }
        return ProjectorClient.joined(name, state);
    }

    private Widget<?> statusIcon() {
        IDrawable icon = (context, x, y, width, height, theme) -> {
            ProjectorStructure structure = finishedStructure();
            if (structure == null || !hasProblem(structure) && !structure.checked) return;
            boolean good = !hasProblem(structure) && structure.formed;
            AE2Draw
                .drawTintedIcon(good ? AE2Icon.CHECKMARK : AE2Icon.EXCLAMATION, x, y, good ? look.good() : look.bad());
        };
        return new ButtonWidget<>().size(AE2Theme.ICON_SIZE, AE2Theme.ICON_SIZE)
            .top(STATUS_INSET)
            .right(STATUS_INSET)
            .onMousePressed(this::stepError)
            // Sibling backgrounds are all drawn before the preview, which would paint over this one.
            .overlay(icon)
            .disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .tooltipAutoUpdate(true)
            .tooltipBuilder(this::statusTooltip);
    }

    private boolean stepError(int button) {
        ProjectorStructure structure = finishedStructure();
        if (button > 1 || structure == null || structure.errorPositions.length == 0) return false;
        if (GuiScreen.isShiftKeyDown()) {
            int count = structure.errorPositions.length;
            errorIndex = Math
                .floorMod((errorIndex < 0 && button == 1 ? 0 : errorIndex) + (button == 0 ? 1 : -1), count);
            ClientConfig.projector.errorOutlines = true;
            preview.focusError(structure.errorPositions[errorIndex]);
        } else ClientConfig.projector.errorOutlines = !ClientConfig.projector.errorOutlines;
        configChanged = true;
        return true;
    }

    private class StatusStrip extends ParentWidget<StatusStrip> implements Interactable {

        private static final int INSET = 4, GAP = 3, MAX_LINES = 2, BUTTON_PADDING = 12, BACK = 0xC0101018;
        private final int fillWidth;
        private List<String> lines = List.of();
        private String wrapped = "";
        private int wrappedTo;

        private StatusStrip() {
            String fill = StatCollector.translateToLocal(LANG + "fill");
            fillWidth = Minecraft.getMinecraft().fontRenderer.getStringWidth(fill) + BUTTON_PADDING;
            left(1).right(1)
                .top(1)
                .height(ProjectorPreviewWidget.STRIP_HEIGHT);
            child(
                new AE2Button(() -> fill, hatches::fill)
                    .addTooltipLine(StatCollector.translateToLocal(LANG + "fill_hint"))
                    .size(fillWidth, SMALL)
                    .right(INSET)
                    .top((ProjectorPreviewWidget.STRIP_HEIGHT - SMALL) / 2)
                    .setEnabledIf(w -> hatches.canFill()));
            setEnabledIf(w -> shows());
            tooltipAutoUpdate(true).tooltipBuilder(ProjectorGui.this::statusTooltip);
        }

        private String line() {
            ProjectorStructure structure = finishedStructure();
            if (structure == null) return "";
            if (!structure.failure.isEmpty()) return StatCollector
                .translateToLocalFormatted(LANG + "failure", StatCollector.translateToLocal(structure.failure));
            if (!structure.limit.isEmpty()) return StatCollector.translateToLocal(LANG + "limit." + structure.limit);
            if (!structure.checked || structure.formed) return "";
            String missing = hatches.missingLine();
            return !missing.isEmpty() || structure.problems.isEmpty() ? missing
                : problemLine(structure.problems.get(0));
        }

        private boolean shows() {
            return !line().isEmpty();
        }

        private List<String> lines() {
            String line = line();
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            int room = getArea().width - 2 * INSET
                - AE2Theme.ICON_SIZE
                - GAP
                - (hatches.canFill() ? fillWidth + GAP : 0);
            if (!line.equals(wrapped) || room != wrappedTo) {
                wrapped = line;
                wrappedTo = room;
                List<String> all = font.listFormattedStringToWidth(line, room);
                lines = all.size() <= MAX_LINES ? all
                    : List.of(all.get(0), trim(all.get(1), room - font.getStringWidth(CUT)) + CUT);
            }
            return lines;
        }

        @Override
        public boolean canHover() {
            return true;
        }

        @Override
        public Result onMousePressed(int button) {
            return stepError(button) ? Result.SUCCESS : Result.STOP;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            int height = getArea().height;
            GuiDraw.drawRect(0, 0, getArea().width, height, BACK);
            AE2Draw.drawTintedIcon(AE2Icon.EXCLAMATION, INSET, (height - AE2Theme.ICON_SIZE) / 2, WARNING);
            List<String> lines = lines();
            int y = (height - lines.size() * LINE) / 2 + 1;
            for (String line : lines) {
                AE2Draw.text(line, INSET + AE2Theme.ICON_SIZE + GAP, y, WARNING, false);
                y += LINE;
            }
        }
    }

    public ProjectorStructure finishedStructure() {
        return simulating() ? null : structure();
    }

    private static boolean hasProblem(ProjectorStructure structure) {
        return !structure.failure.isEmpty() || !structure.limit.isEmpty();
    }

    private void statusTooltip(RichTooltip tooltip) {
        ProjectorStructure structure = finishedStructure();
        if (structure == null) return;
        if (!structure.failure.isEmpty()) tooltip.addLine(
            EnumChatFormatting.RED + StatCollector
                .translateToLocalFormatted(LANG + "failure", StatCollector.translateToLocal(structure.failure)));
        else if (!structure.limit.isEmpty())
            tooltip.addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "limit." + structure.limit));
        else if (!structure.checked) return;
        else if (structure.formed)
            tooltip.addLine(EnumChatFormatting.GREEN + StatCollector.translateToLocal(LANG + "formed"));
        else {
            tooltip.addLine(EnumChatFormatting.RED + StatCollector.translateToLocal(LANG + "not_formed"));
            for (Problem problem : structure.problems) tooltip.addLine(EnumChatFormatting.GRAY + problemLine(problem));
            if (structure.errorPositions.length > 0) {
                String action = ClientConfig.projector.errorOutlines ? "hide_errors" : "show_errors";
                tooltip.addLine(EnumChatFormatting.YELLOW + StatCollector.translateToLocal(LANG + action));
                tooltip.addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(LANG + "focus_error"));
            }
        }
    }

    private String problemLine(Problem problem) {
        if (problem.text() != null) return problem.text();
        String place = placeOf(problem.position());
        if (problem.expected()
            .isEmpty()) return StatCollector.translateToLocalFormatted(LANG + "wrong_block", place);
        StringJoiner names = new StringJoiner(" / ");
        for (String name : problem.expected()) names.add(StatCollector.translateToLocal(name));
        return StatCollector.translateToLocalFormatted(LANG + "expected_block", place, names);
    }

    private String placeOf(long position) {
        int[] way = { ProjectorPlan.unpackA(position), ProjectorPlan.unpackB(position),
            ProjectorPlan.unpackC(position) }, world = new int[3];
        working.facing.getWorldOffset(way, world);
        if (working.isPlaced() && working.machine == positionedMachine)
            return "(" + (working.x + world[0]) + ", " + (working.y + world[1]) + ", " + (working.z + world[2]) + ")";
        ForgeDirection front = working.facing.getDirection();
        if (front.offsetY == 0) {
            way[0] = world[0] * front.offsetZ - world[2] * front.offsetX;
            way[1] = -world[1];
            way[2] = -world[0] * front.offsetX - world[2] * front.offsetZ;
        }
        List<String> steps = new ArrayList<>();
        addStep(steps, way[0], "right", "left");
        addStep(steps, way[1], "down", "up");
        addStep(steps, way[2], "back", "front");
        String listed = steps.stream()
            .reduce((first, next) -> StatCollector.translateToLocalFormatted(LANG + "list", first, next))
            .orElse("");
        return StatCollector.translateToLocalFormatted(LANG + "from_controller", listed);
    }

    private static void addStep(List<String> steps, int distance, String positive, String negative) {
        if (distance != 0) steps.add(
            StatCollector.translateToLocalFormatted(
                LANG + "from_controller." + (distance > 0 ? positive : negative),
                Math.abs(distance)));
    }

    private String hoverLine() {
        ProjectorStructure structure = structure();
        int cell = preview.hovered();
        if (structure == null || cell < 0 || cell >= structure.size) return "";
        return structure.items[cell] == null ? structure.blocks[cell].getLocalizedName()
            : structure.items[cell].getDisplayName();
    }
}
