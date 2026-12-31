package com.science.gtnl.mixins.late.gregtech;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;

import net.minecraft.block.Block;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.util.GTStructureUtility;

@Mixin(value = GTStructureUtility.class, remap = false)
public class MixinGTStructureUtility {

    // Blocks hash by identity, so the first plank of the list, which a build takes, differed at every game start.
    @Redirect(method = "ofOreDictBlockMap", at = @At(value = "NEW", target = "Ljava/util/HashMap;"))
    private static HashMap<Block, Collection<Integer>> gtnl$keepOreDictOrder() {
        return new LinkedHashMap<>();
    }
}
