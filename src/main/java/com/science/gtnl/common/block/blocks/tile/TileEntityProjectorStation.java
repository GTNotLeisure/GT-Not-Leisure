package com.science.gtnl.common.block.blocks.tile;

import java.util.EnumSet;

import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.loader.BlockLoader;
import com.science.gtnl.utils.enums.GTNLItemList;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.events.MENetworkBootingStatusChange;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.util.AECableType;
import appeng.me.helpers.AENetworkProxy;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkTile;
import io.netty.buffer.ByteBuf;

public class TileEntityProjectorStation extends AENetworkTile {

    public enum State {
        OFFLINE,
        UNPOWERED,
        NO_CHANNEL,
        STARTING,
        ONLINE
    }

    private static final State[] STATES = State.values();
    private volatile State state = State.OFFLINE;

    @Override
    public AENetworkProxy createProxy() {
        AENetworkProxy proxy = new AENetworkProxy(this, "proxy", GTNLItemList.ProjectorStation.get(1), true);
        proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
        proxy.setValidSides(EnumSet.noneOf(ForgeDirection.class));
        proxy.setIdlePowerUsage(1024);
        return proxy;
    }

    @Override
    public boolean canBeRotated() {
        return false;
    }

    @Override
    public void onReady() {
        if (worldObj.isRemote) {
            super.onReady();
            return;
        }
        verifyStructure();
    }

    @TileEvent(TileEventType.TICK)
    public void checkStructure() {
        // Spread the fallback checks for edits that bypass Block.breakBlock across two seconds.
        if (!worldObj.isRemote && (worldObj.getTotalWorldTime() + xCoord * 7L + yCoord + zCoord * 13L) % 40 == 0)
            verifyStructure();
    }

    private void verifyStructure() {
        if (isInvalid() || worldObj.getTileEntity(xCoord, yCoord, zCoord) != this) return;
        BlockProjectorStation station = BlockLoader.projectorStation;
        ForgeDirection port = BlockProjectorStation.socket(getBlockMetadata());
        if (port == ForgeDirection.UNKNOWN
            || !station.verifyStructure(worldObj, xCoord - port.offsetX, yCoord, zCoord - port.offsetZ, port)) {
            if (port == ForgeDirection.UNKNOWN || worldObj.getBlock(xCoord, yCoord, zCoord) != station) {
                if (!isInvalid()) worldObj.removeTileEntity(xCoord, yCoord, zCoord);
            } else if (getProxy().isReady()) {
                getProxy().invalidate();
                state = State.OFFLINE;
                markForUpdate();
            }
            return;
        }
        if (!getProxy().isReady()) {
            getProxy().setValidSides(EnumSet.of(port));
            super.onReady();
            refresh();
        }
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection side) {
        return side == BlockProjectorStation.socket(getBlockMetadata()) ? AECableType.SMART : AECableType.NONE;
    }

    public State state() {
        return state;
    }

    private static State networkState(IGridNode node) {
        if (node == null || node.getConnections()
            .isEmpty()) return State.OFFLINE;
        IGrid grid = node.getGrid();
        if (grid == null) return State.OFFLINE;
        IPathingGrid path = grid.getCache(IPathingGrid.class);
        if (path.isNetworkBooting()) return State.STARTING;
        IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
        if (!energy.isNetworkPowered()) return State.UNPOWERED;
        return node.meetsChannelRequirements() ? State.ONLINE : State.NO_CHANNEL;
    }

    private void refresh() {
        if (worldObj == null || worldObj.isRemote || !getProxy().isReady()) return;
        State next = networkState(getProxy().getNode());
        if (next == state) return;
        state = next;
        markForUpdate();
    }

    @Override
    public void gridChanged() {
        refresh();
    }

    @MENetworkEventSubscribe
    public void powerChanged(MENetworkPowerStatusChange event) {
        refresh();
    }

    @MENetworkEventSubscribe
    public void bootChanged(MENetworkBootingStatusChange event) {
        refresh();
    }

    @MENetworkEventSubscribe
    public void channelsChanged(MENetworkChannelsChanged event) {
        refresh();
    }

    @TileEvent(TileEventType.NETWORK_WRITE)
    public void writeState(ByteBuf data) {
        data.writeByte(state.ordinal());
    }

    @TileEvent(TileEventType.NETWORK_READ)
    public boolean readState(ByteBuf data) {
        State previous = state;
        state = STATES[data.readUnsignedByte()];
        return (previous == State.ONLINE) != (state == State.ONLINE);
    }
}
