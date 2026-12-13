package com.science.gtnl.common.machine.multiblock.module.eternalGregTechWorkshop;

import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.MultiblockTooltipBuilder;

@IMetaTileEntity.SkipGenerateDescription
public class EGTWFusionModule extends EternalGregTechWorkshopModule {

    public EGTWFusionModule(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public EGTWFusionModule(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new EGTWFusionModule(this.mName);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.fusionRecipes;
    }

    @Override
    public String getTooltipKeyPrefix() {
        return "gtnl.machine.etgw_fusion_module";
    }

    @Override
    public MultiblockTooltipBuilder createTooltip() {
        return new GTNLMultiblockTooltipBuilder().addAutoTooltip(this)
            .toolTipFinisher();
    }
}
