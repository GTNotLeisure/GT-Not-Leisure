package com.science.gtnl.common.gui.modularui;

import net.minecraft.item.ItemStack;

import com.cleanroommc.modularui.utils.serialization.ByteBufAdapters;
import com.cleanroommc.modularui.value.sync.GenericSyncValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.science.gtnl.utils.machine.BreederOutputBuffer;

import gregtech.api.util.GTUtility;
import gregtech.common.modularui2.widget.SlotLikeButtonWidget;

public class BreederOutputSlot extends SlotLikeButtonWidget {

    public BreederOutputSlot(PanelSyncManager sync, BreederOutputBuffer outputs) {
        this(
            sync,
            outputs,
            GenericSyncValue.builder(ItemStack.class)
                .getter(outputs::peek)
                .adapter(ByteBufAdapters.ITEM_STACK)
                .serializer((buffer, stack) -> {
                    int max = stack.getMaxStackSize();
                    buffer
                        .writeItemStackToBuffer(stack.stackSize > max ? GTUtility.copyAmountUnsafe(max, stack) : stack);
                })
                .copy(ItemStack::copy)
                .nullable()
                .build());
    }

    private BreederOutputSlot(PanelSyncManager sync, BreederOutputBuffer outputs,
        GenericSyncValue<ItemStack, ?> preview) {
        super(preview::getValue);
        sync.syncValue("breederOutput", preview);
        size(18);
        tooltipAutoUpdate(true);
        tooltipBuilder(tooltip -> {
            ItemStack stack = preview.getValue();
            if (stack != null) tooltip.addFromItem(stack);
        });
        syncHandler(new InteractionSyncHandler().setOnMousePressed(mouse -> {
            if (mouse.isClient() || sync.getCursorItem() != null) return;
            if (mouse.mouseButton != 0 && mouse.mouseButton != 1) return;
            ItemStack taken = outputs.take(mouse.mouseButton == 1 ? 1 : Integer.MAX_VALUE);
            if (taken != null) sync.setCursorItem(taken);
        }));
    }
}
