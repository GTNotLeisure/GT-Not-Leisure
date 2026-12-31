package com.science.gtnl.compat.bloodmagic;

import com.science.gtnl.common.block.blocks.BlockProjectorStation;

import WayofTime.alchemicalWizardry.api.event.TeleposeEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

public class StationTeleposition {

    @SubscribeEvent
    public void onTelepose(TeleposeEvent event) {
        if (event.initialBlock instanceof BlockProjectorStation || event.finalBlock instanceof BlockProjectorStation)
            event.setCanceled(true);
    }
}
