package com.science.gtnl.compat.serverutilities;

import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.chunk.Chunk;

import gregtech.api.enums.Mods;
import it.unimi.dsi.fastutil.objects.Reference2ByteMap;
import it.unimi.dsi.fastutil.objects.Reference2ByteMaps;
import it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import serverutils.ServerUtilitiesConfig;
import serverutils.data.ClaimedChunks;
import serverutils.lib.math.ChunkDimPos;

public class VeinMiningClaims {

    private static final Reference2ByteMap<Block> UNCLAIMED = Reference2ByteMaps.emptyMap();
    private static final byte ALLOWED = 1;
    private static final byte DENIED = 2;

    private final EntityPlayerMP player;
    private final Map<Chunk, Reference2ByteMap<Block>> chunks = new Reference2ReferenceOpenHashMap<>();
    private Chunk lastChunk;
    private Reference2ByteMap<Block> lastPermissions;

    private VeinMiningClaims(EntityPlayerMP player) {
        this.player = player;
    }

    @Nullable
    public static VeinMiningClaims forPlayer(EntityPlayerMP player) {
        if (!Mods.ServerUtilities.isModLoaded() || !ClaimedChunks.isActive()
            || !ServerUtilitiesConfig.teams.grief_protection) return null;
        return new VeinMiningClaims(player);
    }

    public boolean isProtected(Chunk chunk, Block block, int x, int y, int z, int metadata) {
        if (chunk != lastChunk) {
            lastPermissions = chunks.get(chunk);
            if (lastPermissions == null) {
                ChunkDimPos pos = new ChunkDimPos(chunk.xPosition, chunk.zPosition, player.dimension);
                lastPermissions = ClaimedChunks.instance.getChunk(pos) == null ? UNCLAIMED
                    : new Reference2ByteOpenHashMap<>();
                chunks.put(chunk, lastPermissions);
            }
            lastChunk = chunk;
        }
        if (lastPermissions == UNCLAIMED) return false;

        // ServerUtilities grants editing exceptions by block type within a claim.
        byte permission = lastPermissions.getByte(block);
        if (permission == 0) {
            permission = ClaimedChunks.blockBlockEditing(player, x, y, z, metadata) ? DENIED : ALLOWED;
            lastPermissions.put(block, permission);
        }
        return permission == DENIED;
    }
}
