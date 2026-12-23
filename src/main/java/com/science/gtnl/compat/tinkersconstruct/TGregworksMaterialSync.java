package com.science.gtnl.compat.tinkersconstruct;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkManager;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.TGregworksMaterialPacket;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.Mods;
import tconstruct.library.TConstructRegistry;
import vexatos.tgregworks.TGregworks;

@EventBusSubscriber
public class TGregworksMaterialSync {

    private static NetworkManager connection;
    private static final Map<Integer, Integer> originalIds = new HashMap<>();

    @EventBusSubscriber.Condition
    public static boolean enabled() {
        return Mods.TinkersGregworks.isModLoaded();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP player)
            || player.playerNetServerHandler.netManager.isLocalChannel()) return;
        Map<String, Integer> ids = new HashMap<>();
        TGregworks.registry.matIDs.forEach((material, id) -> ids.put(material.getName(), id));
        ScienceNotLeisure.network.sendTo(new TGregworksMaterialPacket(ids), player);
    }

    public static void apply(NetworkManager manager, Map<String, Integer> ids) {
        restore();
        Map<Integer, Integer> moves = new HashMap<>();
        TGregworks.registry.matIDs.forEach((material, local) -> {
            Integer remote = ids.get(material.getName());
            if (remote != null && !remote.equals(local)) moves.put(local, remote);
        });
        if (moves.isEmpty()) return;

        // Only move shared materials. Never overwrite a local-only material or another mod's slot.
        if (new HashSet<>(moves.values()).size() != moves.size() || moves.values()
            .stream()
            .anyMatch(
                id -> !moves.containsKey(id) && (TConstructRegistry.toolMaterials.containsKey(id)
                    || TConstructRegistry.bowMaterials.containsKey(id)
                    || TConstructRegistry.arrowMaterials.containsKey(id)))) {
            ScienceNotLeisure.LOG.warn("Conflicting TGregworks material IDs, check both TGregworks.cfg files");
            return;
        }
        moves.forEach((local, remote) -> originalIds.put(remote, local));
        connection = manager;
        remap(moves);
    }

    @SideOnly(Side.CLIENT)
    @SubscribeEvent
    public static void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft()
            .func_152344_a(() -> { if (connection == event.manager) restore(); });
    }

    private static void restore() {
        if (originalIds.isEmpty()) return;
        remap(originalIds);
        originalIds.clear();
        connection = null;
    }

    private static void remap(Map<Integer, Integer> moves) {
        moveEntries(TConstructRegistry.toolMaterials, moves);
        moveEntries(TConstructRegistry.bowMaterials, moves);
        moveEntries(TConstructRegistry.arrowMaterials, moves);
        moveEntries(TGregworks.registry.materialIDMap, moves);
        TGregworks.registry.matIDs.replaceAll((material, id) -> moves.getOrDefault(id, id));
    }

    private static <T> void moveEntries(Map<Integer, T> registry, Map<Integer, Integer> moves) {
        // Read every source before writing destinations so swaps and overlapping ranges are safe.
        Map<Integer, T> moved = new HashMap<>();
        moves.forEach((source, target) -> {
            T value = registry.remove(source);
            if (value != null) moved.put(target, value);
        });
        registry.putAll(moved);
    }
}
