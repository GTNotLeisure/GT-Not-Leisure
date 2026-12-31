package com.science.gtnl.compat.waila;

import java.lang.ref.WeakReference;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation.State;
import com.science.gtnl.common.packet.StationLoadPacket;
import com.science.gtnl.loader.BlockLoader;

import appeng.core.localization.WailaText;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.IWailaDataProvider;

public class ProjectorStationProvider implements IWailaDataProvider {

    private WeakReference<TileEntityProjectorStation> lastHost = new WeakReference<>(null);

    private TileEntityProjectorStation resolve(IWailaDataAccessor accessor) {
        var hit = accessor.getPosition();
        var world = accessor.getWorld();
        var tile = lastHost.get();
        if (tile != null && !tile.isInvalid() && tile.getWorldObj() == world) {
            var port = BlockProjectorStation.socket(tile.getBlockMetadata());
            int dx = hit.blockX - tile.xCoord + port.offsetX;
            int dz = hit.blockZ - tile.zCoord + port.offsetZ;
            int dy = hit.blockY - tile.yCoord;
            if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && dy >= 0 && dy < 3) return tile;
        }
        tile = BlockLoader.projectorStation.host(world, hit.blockX, hit.blockY, hit.blockZ);
        if (tile != null) lastHost = new WeakReference<>(tile);
        return tile;
    }

    @Override
    public ItemStack getWailaStack(IWailaDataAccessor accessor, IWailaConfigHandler config) {
        return new ItemStack(BlockLoader.projectorStation);
    }

    @Override
    public List<String> getWailaBody(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        var station = resolve(accessor);
        if (station == null) return lines;
        State state = station.state();
        if (state == State.CONFLICT) {
            lines.add(StatCollector.translateToLocal("gtnl.projector.station.conflict"));
            return lines;
        }
        boolean powered = state != State.DISCONNECTED && state != State.UNPOWERED;
        lines.add(WailaText.getPowerState(state == State.ONLINE, powered, state == State.STARTING));
        if (state == State.ONLINE) {
            lines.add(
                StatCollector
                    .translateToLocalFormatted("gtnl.projector.station.energy", TileEntityProjectorStation.POWER));
            NBTTagCompound tag = StationLoadPacket.query(station);
            if (tag != null) lines.add(
                StatCollector.translateToLocalFormatted(
                    "gtnl.projector.station.load_detail",
                    tag.getInteger("Running"),
                    tag.getInteger("Waiting"),
                    tag.getInteger("Blocked")));
        }
        return lines;
    }

    @Override
    public List<String> getWailaHead(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        return lines;
    }

    @Override
    public List<String> getWailaTail(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        return lines;
    }

    @Override
    public NBTTagCompound getNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x,
        int y, int z) {
        return tag;
    }
}
