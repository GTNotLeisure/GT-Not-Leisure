package com.science.gtnl.common.projector;

import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings.GameType;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.mojang.authlib.GameProfile;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation.State;
import com.science.gtnl.compat.serverutilities.StationChunks;
import com.science.gtnl.loader.BlockLoader;
import com.science.gtnl.loader.ItemLoader;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;

public class StationOperator extends FakePlayer {

    public record Dock(long id, int x, int y, int z) {

        static Dock of(TileEntityProjectorStation station) {
            return new Dock(station.stationId(), station.xCoord, station.yCoord, station.zCoord);
        }

        static Dock read(NBTTagCompound tag) {
            return new Dock(tag.getLong("Id"), tag.getInteger("X"), tag.getInteger("Y"), tag.getInteger("Z"));
        }

        NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("Id", id);
            tag.setInteger("X", x);
            tag.setInteger("Y", y);
            tag.setInteger("Z", z);
            return tag;
        }

        WorldServer online(int dimension, IGrid grid) {
            WorldServer world = DimensionManager.getWorld(dimension);
            if (world == null || !world.blockExists(x, y, z)
                || !(world.getTileEntity(x, y, z) instanceof TileEntityProjectorStation station)
                || station.stationId() != id
                || station.isInvalid()
                || station.state() != State.ONLINE
                || !station.getProxy()
                    .isReady()
                || !BlockLoader.projectorStation.isComplete(station)) return null;
            IGridNode node = station.getGridNode(ForgeDirection.UNKNOWN);
            return node != null && node.isActive() && node.getGrid() == grid ? world : null;
        }
    }

    private final StationChunks chunks;

    StationOperator(WorldServer world, GameProfile owner, Dock dock, StationChunks chunks) {
        super(world, owner);
        this.chunks = chunks;
        theItemInWorldManager.setGameType(GameType.SURVIVAL);
        setPosition(dock.x() + 0.5, dock.y() + 0.5, dock.z() + 0.5);
    }

    boolean mayPlace(int x, int z, ItemStack stack) {
        ItemBlock item = (ItemBlock) stack.getItem();
        return StationChunks.mayPlace(this, x, z, ProjectorBlocks.source(item.field_150939_a));
    }

    boolean holds(int x, int z) {
        return chunks != null && chunks.contains(x, z);
    }

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates(
            MathHelper.floor_double(posX),
            MathHelper.floor_double(posY),
            MathHelper.floor_double(posZ));
    }

    @Override
    public void addChatMessage(IChatComponent message) {
        // Forge fake players have no connection. The order delivers its result to the real owner.
    }

    // The plan stays on the order. The working token only identifies the task and its supply.
    static ItemStack tool(long network, long task) {
        ItemStack tool = new ItemStack(ItemLoader.multiblockProjector);
        ItemLoader.multiblockProjector.setEncryptionKey(tool, Long.toString(network), "");
        ProjectorServer.setTaskId(tool, task);
        return tool;
    }
}
