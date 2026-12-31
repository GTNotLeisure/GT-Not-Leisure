package com.science.gtnl.mixins.late.gregtech;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.structure.error.StructureError;

@Mixin(value = MTEMultiBlockBase.class, remap = false)
public interface AccessorMTEMultiBlockBase {

    @Accessor("structureErrors")
    List<StructureError> gtnl$structureErrors();
}
