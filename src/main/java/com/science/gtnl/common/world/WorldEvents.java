package com.science.gtnl.common.world;

import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent.Start;
import net.minecraftforge.event.world.WorldEvent;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.machine.hatch.ExplosionDynamoHatch;
import com.science.gtnl.common.player.PlayerEvents;
import com.science.gtnl.common.recipe.gtnl.CircuitNanitesDataRecipes;
import com.science.gtnl.common.render.PlayerDollRenderManager;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import ic2.api.event.ExplosionEvent;
import tectech.thing.casing.TTCasingsContainer;

@EventBusSubscriber
public class WorldEvents {

    @SubscribeEvent
    public static void onBlockPlaced(BlockEvent.PlaceEvent event) {
        if (event.world.isRemote) return;
        World world = event.world;
        int x = event.x;
        int y = event.y;
        int z = event.z;

        Block block = event.block;
        int meta = world.getBlockMetadata(x, y, z);

        if (block == TTCasingsContainer.GodforgeCasings && meta == 8) {

            if (world.rand.nextInt(1000) == 0) {
                world.playSoundEffect(x, y, z, ScienceNotLeisure.RESOURCE_ROOT_ID + ":tidal.wave", 1.0F, 1.0F);
            }
        }
    }

    @SubscribeEvent
    public static void onWorldLoad(WorldEvent.Load event) {
        World world = event.world;
        if (world.isRemote || world.provider.dimensionId != 0) return;
        CircuitNanitesDataRecipes.loadForWorld(
            world.getWorldInfo()
                .getSeed());
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        if (event.world.isRemote) {
            PlayerDollRenderManager.offlineMode = false;
            PlayerDollRenderManager.BLACKLISTED_UUIDS.clear();
            PlayerDollRenderManager.BLACKLISTED_NAMES.clear();
            PlayerDollRenderManager.BLACKLISTED_SKIN_URLS.clear();
            PlayerDollRenderManager.BLACKLISTED_CAPE_URLS.clear();
            PlayerDollRenderManager.UUID_CACHE.clear();
            PlayerDollRenderManager.AsyncDownloader.clear();
            return;
        }
        // Other dimensions unload during play; only the overworld unloading ends the server session.
        if (event.world.provider.dimensionId != 0) return;
        PlayerEvents.FOOD_TICK_TIMERS.clear();
        CircuitNanitesDataRecipes.clear();
    }

    @SubscribeEvent
    public static void onExplosionEvent(Start event) {
        if (tryAbsorbExplosion(
            event.world,
            event.explosion.explosionX,
            event.explosion.explosionY,
            event.explosion.explosionZ,
            event.explosion.explosionSize)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onIC2ExplosionEvent(ExplosionEvent event) {
        if (tryAbsorbExplosion(event.world, event.x, event.y, event.z, (float) event.power)) {
            event.setCanceled(true);
        }
    }

    public static boolean tryAbsorbExplosion(World world, double explosionX, double explosionY, double explosionZ,
        float power) {
        return ExplosionDynamoHatch.absorbFirst(world, explosionX, explosionY, explosionZ, power * 2048);
    }
}
