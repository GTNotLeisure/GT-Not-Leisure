package com.science.gtnl.mixins.late.tecTech;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaBECFabryPerotResonator;

import gregtech.api.enums.NaniteTier;
import tectech.thing.metaTileEntity.multi.bec.MTEBECAssembler;
import tectech.thing.metaTileEntity.multi.bec.MTEBECIONode;
import tectech.thing.metaTileEntity.multi.bec.MTEBECIONode.NodeState;
import tectech.thing.metaTileEntity.multi.bec.MTEBECIONode.RecipeStep;

@Mixin(value = MTEBECIONode.class, remap = false)
public abstract class MixinMTEBECIONode {

    @Shadow
    private List<RecipeStep> recipeSteps;
    @Shadow
    private NaniteTier requiredTier;
    @Shadow
    private int parallelRecipesInProgress;
    @Shadow
    private int slowdowns;
    @Shadow
    private NodeState state;

    @Shadow
    public abstract int getManualSlowdown();

    @Unique
    private double gtnl$fraction;
    @Unique
    private double gtnl$pendingProgress = -1;

    @Unique
    private long gtnl$divisor() {
        return (long) parallelRecipesInProgress * Math.max(slowdowns + 1, getManualSlowdown());
    }

    // Only the crafting gate accepts a lower tier. Detectors and displays still see the installed material.
    @WrapOperation(
        method = "incrementProgressTime",
        at = @At(
            value = "INVOKE",
            target = "Ltectech/thing/metaTileEntity/multi/bec/MTEBECAssembler;getCurrentNaniteTier()Lgregtech/api/enums/NaniteTier;"))
    private NaniteTier gtnl$admitSwarm(MTEBECAssembler assembler, Operation<NaniteTier> original) {
        NaniteTier supplied = original.call(assembler);
        return supplied != null && assembler instanceof SigmaBECFabryPerotResonator ? requiredTier : supplied;
    }

    @WrapOperation(
        method = "incrementProgressTime",
        at = @At(
            value = "INVOKE",
            target = "Ltectech/thing/metaTileEntity/multi/bec/MTEBECAssembler;getAvailableNanites()I"))
    private int gtnl$deferWork(MTEBECAssembler assembler, Operation<Integer> original) {
        // Keep the native integer accumulator idle when the stage-aware calculation owns progress.
        return assembler instanceof SigmaBECFabryPerotResonator ? 0 : original.call(assembler);
    }

    @WrapOperation(
        method = "incrementProgressTime",
        at = @At(
            value = "INVOKE",
            target = "Ltectech/thing/metaTileEntity/multi/bec/MTEBECIONode;getNextProgressGate(Lgregtech/api/enums/NaniteTier;)Ltectech/thing/metaTileEntity/multi/bec/MTEBECIONode$RecipeStep;"))
    private RecipeStep gtnl$advance(MTEBECIONode node, NaniteTier provided, Operation<RecipeStep> original,
        @Local MTEBECAssembler assembler, @Local RecipeStep step, @Local(name = "nextProgress") LocalIntRef next) {
        if (!(assembler instanceof SigmaBECFabryPerotResonator resonator)) return original.call(node, provided);
        gtnl$pendingProgress = resonator.swarm()
            .advance(recipeSteps, step.index(), node.mProgresstime + gtnl$fraction, gtnl$divisor());
        next.set((int) gtnl$pendingProgress);
        return null;
    }

    @Inject(method = "incrementProgressTime", at = @At("RETURN"))
    private void gtnl$commitProgress(CallbackInfo ci) {
        if (gtnl$pendingProgress < 0) return;
        // A step pause can truncate or reject a proposed advance.
        int actual = ((MTEBECIONode) (Object) this).mProgresstime;
        if (state == NodeState.Crafting) {
            gtnl$fraction = actual == (int) gtnl$pendingProgress ? gtnl$pendingProgress - actual : 0;
        }
        gtnl$pendingProgress = -1;
    }

    @Inject(method = "clearCurrentRecipe", at = @At("HEAD"))
    private void gtnl$resetProgress(CallbackInfo ci) {
        gtnl$fraction = 0;
        gtnl$pendingProgress = -1;
    }

    @WrapOperation(
        method = "getAvailableNanites",
        at = @At(
            value = "INVOKE",
            target = "Ltectech/thing/metaTileEntity/multi/bec/MTEBECAssembler;getAvailableNanites()I"))
    private int gtnl$stageCount(MTEBECAssembler assembler, Operation<Integer> original) {
        return assembler instanceof SigmaBECFabryPerotResonator resonator ? (int) resonator.swarm()
            .rate(requiredTier) : original.call(assembler);
    }

    @Inject(
        method = "getProcessingSpeed",
        at = @At(
            value = "INVOKE",
            target = "Ltectech/thing/metaTileEntity/multi/bec/MTEBECAssembler;getCurrentNaniteTier()Lgregtech/api/enums/NaniteTier;"),
        cancellable = true)
    private void gtnl$stageSpeed(CallbackInfoReturnable<Float> cir, @Local MTEBECAssembler assembler) {
        if (assembler instanceof SigmaBECFabryPerotResonator resonator) {
            cir.setReturnValue(
                (float) (resonator.swarm()
                    .rate(requiredTier) / gtnl$divisor()));
        }
    }
}
