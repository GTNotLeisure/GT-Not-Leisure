package com.science.gtnl.common.machine.multiblock.sigma;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;

import com.science.gtnl.common.machine.multiblock.sigma.MagneticTrack.Kind;
import com.science.gtnl.compat.ae2.TerminalNetwork;

import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import gregtech.api.enums.ItemList;

public class SigmaSupply {

    private final EntityPlayerMP player;
    private final TerminalNetwork network;

    public SigmaSupply(EntityPlayerMP player) {
        this.player = player;
        network = player.capabilities.isCreativeMode ? null : TerminalNetwork.link(player, SecurityPermissions.EXTRACT);
    }

    public static List<ItemStack> materials(Kind kind) {
        return switch (kind) {
            case FIELD -> List
                .of(ItemList.FineStructureConstantManipulator.get(1), ItemList.CondensateGuidanceCoil.get(2));
            case COIL -> List
                .of(ItemList.CondensateTransformativeCoil.get(1), ItemList.ElectromagneticWaveguide.get(2));
            case WIRE -> List.of(ItemList.CoherencePreservingPlasmaConduit.get(2));
        };
    }

    private static boolean matches(ItemStack stack, ItemStack cost) {
        return stack != null && stack.isItemEqual(cost) && ItemStack.areItemStackTagsEqual(stack, cost);
    }

    public long available(ItemStack cost) {
        if (player.capabilities.isCreativeMode) return cost.stackSize;
        long count = 0;
        for (ItemStack stack : player.inventory.mainInventory) {
            if (matches(stack, cost)) count += stack.stackSize;
        }
        return network == null ? count : Math.min(Long.MAX_VALUE - count, network.storedCount(cost)) + count;
    }

    public boolean pay(Kind kind) {
        if (player.capabilities.isCreativeMode) return true;
        List<ItemStack> costs = materials(kind);
        ItemStack[] slots = player.inventory.mainInventory;
        int[] deductions = new int[slots.length];
        List<ItemStack> requests = new ArrayList<>();
        for (ItemStack cost : costs) {
            int need = cost.stackSize;
            for (int i = 0; i < slots.length && need > 0; i++) {
                if (!matches(slots[i], cost)) continue;
                int take = Math.min(need, slots[i].stackSize - deductions[i]);
                deductions[i] += take;
                need -= take;
            }
            if (need == 0) continue;
            long stock = network == null ? 0 : network.extract(cost, need, Actionable.SIMULATE);
            if (stock < need) {
                player.addChatMessage(
                    new ChatComponentTranslation(
                        SigmaCalibration.KEY + "missing",
                        need - stock,
                        cost.getDisplayName()));
                return false;
            }
            cost.stackSize = need;
            requests.add(cost);
        }
        // An ME grid can change between simulation and extraction. Return everything already withdrawn on a short read.
        for (int i = 0; i < requests.size(); i++) {
            ItemStack request = requests.get(i);
            int taken = (int) network.extract(request, request.stackSize, Actionable.MODULATE);
            if (taken == request.stackSize) continue;
            request.stackSize = taken;
            for (int j = 0; j <= i; j++) {
                ItemStack refund = requests.get(j);
                if (refund.stackSize > 0) give(player, refund);
            }
            return false;
        }
        for (int i = 0; i < slots.length; i++) {
            if (deductions[i] > 0) player.inventory.decrStackSize(i, deductions[i]);
        }
        player.inventory.markDirty();
        return true;
    }

    public static void give(EntityPlayerMP player, ItemStack stack) {
        if (!player.inventory.addItemStackToInventory(stack)) player.dropPlayerItemWithRandomChoice(stack, false);
    }
}
