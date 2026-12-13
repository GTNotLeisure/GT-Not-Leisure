package com.science.gtnl.common.recipe.gtnl;

import net.minecraftforge.fluids.FluidStack;

import com.github.bsideup.jabel.Desugar;

import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;

@Desugar
public record ResourceCollectionTier(int tier, ItemList drone, int coolantAmount) {

    public static final ResourceCollectionTier T1 = new ResourceCollectionTier(1, ItemList.MiningDroneUV, 400);
    public static final ResourceCollectionTier T2 = new ResourceCollectionTier(2, ItemList.MiningDroneUHV, 800);
    public static final ResourceCollectionTier T3 = new ResourceCollectionTier(3, ItemList.MiningDroneUEV, 1_600);
    public static final ResourceCollectionTier T4 = new ResourceCollectionTier(4, ItemList.MiningDroneUIV, 3_200);
    public static final ResourceCollectionTier T5 = new ResourceCollectionTier(5, ItemList.MiningDroneUMV, 6_400);
    public static final ResourceCollectionTier T6 = new ResourceCollectionTier(6, ItemList.MiningDroneUXV, 12_800);

    public static ResourceCollectionTier forTier(int tier) {
        return switch (tier) {
            case 1 -> T1;
            case 2 -> T2;
            case 3 -> T3;
            case 4 -> T4;
            case 5 -> T5;
            case 6 -> T6;
            default -> throw new IllegalArgumentException("Unknown resource collection tier: " + tier);
        };
    }

    public FluidStack coolant() {
        return Materials.SuperCoolant.getFluid(coolantAmount);
    }
}
