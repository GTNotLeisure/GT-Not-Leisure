package com.reavaritia.common.items;

import static com.reavaritia.ReAvaritia.RESOURCE_ROOT_ID;

import java.util.List;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.reavaritia.client.ReAvaCreativeTabs;
import com.reavaritia.common.ItemLoader;
import com.reavaritia.utils.enums.ReAvaItemList;
import com.reavaritia.utils.item.ItemStackWrapper;
import com.reavaritia.utils.item.ToolHelper;

import codechicken.lib.math.MathHelper;
import cpw.mods.fml.common.Optional;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import fox.spiteful.avaritia.items.ItemMatterCluster;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntMaps;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class MatterCluster extends ItemMatterCluster {

    public static final String MAINTAG = "clusteritems";
    public static final String LISTTAG = "items";
    public static final String ITEMTAG = "item";
    public static final String COUNTTAG = "count";
    public static final String MAINCOUNTTAG = "total";

    public static final int CAPACITY = 64 * 1024;

    public IIcon iconFull;
    public IIcon cosmicIcon;
    public IIcon cosmicIconFull;

    public MatterCluster() {
        this.setMaxStackSize(1);
        this.setUnlocalizedName("reavaritia.matter_cluster");
        this.setTextureName(RESOURCE_ROOT_ID + ":matter_cluster");
        setCreativeTab(CreativeTabs.tabTools);
        setCreativeTab(ReAvaCreativeTabs.ReAvaritia);
        ReAvaItemList.MatterCluster.set(new ItemStack(this, 1));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister ir) {
        super.registerIcons(ir);

        this.cosmicIcon = ir.registerIcon(RESOURCE_ROOT_ID + ":matter_cluster_mask");

        this.iconFull = ir.registerIcon(RESOURCE_ROOT_ID + ":matter_cluster_full");
        this.cosmicIconFull = ir.registerIcon(RESOURCE_ROOT_ID + ":matter_cluster_full_mask");
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltip, boolean debug) {
        tooltip.add(StatCollector.translateToLocal("reavaritia.item.matter_cluster.tooltip.00"));
        if (!stack.hasTagCompound() || !stack.getTagCompound()
            .hasKey(MAINTAG)) {
            return;
        }
        NBTTagCompound clustertag = stack.getTagCompound()
            .getCompoundTag(MAINTAG);

        int size = clustertag.getInteger(MAINCOUNTTAG);
        int capacity = size > CAPACITY ? MAX_SUPER_CRITICAL_CAPACITY : CAPACITY;
        tooltip.add(
            size + "/" + capacity + " " + StatCollector.translateToLocal("reavaritia.item.matter_cluster.counter"));
        tooltip.add("");

        if (GuiScreen.isShiftKeyDown()) {
            NBTTagList list = clustertag.getTagList(LISTTAG, 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound tag = list.getCompoundTagAt(i);
                ItemStack countstack = ItemStack.loadItemStackFromNBT(tag.getCompoundTag(ITEMTAG));
                int count = tag.getInteger(COUNTTAG);
                if (countstack != null) {
                    tooltip.add(
                        countstack.getItem()
                            .getRarity(countstack).rarityColor + countstack.getDisplayName()
                            + EnumChatFormatting.GRAY
                            + " x "
                            + count);
                } else {
                    tooltip.add(EnumChatFormatting.RED + "DELETED" + EnumChatFormatting.GRAY + " x " + count);
                }
            }
        } else {
            tooltip.add(StatCollector.translateToLocal("reavaritia.item.matter_cluster.tooltip.01"));
        }
    }

    public static ObjectArrayList<ItemStack> makeReAvaritiaClusters(List<ItemStack> input) {
        Object2IntOpenHashMap<ItemStackWrapper> items = ToolHelper.collateMatterCluster(input);
        return makeReAvaritiaClusters(items);
    }

    public static ObjectArrayList<ItemStack> makeReAvaritiaClusters(Object2IntOpenHashMap<ItemStackWrapper> items) {
        return makeReAvaritiaClusters((Object2IntMap<ItemStackWrapper>) items);
    }

    public static ObjectArrayList<ItemStack> makeReAvaritiaClusters(Object2IntMap<ItemStackWrapper> items) {
        ObjectArrayList<ItemStack> clusters = new ObjectArrayList<>();
        NBTTagList entries = new NBTTagList();
        int total = 0;
        for (var entry : Object2IntMaps.fastIterable(items)) {
            ItemStackWrapper key = entry.getKey();
            if (key == null || key.stack() == null) continue;
            int remaining = entry.getIntValue();
            while (remaining > 0) {
                int count = Math.min(CAPACITY - total, remaining);
                appendEntry(entries, key.stack(), count);
                total += count;
                remaining -= count;
                if (total == CAPACITY) {
                    clusters.add(createCluster(entries, total));
                    entries = new NBTTagList();
                    total = 0;
                }
            }
        }
        if (total > 0) clusters.add(createCluster(entries, total));
        return clusters;
    }

    private static ItemStack createCluster(NBTTagList entries, int total) {
        ItemStack cluster = new ItemStack(ItemLoader.MatterCluster);
        writeCluster(cluster, entries, total);
        return cluster;
    }

    public static ItemStack makeReAvaritiaCluster(Object2IntOpenHashMap<ItemStackWrapper> input) {
        ItemStack cluster = new ItemStack(ItemLoader.MatterCluster);
        int total = 0;
        var counts = input.values()
            .iterator();
        while (counts.hasNext()) total += counts.nextInt();
        setReAvaritiaClusterData(cluster, input, total);
        return cluster;
    }

    public static Object2IntOpenHashMap<ItemStackWrapper> getReAvaritiaClusterData(ItemStack cluster) {
        if (!cluster.hasTagCompound() || !cluster.getTagCompound()
            .hasKey(MAINTAG)) {
            return new Object2IntOpenHashMap<>();
        }
        NBTTagCompound tag = cluster.getTagCompound()
            .getCompoundTag(MAINTAG);
        NBTTagList list = tag.getTagList(LISTTAG, 10);
        Object2IntOpenHashMap<ItemStackWrapper> data = new Object2IntOpenHashMap<>(list.tagCount());

        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(ITEMTAG));
            if (stack == null) {
                continue;
            }
            ItemStackWrapper wrap = new ItemStackWrapper(stack);
            int count = entry.getInteger(COUNTTAG);
            data.addTo(wrap, count);
        }
        return data;
    }

    public static int getReAvaritiaClusterSize(ItemStack cluster) {
        if (!cluster.hasTagCompound() || !cluster.getTagCompound()
            .hasKey(MAINTAG)) {
            return 0;
        }
        return cluster.getTagCompound()
            .getCompoundTag(MAINTAG)
            .getInteger(MAINCOUNTTAG);
    }

    public static void setReAvaritiaClusterData(ItemStack stack, Object2IntMap<ItemStackWrapper> data, int count) {
        if (stack == null || data == null) return;

        NBTTagList entries = new NBTTagList();
        for (var entry : Object2IntMaps.fastIterable(data)) {
            ItemStackWrapper key = entry.getKey();
            int value = entry.getIntValue();
            if (key != null && key.stack() != null && value > 0) appendEntry(entries, key.stack(), value);
        }
        writeCluster(stack, entries, count);
    }

    private static void appendEntry(NBTTagList entries, ItemStack stack, int count) {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setTag(ITEMTAG, stack.writeToNBT(new NBTTagCompound()));
        entry.setInteger(COUNTTAG, count);
        entries.appendTag(entry);
    }

    private static void writeCluster(ItemStack stack, NBTTagList entries, int count) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag(LISTTAG, entries);
        tag.setInteger(MAINCOUNTTAG, count);
        stack.getTagCompound()
            .setTag(MAINTAG, tag);
    }

    private static boolean hasCompleteContents(Object2IntMap<ItemStackWrapper> contents, int expected) {
        long total = 0;
        var counts = contents.values()
            .iterator();
        while (counts.hasNext()) {
            int count = counts.nextInt();
            if (count <= 0) return false;
            total += count;
        }
        return total == expected;
    }

    public static void mergeReAvaritiaClusters(ItemStack donor, ItemStack recipient) {
        if (donor == recipient) return;
        int donorCount = getReAvaritiaClusterSize(donor);
        int recipientCount = getReAvaritiaClusterSize(recipient);
        if (donorCount <= 0 || donorCount >= CAPACITY || recipientCount >= CAPACITY) return;

        var source = getReAvaritiaClusterData(donor);
        var target = getReAvaritiaClusterData(recipient);
        // Keep the original NBT if a missing item prevented a complete read.
        if (!hasCompleteContents(source, donorCount) || !hasCompleteContents(target, recipientCount)) return;

        var it = Object2IntMaps.fastIterator(source);
        while (recipientCount < CAPACITY && it.hasNext()) {
            var entry = it.next();
            int count = entry.getIntValue();
            int move = Math.min(CAPACITY - recipientCount, count);
            target.addTo(entry.getKey(), move);
            donorCount -= move;
            recipientCount += move;
            if (move == count) it.remove();
            else entry.setValue(count - move);
        }

        setReAvaritiaClusterData(recipient, target, recipientCount);
        if (donorCount > 0) {
            setReAvaritiaClusterData(donor, source, donorCount);
        } else {
            donor.setTagCompound(null);
            donor.stackSize = 0;
        }
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        // Super-critical clusters must be unpacked by the Matter Cluster Decompressor.
        int count = getReAvaritiaClusterSize(stack);
        if (count > CAPACITY || world.isRemote) return stack;
        var contents = getReAvaritiaClusterData(stack);
        if (!hasCompleteContents(contents, count)) return stack;
        List<ItemStack> drops = ToolHelper.collateMatterClusterContents(contents);

        for (ItemStack drop : drops) {
            ToolHelper.dropItem(
                drop,
                world,
                MathHelper.floor_double(player.posX),
                MathHelper.floor_double(player.posY),
                MathHelper.floor_double(player.posZ));
        }

        stack.stackSize = 0;
        return stack;
    }

    @Override
    @Optional.Method(modid = "Avaritia")
    public IIcon getMaskTexture(ItemStack stack, EntityPlayer player) {
        int count = getReAvaritiaClusterSize(stack);
        if (count >= CAPACITY) {
            return cosmicIconFull;
        }
        return cosmicIcon;
    }

    @Override
    @Optional.Method(modid = "Avaritia")
    public float getMaskMultiplier(ItemStack stack, EntityPlayer player) {
        int count = getReAvaritiaClusterSize(stack);
        return Math.min(1.0F, count / (float) CAPACITY);
    }

    @Override
    public IIcon getIcon(ItemStack stack, int pass) {
        int count = getReAvaritiaClusterSize(stack);
        if (count >= CAPACITY) {
            return iconFull;
        }
        return super.getIconFromDamage(stack.getItemDamage());
    }

    @Override
    public IIcon getIconIndex(ItemStack stack) {
        return this.getIcon(stack, 0);
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        int count = getReAvaritiaClusterSize(stack);
        String name = getUnlocalizedName();
        if (count > CAPACITY) return name + ".veryfull.full";
        if (count == CAPACITY) return name + ".veryfull";
        return name;
    }
}
