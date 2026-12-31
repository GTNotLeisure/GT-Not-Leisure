package com.science.gtnl.common.block.blocks.item;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;

import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;

public class ItemBlockProjectorStation extends ItemBlock {

    private static final ForgeDirection[] FRONTS = { ForgeDirection.NORTH, ForgeDirection.EAST, ForgeDirection.SOUTH,
        ForgeDirection.WEST };

    public ItemBlockProjectorStation(Block block) {
        super(block);
    }

    @Override
    public boolean placeBlockAt(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ, int metadata) {
        ForgeDirection front = FRONTS[MathHelper.floor_double(player.rotationYaw / 90.0 + .5) & 3];
        ForgeDirection port = front.getRotation(ForgeDirection.DOWN);
        int cx = x - front.offsetX, cz = z - front.offsetZ;
        if (y < 0 || y + 3 > world.getHeight()
            || !world.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(cx - 1, y, cz - 1, cx + 2, y + 3, cz + 2)))
            return false;
        for (int i = 0; i < 27; i++) {
            int px = cx + i % 3 - 1, py = y + i / 9, pz = cz + i / 3 % 3 - 1;
            Block old = world.getBlock(px, py, pz);
            if (!old.isReplaceable(world, px, py, pz) || old.getMaterial()
                .isLiquid()
                || world.getTileEntity(px, py, pz) != null
                || !player.canPlayerEdit(px, py, pz, side, stack)
                || !world.canMineBlock(player, px, py, pz)) return false;
        }
        if (world.isRemote) return true;
        // Reuse Forge's multi-place transaction. Direct calls need their own rollback snapshots.
        int first = world.capturedBlockSnapshots.size();
        List<BlockSnapshot> local = world.captureBlockSnapshots ? null : new ArrayList<>(27);
        for (int i = 0; i < 27; i++) {
            int dx = i % 3 - 1, dy = i / 9, dz = i / 3 % 3 - 1;
            int px = cx + dx, py = y + dy, pz = cz + dz;
            int part = BlockProjectorStation.part(dx, dy, dz, port);
            if (local != null) local.add(BlockSnapshot.getBlockSnapshot(world, px, py, pz));
            if (!world.setBlock(px, py, pz, field_150939_a, part, local == null ? 3 : 2)) {
                rollback(
                    world,
                    local == null ? world.capturedBlockSnapshots.subList(first, world.capturedBlockSnapshots.size())
                        : local);
                return false;
            }
        }
        TileEntityProjectorStation host = (TileEntityProjectorStation) world
            .getTileEntity(cx + port.offsetX, y, cz + port.offsetZ);
        host.getProxy()
            .setOwner(player);
        if (local != null) {
            for (BlockSnapshot cell : local)
                world.notifyBlocksOfNeighborChange(cell.x, cell.y, cell.z, cell.replacedBlock);
        }
        return true;
    }

    private static void rollback(World world, List<BlockSnapshot> placed) {
        boolean capturing = world.captureBlockSnapshots;
        world.captureBlockSnapshots = false;
        world.restoringBlockSnapshots = true;
        try {
            for (int i = placed.size() - 1; i >= 0; i--) placed.get(i)
                .restore(true, false);
            placed.clear();
        } finally {
            world.restoringBlockSnapshots = false;
            world.captureBlockSnapshots = capturing;
        }
    }
}
