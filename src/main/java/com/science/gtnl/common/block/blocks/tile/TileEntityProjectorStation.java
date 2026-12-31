package com.science.gtnl.common.block.blocks.tile;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.api.IGuiHolder;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.client.projector.ProjectorStationGui;
import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.common.gui.ScreenThemes;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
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
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

public class TileEntityProjectorStation extends AENetworkTile implements IGuiHolder<PosGuiData> {

    public enum State {
        DISCONNECTED,
        UNPOWERED,
        NO_CHANNEL,
        STARTING,
        ONLINE,
        CONFLICT
    }

    public static final int POWER = 1024;
    private static final State[] STATES = State.values();
    private volatile State state = State.DISCONNECTED;

    private long stationId = ThreadLocalRandom.current()
        .nextLong(1, Long.MAX_VALUE);

    public long stationId() {
        return stationId;
    }

    @TileEvent(TileEventType.WORLD_NBT_READ)
    public void readStationId(NBTTagCompound tag) {
        if (tag.hasKey("StationId")) stationId = tag.getLong("StationId");
    }

    @TileEvent(TileEventType.WORLD_NBT_WRITE)
    public void writeStationId(NBTTagCompound tag) {
        tag.setLong("StationId", stationId);
    }

    public boolean canUse(EntityPlayer player) {
        if (isInvalid() || !player.isEntityAlive()
            || player.worldObj != worldObj
            || !worldObj.blockExists(xCoord, yCoord, zCoord)
            || worldObj.getBlock(xCoord, yCoord, zCoord) != BlockLoader.projectorStation
            || worldObj.getTileEntity(xCoord, yCoord, zCoord) != this) return false;
        ForgeDirection port = BlockProjectorStation.socket(getBlockMetadata());
        int x = xCoord - port.offsetX, z = zCoord - port.offsetZ;
        return port != ForgeDirection.UNKNOWN && player.getDistanceSq(x + 0.5, yCoord + 1.5, z + 0.5) <= 64
            && worldObj.checkChunksExist(x - 1, yCoord, z - 1, x + 1, yCoord + 2, z + 1);
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings settings) {
        settings.canInteractWith(player -> player == data.getPlayer() && canUse(player));
        ProjectorStationSync sync = new ProjectorStationSync(this);
        syncManager.syncValue("stationSnapshot", 0, sync);
        return syncManager.isClient() ? createPanel(sync) : new ModularPanel("projector_station").size(480, 303);
    }

    @SideOnly(Side.CLIENT)
    private ModularPanel createPanel(ProjectorStationSync sync) {
        return new ProjectorStationGui(sync);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public ModularScreen createScreen(PosGuiData data, ModularPanel panel) {
        return new ModularScreen(ScienceNotLeisure.MODID, panel).useTheme(ScreenThemes.projector());
    }

    @Override
    public AENetworkProxy createProxy() {
        AENetworkProxy proxy = new AENetworkProxy(this, "proxy", GTNLItemList.ProjectorStation.get(1), true);
        proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
        proxy.setValidSides(EnumSet.noneOf(ForgeDirection.class));
        proxy.setIdlePowerUsage(POWER);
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
                state = State.DISCONNECTED;
                markForUpdate();
            }
            return;
        }
        if (!getProxy().isReady()) {
            getProxy().setValidSides(EnumSet.of(port));
            super.onReady();
        }
        refresh();
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection side) {
        return side == BlockProjectorStation.socket(getBlockMetadata()) ? AECableType.SMART : AECableType.NONE;
    }

    public State state() {
        // Grid membership can change before AE sends the next channel or boot event.
        if (worldObj == null || worldObj.isRemote) return state;
        return getProxy().isReady() ? networkState(getProxy().getNode()) : State.DISCONNECTED;
    }

    private static State networkState(IGridNode node) {
        if (node == null || node.getConnections()
            .isEmpty()) return State.DISCONNECTED;
        IGrid grid = node.getGrid();
        if (grid == null) return State.DISCONNECTED;
        if (grid.getMachines(TileEntityProjectorStation.class)
            .size() > 1) return State.CONFLICT;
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
