package com.science.gtnl.common.machine.hatch;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.common.me.InterfaceNameLocalization;

import appeng.api.util.IInterfaceViewable;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IDataCopyable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.render.TextureFactory;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.IHatchWatcher;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputSlave;
import gregtech.common.tileentities.machines.RecipeCheckReason;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

@IMetaTileEntity.SkipGenerateName
@IMetaTileEntity.SkipGenerateDescription
public class SuperCraftingInputProxy extends MTEHatchInputBus implements IDualInputHatch, IDataCopyable, IHatchWatcher {

    // The saved target survives chunk unloads. Only the live hatch holds a watcher registration.
    private Class<? extends IDualInputHatch> masterType;
    private int masterX, masterY, masterZ;
    private IDualInputHatch master;

    public SuperCraftingInputProxy(int aID, String aName, String aNameRegional) {
        super(
            aID,
            aName,
            aNameRegional,
            6,
            0,
            new String[] { StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.tooltip.0"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.tooltip.1"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.tooltip.2"),
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.tooltip.3") });
        disableSort = true;
    }

    public SuperCraftingInputProxy(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, 0, aDescription, aTextures);
        disableSort = true;
    }

    @Override
    public String getLocalNameKey() {
        if (!hasOwnLocalName()) return super.getLocalNameKey();
        return "gtnl.hatch.super_crafting_input_proxy.name";
    }

    @Override
    public String getLocalName() {
        if (!hasOwnLocalName()) return super.getLocalName();
        return StatCollector.translateToLocal(getLocalNameKey());
    }

    @Override
    public String[] getDescription() {
        return mDescriptionArray;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SuperCraftingInputProxy(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTimer) {
        super.onPostTick(aBaseMetaTileEntity, aTimer);
        if (!aBaseMetaTileEntity.isServerSide() || aTimer % 100 != 0 || masterType == null || linkedMaster() != null)
            return;
        if (aBaseMetaTileEntity.getWorld()
            .blockExists(masterX, masterY, masterZ)) {
            trySetMaster(masterX, masterY, masterZ, masterType);
        }
    }

    @Override
    public void onUnload() {
        disconnect();
        super.onUnload();
    }

    @Override
    public void onRemoval() {
        disconnect();
        super.onRemoval();
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        disconnect();
        boolean isSuper = aNBT.hasKey("masterSuper");
        if (!isSuper && !aNBT.hasKey("craftingMaster")) {
            masterType = null;
            return;
        }
        masterType = isSuper ? SuperCraftingInputHatchME.class : MTEHatchCraftingInputME.class;
        NBTTagCompound target = aNBT.getCompoundTag(isSuper ? "masterSuper" : "craftingMaster");
        masterX = target.getInteger(isSuper ? "xSuper" : "x");
        masterY = target.getInteger(isSuper ? "ySuper" : "y");
        masterZ = target.getInteger(isSuper ? "zSuper" : "z");
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        if (masterType == null) return;
        boolean isSuper = masterType == SuperCraftingInputHatchME.class;
        NBTTagCompound target = new NBTTagCompound();
        target.setInteger(isSuper ? "xSuper" : "x", masterX);
        target.setInteger(isSuper ? "ySuper" : "y", masterY);
        target.setInteger(isSuper ? "zSuper" : "z", masterZ);
        aNBT.setTag(isSuper ? "masterSuper" : "craftingMaster", target);
        aNBT.removeTag(isSuper ? "craftingMaster" : "masterSuper");
    }

    @Override
    public boolean isGivingInformation() {
        return true;
    }

    @Override
    public String[] getInfoData() {
        if (!(linkedMaster() instanceof MTEHatchInputBus hatch)) {
            return new String[] { "gtnl.hatch.super_crafting_input_proxy.unlinked" };
        }
        var ret = new ObjectArrayList<String>();
        ret.add(
            IGregTechDeviceInformation.encode(
                hatch instanceof SuperCraftingInputHatchME ? "gtnl.hatch.super_crafting_input_proxy.master_super"
                    : "gtnl.hatch.super_crafting_input_proxy.crafting_master",
                masterX,
                masterY,
                masterZ));
        ret.addAll(Arrays.asList(hatch.getInfoData()));
        return ret.toArray(new String[0]);
    }

    @Override
    public byte getTierForStructure() {
        return linkedMaster() instanceof MTEHatchInputBus hatch ? hatch.getTierForStructure()
            : super.getTierForStructure();
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false;
    }

    @Override
    public void addWatcher(IHatchWatcher watcher) {
        super.addWatcher(watcher);
        if (watchers.size() == 1 && linkedMaster() != null) master.addWatcher(this);
    }

    @Override
    public void removeWatcher(IHatchWatcher watcher) {
        super.removeWatcher(watcher);
        if (watchers.isEmpty() && master != null) master.removeWatcher(this);
    }

    @Override
    public void scheduleRecipeCheck(RecipeCheckReason reason) {
        for (IHatchWatcher watcher : watchers) {
            watcher.scheduleRecipeCheck(reason);
        }
    }

    @Override
    public Iterator<? extends IDualInputInventory> inventories() {
        IDualInputHatch hatch = linkedMaster();
        return hatch != null ? hatch.inventories() : Collections.emptyIterator();
    }

    @Override
    public Optional<IDualInputInventory> getFirstNonEmptyInventory() {
        IDualInputHatch hatch = linkedMaster();
        return hatch != null ? hatch.getFirstNonEmptyInventory() : Optional.empty();
    }

    @Override
    public boolean supportsFluids() {
        IDualInputHatch hatch = linkedMaster();
        return hatch != null && hatch.supportsFluids();
    }

    @Override
    public ItemStack[] getSharedItems() {
        IDualInputHatch hatch = linkedMaster();
        return hatch != null ? hatch.getSharedItems() : GTValues.emptyItemStackArray;
    }

    @Override
    public ITexture[] getTexturesActive(ITexture aBaseTexture) {
        return getTexturesInactive(aBaseTexture);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture aBaseTexture) {
        return new ITexture[] { aBaseTexture, TextureFactory.of(Textures.BlockIcons.OVERLAY_ME_CRAFTING_INPUT_SLAVE) };
    }

    public SuperCraftingInputHatchME trySetSuperMasterFromCoord(int x, int y, int z) {
        return trySetMaster(x, y, z, SuperCraftingInputHatchME.class);
    }

    public MTEHatchCraftingInputME trySetCraftingMasterFromCoord(int x, int y, int z) {
        return trySetMaster(x, y, z, MTEHatchCraftingInputME.class);
    }

    private <T extends IDualInputHatch> T trySetMaster(int x, int y, int z, Class<T> type) {
        TileEntity tile = getBaseMetaTileEntity().getWorld()
            .getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity gt) || !type.isInstance(gt.getMetaTileEntity())) return null;
        T target = type.cast(gt.getMetaTileEntity());
        if (target == master) return target;

        disconnect();
        masterType = type;
        masterX = x;
        masterY = y;
        masterZ = z;
        master = target;
        if (!watchers.isEmpty()) {
            master.addWatcher(this);
            notifyWatchers();
        }
        return target;
    }

    private boolean tryLinkDataStick(EntityPlayer aPlayer) {
        ItemStack dataStick = aPlayer.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(dataStick, false, true)) return false;

        if (dataStick.stackTagCompound != null) {
            if ("SuperCraftingInputBuffer".equals(dataStick.stackTagCompound.getString("typeSuper"))) {
                NBTTagCompound nbt = dataStick.stackTagCompound;
                boolean success = trySetSuperMasterFromCoord(
                    nbt.getInteger("xSuper"),
                    nbt.getInteger("ySuper"),
                    nbt.getInteger("zSuper")) != null;
                aPlayer.addChatMessage(
                    new ChatComponentTranslation(
                        success ? "gtnl.hatch.super_crafting_input_proxy.bind_success"
                            : "gtnl.hatch.super_crafting_input_proxy.bind_failed"));
                return true;
            }
            if ("CraftingInputBuffer".equals(dataStick.stackTagCompound.getString("type"))) {
                NBTTagCompound nbt = dataStick.stackTagCompound;
                boolean success = trySetCraftingMasterFromCoord(
                    nbt.getInteger("x"),
                    nbt.getInteger("y"),
                    nbt.getInteger("z")) != null;
                aPlayer.addChatMessage(
                    new ChatComponentTranslation(
                        success ? "gtnl.hatch.super_crafting_input_proxy.bind_success"
                            : "gtnl.hatch.super_crafting_input_proxy.bind_failed"));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity aBaseMetaTileEntity, EntityPlayer aPlayer) {
        if (!(aPlayer instanceof EntityPlayerMP)) return false;
        if (tryLinkDataStick(aPlayer)) return true;

        return linkedMaster() instanceof MTEHatchInputBus hatch
            && hatch.onRightclick(hatch.getBaseMetaTileEntity(), aPlayer);
    }

    @Override
    public String getCopiedDataIdentifier(EntityPlayer player) {
        return MTEHatchCraftingInputSlave.COPIED_DATA_IDENTIFIER;
    }

    @Override
    public boolean pasteCopiedData(EntityPlayer player, NBTTagCompound nbt) {
        if (nbt == null || !nbt.hasKey("dataType") || !nbt.hasKey("dataPayload")) {
            return false;
        }

        String type = nbt.getString("dataType");
        NBTTagCompound data = nbt.getCompoundTag("dataPayload");

        return switch (type) {
            case "SUPER" -> trySetSuperMasterFromCoord(data.getInteger("x"), data.getInteger("y"), data.getInteger("z"))
                != null;
            case "CRAFTING" -> trySetCraftingMasterFromCoord(
                data.getInteger("x"),
                data.getInteger("y"),
                data.getInteger("z")) != null;
            default -> false;
        };
    }

    @Override
    public NBTTagCompound getCopiedData(EntityPlayer player) {
        NBTTagCompound tag = new NBTTagCompound();

        if (masterType != null) {
            tag.setString("dataType", masterType == SuperCraftingInputHatchME.class ? "SUPER" : "CRAFTING");
            NBTTagCompound data = new NBTTagCompound();
            data.setInteger("x", masterX);
            data.setInteger("y", masterY);
            data.setInteger("z", masterZ);
            tag.setTag("dataPayload", data);
        }
        return tag;
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        NBTTagCompound tag = accessor.getNBTData();

        boolean superLinked = tag.getBoolean("superLinked");
        boolean craftingLinked = tag.getBoolean("craftingLinked");
        currenttip.add(
            (superLinked || craftingLinked)
                ? StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.waila.connected")
                : StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.waila.unlinked"));

        if (superLinked) {
            currenttip.add(
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.waila.connected_to") + " "
                    + tag.getInteger("superMasterX")
                    + ", "
                    + tag.getInteger("superMasterY")
                    + ", "
                    + tag.getInteger("superMasterZ"));
        }
        if (craftingLinked) {
            currenttip.add(
                StatCollector.translateToLocal("gtnl.hatch.super_crafting_input_proxy.waila.connected_to") + " "
                    + tag.getInteger("craftingMasterX")
                    + ", "
                    + tag.getInteger("craftingMasterY")
                    + ", "
                    + tag.getInteger("craftingMasterZ"));
        }

        gtnl$addMasterName(currenttip, tag, "superMaster");
        gtnl$addMasterName(currenttip, tag, "craftingMaster");

        super.getWailaBody(itemStack, currenttip, accessor, config);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        IDualInputHatch hatch = linkedMaster();
        tag.setBoolean("superLinked", hatch instanceof SuperCraftingInputHatchME);
        tag.setBoolean("craftingLinked", hatch instanceof MTEHatchCraftingInputME);
        if (hatch instanceof IInterfaceViewable viewable) {
            String key = hatch instanceof SuperCraftingInputHatchME ? "superMaster" : "craftingMaster";
            tag.setInteger(key + "X", masterX);
            tag.setInteger(key + "Y", masterY);
            tag.setInteger(key + "Z", masterZ);
            gtnl$writeMasterName(tag, key, viewable);
        }

        super.getWailaNBTData(player, tile, tag, world, x, y, z);
    }

    private static void gtnl$writeMasterName(NBTTagCompound tag, String key, IInterfaceViewable master) {
        InterfaceNameLocalization
            .writeName(tag, key, master.getRawName(), master.getNameSuffix(), master.getDisplayRep());
    }

    private static void gtnl$addMasterName(List<String> currenttip, NBTTagCompound tag, String key) {
        String name = InterfaceNameLocalization.localizeName(tag, key);
        if (!name.isEmpty()) currenttip.add(EnumChatFormatting.GOLD + name + EnumChatFormatting.RESET);
    }

    @Override
    public List<ItemStack> getItemsForHoloGlasses() {
        IDualInputHatch hatch = linkedMaster();
        return hatch != null ? hatch.getItemsForHoloGlasses() : null;
    }

    public SuperCraftingInputHatchME getMasterSuper() {
        return linkedMaster() instanceof SuperCraftingInputHatchME hatch ? hatch : null;
    }

    public MTEHatchCraftingInputME getCraftingMaster() {
        return linkedMaster() instanceof MTEHatchCraftingInputME hatch ? hatch : null;
    }

    private IDualInputHatch linkedMaster() {
        if (master instanceof MetaTileEntity hatch && !hatch.isValid()) disconnect();
        return master;
    }

    private void disconnect() {
        if (master != null && !watchers.isEmpty()) master.removeWatcher(this);
        master = null;
    }
}
