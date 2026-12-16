package com.science.gtnl.common.recipe.gtnl;

import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T1;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T2;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T3;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T4;
import static com.science.gtnl.common.recipe.gtnl.ResourceCollectionTier.T5;

import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.github.bsideup.jabel.Desugar;
import com.science.gtnl.api.IRecipePool;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.enums.ModsItemlist;
import com.science.gtnl.utils.item.ItemUtils;
import com.science.gtnl.utils.recipes.RecipeBuilder;
import com.science.gtnl.utils.recipes.metadata.ResourceCollectionModuleMetadata;

import appeng.api.AEApi;
import bartworks.system.material.Werkstoff;
import bartworks.system.material.WerkstoffLoader;
import goodgenerator.items.GGMaterial;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility;
import gtPlusPlus.core.fluids.GTPPFluids;
import gtPlusPlus.core.material.MaterialMisc;
import gtPlusPlus.core.material.MaterialsAlloy;
import gtPlusPlus.core.material.MaterialsOres;

public class SpaceMinerRecipes implements IRecipePool {

    @Desugar
    private record OreOutput(ItemStack stack, int chance) {}

    private static OreOutput ore(Materials material, int amount, int chance) {
        return ore(GTOreDictUnificator.get(OrePrefixes.ore, material, 1), amount, chance);
    }

    private static OreOutput ore(Werkstoff material, int amount, int chance) {
        return ore(material.get(OrePrefixes.ore, 1), amount, chance);
    }

    private static OreOutput ore(ItemStack stack, int amount, int chance) {
        return new OreOutput(GTUtility.copyAmountUnsafe(amount, stack), chance);
    }

    private static void addGroup(ItemStack circuit, ResourceCollectionTier tier, long eut, OreOutput... outputs) {
        // Filter optional ores before splitting stacks and chances into parallel arrays.
        int count = 0;
        int guaranteed = 0;
        for (OreOutput output : outputs) {
            if (!GTUtility.isStackValid(output.stack())) continue;
            outputs[count++] = output;
            if (output.chance() == 10_000) guaranteed++;
        }
        if (guaranteed == 0) return;

        ItemStack[] stacks = new ItemStack[count];
        int[] chances = new int[count];
        for (int i = 0; i < count; i++) {
            stacks[i] = outputs[i].stack();
            chances[i] = outputs[i].chance();
        }
        addRecipe(circuit, tier, eut, stacks, chances, Materials.GasolinePremium.getFluid(100_000), 600);
        addRecipe(circuit, tier, eut, stacks, chances, new FluidStack(GTPPFluids.RP1RocketFuel, 60_000), 400);
    }

    private static void addRecipe(ItemStack circuit, ResourceCollectionTier tier, long eut, ItemStack[] stacks,
        int[] chances, FluidStack fuel, int duration) {
        FluidStack coolant = tier.coolant();
        if (!GTUtility.isStackValid(fuel) || !GTUtility.isStackValid(coolant)) return;

        RecipeBuilder.builder()
            .itemInputs(
                tier.drone()
                    .get(0),
                circuit)
            .itemOutputs(stacks, chances)
            .fluidInputs(fuel, coolant)
            .specialValue(1)
            .metadata(ResourceCollectionModuleMetadata.INSTANCE, tier.tier())
            .duration(duration)
            .eut(eut)
            .addTo(GTNLRecipeMaps.SpaceMinerRecipes);
    }

    @Override
    public void loadRecipes() {
        ItemStack skyStone = AEApi.instance()
            .definitions()
            .blocks()
            .skyStone()
            .maybeStack(1)
            .orNull();

        addGroup(
            GTUtility.getIntegratedCircuit(24),
            T3,
            TierEU.RECIPE_UEV,
            ore(Materials.Naquadah, 180, 10_000),
            ore(Materials.Draconium, 120, 10_000),
            ore(Materials.Chromite, 120, 9_000),
            ore(Materials.Trinium, 90, 8_000),
            ore(Materials.Indium, 30, 7_000),
            ore(Materials.ElectrumFlux, 50, 5_500),
            ore(Materials.Plutonium, 60, 4_500),
            ore(Materials.NaquadahEnriched, 30, 3_500),
            ore(Materials.DraconiumAwakened, 80, 2_000));

        addGroup(
            GTUtility.getIntegratedCircuit(23),
            T1,
            TierEU.RECIPE_UHV,
            ore(Materials.Scheelite, 120, 10_000),
            ore(Materials.Tungstate, 80, 10_000),
            ore(Materials.Bismuth, 120, 10_000),
            ore(Materials.Antimony, 90, 9_000),
            ore(Materials.Tungsten, 30, 8_500),
            ore(Materials.Lithium, 40, 8_000),
            ore(Materials.Gallium, 70, 7_000),
            ore(Materials.Tellurium, 20, 6_000),
            ore(Materials.Pitchblende, 180, 4_500));

        addGroup(
            GTUtility.getIntegratedCircuit(22),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Garnierite, 120, 10_000),
            ore(Materials.Nickel, 80, 10_000),
            ore(Materials.Pentlandite, 40, 10_000),
            ore(Materials.Cobaltite, 80, 9_000),
            ore(Materials.Rutile, 60, 8_000),
            ore(MaterialsOres.CROCROITE.getOre(1), 60, 7_500),
            ore(WerkstoffLoader.PTMetallicPowder, 40, 6_000),
            ore(Materials.Platinum, 40, 5_000),
            ore(Materials.Palladium, 20, 4_000));

        addGroup(
            GTUtility.getIntegratedCircuit(21),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Graphite, 120, 10_000),
            ore(Materials.Coal, 40, 10_000),
            ore(new ItemStack(Blocks.clay, 1), 300, 10_000),
            ore(WerkstoffLoader.Bornite, 60, 9_000),
            ore(Materials.Opal, 120, 8_000),
            ore(Materials.Diamond, 80, 7_000),
            ore(Materials.Titanium, 40, 6_500),
            ore(Materials.Ardite, 80, 5_500),
            ore(Materials.Manyullyn, 80, 4_000));

        addGroup(
            GTUtility.getIntegratedCircuit(20),
            T2,
            TierEU.RECIPE_UEV,
            ore(Materials.Bauxite, 160, 10_000),
            ore(Materials.Ilmenite, 80, 10_000),
            ore(Materials.Aluminium, 80, 10_000),
            ore(Materials.Oilsands, 240, 9_000),
            ore(Materials.Gold, 60, 8_500),
            ore(Materials.BlueTopaz, 120, 7_500),
            ore(Materials.InfusedGold, 80, 5_500),
            ore(Materials.Osmium, 20, 4_000),
            ore(Materials.Iridium, 20, 3_500));

        addGroup(
            GTUtility.getIntegratedCircuit(19),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Magnetite, 180, 10_000),
            ore(Materials.VanadiumMagnetite, 120, 10_000),
            ore(Materials.CassiteriteSand, 240, 10_000),
            ore(Materials.GarnetSand, 160, 9_000),
            ore(Materials.Asbestos, 160, 8_500),
            ore(Materials.Diatomite, 80, 8_000),
            ore(Materials.Shadow, 80, 6_500),
            ore(Materials.Quantium, 60, 5_000),
            ore(Materials.NetherStar, 40, 3_500));

        addGroup(
            GTUtility.getIntegratedCircuit(18),
            T1,
            TierEU.RECIPE_UV,
            ore(Materials.Apatite, 120, 10_000),
            ore(Materials.Sulfur, 300, 10_000),
            ore(Materials.Pyrite, 200, 10_000),
            ore(Materials.Sphalerite, 100, 9_500),
            ore(Materials.Zinc, 120, 9_000),
            ore(Materials.TricalciumPhosphate, 80, 9_000),
            ore(Materials.Phosphate, 120, 8_500),
            ore(Materials.Cadmium, 80, 7_000),
            ore(Materials.Pyrochlore, 40, 6_000));

        addGroup(
            GTUtility.getIntegratedCircuit(17),
            T1,
            TierEU.RECIPE_UHV,
            ore(Materials.Redstone, 180, 10_000),
            ore(Materials.NetherQuartz, 240, 10_000),
            ore(Materials.Quartzite, 80, 10_000),
            ore(Materials.Ruby, 120, 8_500),
            ore(Materials.Cinnabar, 60, 8_000),
            ore(Materials.Niobium, 50, 7_500),
            ore(Materials.Lanthanum, 50, 7_000),
            ore(Materials.Yttrium, 50, 6_000),
            ore(Materials.Ytterbium, 50, 5_500));

        addGroup(
            GTUtility.getIntegratedCircuit(16),
            T1,
            TierEU.RECIPE_UV,
            ore(Materials.RockSalt, 150, 10_000),
            ore(Materials.Salt, 10, 10_000),
            ore(Materials.Saltpeter, 120, 10_000),
            ore(Materials.Silicon, 80, 10_000),
            ore(Materials.Lepidolite, 50, 9_000),
            ore(Materials.Spodumene, 50, 8_500),
            ore(Materials.Barium, 90, 8_000),
            ore(Materials.SiliconSG, 50, 7_000),
            ore(WerkstoffLoader.Bornite, 70, 6_500));

        addGroup(
            GTUtility.getIntegratedCircuit(15),
            T1,
            TierEU.RECIPE_UHV,
            ore(Materials.BasalticMineralSand, 240, 10_000),
            ore(Materials.GraniticMineralSand, 160, 10_000),
            ore(Materials.FullersEarth, 160, 10_000),
            ore(Materials.Gypsum, 80, 9_000),
            ore(Materials.Lignite, 150, 8_500),
            ore(Materials.BlueTopaz, 210, 8_000),
            ore(Materials.Topaz, 140, 7_500),
            ore(Materials.Thaumium, 80, 5_500),
            ore(Materials.Void, 80, 4_500));

        addGroup(
            GTUtility.getIntegratedCircuit(14),
            T3,
            TierEU.RECIPE_UEV,
            ore(Materials.GarnetRed, 120, 10_000),
            ore(Materials.GarnetYellow, 80, 10_000),
            ore(Materials.Amethyst, 80, 10_000),
            ore(Materials.Barite, 40, 8_500),
            ore(Materials.GreenSapphire, 40, 8_000),
            ore(WerkstoffLoader.Roquesit, 20, 7_000),
            ore(Materials.Oriharukon, 40, 5_500),
            ore(Materials.MysteriousCrystal, 40, 4_500),
            ore(Materials.Naquadria, 40, 3_000));

        addGroup(
            GTUtility.getIntegratedCircuit(13),
            T2,
            TierEU.RECIPE_UEV,
            ore(Materials.Cassiterite, 160, 10_000),
            ore(Materials.BrownLimonite, 90, 10_000),
            ore(Materials.BandedIron, 60, 10_000),
            ore(Materials.Desh, 60, 8_500),
            ore(Materials.Uranium, 90, 7_500),
            ore(Materials.Gold, 30, 7_000),
            ore(WerkstoffLoader.Thorianit, 40, 6_000),
            ore(GGMaterial.orundum, 40, 5_500),
            ore(Materials.Uranium235, 60, 3_500));

        addGroup(
            GTUtility.getIntegratedCircuit(12),
            T2,
            TierEU.RECIPE_UEV,
            ore(MaterialsOres.ZIRCON.getOre(1), 140, 10_000),
            ore(Materials.Kyanite, 60, 10_000),
            ore(Materials.Mica, 40, 10_000),
            ore(Materials.Bauxite, 40, 9_000),
            ore(Materials.YellowLimonite, 60, 8_500),
            ore(Materials.CertusQuartz, 80, 8_000),
            ore(Materials.Almandine, 20, 7_500),
            ore(WerkstoffLoader.Tiberium, 60, 4_500),
            ore(Materials.Plutonium241, 80, 3_000));

        addGroup(
            GTUtility.getIntegratedCircuit(11),
            T1,
            TierEU.RECIPE_UV,
            ore(Materials.Galena, 120, 10_000),
            ore(Materials.Lead, 40, 10_000),
            ore(Materials.Molybdenite, 100, 10_000),
            ore(Materials.Silver, 80, 9_000),
            ore(Materials.Molybdenum, 50, 8_500),
            ore(Materials.Manganese, 80, 8_000),
            ore(Materials.Magnesium, 50, 8_000),
            ore(Materials.Vanadium, 80, 7_500),
            ore(WerkstoffLoader.Fluorspar, 50, 7_000));

        addGroup(
            GTUtility.getIntegratedCircuit(10),
            T2,
            TierEU.RECIPE_UEV,
            ore(Materials.Lazurite, 120, 10_000),
            ore(Materials.Sodalite, 80, 10_000),
            ore(Materials.Lapis, 80, 10_000),
            ore(Materials.Calcite, 40, 9_000),
            ore(Materials.Wulfenite, 150, 8_500),
            ore(Materials.Strontium, 40, 7_000),
            ore(Materials.Quantium, 40, 6_000),
            ore(Materials.Samarium, 40, 5_000),
            ore(Materials.Europium, 40, 4_500));

        addGroup(
            GTUtility.getIntegratedCircuit(9),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Magnetite, 240, 10_000),
            ore(Materials.VanadiumMagnetite, 160, 10_000),
            ore(Materials.Gold, 80, 10_000),
            ore(Materials.Pyrolusite, 40, 9_000),
            ore(Materials.Grossular, 60, 8_500),
            ore(Materials.Tantalite, 20, 7_000),
            ore(Materials.Cheese, 240, 6_500),
            ore(ModsItemlist.HardcoreEnderExpansionEndPowderOre.get(1), 60, 5_500),
            ore(Materials.Endium, 60, 4_500));

        addGroup(
            GTUtility.getIntegratedCircuit(8),
            T1,
            TierEU.RECIPE_UV,
            ore(Materials.Iron, 160, 10_000),
            ore(Materials.Copper, 160, 10_000),
            ore(Materials.Chalcopyrite, 40, 10_000),
            ore(Materials.Pyrite, 160, 9_500),
            ore(WerkstoffLoader.Djurleit, 140, 9_000),
            ore(Materials.Beryllium, 90, 8_500),
            ore(Materials.Lepidolite, 50, 8_000),
            ore(Materials.Arsenic, 90, 7_500),
            ore(Materials.Emerald, 120, 6_500));

        addGroup(
            GTUtility.getIntegratedCircuit(7),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Ledox, 80, 10_000),
            ore(Materials.CallistoIce, 80, 10_000),
            ore(Materials.Coal, 240, 10_000),
            ore(Materials.Saltpeter, 120, 9_000),
            ore(Materials.Diatomite, 80, 8_500),
            ore(Materials.Borax, 80, 8_000),
            ore(Materials.Alunite, 40, 7_500),
            ore(Materials.Electrotine, 80, 7_000),
            ore(Materials.Rubidium, 40, 5_500));

        addGroup(
            GTUtility.getIntegratedCircuit(6),
            T3,
            TierEU.RECIPE_UEV,
            ore(Materials.Chalcopyrite, 250, 10_000),
            ore(skyStone, 80, 10_000),
            ore(Materials.MeteoricIron, 60, 10_000),
            ore(Materials.Mytryl, 60, 8_500),
            ore(Materials.Cassiterite, 10, 8_000),
            ore(Materials.Zeolite, 10, 7_500),
            ore(Materials.Realgar, 50, 7_000),
            ore(Materials.Dilithium, 80, 5_000),
            ore(Materials.Americium, 40, 3_000));

        addGroup(
            GTUtility.getIntegratedCircuit(5),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Redstone, 180, 10_000),
            ore(Materials.Ruby, 120, 10_000),
            ore(Materials.Grossular, 60, 10_000),
            ore(Materials.Spessartine, 40, 9_000),
            ore(Materials.Tantalite, 20, 8_500),
            ore(Materials.Tantalum, 40, 7_500),
            ore(Materials.Draconium, 40, 6_500),
            ore(Materials.Thulium, 60, 6_000),
            ore(Materials.Lutetium, 40, 5_500));

        addGroup(
            GTUtility.getIntegratedCircuit(4),
            T1,
            TierEU.RECIPE_UHV,
            ore(Materials.Soapstone, 120, 10_000),
            ore(Materials.Talc, 80, 10_000),
            ore(Materials.Glauconite, 80, 10_000),
            ore(Materials.Monazite, 60, 9_000),
            ore(Materials.Pentlandite, 40, 8_500),
            ore(Materials.Neodymium, 30, 7_000),
            ore(Materials.Vinteum, 40, 6_500),
            ore(MaterialsAlloy.KOBOLDITE.getOre(1), 60, 5_500),
            ore(Materials.Adamantium, 40, 4_500));

        addGroup(
            GTUtility.getIntegratedCircuit(3),
            T4,
            TierEU.RECIPE_UIV,
            ore(Materials.BandedIron, 240, 10_000),
            ore(Materials.YellowLimonite, 240, 10_000),
            ore(Materials.Bastnasite, 90, 10_000),
            ore(Materials.Malachite, 120, 9_000),
            ore(Materials.BrownLimonite, 60, 8_500),
            ore(Materials.Molybdenum, 30, 7_500),
            ore(Materials.ShadowIron, 60, 6_000),
            ore(Materials.Holmium, 30, 5_000),
            ore(Materials.Ichorium, 30, 3_000));

        addGroup(
            GTUtility.getIntegratedCircuit(2),
            T1,
            TierEU.RECIPE_UV,
            ore(Materials.InfusedAir, 80, 10_000),
            ore(Materials.InfusedEarth, 80, 10_000),
            ore(Materials.InfusedFire, 80, 10_000),
            ore(Materials.Almandine, 180, 9_000),
            ore(Materials.Pyrope, 120, 8_500),
            ore(Materials.Sapphire, 60, 7_500),
            ore(Materials.GreenSapphire, 60, 7_000),
            ore(Materials.Stibnite, 70, 6_500),
            ore(Materials.Uraninite, 120, 5_000));

        addGroup(
            GTUtility.getIntegratedCircuit(1),
            T1,
            TierEU.RECIPE_UV,
            ore(Materials.InfusedWater, 80, 10_000),
            ore(Materials.InfusedEntropy, 60, 10_000),
            ore(Materials.InfusedOrder, 60, 10_000),
            ore(Materials.Tetrahedrite, 280, 9_500),
            ore(Materials.Copper, 140, 9_000),
            ore(Materials.Magnetite, 40, 8_500),
            ore(Materials.Bentonite, 60, 8_000),
            ore(Materials.Olivine, 40, 7_500),
            ore(Materials.GlauconiteSand, 20, 7_000));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(1),
            T2,
            TierEU.RECIPE_UHV,
            ore(Materials.Tin, 280, 10_000),
            ore(Materials.Cerium, 60, 10_000),
            ore(Materials.Praseodymium, 60, 10_000),
            ore(Materials.Jasper, 120, 9_000),
            ore(Materials.Tanzanite, 120, 8_500),
            ore(Materials.Scandium, 60, 7_500),
            ore(Materials.Vulcanite, 80, 6_500),
            ore(Materials.Dysprosium, 60, 5_500),
            ore(Materials.Promethium, 60, 4_000));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(2),
            T2,
            TierEU.RECIPE_UEV,
            ore(Materials.Duralumin, 100, 10_000),
            ore(Materials.Jade, 120, 10_000),
            ore(Materials.Mithril, 60, 9_000),
            ore(Materials.Spinel, 60, 8_500),
            ore(Materials.DarkIron, 80, 7_500),
            ore(Materials.Firestone, 80, 7_000),
            ore(Materials.Forcicium, 60, 6_000),
            ore(Materials.Forcillium, 60, 6_000),
            ore(Materials.Tritanium, 40, 4_000));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(3),
            T1,
            TierEU.RECIPE_UHV,
            ore(Materials.Perlite, 240, 10_000),
            ore(Materials.Trona, 120, 10_000),
            ore(Materials.Mirabilite, 120, 10_000),
            ore(Materials.Chrysotile, 120, 9_000),
            ore(Materials.Olivine, 80, 8_500),
            ore(Materials.Vyroxeres, 80, 7_500),
            ore(Materials.DeepIron, 60, 7_000),
            ore(Materials.Electrum, 80, 6_000),
            ore(Materials.Orichalcum, 20, 4_500));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(4),
            T2,
            TierEU.RECIPE_UHV,
            ore(MaterialMisc.RARE_EARTH_LOW.getOre(1), 50, 10_000),
            ore(MaterialsOres.GADOLINITE_Y.getOre(1), 60, 10_000),
            ore(MaterialsOres.ZIRCON.getOre(1), 40, 10_000),
            ore(MaterialMisc.RARE_EARTH_MID.getOre(1), 50, 8_500),
            ore(MaterialsOres.LAUTARITE.getOre(1), 60, 8_000),
            ore(MaterialsOres.LEPERSONNITE.getOre(1), 60, 7_500),
            ore(MaterialsOres.HONEAITE.getOre(1), 60, 7_000),
            ore(MaterialsOres.ALBURNITE.getOre(1), 40, 6_500),
            ore(MaterialMisc.RARE_EARTH_HIGH.getOre(1), 50, 5_000));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(5),
            T1,
            TierEU.RECIPE_UV,
            ore(WerkstoffLoader.Bismutite, 60, 10_000),
            ore(WerkstoffLoader.Djurleit, 60, 10_000),
            ore(WerkstoffLoader.DescloiziteCUVO4, 60, 9_000),
            ore(WerkstoffLoader.DescloiziteZNVO4, 60, 9_000),
            ore(WerkstoffLoader.Fayalit, 60, 8_500),
            ore(WerkstoffLoader.Forsterit, 60, 8_500),
            ore(WerkstoffLoader.FuchsitCR, 60, 7_500),
            ore(WerkstoffLoader.FuchsitAL, 60, 7_500),
            ore(WerkstoffLoader.FluorBuergerit, 60, 6_000));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(6),
            T1,
            TierEU.RECIPE_UHV,
            ore(WerkstoffLoader.Bornite, 60, 10_000),
            ore(WerkstoffLoader.Wittichenit, 60, 10_000),
            ore(WerkstoffLoader.Hedenbergit, 60, 9_000),
            ore(WerkstoffLoader.ChromoAluminoPovondrait, 60, 8_500),
            ore(WerkstoffLoader.VanadioOxyDravit, 60, 8_000),
            ore(WerkstoffLoader.Olenit, 60, 7_500),
            ore(WerkstoffLoader.RedZircon, 60, 6_500),
            ore(WerkstoffLoader.Prasiolite, 60, 6_000),
            ore(WerkstoffLoader.BArTiMaEuSNeK, 40, 3_500));

        addGroup(
            ItemUtils.getIntegratedCircuitPlus(7),
            T5,
            TierEU.RECIPE_UMV,
            ore(Materials.Neutronium, 20, 10_000),
            ore(Materials.Bedrockium, 20, 10_000),
            ore(Materials.Tartarite, 20, 8_000),
            ore(Materials.CosmicNeutronium, 20, 6_500),
            ore(Materials.BlackPlutonium, 20, 5_500),
            ore(Materials.TengamRaw, 20, 4_500),
            ore(Materials.Ichorium, 20, 3_500),
            ore(Materials.Flerovium, 20, 2_500),
            ore(Materials.InfinityCatalyst, 20, 2_000));
    }
}
