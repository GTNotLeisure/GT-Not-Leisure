package com.science.gtnl.common.block.blocks;

import java.util.ArrayList;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.TileEntityGuiFactory;
import com.github.bsideup.jabel.Desugar;
import com.science.gtnl.common.block.blocks.item.ItemBlockProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.packet.ProjectorStationBreakPacket;
import com.science.gtnl.common.render.tile.ProjectorStationRenderer;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.common.blocks.MaterialMachines;
import vazkii.botania.api.mana.ILaputaImmobile;

public class BlockProjectorStation extends Block implements ILaputaImmobile {

    // The shell stores its horizontal offset. The central column supplies the height.
    private static final int SPINE = 9, PORT = 12;
    private static final ForgeDirection[] SOCKETS = { ForgeDirection.WEST, ForgeDirection.NORTH, ForgeDirection.EAST,
        ForgeDirection.SOUTH };

    public BlockProjectorStation() {
        super(new MaterialMachines());
        setHardness(5);
        setResistance(30);
        setStepSound(soundTypeMetal);
        setHarvestLevel("pickaxe", 1);
        setLightOpacity(0);
    }

    @Override
    public String getUnlocalizedName() {
        return "gtnl.block.projector_station";
    }

    @Override
    public boolean canMove(World world, int x, int y, int z) {
        return false;
    }

    @Override
    public boolean canPlaceBlockAt(World world, int x, int y, int z) {
        // A loose shell or port is never a valid single-block placement.
        return false;
    }

    @Override
    public boolean canReplace(World world, int x, int y, int z, int side, ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemBlockProjectorStation
            && super.canPlaceBlockAt(world, x, y, z);
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getRenderType() {
        return ProjectorStationRenderer.ID;
    }

    @Override
    public boolean hasTileEntity(int meta) {
        return meta >= PORT;
    }

    @Override
    public TileEntity createTileEntity(World world, int meta) {
        return hasTileEntity(meta) ? new TileEntityProjectorStation() : null;
    }

    public static ForgeDirection socket(int meta) {
        return meta >= PORT ? SOCKETS[meta - PORT] : ForgeDirection.UNKNOWN;
    }

    public static int part(int dx, int dy, int dz, ForgeDirection socket) {
        if (dx == 0 && dz == 0) return SPINE + dy;
        if (dy == 0 && dx == socket.offsetX && dz == socket.offsetZ) {
            for (int i = 0; i < SOCKETS.length; i++) if (SOCKETS[i] == socket) return PORT + i;
        }
        return dx + 1 + (dz + 1) * 3;
    }

    @Desugar
    private record Base(int x, int y, int z) {}

    private Base locate(IBlockAccess world, int x, int y, int z, int meta) {
        if (meta >= PORT) {
            ForgeDirection side = socket(meta);
            return new Base(x - side.offsetX, y, z - side.offsetZ);
        }
        if (meta >= SPINE) return new Base(x, y - (meta - SPINE), z);
        x -= meta % 3 - 1;
        z -= meta / 3 - 1;
        if (world.getBlock(x, y, z) != this) return null;
        int level = world.getBlockMetadata(x, y, z) - SPINE;
        return level >= 0 && level < 3 ? new Base(x, y - level, z) : null;
    }

    public TileEntityProjectorStation host(IBlockAccess world, int x, int y, int z) {
        if (world.getBlock(x, y, z) != this) return null;
        int meta = world.getBlockMetadata(x, y, z);
        Base base = locate(world, x, y, z, meta);
        if (base == null || world.getBlock(base.x, base.y, base.z) != this
            || world.getBlockMetadata(base.x, base.y, base.z) != SPINE) return null;
        if (meta >= PORT) return world.getTileEntity(x, y, z) instanceof TileEntityProjectorStation tile ? tile : null;
        for (int i = 0; i < SOCKETS.length; i++) {
            int px = base.x + SOCKETS[i].offsetX, pz = base.z + SOCKETS[i].offsetZ;
            if (world.getBlockMetadata(px, base.y, pz) == PORT + i && world.getBlock(px, base.y, pz) == this
                && world.getTileEntity(px, base.y, pz) instanceof TileEntityProjectorStation tile) return tile;
        }
        return null;
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX,
        float hitY, float hitZ) {
        if (world.isRemote) return true;
        if (!(player instanceof EntityPlayerMP) || !world.checkChunksExist(x - 2, y, z - 2, x + 2, y, z + 2))
            return false;
        TileEntityProjectorStation tile = host(world, x, y, z);
        if (tile == null || !tile.canUse(player) || !isComplete(tile)) return false;
        TileEntityGuiFactory.INSTANCE.open(player, tile);
        return true;
    }

    public boolean isComplete(TileEntityProjectorStation tile) {
        ForgeDirection port = socket(tile.getBlockMetadata());
        World world = tile.getWorldObj();
        int x = tile.xCoord - port.offsetX, y = tile.yCoord, z = tile.zCoord - port.offsetZ;
        return port != ForgeDirection.UNKNOWN && world.checkChunksExist(x - 1, y, z - 1, x + 1, y + 2, z + 1)
            && complete(world, x, y, z, port);
    }

    @Override
    public void onBlockAdded(World world, int x, int y, int z) {
        if (world.isRemote || world.restoringBlockSnapshots) return;
        // Single-block placement tools can bypass ItemBlock.placeBlockAt.
        int meta = world.getBlockMetadata(x, y, z);
        if (meta < PORT && host(world, x, y, z) == null) world.scheduleBlockUpdate(x, y, z, this, 2);
    }

    @Override
    public void updateTick(World world, int x, int y, int z, Random random) {
        if (world.checkChunksExist(x - 2, y, z - 2, x + 2, y, z + 2) && host(world, x, y, z) == null)
            world.setBlockToAir(x, y, z);
    }

    public boolean verifyStructure(World world, int x, int y, int z, ForgeDirection port) {
        if (!world.checkChunksExist(x - 1, y, z - 1, x + 1, y + 2, z + 1)) return false;
        if (complete(world, x, y, z, port)) return true;
        if (world.getBlock(x, y, z) == this && world.getBlockMetadata(x, y, z) == SPINE) world.setBlockToAir(x, y, z);
        else clearParts(world, x, y, z);
        return false;
    }

    private boolean complete(World world, int x, int y, int z, ForgeDirection port) {
        for (int i = 0; i < 27; i++) {
            int dx = i % 3 - 1, dy = i / 9, dz = i / 3 % 3 - 1;
            if (world.getBlock(x + dx, y + dy, z + dz) != this
                || world.getBlockMetadata(x + dx, y + dy, z + dz) != part(dx, dy, dz, port)) return false;
        }
        return true;
    }

    @Override
    public boolean removedByPlayer(World world, EntityPlayer player, int x, int y, int z, boolean willHarvest) {
        // Keep the host available until Forge has calculated the one harvest.
        return willHarvest || super.removedByPlayer(world, player, x, y, z, false);
    }

    @Override
    public void harvestBlock(World world, EntityPlayer player, int x, int y, int z, int meta) {
        if (world.getBlock(x, y, z) != this) return;
        super.harvestBlock(world, player, x, y, z, meta);
        if (world.getBlock(x, y, z) == this) world.setBlockToAir(x, y, z);
    }

    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        ArrayList<ItemStack> drops = new ArrayList<>(1);
        TileEntityProjectorStation tile = host(world, x, y, z);
        if (tile != null && !tile.isInvalid() && isComplete(tile)) drops.add(new ItemStack(this));
        return drops;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean addDestroyEffects(World world, int x, int y, int z, int meta, EffectRenderer renderer) {
        // The server sends a single burst for the entire station after removal.
        return true;
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block oldBlock, int meta) {
        super.breakBlock(world, x, y, z, oldBlock, meta);
        if (world.isRemote || world.restoringBlockSnapshots) return;
        if (meta != SPINE) {
            Base base = locate(world, x, y, z, meta);
            if (base != null && world.getBlock(base.x, base.y, base.z) == this
                && world.getBlockMetadata(base.x, base.y, base.z) == SPINE) world.setBlockToAir(base.x, base.y, base.z);
            return;
        }
        clearParts(world, x, y, z);
    }

    private void clearParts(World world, int x, int y, int z) {
        // Clear each layer's spine first so shell callbacks stop at the missing center.
        int removed = 0;
        for (int step = 0; step < 27; step++) {
            int column = (step + 4) % 9;
            int dx = column % 3 - 1, dy = step / 9, dz = column / 3 - 1;
            int px = x + dx, py = y + dy, pz = z + dz;
            if (world.getBlock(px, py, pz) != this) continue;
            int cell = world.getBlockMetadata(px, py, pz);
            if (cell != part(dx, dy, dz, socket(cell))) continue;
            if (world.setBlock(px, py, pz, Blocks.air, 0, world.captureBlockSnapshots ? 3 : 2)
                && !world.captureBlockSnapshots) removed |= 1 << (dy * 9 + column);
        }
        if (removed != 0) ProjectorStationBreakPacket.send(world, x, y, z);
        while (removed != 0) {
            int i = Integer.numberOfTrailingZeros(removed);
            removed &= removed - 1;
            world.notifyBlocksOfNeighborChange(x + i % 3 - 1, y + i / 9, z + i / 3 % 3 - 1, this);
        }
    }
}
