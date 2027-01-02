package com.science.gtnl.common.machine.refinery;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility.ItemId;

public record RefineryOre(ItemId primary, int units, List<Product> extras, int acid, int chloride, int oxygen) {

    // A common denominator for Fortune and all 2M crushed forms in MaterialsInit.
    public static final int SCALE = 240;
    private static final Cache<ItemId, Optional<RefineryOre>> CACHE = CacheBuilder.newBuilder()
        .maximumSize(8192)
        .build();

    public record Product(ItemId item, int units) {}

    public static Optional<RefineryOre> lookup(ItemId key) {
        var cached = CACHE.getIfPresent(key);
        if (cached != null) return cached;
        return CACHE.asMap()
            .computeIfAbsent(key, RefineryOre::resolve);
    }

    private static Optional<RefineryOre> resolve(ItemId key) {
        ItemStack stack = key.getItemStack();
        var data = GTOreDictUnificator.getAssociation(stack);
        if (data != null && data.mMaterial != null && data.mPrefix != null) {
            var entry = compile(data.mPrefix, data.mMaterial.mMaterial);
            if (entry != null) return Optional.of(entry);
        }
        for (int id : OreDictionary.getOreIDs(stack)) {
            String name = OreDictionary.getOreName(id);
            if (!name.startsWith("ore") && !name.startsWith("rawOre") && !name.startsWith("crushed")) continue;
            OrePrefixes prefix = OrePrefixes.getOrePrefix(name);
            if (prefix == null) continue;
            RefineryOre entry = compile(prefix, OrePrefixes.getMaterial(name, prefix));
            if (entry != null) return Optional.of(entry);
        }
        return Optional.empty();
    }

    private static RefineryOre compile(OrePrefixes prefix, Materials material) {
        if (material == null || material == Materials._NULL) return null;
        int multiplier = material.mOreMultiplier;
        if (multiplier <= 0 || multiplier > SCALE / 2 || SCALE % (2 * multiplier) != 0) return null;
        int raw = rawUnits(prefix, multiplier);
        if (raw == 0) return null;
        int start = prefix == OrePrefixes.crushedCentrifuged ? 2 : prefix == OrePrefixes.crushedPurified ? 1 : 0;
        ItemStack dust = GTOreDictUnificator.get(OrePrefixes.dust, material, 1);
        if (dust == null) return null;
        var extras = new ArrayList<Product>();
        var bonus = material.mOreByProducts;
        for (int i = start; i < bonus.size(); i++) {
            add(extras, OrePrefixes.dust, bonus.get(i), raw * (bonus.size() == 1 ? 3 : 2));
        }
        if (start < 2) {
            if (add(extras, OrePrefixes.gemExquisite, material, raw)) {
                add(extras, OrePrefixes.gemFlawless, material, 2 * raw);
                add(extras, OrePrefixes.gem, material, 2 * raw);
            } else add(extras, OrePrefixes.gem, material, 4 * raw);
        }
        boolean copper = material == Materials.Copper || material == Materials.Apatite;
        boolean tin = material == Materials.Tin || material == Materials.Lapis;
        boolean gold = material == Materials.Gold || material == Materials.GarnetSand;
        return new RefineryOre(
            ItemId.create(dust),
            raw * multiplier,
            List.copyOf(extras),
            copper ? 200 : tin ? 120 : 160,
            gold ? 120 : tin ? 100 : 80,
            gold ? 160 : copper ? 100 : 120);
    }

    private static int rawUnits(OrePrefixes prefix, int multiplier) {
        if (prefix == OrePrefixes.rawOre) return SCALE;
        if (prefix == OrePrefixes.crushed || prefix == OrePrefixes.crushedPurified
            || prefix == OrePrefixes.crushedCentrifuged) return SCALE / (2 * multiplier);
        if (prefix == OrePrefixes.oreSmall || prefix == OrePrefixes.orePoor) return 0;
        return prefix.name()
            .startsWith("ore") ? SCALE * 5 / 2 : 0;
    }

    private static boolean add(List<Product> products, OrePrefixes prefix, Materials material, int units) {
        ItemStack stack = GTOreDictUnificator.get(prefix, material, 1);
        if (stack == null) return false;
        products.add(new Product(ItemId.create(stack), units));
        return true;
    }

    public int cost(int inlet) {
        int litres = switch (inlet) {
            case 0 -> acid;
            case 1 -> 400;
            case 2 -> chloride;
            case 3 -> oxygen;
            case 4 -> 2;
            default -> throw new IllegalArgumentException("Unknown refinery inlet " + inlet);
        };
        return litres * units / SCALE;
    }
}
