package com.science.gtnl.common.machine.multiblock.sigma;

import static com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration.KEY;
import static gregtech.api.casing.Casings.CoherencePreservingPlasmaConduit;
import static gregtech.api.casing.Casings.CondensateGuidanceCoil;
import static gregtech.api.casing.Casings.CondensateTransformativeCoil;
import static gregtech.api.casing.Casings.ConflictInducementCasing;
import static gregtech.api.casing.Casings.ElectromagneticWaveguide;
import static gregtech.api.casing.Casings.ElectromagneticallyIsolatedCasing;
import static gregtech.api.casing.Casings.FineStructureConstantManipulator;
import static gregtech.api.casing.Casings.PeaceEnforcementCasing;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.OutputBus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;

import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.enumerable.Rotation;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.science.gtnl.api.IMultiblockTooltipRules;
import com.science.gtnl.common.gui.modularui.multiblock.SigmaBECFabryPerotResonatorGui;
import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Settings;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.packet.SigmaTrackPacket;
import com.science.gtnl.common.render.tile.SigmaBECFabryPerotResonatorRenderer;

import appeng.api.storage.data.IAEFluidStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.NaniteTier;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.IOutputBus;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.metatileentity.implementations.MTEHatchNanite;
import gregtech.api.metatileentity.implementations.MTEHatchVoidBus;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import gregtech.api.util.GTUtility;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.render.IMTERenderer;
import it.unimi.dsi.fastutil.Pair;
import tectech.mechanics.boseEinsteinCondensate.BECInventory;
import tectech.mechanics.boseEinsteinCondensate.CondensateList;
import tectech.thing.metaTileEntity.hatch.MTEHatchEnergyMulti;
import tectech.thing.metaTileEntity.multi.bec.MTEBECAssembler;
import tectech.thing.metaTileEntity.multi.bec.MTEBECIONode;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class SigmaBECFabryPerotResonator extends MTEBECAssembler
    implements BECInventory, IMTERenderer, IMultiblockTooltipRules {

    private final Map<EntityPlayer, Long> quotes = new WeakHashMap<>();
    private final SigmaCalibration calibration = new SigmaCalibration();
    private final SigmaStorage storage = new SigmaStorage(
        () -> { if (network != null) network.invalidateReachableCondensate(); });
    private final List<MTEHatchNanite> nanites = new ArrayList<>();
    private final SigmaSwarm swarm = new SigmaSwarm();
    private long computationDemand;
    private long computationSupply;
    private long swarmTick = Long.MIN_VALUE;
    private long lastRefresh = Long.MIN_VALUE;
    private boolean projectionEnabled = true;
    private boolean initialized;
    private boolean synced;
    private NBTTagCompound snapshot;

    public SigmaBECFabryPerotResonator(int id, String name) {
        super(id, name);
    }

    private SigmaBECFabryPerotResonator(SigmaBECFabryPerotResonator prototype) {
        super(prototype);
        useLongPower = true;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new SigmaBECFabryPerotResonator(this);
    }

    @Override
    public String getLocalNameKey() {
        return KEY + "name";
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        return (d, r, f) -> d.offsetY == 0 && r == Rotation.NORMAL && !f.isVerticallyFliped();
    }

    @Override
    public String[][] getDefinition() {
        return SigmaStructure.shape();
    }

    @Override
    public IStructureDefinition<MTEBECAssembler> compile(String[][] definition) {
        structure.addCasing('A', CoherencePreservingPlasmaConduit);
        structure.addCasing('B', ElectromagneticallyIsolatedCasing);
        structure.addCasing('C', FineStructureConstantManipulator);
        structure.addCasing('D', ConflictInducementCasing);
        structure.addCasing('E', PeaceEnforcementCasing);
        structure.addCasing('F', CondensateTransformativeCoil);
        structure.addCasing('G', CondensateGuidanceCoil);
        structure.addCasing('H', ElectromagneticWaveguide);
        structure.addCasing('1', ElectromagneticallyIsolatedCasing)
            .withUnlimitedHatches(1, List.of(Energy, ExoticEnergy, Port.NANITES, OutputBus, HatchElement.InputData));
        structure.addCasing('2', FineStructureConstantManipulator)
            .withUnlimitedHatches(2, List.of(BECHatches.Hatch));
        structure.addCasing('3', FineStructureConstantManipulator)
            .withUnlimitedHatches(3, List.of(AssemblerLineOfSightHatch.INSTANCE));
        structure.addCasing('4', ElectromagneticallyIsolatedCasing)
            .withUnlimitedHatches(4, List.of(Port.STORAGE));
        return structure.buildStructure(definition);
    }

    private enum Port implements IHatchElement<MTEBECAssembler> {

        STORAGE(KEY + "storage_hatch", List.of(MTEHatchEnergy.class, MTEHatchEnergyMulti.class)),
        NANITES("GT5U.MBTT.NaniteContainmentBus", List.of(MTEHatchNanite.class));

        private final String key;
        private final List<Class<? extends IMetaTileEntity>> classes;

        Port(String key, List<Class<? extends IMetaTileEntity>> classes) {
            this.key = key;
            this.classes = classes;
        }

        @Override
        public List<Class<? extends IMetaTileEntity>> mteClasses() {
            return classes;
        }

        @Override
        public IGTHatchAdder<MTEBECAssembler> adder() {
            return (machine, tile, texture) -> {
                SigmaBECFabryPerotResonator self = (SigmaBECFabryPerotResonator) machine;
                if (!(tile.getMetaTileEntity() instanceof MTEHatch hatch)) return false;
                if (this == NANITES && hatch instanceof MTEHatchNanite bus) {
                    self.nanites.add(bus);
                    self.addIfSmartInput(bus);
                } else
                    if (this == STORAGE && (hatch instanceof MTEHatchEnergy || hatch instanceof MTEHatchEnergyMulti)) {
                        self.storage.inputs()
                            .add(hatch);
                    } else return false;
                hatch.updateTexture(texture);
                hatch.updateCraftingIcon(self.getMachineCraftingIcon(), self.getBaseMetaTileEntity());
                return true;
            };
        }

        @Override
        public long count(MTEBECAssembler machine) {
            SigmaBECFabryPerotResonator self = (SigmaBECFabryPerotResonator) machine;
            return this == STORAGE ? self.storage.inputs()
                .size() : self.nanites.size();
        }

        @Override
        public String getDescriptionLangKey() {
            return key;
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal(key);
        }
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        clearCraftingIcons(nanites);
        clearCraftingIcons(storage.inputs());
        nanites.clear();
        storage.inputs()
            .clear();
        swarmTick = Long.MIN_VALUE;
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        super.checkMachine(tile, stack, errors);
        if (!errors.isEmpty()) return;
        checkHasAnyEnergy(errors);
        require(errors, Port.STORAGE);
        require(errors, Port.NANITES);
        require(errors, AssemblerLineOfSightHatch.INSTANCE);
        require(errors, BECHatches.Hatch);
        doPeriodicChecks = true;
    }

    private void require(List<StructureError> errors, IHatchElement<? super MTEBECAssembler> port) {
        if (port.count(this) == 0) {
            errors.add(
                StructureErrors
                    .hatchCount(ErrorType.TOO_FEW, TranslatableText.lang(port.getDescriptionLangKey()), 0, 1));
        }
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return new GTNLMultiblockTooltipBuilder().addAutoTooltip(this)
            .toolTipFinisher();
    }

    @Override
    public boolean isStructureTooltipHollow() {
        return true;
    }

    @Override
    public String getStructureTooltipHatchLocation(String key) {
        if (key.equals(Port.STORAGE.key) || key.equals(BECHatches.Hatch.getDescriptionLangKey())) {
            return StatCollector.translateToLocal(KEY + "rear");
        }
        return StatCollector.translateToLocal(
            KEY + (key.equals(AssemblerLineOfSightHatch.INSTANCE.getDescriptionLangKey()) ? "side" : "front"));
    }

    @Override
    protected MTEMultiBlockBaseGui<?> getGui() {
        return new SigmaBECFabryPerotResonatorGui(this);
    }

    @Override
    public List<Pair<Class<?>, Object>> getComponents() {
        return List.of(Pair.of(BECInventory.class, this));
    }

    @Override
    public CondensateList getContents() {
        return storage.contents();
    }

    @Override
    public double getCondensateCapacity() {
        return storage.capacity();
    }

    public long storedLitres() {
        return storage.amount();
    }

    public long storageEUt() {
        return storage.drawPerTick();
    }

    @Override
    public void addCondensate(IAEFluidStack stack) {
        storage.insert(stack);
    }

    @Override
    public boolean removeCondensate(IAEFluidStack stack) {
        return storage.extract(stack);
    }

    @Override
    public void drainCondensate(IAEFluidStack stack) {
        if (!removeCondensate(stack)) super.drainCondensate(stack);
    }

    @Override
    public int getSlowdowns(Collection<Fluid> validMaterials) {
        return Math.max(
            0,
            super.getSlowdowns(validMaterials) - calibration.applied()
                .freeContaminants());
    }

    public SigmaSwarm swarm() {
        long tick = getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
        if (swarmTick != tick) {
            swarmTick = tick;
            var route = calibration.applied();
            swarm.update(nanites, route);
            swarm.power(route, computationSupply, computationDemand);
        }
        return swarm;
    }

    @Override
    public NaniteTier getCurrentNaniteTier() {
        return swarm().highest();
    }

    public long computationDemand() {
        return computationDemand;
    }

    public long computationSupply() {
        return computationSupply;
    }

    public int physicalNanites() {
        return swarm().count();
    }

    @Override
    public int getAvailableNanites() {
        return (int) swarm().rate(null);
    }

    @Override
    public void stopMachine(ShutDownReason reason) {
        super.stopMachine(reason);
        storage.stop();
    }

    @Override
    public void onFirstTick_EM(IGregTechTileEntity tile) {
        super.onFirstTick_EM(tile);
        if (tile.isServerSide() && !initialized) {
            var random = tile.getWorld().rand;
            calibration.refresh(random, new Settings(random.nextInt(101), -1, -1, false), stack -> {});
            initialized = true;
            markDirty();
        }
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        // The parent quotes full-price node requests. Settle the discounted requests once, after its tick.
        lEUt = 0;
        super.onPostTick(tile, tick);
        if (tile.isClientSide()) return;
        boolean running = mMachine && tile.isAllowedToWork() && mMaxProgresstime > 0;
        var route = calibration.applied();
        if (running && !storage.inputs()
            .isEmpty()) storage.tick(tick, route.storageLitresPerEU());
        else if (mStartUpCheck < 0) storage.stop();
        long budget = running ? Math.min(getEUVar(), getMaxInputEu()) : 0;
        long used = 0;
        int activeNodes = 0;
        int percent = route.powerPercent();
        for (MTEBECIONode node : getIONodes()) {
            long request = node.getAssemblerEUt();
            long cost = request / 100 * percent + (request % 100 * percent + 99) / 100;
            boolean powered = running && request >= 0 && cost <= budget - used;
            node.setPowered(powered);
            if (powered) {
                used += cost;
                if (node.getParallelRecipesInProgress() > 0) activeNodes++;
            }
        }
        // Optional computation accelerates observation only. The TT shutdown gate would also erase storage.
        computationDemand = activeNodes == 0 ? 0 : route.computation(swarm().count(), activeNodes);
        computationSupply = eInputData.isEmpty() || !running ? 0 : Math.max(0, getAvailableData_EM());
        swarm.power(route, computationSupply, computationDemand);
        if (used > 0) setEUVar(getEUVar() - used);
        lEUt = -used;
        tile.setActive(running);
        if (synced != mMachine || (mMachine && tick % 60 == 0)) sync();
    }

    public boolean isProjectionEnabled() {
        return projectionEnabled;
    }

    public boolean isProjecting() {
        return mMachine && projectionEnabled;
    }

    public void setProjectionEnabled(boolean enabled) {
        if (projectionEnabled == enabled || getBaseMetaTileEntity().isClientSide()) return;
        projectionEnabled = enabled;
        markDirty();
        sync();
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer player, float x, float y, float z,
        ItemStack tool) {
        if (getBaseMetaTileEntity().isClientSide()) return;
        setProjectionEnabled(!projectionEnabled);
        GTUtility.sendChatTrans(player, "gtnl.chat.render." + (projectionEnabled ? "enabled" : "disabled"));
    }

    public SigmaCalibration calibration() {
        return calibration;
    }

    public void refresh(EntityPlayer player, int difficulty) {
        if (difficulty >= 0 && difficulty <= 5) refresh(player, new Settings(difficulty * 20, -1, -1, false));
    }

    public void refresh(EntityPlayer player, Settings settings) {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        long tick = tile.getWorld()
            .getTotalWorldTime();
        if (!mMachine || tile.isClientSide() || tick == lastRefresh) return;
        lastRefresh = tick;
        List<IOutputBus> buses = getOutputBusses();
        calibration.refresh(tile.getWorld().rand, settings, stack -> {
            for (IOutputBus bus : buses) {
                if (!(bus instanceof MTEHatchVoidBus) && bus.storePartial(stack)) return;
            }
            if (!player.inventory.addItemStackToInventory(stack)) player.dropPlayerItemWithRandomChoice(stack, false);
        });
        changed();
    }

    public boolean requestStock(EntityPlayer player) {
        long tick = player.worldObj.getTotalWorldTime();
        if (quotes.getOrDefault(player, -1L) == tick) return false;
        quotes.put(player, tick);
        return true;
    }

    public void changed() {
        swarmTick = Long.MIN_VALUE;
        computationDemand = 0;
        markDirty();
        sync();
    }

    private void sync() {
        synced = mMachine;
        SigmaTrackPacket.send(this);
    }

    public void acceptSnapshot(boolean formed, boolean projectionEnabled, NBTTagCompound tag) {
        mMachine = formed;
        this.projectionEnabled = projectionEnabled;
        if (formed && !tag.equals(snapshot)) {
            snapshot = tag;
            calibration.load(tag);
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setTag(
            "sigmaStorage",
            storage.contents()
                .saveToNBT());
        saveTrack(tag);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        saveTrack(tag);
    }

    private void saveTrack(NBTTagCompound tag) {
        tag.setBoolean("enableRender", projectionEnabled);
        if (initialized) tag.setTag("sigmaTrack", calibration.save());
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        projectionEnabled = !tag.hasKey("enableRender") || tag.getBoolean("enableRender");
        storage.load(tag.getCompoundTag("sigmaStorage"));
        initialized = tag.hasKey("sigmaTrack");
        if (initialized) calibration.load(tag.getCompoundTag("sigmaTrack"));
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void renderTESR(double x, double y, double z, float partial) {
        if (isProjecting()) SigmaBECFabryPerotResonatorRenderer.render(this, x, y, z, partial);
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox(int x, int y, int z) {
        return AxisAlignedBB.getBoundingBox(x - 48, y - 1, z - 48, x + 49, y + 65, z + 49);
    }

    @Override
    public double getMaxRenderDistanceSquared() {
        return 36864;
    }
}
