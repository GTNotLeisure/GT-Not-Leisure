package com.science.gtnl.common.machine.multiblock;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.api.casing.GTNLCasings;
import com.science.gtnl.common.machine.multiMachineBase.MultiMachineBase;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.StructureUtils;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;

import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTStructureUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

@IMetaTileEntity.SkipGenerateDescription
public class CheatOreProcessingFactory extends MultiMachineBase<CheatOreProcessingFactory> {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final String COPF_STRUCTURE_FILE_PATH = RESOURCE_ROOT_ID + ":"
        + "multiblock/cheat_ore_processing_factory";
    private static final String[][] shape = StructureUtils.readStructureFromFile(COPF_STRUCTURE_FILE_PATH);
    private static final int HORIZONTAL_OFF_SET = 20;
    private static final int VERTICAL_OFF_SET = 24;
    private static final int DEPTH_OFF_SET = 0;
    public static Object2ObjectOpenHashMap<ItemId, ArrayList<GTRecipe>> RECIPE_INDEX = new Object2ObjectOpenHashMap<>();
    public static boolean recipeIndexInitialized = false;

    public CheatOreProcessingFactory(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public CheatOreProcessingFactory(String aName) {
        super(aName);
    }

    public Object2ObjectOpenHashMap<ItemId, ArrayList<GTRecipe>> getRecipeIndex() {
        if (!recipeIndexInitialized) {
            indexRecipes();
        }
        return RECIPE_INDEX;
    }

    public void indexRecipes() {
        RECIPE_INDEX.clear();
        RecipeMap<?> recipeMap = getRecipeMap();
        for (GTRecipe recipe : recipeMap.getAllRecipes()) {
            if (recipe.mInputs == null || recipe.mInputs.length < 1 || recipe.mInputs[0] == null) {
                continue;
            }
            ItemId itemId = ItemId.createNoCopy(recipe.mInputs[0]);
            ArrayList<GTRecipe> indexedRecipes = RECIPE_INDEX.computeIfAbsent(itemId, key -> new ArrayList<>());
            indexedRecipes.add(recipe);
        }
        recipeIndexInitialized = true;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new CheatOreProcessingFactory(this.mName);
    }

    @Override
    public boolean onRunningTick(ItemStack aStack) {
        return true;
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET, errors)) return;
        setupParameters();
        checkHatch(errors);
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFF_SET, VERTICAL_OFF_SET, DEPTH_OFF_SET);
    }

    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (this.mMachine) return -1;
        return this.survivalBuildPiece(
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
    public IStructureDefinition<CheatOreProcessingFactory> getStructureDefinition() {
        return StructureDefinition.<CheatOreProcessingFactory>builder()
            .addShape(STRUCTURE_PIECE_MAIN, StructureUtility.transpose(shape))
            .addElement('A', GTNLCasings.ReboltedBronzeCasing.asElement())
            .addElement('B', GTStructureUtility.ofFrame(Materials.Bronze))
            .addElement('C', Casings.HeatResistantCokeOvenCasing.asElement())
            .addElement('D', Casings.BronzeGearBoxCasing.asElement())
            .addElement('E', Casings.BronzePipeCasing.asElement())
            .addElement('F', Casings.BronzeFireboxCasing.asElement())
            .addElement(
                'G',
                StructureUtility.ofChain(
                    GTStructureUtility.buildHatchAdder(CheatOreProcessingFactory.class)
                        .atLeast(HatchElement.Maintenance, HatchElement.InputBus, HatchElement.OutputBus)
                        .casingIndex(Casings.BronzePlatedBricks.getTextureId())
                        .hint(1)
                        .build(),
                    GTNLCasings.ReboltedBronzeCasing.asElement()))
            .addElement('H', GTStructureUtility.chainAllGlasses())
            .build();
    }

    @NotNull
    @Override
    public CheckRecipeResult checkProcessing() {
        return checkProcessing_wirelessMode();
    }

    public CheckRecipeResult OP_Process_Wireless() {
        Object2ObjectOpenHashMap<ItemId, ArrayList<GTRecipe>> recipeIndex = getRecipeIndex();
        ArrayList<ItemStack> inputs = getStoredInputs();
        ObjectArrayList<ItemStack> outputs = new ObjectArrayList<>(inputs.size());
        for (ItemStack input : inputs) {
            if (input.stackSize <= 0) continue;
            var recipes = recipeIndex.get(ItemId.createNoCopy(input));
            int initialSize = input.stackSize;
            if (recipes != null) {
                for (GTRecipe recipe : recipes) {
                    ItemStack required = recipe.mInputs[0];
                    if (required.stackSize <= 0 || input.stackSize < required.stackSize) continue;
                    int parallel = input.stackSize / required.stackSize;
                    input.stackSize -= parallel * required.stackSize;
                    for (ItemStack output : recipe.mOutputs) {
                        if (output != null)
                            GTNLParallelHelper.addItemsLong(outputs, output, (long) output.stackSize * parallel);
                    }
                    if (input.stackSize == 0) break;
                }
            }
            if (input.stackSize == initialSize) {
                if (Objects.equals(input.getUnlocalizedName(), "gt.blockores")) {
                    ScienceNotLeisure.LOG.info("Missing ore processing recipe for {}", input);
                }
                outputs.add(input.copy());
                input.stackSize = 0;
            }
        }
        if (outputs.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;
        mOutputItems = outputs.toArray(new ItemStack[0]);
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    public CheckRecipeResult checkProcessing_wirelessMode() {
        CheckRecipeResult result = OP_Process_Wireless();
        if (!result.wasSuccessful()) return result;

        boolean noRecipe = mOutputItems == null || mOutputItems.length < 1;
        updateSlots();
        if (noRecipe) return CheckRecipeResultRegistry.NO_RECIPE;

        mEfficiency = 10000;
        mEfficiencyIncrease = 10000;
        mMaxProgresstime = 1;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return GTNLRecipeMaps.CheatOreProcessingRecipes;
    }

    @Override
    public int getMaxParallelRecipes() {
        return Integer.MAX_VALUE;
    }

    @Override
    public int getCasingTextureID() {
        return Casings.BronzePlatedBricks.getTextureId();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection aFacing,
        int colorIndex, boolean aActive, boolean redstoneLevel) {
        if (side == aFacing) {
            if (aActive) return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_TOP_STEAM_MACERATOR_ACTIVE)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_TOP_STEAM_MACERATOR_ACTIVE_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_TOP_STEAM_MACERATOR)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(Textures.BlockIcons.OVERLAY_TOP_STEAM_MACERATOR_GLOW)
                    .extFacing()
                    .glow()
                    .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(getCasingTextureID()) };
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        GTNLMultiblockTooltipBuilder tt = new GTNLMultiblockTooltipBuilder();
        tt.addAutoTooltip(this)
            .toolTipFinisher();
        return tt;
    }

    @Override
    public boolean supportsVoidProtection() {
        return false;
    }

    @Override
    public boolean supportsCraftingMEBuffer() {
        return false;
    }
}
