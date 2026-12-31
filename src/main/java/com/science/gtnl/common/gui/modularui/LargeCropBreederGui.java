package com.science.gtnl.common.gui.modularui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.ModularUI;
import com.cleanroommc.modularui.animation.Animator;
import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.layout.IViewport;
import com.cleanroommc.modularui.api.layout.IViewportStack;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.ColorType;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.drawable.Stencil;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.integration.recipeviewer.RecipeViewerGhostIngredientSlot;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Interpolation;
import com.cleanroommc.modularui.value.DoubleValue;
import com.cleanroommc.modularui.value.ObjectValue;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.GenericListSyncHandler;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.ScrollWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widget.scroll.HorizontalScrollData;
import com.cleanroommc.modularui.widget.scroll.VerticalScrollData;
import com.cleanroommc.modularui.widget.sizer.Area;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ItemDisplayWidget;
import com.cleanroommc.modularui.widgets.PageButton;
import com.cleanroommc.modularui.widgets.PagedWidget;
import com.cleanroommc.modularui.widgets.ProgressWidget;
import com.cleanroommc.modularui.widgets.SlotGroupWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizon.cropsnh.api.ICropCard;
import com.gtnewhorizon.cropsnh.api.ICropMutation;
import com.gtnewhorizon.cropsnh.api.IMachineBreedingRequirement;
import com.gtnewhorizon.cropsnh.farming.SeedStats;
import com.gtnewhorizon.cropsnh.farming.registries.CropRegistry;
import com.gtnewhorizon.cropsnh.farming.requirements.SubSoilRequirement;
import com.science.gtnl.common.gui.GTNLMui2Textures;
import com.science.gtnl.common.machine.multiblock.LargeCropBreeder;
import com.science.gtnl.utils.machine.crop.CropBreedingChance;
import com.science.gtnl.utils.machine.crop.CropBreedingPlanner;
import com.science.gtnl.utils.machine.crop.CropBreedingRecipeRules;
import com.science.gtnl.utils.machine.crop.CropBreedingSubstrate;

import codechicken.nei.PositionedStack;
import codechicken.nei.guihook.GuiContainerManager;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.util.GTUtility;
import gregtech.common.modularui2.widget.SlotLikeButtonWidget;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class LargeCropBreederGui extends GTNLMultiBlockBaseGui<LargeCropBreeder> {

    private static final int WIDTH = 232, BODY_HEIGHT = 230, SPECIES_PER_PAGE = 30;
    private static final int INVENTORY_TOP = 154, INVENTORY_HEIGHT = 76, INVENTORY_WIDTH = 9 * 18;
    private static final int CONTROL_COLUMN_WIDTH = 20;
    private static final int ROUTE_WIDTH = WIDTH - CONTROL_COLUMN_WIDTH - 4, ROUTE_HEIGHT = BODY_HEIGHT - 18;
    private static final float MIN_ROUTE_ZOOM = 0.25F, MAX_ROUTE_ZOOM = 2F;
    private static final int JUNCTION_RISE = 24;
    private static final String RECOVER_SEED = "cropRecoverSeed";
    private static final String[] WASH_STAT_KEYS = { "gtnl.crop_breeder.stat_growth", "gtnl.crop_breeder.stat_gain",
        "gtnl.crop_breeder.stat_resistance" };
    private static final UITexture ROUTE_ARROW_EMPTY = new RouteArrowTexture(false, 0);
    private static final UITexture ROUTE_ARROW_FULL = new RouteArrowTexture(true, 0);
    private static final UITexture ROUTE_ARROW_COMPLETE = new RouteArrowTexture(true, 0xFF55DD55);
    private static final UITexture ROUTE_LINE_EMPTY = new RouteArrowTexture(false, 0, false);
    private static final UITexture ROUTE_LINE_FULL = new RouteArrowTexture(true, 0, false);
    private static final UITexture ROUTE_LINE_COMPLETE = new RouteArrowTexture(true, 0xFF55DD55, false);
    private final PagedWidget.Controller pages = new PagedWidget.Controller();
    private final Map<String, ItemStack> icons = new HashMap<>();
    private final Map<NBTTagCompound, CatalystDisplay> catalystDisplays = new IdentityHashMap<>();
    private final Map<String, CropBreedingSubstrate> soilRequirements = new LinkedHashMap<>();
    private final Map<String, ItemStack> presentSubstrates = new HashMap<>();
    private List<NBTTagCompound> substrateSnapshot = Collections.emptyList();
    private int substrateRevision = Integer.MIN_VALUE;
    private long substrateTick = Long.MIN_VALUE;
    private String substrateTarget = "";
    private List<String> archive = Collections.emptyList(), reachable = Collections.emptyList();
    private Set<String> archiveSet = Collections.emptySet();
    private final Set<String> recoverableSeeds = new ObjectOpenHashSet<>();
    private List<NBTTagCompound> route = Collections.emptyList();
    private final NBTTagCompound productionStep = new NBTTagCompound();
    private final SpeciesView archiveView = new SpeciesView(() -> archive);
    private final SpeciesView reachableView = new SpeciesView(() -> reachable);
    private String draftText;
    private StringSyncValue draft, target, active;
    private BooleanSyncValue valid;
    private BooleanSyncValue washingOperation;
    private IntSyncValue progress, duration, chance;
    private IntSyncValue parallel, lastWash;
    private BreedingRouteWidget routeWidget;
    private int snapshotRevision = Integer.MIN_VALUE;
    private List<NBTTagCompound> snapshot = Collections.emptyList();
    private int archiveRevision = Integer.MIN_VALUE;
    private List<NBTTagCompound> archiveSnapshot = Collections.emptyList();

    public LargeCropBreederGui(LargeCropBreeder machine) {
        super(machine);
        draftText = machine.getTargetCrop();
    }

    @Override
    protected void registerSyncValues(PanelSyncManager sync) {
        super.registerSyncValues(sync);
        progress = sync.findSyncHandler("progressTime", IntSyncValue.class);
        duration = sync.findSyncHandler("maxProgressTime", IntSyncValue.class);
        draft = new StringSyncValue(
            () -> draftText,
            value -> draftText = value.substring(0, Math.min(256, value.length()))).allowC2S();
        target = new StringSyncValue(multiblock::getTargetCrop);
        active = new StringSyncValue(multiblock::getActiveCrop);
        valid = new BooleanSyncValue(multiblock::isTargetValid);
        washingOperation = new BooleanSyncValue(multiblock::showsWashingOperation);
        sync.syncValue("cropWashingOperation", washingOperation);
        chance = new IntSyncValue(multiblock::getSuccessChance);
        parallel = new IntSyncValue(multiblock::getCurrentParallel);
        lastWash = new IntSyncValue(multiblock::getLastWashResult);
        sync.syncValue("cropParallel", parallel);
        sync.syncValue("cropLastWash", lastWash);
        sync.syncValue("cropDraft", draft);
        sync.syncValue("cropTarget", target);
        sync.syncValue("cropActive", active);
        sync.syncValue("cropValid", valid);
        sync.syncValue("cropChance", chance);
        sync.syncValue("cropApply", new InteractionSyncHandler().setOnMousePressed(mouse -> {
            if (mouse.mouseButton != 0) return;
            if (mouse.isClient()) {
                String text = draftText.trim();
                if (!text.isEmpty() && CropRegistry.instance.get(text) == null) {
                    for (ICropCard crop : CropRegistry.instance.getAllInRegistrationOrder()) {
                        if (name(crop.getId()).equalsIgnoreCase(text)) {
                            draft.setStringValue(crop.getId());
                            break;
                        }
                    }
                }
            } else {
                multiblock.setTargetCrop(draftText);
            }
        }));
        sync.registerSyncedAction(RECOVER_SEED, false, true, buffer -> {
            if (sync.getCursorItem() != null) return;
            ItemStack seed = multiblock.recoverSeed(ByteBufUtils.readUTF8String(buffer));
            if (seed != null) sync.setCursorItem(seed);
        });
        sync.syncValue("cropArchive", tagListSync(this::archiveSnapshot, value -> {
            List<String> crops = new ArrayList<>();
            icons.clear();
            recoverableSeeds.clear();
            for (NBTTagCompound tag : value) {
                ItemStack stack = ItemStack.loadItemStackFromNBT(tag);
                ICropCard crop = stack == null ? null : CropRegistry.instance.get(stack, false);
                if (crop == null) continue;
                crops.add(crop.getId());
                icons.put(crop.getId(), stack);
                if (tag.getBoolean("recoverable")) recoverableSeeds.add(crop.getId());
            }
            if (!archive.equals(crops)) {
                archive = crops;
                archiveSet = new ObjectOpenHashSet<>(crops);
            }
        }));
        sync.syncValue(
            "cropReachable",
            new GenericListSyncHandler<>(
                this::reachableSnapshot,
                value -> reachable = value,
                ByteBufUtils::readUTF8String,
                ByteBufUtils::writeUTF8String,
                String::equals,
                value -> value));
        sync.syncValue("cropRoute", tagListSync(this::routeSnapshot, value -> {
            route = value;
            catalystDisplays.clear();
        }));
        sync.syncValue("cropSubstrates", tagListSync(this::substrateSnapshot, value -> {
            presentSubstrates.clear();
            for (NBTTagCompound tag : value) {
                ItemStack stack = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("present"));
                if (stack != null) presentSubstrates.put(tag.getString("key"), stack);
            }
        }));
    }

    // Snapshots are rebuilt only on change and never mutated, so identity comparison is enough to detect updates.
    private static GenericListSyncHandler<NBTTagCompound> tagListSync(Supplier<List<NBTTagCompound>> getter,
        Consumer<List<NBTTagCompound>> setter) {
        return new GenericListSyncHandler<>(
            getter,
            setter,
            ByteBufUtils::readTag,
            ByteBufUtils::writeTag,
            (a, b) -> a == b,
            value -> value);
    }

    private boolean isServer() {
        return multiblock.getBaseMetaTileEntity()
            .isServerSide();
    }

    private List<String> reachableSnapshot() {
        return isServer() ? multiblock.getPlan().reachable : Collections.emptyList();
    }

    private List<NBTTagCompound> substrateSnapshot() {
        if (!isServer()) return substrateSnapshot;
        routeSnapshot();
        long tick = multiblock.getBaseMetaTileEntity()
            .getWorld()
            .getTotalWorldTime() / 10;
        if (substrateRevision == snapshotRevision && substrateTick == tick) return substrateSnapshot;
        substrateRevision = snapshotRevision;
        substrateTick = tick;
        if (soilRequirements.isEmpty()) return substrateSnapshot = Collections.emptyList();
        List<ItemStack> inputs = multiblock.getStoredInputs();
        List<NBTTagCompound> result = new ArrayList<>();
        soilRequirements.forEach((key, requirement) -> {
            ItemStack present = LargeCropBreeder.findSubstrate(requirement, inputs);
            if (present == null) return;
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("key", key);
            tag.setTag("present", present.writeToNBT(new NBTTagCompound()));
            result.add(tag);
        });
        if (!result.equals(substrateSnapshot)) substrateSnapshot = result;
        return substrateSnapshot;
    }

    private List<NBTTagCompound> archiveSnapshot() {
        if (!isServer() || archiveRevision == multiblock.getArchiveRevision()) return archiveSnapshot;
        archiveRevision = multiblock.getArchiveRevision();
        List<NBTTagCompound> result = new ArrayList<>();
        for (String id : multiblock.getArchivedCrops()) {
            ItemStack seed = multiblock.getArchivedSeed(id);
            if (seed == null) continue;
            NBTTagCompound tag = seed.writeToNBT(new NBTTagCompound());
            if (multiblock.canRecoverSeed(id)) tag.setBoolean("recoverable", true);
            result.add(tag);
        }
        return archiveSnapshot = result;
    }

    private List<NBTTagCompound> routeSnapshot() {
        if (!isServer() || snapshotRevision == multiblock.getPlanRevision()) return snapshot;
        snapshotRevision = multiblock.getPlanRevision();
        if (!substrateTarget.equals(multiblock.getTargetCrop())) {
            substrateTarget = multiblock.getTargetCrop();
            soilRequirements.clear();
        }
        CropBreedingPlanner.Plan plan = multiblock.getPlan();
        List<NBTTagCompound> result = new ArrayList<>();
        Map<String, NBTTagList> parentSubstrates = new HashMap<>();
        for (ICropMutation mutation : plan.steps) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString(
                "result",
                mutation.getOutput()
                    .getId());
            int parent = 0;
            for (ICropCard crop : mutation.getParents()) {
                tag.setString("parent" + parent, crop.getId());
                NBTTagList substrates = parentSubstrates.computeIfAbsent(crop.getId(), id -> {
                    NBTTagList list = new NBTTagList();
                    for (CropBreedingSubstrate soil : CropBreedingSubstrate.forCrop(crop))
                        addRequirement(list, id, "growth", soil.alternatives(), soil);
                    return list;
                });
                tag.setTag("parentRequirements" + parent++, substrates);
            }
            tag.setLong("eu", CropBreedingRecipeRules.requiredVoltage(mutation.getOutput()));
            tag.setInteger("ticks", CropBreedingRecipeRules.baseDuration(mutation.getOutput()));
            NBTTagList requirements = new NBTTagList();
            for (CropBreedingSubstrate soil : CropBreedingSubstrate.forMutation(mutation))
                addRequirement(requirements, tag.getString("result"), "mutation", soil.alternatives(), soil);
            for (var condition : mutation.getRequirements()) {
                if (condition instanceof SubSoilRequirement) continue;
                if (!(condition instanceof IMachineBreedingRequirement machineRequirement)) continue;
                addRequirement(
                    requirements,
                    tag.getString("result"),
                    "mutation",
                    machineRequirement.getMachineOnlyCatalystsForNEI(),
                    null);
            }
            tag.setTag("requirements", requirements);
            result.add(tag);
        }
        if (!result.equals(snapshot)) snapshot = result;
        return snapshot;
    }

    private void addRequirement(NBTTagList requirements, String crop, String scope, List<ItemStack> alternatives,
        CropBreedingSubstrate soil) {
        if (soil == null && (alternatives == null || alternatives.isEmpty())) return;
        NBTTagList options = new NBTTagList();
        if (alternatives != null) for (ItemStack stack : alternatives) {
            if (stack != null) options.appendTag(stack.writeToNBT(new NBTTagCompound()));
        }
        NBTTagCompound requirement = new NBTTagCompound();
        String key = crop + "#" + scope + "#" + requirements.tagCount();
        requirement.setString("key", key);
        requirement.setString("crop", crop);
        requirement.setBoolean("soil", soil != null);
        requirement.setBoolean("automatic", soil != null && soil.isAutomaticallySatisfied());
        if (soil != null) soilRequirements.put(key, soil);
        requirement.setTag("options", options);
        requirements.appendTag(requirement);
    }

    @Override
    protected int getBasePanelWidth() {
        return WIDTH + 12;
    }

    @Override
    protected int getBasePanelHeight() {
        return BODY_HEIGHT + 12;
    }

    @Override
    public Flow createMainColumn(ModularPanel panel, PanelSyncManager sync) {
        panel.child(createPageButtons());
        Flow inventory = Flow.column()
            .pos(0, INVENTORY_TOP)
            .size(WIDTH, INVENTORY_HEIGHT)
            .child(createInventoryRow(panel, sync));
        PagedWidget<?> content = new PagedWidget<>().controller(pages)
            .size(WIDTH, BODY_HEIGHT)
            .addPage(operationPage(panel, sync))
            .addPage(speciesPage(archiveView, sync))
            .addPage(speciesPage(reachableView, sync))
            .addPage(routePage())
            .onPageChange(index -> inventory.setEnabled(index != 3));
        return Flow.column()
            .padding(6)
            .child(
                new ParentWidget<>().size(WIDTH, BODY_HEIGHT)
                    .child(content)
                    .child(inventory)
                    .child(createButtonColumn(panel, sync).top(INVENTORY_TOP)));
    }

    public Flow createPageButtons() {
        return Flow.row()
            .pos(getBasePanelWidth() - 3, 0)
            .size(GTNLMui2Textures.RIGHT_COVER_TAB.getWidth(), GTNLMui2Textures.RIGHT_COVER_TAB.getHeight() * 4)
            .excludeAreaInRecipeViewer()
            .child(tab(0, "run", new ItemDrawable(Items.wheat_seeds)))
            .child(tab(1, "archive", new ItemDrawable(Items.book)))
            .child(tab(2, "reachable", new ItemDrawable(Items.wheat)))
            .child(tab(3, "route", new ItemDrawable(Items.map)));
    }

    public PageButton tab(int index, String key, IDrawable icon) {
        return new PageButton(index, pages).tab(GTNLMui2Textures.RIGHT_COVER_TAB, -1)
            .pos(0, index * GTNLMui2Textures.RIGHT_COVER_TAB.getHeight())
            .overlay(
                icon.asIcon()
                    .size(16, 16)
                    .center())
            .tooltipBuilder(t -> t.addLine(IKey.lang("gtnl.crop_breeder." + key)));
    }

    @Override
    public IWidget createInventoryRow(ModularPanel panel, PanelSyncManager sync) {
        return new ParentWidget<>().size(WIDTH, INVENTORY_HEIGHT)
            .child(new BreederOutputSlot(sync, multiblock.getPendingOutputs()).pos(8, 0))
            .childIf(
                multiblock.doesBindPlayerInventory(),
                () -> SlotGroupWidget.playerInventory(false)
                    .pos((WIDTH - INVENTORY_WIDTH) / 2, 0));
    }

    @Override
    public Flow createButtonColumn(ModularPanel panel, PanelSyncManager sync) {
        return super.createButtonColumn(panel, sync).height(INVENTORY_HEIGHT)
            .child(createModeSwitchButton(sync));
    }

    private ParentWidget<?> operationPage(ModularPanel panel, PanelSyncManager sync) {
        ParentWidget<?> page = new ParentWidget<>().size(WIDTH, 148);
        page.child(
            new CropDropTextField().value(draft)
                .setMaxLength(256)
                .autoUpdateOnChange(true)
                .pos(0, 0)
                .size(184, 18)
                .tooltipBuilder(t -> { t.addLine(IKey.lang("gtnl.crop_breeder.target_hint")); }));
        page.child(
            new ButtonWidget<>().pos(188, 0)
                .size(44, 18)
                .background(GTGuiTextures.BUTTON_STANDARD)
                .overlay(IKey.lang("gtnl.crop_breeder.apply"))
                .syncHandler("cropApply"));
        page.child(label(() -> {
            if (!valid.getBoolValue()) {
                return tr("gtnl.crop_breeder.invalid");
            }
            return tr("gtnl.crop_breeder.target", name(target.getStringValue()));
        }, 0, 22, WIDTH));
        ParentWidget<?> breeding = new ParentWidget<>().pos(0, 38)
            .size(WIDTH, 20)
            .setEnabledIf(widget -> !washingOperation.getBoolValue());
        addStep(breeding, this::breedingStep, 0);
        page.child(breeding);
        ParentWidget<?> washing = new ParentWidget<>().pos(0, 38)
            .size(WIDTH, 20)
            .setEnabledIf(widget -> washingOperation.getBoolValue());
        Supplier<String> washingCrop = () -> duration.getIntValue() > 0 ? active.getStringValue()
            : target.getStringValue();
        washing.child(cropSlot(washingCrop, 0, 0));
        washing.child(label(() -> {
            ItemStack seed = icons.get(washingCrop.get());
            if (seed == null || !archiveSet.contains(washingCrop.get())) {
                return tr("gtnl.crop_breeder.wash_select");
            }
            SeedStats stats = SeedStats.getStatsFromStack(seed);
            return tr("gtnl.crop_breeder.wash_stats", stats.getGrowth(), stats.getGain(), stats.getResistance());
        }, 24, 5, WIDTH - 24));
        page.child(washing);
        page.child(
            label(
                () -> tr("gtnl.crop_breeder.status", chance.getIntValue(), archive.size(), route.size()),
                0,
                60,
                WIDTH).setEnabledIf(widget -> !washingOperation.getBoolValue()));
        page.child(label(this::washStatus, 0, 60, WIDTH).setEnabledIf(widget -> washingOperation.getBoolValue()));
        page.child(label(() -> tr("gtnl.crop_breeder.parallel", parallel.getIntValue()), 0, 69, WIDTH));
        page.child(createTerminalRow(panel, sync).pos(0, 78));
        return page;
    }

    private NBTTagCompound breedingStep() {
        String activeId = duration.getIntValue() > 0 ? activeBreedingCrop() : "";
        if (!route.isEmpty() && (activeId.isEmpty() || activeId.equals(
            route.get(0)
                .getString("result"))))
            return route.get(0);
        String id = activeId.isEmpty() ? target.getStringValue() : activeId;
        boolean archived = archiveSet.contains(id);
        if (!archived && activeId.isEmpty()) id = "";
        String parent = archived ? id : "";
        if (!id.equals(productionStep.getString("result")) || !parent.equals(productionStep.getString("parent0"))) {
            ICropCard crop = CropRegistry.instance.get(id);
            productionStep.setString("parent0", parent);
            productionStep.setString("result", id);
            productionStep.setLong("eu", crop == null ? 0 : CropBreedingRecipeRules.requiredVoltage(crop));
        }
        return productionStep;
    }

    @Override
    protected int getTerminalRowWidth() {
        return WIDTH;
    }

    @Override
    protected int getTerminalRowHeight() {
        return 60;
    }

    @Override
    protected int getTerminalWidgetWidth() {
        return WIDTH;
    }

    @Override
    protected int getTerminalWidgetHeight() {
        return 60;
    }

    @Override
    protected Flow createTerminalRightCornerColumn(ModularPanel panel, PanelSyncManager sync) {
        return Flow.row()
            .coverChildren()
            .rightRel(0, 6, 0)
            .bottomRel(0, 6, 0)
            .childIf(multiblock.supportsShutdownReasonHoverable(), () -> createShutdownReasonHoverableTerminal(sync))
            .childIf(multiblock.supportsMaintenanceIssueHoverable(), () -> createMaintIssueHoverableTerminal(sync))
            .childIf(multiblock.supportsLogo(), () -> makeLogoWidget(sync, panel));
    }

    private ParentWidget<?> speciesPage(SpeciesView view, PanelSyncManager sync) {
        ParentWidget<?> page = new ParentWidget<>().size(WIDTH, 114);
        page.child(
            new TextFieldWidget().value(view.search)
                .setMaxLength(128)
                .autoUpdateOnChange(true)
                .size(WIDTH, 18)
                .tooltipBuilder(t -> { t.addLine(IKey.lang("gtnl.crop_breeder.search")); }));
        for (int i = 0; i < SPECIES_PER_PAGE; i++) {
            final int slot = i;
            Supplier<String> id = () -> view.id(slot);
            page.child(
                cropSlot(id, 7 + i % 10 * 22, 24 + i / 10 * 22).setEnabledIf(
                    widget -> !id.get()
                        .isEmpty())
                    .tooltipBuilder(t -> {
                        if (view == archiveView && recoverableSeeds.contains(id.get()))
                            t.addLine(EnumChatFormatting.GREEN + tr("gtnl.crop_breeder.recover_seed"));
                    })
                    .onMousePressed(button -> {
                        String crop = id.get();
                        if (button == 0) {
                            draft.setStringValue(crop);
                            pages.setPage(0);
                        } else if (button == 1 && view == archiveView
                            && recoverableSeeds.contains(crop)
                            && sync.getCursorItem() == null) {
                                sync.callSyncedAction(
                                    RECOVER_SEED,
                                    buffer -> ByteBufUtils.writeUTF8String(buffer, crop));
                            }
                        return true;
                    }));
        }
        page.child(
            label(() -> tr("gtnl.crop_breeder.empty"), 6, 47, WIDTH - 12).setEnabledIf(
                widget -> view.filtered()
                    .isEmpty()));
        page.child(button("<", 0, 96, () -> view.page = Math.max(0, view.page - 1)));
        page.child(button(">", WIDTH - 18, 96, () -> view.page = Math.min(view.pageCount() - 1, view.page + 1)));
        page.child(
            label(
                () -> tr(
                    "gtnl.crop_breeder.page",
                    view.filtered()
                        .size(),
                    view.page + 1,
                    view.pageCount()),
                24,
                98,
                WIDTH - 48));
        return page;
    }

    private ParentWidget<?> routePage() {
        ParentWidget<?> page = new ParentWidget<>().size(WIDTH, BODY_HEIGHT);
        VerticalScrollData vertical = new VerticalScrollData();
        HorizontalScrollData horizontal = new HorizontalScrollData();
        ScrollWidget<?> viewport = new BreedingRouteViewport(vertical).showScrollShadows(false)
            .pos(0, 18)
            .size(ROUTE_WIDTH + 4, ROUTE_HEIGHT)
            .background(IDrawable.EMPTY);
        viewport.getScrollArea()
            .setScrollDataX(horizontal);
        routeWidget = new BreedingRouteWidget(viewport, vertical, horizontal);
        viewport.child(routeWidget);
        page.child(
            label(() -> tr("gtnl.crop_breeder.route_summary", route.size()), 0, 2, WIDTH - 24)
                .tooltipBuilder(t -> { t.addLine(IKey.lang("gtnl.crop_breeder.route_hint")); }));
        page.child(
            new ButtonWidget<>().pos(WIDTH - 18, 0)
                .size(18)
                .background(GTGuiTextures.BUTTON_STANDARD)
                .overlay(new ItemDrawable(Items.compass).asIcon())
                .tooltipBuilder(t -> t.addLine(IKey.lang("gtnl.crop_breeder.focus_target")))
                .onMousePressed(button -> {
                    if (button == 0) routeWidget.focusTarget();
                    return true;
                }));
        page.child(viewport);
        page.child(
            label(() -> tr("gtnl.crop_breeder.no_route"), 0, 30, WIDTH).setEnabledIf(
                widget -> route.isEmpty() && routeWidget.history.isEmpty()
                    && !archiveSet.contains(target.getStringValue())));
        return page;
    }

    private String washStatus() {
        String chances = tr(
            "gtnl.crop_breeder.wash_chances",
            CropBreedingChance.washIncreaseChance(),
            CropBreedingChance.washUnchangedChance(),
            CropBreedingChance.washDecreaseChance());
        int result = lastWash.getIntValue();
        int stat = result / 3, delta = result % 3 - 1;
        if (stat < 1 || stat > 3) return chances;
        String statName = tr(WASH_STAT_KEYS[stat - 1]);
        String outcome = delta > 0 ? EnumChatFormatting.DARK_GREEN + "+1"
            : delta < 0 ? EnumChatFormatting.DARK_RED + "-1" : tr("gtnl.crop_breeder.wash_unchanged");
        return chances + " | " + tr("gtnl.crop_breeder.wash_last", statName, outcome + EnumChatFormatting.RESET);
    }

    private double routeProgress(String id) {
        if (duration.getIntValue() > 0 && id.equals(activeBreedingCrop()))
            return Math.min(1D, progress.getIntValue() / (double) duration.getIntValue());
        return archiveSet.contains(id) ? 1D : 0D;
    }

    private BranchProgressWidget routeConnection(RouteNode node) {
        int[] sources = new int[node.parents.size()];
        for (int i = 0; i < sources.length; i++) sources[i] = node.parents.get(i).x + 9;
        return new BranchProgressWidget()
            .layout(node.x + 9, node.y + node.height() + 2, node.junctionY(), node.parents.get(0).y - 2, sources)
            .textures(ROUTE_LINE_EMPTY, ROUTE_LINE_FULL, ROUTE_ARROW_EMPTY, ROUTE_ARROW_FULL)
            .completedTextures(ROUTE_LINE_COMPLETE, ROUTE_ARROW_COMPLETE)
            .value(() -> routeProgress(node.uid))
            .completed(() -> archiveSet.contains(node.uid) && !node.uid.equals(activeBreedingCrop()))
            .tooltipAutoUpdate(true)
            .tooltipBuilder(
                tooltip -> tooltip.addLine(name(node.uid))
                    .addLine(tr("gtnl.crop_breeder.crop_chance", effectiveChance(node.uid))));
    }

    private void addStep(ParentWidget<?> page, Supplier<NBTTagCompound> step, int y) {
        for (int i = 0; i < 4; i++) {
            final int parent = i;
            page.child(
                cropSlot(
                    () -> step.get()
                        .getString("parent" + parent),
                    i * 28,
                    y));
        }
        page.child(new ProgressWidget().value(new DoubleValue.Dynamic(() -> {
            if (duration.getIntValue() <= 0 || !step.get()
                .getString("result")
                .equals(activeBreedingCrop())) return 0D;
            return Math.min(1D, progress.getIntValue() / (double) duration.getIntValue());
        }, null))
            .texture(GTGuiTextures.PROGRESSBAR_ARROW_STANDARD, 20)
            .direction(ProgressWidget.Direction.RIGHT)
            .pos(120, y)
            .size(20, 18));
        page.child(
            cropSlot(
                () -> step.get()
                    .getString("result"),
                154,
                y,
                () -> GTUtility.getTier(
                    step.get()
                        .getLong("eu"))).tooltipBuilder(t -> {
                            NBTTagList requirements = step.get()
                                .getTagList("requirements", 10);
                            for (int i = 0; i < requirements.tagCount(); i++) {
                                t.addLine(requirementTooltipLine(requirements.getCompoundTagAt(i)));
                            }
                        }));
        page.child(label(() -> {
            String id = step.get()
                .getString("result");
            return id.isEmpty() ? "" : effectiveChance(id) + "%";
        }, 177, y + 5, WIDTH - 177));
    }

    private SlotLikeButtonWidget cropSlot(Supplier<String> id, int x, int y) {
        return cropSlot(id, x, y, () -> voltageTierOf(id.get()));
    }

    private static int voltageTierOf(String id) {
        ICropCard crop = CropRegistry.instance.get(id);
        return crop == null ? VoltageIndex.LV : CropBreedingRecipeRules.requiredVoltageTier(crop);
    }

    private SlotLikeButtonWidget cropSlot(Supplier<String> id, int x, int y, IntSupplier requiredTier) {
        return new SlotLikeButtonWidget(() -> icon(id.get())).pos(x, y)
            .size(18)
            .tooltipAutoUpdate(true)
            .tooltipBuilder(t -> {
                ItemStack stack = icon(id.get());
                if (stack == null) return;
                t.addFromItem(stack);
                ICropCard crop = CropRegistry.instance.get(id.get());
                t.addLine(
                    tr(
                        "gtnl.crop_breeder.breeding_grade",
                        crop == null ? 1 : CropBreedingRecipeRules.breedingGrade(crop)));
                t.addLine(
                    tr(
                        "gtnl.crop_breeder.required_voltage",
                        GTValues.VN[Math
                            .max(VoltageIndex.HV, Math.min(GTValues.VN.length - 1, requiredTier.getAsInt()))]));
                if (crop == null) return;
                t.addLine(tr("gtnl.crop_breeder.crop_chance", effectiveChance(id.get())));
            });
    }

    private String activeBreedingCrop() {
        return washingOperation.getBoolValue() ? "" : active.getStringValue();
    }

    private int effectiveChance(String id) {
        if (duration.getIntValue() > 0 && id.equals(activeBreedingCrop())) return chance.getIntValue();
        return CropBreedingChance.percent(CropRegistry.instance.get(id));
    }

    private static String requirementLabel(NBTTagCompound requirement) {
        if (requirement.getBoolean("automatic")) return tr("gtnl.crop_breeder.soil_automatic");
        return tr(
            requirement.getBoolean("soil") ? "gtnl.crop_breeder.soil_requirement"
                : "gtnl.crop_breeder.catalyst_requirement");
    }

    private CatalystDisplay catalystDisplay(NBTTagCompound requirement) {
        return catalystDisplays.computeIfAbsent(requirement, tag -> new CatalystDisplay(tag.getTagList("options", 10)));
    }

    private boolean hasSubstrateCheckmark(NBTTagCompound requirement) {
        return requirement.getBoolean("soil")
            && (requirement.getBoolean("automatic") || archiveSet.contains(requirement.getString("crop"))
                || presentSubstrates.containsKey(requirement.getString("key")));
    }

    private ItemStack requirementItem(NBTTagCompound requirement) {
        ItemStack present = requirement.getBoolean("soil") ? presentSubstrates.get(requirement.getString("key")) : null;
        return present == null ? catalystDisplay(requirement).get() : present;
    }

    private String requirementTooltipLine(NBTTagCompound requirement) {
        boolean soil = requirement.getBoolean("soil");
        ItemStack display = requirementItem(requirement);
        String name = display == null ? tr("gtnl.crop_breeder.requirement_unavailable") : display.getDisplayName();
        if (soil) {
            return tr("gtnl.crop_breeder.required_soil", name)
                + (hasSubstrateCheckmark(requirement) ? " " + EnumChatFormatting.GREEN + "✔" + EnumChatFormatting.RESET
                    : "");
        }
        return tr("gtnl.crop_breeder.required_catalyst", name, display == null ? 0 : display.stackSize);
    }

    private ItemDisplayWidget catalystIcon(NBTTagCompound requirement) {
        CatalystDisplay display = catalystDisplay(requirement);
        return new SearchableItemDisplayWidget()
            .item(new ObjectValue.Dynamic<>(ItemStack.class, () -> requirementItem(requirement), value -> {}))
            .size(16)
            .disableThemeBackground(true)
            .disableHoverThemeBackground(true)
            .overlay((context, x, y, width, height, theme) -> {
                if (hasSubstrateCheckmark(requirement))
                    GuiDraw.drawText("✔", x + width - 7, y + height - 8, 0.8F, 0xFF55FF55, true);
            })
            .tooltipAutoUpdate(true)
            .tooltipBuilder(t -> {
                ItemStack stack = requirementItem(requirement);
                if (stack != null) t.addFromItem(stack);
                t.addLine(requirementLabel(requirement));
                if (requirement.getBoolean("soil")) {
                    if (archiveSet.contains(requirement.getString("crop")))
                        t.addLine(EnumChatFormatting.GREEN + tr("gtnl.crop_breeder.substrate_archived"));
                    if (!requirement.getBoolean("automatic")) t.addLine(
                        tr(
                            presentSubstrates.containsKey(requirement.getString("key"))
                                ? "gtnl.crop_breeder.substrate_detected"
                                : "gtnl.crop_breeder.substrate_missing"));
                }
                if (!requirement.getBoolean("automatic")) t.addLine(
                    tr(
                        "gtnl.crop_breeder.alternatives",
                        display.alternatives.length,
                        stack == null ? 0 : stack.stackSize));
            });
    }

    private static class SearchableItemDisplayWidget extends ItemDisplayWidget {

        private final Slot neiSlot = new Slot(new InventoryBasic("", false, 1), 0, 0, 0);

        @Override
        @SideOnly(Side.CLIENT)
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            super.draw(context, widgetTheme);
            if (!ModularUI.Mods.NEI.isLoaded()) return;
            GuiContainerManager manager = GuiContainerManager.getManager();
            var screen = getScreen().getScreenWrapper()
                .getGuiScreen();
            if (manager == null || !(screen instanceof GuiContainer container) || manager.window != container) return;
            neiSlot.putStack(getStackForRecipeViewer());
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(1, 1, 0);
                GL11.glScalef((getArea().width - 2) / 16F, (getArea().height - 2) / 16F, 1);
                manager.renderSlotOverlay(neiSlot);
            } finally {
                GL11.glPopMatrix();
            }
        }
    }

    private static class CatalystDisplay implements Supplier<ItemStack> {

        private final ItemStack[] alternatives;

        private CatalystDisplay(NBTTagList options) {
            List<ItemStack> stacks = new ArrayList<>();
            for (int i = 0; i < options.tagCount(); i++) {
                ItemStack stack = ItemStack.loadItemStackFromNBT(options.getCompoundTagAt(i));
                if (stack != null) stacks.add(stack);
            }
            alternatives = stacks.isEmpty() ? new ItemStack[0] : new PositionedStack(stacks, 0, 0).items;
        }

        @Override
        public ItemStack get() {
            return alternatives.length == 0 ? null
                : alternatives[(int) (System.currentTimeMillis() / 1000 % alternatives.length)];
        }
    }

    private ItemStack icon(String id) {
        return icons.computeIfAbsent(id, key -> {
            ICropCard crop = CropRegistry.instance.get(key);
            return crop == null ? null : crop.getSeedItem(SeedStats.DEFAULT_ANALYZED);
        });
    }

    private static ButtonWidget<?> button(String text, int x, int y, Runnable action) {
        return new ButtonWidget<>().pos(x, y)
            .size(18, 16)
            .background(GTGuiTextures.BUTTON_STANDARD)
            .overlay(IKey.str(text))
            .onMousePressed(mouse -> {
                if (mouse == 0) action.run();
                return true;
            });
    }

    private static Widget<?> label(Supplier<String> text, int x, int y, int width) {
        return new Widget<>().pos(x, y)
            .size(width, 12)
            .overlay((context, left, top, w, h, theme) -> {
                String full = text.get();
                String visible = context.getFontRenderer()
                    .getStringWidth(full) * 0.8F > w ? context.getFontRenderer()
                        .trimStringToWidth(full, (int) (w / 0.8F) - 6) + "…" : full;
                GuiDraw.drawText(visible, left, top + 2, 0.8F, 0xFF202020, false);
            })
            .tooltipAutoUpdate(true)
            .tooltipBuilder(t -> t.addLine(text.get()));
    }

    private static String name(String id) {
        ICropCard crop = CropRegistry.instance.get(id);
        return crop == null ? id : StatCollector.translateToLocal(crop.getUnlocalizedName());
    }

    private static String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted(key, args);
    }

    private class BreedingRouteWidget extends ParentWidget<BreedingRouteWidget> implements IViewport, Interactable {

        private final ScrollWidget<?> viewport;
        private final VerticalScrollData vertical;
        private final HorizontalScrollData horizontal;
        private List<NBTTagCompound> lastSteps;
        private String lastTarget = "";
        private boolean lastTargetArchived;
        private final Map<String, NBTTagCompound> history = new LinkedHashMap<>();
        private RouteLayout layout = new RouteLayout(Collections.emptyList(), "");
        private final Animator zoomAnimation = new Animator().duration(160)
            .curve(Interpolation.QUAD_OUT)
            .onUpdate(this::applyZoom);
        private float zoom = 1F;
        private float targetZoom = 1F;
        private float zoomAnchorX;
        private float zoomAnchorY;
        private float zoomContentX;
        private float zoomContentY;
        private int dragX;
        private int dragY;
        private int startScrollX;
        private int startScrollY;

        private BreedingRouteWidget(ScrollWidget<?> viewport, VerticalScrollData vertical,
            HorizontalScrollData horizontal) {
            this.viewport = viewport;
            this.vertical = vertical;
            this.horizontal = horizontal;
            pos(0, 0).size(ROUTE_WIDTH, ROUTE_HEIGHT - 4);
        }

        @Override
        public void onUpdate() {
            super.onUpdate();
            String currentTarget = target.getStringValue();
            boolean targetArchived = archiveSet.contains(currentTarget);
            if (lastSteps == route && lastTarget.equals(currentTarget) && lastTargetArchived == targetArchived) return;
            boolean targetChanged = !lastTarget.equals(currentTarget) || lastSteps == null
                || (lastSteps.isEmpty() && !route.isEmpty());
            lastSteps = route;
            lastTarget = currentTarget;
            lastTargetArchived = targetArchived;
            if (targetChanged) {
                stopZoom();
                history.clear();
            }
            for (NBTTagCompound step : route) history.put(step.getString("result"), step);
            layout = new RouteLayout(
                new ArrayList<>(history.values()),
                history.isEmpty() && !targetArchived ? "" : currentTarget);
            removeAll();
            for (RouteNode node : layout.nodes.values()) {
                if (!node.parents.isEmpty()) child(routeConnection(node));
            }
            for (RouteNode node : layout.nodes.values()) {
                child(
                    cropSlot(
                        () -> node.uid,
                        node.x,
                        node.y,
                        () -> node.step == null ? voltageTierOf(node.uid) : GTUtility.getTier(node.step.getLong("eu")))
                            .tooltipBuilder(t -> {
                                NBTTagList requirements = node.requirements;
                                for (int i = 0; i < requirements.tagCount(); i++) {
                                    t.addLine(requirementTooltipLine(requirements.getCompoundTagAt(i)));
                                }
                            }));
                NBTTagList requirements = node.requirements;
                for (int i = 0; i < requirements.tagCount(); i++) {
                    child(catalystIcon(requirements.getCompoundTagAt(i)).pos(node.x + 1, node.y + 18 + i * 16));
                }
            }
            updateCanvasSize();
            if (targetChanged) focusTarget();
            else {
                vertical.clamp(viewport.getScrollArea());
                horizontal.clamp(viewport.getScrollArea());
            }
        }

        private void focusTarget() {
            stopZoom();
            RouteNode node = layout.nodes.get(target.getStringValue());
            vertical.scrollTo(viewport.getScrollArea(), node == null ? 0 : Math.round((node.y - 10) * zoom));
            horizontal.scrollTo(
                viewport.getScrollArea(),
                node == null ? 0
                    : Math.round(contentOffsetX() + (node.x + 9) * zoom)
                        - horizontal.getFullVisibleSize(viewport.getScrollArea()) / 2);
        }

        private void resetView() {
            stopZoom();
            zoom = targetZoom = 1F;
            updateCanvasSize();
            focusTarget();
        }

        @Override
        public void transformChildren(IViewportStack stack) {
            stack.translate(contentOffsetX(), 0);
            stack.scale(zoom, zoom);
        }

        private float contentOffsetX() {
            return Math.max(0F, (ROUTE_WIDTH - layout.width * zoom) / 2F);
        }

        private void setZoom(float value, float anchorX, float anchorY) {
            float minimumZoom = Math
                .min(MIN_ROUTE_ZOOM, Math.min((ROUTE_WIDTH - 8F) / layout.width, (ROUTE_HEIGHT - 12F) / layout.height));
            float nextZoom = Math.max(minimumZoom, Math.min(MAX_ROUTE_ZOOM, value));
            if (nextZoom == targetZoom) return;
            zoomAnimation.stop(true);
            zoomAnchorX = anchorX;
            zoomAnchorY = anchorY;
            zoomContentX = (horizontal.getScroll() + anchorX - contentOffsetX()) / zoom;
            zoomContentY = (vertical.getScroll() + anchorY) / zoom;
            targetZoom = nextZoom;
            zoomAnimation.bounds(zoom, targetZoom)
                .animate();
        }

        private void applyZoom(double value) {
            zoom = (float) value;
            updateCanvasSize();
            horizontal
                .scrollTo(viewport.getScrollArea(), Math.round(contentOffsetX() + zoomContentX * zoom - zoomAnchorX));
            vertical.scrollTo(viewport.getScrollArea(), Math.round(zoomContentY * zoom - zoomAnchorY));
        }

        private void updateCanvasSize() {
            int width = Math.max(ROUTE_WIDTH, (int) Math.ceil(layout.width * zoom));
            int height = Math.max(ROUTE_HEIGHT - 4, (int) Math.ceil(layout.height * zoom));
            size(width, height);
            getArea().setSize(width, height);
            horizontal.setScrollSize(width);
            vertical.setScrollSize(height);
            viewport.scheduleResize();
            scheduleResize();
        }

        private void stopZoom() {
            zoomAnimation.stop(true);
            targetZoom = zoom;
        }

        @Override
        public void dispose() {
            stopZoom();
            super.dispose();
        }

        @Override
        public @NotNull Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            stopZoom();
            dragX = getContext().getAbsMouseX();
            dragY = getContext().getAbsMouseY();
            startScrollX = horizontal.getScroll();
            startScrollY = vertical.getScroll();
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int button, long timeSinceClick) {
            if (button == 0) {
                vertical.scrollTo(viewport.getScrollArea(), startScrollY + dragY - getContext().getAbsMouseY());
                horizontal.scrollTo(viewport.getScrollArea(), startScrollX + dragX - getContext().getAbsMouseX());
            }
        }
    }

    private class BreedingRouteViewport extends ScrollWidget<BreedingRouteViewport> {

        private final Area contentClip = new Area();

        private BreedingRouteViewport(VerticalScrollData vertical) {
            super(vertical);
        }

        @Override
        public @NotNull Result onMousePressed(int button) {
            if (button == 2) {
                routeWidget.resetView();
                return Result.SUCCESS;
            }
            if (button == 0) routeWidget.stopZoom();
            return super.onMousePressed(button);
        }

        @Override
        public boolean onMouseScroll(UpOrDown direction, int amount) {
            if (Interactable.hasControlDown()) {
                routeWidget.setZoom(
                    routeWidget.targetZoom * (float) Math.pow(1.2D, direction.modifier),
                    getContext().getMouseX(),
                    getContext().getMouseY());
                return true;
            }
            routeWidget.stopZoom();
            var area = getScrollArea();
            var scroll = area.getScrollX()
                .isScrollBarActive(area)
                && (Interactable.hasShiftDown() || !area.getScrollY()
                    .isScrollBarActive(area)) ? area.getScrollX() : area.getScrollY();
            if (!scroll.isScrollBarActive(area)) return false;
            int previous = scroll.getScroll();
            scroll.scrollBy(area, -direction.modifier * scroll.getScrollSpeed());
            return previous != scroll.getScroll() || scroll.isCancelScrollEdge();
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void preDraw(ModularGuiContext context, boolean transformed) {
            if (!transformed) {
                var area = getScrollArea();
                contentClip.setSize(
                    area.getScrollX()
                        .getFullVisibleSize(area),
                    area.getScrollY()
                        .getFullVisibleSize(area));
                Stencil.applyAtZero(contentClip, context);
            }
        }
    }

    private static class RouteLayout {

        private final Map<String, RouteNode> nodes = new LinkedHashMap<>();
        private final int width;
        private final int height;

        private RouteLayout(List<NBTTagCompound> steps, String target) {
            Map<String, NBTTagCompound> byResult = new HashMap<>();
            for (NBTTagCompound step : steps) byResult.put(step.getString("result"), step);
            RouteNode root = new RouteNode(target);
            ArrayDeque<RouteNode> pending = new ArrayDeque<>();
            if (!target.isEmpty()) {
                nodes.put(target, root);
                pending.add(root);
            }
            Set<String> expanded = new ObjectOpenHashSet<>();
            while (!pending.isEmpty()) {
                RouteNode result = pending.remove();
                result.step = byResult.get(result.uid);
                if (result.step != null) result.requirements = result.step.getTagList("requirements", 10);
                if (result.step == null || !expanded.add(result.uid)) continue;
                for (int parentIndex = 0; parentIndex < 4; parentIndex++) {
                    String uid = result.step.getString("parent" + parentIndex);
                    if (uid.isEmpty() || uid.equals(result.uid)) continue;
                    if (result.parents.stream()
                        .anyMatch(parent -> parent.uid.equals(uid))) continue;
                    RouteNode parent = new RouteNode(uid);
                    parent.depth = result.depth + 1;
                    parent.requirements = result.step.getTagList("parentRequirements" + parentIndex, 10);
                    result.parents.add(parent);
                    nodes.put("#parent:" + nodes.size(), parent);
                    pending.add(parent);
                }
            }
            List<RouteNode> ordered = new ArrayList<>(nodes.values());
            for (int i = ordered.size() - 1; i >= 0; i--) layoutParents(ordered.get(i));
            int left = 0, right = 0;
            for (int value : root.leftContour) left = Math.min(left, value);
            for (int value : root.rightContour) right = Math.max(right, value);
            width = Math.max(ROUTE_WIDTH, right - left + 54);
            root.x = (width - (right - left)) / 2 - left - 9;
            for (RouteNode node : ordered) {
                for (int i = 0; i < node.parents.size(); i++) {
                    node.parents.get(i).x = node.x + (2 * i - node.parents.size() + 1) * node.parentSpacing / 2;
                }
            }
            Int2IntOpenHashMap rowHeights = new Int2IntOpenHashMap();
            IntOpenHashSet branchingRows = new IntOpenHashSet();
            for (RouteNode node : ordered) {
                rowHeights.put(node.depth, Math.max(rowHeights.get(node.depth), node.height()));
                if (node.parents.size() >= 2) branchingRows.add(node.depth);
            }
            Int2IntOpenHashMap rowPositions = new Int2IntOpenHashMap();
            int rowY = 10;
            for (int depth = 0; depth < rowHeights.size(); depth++) {
                rowPositions.put(depth, rowY);
                rowY += rowHeights.get(depth) + 46 + (branchingRows.contains(depth) ? JUNCTION_RISE : 0);
            }
            int bottom = 0;
            for (int i = ordered.size() - 1; i >= 0; i--) {
                RouteNode node = ordered.get(i);
                node.y = rowPositions.get(node.depth);
                node.rowContentHeight = rowHeights.get(node.depth);
                bottom = Math.max(bottom, node.y + node.height() + 10);
            }
            height = Math.max(ROUTE_HEIGHT - 4, bottom);
        }

        private static void layoutParents(RouteNode node) {
            if (node.parents.isEmpty()) return;
            int spacing = 54, levels = 0;
            for (int i = 0; i < node.parents.size(); i++) {
                RouteNode first = node.parents.get(i);
                levels = Math.max(levels, first.leftContour.length);
                for (int j = i + 1; j < node.parents.size(); j++) {
                    RouteNode second = node.parents.get(j);
                    for (int depth = 0; depth
                        < Math.min(first.rightContour.length, second.leftContour.length); depth++) {
                        int gap = first.rightContour[depth] - second.leftContour[depth] + 54;
                        spacing = Math.max(spacing, (int) Math.ceil(gap / (double) (j - i)));
                    }
                }
            }
            node.parentSpacing = (spacing + 1) / 2 * 2;
            node.leftContour = new int[levels + 1];
            node.rightContour = new int[levels + 1];
            for (int depth = 1; depth <= levels; depth++) {
                node.leftContour[depth] = Integer.MAX_VALUE;
                node.rightContour[depth] = Integer.MIN_VALUE;
            }
            for (int i = 0; i < node.parents.size(); i++) {
                RouteNode parent = node.parents.get(i);
                int offset = (2 * i - node.parents.size() + 1) * node.parentSpacing / 2;
                for (int depth = 0; depth < parent.leftContour.length; depth++) {
                    node.leftContour[depth + 1] = Math
                        .min(node.leftContour[depth + 1], offset + parent.leftContour[depth]);
                    node.rightContour[depth + 1] = Math
                        .max(node.rightContour[depth + 1], offset + parent.rightContour[depth]);
                }
            }
        }
    }

    private static class RouteNode {

        private final String uid;
        private final List<RouteNode> parents = new ArrayList<>(4);
        private NBTTagCompound step;
        private NBTTagList requirements = new NBTTagList();
        private int depth;
        private int x;
        private int y;
        private int rowContentHeight;
        private int parentSpacing;
        private int[] leftContour = { 0 };
        private int[] rightContour = { 0 };

        private RouteNode(String uid) {
            this.uid = uid;
        }

        private int height() {
            return 18 + requirements.tagCount() * 16;
        }

        private int junctionY() {
            return y + rowContentHeight + 2 + JUNCTION_RISE;
        }

    }

    private static class RouteArrowTexture extends UITexture {

        private final boolean arrowHead;

        private RouteArrowTexture(boolean full, int color) {
            this(full, color, true);
        }

        private RouteArrowTexture(boolean full, int color, boolean arrowHead) {
            super(
                GTGuiTextures.PROGRESSBAR_ARROW_STANDARD.getLocation(),
                0,
                full ? 0.5F : 0,
                1,
                full ? 1 : 0.5F,
                ColorType.DEFAULT,
                false,
                color);
            this.arrowHead = arrowHead;
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void draw(float x, float y, float width, float height) {
            drawArrow(x, y, width, height, 0, width, 0, 1);
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void drawSubArea(float x, float y, float width, float height, float uStart, float vStart, float uEnd,
            float vEnd, WidgetTheme theme) {
            if (uEnd <= uStart) return;
            applyColor(ColorType.DEFAULT.getColor(theme));
            float fullWidth = width / (uEnd - uStart);
            drawArrow(x, y, fullWidth, height, uStart * fullWidth, uEnd * fullWidth, vStart, vEnd);
        }

        @SideOnly(Side.CLIENT)
        private void drawArrow(float x, float y, float width, float height, float from, float to, float vStart,
            float vEnd) {
            if (!arrowHead) {
                drawSlice(x, y, height, from, to, 0, width, 0.05F, 0.5F, vStart, vEnd);
                return;
            }
            // Preserve the cap and arrowhead; only the straight shaft grows with the connection.
            drawSlice(x, y, height, from, to, 0, 1, 0, 0.05F, vStart, vEnd);
            drawSlice(x, y, height, from, to, 1, width - 10, 0.05F, 0.5F, vStart, vEnd);
            drawSlice(x, y, height, from, to, width - 10, width, 0.5F, 1, vStart, vEnd);
        }

        @SideOnly(Side.CLIENT)
        private void drawSlice(float x, float y, float height, float from, float to, float start, float end,
            float sourceStart, float sourceEnd, float vStart, float vEnd) {
            float left = Math.max(from, start), right = Math.min(to, end);
            if (right <= left || end <= start) return;
            float first = sourceStart + (sourceEnd - sourceStart) * (left - start) / (end - start);
            float last = sourceStart + (sourceEnd - sourceStart) * (right - start) / (end - start);
            GuiDraw.drawTexture(
                location,
                x + left - from,
                y,
                x + right - from,
                y + height,
                lerpU(first),
                lerpV(vStart),
                lerpU(last),
                lerpV(vEnd),
                nonOpaque);
        }
    }

    private static class SpeciesView {

        private final Supplier<List<String>> source;
        private final StringValue search = new StringValue("");
        private List<String> lastSource;
        private String lastSearch;
        private List<String> filtered = Collections.emptyList();
        private int page;

        private SpeciesView(Supplier<List<String>> source) {
            this.source = source;
        }

        private List<String> filtered() {
            List<String> current = source.get();
            String query = search.getStringValue()
                .trim()
                .toLowerCase(Locale.ROOT);
            if (lastSource != current || !query.equals(lastSearch)) {
                lastSource = current;
                lastSearch = query;
                filtered = new ArrayList<>();
                for (String id : current) {
                    if (id.toLowerCase(Locale.ROOT)
                        .contains(query)
                        || name(id).toLowerCase(Locale.ROOT)
                            .contains(query))
                        filtered.add(id);
                }
                filtered.sort(String::compareTo);
                page = 0;
            }
            return filtered;
        }

        private int pageCount() {
            return Math.max(1, (filtered().size() + SPECIES_PER_PAGE - 1) / SPECIES_PER_PAGE);
        }

        private String id(int slot) {
            List<String> list = filtered();
            int index = page * SPECIES_PER_PAGE + slot;
            return index < list.size() ? list.get(index) : "";
        }
    }

    private static class CropDropTextField extends TextFieldWidget
        implements RecipeViewerGhostIngredientSlot<ItemStack> {

        @Override
        public boolean handleDragAndDrop(ItemStack stack, int button) {
            ICropCard crop = stack == null ? null : CropRegistry.instance.get(stack);
            if (button != 0 || crop == null) return false;
            setText(crop.getId());
            onTextChanged();
            return true;
        }
    }
}
