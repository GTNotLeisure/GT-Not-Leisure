package com.science.gtnl.common.machine.multiblock;

import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.blockpos.BlockPos;
import com.gtnewhorizon.gtnhlib.util.ObjectPooler;
import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.block.blocks.tile.TileEntityLaserBeacon;
import com.science.gtnl.common.gui.modularui.multiblock.MeteorMinerGui;
import com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.config.MachineConfig;
import com.science.gtnl.loader.BlockLoader;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.enums.BlockIcons;
import com.science.gtnl.utils.enums.GTNLItemList;
import com.science.gtnl.utils.recipes.GTNLOverclockCalculator;
import com.science.gtnl.utils.structure.TileEntityStructureElement;

import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.GregTechTileClientEvents;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.objects.ItemData;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import it.unimi.dsi.fastutil.objects.ObjectArrayFIFOQueue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class MeteorMiner extends MultiMachineBase<MeteorMiner> implements ISurvivalConstructable {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String STRUCTURE_PIECE_TIER2 = "tier2";
    private static final String MMO_STRUCTURE_FILE_PATH = ScienceNotLeisure.RESOURCE_ROOT_ID + ":"
        + "multiblock/meteor_miner_one";
    private static final String MMT_STRUCTURE_FILE_PATH = ScienceNotLeisure.RESOURCE_ROOT_ID + ":"
        + "multiblock/meteor_miner_two";
    private static final String[][] shape_t1 = StructureUtils.readStructureFromFile(MMO_STRUCTURE_FILE_PATH);
    private static final String[][] shape_t2 = StructureUtils.readStructureFromFile(MMT_STRUCTURE_FILE_PATH);

    public TileEntityLaserBeacon renderer;
    private TileEntityLaserBeacon previousRenderer;
    public int xStart, yStart, zStart;
    public int fortuneTier = 0;
    public boolean isStartInitialized = false;
    public boolean hasFinished = true;
    public boolean isWaiting = false;
    public boolean isResetting = false;
    public boolean enableRender = true;
    public final Collection<ItemStack> itemDrop = new ObjectArrayList<>();
    public byte tierMachine = 0;

    private static final ObjectPooler<BlockPos> BLOCK_POS_POOL = new ObjectPooler<>(BlockPos::new);

    public ObjectArrayFIFOQueue<BlockPos> scanQueue = new ObjectArrayFIFOQueue<>();
    public ObjectArrayFIFOQueue<ObjectList<BlockPos>> rowQueue = new ObjectArrayFIFOQueue<>();

    private BitSet pendingTargets;
    private int nextTarget = -1;

    private static final int SEARCH_PERIOD = 20;
    public static final int SCAN_WIDTH = 101;
    public static final int SCAN_HEIGHT = 150;
    public static final int SCAN_DEPTH = 101;
    public static final int MAX_BLOCKS_PER_CYCLE = MachineConfig.meteor_miner.meteorMinerMaxBlockPerCycle;
    public static final int MAX_ROWS_PER_CYCLE = MachineConfig.meteor_miner.meteorMinerMaxRowPerCycle;

    public MeteorMiner(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MeteorMiner(String aName) {
        super(aName);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.meteor_miner.name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MeteorMiner(this.mName);
    }

    @Override
    public boolean shouldCheckRecipeThisTick(long aTick, IGregTechTileEntity aBaseMetaTileEntity) {
        if (isResetting) return true;
        if (isWaiting && isStartInitialized
            && !aBaseMetaTileEntity.hasWorkJustBeenEnabled()
            && !aBaseMetaTileEntity.hasInventoryBeenModified()) {
            // Ignore repeated hatch notifications while looking for blocks. Only a hit needs a recipe transaction.
            return probeBeam() || scanLoadedChunks(null, (int) (aTick % SEARCH_PERIOD), SEARCH_PERIOD);
        }
        return super.shouldCheckRecipeThisTick(aTick, aBaseMetaTileEntity) || aTick % SEARCH_PERIOD == 0;
    }

    @Override
    public IStructureDefinition<MeteorMiner> getStructureDefinition() {
        return StructureDefinition.<MeteorMiner>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape_t1))
            .addShape(STRUCTURE_PIECE_TIER2, StructureUtility.transpose(shape_t2))
            .addElement('A', GTStructureUtility.chainAllGlasses())
            .addElement('B', Casings.SuperconductingCoilBlock.asElement())
            .addElement('C', Casings.NaquadahCoilBlock.asElement())
            .addElement('D', GTStructureUtility.ofFrame(Materials.StainlessSteel))
            .addElement('E', Casings.StructuralSolarCasing.asElement())
            .addElement('F', Casings.ThermallyInsulatedCasing.asElement())
            .addElement(
                'G',
                new TileEntityStructureElement<>(
                    StructureUtility.ofBlock(BlockLoader.laserBeacon, 0),
                    TileEntityLaserBeacon.class,
                    (machine, beacon) -> {
                        machine.renderer = beacon;
                        return true;
                    }))
            .addElement(
                'H',
                GTStructureUtility.buildHatchAdder(MeteorMiner.class)
                    .atLeast(HatchElement.Maintenance, HatchElement.OutputBus, HatchElement.Energy)
                    .casingIndex(Casings.StructuralSolarCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(Casings.StructuralSolarCasing.asElement()))
            .addElement(
                'I',
                GTStructureUtility.buildHatchAdder(MeteorMiner.class)
                    .hatchClass(MTEHatchInputBus.class)
                    .description(HatchElement.InputBus::getDescriptionLangKey)
                    .shouldReject(t -> !t.mInputBusses.isEmpty())
                    .adder(MeteorMiner::addInjector)
                    .casingIndex(Casings.StructuralSolarCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(Casings.StructuralSolarCasing.asElement()))
            .addElement(
                'J',
                GTStructureUtility.buildHatchAdder(MeteorMiner.class)
                    .atLeast(
                        HatchElement.Maintenance,
                        HatchElement.OutputBus,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy))
                    .casingIndex(Casings.MiningNeutroniumCasing.getTextureId())
                    .hint(1)
                    .buildAndChain(Casings.MiningNeutroniumCasing.asElement()))
            .addElement('K', Casings.FusionCoilBlock.asElement())
            .addElement('L', Casings.MiningNeutroniumCasing.asElement())
            .addElement('M', Casings.MiningBlackPlutoniumCasing.asElement())
            .addElement('N', Casings.HeatResistantTriniumPlatedCasing.asElement())
            .addElement('O', GTStructureUtility.ofFrame(Materials.Neutronium))
            .addElement('P', GTStructureUtility.ofFrame(Materials.BlackPlutonium))
            .build();
    }

    public boolean addInjector(IGregTechTileEntity aBaseMetaTileEntity, int aBaseCasingIndex) {
        IMetaTileEntity aMetaTileEntity = aBaseMetaTileEntity.getMetaTileEntity();
        if (aMetaTileEntity == null) return false;
        if (!(aMetaTileEntity instanceof MTEHatchInputBus bus)) return false;
        if (bus.getTierForStructure() > 0) return false;
        bus.updateTexture(aBaseCasingIndex);
        return mInputBusses.add(bus);
    }

    @Override
    public IAlignmentLimits getInitialAlignmentLimits() {
        return (d, r, f) -> (d.flag & (ForgeDirection.UP.flag | ForgeDirection.DOWN.flag)) == 0 && r.isNotRotated()
            && !f.isVerticallyFliped();
    }

    @Override
    public void onDisableWorking() {
        setLaserActive(false);
        super.onDisableWorking();
    }

    @Override
    public void onBlockDestroyed() {
        setLaserActive(false);
        super.onBlockDestroyed();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        if (stackSize.stackSize < 2) {
            buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, 9, 13, 7);
        } else buildPiece(STRUCTURE_PIECE_TIER2, stackSize, hintsOnly, 9, 15, 3);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return stackSize.stackSize < 2
            ? survivalBuildPiece(STRUCTURE_PIECE_MAIN, stackSize, 9, 13, 7, elementBudget, env, false, true)
            : survivalBuildPiece(STRUCTURE_PIECE_TIER2, stackSize, 9, 15, 3, elementBudget, env, false, true);
    }

    @Override
    public int getCasingTextureID() {
        return tierMachine > 1 ? Casings.MiningNeutroniumCasing.getTextureId()
            : Casings.StructuralSolarCasing.getTextureId();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity baseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        if (side == aFacing) {
            if (aActive) {
                return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_METEOR_MINER_ACTIVE)
                        .extFacing()
                        .build(),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_METEOR_MINER_ACTIVE_GLOW)
                        .extFacing()
                        .glow()
                        .build() };
            } else {
                return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_METEOR_MINER)
                        .extFacing()
                        .build(),
                    TextureFactory.builder()
                        .addIcon(BlockIcons.OVERLAY_FRONT_METEOR_MINER_GLOW)
                        .extFacing()
                        .glow()
                        .build() };
            }
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public void onValueUpdate(byte aValue) {
        if (tierMachine != aValue) {
            tierMachine = (byte) (aValue & 0x0F);
        }
    }

    @Override
    public byte getUpdateData() {
        if (tierMachine <= 0) return 0;
        return tierMachine;
    }

    @Override
    public TooltipStats getTooltipStats() {
        return null;
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public void onModeChangeByScrewdriver(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        enableRender = !enableRender;
        GTUtility.sendChatTrans(aPlayer, "gtnl.machine.meteor_miner.render." + (enableRender ? "enabled" : "disabled"));
        setLaserActive(mMaxProgresstime > 0 && getBaseMetaTileEntity().isAllowedToWork());
    }

    private void setLaserActive(boolean active) {
        boolean visible = active && enableRender;
        if (renderer != null && renderer.shouldRender != visible) renderer.setShouldRender(visible);
    }

    private void aimLaser(int targetY) {
        if (renderer == null || !enableRender) return;
        if (renderer.red != 1 || renderer.green != 0 || renderer.blue != 0) renderer.setColors(1, 0, 0);
        int range = targetY + 1 - renderer.yCoord;
        if (renderer.getRange() != range) renderer.setRange(range);
        setLaserActive(true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        tierMachine = 0;
        if (checkPiece(STRUCTURE_PIECE_MAIN, 9, 13, 7, errors)) {
            tierMachine = 1;
            errors.clear();
        } else if (checkPiece(STRUCTURE_PIECE_TIER2, 9, 15, 3, errors)) {
            tierMachine = 2;
            errors.clear();
        } else {
            errors.add(StructureErrorRegistry.UNKNOWN_TIER);
            return;
        }
        checkOneEnergyHatchMaybeExotic(errors);
        if (tierMachine == 1) checkHatchMin(errors, HatchElement.InputBus, 1);
        setupParameters();
    }

    @Override
    protected void onStructureCheckFinished(IGregTechTileEntity base) {
        super.onStructureCheckFinished(base);
        if (previousRenderer != null && (previousRenderer != renderer || !mMachine)) {
            previousRenderer.setShouldRender(false);
        }
        previousRenderer = null;
        if (!mMachine) {
            setLaserActive(false);
            renderer = null;
        } else if (renderer != null) {
            setStartCoords();
            renderer.setRotationFields(getExtendedFacing());
            setLaserActive(mMaxProgresstime > 0 && base.isAllowedToWork());
        }
        base.sendBlockEvent(GregTechTileClientEvents.CHANGE_CUSTOM_DATA, getUpdateData());
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        previousRenderer = renderer;
        renderer = null;
        this.tierMachine = 0;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MeteorMinerGui(this);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger("fortuneTier", this.fortuneTier);
        tag.setInteger("tierMachine", this.tierMachine);
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currentTip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(itemStack, currentTip, accessor, config);
        final NBTTagCompound tag = accessor.getNBTData();
        currentTip.add(
            StatCollector.translateToLocal("gtnl.machine.meteor_miner.info.machine_tier") + EnumChatFormatting.WHITE
                + tag.getInteger("tierMachine")
                + EnumChatFormatting.RESET);
        currentTip.add(
            StatCollector.translateToLocal("gtnl.machine.meteor_miner.info.fortune_tier") + EnumChatFormatting.WHITE
                + tag.getInteger("fortuneTier")
                + EnumChatFormatting.RESET);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setInteger("xStart", xStart);
        aNBT.setInteger("yStart", yStart);
        aNBT.setInteger("zStart", zStart);
        aNBT.setBoolean("isStartInitialized", isStartInitialized);
        aNBT.setBoolean("hasFinished", hasFinished);
        aNBT.setBoolean("isWaiting", isWaiting);
        aNBT.setBoolean("enableRender", enableRender);
        aNBT.setInteger("tierMachine", tierMachine);
        aNBT.setInteger("fortuneTier", fortuneTier);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        xStart = aNBT.getInteger("xStart");
        yStart = aNBT.getInteger("yStart");
        zStart = aNBT.getInteger("zStart");
        // Queues are transient, so saved scan progress cannot be resumed without rebuilding them.
        clearMiningQueues();
        isStartInitialized = false;
        hasFinished = aNBT.getBoolean("hasFinished");
        isWaiting = aNBT.getBoolean("isWaiting");
        // Older saves used an active 200-tick recipe while waiting and stored consumption as positive EU/t.
        if (isWaiting || mMaxProgresstime <= 0) {
            mProgresstime = 0;
            mMaxProgresstime = 0;
            lEUt = 0;
        } else if (lEUt > 0) {
            lEUt = -lEUt;
        }
        if (aNBT.hasKey("enableRender")) enableRender = aNBT.getBoolean("enableRender");
        tierMachine = aNBT.getByte("tierMachine");
        fortuneTier = aNBT.getInteger("fortuneTier");
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing() {
        if (isResetting) reset();
        isWaiting = false;
        if (tierMachine == 0 || tierMachine != getTierMachine(mInventory[1])) {
            return idle(SimpleCheckRecipeResult.ofFailure("gtnl.missing_schematic"));
        }

        if ((tierMachine == 1 ? MAX_BLOCKS_PER_CYCLE : MAX_ROWS_PER_CYCLE) <= 0)
            return idle(CheckRecipeResultRegistry.NO_RECIPE);

        if (hasFinished || !isStartInitialized) {
            setStartCoords();
            if (tierMachine == 1) prepareScanQueue();
            else prepareRowQueue();
            if (hasFinished) return waitForMeteor();
        }

        setElectricityStats();
        if (!isEnergyEnough()) return idle(CheckRecipeResultRegistry.insufficientPower(-lEUt));

        int targetY = tierMachine == 1 ? scanQueue.first().y
            : rowQueue.first()
                .get(0).y;
        setFortuneTier();
        boolean foundTarget = false;
        if (tierMachine == 1) {
            while (!scanQueue.isEmpty()) {
                BlockPos pos = scanQueue.dequeue();
                foundTarget |= mineIfPresent(pos.x, pos.y, pos.z);
                BLOCK_POS_POOL.releaseInstance(pos);
            }
        } else {
            while (!rowQueue.isEmpty()) {
                List<BlockPos> row = rowQueue.dequeue();
                for (BlockPos pos : row) foundTarget |= mineIfPresent(pos.x, pos.y, pos.z);
                BLOCK_POS_POOL.releaseInstances(row);
            }
        }

        // An unloaded chunk or a second miner can invalidate an entire batch while power is unavailable.
        if (!foundTarget) {
            clearMiningQueues();
            return waitForMeteor();
        }

        aimLaser(targetY);
        mOutputItems = itemDrop.toArray(new ItemStack[0]);
        itemDrop.clear();

        if (nextTarget < 0) {
            hasFinished = true;
            checkStructure(true, getBaseMetaTileEntity());
        } else {
            queueNextCycle(tierMachine != 1);
        }

        return SimpleCheckRecipeResult.ofSuccess("gtnl.meteor_mining");
    }

    private CheckRecipeResult waitForMeteor() {
        hasFinished = true;
        isWaiting = true;
        return idle(SimpleCheckRecipeResult.ofFailure("gtnl.meteor_waiting"));
    }

    private CheckRecipeResult idle(CheckRecipeResult result) {
        mProgresstime = 0;
        mMaxProgresstime = 0;
        lEUt = 0;
        setLaserActive(false);
        return result;
    }

    public int getTierMachine(ItemStack inventory) {
        if (inventory == null) return 0;
        return inventory.isItemEqual(GTNLItemList.MeteorMinerSchematic2.get(1)) ? 2
            : inventory.isItemEqual(GTNLItemList.MeteorMinerSchematic1.get(1)) ? 1 : 0;
    }

    public boolean isSpecificItem(ItemStack stack, String modId, String itemName) {
        ItemStack specificItem = GTModHandler.getModItem(modId, itemName, 1, 0);
        return specificItem != null && stack.getItem() == specificItem.getItem()
            && stack.getItemDamage() == specificItem.getItemDamage();
    }

    public void reset() {
        this.isResetting = false;
        this.isWaiting = false;
        clearMiningQueues();
        this.initializeDrillPos();
    }

    private void clearMiningQueues() {
        pendingTargets = null;
        nextTarget = -1;
        while (!scanQueue.isEmpty()) BLOCK_POS_POOL.releaseInstance(scanQueue.dequeue());
        while (!rowQueue.isEmpty()) BLOCK_POS_POOL.releaseInstances(rowQueue.dequeue());
    }

    public void startReset() {
        this.isResetting = true;
        // Finish an already mined batch before replacing its targets. Stopping would discard the drops.
        checkStructure(true, getBaseMetaTileEntity());
        enableWorking();
    }

    public void setFortuneTier() {
        this.fortuneTier = 0;

        if (this.tierMachine == 2) {
            this.fortuneTier = 5;
            return;
        }

        MTEHatchInputBus inputBus = getPrimaryInputBusForFortune();
        if (inputBus != null) {
            Optional<ItemStack> input = Optional.ofNullable(
                inputBus.getInventoryHandler()
                    .getStackInSlot(0));
            input.ifPresent(stack -> this.fortuneTier = getFortuneTierForItem(stack));
        }
    }

    public MTEHatchInputBus getPrimaryInputBusForFortune() {
        if (mInputBusses.isEmpty()) {
            return null;
        }
        MTEHatchInputBus inputBus = mInputBusses.get(0);
        if (inputBus == null || !inputBus.isValid()) {
            return null;
        }
        return inputBus;
    }

    public int getFortuneTierForItem(ItemStack stack) {
        if (isSpecificItem(stack, Mods.Botania.ID, "terraPick")) {
            return 4;
        } else if (isSpecificItem(stack, Mods.BloodMagic.ID, "boundPickaxe")) {
            return 3;
        } else if (isSpecificItem(stack, Mods.Thaumcraft.ID, "ItemPickaxeElemental")) {
            return 2;
        } else {
            return 0;
        }
    }

    public void prepareScanQueue() {
        prepareTargets(false);
    }

    public void prepareRowQueue() {
        prepareTargets(true);
    }

    private void prepareTargets(boolean byRow) {
        clearMiningQueues();
        BitSet targets = new BitSet();
        hasFinished = !scanLoadedChunks(targets, 0, 1);
        isStartInitialized = true;
        if (hasFinished) return;

        pendingTargets = targets;
        nextTarget = targets.nextSetBit(0);
        queueNextCycle(byRow);
    }

    // Only materialize the current cycle. Bit order preserves Y/X/Z even across chunk borders.
    private void queueNextCycle(boolean byRow) {
        int limit = byRow ? MAX_ROWS_PER_CYCLE : MAX_BLOCKS_PER_CYCLE;
        for (int i = 0; i < limit && nextTarget >= 0; i++) {
            int row = nextTarget / SCAN_DEPTH;
            int y = yStart + row / SCAN_WIDTH;
            int x = xStart - SCAN_WIDTH / 2 + row % SCAN_WIDTH;
            ObjectList<BlockPos> positions = byRow ? new ObjectArrayList<>() : null;
            do {
                int z = zStart - SCAN_DEPTH / 2 + nextTarget % SCAN_DEPTH;
                BlockPos pos = BLOCK_POS_POOL.getInstance()
                    .set(x, y, z);
                if (byRow) positions.add(pos);
                else scanQueue.enqueue(pos);
                nextTarget = pendingTargets.nextSetBit(nextTarget + 1);
            } while (byRow && nextTarget >= 0 && nextTarget / SCAN_DEPTH == row);
            if (byRow) rowQueue.enqueue(positions);
        }
        if (nextTarget < 0) pendingTargets = null;
    }

    public void mineAt(int x, int y, int z) {
        mineIfPresent(x, y, z);
    }

    private boolean mineIfPresent(int x, int y, int z) {
        World w = getBaseMetaTileEntity().getWorld();
        if (!canMineBlock(w, x, y, z)) return false;

        Block target = w.getBlock(x, y, z);
        int meta = w.getBlockMetadata(x, y, z);

        Collection<ItemStack> drops = target.getDrops(w, x, y, z, meta, 0);
        if (w.setBlockToAir(x, y, z)) {
            itemDrop.addAll(GTUtility.isOre(target, meta) ? getOutputByDrops(drops) : drops);
        }
        // A rejected removal is still a live target. Advance past it instead of restarting on the same block.
        return true;
    }

    public Collection<ItemStack> getOutputByDrops(Collection<ItemStack> oreBlockDrops) {
        long voltage = getMaxInputVoltage();
        List<ItemStack> outputItems = new ObjectArrayList<>(oreBlockDrops.size());
        for (ItemStack currentItem : oreBlockDrops) {
            if (!doUseMaceratorRecipe(currentItem)) {
                outputItems.add(multiplyStackSize(currentItem));
                continue;
            }
            GTRecipe recipe = RecipeMaps.maceratorRecipes.findRecipeQuery()
                .items(currentItem)
                .voltage(voltage)
                .find();
            if (recipe == null) {
                outputItems.add(currentItem);
                continue;
            }
            for (int i = 0; i < recipe.mOutputs.length; i++) {
                ItemStack output = recipe.mOutputs[i];
                if (output == null || getBaseMetaTileEntity().getRandomNumber(10000) >= recipe.getOutputChance(i))
                    continue;
                outputItems.add(multiplyStackSize(output.copy()));
            }
        }
        return outputItems;
    }

    public ItemStack multiplyStackSize(ItemStack itemStack) {
        itemStack.stackSize *= getBaseMetaTileEntity().getRandomNumber(this.fortuneTier + 1) + 1;
        return itemStack;
    }

    public boolean doUseMaceratorRecipe(ItemStack currentItem) {
        ItemData itemData = GTOreDictUnificator.getItemData(currentItem);
        return itemData == null || itemData.mPrefix != OrePrefixes.crushed && itemData.mPrefix != OrePrefixes.dustImpure
            && itemData.mPrefix != OrePrefixes.dust
            && itemData.mPrefix != OrePrefixes.gem
            && itemData.mPrefix != OrePrefixes.gemChipped
            && itemData.mPrefix != OrePrefixes.gemExquisite
            && itemData.mPrefix != OrePrefixes.gemFlawed
            && itemData.mPrefix != OrePrefixes.gemFlawless
            && itemData.mMaterial.mMaterial != Materials.Oilsands;
    }

    public void setStartCoords() {
        var base = getBaseMetaTileEntity();
        ForgeDirection back = getExtendedFacing().getRelativeBackInWorld();
        int offset = tierMachine == 1 ? 2 : 6;
        int x = base.getXCoord() + offset * back.offsetX;
        int y = base.getYCoord() + (tierMachine == 1 ? 14 : 16);
        int z = base.getZCoord() + offset * back.offsetZ;
        if (xStart == x && yStart == y && zStart == z) return;
        clearMiningQueues();
        isStartInitialized = false;
        xStart = x;
        yStart = y;
        zStart = z;
    }

    public void initializeDrillPos() {
        this.isStartInitialized = false;
        this.hasFinished = false;
    }

    public boolean checkIsBlock() {
        setStartCoords();
        return scanLoadedChunks(null, 0, 1);
    }

    // A centered impact can start on the next machine tick, even between visits to its chunk.
    private boolean probeBeam() {
        World world = getBaseMetaTileEntity().getWorld();
        int chunkX = xStart >> 4;
        int chunkZ = zStart >> 4;
        if (!world.getChunkProvider()
            .chunkExists(chunkX, chunkZ)) return false;
        Chunk chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
        int maxY = Math.min(world.getHeight(), yStart + SCAN_HEIGHT);
        for (ExtendedBlockStorage section : chunk.getBlockStorageArray()) {
            if (section == null || section.isEmpty()) continue;
            int toY = Math.min(maxY, section.getYLocation() + 16);
            for (int y = Math.max(yStart, section.getYLocation()); y < toY; y++) {
                Block block = section.getBlockByExtId(xStart & 15, y & 15, zStart & 15);
                if (isMineable(block, world, xStart, y, zStart)) return true;
            }
        }
        return false;
    }

    // Idle probes visit a slice of the area. Only a mining pass builds the ordered target set.
    private boolean scanLoadedChunks(BitSet targets, int first, int stride) {
        World world = getBaseMetaTileEntity().getWorld();
        var provider = world.getChunkProvider();
        int minX = (xStart - SCAN_WIDTH / 2) >> 4;
        int minZ = (zStart - SCAN_DEPTH / 2) >> 4;
        int width = ((xStart + SCAN_WIDTH / 2) >> 4) - minX + 1;
        int depth = ((zStart + SCAN_DEPTH / 2) >> 4) - minZ + 1;
        for (int index = first; index < width * depth; index += stride) {
            int chunkX = minX + index / depth;
            int chunkZ = minZ + index % depth;
            if (!provider.chunkExists(chunkX, chunkZ)) continue;
            if (scanChunk(world, world.getChunkFromChunkCoords(chunkX, chunkZ), targets)) return true;
        }
        return targets != null && !targets.isEmpty();
    }

    private boolean scanChunk(World world, Chunk chunk, BitSet targets) {
        int minX = Math.max(xStart - SCAN_WIDTH / 2, chunk.xPosition << 4);
        int maxX = Math.min(xStart + SCAN_WIDTH / 2 + 1, (chunk.xPosition + 1) << 4);
        int minZ = Math.max(zStart - SCAN_DEPTH / 2, chunk.zPosition << 4);
        int maxZ = Math.min(zStart + SCAN_DEPTH / 2 + 1, (chunk.zPosition + 1) << 4);
        int minY = Math.max(0, yStart);
        int maxY = Math.min(world.getHeight(), yStart + SCAN_HEIGHT);

        // Skip empty sections without relying on height maps, which can omit transparent blocks.
        for (ExtendedBlockStorage section : chunk.getBlockStorageArray()) {
            if (section == null || section.isEmpty()) continue;
            int fromY = Math.max(minY, section.getYLocation());
            int toY = Math.min(maxY, section.getYLocation() + 16);
            for (int y = fromY; y < toY; y++) {
                int layer = ((y - yStart) * SCAN_WIDTH + minX - xStart + SCAN_WIDTH / 2) * SCAN_DEPTH;
                for (int z = minZ; z < maxZ; z++) {
                    int index = layer + z - zStart + SCAN_DEPTH / 2;
                    for (int x = minX; x < maxX; x++, index += SCAN_DEPTH) {
                        Block block = section.getBlockByExtId(x & 15, y & 15, z & 15);
                        if (!isMineable(block, world, x, y, z)) continue;
                        if (targets == null) return true;
                        targets.set(index);
                    }
                }
            }
        }
        return false;
    }

    private boolean isMineable(Block block, World world, int x, int y, int z) {
        return block != Blocks.air && !block.isAir(world, x, y, z) && block.getBlockHardness(world, x, y, z) >= 0;
    }

    protected boolean canMineBlock(World world, int x, int y, int z) {
        if (!world.blockExists(x, y, z)) return false;
        return isMineable(world.getBlock(x, y, z), world, x, y, z);
    }

    public void setElectricityStats() {
        this.mEfficiency = 10000;
        this.mEfficiencyIncrease = 10000;

        GTNLOverclockCalculator calculator = new GTNLOverclockCalculator().setEUt(getAverageInputVoltage())
            .setAmperage(getMaxInputAmps())
            .setRecipeEUt(128)
            .setDuration(12 * 20)
            .setAmperageOC(true)
            .setExtraDurationModifier(mConfigSpeedBoost);
        calculator.calculate();
        this.mMaxProgresstime = calculator.getDuration();
        this.lEUt = -calculator.getConsumption();
    }

    public boolean isEnergyEnough() {
        long requiredEnergy = Math.max(-lEUt, 512 + getMaxInputVoltage() * 4);
        for (MTEHatchEnergy energyHatch : mEnergyHatches) {
            requiredEnergy -= energyHatch.getEUVar();
            if (requiredEnergy <= 0) return true;
        }
        for (MTEHatch energyHatch : mExoticEnergyHatches) {
            requiredEnergy -= energyHatch.getEUVar();
            if (requiredEnergy <= 0) return true;
        }
        return false;
    }
}
