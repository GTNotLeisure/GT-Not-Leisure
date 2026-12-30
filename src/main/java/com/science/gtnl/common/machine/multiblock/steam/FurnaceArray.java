package com.science.gtnl.common.machine.multiblock.steam;

import static gregtech.api.util.GTStructureUtility.buildHatchAdder;

import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.reavaritia.common.items.MatterCluster;
import com.reavaritia.utils.item.ItemStackWrapper;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.gui.modularui.multiblock.FurnaceArrayGui;
import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.tickrate.TickrateEvents;

import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

@IMetaTileEntity.SkipGenerateDescription
public class FurnaceArray extends SteamMultiMachineBase<FurnaceArray> implements ISurvivalConstructable {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final int HORIZONTAL_OFF_SET = 1;
    private static final int VERTICAL_OFF_SET = 1;
    private static final int DEPTH_OFF_SET = 0;

    public long furnaceCount = 1;
    public long coalCount = 0;

    public int tick = 0;

    public long time;

    public static final ItemStack FURNACE_STACK = new ItemStack(Blocks.furnace);
    public static final ItemStack COAL_STACK = new ItemStack(Items.coal);

    public FurnaceArray(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public FurnaceArray(String aName) {
        super(aName);
    }

    public long getFurnaceCountForGui() {
        return furnaceCount;
    }

    public void setFurnaceCountFromGui(long furnaceCount) {
        this.furnaceCount = furnaceCount;
    }

    public long getCoalCountForGui() {
        return coalCount;
    }

    public void setCoalCountFromGui(long coalCount) {
        this.coalCount = coalCount;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new FurnaceArray(this.mName);
    }

    @Override
    public IStructureDefinition<FurnaceArray> getStructureDefinition() {
        return StructureDefinition.<FurnaceArray>builder()
            .addShape(
                STRUCTURE_PIECE_MAIN,
                StructureUtility.transpose(
                    new String[][] { { "AAA", "AAA", "AAA" }, { "A~A", "A A", "AAA" }, { "AAA", "AAA", "AAA" }, }))
            .addElement(
                'A',
                buildHatchAdder(FurnaceArray.class).casingIndex(GTNLCasings.CompressedFurnaceCasing.getTextureId())
                    .hint(1)
                    .atLeast(STEAM_INPUT_BUS, STEAM_OUTPUT_BUS)
                    .buildAndChain(
                        StructureUtility
                            .onElementPass(x -> ++x.mCountCasing, GTNLCasings.CompressedFurnaceCasing.asElement())))
            .build();
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors);
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing() {
        time = 0;
        List<ItemStack> tInput = getAllStoredInputs();

        boolean upgraded = installUpgrades(tInput);
        long maxParallel = Math.min(furnaceCount, coalCount / 32);
        if (tInput.isEmpty() || maxParallel <= 0) {
            if (upgraded) updateSlots();
            return CheckRecipeResultRegistry.NO_RECIPE;
        }

        CheckRecipeResult result = prepareSmeltingOutputs(tInput, maxParallel);
        if (!result.wasSuccessful()) {
            if (upgraded) updateSlots();
            return result;
        }

        MinecraftServer server = MinecraftServer.getServer();
        double msptDiff = 25.0 - (int) (MathHelper.average(server.tickTimeArray) * 1.0E-6D);
        double adjustmentFactor = msptDiff > 0 ? Math.min(1.0, msptDiff) : Math.max(-100.0, msptDiff * 5.0);

        time = (long) (maxParallel / 5d + adjustmentFactor);
        if (time < 0) time = 0;
        if (time >= 200) {
            IGregTechTileEntity gtTE = getBaseMetaTileEntity();
            int x = gtTE.getXCoord();
            int y = gtTE.getYCoord();
            int z = gtTE.getZCoord();
            String name = gtTE.getOwnerName();
            for (EntityPlayerMP player : server.getConfigurationManager().playerEntityList) {
                player.addChatMessage(new ChatComponentTranslation("Info_FurnaceArray_00", x, y, z, name, time));
            }
        }

        this.mEfficiency = 10000 - (getIdealStatus() - getRepairStatus()) * 1000;
        this.mEfficiencyIncrease = 10000;
        this.mMaxProgresstime = 100;
        this.lEUt = 0;
        this.updateSlots();

        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private boolean installUpgrades(List<ItemStack> inputs) {
        // Stored inputs are live slots. A second hatch search may remove a different stack or fail.
        boolean changed = false;
        for (ItemStack input : inputs) {
            if (input.stackSize <= 0) continue;
            if (GTUtility.areStacksEqual(input, FURNACE_STACK)) {
                furnaceCount += input.stackSize;
            } else if (GTUtility.areStacksEqual(input, COAL_STACK)) {
                coalCount += input.stackSize;
            } else {
                continue;
            }
            input.stackSize = 0;
            changed = true;
        }
        return changed;
    }

    @Override
    public boolean onRunningTick(ItemStack aStack) {
        if (++tick % 20 == 0) {
            TickrateEvents.queueServerSleep(time);
        }
        return super.onRunningTick(aStack);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setLong("furnaceCount", furnaceCount);
        aNBT.setLong("coalCount", coalCount);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        furnaceCount = aNBT.getLong("furnaceCount");
        coalCount = aNBT.getLong("coalCount");
    }

    @Override
    public void onBlockDestroyed() {
        super.onBlockDestroyed();
        IGregTechTileEntity te = getBaseMetaTileEntity();
        if (te.isClientSide()) return;

        long furnaces = furnaceCount - 1;
        long coal = coalCount / 2;
        // Both the individual counts and the total of a matter cluster are signed integers.
        var drops = new Object2IntOpenHashMap<ItemStackWrapper>(2);
        while (furnaces > 0 || coal > 0) {
            int furnaceDrop = (int) Math.min(furnaces, Integer.MAX_VALUE);
            int coalDrop = (int) Math.min(coal, Integer.MAX_VALUE - furnaceDrop);
            drops.clear();
            if (furnaceDrop > 0) drops.put(new ItemStackWrapper(FURNACE_STACK), furnaceDrop);
            if (coalDrop > 0) drops.put(new ItemStackWrapper(COAL_STACK), coalDrop);
            GTUtility.dropItemToBlockPos(
                te.getWorld(),
                te.getXCoord(),
                te.getYCoord(),
                te.getZCoord(),
                MatterCluster.makeReAvaritiaCluster(drops));
            furnaces -= furnaceDrop;
            coal -= coalDrop;
        }
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFF_SET,
            VERTICAL_OFF_SET,
            DEPTH_OFF_SET,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public void checkMaintenance() {}

    @Override
    public boolean shouldCheckMaintenance() {
        return false;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.furnaceRecipes;
    }

    @Override
    public int getTierRecipes() {
        return 14;
    }

    @Override
    public String getMachineType() {
        return StatCollector.translateToLocal("gtnl.machine.furnace_array.recipe_type");
    }

    @Override
    public int getCasingTextureID() {
        return GTNLCasings.CompressedFurnaceCasing.getTextureId();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        if (side == aFacing) {
            if (aActive) return new ITexture[] {
                Textures.BlockIcons.getCasingTextureForId(GTNLCasings.CompressedFurnaceCasing.getTextureId()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_FRONT_STEAM_FURNACE_ACTIVE)
                    .extFacing()
                    .build() };
            return new ITexture[] {
                Textures.BlockIcons.getCasingTextureForId(GTNLCasings.CompressedFurnaceCasing.getTextureId()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_FRONT_STEAM_FURNACE)
                    .extFacing()
                    .build() };
        }
        return new ITexture[] {
            Textures.BlockIcons.getCasingTextureForId(GTNLCasings.CompressedFurnaceCasing.getTextureId()) };
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new FurnaceArrayGui(this);
    }

    @Override
    public boolean supportsSteamOC() {
        return false;
    }

    @Override
    public boolean supportsSteamCapacityUI() {
        return false;
    }

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return false;
    }
}
