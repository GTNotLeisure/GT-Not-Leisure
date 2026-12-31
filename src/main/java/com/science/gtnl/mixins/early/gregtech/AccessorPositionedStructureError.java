package com.science.gtnl.mixins.early.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import gregtech.api.structure.error.PositionedStructureError;

@Mixin(value = PositionedStructureError.class, remap = false)
public interface AccessorPositionedStructureError {

    @Accessor("x")
    int gtnl$errorX();

    @Accessor("y")
    int gtnl$errorY();

    @Accessor("z")
    int gtnl$errorZ();
}
