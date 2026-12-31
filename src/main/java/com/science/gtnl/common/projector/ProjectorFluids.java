package com.science.gtnl.common.projector;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.BlockFluidClassic;

import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.IStructureElementChain;
import com.gtnewhorizon.structurelib.structure.StructureUtility;
import com.science.gtnl.common.projector.ProjectorStructure.Choice;

import bartworks.common.loaders.FluidLoader;
import bartworks.common.tileentities.classic.TileEntityDimIDBridge;

public class ProjectorFluids {

    private ProjectorFluids() {}

    // Finite fluids and custom IFluidBlock implementations may use metadata for the amount or a variant.
    public static boolean usesZeroSourceLevel(Block source) {
        return source == Blocks.water || source == Blocks.lava || source instanceof BlockFluidClassic;
    }

    // Both orders of the Bio Vat chain allow air, even when construction picked the fluid first.
    public static Choice displayChoice(IStructureElement<?> element, List<ItemStack> options) {
        if (!(element instanceof IStructureElementChain<?>chain)) return null;
        ItemStack display = null;
        for (ItemStack option : options) {
            Block block = Block.getBlockFromItem(option.getItem());
            if (block == FluidLoader.bioFluidBlock) display = option;
            else if (ProjectorBlocks.source(block) != Blocks.water) return null;
        }
        if (display == null) return null;
        for (IStructureElement<?> fallback : chain.fallbacks()) {
            if (fallback != StructureUtility.isAir()) continue;
            // Legacy water is valid in place, but never offer it as a new construction material.
            Choice choice = Choice.of(null, List.of(display), true, null, new int[0]);
            for (ItemStack option : options) choice.accepted()
                .add(Choice.idOf(option));
            return choice;
        }
        return null;
    }

    public static boolean isDisplay(Choice choice) {
        return choice != null && choice.air()
            && choice.blocks()
                .size() == 1
            && choice.accepts(Item.getItemFromBlock(FluidLoader.bioFluidBlock), 0);
    }

    // This tile only supplies the dimension to the colour renderer. Never drain an arbitrary fluid tile.
    public static boolean isDisplay(Block block, TileEntity tile) {
        return block == FluidLoader.bioFluidBlock && tile != null && tile.getClass() == TileEntityDimIDBridge.class;
    }

    public static boolean matches(Choice choice, Block block, TileEntity tile) {
        if (ProjectorBlocks.source(block) == Blocks.water)
            return tile == null && choice.accepts(Item.getItemFromBlock(Blocks.water), 0);
        return isDisplay(block, tile);
    }
}
