package com.science.gtnl.mixins.late.gregtech;

import java.util.stream.Stream;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.science.gtnl.common.recipe.AssemblyLineResearch;

import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.loaders.postload.ScannerHandlerLoader;

@Mixin(value = ScannerHandlerLoader.class, remap = false)
public abstract class MixinScannerHandlerLoader {

    // Leave handler order, data stick creation and other scanners under GregTech's control.
    @ModifyExpressionValue(
        method = "doAssemblyLineResearch",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;parallelStream()Ljava/util/stream/Stream;"),
        require = 0)
    private static Stream<? extends RecipeAssemblyLine> gtnl$researchCandidates(Stream<RecipeAssemblyLine> original,
        MetaTileEntity scanner, ItemStack input, ItemStack special, FluidStack fluid) {
        return scanner instanceof AssemblyLineResearch.Scanner source ? source.gtnl$researchCandidates(input, original)
            : original;
    }
}
