package com.science.gtnl.loader;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.common.MinecraftForge;

import com.science.gtnl.client.wireless.WirelessCardInput;
import com.science.gtnl.common.command.CommandWirelessME;
import com.science.gtnl.common.render.item.JsonItemRenderer;
import com.science.gtnl.common.render.model.JsonItemModel;
import com.science.gtnl.common.wireless.WirelessCardBinding;
import com.science.gtnl.common.wireless.WirelessChannelManager;
import com.science.gtnl.common.wireless.remote.RemoteDeviceSessions;

import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class WirelessLoader implements IContentLoader {

    @Override
    public String name() {
        return "wireless";
    }

    @Override
    public void serverAboutToStart() {
        // Spawn chunks load before ServerStarting. Do not erase their restored-link discoveries afterwards.
        WirelessChannelManager.clear();
        RemoteDeviceSessions.clear();
    }

    @Override
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new CommandWirelessME());
    }

    @Override
    public void serverStopping() {
        WirelessChannelManager.clear();
        RemoteDeviceSessions.clear();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void clientPreInit() {
        WirelessCardInput.register();
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void clientInit() {
        JsonItemModel linked = new JsonItemModel(RESOURCE_ROOT_ID + ":item/me_routing_terminal");
        JsonItemModel unlinked = new JsonItemModel(RESOURCE_ROOT_ID + ":item/me_routing_terminal_unlinked");
        MinecraftForge.EVENT_BUS.register(linked);
        MinecraftForge.EVENT_BUS.register(unlinked);
        MinecraftForgeClient.registerItemRenderer(
            ItemLoader.meRoutingTerminal,
            new JsonItemRenderer(
                (card, position) -> (WirelessCardBinding.hasBinding(card.getTagCompound()) ? linked : unlinked)
                    .get(position),
                JsonItemRenderer.ITEM_ENTITY_SCALE));
    }
}
