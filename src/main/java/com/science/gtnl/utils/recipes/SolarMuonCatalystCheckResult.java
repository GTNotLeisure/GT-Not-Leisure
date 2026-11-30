package com.science.gtnl.utils.recipes;

import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.BitSet;
import java.util.StringJoiner;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import lombok.EqualsAndHashCode;
import tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade;
import tectech.thing.metaTileEntity.multi.godforge.util.ForgeOfGodsData;

@EqualsAndHashCode
public class SolarMuonCatalystCheckResult implements CheckRecipeResult {

    private static final int REQUIRED_RINGS = 3;
    private static final String KEY_PREFIX = "GT5U.gui.text.recipe_result.gtnl.solar_muon_catalyst.";
    private static final CheckRecipeResult NO_FORGE = SimpleCheckRecipeResult
        .ofFailure("gtnl.solar_muon_catalyst.no_forge");

    private int ringAmount;
    private BitSet missingUpgrades = new BitSet();

    public static CheckRecipeResult check(@Nullable ForgeOfGodsData data) {
        if (data == null) return NO_FORGE;

        SolarMuonCatalystCheckResult result = new SolarMuonCatalystCheckResult();
        result.ringAmount = data.getRingAmount();
        for (ForgeOfGodsUpgrade upgrade : ForgeOfGodsUpgrade.VALUES) {
            if (!data.isUpgradeActive(upgrade)) result.missingUpgrades.set(upgrade.ordinal());
        }
        return result.wasSuccessful() ? CheckRecipeResultRegistry.SUCCESSFUL : result;
    }

    @Override
    public @NotNull String getID() {
        return "gtnl.solar_muon_catalyst";
    }

    @Override
    public boolean wasSuccessful() {
        return ringAmount >= REQUIRED_RINGS && missingUpgrades.isEmpty();
    }

    @Override
    public @NotNull String getDisplayString() {
        StringJoiner lines = new StringJoiner("\n");
        if (ringAmount < REQUIRED_RINGS) {
            lines.add(translateToLocalFormatted(KEY_PREFIX + "rings", ringAmount, REQUIRED_RINGS));
        }
        if (!missingUpgrades.isEmpty()) {
            lines.add(translateToLocal(KEY_PREFIX + "missing_upgrades"));
            for (ForgeOfGodsUpgrade upgrade : ForgeOfGodsUpgrade.VALUES) {
                if (missingUpgrades.get(upgrade.ordinal())) lines.add(translateToLocal(upgrade.getNameKey()));
            }
        }
        return lines.toString();
    }

    @Override
    public @NotNull NBTTagCompound writeToNBT(@NotNull NBTTagCompound tag) {
        tag.setInteger("rings", ringAmount);
        tag.setByteArray("missingUpgrades", missingUpgrades.toByteArray());
        return tag;
    }

    @Override
    public void readFromNBT(@NotNull NBTTagCompound tag) {
        ringAmount = tag.getInteger("rings");
        missingUpgrades = BitSet.valueOf(tag.getByteArray("missingUpgrades"));
    }

    @Override
    public @NotNull CheckRecipeResult newInstance() {
        return new SolarMuonCatalystCheckResult();
    }

    @Override
    public void encode(@NotNull PacketBuffer buffer) {
        buffer.writeVarIntToBuffer(ringAmount);
        byte[] flags = missingUpgrades.toByteArray();
        buffer.writeVarIntToBuffer(flags.length);
        buffer.writeBytes(flags);
    }

    @Override
    public void decode(@NotNull PacketBuffer buffer) {
        ringAmount = buffer.readVarIntFromBuffer();
        int length = buffer.readVarIntFromBuffer();
        missingUpgrades = BitSet.valueOf(
            buffer.readSlice(length)
                .nioBuffer());
    }
}
