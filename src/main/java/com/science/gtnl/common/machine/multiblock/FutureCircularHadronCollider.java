package com.science.gtnl.common.machine.multiblock;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.MetaTileEntityIDs.HATCH_ADVANCED_BEAMLINE_OUTPUT;
import static gregtech.api.enums.MetaTileEntityIDs.HATCH_BEAMLINE_INPUT;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.util.Arrays;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.science.gtnl.api.IMultiblockTooltipRules;
import com.science.gtnl.common.gui.modularui.multiblock.FutureCircularHadronColliderGui;
import com.science.gtnl.common.machine.beam.ColliderBeam;
import com.science.gtnl.common.machine.beam.ColliderBeam.Booster;
import com.science.gtnl.common.machine.beam.ColliderProducts;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.StructureUtils;

import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Textures.BlockIcons;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.ErrorType;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEBeamMultiBase;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEHatchAdvancedOutputBeamline;
import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.beamline.BeamLinePacket;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public class FutureCircularHadronCollider extends MTEBeamMultiBase<FutureCircularHadronCollider>
    implements ISurvivalConstructable, IMultiblockTooltipRules {

    private static final String FILE = RESOURCE_ROOT_ID + ":multiblock/future_circular_hadron_collider";
    private static final List<Section> SECTIONS = List.of(
        new Section("main", 79, 5, 16),
        new Section("atlas", -48, 3, -20),
        new Section("alice", -48, 3, -126),
        new Section("lhcb", 58, 3, -126));

    private record Section(String name, int x, int y, int z) {}

    private static final String PORTS = "123456789abcdefg";
    private static final Supplier<IStructureDefinition<FutureCircularHadronCollider>> STRUCTURE = Suppliers
        .memoize(FutureCircularHadronCollider::buildStructure);

    private final MTEHatchAdvancedOutputBeamline[] ports = new MTEHatchAdvancedOutputBeamline[PORTS.length()];
    private final ColliderProducts products = new ColliderProducts();
    private long targetEV = 1_000_000_000;
    private int maxCycles = 10;
    private Booster booster = Booster.NONE;
    private Booster active = Booster.NONE;
    private BeamInformation source;
    private ColliderBeam beam;
    private boolean colliding;

    public FutureCircularHadronCollider(int id, String name, String regionalName) {
        super(id, name, regionalName);
    }

    public FutureCircularHadronCollider(String name) {
        super(name);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.machine.future_circular_hadron_collider.name";
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new FutureCircularHadronCollider(mName);
    }

    @Override
    public IStructureDefinition<FutureCircularHadronCollider> getStructureDefinition() {
        return STRUCTURE.get();
    }

    private static IStructureDefinition<FutureCircularHadronCollider> buildStructure() {
        int casing = Casings.ColliderCasing.getTextureId();
        var builder = StructureDefinition.<FutureCircularHadronCollider>builder()
            .addElement(
                'J',
                buildHatchAdder(FutureCircularHadronCollider.class).hatchId(HATCH_BEAMLINE_INPUT.ID)
                    .allowOnly(ForgeDirection.EAST)
                    .casingIndex(casing)
                    .hint(6)
                    .adder(
                        (machine, tile, texture) -> tile.getFrontFacing() == machine.getExtendedFacing()
                            .getWorldDirection(ForgeDirection.EAST) && machine.addBeamLineInputHatch(tile, texture))
                    .build())
            .addElement(
                'H',
                buildHatchAdder(FutureCircularHadronCollider.class).atLeast(Energy.or(ExoticEnergy), InputHatch)
                    .casingIndex(casing)
                    .hint(1)
                    .buildAndChain(Casings.ColliderCasing.asElement()))
            .addElement('C', Casings.ColliderCasing.asElement())
            .addElement('F', Casings.FusionMachineCasing.asElement())
            .addElement('N', Casings.MiningNeutroniumCasing.asElement())
            .addElement('T', Casings.RobustTungstenSteelMachineCasing.asElement())
            .addElement('P', Casings.MiningBlackPlutoniumCasing.asElement())
            .addElement('K', Casings.SuperconductingCoilBlock.asElement())
            .addElement('U', Casings.UHVSolenoidSuperconductorCoil.asElement())
            .addElement('V', Casings.UEVSolenoidSuperconductorCoil.asElement())
            .addElement('G', Casings.GrateMachineCasing.asElement())
            .addElement('R', Casings.ContainmentFieldMachineCasing.asElement())
            .addElement('D', Casings.NeutroniumStabilizationCasing.asElement())
            .addElement('L', Casings.ActiveNeutroniumCasing.asElement())
            .addElement('Q', Casings.FusionCoilBlock.asElement())
            .addElement('B', Casings.CMSCasing.asElement())
            .addElement('A', Casings.ATLASCasing.asElement())
            .addElement('I', Casings.ALICECasing.asElement())
            .addElement('O', Casings.LHCbCasing.asElement());
        for (Section section : SECTIONS) {
            String path = section == SECTIONS.get(0) ? FILE : FILE + "_" + section.name();
            builder.addShape(section.name(), transpose(StructureUtils.readStructureFromFile(path)));
        }
        for (int i = 0; i < PORTS.length(); i++) {
            int index = i;
            ForgeDirection direction = portDirection(index);
            builder.addElement(
                PORTS.charAt(i),
                buildHatchAdder(FutureCircularHadronCollider.class).hatchId(HATCH_ADVANCED_BEAMLINE_OUTPUT.ID)
                    .allowOnly(direction)
                    .casingIndex(casing)
                    .hint(2 + i / 4)
                    .adder((machine, tile, texture) -> machine.addPort(tile, texture, index, direction))
                    .build());
        }
        return builder.build();
    }

    private static ForgeDirection portDirection(int index) {
        int module = index / 4;
        ForgeDirection x = module == 0 || module == 3 ? ForgeDirection.WEST : ForgeDirection.EAST;
        ForgeDirection z = module < 2 ? ForgeDirection.NORTH : ForgeDirection.SOUTH;
        ForgeDirection facing = index % 2 == 0 ? x : z;
        return index % 4 < 2 ? facing : facing.getOpposite();
    }

    private boolean addPort(IGregTechTileEntity tile, int texture, int index, ForgeDirection direction) {
        if (tile.getFrontFacing() != getExtendedFacing().getWorldDirection(direction)) return false;
        int module = index / 4;
        if (!addAdvancedBeamlineOutputHatch(tile, texture, FundamentalForce.VALUES[module])) return false;
        MTEHatchAdvancedOutputBeamline hatch = (MTEHatchAdvancedOutputBeamline) tile.getMetaTileEntity();
        if (!hatch.acceptedInputMap.keySet()
            .containsAll(ColliderProducts.MODULES.get(module).acceptedParticles)) return false;
        ports[index] = hatch;
        return true;
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        Arrays.fill(ports, null);
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        Section main = SECTIONS.get(0);
        if (!checkPiece(main.name(), main.x(), main.y(), main.z(), errors)) return;
        for (int i = 1; i < SECTIONS.size(); i++) {
            Section section = SECTIONS.get(i);
            int start = mAdvancedOutputBeamline.size();
            if (!checkPiece(section.name(), section.x(), section.y(), section.z(), null)) {
                mAdvancedOutputBeamline.subList(start, mAdvancedOutputBeamline.size())
                    .clear();
                Arrays.fill(ports, i * 4, i * 4 + 4, null);
            }
        }
        checkHasAnyEnergy(errors);
        if (mInputBeamline.size() != 1) {
            errors.add(
                StructureErrors.hatchCount(
                    ErrorType.NOT_MATCH,
                    TranslatableText.lang(BeamHatchElement.BeamlineInput.getDescriptionLangKey()),
                    mInputBeamline.size(),
                    1));
        } else {
            mInputBeamline.get(0)
                .updateTexture(Casings.ColliderCasing.getTextureId());
        }
    }

    @Override
    public void construct(ItemStack stack, boolean hintsOnly) {
        for (int i = 0; i < SECTIONS.size() && i < stack.stackSize; i++) {
            Section section = SECTIONS.get(i);
            buildPiece(section.name(), stack, hintsOnly, section.x(), section.y(), section.z());
        }
    }

    @Override
    public int survivalConstruct(ItemStack stack, int budget, ISurvivalBuildEnvironment env) {
        for (int i = 0; i < SECTIONS.size() && i < stack.stackSize; i++) {
            Section section = SECTIONS.get(i);
            if (mMachine && ports[i * 4] != null) continue;
            int built = survivalBuildPiece(
                section.name(),
                stack,
                section.x(),
                section.y(),
                section.z(),
                budget,
                env,
                false,
                true);
            if (built >= 0) return built;
        }
        return -1;
    }

    @Override
    protected void setHatchRecipeMap(MTEHatchInput hatch) {
        // A reused hatch can retain the recipe filter of its previous controller.
        hatch.mRecipeMap = null;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.largeHadronColliderRecipes;
    }

    private CheckRecipeResult checkPower(long required) {
        long available = 0;
        boolean hasUHV = false;
        for (int group = 0; group < 2; group++) {
            List<? extends MTEHatch> hatches = group == 0 ? mEnergyHatches : mExoticEnergyHatches;
            for (int i = 0; i < hatches.size(); i++) {
                MTEHatch hatch = hatches.get(i);
                if (!hatch.isValid()) continue;
                long voltage = hatch.getBaseMetaTileEntity()
                    .getInputVoltage();
                hasUHV |= voltage >= GTValues.V[VoltageIndex.UHV];
                available = GTUtility.addSafe(available, GTUtility.mulSafe(voltage, hatch.maxWorkingAmperesIn()));
                if (hasUHV && available >= required) return CheckRecipeResultRegistry.SUCCESSFUL;
            }
        }
        return hasUHV ? CheckRecipeResultRegistry.insufficientPower(required)
            : CheckRecipeResultRegistry.insufficientVoltage(GTValues.V[VoltageIndex.UHV]);
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        var inputHatch = mInputBeamline.get(0);
        if (!inputHatch.isValid() || inputHatch.dataPacket == null) return idle(CheckRecipeResultRegistry.NO_RECIPE);
        BeamInformation input = inputHatch.dataPacket.getContent();
        if (input == null || input.getRate() <= 0
            || !Float.isFinite(input.getEnergy())
            || input.getEnergy() <= 0
            || !Float.isFinite(input.getFocus())
            || input.getFocus() < 0
            || !input.getParticle()
                .canAccelerate()) {
            return idle(CheckRecipeResultRegistry.NO_RECIPE);
        }
        if (source == null || !source.isEqual(input)) {
            resetBeam();
            source = input;
            active = booster;
            beam = ColliderBeam.start(source.getEnergy(), source.getRate(), active);
        }
        long power = beam.power();
        if (power == Long.MAX_VALUE || beam.rate() > ColliderBeam.MAX_RATE) {
            return idle(CheckRecipeResultRegistry.POWER_OVERFLOW);
        }
        CheckRecipeResult supply = checkPower(power);
        if (!supply.wasSuccessful()) return idle(supply);
        if (active != Booster.NONE) {
            FluidStack required = active.required(beam.rate());
            if (required == null || !depleteInput(required, true) || !depleteInput(required)) {
                return idle(SimpleCheckRecipeResult.ofFailure("lambda_booster"));
            }
        }
        colliding = beam.cycles() >= maxCycles;
        mMaxProgresstime = 20;
        mEfficiency = mEfficiencyIncrease = 10000;
        lEUt = -power;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    protected void outputAfterRecipe() {
        if (beam == null) return;
        if (colliding) products.collide(ports, beam, source.getFocus());
        else beam = beam.advance(targetEV, active);
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        super.onPostTick(tile, tick);
        if (tile.isServerSide() && mMachine && !colliding && tick % 20 == 0 && products.flushPending(ports)) {
            markDirty();
        }
    }

    private CheckRecipeResult idle(CheckRecipeResult failure) {
        resetBeam();
        lEUt = 0;
        return failure;
    }

    private void resetBeam() {
        if (beam == null) return;
        source = null;
        beam = null;
        colliding = false;
        active = Booster.NONE;
        products.release();
    }

    @Override
    public void stopMachine(@NotNull ShutDownReason reason) {
        resetBeam();
        super.stopMachine(reason);
    }

    @Override
    public void onDisableWorking() {
        // GT continues ticking a started recipe even after the power switch is turned off.
        cancelCycle();
        super.onDisableWorking();
    }

    private void cancelCycle() {
        mProgresstime = 0;
        mMaxProgresstime = 0;
        mEfficiencyIncrease = 0;
        lEUt = 0;
        resetBeam();
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setLong("TargetEV", targetEV);
        tag.setInteger("MaxCycles", maxCycles);
        tag.setInteger("Booster", booster.ordinal());
        if (source != null) {
            tag.setTag("InputBeam", new BeamLinePacket(source).toNbt());
            tag.setDouble("EnergyKeV", beam.energyKeV());
            tag.setInteger("Rate", beam.rate());
            tag.setInteger("Cycles", beam.cycles());
            tag.setBoolean("Colliding", colliding);
            tag.setInteger("ActiveBooster", active.ordinal());
        }
        NBTTagCompound output = new NBTTagCompound();
        products.save(output);
        tag.setTag("ColliderProducts", output);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        if (tag.hasKey("TargetEV")) setTargetEV(tag.getLong("TargetEV"));
        if (tag.hasKey("MaxCycles")) setMaxCycles(tag.getInteger("MaxCycles"));
        booster = Booster.at(tag.getInteger("Booster"));
        products.load(tag.getCompoundTag("ColliderProducts"));
        if (!tag.hasKey("InputBeam") || mMaxProgresstime <= 0) {
            cancelCycle();
            return;
        }
        source = new BeamLinePacket(tag.getCompoundTag("InputBeam")).getContent();
        beam = new ColliderBeam(tag.getDouble("EnergyKeV"), tag.getInteger("Rate"), tag.getInteger("Cycles"));
        active = Booster.at(tag.getInteger("ActiveBooster"));
        colliding = tag.getBoolean("Colliding");
        if (beam.rate() <= 0 || beam.rate() > ColliderBeam.MAX_RATE
            || beam.cycles() < 0
            || beam.cycles() > ColliderBeam.MAX_CYCLES
            || !(beam.energyKeV() > 0 && beam.energyKeV() <= ColliderBeam.MAX_EV / 1000)
            || lEUt >= 0
            || beam.power() != -lEUt) {
            cancelCycle();
        }
    }

    public long getTargetEV() {
        return targetEV;
    }

    public void setTargetEV(long value) {
        targetEV = Math.max(1, Math.min(ColliderBeam.MAX_EV, value));
    }

    public int getMaxCycles() {
        return maxCycles;
    }

    public void setMaxCycles(int value) {
        maxCycles = Math.max(0, Math.min(ColliderBeam.MAX_CYCLES, value));
    }

    public Booster getBooster() {
        return booster;
    }

    public void setBooster(int value) {
        booster = Booster.at(value);
    }

    public Booster getActiveBooster() {
        return active;
    }

    public ColliderBeam getBeam() {
        return beam == null ? ColliderBeam.IDLE : beam;
    }

    public boolean isColliding() {
        return colliding;
    }

    public ColliderProducts getProducts() {
        return products;
    }

    @Override
    public byte getUpdateData() {
        return (byte) (colliding ? 1 : 0);
    }

    @Override
    public void onValueUpdate(byte value) {
        if (colliding == (value == 1)) return;
        colliding = value == 1;
        getBaseMetaTileEntity().issueTextureUpdate();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
        boolean running, boolean redstone) {
        ITexture casing = Casings.ColliderCasing.getCasingTexture();
        if (side != facing) return new ITexture[] { casing };
        return new ITexture[] { casing, TextureFactory.builder()
            .addIcon(
                !running ? BlockIcons.OVERLAY_FRONT_LHC
                    : colliding ? BlockIcons.OVERLAY_FRONT_LHC_COLLIDER : BlockIcons.OVERLAY_FRONT_LHC_ACCELERATOR)
            .extFacing()
            .build() };
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tooltip = new GTNLMultiblockTooltipBuilder();
        tooltip.addAutoTooltip(this)
            .toolTipFinisher();
        return tooltip;
    }

    @Override
    protected boolean forceUseMui2() {
        return true;
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new FutureCircularHadronColliderGui(this);
    }
}
