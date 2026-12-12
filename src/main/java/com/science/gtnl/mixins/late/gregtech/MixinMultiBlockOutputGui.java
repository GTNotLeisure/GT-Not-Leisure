package com.science.gtnl.mixins.late.gregtech;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.utils.ICopy;
import com.cleanroommc.modularui.utils.serialization.IByteBufDeserializer;
import com.cleanroommc.modularui.utils.serialization.IByteBufSerializer;
import com.cleanroommc.modularui.utils.serialization.IEquals;
import com.cleanroommc.modularui.value.sync.GenericListSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.science.gtnl.common.gui.modularui.MachineOutputGui;
import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

@Mixin(value = MTEMultiBlockBaseGui.class, remap = false)
public abstract class MixinMultiBlockOutputGui {

    @Shadow
    @Final
    protected MTEMultiBlockBase multiblock;

    @Shadow
    protected abstract boolean showOutputRates();

    @WrapOperation(
        method = "registerSyncValues",
        slice = @Slice(
            from = @At(value = "CONSTANT", args = "stringValue=fluidOutput"),
            to = @At(value = "CONSTANT", args = "stringValue=progressTime")),
        at = @At(value = "NEW", target = "Lcom/cleanroommc/modularui/value/sync/GenericListSyncHandler;"),
        require = 1)
    private GenericListSyncHandler<?> gtnl$fluidOutputs(Supplier<List<FluidStack>> getter,
        Consumer<List<FluidStack>> setter, IByteBufDeserializer<FluidStack> reader,
        IByteBufSerializer<FluidStack> writer, IEquals<FluidStack> equals, ICopy<FluidStack> copy,
        Operation<GenericListSyncHandler<?>> original) {
        if (!MachineOutput.supports(multiblock)) return original.call(getter, setter, reader, writer, equals, copy);
        return MachineOutputGui.fluids(() -> MachineOutput.fluids(multiblock.mOutputFluids));
    }

    @WrapOperation(
        method = "registerSyncValues",
        slice = @Slice(
            from = @At(value = "CONSTANT", args = "stringValue=maxProgressTime"),
            to = @At(value = "CONSTANT", args = "stringValue=itemOutput")),
        at = @At(value = "NEW", target = "Lcom/cleanroommc/modularui/value/sync/GenericListSyncHandler;"),
        require = 1)
    private GenericListSyncHandler<?> gtnl$itemOutputs(Supplier<List<ItemStack>> getter,
        Consumer<List<ItemStack>> setter, IByteBufDeserializer<ItemStack> reader, IByteBufSerializer<ItemStack> writer,
        IEquals<ItemStack> equals, ICopy<ItemStack> copy, Operation<GenericListSyncHandler<?>> original) {
        if (!MachineOutput.supports(multiblock)) return original.call(getter, setter, reader, writer, equals, copy);
        return MachineOutputGui.items(() -> MachineOutput.items(multiblock.mOutputItems));
    }

    @Inject(method = "createRecipeInfoWidget", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtnl$recipeOutputs(PanelSyncManager manager, CallbackInfoReturnable<IWidget> cir) {
        if (MachineOutput.supports(multiblock))
            cir.setReturnValue(MachineOutputGui.recipeInfo(manager, this::showOutputRates));
    }
}
