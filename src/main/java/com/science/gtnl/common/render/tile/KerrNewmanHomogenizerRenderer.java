package com.science.gtnl.common.render.tile;

import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.client.blackhole.BlackHoleRenderer;
import com.science.gtnl.common.machine.multiblock.wireless.KerrNewmanHomogenizer;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class KerrNewmanHomogenizerRenderer {

    public static void renderTileEntityAt(KerrNewmanHomogenizer machine, double x, double y, double z,
        float partialTicks) {
        ExtendedFacing facing = machine.getExtendedFacing();
        ForgeDirection back = facing.getRelativeBackInWorld();
        BlackHoleRenderer.renderKerr(
            x + 0.5 + KerrNewmanHomogenizer.CORE_DEPTH * back.offsetX,
            y + 0.5 + KerrNewmanHomogenizer.CORE_DEPTH * back.offsetY,
            z + 0.5 + KerrNewmanHomogenizer.CORE_DEPTH * back.offsetZ,
            partialTicks,
            facing,
            machine.getInterpolatedRotation(partialTicks));
    }
}
