package com.science.gtnl.utils.structure;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.world.World;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public class StructureDisplay {

    private final int[][] offsets;

    // The source template is indexed by height and depth before StructureLib transposes it.
    public StructureDisplay(String[][] shape, char marker, int originA, int originB, int originC) {
        List<int[]> cells = new ArrayList<>();
        for (int b = 0; b < shape.length; b++) {
            for (int c = 0; c < shape[b].length; c++) {
                String row = shape[b][c];
                for (int a = row.indexOf(marker); a >= 0; a = row.indexOf(marker, a + 1))
                    cells.add(new int[] { a - originA, b - originB, c - originC });
            }
        }
        offsets = cells.toArray(new int[0][]);
    }

    public void replace(IGregTechTileEntity controller, ExtendedFacing facing, Block expected, Block target) {
        World world = controller.getWorld();
        if (world == null || world.isRemote) return;
        int x = controller.getXCoord(), y = controller.getYCoord(), z = controller.getZCoord();
        int[] xyz = new int[3];
        for (int[] offset : offsets) {
            facing.getWorldOffset(offset, xyz);
            int wx = x + xyz[0], wy = y + xyz[1], wz = z + xyz[2];
            // A display never owns another block that has since occupied the same position.
            if (world.getBlock(wx, wy, wz) == expected) world.setBlock(wx, wy, wz, target, 0, 2);
        }
    }
}
