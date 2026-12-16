package com.science.gtnl.common.greenhouse;

import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.value.sync.GenericListSyncHandler;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.gtnewhorizon.gtnhlib.util.data.ItemId;
import com.science.gtnl.api.IGreenHouse;
import com.science.gtnl.utils.machine.MachineOutput;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class GreenHouseRecipeInfo {

    @SuppressWarnings("unchecked")
    public static IWidget dropChances(PanelSyncManager manager, IGreenHouse greenhouse) {
        IntSyncValue duration = manager.findSyncHandler("maxProgressTime", IntSyncValue.class);
        GenericListSyncHandler<MachineOutput<ItemStack>> outputs = manager
            .findSyncHandler("itemOutput", GenericListSyncHandler.class);
        return IKey.dynamic(() -> {
            Set<ItemId> produced = new ObjectOpenHashSet<>();
            for (MachineOutput<ItemStack> output : outputs.getValue()) {
                produced.add(ItemId.createNoCopy(output.stack()));
            }
            StringBuilder text = new StringBuilder();
            for (Map.Entry<ItemStack, Double> drop : greenhouse.getIndustrialFarmGuiDropTracker()
                .entrySet()) {
                ItemStack stack = drop.getKey();
                if (produced.contains(ItemId.createNoCopy(stack))) continue;
                text.append(EnumChatFormatting.AQUA)
                    .append(stack.getDisplayName())
                    .append(EnumChatFormatting.WHITE)
                    .append(String.format(": %.2f%%\n", drop.getValue() * 100));
            }
            return text.toString();
        })
            .asWidget()
            .fullWidth()
            .marginBottom(2)
            .setEnabledIf(widget -> duration.getIntValue() > 0);
    }
}
