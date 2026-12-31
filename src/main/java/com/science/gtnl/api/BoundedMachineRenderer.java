package com.science.gtnl.api;

import net.minecraft.util.AxisAlignedBB;

import gregtech.common.render.IMTERenderer;

public interface BoundedMachineRenderer extends IMTERenderer {

    @Override
    AxisAlignedBB getRenderBoundingBox(int x, int y, int z);
}
