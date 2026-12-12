package com.science.gtnl.mixins.late.gregtech;

import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.science.gtnl.compat.waila.MachineOutputWaila;
import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class MixinMultiBlockOutputWaila {

    @ModifyExpressionValue(
        method = "getWailaNBTData",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;mOutputItems:[Lnet/minecraft/item/ItemStack;",
            ordinal = 0),
        require = 1)
    private ItemStack[] gtnl$skipSplitItems(ItemStack[] stacks) {
        return MachineOutput.supports(this) ? null : stacks;
    }

    @ModifyExpressionValue(
        method = "getWailaNBTData",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;mOutputFluids:[Lnet/minecraftforge/fluids/FluidStack;",
            ordinal = 0),
        require = 1)
    private FluidStack[] gtnl$skipSplitFluids(FluidStack[] stacks) {
        return MachineOutput.supports(this) ? null : stacks;
    }

    @Inject(method = "getWailaNBTData", at = @At("RETURN"))
    private void gtnl$writeOutputs(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x,
        int y, int z, CallbackInfo ci) {
        if (!tag.getBoolean("isActive") || !MachineOutput.supports(this)) return;
        MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        MachineOutputWaila
            .write(tag, MachineOutput.items(machine.mOutputItems), MachineOutput.fluids(machine.mOutputFluids), 1);
    }

    @Inject(
        method = "getWailaBody",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;showRecipeTextInGUI()Z"),
        require = 1)
    private void gtnl$displayOutputs(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config, CallbackInfo ci) {
        MachineOutputWaila.appendRecipe(lines, accessor.getNBTData());
    }
}
