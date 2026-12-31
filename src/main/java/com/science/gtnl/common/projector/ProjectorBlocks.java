package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBeacon;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnllib.utils.GameUtils;
import com.mojang.authlib.GameProfile;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.compat.serverutilities.StationChunks;

import gregtech.api.enums.Mods;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

public class ProjectorBlocks {

    private ProjectorBlocks() {}

    public static class Harvest {

        private static final GameProfile PROFILE = new GameProfile(
            UUID.fromString("205b0bfc-3b37-4e16-bc37-46adbf4b06e9"),
            "[GTNL Projector]");
        private FakePlayer collector;

        public int clear(EntityPlayerMP player, int x, int y, int z, Consumer<ItemStack> sink,
            List<BlockSnapshot> deferred) {
            World world = player.worldObj;
            boolean ice = world.getBlock(x, y, z) == Blocks.ice;
            int outcome = replace(player, x, y, z, sink, deferred);
            // Only remove water left by broken ice. A callback may have installed a different block.
            return outcome == ProjectorBuilder.CLEARED && ice && source(world.getBlock(x, y, z)) == Blocks.water
                ? replace(player, x, y, z, sink, deferred)
                : outcome;
        }

        public int replace(EntityPlayerMP player, int x, int y, int z, Consumer<ItemStack> sink,
            List<BlockSnapshot> deferred) {
            // Only the drop callback is automated. Permission checks and break events still use the owner.
            if (collector == null) collector = new FakePlayer((WorldServer) player.worldObj, PROFILE);
            collector.setPosition(x + 0.5, y + 0.5, z + 0.5);
            try {
                return breakAsPlayer(player, collector, x, y, z, true, null, sink, deferred);
            } finally {
                // Some harvest handlers insert directly into the harvester's inventory.
                for (int i = 0; i < collector.inventory.getSizeInventory(); i++) {
                    ItemStack drop = collector.inventory.getStackInSlotOnClosing(i);
                    if (drop != null) sink.accept(drop);
                }
            }
        }
    }

    public static void merge(List<ItemStack> held, ItemStack drop) {
        for (ItemStack stack : held) {
            if (!stack.isItemEqual(drop) || !ItemStack.areItemStackTagsEqual(stack, drop)) continue;
            stack.stackSize += drop.stackSize;
            return;
        }
        held.add(drop);
    }

    public static void give(EntityPlayerMP player, ItemStack drop) {
        if (player.isEntityAlive()) player.inventory.addItemStackToInventory(drop);
        if (drop.stackSize > 0) player.dropPlayerItemWithRandomChoice(drop, false);
    }

    public static int dismantle(EntityPlayerMP player, int x, int y, int z, ItemStack placedFrom,
        Consumer<ItemStack> sink, List<BlockSnapshot> deferred) {
        return breakAsPlayer(player, player, x, y, z, false, placedFrom, sink, deferred);
    }

    private static int breakAsPlayer(EntityPlayerMP player, EntityPlayerMP collector, int x, int y, int z,
        boolean protect, ItemStack placedFrom, Consumer<ItemStack> sink, List<BlockSnapshot> deferred) {
        World world = player.worldObj;
        if (!world.blockExists(x, y, z)) return ProjectorBuilder.UNLOADED;
        if (world.captureBlockSnapshots || world.restoringBlockSnapshots) return ProjectorBuilder.FAILED;
        Block block = world.getBlock(x, y, z);
        if (block.isAir(world, x, y, z)) return ProjectorBuilder.CLEARED;
        int meta = world.getBlockMetadata(x, y, z);
        boolean hasTile = block.hasTileEntity(meta);
        TileEntity tile = hasTile ? world.getTileEntity(x, y, z) : null;
        if (block instanceof BlockProjectorStation || isUnbreakable(world, block, x, y, z)
            || protect && isProtected(tile)) return ProjectorBuilder.OCCUPIED;
        boolean fluid = StructurePlaceLayers.of(block) == StructurePlaceLayers.FLUID;
        if (hasTile && fluid && !ProjectorFluids.isDisplay(block, tile)) return ProjectorBuilder.OCCUPIED;
        int denied = denial(player, block, tile, x, y, z);
        if (denied != ProjectorBuilder.CLEARED) return denied;
        if (world.getBlock(x, y, z) != block || world.getBlockMetadata(x, y, z) != meta
            || hasTile && world.getTileEntity(x, y, z) != tile) return ProjectorBuilder.REFUSED;
        if (tile != null && hasContents(tile)) return ProjectorBuilder.CONTENTS;
        // A controller may put blocks back while it goes.
        boolean capture = deferred != null && (tile == null || isMultiblock(tile));
        int first = world.capturedBlockSnapshots.size();
        world.captureBlockSnapshots = capture;
        try {
            // Flag 2 does not tell the neighbours, so the fluid next to this one does not flow into its place.
            if (fluid)
                return world.setBlock(x, y, z, Blocks.air, 0, 2) ? ProjectorBuilder.CLEARED : ProjectorBuilder.FAILED;
            return harvest(player, collector, x, y, z, block, meta, hasTile, placedFrom, sink);
        } finally {
            if (capture) finishCapture(world, first, deferred);
        }
    }

    public static boolean mayChange(EntityPlayerMP player, int x, int y, int z) {
        World world = player.worldObj;
        if (!world.blockExists(x, y, z)) return false;
        Block block = world.getBlock(x, y, z);
        TileEntity tile = world.getTileEntity(x, y, z);
        return denial(player, block, tile, x, y, z) == ProjectorBuilder.CLEARED && world.getBlock(x, y, z) == block
            && world.getTileEntity(x, y, z) == tile;
    }

    private static int denial(EntityPlayerMP player, Block block, TileEntity tile, int x, int y, int z) {
        World world = player.worldObj;
        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, ForgeDirection.UP.ordinal(), null))
            return ProjectorBuilder.BLOCKED;
        if (player instanceof StationOperator && !StationChunks.mayPlace(player, x, z, block))
            return ProjectorBuilder.BLOCKED;
        // GT's locked machines answer everyone but their owner with a negative hardness.
        if (tile != null && !player.capabilities.isCreativeMode
            && block.getPlayerRelativeBlockHardness(player, world, x, y, z) < 0) return ProjectorBuilder.BLOCKED;
        if (player.theItemInWorldManager.getGameType()
            .isAdventure() && !player.isCurrentToolAdventureModeExempt(x, y, z)) return ProjectorBuilder.REFUSED;
        // Not ForgeHooks.onBlockBreakEvent: it sends the player a packet per block before anything has changed.
        return MinecraftForge.EVENT_BUS
            .post(new BlockEvent.BreakEvent(x, y, z, world, block, world.getBlockMetadata(x, y, z), player))
                ? ProjectorBuilder.REFUSED
                : ProjectorBuilder.CLEARED;
    }

    // Same order as a player mining the block; many blocks drop their contents in only one of these calls.
    private static int harvest(EntityPlayerMP player, EntityPlayerMP collector, int x, int y, int z, Block block,
        int meta, boolean hasTile, ItemStack placedFrom, Consumer<ItemStack> sink) {
        World world = player.worldObj;
        boolean refund = placedFrom != null && !hasTile, harvest = !refund && !player.capabilities.isCreativeMode;
        int before = world.loadedEntityList.size();
        List<ItemStack> drops = null;
        block.onBlockHarvested(world, x, y, z, meta, player);
        boolean removed = block.removedByPlayer(world, player, x, y, z, harvest);
        // Railcraft handles the drop during removal and returns false to suppress a second harvest.
        if (removed) block.onBlockDestroyedByPlayer(world, x, y, z, meta);
        else if (!world.isAirBlock(x, y, z)) return ProjectorBuilder.FAILED;
        if (removed && harvest) {
            // Keeps harvestBlock from exhausting the player, who would starve after thousands of blocks.
            boolean exempt = collector.capabilities.disableDamage;
            // Forge collects ordinary drops before they allocate and spawn one entity per block.
            if (!hasTile) block.captureDrops(true);
            collector.capabilities.disableDamage = true;
            try {
                block.harvestBlock(world, collector, x, y, z, meta);
            } finally {
                collector.capabilities.disableDamage = exempt;
                if (!hasTile) drops = block.captureDrops(false);
            }
        }
        // Count the new entities before the sink runs, as it may drop items at the player's feet too.
        int after = world.loadedEntityList.size();
        List<EntityItem> spilled = after > before ? spilled(world, before, after) : null;
        if (drops != null) {
            for (int i = 0; i < drops.size(); i++) sink.accept(drops.get(i));
            drops.clear();
        }
        if (spilled != null) for (EntityItem item : spilled) {
            ItemStack stack = item.getEntityItem();
            item.setDead();
            if (stack == null || stack.stackSize <= 0) continue;
            if (refund && stack.isItemEqual(placedFrom)) refund = false;
            sink.accept(stack.copy());
        }
        if (refund && !player.capabilities.isCreativeMode) sink.accept(placedFrom.copy());
        return ProjectorBuilder.CLEARED;
    }

    // Not limited to the block's own position: the upper half of a tall plant drops at the lower one.
    private static List<EntityItem> spilled(World world, int before, int after) {
        List<EntityItem> items = new ArrayList<>(after - before);
        for (int i = before; i < after; i++) {
            if (world.loadedEntityList.get(i) instanceof EntityItem item && !item.isDead) items.add(item);
        }
        return items;
    }

    public static void finishCapture(World world, int first, List<BlockSnapshot> snapshots) {
        world.captureBlockSnapshots = false;
        int end = world.capturedBlockSnapshots.size();
        if (end == first + 1) snapshots.add(world.capturedBlockSnapshots.remove(first));
        else if (end > first) {
            List<BlockSnapshot> captured = world.capturedBlockSnapshots.subList(first, end);
            snapshots.addAll(captured);
            captured.clear();
        }
    }

    public static void publish(World world, BlockSnapshot snapshot) {
        int x = snapshot.x, y = snapshot.y, z = snapshot.z;
        Block block = world.getBlock(x, y, z);
        try {
            if (!block.hasTileEntity(world.getBlockMetadata(x, y, z))) block.onBlockAdded(world, x, y, z);
            world.markAndNotifyBlock(x, y, z, null, snapshot.getReplacedBlock(), block, snapshot.flag);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.warn("Projector block notification failed at {} {} {}", x, y, z, e);
        }
    }

    public static Block source(Block block) {
        if (block == Blocks.flowing_water) return Blocks.water;
        if (block == Blocks.flowing_lava) return Blocks.lava;
        return block;
    }

    // Et Futurum upgrades a placed vanilla beacon on a later tick.
    public static boolean convertedBeacon(World world, int x, int y, int z, Block expected, Block actual) {
        return expected == Blocks.beacon && actual instanceof BlockBeacon
            && actual == GameUtils.blockOr(Mods.EtFuturumRequiem.ID, "beacon", null)
            && world.getTileEntity(x, y, z) instanceof TileEntityBeacon;
    }

    public static boolean isUnbreakable(World world, Block block, int x, int y, int z) {
        return block.getBlockHardness(world, x, y, z) < 0;
    }

    public static boolean isProtected(TileEntity tile) {
        return tile != null;
    }

    // Ignore ghost slots such as a GT bus circuit. Keep real inventories and tanks in the world.
    private static boolean hasContents(TileEntity tile) {
        if (tile instanceof IInventory inventory) {
            for (int i = 0, size = inventory.getSizeInventory(); i < size; i++) {
                if (tile instanceof IGregTechTileEntity base && base.getMetaTileEntity() != null
                    && !base.getMetaTileEntity()
                        .isValidSlot(i))
                    continue;
                ItemStack stack = inventory.getStackInSlot(i);
                if (stack != null && stack.stackSize > 0) return true;
            }
        }
        if (tile instanceof IFluidHandler handler) {
            FluidTankInfo[] tanks = handler.getTankInfo(ForgeDirection.UNKNOWN);
            if (tanks != null) for (FluidTankInfo tank : tanks)
                if (tank != null && tank.fluid != null && tank.fluid.amount > 0) return true;
        }
        return false;
    }

    private static boolean isMultiblock(TileEntity tile) {
        return tile instanceof IGregTechTileEntity base && base.getMetaTileEntity() instanceof MTEMultiBlockBase;
    }

    public static void face(IGregTechTileEntity tile, ExtendedFacing facing) {
        tile.setFrontFacing(facing.getDirection());
        if (tile.getMetaTileEntity() instanceof IAlignment alignment) alignment.setExtendedFacing(facing);
    }

    // While this flag is set, Forge keeps the removed blocks from dropping items, which would duplicate them.
    public static void restore(World world, List<BlockSnapshot> snapshots) {
        world.restoringBlockSnapshots = true;
        try {
            for (int i = snapshots.size() - 1; i >= 0; i--) snapshots.get(i)
                .restore(true, false);
        } finally {
            world.restoringBlockSnapshots = false;
        }
    }

    // Without NBT on purpose, so StructureLib only takes items that carry no data either.
    public static ItemStack single(ItemStack stack, int count) {
        return new ItemStack(stack.getItem(), count, stack.getItemDamage());
    }
}
