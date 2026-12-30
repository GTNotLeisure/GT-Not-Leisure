package com.science.gtnl.common.machine.multiblock.module.steamElevator;

import static gregtech.api.recipe.RecipeMaps.simpleWasherRecipes;

import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ObjLongConsumer;
import java.util.function.Supplier;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import org.jetbrains.annotations.NotNull;

import com.cleanroommc.modularui.drawable.UITexture;
import com.science.gtnl.common.machine.tooltip.GTNLMultiblockTooltipBuilder;
import com.science.gtnl.utils.machine.MachineOutput;
import com.science.gtnl.utils.recipes.GTNLOverclockCalculator;
import com.science.gtnl.utils.recipes.GTNLParallelHelper;

import gregtech.api.enums.Materials;
import gregtech.api.enums.VoidingMode;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import lombok.Getter;
import lombok.Setter;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateDescription
public class SteamOreProcessorModule extends SteamElevatorModuleBase {

    private static final UITexture[] MODE_ICONS = { GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_MACERATOR,
        GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_WASHER, GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_CENTRIFUGE,
        GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_SIFTER, GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_BATH,
        GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_THERMAL, GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_IOF_FORGE };

    public static final int MAX_PARA = 8;
    public static long RECIPE_EUT = 128;
    public static final int CACHE_MAX = 2048;
    public static IntOpenHashSet isCrushedOre = new IntOpenHashSet();
    public static IntOpenHashSet isCrushedPureOre = new IntOpenHashSet();
    public static IntOpenHashSet isPureDust = new IntOpenHashSet();
    public static IntOpenHashSet isImpureDust = new IntOpenHashSet();
    public static IntOpenHashSet isThermal = new IntOpenHashSet();
    public static IntOpenHashSet isOre = new IntOpenHashSet();
    public static IntOpenHashSet ALL_PROCESSABLE = new IntOpenHashSet();
    public static boolean isInit = false;
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> MAC_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> WASH_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> THERMAL_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> CENTRIFUGE_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> SIFTER_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    // Kept for API compatibility. Bath recipes depend on the fluids in the current machine.
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> CHEMBATH_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> HAMMER_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    public static final Int2ObjectLinkedOpenHashMap<GTRecipe> SIMPLE_WASHER_CACHE = new Int2ObjectLinkedOpenHashMap<>();
    // Legacy API. All processing stages now share the parallel helper's chance calculation.
    public static final ThreadLocal<Random> RAND = ThreadLocal.withInitial(Random::new);
    public static final ThreadLocal<GTNLOverclockCalculator> OC_CALC = ThreadLocal
        .withInitial(GTNLOverclockCalculator::new);

    public ItemStack[] midProduct;
    public boolean mVoidStone = false;
    @Getter
    @Setter
    public int currentParallelism = 0;
    public int currentCircuitMultiplier = 0;
    public FluidStack[] recipeInputFluids = new FluidStack[0];

    private ItemStack stone;

    public SteamOreProcessorModule(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional, 8);
    }

    public SteamOreProcessorModule(String aName) {
        super(aName, 8);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SteamOreProcessorModule(this.mName);
    }

    @Override
    public String getMachineType() {
        return StatCollector.translateToLocal("gtnl.machine.steam_ore_processor_module.recipe_type");
    }

    @Override
    public VoidingMode getDefaultVoidingMode() {
        return VoidingMode.VOID_ITEM;
    }

    @Override
    public Set<VoidingMode> getAllowedVoidingModes() {
        return Set.of(VoidingMode.VOID_ITEM);
    }

    @Override
    public void setVoidingMode(VoidingMode mode) {
        voidingMode = VoidingMode.VOID_ITEM;
    }

    @Override
    public int getMaxParallelRecipes() {
        return (int) (MAX_PARA * GTUtility.powInt(2, currentCircuitMultiplier));
    }

    @Override
    @NotNull
    public CheckRecipeResult checkProcessing() {
        if (!isInit) {
            initHash();
            isInit = true;
        }

        List<ItemStack> inputs = getStoredInputs();
        if (inputs.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;

        currentCircuitMultiplier = 0;
        ItemStack circuit = getControllerSlot();
        if (GTUtility.isAnyIntegratedCircuit(circuit)) {
            currentCircuitMultiplier = MathHelper.clamp_int(circuit.getItemDamage(), 0, 6);
        }

        int powerMultiplier = (int) GTUtility.powInt(2, currentCircuitMultiplier);
        long requiredEUt = RECIPE_EUT * powerMultiplier;
        long availableEUt = GTUtility.roundUpVoltage(getBaseMetaTileEntity().getStoredEU());

        if (availableEUt < requiredEUt) {
            return CheckRecipeResultRegistry.insufficientPower(requiredEUt);
        }

        int maxParallel = MAX_PARA * powerMultiplier;

        GTNLOverclockCalculator calculator = OC_CALC.get()
            .reset()
            .setEUt(availableEUt)
            .setRecipeEUt(requiredEUt)
            .setDuration(128)
            .setParallel(maxParallel)
            .setNoOverclock(true);

        maxParallel = GTUtility.safeInt((long) (maxParallel * calculator.calculateMultiplierUnderOneTick()), 0);

        int currentParallel = (int) Math.min(maxParallel, availableEUt / requiredEUt);

        if (currentParallel <= 0) return CheckRecipeResultRegistry.NO_RECIPE;
        var selected = new ReferenceLinkedOpenHashSet<ItemStack>();
        int remaining = currentParallel;
        for (ItemStack ore : inputs) {
            if (ore == null || ore.stackSize <= 0
                || !ALL_PROCESSABLE.contains(GTUtility.stackToInt(ore))
                || !selected.add(ore)) continue;
            remaining -= Math.min(ore.stackSize, remaining);
            if (remaining == 0) break;
        }
        if (selected.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;

        currentParallel = consumeBaseFluids(currentParallel - remaining);
        if (currentParallel == 0) return CheckRecipeResultRegistry.NO_RECIPE;
        calculator.setCurrentParallel(currentParallel)
            .calculate();

        if (selected.size() == 1) {
            midProduct = new ItemStack[] { GTUtility.copyAmountUnsafe(currentParallel, selected.first()) };
        } else {
            var ores = new MachineOutput.Batch();
            remaining = currentParallel;
            for (ItemStack ore : selected) {
                int count = Math.min(remaining, ore.stackSize);
                ores.addItem(ore, count);
                remaining -= count;
                if (remaining == 0) break;
            }
            midProduct = ores.itemStacks(1, 1);
        }

        switch (getProcessingMode()) {
            case MAC_WASH_THERMAL_MAC -> {
                doMac(isOre);
                doWash(isCrushedOre);
                doThermal(isCrushedPureOre, isCrushedOre);
                doMac(isThermal, isOre, isCrushedOre, isCrushedPureOre);
            }
            case MAC_WASH_MAC_CENTRI -> {
                doMac(isOre);
                doWash(isCrushedOre);
                doMac(isOre, isCrushedOre, isCrushedPureOre);
                doCentrifuge(isImpureDust, isPureDust);
            }
            case MAC_MAC_CENTRI -> {
                doMac(isOre);
                doMac(isThermal, isOre, isCrushedOre, isCrushedPureOre);
                doCentrifuge(isImpureDust, isPureDust);
            }
            case MAC_WASH_SIFT -> {
                doMac(isOre);
                doWash(isCrushedOre);
                doSift(isCrushedPureOre);
            }
            case MAC_CHEM_MAC_CENTRI -> {
                doMac(isOre);
                doChemWash(isCrushedOre, isCrushedPureOre);
                doMac(isCrushedOre, isCrushedPureOre);
                doCentrifuge(isImpureDust, isPureDust);
            }
            case MAC_CHEM_THERMAL_MAC -> {
                doMac(isOre);
                doChemWash(isCrushedOre, isCrushedPureOre);
                doThermal(isCrushedPureOre, isCrushedOre);
                doMac(isThermal, isOre, isCrushedOre, isCrushedPureOre);
            }
            case FORGE_FORGE_SIMPLEWASH -> {
                doForgeHammer(isOre);
                doForgeHammer(isThermal, isOre, isCrushedOre, isCrushedPureOre);
                doSimpleWash(isImpureDust, isPureDust);
            }
        }

        setCurrentParallelism(currentParallel);

        remaining = currentParallel;
        for (ItemStack ore : selected) {
            int count = Math.min(remaining, ore.stackSize);
            ore.stackSize -= count;
            remaining -= count;
            if (remaining == 0) break;
        }

        this.mEfficiency = 10000;
        this.mEfficiencyIncrease = 10000;
        this.mOutputItems = midProduct;
        this.mMaxProgresstime = getRecipeTickTime(getProcessingMode());
        this.lEUt = calculator.getConsumption();
        if (this.lEUt > 0) {
            this.lEUt = -this.lEUt;
        }
        this.updateSlots();

        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private int consumeBaseFluids(int runs) {
        // The shared input snapshot counts duplicate ME views only once.
        recipeInputFluids = getStoredFluids().toArray(new FluidStack[0]);
        FluidStack lubricant = Materials.Lubricant.getFluid(runs);
        FluidStack water = GTModHandler.getDistilledWater(runs * 10L);
        runs = Math.min(runs, Math.min(getFluidAmount(lubricant), getFluidAmount(water) / 10));
        if (runs == 0) return 0;

        // Reserve both base fluids before the chemical bath can draw from the same hatches.
        lubricant.amount = runs;
        runs = depleteInputQuantity(lubricant, true);
        if (runs == 0) return 0;
        water.amount = runs * 10;
        runs = depleteInputQuantity(water, true) / 10;
        if (runs == 0) return 0;
        water.amount = runs * 10;
        lubricant.amount = depleteInputQuantity(water, false) / 10;
        return lubricant.amount == 0 ? 0 : depleteInputQuantity(lubricant, false);
    }

    @Override
    public TooltipStats getTooltipStats() {
        return null;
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
        return super.getGui().withMachineModeIcons(MODE_ICONS);
    }

    @Override
    public int nextMachineMode() {
        return machineMode = getProcessingMode().next()
            .ordinal();
    }

    @Override
    public boolean supportsMachineModeSwitch() {
        return true;
    }

    @Override
    public String getMachineModeKey() {
        return "gtnl.machine.steam_ore_processor_module.mode." + machineMode;
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        if (aPlayer.isSneaking()) {
            mVoidStone = !mVoidStone;
            GTUtility.sendChatTrans(aPlayer, "GT5U.machines.oreprocessor.void", mVoidStone);
            return;
        }
        setMachineMode(
            getProcessingMode().next()
                .ordinal());
        List<String> des = getDisplayMode(getProcessingMode());
        GTUtility.sendChatTrans(aPlayer, "GT5U.MULTI_MACHINE_CHANGE", String.join("", des));
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        mVoidStone = aNBT.getBoolean("mVoidStone");
        currentParallelism = aNBT.getInteger("currentParallelism");
        machineMode = ProcessingMode.fromOrdinal(aNBT.getInteger("mMode"))
            .ordinal();
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setBoolean("mVoidStone", mVoidStone);
        aNBT.setInteger("currentParallelism", currentParallelism);
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(itemStack, currenttip, accessor, config);
        NBTTagCompound tag = accessor.getNBTData();

        currenttip.add(
            StatCollector.translateToLocal("gtnl.waila.steam_ore_processor_module.actual_parallel")
                + EnumChatFormatting.BLUE
                + tag.getInteger("currentParallelism")
                + EnumChatFormatting.RESET);
        currenttip.addAll(getDisplayMode(tag.getInteger("mMode")));
        currenttip.add(
            StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.void", tag.getBoolean("mVoidStone")));
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger("mMode", machineMode);
        tag.setBoolean("mVoidStone", mVoidStone);
        tag.setInteger("currentParallelism", currentParallelism);
    }

    @Override
    public int clampRecipeOcCount(int value) {
        return Math.min(20, value);
    }

    public void doMac(IntOpenHashSet... tables) {
        processStage(
            tables,
            MAC_CACHE,
            stack -> RecipeMaps.maceratorRecipes.findRecipeQuery()
                .items(stack)
                .find());
    }

    public void doWash(IntOpenHashSet... tables) {
        processStage(
            tables,
            WASH_CACHE,
            stack -> RecipeMaps.oreWasherRecipes.findRecipeQuery()
                .items(stack)
                .fluids(GTModHandler.getDistilledWater(Integer.MAX_VALUE))
                .find());
    }

    public void doThermal(IntOpenHashSet... tables) {
        processStage(
            tables,
            THERMAL_CACHE,
            stack -> RecipeMaps.thermalCentrifugeRecipes.findRecipeQuery()
                .items(stack)
                .find());
    }

    public void doCentrifuge(IntOpenHashSet... tables) {
        processStage(
            tables,
            CENTRIFUGE_CACHE,
            stack -> RecipeMaps.centrifugeRecipes.findRecipeQuery()
                .items(stack)
                .find());
    }

    public void doSift(IntOpenHashSet... tables) {
        processStage(
            tables,
            SIFTER_CACHE,
            stack -> RecipeMaps.sifterRecipes.findRecipeQuery()
                .items(stack)
                .find());
    }

    public void doForgeHammer(IntOpenHashSet... tables) {
        processStage(
            tables,
            HAMMER_CACHE,
            stack -> RecipeMaps.hammerRecipes.findRecipeQuery()
                .items(stack)
                .find());
    }

    public void doSimpleWash(IntOpenHashSet... tables) {
        processStage(
            tables,
            SIMPLE_WASHER_CACHE,
            stack -> simpleWasherRecipes.findRecipeQuery()
                .items(stack)
                .fluids(Materials.Water.getFluid(100))
                .find());
    }

    private void processStage(IntOpenHashSet[] tables, Int2ObjectLinkedOpenHashMap<GTRecipe> cache,
        Function<ItemStack, GTRecipe> lookup) {
        if (midProduct == null || midProduct.length == 0) return;
        int start = 0;
        if (!mVoidStone) {
            while (start < midProduct.length && !checkTypes(GTUtility.stackToInt(midProduct[start]), tables)) start++;
            if (start == midProduct.length) return;
        }
        var products = new MachineOutput.Batch();
        for (int i = 0; i < start; i++) products.addItem(midProduct[i], midProduct[i].stackSize);
        for (int i = start; i < midProduct.length; i++) {
            ItemStack stack = midProduct[i];
            int key = GTUtility.stackToInt(stack);
            GTRecipe recipe = null;
            if (checkTypes(key, tables)) {
                recipe = stack.hasTagCompound() ? lookup.apply(stack)
                    : getCachedRecipe(cache, key, () -> lookup.apply(stack));
            }
            processStack(products, stack, recipe, false);
        }
        midProduct = products.itemStacks(1, 1);
    }

    public void doChemWash(IntOpenHashSet... tables) {
        if (midProduct == null || midProduct.length == 0) return;
        // The same ore can have several bath recipes. Match against this machine's current fluids.
        recipeInputFluids = getStoredFluids().toArray(new FluidStack[0]);
        var products = new MachineOutput.Batch();
        for (ItemStack stack : midProduct) {
            GTRecipe recipe = null;
            if (checkTypes(GTUtility.stackToInt(stack), tables)) {
                recipe = RecipeMaps.chemicalBathRecipes.findRecipeQuery()
                    .items(stack)
                    .fluids(recipeInputFluids)
                    .find();
            }
            processStack(products, stack, recipe, true);
        }
        midProduct = products.itemStacks(1, 1);
    }

    private void processStack(MachineOutput.Batch products, ItemStack stack, GTRecipe recipe, boolean chemicalBath) {
        int remaining = stack.stackSize;
        if (recipe != null && recipe.mInputs.length == 1 && recipe.mInputs[0].stackSize > 0) {
            int perRun = recipe.mInputs[0].stackSize;
            int runs = remaining / perRun;
            if (chemicalBath) runs = drainBathFluid(recipe, runs);
            if (runs > 0) {
                collectOutputs(recipe, runs, (output, amount) -> addProduct(products, output, amount));
                remaining -= perRun * runs;
            }
        }
        if (remaining > 0) addProduct(products, stack, remaining);
    }

    private int drainBathFluid(GTRecipe recipe, int runs) {
        if (runs == 0 || recipe.mFluidInputs.length != 1) return 0;
        FluidStack fluid = recipe.getRepresentativeFluidInput(0);
        if (fluid == null || fluid.amount <= 0) return 0;
        int perRun = fluid.amount;
        fluid.amount = (int) Math.min(getFluidAmount(fluid), (long) runs * perRun);
        if (fluid.amount < perRun) return 0;
        int available = depleteInputQuantity(fluid, true) / perRun;
        if (available == 0) return 0;
        fluid.amount = available * perRun;
        return depleteInputQuantity(fluid, false) / perRun;
    }

    public int getFluidAmount(FluidStack fluid) {
        return getFluidAmount(recipeInputFluids, fluid);
    }

    public int getFluidAmount(FluidStack[] storedFluids, FluidStack fluid) {
        if (fluid == null) return 0;
        long total = 0;
        for (FluidStack stored : storedFluids) {
            if (fluid.isFluidEqual(stored)) total += stored.amount;
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    public List<ItemStack> getOutputStack(GTRecipe recipe, int runs) {
        var outputs = new ObjectArrayList<ItemStack>();
        collectOutputs(recipe, runs, (stack, amount) -> GTNLParallelHelper.addItemsLong(outputs, stack, amount));
        return outputs;
    }

    private static void collectOutputs(GTRecipe recipe, int runs, ObjLongConsumer<ItemStack> target) {
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack output = recipe.getClass() == GTRecipe.class ? recipe.mOutputs[i] : recipe.getOutput(i);
            if (output == null || output.stackSize <= 0) continue;
            long count = GTNLParallelHelper.calculateIntegralChancedOutputMultiplier(recipe.getOutputChance(i), runs);
            if (count > 0) target.accept(output, count * output.stackSize);
        }
    }

    private void addProduct(MachineOutput.Batch products, ItemStack stack, long amount) {
        if (mVoidStone && GTUtility.areStacksEqual(getStone(), stack)) return;
        products.addItem(stack, amount);
    }

    public void doCompress(List<ItemStack> stacks) {
        var products = new MachineOutput.Batch();
        for (ItemStack stack : stacks) addProduct(products, stack, stack.stackSize);
        midProduct = products.itemStacks(1, 1);
    }

    public static void initHash() {
        for (String name : OreDictionary.getOreNames()) {
            if (name == null || name.isEmpty()) continue;
            if (name.startsWith("crushedPurified")) registerOrePrefix(name, isCrushedPureOre);
            else if (name.startsWith("crushedCentrifuged")) registerOrePrefix(name, isThermal);
            else if (name.startsWith("crushed")) registerOrePrefix(name, isCrushedOre);
            else if (name.startsWith("dustImpure")) registerOrePrefix(name, isImpureDust);
            else if (name.startsWith("dustPure")) registerOrePrefix(name, isPureDust);
            else if (name.startsWith("ore") || name.startsWith("rawOre")) registerOrePrefix(name, isOre);
        }
        ALL_PROCESSABLE.addAll(isPureDust);
        ALL_PROCESSABLE.addAll(isImpureDust);
        ALL_PROCESSABLE.addAll(isCrushedPureOre);
        ALL_PROCESSABLE.addAll(isThermal);
        ALL_PROCESSABLE.addAll(isCrushedOre);
        ALL_PROCESSABLE.addAll(isOre);
    }

    public static GTRecipe getCachedRecipe(Int2ObjectLinkedOpenHashMap<GTRecipe> cache, int key,
        Supplier<GTRecipe> supplier) {
        synchronized (cache) {
            GTRecipe r = cache.get(key);
            if (r != null) return r;

            r = supplier.get();
            if (r != null && r.mInputs.length == 1 && r.mInputs[0].stackSize == 1) {
                cache.put(key, r);
                if (cache.size() > CACHE_MAX) cache.removeFirst();
            }
            return r;
        }
    }

    public static boolean checkTypes(int aID, IntOpenHashSet... aTables) {
        for (IntOpenHashSet set : aTables) {
            if (set.contains(aID)) {
                return true;
            }
        }
        return false;
    }

    public static List<String> getDisplayMode(int mode) {
        return getDisplayMode(ProcessingMode.fromOrdinal(mode));
    }

    private ItemStack getStone() {
        if (stone == null) {
            stone = Materials.Stone.getDust(1);
        }
        return stone;
    }

    private ProcessingMode getProcessingMode() {
        return ProcessingMode.fromOrdinal(machineMode);
    }

    private static int getRecipeTickTime(ProcessingMode mode) {
        return switch (mode) {
            case MAC_WASH_THERMAL_MAC -> 600;
            case MAC_WASH_MAC_CENTRI -> 300;
            case MAC_MAC_CENTRI -> 200;
            case MAC_WASH_SIFT -> 400;
            case MAC_CHEM_MAC_CENTRI -> 340;
            case MAC_CHEM_THERMAL_MAC -> 640;
            case FORGE_FORGE_SIMPLEWASH -> 20;
        };
    }

    private static void registerOrePrefix(String prefix, IntOpenHashSet target) {
        for (ItemStack stack : OreDictionary.getOres(prefix)) {
            target.add(GTUtility.stackToInt(stack));
        }
    }

    private static List<String> getDisplayMode(ProcessingMode mode) {
        EnumChatFormatting gray = EnumChatFormatting.GRAY;
        String crush = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Macerate");
        String wash = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Ore_Washer")
            .replace(" ", " " + gray);
        String thermal = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Thermal_Centrifuge")
            .replace(" ", " " + gray);
        String centrifuge = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Centrifuge");
        String sifter = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Sifter");
        String chemWash = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Chemical_Bathing")
            .replace(" ", " " + gray);
        String hammer = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Forge_Hammer");
        String simpleWasher = StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor.Simple_Washer");
        String arrow = " " + gray + "-> ";

        List<String> des = new ObjectArrayList<>();
        des.add(StatCollector.translateToLocalFormatted("GT5U.multiblock.runningMode") + " ");

        switch (mode) {
            case MAC_WASH_THERMAL_MAC -> {
                des.add(gray + crush + arrow);
                des.add(gray + wash + arrow);
                des.add(gray + thermal + arrow);
                des.add(gray + crush + ' ');
            }
            case MAC_WASH_MAC_CENTRI -> {
                des.add(gray + crush + arrow);
                des.add(gray + wash + arrow);
                des.add(gray + crush + arrow);
                des.add(gray + centrifuge + ' ');
            }
            case MAC_MAC_CENTRI -> {
                des.add(gray + crush + arrow);
                des.add(gray + crush + arrow);
                des.add(gray + centrifuge + ' ');
            }
            case MAC_WASH_SIFT -> {
                des.add(gray + crush + arrow);
                des.add(gray + wash + arrow);
                des.add(gray + sifter + ' ');
            }
            case MAC_CHEM_MAC_CENTRI -> {
                des.add(gray + crush + arrow);
                des.add(gray + chemWash + arrow);
                des.add(gray + crush + arrow);
                des.add(gray + centrifuge + ' ');
            }
            case MAC_CHEM_THERMAL_MAC -> {
                des.add(gray + crush + arrow);
                des.add(gray + chemWash + arrow);
                des.add(gray + thermal + arrow);
                des.add(gray + crush + ' ');
            }
            case FORGE_FORGE_SIMPLEWASH -> {
                des.add(gray + hammer + arrow);
                des.add(gray + hammer + arrow);
                des.add(gray + simpleWasher + ' ');
            }
        }

        des.add(StatCollector.translateToLocalFormatted("GT5U.machines.oreprocessor2", getRecipeTickTime(mode) / 20));
        return des;
    }

    private enum ProcessingMode {

        MAC_WASH_THERMAL_MAC,
        MAC_WASH_MAC_CENTRI,
        MAC_MAC_CENTRI,
        MAC_WASH_SIFT,
        MAC_CHEM_MAC_CENTRI,
        MAC_CHEM_THERMAL_MAC,
        FORGE_FORGE_SIMPLEWASH;

        private static final ProcessingMode[] VALUES = values();

        public static ProcessingMode fromOrdinal(int ordinal) {
            if (0 <= ordinal && ordinal < VALUES.length) {
                return VALUES[ordinal];
            }
            return MAC_WASH_THERMAL_MAC;
        }

        public ProcessingMode next() {
            return fromOrdinal(ordinal() + 1);
        }
    }
}
