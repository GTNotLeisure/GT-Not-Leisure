package com.science.gtnl.common.projector;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.IFluidHandler;

import com.gtnewhorizon.structurelib.alignment.IAlignment;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

// Block and item handling the builder and the dismantler share: breaking as the player, handing items back, facing
// machines and undoing a cancelled place.
public class ProjectorBlocks {

    private ProjectorBlocks() {}

    // Blocks in the way that hold items, fluids or a machine are left alone.
    public static int clear(EntityPlayerMP player, int x, int y, int z) {
        return breakAsPlayer(player, x, y, z, true, null, drop -> give(player, drop));
    }

    // A dead player's inventory is gone with the respawn, so what does not fit in a living one lands at their feet.
    public static void give(EntityPlayerMP player, ItemStack drop) {
        if (player.isEntityAlive()) player.inventory.addItemStackToInventory(drop);
        if (drop.stackSize > 0) player.dropPlayerItemWithRandomChoice(drop, false);
    }

    // Breaks a block as the player would, so protection mods can refuse it; its drops, and anything it spills while
    // breaking, go to the sink instead of the ground. A block without a tile entity gives back the item it was placed
    // from when that is known, as glass or ice would otherwise drop nothing.
    public static int breakAsPlayer(EntityPlayerMP player, int x, int y, int z, boolean protect, ItemStack placedFrom,
        Consumer<ItemStack> sink) {
        return breakAsPlayer(player, x, y, z, protect, placedFrom, sink, null);
    }

    public static int breakAsPlayer(EntityPlayerMP player, int x, int y, int z, boolean protect, ItemStack placedFrom,
        Consumer<ItemStack> sink, List<BlockSnapshot> deferred) {
        World world = player.worldObj;
        if (!world.blockExists(x, y, z)) return ProjectorBuilder.UNLOADED;
        if (world.captureBlockSnapshots || world.restoringBlockSnapshots) return ProjectorBuilder.FAILED;
        Block block = world.getBlock(x, y, z);
        if (block.isAir(world, x, y, z)) return ProjectorBuilder.CLEARED;
        int meta = world.getBlockMetadata(x, y, z);
        TileEntity tile = block.hasTileEntity(meta) ? world.getTileEntity(x, y, z) : null;
        if (isUnbreakable(world, block, x, y, z) || protect && isProtected(tile)) return ProjectorBuilder.OCCUPIED;
        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, ForgeDirection.UP.ordinal(), null))
            return ProjectorBuilder.BLOCKED;
        BlockEvent.BreakEvent event = ForgeHooks
            .onBlockBreakEvent(world, player.theItemInWorldManager.getGameType(), player, x, y, z);
        if (event.isCanceled()) return ProjectorBuilder.REFUSED;
        if (world.getBlock(x, y, z) != block || world.getBlockMetadata(x, y, z) != meta
            || block.hasTileEntity(meta) && world.getTileEntity(x, y, z) != tile) return ProjectorBuilder.REFUSED;
        // A fluid gives nothing back, as the build takes none, and goes without telling its neighbours, so the fluid
        // next to it does not start to flow into its place.
        boolean capture = deferred != null && !block.hasTileEntity(meta);
        int first = world.capturedBlockSnapshots.size();
        world.captureBlockSnapshots = capture;
        try {
            if (StructurePlaceLayers.of(block) == StructurePlaceLayers.FLUID)
                return world.setBlock(x, y, z, Blocks.air, 0, 2) ? ProjectorBuilder.CLEARED : ProjectorBuilder.FAILED;
            return harvest(player, x, y, z, block, meta, placedFrom, sink);
        } finally {
            if (capture) finishCapture(world, first, deferred);
        }
    }

    private static int harvest(EntityPlayerMP player, int x, int y, int z, Block block, int meta, ItemStack placedFrom,
        Consumer<ItemStack> sink) {
        World world = player.worldObj;
        List<ItemStack> drops = null;
        ItemStack refund = null;
        if (!player.capabilities.isCreativeMode) {
            if (placedFrom != null && !block.hasTileEntity(meta)) refund = placedFrom.copy();
            else drops = block.getDrops(world, x, y, z, meta, 0);
        }
        // Only look for spills if the harvest spawned entities. Existing drops belong to their owners.
        int firstEntity = world.loadedEntityList.size();
        block.onBlockHarvested(world, x, y, z, meta, player);
        if (!block.removedByPlayer(world, player, x, y, z, false)) return ProjectorBuilder.FAILED;
        block.onBlockDestroyedByPlayer(world, x, y, z, meta);
        if (refund != null) sink.accept(refund);
        if (drops != null) {
            for (ItemStack drop : drops) {
                if (drop != null && drop.stackSize > 0) sink.accept(drop);
            }
        }
        for (int i = firstEntity; i < world.loadedEntityList.size(); i++) {
            if (!(world.loadedEntityList.get(i) instanceof EntityItem spilled) || spilled.isDead || spilled.age > 0)
                continue;
            if (Math.abs(spilled.posX - x - 0.5) > 1 || Math.abs(spilled.posY - y - 0.5) > 1
                || Math.abs(spilled.posZ - z - 0.5) > 1) continue;
            sink.accept(spilled.getEntityItem());
            spilled.setDead();
        }
        return ProjectorBuilder.CLEARED;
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

    public static boolean isUnbreakable(World world, Block block, int x, int y, int z) {
        return block.getBlockHardness(world, x, y, z) < 0;
    }

    public static boolean isProtected(TileEntity tile) {
        return tile instanceof IInventory || tile instanceof IFluidHandler || tile instanceof IGregTechTileEntity;
    }

    public static void face(IGregTechTileEntity tile, ExtendedFacing facing) {
        tile.setFrontFacing(facing.getDirection());
        if (tile.getMetaTileEntity() instanceof IAlignment alignment) alignment.setExtendedFacing(facing);
    }

    // Restoring with this flag set keeps the removed blocks from dropping items, as Forge does for cancelled places.
    public static void restore(World world, List<BlockSnapshot> snapshots) {
        world.restoringBlockSnapshots = true;
        try {
            for (int i = snapshots.size() - 1; i >= 0; i--) snapshots.get(i)
                .restore(true, false);
        } finally {
            world.restoringBlockSnapshots = false;
        }
    }

    // A plain copy without NBT, so InventoryUtility only takes items that carry no data either.
    public static ItemStack single(ItemStack stack, int count) {
        return new ItemStack(stack.getItem(), count, stack.getItemDamage());
    }
}
