package com.science.gtnl.common.machine.hatch;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.Nullable;

import com.science.gtnl.common.machine.hatch.WirelessBeamlineInputHatch.Endpoint;
import com.science.gtnl.utils.enums.BlockIcons;

import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.render.TextureFactory;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEBeamMultiBase.FundamentalForce;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEHatchAdvancedOutputBeamline;
import gtnhlanth.common.beamline.BeamLinePacket;
import gtnhlanth.common.beamline.IConnectsToBeamline;
import gtnhlanth.common.beamline.Particle;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class WirelessBeamlineOutputHatch extends MTEHatchAdvancedOutputBeamline {

    public static final String DATA_STICK_TYPE = "gtnlWirelessBeamlineOutput";

    private UUID endpointId = UUID.randomUUID();
    private @Nullable Endpoint target;

    public WirelessBeamlineOutputHatch(int id, String name, String regionalName, int tier) {
        super(id, name, regionalName, tier);
        super.setInitialParticleList(Arrays.asList(Particle.VALUES), FundamentalForce.All);
    }

    public WirelessBeamlineOutputHatch(String name, int tier, String[] description, ITexture[][][] textures) {
        super(name, tier, description, textures);
        super.setInitialParticleList(Arrays.asList(Particle.VALUES), FundamentalForce.All);
    }

    @Override
    public void setInitialParticleList(List<Particle> particles, FundamentalForce force) {
        super.setInitialParticleList(particles, FundamentalForce.All);
    }

    @Override
    public String getLocalNameKey() {
        return "gtnl.hatch.wireless_beamline.output.name";
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new WirelessBeamlineOutputHatch(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.output.tooltip.0"),
            StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.output.tooltip.1"),
            StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.output.tooltip.2") };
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
    public boolean isOutputFacing(ForgeDirection side) {
        return false;
    }

    @Override
    public IConnectsToBeamline getNext(IConnectsToBeamline source) {
        return null;
    }

    @Override
    public void onLeftclick(IGregTechTileEntity tile, EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return;
        ItemStack stick = player.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(stick, false, true)) return;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("type", DATA_STICK_TYPE);
        tag.setTag("endpoint", getEndpoint().writeToNBT());
        stick.stackTagCompound = tag;
        stick.setStackDisplayName(StatCollector.translateToLocal("gtnl.hatch.wireless_beamline.data_stick"));
        player.addChatMessage(new ChatComponentTranslation("GT5U.machines.output_bus.saved"));
    }

    public Endpoint getEndpoint() {
        return Endpoint.of(getBaseMetaTileEntity(), endpointId);
    }

    public void linkTarget(WirelessBeamlineInputHatch input) {
        IMetaTileEntity previous = target == null ? null : target.resolve();
        if (previous instanceof WirelessBeamlineInputHatch oldInput && target.equals(oldInput.getEndpoint())) {
            oldInput.disconnect(getEndpoint());
        }
        target = input.getEndpoint();
        dataPacket = null;
        markDirty();
    }

    public void disconnect(Endpoint expectedTarget) {
        if (!expectedTarget.equals(target)) return;
        target = null;
        dataPacket = null;
        markDirty();
    }

    @Override
    public void moveAround(IGregTechTileEntity tile) {
        BeamLinePacket packet = dataPacket;
        dataPacket = null;
        IMetaTileEntity endpoint = target == null || packet == null ? null : target.resolve();
        if (endpoint instanceof WirelessBeamlineInputHatch input && target.equals(input.getEndpoint())
            && input.isLinkedFrom(getEndpoint())) {
            input.receive(getEndpoint(), packet);
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.removeTag("eDATA");
        tag.setString("wirelessBeamlineId", endpointId.toString());
        if (target != null) tag.setTag("wirelessBeamlineTarget", target.writeToNBT());
        else tag.removeTag("wirelessBeamlineTarget");
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        NBTTagCompound filterData = (NBTTagCompound) tag.copy();
        filterData.setString("force", FundamentalForce.All.name());
        acceptedInputMap.clear();
        super.loadNBTData(filterData);
        dataPacket = null;
        UUID savedId = Endpoint.readId(tag.getString("wirelessBeamlineId"));
        if (savedId != null) endpointId = savedId;
        target = Endpoint.readFromNBT(tag.getCompoundTag("wirelessBeamlineTarget"));
    }

    @Override
    public String[] getInfoData() {
        String[] info = super.getInfoData();
        if (target == null) return info;
        String[] linked = Arrays.copyOf(info, info.length + 1);
        linked[info.length] = StatCollector.translateToLocalFormatted(
            "gtnl.hatch.wireless_beamline.output.info.linked_input",
            target.dimension(),
            target.x(),
            target.y(),
            target.z());
        return linked;
    }
}
