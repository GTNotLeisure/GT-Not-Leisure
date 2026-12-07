package com.science.gtnl.common.machine.hatch;

import java.util.Arrays;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.utils.enums.BlockIcons;

import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtil;
import gtnhlanth.common.beamline.BeamLinePacket;
import gtnhlanth.common.hatch.MTEHatchInputBeamline;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class WirelessBeamlineInputHatch extends MTEHatchInputBeamline {

    private UUID endpointId = UUID.randomUUID();
    private @Nullable Endpoint source;

    public WirelessBeamlineInputHatch(int id, String name, String regionalName, int tier) {
        super(id, name, regionalName, tier);
    }

    public WirelessBeamlineInputHatch(String name, int tier, String[] description, ITexture[][][] textures) {
        super(name, tier, description, textures);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.hatch.wireless_beamline.input.name";
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new WirelessBeamlineInputHatch(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.input.tooltip.0"),
            StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.input.tooltip.1"),
            StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.input.tooltip.2") };
    }

    @Override
    public ITexture[] getTexturesActive(ITexture base) {
        ITexture[] textures = Arrays.copyOf(super.getTexturesActive(base), 4);
        textures[3] = TextureFactory.of(BlockIcons.OVERLAY_WIRELESS_BEAMLINE);
        return textures;
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture base) {
        ITexture[] textures = Arrays.copyOf(super.getTexturesInactive(base), 4);
        textures[3] = TextureFactory.of(BlockIcons.OVERLAY_WIRELESS_BEAMLINE);
        return textures;
    }

    @Override
    public boolean canConnect(ForgeDirection side) {
        return false;
    }

    @Override
    public boolean isInputFacing(ForgeDirection side) {
        return false;
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity tile, EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return true;
        ItemStack stick = player.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(stick, false, true) || stick.stackTagCompound == null) return true;
        NBTTagCompound tag = stick.stackTagCompound;
        if (!WirelessBeamlineOutputHatch.DATA_STICK_TYPE.equals(tag.getString("type"))) return true;
        Endpoint endpoint = Endpoint.readFromNBT(tag.getCompoundTag("endpoint"));
        IMetaTileEntity target = endpoint == null ? null : endpoint.resolve();
        boolean linked = target instanceof WirelessBeamlineOutputHatch output && endpoint.equals(output.getEndpoint())
            && output.isAccessAllowed(player)
            && linkFrom(output);
        player.addChatMessage(
            new ChatComponentTranslation(
                linked ? "gtnl.hatch.wireless_beamline.link_established" : "gtnl.hatch.wireless_beamline.link_failed"));
        return true;
    }

    public Endpoint getEndpoint() {
        return Endpoint.of(getBaseMetaTileEntity(), endpointId);
    }

    public boolean isLinkedFrom(Endpoint endpoint) {
        return endpoint.equals(source);
    }

    @Override
    public void setContents(BeamLinePacket packet) {
        if (packet == null) super.setContents(null);
    }

    public boolean receive(Endpoint sender, BeamLinePacket packet) {
        if (!isLinkedFrom(sender)) return false;
        super.setContents(
            new BeamLinePacket(
                packet.getContent()
                    .copy()));
        markDirty();
        return true;
    }

    public boolean linkFrom(WirelessBeamlineOutputHatch output) {
        if (!isValid() || !output.isValid()) return false;
        IMetaTileEntity previous = source == null ? null : source.resolve();
        if (previous instanceof WirelessBeamlineOutputHatch oldOutput && source.equals(oldOutput.getEndpoint())) {
            oldOutput.disconnect(getEndpoint());
        }
        output.linkTarget(this);
        source = output.getEndpoint();
        setContents(null);
        markDirty();
        return true;
    }

    public void disconnect(Endpoint expectedSource) {
        if (!expectedSource.equals(source)) return;
        source = null;
        setContents(null);
        markDirty();
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.removeTag("eDATA");
        tag.setString("wirelessBeamlineId", endpointId.toString());
        if (source != null) tag.setTag("wirelessBeamlineSource", source.writeToNBT());
        else tag.removeTag("wirelessBeamlineSource");
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        dataPacket = null;
        UUID savedId = Endpoint.readId(tag.getString("wirelessBeamlineId"));
        if (savedId != null) endpointId = savedId;
        source = Endpoint.readFromNBT(tag.getCompoundTag("wirelessBeamlineSource"));
    }

    @Override
    public String[] getInfoData() {
        String[] info = super.getInfoData();
        if (source == null) return info;
        String[] linked = Arrays.copyOf(info, info.length + 1);
        linked[info.length] = StatCollector.translateToLocalFormatted(
            "gtnl.hatch.wireless_beamline.input.info.linked_output",
            source.dimension(),
            source.x(),
            source.y(),
            source.z());
        return linked;
    }

    public record Endpoint(int dimension, int x, int y, int z, UUID id) {

        public static Endpoint of(IGregTechTileEntity tile, UUID id) {
            return new Endpoint(
                tile.getWorld().provider.dimensionId,
                tile.getXCoord(),
                tile.getYCoord(),
                tile.getZCoord(),
                id);
        }

        public @Nullable IMetaTileEntity resolve() {
            World world = DimensionManager.getWorld(dimension);
            if (world == null) return null;
            TileEntity tile = GTUtil.getTileEntity(world, x, y, z, false);
            return tile instanceof IGregTechTileEntity base && !base.isDead() ? base.getMetaTileEntity() : null;
        }

        public NBTTagCompound writeToNBT() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("dimension", dimension);
            tag.setInteger("x", x);
            tag.setInteger("y", y);
            tag.setInteger("z", z);
            tag.setString("id", id.toString());
            return tag;
        }

        public static @Nullable Endpoint readFromNBT(NBTTagCompound tag) {
            UUID id = readId(tag.getString("id"));
            if (id == null || !tag.hasKey("dimension") || !tag.hasKey("x") || !tag.hasKey("y") || !tag.hasKey("z"))
                return null;
            return new Endpoint(
                tag.getInteger("dimension"),
                tag.getInteger("x"),
                tag.getInteger("y"),
                tag.getInteger("z"),
                id);
        }

        public static @Nullable UUID readId(String value) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }
}
