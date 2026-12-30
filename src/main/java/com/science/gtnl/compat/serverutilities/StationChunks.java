package com.science.gtnl.compat.serverutilities;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;

import com.github.bsideup.jabel.Desugar;
import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.enums.Mods;
import serverutils.ServerUtilitiesConfig;
import serverutils.ServerUtilitiesPermissions;
import serverutils.data.ClaimedChunk;
import serverutils.data.ClaimedChunks;
import serverutils.events.chunks.ChunkModifiedEvent;
import serverutils.lib.data.ForgePlayer;
import serverutils.lib.math.ChunkDimPos;

public class StationChunks {

    @Desugar
    private record Key(String team, int dimension, int x, int z) {}

    private static class Slot {

        private final Key key;
        private int users;
        private boolean owned;

        private Slot(Key key) {
            this.key = key;
        }
    }

    private static final Map<Key, Slot> SHARED = new HashMap<>();
    private final List<Slot> slots = new ArrayList<>(4);

    private StationChunks() {}

    public static void register(Runnable dirty) {
        if (Mods.ServerUtilities.isModLoaded()) MinecraftForge.EVENT_BUS.register(new Changes(dirty));
    }

    public static void clear() {
        SHARED.clear();
    }

    public static String status(TileEntityProjectorStation station, EntityPlayerMP viewer) {
        if (!Mods.ServerUtilities.isModLoaded() || !Support.enabled()) return "";
        return Support.status(station, viewer.getUniqueID());
    }

    public static StationChunks acquire(TileEntityProjectorStation station, EntityPlayerMP viewer) {
        return acquire(station, viewer.getUniqueID());
    }

    public static StationChunks acquire(TileEntityProjectorStation station, UUID owner) {
        if (!Mods.ServerUtilities.isModLoaded() || !Support.enabled()
            || !"ready".equals(Support.status(station, owner))) return null;
        StationChunks result = new StationChunks();
        boolean success = false;
        try {
            success = Support.load(station, owner, result);
            return success ? result : null;
        } finally {
            if (!success) result.release();
        }
    }

    public static boolean mayPlace(EntityPlayerMP actor, int x, int z, Block block) {
        return !Mods.ServerUtilities.isModLoaded() || Support.mayPlace(actor, x, z, block);
    }

    public boolean contains(int x, int z) {
        for (Slot slot : slots) if (slot.key.x() == x && slot.key.z() == z) return true;
        return false;
    }

    public boolean ready(UUID owner) {
        return Mods.ServerUtilities.isModLoaded() && Support.enabled() && Support.ready(owner, slots);
    }

    private void retain(Key key, boolean owned) {
        Slot slot = SHARED.computeIfAbsent(key, Slot::new);
        slot.users++;
        slot.owned |= owned;
        slots.add(slot);
    }

    public void release() {
        for (Slot slot : slots) {
            if (--slot.users > 0) continue;
            SHARED.remove(slot.key);
            if (slot.owned && Mods.ServerUtilities.isModLoaded()) Support.unload(slot.key);
        }
        slots.clear();
    }

    public NBTTagList write() {
        NBTTagList list = new NBTTagList();
        for (Slot slot : slots) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("Team", slot.key.team());
            tag.setInteger("X", slot.key.x());
            tag.setInteger("Z", slot.key.z());
            tag.setBoolean("Owned", slot.owned);
            list.appendTag(tag);
        }
        return list;
    }

    public static StationChunks read(NBTTagCompound tag, int dimension) {
        StationChunks result = new StationChunks();
        NBTTagList list = tag.getTagList("StationChunks", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            result.retain(
                new Key(entry.getString("Team"), dimension, entry.getInteger("X"), entry.getInteger("Z")),
                entry.getBoolean("Owned"));
        }
        return result;
    }

    // Keep optional SU types out of the classes loaded by servers without SU.
    public static class Changes {

        private final Runnable dirty;

        private Changes(Runnable dirty) {
            this.dirty = dirty;
        }

        @SubscribeEvent
        public void unloaded(ChunkModifiedEvent.Unloaded event) {
            relinquish(event.getChunk());
        }

        @SubscribeEvent
        public void loaded(ChunkModifiedEvent.Loaded event) {
            relinquish(event.getChunk());
        }

        private void relinquish(ClaimedChunk chunk) {
            if (SHARED.isEmpty()) return;
            ChunkDimPos pos = chunk.getPos();
            Slot slot = SHARED.get(
                new Key(
                    chunk.getTeam()
                        .getId(),
                    pos.dim,
                    pos.posX,
                    pos.posZ));
            // SU posts our load before retain and our unload after removal. Any other edit belongs to the team.
            if (slot != null && slot.owned) {
                slot.owned = false;
                dirty.run();
            }
        }
    }

    private static class Support {

        // SU treats Forge fake players as a group. Check the order owner separately from the placement event.
        private static boolean mayPlace(EntityPlayerMP actor, int x, int z, Block block) {
            if (!ClaimedChunks.isActive() || !ServerUtilitiesConfig.teams.grief_protection) return true;
            ClaimedChunks claims = ClaimedChunks.instance;
            ClaimedChunk chunk = claims.getChunk(new ChunkDimPos(x >> 4, z >> 4, actor.dimension));
            if (chunk == null) return true;
            ForgePlayer owner = claims.universe.getPlayer(actor.getUniqueID());
            return owner != null && (chunk.getTeam()
                .hasStatus(
                    owner,
                    chunk.getData()
                        .getEditBlocksStatus())
                || ServerUtilitiesPermissions.hasBlockEditingPermission(actor, block));
        }

        private static boolean enabled() {
            return ClaimedChunks.isActive() && ServerUtilitiesConfig.world.chunk_loading;
        }

        private static List<ChunkDimPos> footprint(TileEntityProjectorStation station, int dimension) {
            ForgeDirection port = BlockProjectorStation.socket(station.getBlockMetadata());
            int x = station.xCoord - port.offsetX, z = station.zCoord - port.offsetZ;
            List<ChunkDimPos> positions = new ArrayList<>(4);
            for (int cx = (x - 1) >> 4; cx <= (x + 1) >> 4; cx++)
                for (int cz = (z - 1) >> 4; cz <= (z + 1) >> 4; cz++) positions.add(new ChunkDimPos(cx, cz, dimension));
            return positions;
        }

        private static String status(TileEntityProjectorStation station, UUID owner) {
            ClaimedChunks claims = ClaimedChunks.instance;
            ForgePlayer player = claims.universe.getPlayer(owner);
            if (player == null || !player.hasTeam()) return "team";
            for (ChunkDimPos pos : footprint(station, station.getWorldObj().provider.dimensionId)) {
                if (claims.getChunkTeam(pos) != player.team) return "claim";
            }
            return "ready";
        }

        private static boolean load(TileEntityProjectorStation station, UUID owner, StationChunks result) {
            ClaimedChunks claims = ClaimedChunks.instance;
            ForgePlayer player = claims.universe.getPlayer(owner);
            for (ChunkDimPos pos : footprint(station, station.getWorldObj().provider.dimensionId)) {
                ClaimedChunk chunk = claims.getChunk(pos);
                if (chunk == null || chunk.getTeam() != player.team) return false;
                boolean request = !chunk.isLoaded();
                if (request && chunk.preDecay) return false;
                if (request && !claims.loadChunk(player, player.team, pos)) return false;
                result.retain(new Key(player.team.getId(), pos.dim, pos.posX, pos.posZ), request);
            }
            return true;
        }

        private static boolean ready(UUID owner, List<Slot> slots) {
            ClaimedChunks claims = ClaimedChunks.instance;
            ForgePlayer player = claims.universe.getPlayer(owner);
            if (player == null || !player.hasTeam()) return false;
            ChunkDimPos pos = new ChunkDimPos();
            for (Slot slot : slots) {
                Key key = slot.key;
                if (!key.team()
                    .equals(player.team.getId())) return false;
                ClaimedChunk chunk = claims.getChunk(pos.set(key.x(), key.z(), key.dimension()));
                if (chunk == null || chunk.getTeam() != player.team
                    || !chunk.isLoaded()
                    || !chunk.getData().canForceChunks
                    || !Boolean.TRUE.equals(chunk.forced)) return false;
            }
            return !slots.isEmpty();
        }

        private static void unload(Key key) {
            if (!ClaimedChunks.isActive()) return;
            ClaimedChunks claims = ClaimedChunks.instance;
            ChunkDimPos pos = new ChunkDimPos(key.x(), key.z(), key.dimension());
            ClaimedChunk chunk = claims.getChunk(pos);
            if (chunk == null || !key.team()
                .equals(
                    chunk.getTeam()
                        .getId()))
                return;
            if (chunk.isLoaded()) claims.unloadChunk(null, pos);
            // SU restores dormant chunk loads on the next login, even after the order has expired.
            if (chunk.preDecay) {
                chunk.preDecay = false;
                chunk.getTeam()
                    .markDirty();
            }
        }
    }
}
