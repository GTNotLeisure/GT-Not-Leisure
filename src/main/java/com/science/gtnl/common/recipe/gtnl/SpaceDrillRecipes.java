package com.science.gtnl.common.recipe.gtnl;

import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T1;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T2;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T3;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T4;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T6;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.github.bsideup.jabel.Desugar;
import com.science.gtnl.api.IRecipePool;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.item.ItemUtils;
import com.science.gtnl.utils.recipes.RecipeBuilder;
import com.science.gtnl.utils.recipes.metadata.ResourceCollectionModuleMetadata;

import bartworks.system.material.WerkstoffLoader;
import goodgenerator.items.GGMaterial;
import gregtech.api.enums.Materials;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;
import gtPlusPlus.core.fluids.GTPPFluids;
import gtPlusPlus.core.material.MaterialsElements;

public class SpaceDrillRecipes implements IRecipePool {

    public ResourceCollectionModuleMetadata MINER_TIER = ResourceCollectionModuleMetadata.INSTANCE;
    public RecipeMap<?> SDR = GTNLRecipeMaps.SpaceDrillRecipes;

    public void addSpaceDrillOutputRecipe(int circuit, ItemStack drone, FluidStack fuel, FluidStack output,
        int minerTier, int duration, long eut) {
        FluidStack coolant = ResourceCollectionTier.forTier(minerTier)
            .coolant();
        if (!GTUtility.isStackValid(fuel) || !GTUtility.isStackValid(coolant) || !GTUtility.isStackValid(output)) {
            return;
        }

        RecipeBuilder builder = RecipeBuilder.builder();
        if (circuit < 25) {
            builder.itemInputs(GTUtility.copyAmountUnsafe(0, drone))
                .circuit(circuit);
        } else {
            builder.itemInputs(ItemUtils.getIntegratedCircuitPlus(circuit - 25), GTUtility.copyAmountUnsafe(0, drone));
        }
        builder.fluidInputs(fuel, coolant)
            .fluidOutputs(output)
            .specialValue(1)
            .metadata(MINER_TIER, minerTier)
            .duration(duration)
            .eut(eut)
            .addTo(SDR);
    }

    @Desugar
    public record FuelVariant(FluidStack fuel, int baseDuration) {}

    @Desugar
    public record MinerTierData(int tier, ItemStack drone, int eut) {}

    private void addDrill(List<FuelVariant> fuels, int circuit, ResourceCollectionTier tier, long eut,
        FluidStack output) {
        ItemStack drone = tier.drone()
            .get(0);
        for (FuelVariant variant : fuels) {
            addSpaceDrillOutputRecipe(circuit, drone, variant.fuel(), output, tier.tier(), variant.baseDuration(), eut);
        }
    }

    @Override
    public void loadRecipes() {
        // Durations are per batch and independent of the required drone.
        List<FuelVariant> gasFuels = List.of(
            new FuelVariant(Materials.GasolinePremium.getFluid(10_000), 600),
            new FuelVariant(new FluidStack(GTPPFluids.RP1RocketFuel, 6_000), 300));
        addDrill(gasFuels, 0, T1, TierEU.RECIPE_UHV, Materials.Hydrogen.getGas(50_000_000));
        addDrill(gasFuels, 1, T1, TierEU.RECIPE_UHV, Materials.Helium.getGas(50_000_000));
        addDrill(gasFuels, 2, T1, TierEU.RECIPE_UHV, Materials.Nitrogen.getGas(50_000_000));
        addDrill(gasFuels, 3, T1, TierEU.RECIPE_UV, Materials.Methane.getGas(5_000_000));
        addDrill(gasFuels, 4, T1, TierEU.RECIPE_UV, Materials.SulfurDioxide.getGas(5_000_000));
        addDrill(gasFuels, 5, T1, TierEU.RECIPE_UV, Materials.CarbonDioxide.getGas(5_000_000));
        addDrill(gasFuels, 6, T1, TierEU.RECIPE_UV, Materials.NitrogenDioxide.getGas(5_000_000));
        addDrill(gasFuels, 7, T1, TierEU.RECIPE_UHV, Materials.Ammonia.getGas(5_000_000));
        addDrill(gasFuels, 8, T1, TierEU.RECIPE_UHV, Materials.Chlorine.getGas(50_000_000));
        addDrill(gasFuels, 9, T1, TierEU.RECIPE_UHV, Materials.Fluorine.getGas(50_000_000));
        addDrill(gasFuels, 10, T1, TierEU.RECIPE_UHV, Materials.CarbonMonoxide.getGas(50_000_000));
        addDrill(gasFuels, 11, T1, TierEU.RECIPE_UHV, Materials.Oxygen.getGas(50_000_000));

        List<FuelVariant> rareGasFuels = List.of(
            new FuelVariant(new FluidStack(GTPPFluids.DenseHydrazineFuelMixture, 10_000), 150),
            new FuelVariant(new FluidStack(GTPPFluids.CN3H7O3RocketFuel, 6_000), 75));
        addDrill(rareGasFuels, 0, T2, TierEU.RECIPE_UHV, FluidRegistry.getFluidStack("unknowwater", 500_000));
        addDrill(rareGasFuels, 1, T2, TierEU.RECIPE_UEV, WerkstoffLoader.Neon.getFluidOrGas(500_000));
        addDrill(rareGasFuels, 2, T2, TierEU.RECIPE_UEV, Materials.Argon.getGas(500_000));
        addDrill(rareGasFuels, 3, T3, TierEU.RECIPE_UIV, WerkstoffLoader.Krypton.getFluidOrGas(500_000));
        addDrill(rareGasFuels, 4, T3, TierEU.RECIPE_UEV, WerkstoffLoader.Xenon.getFluidOrGas(500_000));
        addDrill(rareGasFuels, 5, T3, TierEU.RECIPE_UEV, Materials.Radon.getGas(500_000));
        addDrill(rareGasFuels, 6, T3, TierEU.RECIPE_UEV, Materials.Helium3.getGas(50_000_000));

        List<FuelVariant> industrialFuels = List.of(
            new FuelVariant(new FluidStack(GTPPFluids.H8N4C2O4RocketFuel, 10_000), 50),
            new FuelVariant(GGMaterial.thoriumBasedLiquidFuel.getFluidOrGas(6_000), 25));
        addDrill(industrialFuels, 0, T3, TierEU.RECIPE_UEV, Materials.Deuterium.getGas(5_000_000));
        addDrill(industrialFuels, 1, T4, TierEU.RECIPE_UIV, Materials.Tritium.getGas(5_000_000));
        addDrill(industrialFuels, 2, T2, TierEU.RECIPE_UEV, Materials.HeavyFuel.getFluid(5_000_000));
        addDrill(industrialFuels, 3, T2, TierEU.RECIPE_UEV, Materials.LightFuel.getFluid(5_000_000));
        addDrill(industrialFuels, 4, T2, TierEU.RECIPE_UEV, Materials.Naphtha.getFluid(5_000_000));
        addDrill(industrialFuels, 5, T2, TierEU.RECIPE_UEV, Materials.Gas.getGas(50_000_000));
        addDrill(industrialFuels, 6, T2, TierEU.RECIPE_UHV, new FluidStack(GTPPFluids.CoalGas, 5_000_000));
        addDrill(
            industrialFuels,
            7,
            T2,
            TierEU.RECIPE_UEV,
            new FluidStack(MaterialsElements.getInstance().BROMINE.getFluid(), 5_000_000));
        addDrill(industrialFuels, 8, T2, TierEU.RECIPE_UHV, Materials.Oil.getFluid(5_000_000));
        addDrill(industrialFuels, 9, T2, TierEU.RECIPE_UHV, Materials.OilHeavy.getFluid(500_000));
        addDrill(industrialFuels, 10, T2, TierEU.RECIPE_UEV, Materials.Lava.getFluid(50_000_000));
        addDrill(industrialFuels, 11, T2, TierEU.RECIPE_UEV, Materials.SaltWater.getFluid(50_000_000));
        addDrill(industrialFuels, 12, T2, TierEU.RECIPE_UHV, GTModHandler.getDistilledWater(50_000_000));
        addDrill(industrialFuels, 13, T3, TierEU.RECIPE_UEV, new FluidStack(GTPPFluids.Pyrotheum, 500_000));
        addDrill(industrialFuels, 14, T3, TierEU.RECIPE_UEV, new FluidStack(GTPPFluids.Cryotheum, 500_000));
        addDrill(industrialFuels, 15, T3, TierEU.RECIPE_UEV, GTModHandler.getLiquidDNA(500_000));
        addDrill(industrialFuels, 16, T2, TierEU.RECIPE_UHV, Materials.HydrochloricAcid.getFluid(5_000_000));
        addDrill(industrialFuels, 17, T2, TierEU.RECIPE_UEV, Materials.SulfuricAcid.getFluid(5_000_000));
        addDrill(industrialFuels, 18, T2, TierEU.RECIPE_UHV, Materials.NitricAcid.getFluid(5_000_000));
        addDrill(industrialFuels, 19, T3, TierEU.RECIPE_UEV, Materials.HydrofluoricAcid.getFluid(5_000_000));
        addDrill(industrialFuels, 20, T2, TierEU.RECIPE_UHV, Materials.PhosphoricAcid.getFluid(5_000_000));
        addDrill(industrialFuels, 21, T3, TierEU.RECIPE_UEV, Materials.PhthalicAcid.getFluid(5_000_000));

        List<FuelVariant> dwarfFuels = List
            .of(new FuelVariant(GGMaterial.naquadahBasedFuelMkV.getFluidOrGas(10_000), 750));
        addDrill(dwarfFuels, 23, T6, TierEU.RECIPE_UXV, Materials.WhiteDwarfMatter.getMolten(50_000));
        addDrill(dwarfFuels, 24, T6, TierEU.RECIPE_UXV, Materials.BlackDwarfMatter.getMolten(50_000));
    }
}
