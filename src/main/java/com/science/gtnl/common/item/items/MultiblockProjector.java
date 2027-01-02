package com.science.gtnl.common.item.items;

import static net.minecraft.util.EnumChatFormatting.AQUA;
import static net.minecraft.util.EnumChatFormatting.GRAY;
import static net.minecraft.util.EnumChatFormatting.GREEN;
import static net.minecraft.util.EnumChatFormatting.YELLOW;

import java.util.List;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.cleanroommc.modularui.api.IGuiHolder;
import com.cleanroommc.modularui.factory.PlayerInventoryGuiData;
import com.cleanroommc.modularui.factory.inventory.InventoryTypes;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.science.gtnl.client.projector.ProjectorClient;
import com.science.gtnl.client.projector.ProjectorGui;
import com.science.gtnl.client.projector.ProjectorHud;
import com.science.gtnl.client.projector.ProjectorInput;
import com.science.gtnl.client.projector.ProjectorWidgets;
import com.science.gtnl.common.gui.modularui.ProjectorStationSync;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;

import appeng.api.features.ILocatable;
import appeng.api.features.INetworkEncodable;
import appeng.api.implementations.tiles.IWirelessAccessPoint;
import baubles.api.BaubleType;
import baubles.api.expanded.BaubleExpandedSlots;
import baubles.api.expanded.IBaubleExpanded;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class MultiblockProjector extends Item
    implements IBaubleExpanded, IGuiHolder<PlayerInventoryGuiData>, INetworkEncodable {

    public static final String LANG = "item.gtnl.multiblock_projector.";
    public static final String ENCRYPTION_KEY = "encryptionKey";
    public static final String ENCRYPTION_NAME = "encryptionName";
    public static final int GUI_WIDTH = 480, GUI_HEIGHT = 303;

    public MultiblockProjector() {
        setMaxStackSize(1);
    }

    @Override
    public ModularPanel buildUI(PlayerInventoryGuiData data, PanelSyncManager syncManager, UISettings settings) {
        int index = data.getSlotIndex();
        int location = data.getInventoryType() == InventoryTypes.BAUBLES ? -index - 1 : index + 1;
        ProjectorStationSync remote = new ProjectorStationSync(location);
        syncManager.syncValue("remoteStation", 0, remote);
        return syncManager.isClient() ? createPanel(data, remote)
            : new ModularPanel("multiblock_projector").size(GUI_WIDTH, GUI_HEIGHT);
    }

    @SideOnly(Side.CLIENT)
    private ModularPanel createPanel(PlayerInventoryGuiData data, ProjectorStationSync remote) {
        return new ProjectorGui(data, remote);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public ModularScreen createScreen(PlayerInventoryGuiData data, ModularPanel panel) {
        return ((ProjectorGui) panel).screen();
    }

    @Override
    public BaubleType getBaubleType(ItemStack stack) {
        return BaubleType.RING;
    }

    @Override
    public String[] getBaubleTypes(ItemStack stack) {
        return new String[] { BaubleExpandedSlots.universalType };
    }

    @Override
    public void onWornTick(ItemStack stack, EntityLivingBase player) {}

    @Override
    public void onEquipped(ItemStack stack, EntityLivingBase player) {}

    @Override
    public void onUnequipped(ItemStack stack, EntityLivingBase player) {}

    @Override
    public boolean canEquip(ItemStack stack, EntityLivingBase player) {
        return true;
    }

    @Override
    public boolean canUnequip(ItemStack stack, EntityLivingBase player) {
        return true;
    }

    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // Let AE handle the access point click and write its own serial on the server.
        if (!world.isRemote || wirelessClick(player, world, x, y, z)) return false;
        clientClick(player);
        return true;
    }

    private static boolean wirelessClick(EntityPlayer player, World world, int x, int y, int z) {
        return !player.isSneaking() && world.getTileEntity(x, y, z) instanceof IWirelessAccessPoint point
            && point instanceof ILocatable;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // AE only consumes the click on the server. Suppress the client's air-use fallback.
        return world.isRemote && wirelessClick(player, world, x, y, z);
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote) clientClick(player);
        return stack;
    }

    @SideOnly(Side.CLIENT)
    private static void clientClick(EntityPlayer player) {
        ProjectorClient.rightClick(player.isSneaking());
    }

    @Override
    public String getEncryptionKey(ItemStack item) {
        if (item == null || !item.hasTagCompound()) return null;
        String key = item.getTagCompound()
            .getString(ENCRYPTION_KEY);
        return key.isEmpty() ? null : key;
    }

    @Override
    public void setEncryptionKey(ItemStack item, String encKey, String name) {
        if (item == null) return;
        NBTTagCompound tag = item.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            item.setTagCompound(tag);
        }
        if (encKey == null || encKey.isEmpty()) {
            tag.removeTag(ENCRYPTION_KEY);
            tag.removeTag(ENCRYPTION_NAME);
        } else {
            tag.setString(ENCRYPTION_KEY, encKey);
            if (name != null && !name.isEmpty()) tag.setString(ENCRYPTION_NAME, name);
            else tag.removeTag(ENCRYPTION_NAME);
        }
    }

    public static Long parseEncryptionKey(ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()) return null;
        String key = stack.getTagCompound()
            .getString(ENCRYPTION_KEY);
        if (key.isEmpty()) return null;
        try {
            return Long.parseLong(key);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean hasNetwork(ItemStack stack) {
        return parseEncryptionKey(stack) != null;
    }

    public static String networkName(ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()) return "";
        return stack.getTagCompound()
            .getString(ENCRYPTION_NAME);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean advanced) {
        ProjectorPlan plan = ProjectorPlan.read(stack);
        if (plan.hasMachine()) {
            ItemStack machine = ProjectorMachines.stackOf(plan.machine);
            tooltip.add(
                AQUA + StatCollector.translateToLocalFormatted(
                    LANG + "machine",
                    machine == null ? "?" : machine.getDisplayName(),
                    ProjectorWidgets.enumLabel(LANG + "state.", plan.state)));
        } else {
            tooltip.add(GRAY + StatCollector.translateToLocal(LANG + "no_machine"));
        }
        if (hasNetwork(stack)) {
            String name = networkName(stack);
            tooltip.add(
                GREEN + (name.isEmpty() ? StatCollector.translateToLocal(LANG + "ae_linked")
                    : StatCollector.translateToLocalFormatted(LANG + "ae_linked_named", name)));
        } else {
            tooltip.add(GRAY + StatCollector.translateToLocal(LANG + "ae_unlinked"));
        }
        tooltip.add(GRAY + StatCollector.translateToLocal(LANG + "bauble_hint"));
        if (GuiScreen.isShiftKeyDown()) {
            for (int line = 0; line < 10; line++) {
                String key = LANG + "tooltip." + line;
                tooltip.add(
                    GRAY + (line == 4 ? StatCollector.translateToLocalFormatted(
                        key,
                        ProjectorInput.rotateKey(),
                        ProjectorInput.displayKey(),
                        ProjectorHud.keyHint()) : StatCollector.translateToLocal(key)));
            }
        } else {
            tooltip.add(YELLOW + StatCollector.translateToLocal(LANG + "more_hint"));
        }
    }
}
