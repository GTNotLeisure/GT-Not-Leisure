package com.science.gtnl.compat.mobsinfo;

import java.util.List;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidRegistry;

import com.brandon3055.draconicevolution.common.ModItems;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.kuba6000.mobsinfo.api.MobDrop;
import com.kuba6000.mobsinfo.api.MobRecipe;
import com.kuba6000.mobsinfo.api.event.PostMobRegistrationEvent;
import com.science.gtnl.common.material.GTNLRecipeMaps;
import com.science.gtnl.utils.enums.ModsItemlist;
import com.science.gtnl.utils.recipes.RecipeBuilder;

import cpw.mods.fml.common.Optional;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.enums.Mods;
import gregtech.api.objects.XSTR;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTUtility;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIntPair;
import it.unimi.dsi.fastutil.objects.ObjectList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import kubatech.loaders.MobHandlerLoader;

@EventBusSubscriber
public class ExtremeExtremeEntityCrusherRecipes {

    public static final RecipeMap<?> EEEC = GTNLRecipeMaps.ExtremeExtremeEntityCrusherRecipes;

    public static Set<String> registeredSpawnerTypes = new ObjectOpenHashSet<>();

    public static XSTR FIXED_RANDOM = new XSTR(1145141919810L);

    @SubscribeEvent
    @Optional.Method(modid = Mods.ModIDs.MOBS_INFO)
    public static void onPostMobRegistration(PostMobRegistrationEvent event) {
        String mobType = event.currentMob;
        MobRecipe mobRecipe = event.recipe;
        List<MobDrop> drops = event.drops;

        if (drops.isEmpty() || !mobRecipe.isUsableInVial || registeredSpawnerTypes.contains(mobType)) return;

        ItemStack spawner = ModsItemlist.EnderIOBlockPoweredSpawner.get(1);
        if (spawner == null) return;

        MobHandlerLoader.MobEECRecipe eecRecipe = new MobHandlerLoader.MobEECRecipe(drops, mobRecipe);
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setString("mobType", mobType);
        nbt.setBoolean("eio.abstractMachine", true);
        spawner.setTagCompound(nbt);

        ItemStack mobSoul = new ItemStack(ModItems.mobSoul);
        ObjectList<ObjectIntPair<ItemStack>> merged = new ObjectArrayList<>(drops.size());

        outer: for (MobDrop drop : drops) {
            ItemStack output = drop.stack;
            int chance = drop.chance;

            if (output.isItemEqual(mobSoul)) {
                chance = 10;
            }

            if (chance == 0) {
                chance = 100 + FIXED_RANDOM.nextInt(901);
            }

            for (ObjectIntPair<ItemStack> pair : merged) {
                if (pair.rightInt() == chance && GTUtility.areStacksEqual(pair.left(), output)) {
                    pair.left().stackSize += output.stackSize;
                    continue outer;
                }
            }

            merged.add(ObjectIntPair.of(output.copy(), chance));
        }

        ItemStack[] outputs = new ItemStack[merged.size()];
        int[] chances = new int[merged.size()];
        for (int i = 0; i < merged.size(); i++) {
            var pair = merged.get(i);
            outputs[i] = pair.left();
            chances[i] = pair.rightInt();
        }

        RecipeBuilder.builder()
            .itemInputs(GTUtility.copyAmount(0, spawner))
            .itemOutputs(outputs)
            .fluidOutputs(FluidRegistry.getFluidStack("xpjuice", 120))
            .outputChances(chances)
            .nbtSensitive()
            .duration(eecRecipe.mDuration)
            .eut(eecRecipe.mEUt)
            .addTo(EEEC);
        registeredSpawnerTypes.add(mobType);
    }
}
