package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.constructable.IMultiblockInfoContainer;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.Mods;
import ic2.api.tile.IWrenchable;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import mods.railcraft.common.blocks.machine.TileMachineBase;
import vazkii.botania.common.block.ModBlocks;
import vazkii.botania.common.block.tile.TileAlfPortal;
import vazkii.botania.common.block.tile.TileEnchanter;
import vazkii.botania.common.core.handler.ConfigHandler;

public class ProjectorContainers {

    public static final int FIRST_ID = 1 << 16;
    private static final Int2ObjectLinkedOpenHashMap<Controller> CONTROLLERS = new Int2ObjectLinkedOpenHashMap<>();
    private static final Object2IntOpenHashMap<String> BY_CLASS = new Object2IntOpenHashMap<>();
    private static int enchanter = -1, portal = -1;
    private static Block flowerHint;
    private static Choice flowers;

    private record Controller(String name, ItemStack stack) {}

    static {
        // Only instantiate classes registered by StructureLib. Never resolve a class name supplied by an item.
        for (String name : new TreeSet<>(IMultiblockInfoContainer.MULTIBLOCK_MAP.keySet())) {
            try {
                discover(name);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ScienceNotLeisure.LOG.warn("Could not resolve StructureLib controller {}", name, e);
            }
        }
    }

    private ProjectorContainers() {}

    // As in BlockRenderer6343, let the definition supply the block at its anchor in an isolated empty world.
    private static void discover(String name) throws ReflectiveOperationException {
        TileEntity tile = Class.forName(name)
            .asSubclass(TileEntity.class)
            .getDeclaredConstructor()
            .newInstance();
        if (Mods.Railcraft.isModLoaded() && !RailMachines.enabled(tile)) return;
        ProjectorSimulationWorld world = new ProjectorSimulationWorld();
        int y = ProjectorSimulation.CONTROLLER_Y;
        tile.setWorldObj(world);
        tile.yCoord = y;
        IMultiblockInfoContainer<TileEntity> container = IMultiblockInfoContainer.get(tile.getClass());
        container
            .construct(new ItemStack(StructureLibAPI.getDefaultHologramItem()), false, tile, ExtendedFacing.DEFAULT);
        Block block = world.getBlock(0, y, 0);
        int meta = world.getBlockMetadata(0, y, 0);
        if (!tile.getClass()
            .isInstance(world.getTileEntity(0, y, 0))) return;
        int damage = ProjectorStructure.damageOf(world, block, meta, 0, y, 0);
        ItemStack stack = new ItemStack(block, 1, damage);
        if (!(stack.getItem() instanceof ItemBlock)) return;
        int id = FIRST_ID + (Block.getIdFromBlock(block) << 4) + meta;
        if (Mods.Botania.isModLoaded() && tile instanceof TileEnchanter) {
            if (!ConfigHandler.enchanterEnabled) return;
            enchanter = id;
            flowerHint = GameRegistry.findBlock(Mods.Botania.ID, "flower_structurelib");
            List<ItemStack> options = new ArrayList<>(32);
            for (Block flower : List.of(ModBlocks.flower, ModBlocks.shinyFlower)) {
                for (int color = 0; color < 16; color++) options.add(new ItemStack(flower, 1, color));
            }
            flowers = Choice.of(options.get(0), options, false, null, new int[0]);
        }
        if (Mods.Botania.isModLoaded() && tile instanceof TileAlfPortal) portal = id;
        CONTROLLERS.put(id, new Controller(name, stack));
        BY_CLASS.put(name, id);
    }

    // Railcraft still registers structures for machines that remove themselves on their first tick.
    private static class RailMachines {

        private static boolean enabled(TileEntity tile) {
            return !(tile instanceof TileMachineBase machine) || machine.getMachineType()
                .isAvaliable();
        }
    }

    // The book's cycling flower is not obtainable. Functional flowers carry tile data and are never auto-placed.
    public static Choice displayChoice(int id, Block display) {
        return id == enchanter && display == flowerHint ? flowers : null;
    }

    public static boolean cycling(Choice choice) {
        return choice != null && choice == flowers;
    }

    public static Block cyclingHint() {
        return flowerHint;
    }

    // A player activates the lapis with a wand.
    public static Block survivalBlock(int id, Block display) {
        if (id != enchanter) return display;
        if (display == flowerHint) return ModBlocks.flower;
        return display == ModBlocks.enchanter ? Blocks.lapis_block : display;
    }

    public static boolean dormant(int id, Block block) {
        return id == enchanter && block == Blocks.lapis_block;
    }

    public static boolean needsWand(int id, Block block, int meta) {
        return dormant(id, block) || id == portal && block == ModBlocks.alfPortal && meta == 0;
    }

    public static boolean accepts(int id, Block expected, Block actual, boolean dismantling) {
        if (id != enchanter) return false;
        if (expected == Blocks.lapis_block) return actual == ModBlocks.enchanter;
        return (expected == ModBlocks.flower || expected == ModBlocks.shinyFlower)
            && (actual == ModBlocks.flower || actual == ModBlocks.shinyFlower
                || !dismantling && actual == ModBlocks.specialFlower);
    }

    public static void appendTo(IntArrayList ids) {
        ids.addAll(CONTROLLERS.keySet());
    }

    public static String className(int id) {
        Controller controller = CONTROLLERS.get(id);
        return controller == null ? "" : controller.name();
    }

    public static int idOf(String name) {
        return BY_CLASS.getInt(name);
    }

    public static int idOf(ItemStack stack) {
        for (var entry : CONTROLLERS.int2ObjectEntrySet()) {
            if (entry.getValue()
                .stack()
                .isItemEqual(stack)) return entry.getIntKey();
        }
        return 0;
    }

    public static ItemStack stackOf(int id) {
        Controller controller = CONTROLLERS.get(id);
        return controller == null ? null
            : controller.stack()
                .copy();
    }

    public static ExtendedFacing facing(TileEntity tile) {
        if (tile instanceof IAlignment alignment) return alignment.getExtendedFacing();
        if (tile instanceof IWrenchable wrenchable) return ExtendedFacing.of(
            ForgeDirection.getOrientation(wrenchable.getFacing())
                .getOpposite());
        return ExtendedFacing.DEFAULT;
    }

    public static boolean directional(TileEntity tile) {
        return tile instanceof IAlignment || tile instanceof IWrenchable;
    }

    public static boolean face(TileEntity tile, ExtendedFacing facing, EntityPlayerMP player) {
        if (tile instanceof IAlignment alignment) return alignment.checkedSetExtendedFacing(facing);
        if (tile instanceof IWrenchable wrenchable) {
            short side = (short) facing.getDirection()
                .getOpposite()
                .ordinal();
            if (wrenchable.getFacing() == side) return true;
            if (player != null && !wrenchable.wrenchCanSetFacing(player, side)) return false;
            wrenchable.setFacing(side);
            return wrenchable.getFacing() == side;
        }
        return true;
    }

    public static ISurvivalConstructable bind(int id, TileEntity tile, ExtendedFacing facing) {
        if (tile == null || idOf(
            tile.getClass()
                .getCanonicalName())
            != id) return null;
        IMultiblockInfoContainer<TileEntity> container = IMultiblockInfoContainer.get(tile.getClass());
        return container.toConstructable(tile, facing);
    }
}
