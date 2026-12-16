package com.science.gtnl.common.nac;

import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidStack;

import com.science.gtnl.common.block.blocks.tile.TileEntityEssentiaHatch;
import com.science.gtnl.config.NacChatConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicTank;
import gregtech.common.blocks.TileEntityOres;
import thaumcraft.api.ThaumcraftApiHelper;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IAspectContainer;
import thaumcraft.common.tiles.TileJarFillable;

public record NacObservation(String kind, String registry, int metadata, int amount, String translation,
    String displayTag) {

    public NacObservation(String kind, String registry, int metadata, int amount, String translation) {
        this(kind, registry, metadata, amount, translation, "");
    }

    static int displayMetadata(TileEntity tile, int worldMeta) {
        if (tile instanceof IGregTechTileEntity machine) return machine.getMetaTileID();
        if (tile instanceof TileEntityOres ore) return ore.mMetaData;
        return worldMeta;
    }

    static boolean canShareMachine(IGregTechTileEntity machine, EntityPlayer player) {
        return machine instanceof BaseMetaTileEntity base && (!base.privateAccess() || player.getUniqueID()
            .equals(machine.getOwnerUuid()));
    }

    public static void read(List<NacObservation> result, EntityPlayer player, IGregTechTileEntity controller,
        int blockX, int blockY, int blockZ) {
        if (!(player.worldObj instanceof WorldServer world) || blockY < 0 || blockY >= world.getHeight()) return;
        double radius = Math.min(65536, Math.max(0, NacChatConfig.radius));
        double dx = (double) blockX - controller.getXCoord();
        double dy = (double) blockY - controller.getYCoord();
        double dz = (double) blockZ - controller.getZCoord();
        if (dx * dx + dy * dy + dz * dz > radius * radius) return;
        long key = ChunkCoordIntPair.chunkXZ2Int(blockX >> 4, blockZ >> 4);
        Chunk chunk = (Chunk) world.theChunkProviderServer.loadedChunkHashMap.getValueByKey(key);
        if (chunk == null || !chunk.isChunkLoaded) return;
        int x = blockX & 15, z = blockZ & 15;
        TileEntity tile = chunk.chunkTileEntityMap.get(new ChunkPosition(x, blockY, z));
        if (tile != null && tile.isInvalid()) return;
        if (tile instanceof IGregTechTileEntity gt && !canShareMachine(gt, player)) return;
        Block block = chunk.getBlock(x, blockY, z);
        add(
            result,
            "block",
            Block.blockRegistry.getNameForObject(block),
            displayMetadata(tile, chunk.getBlockMetadata(x, blockY, z)),
            1,
            "");
        if (tile != null && tile.getClass() == TileEntityChest.class) {
            TileEntityChest chest = (TileEntityChest) tile;
            for (int slot = 0; slot < chest.getSizeInventory() && result.size() < 32; slot++) {
                ItemStack stack = chest.getStackInSlot(slot);
                if (stack == null || stack.getItem() == null) continue;
                Item item = stack.getItem();
                String id = Item.itemRegistry.getNameForObject(item);
                if (id != null && id.length() <= 96) result.add(
                    new NacObservation(
                        "item",
                        id,
                        stack.getItemDamage(),
                        stack.stackSize,
                        "",
                        NacDisplayTag.encode(stack.getTagCompound())));
            }
        } else if (tile instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof MTEBasicTank tank) {
            FluidStack fluid = tank.getFluid();
            if (fluid != null && fluid.getFluid() != null) add(
                result,
                "fluid",
                fluid.getFluid()
                    .getName(),
                0,
                fluid.amount,
                fluid.getFluid()
                    .getUnlocalizedName());
        } else if (tile instanceof TileJarFillable || tile instanceof TileEntityEssentiaHatch) {
            AspectList aspects = ((IAspectContainer) tile).getAspects();
            if (aspects == null) return;
            for (Map.Entry<Aspect, Integer> entry : aspects.aspects.entrySet()) {
                if (result.size() >= 32) break;
                Aspect aspect = entry.getKey();
                if (aspect != null && entry.getValue() > 0
                    && ThaumcraftApiHelper.hasDiscoveredAspect(player.getCommandSenderName(), aspect))
                    add(result, "aspect", aspect.getTag(), 0, entry.getValue(), "tc.aspect." + aspect.getTag());
            }
        } else if (tile != null && tile.getClass() == TileEntityFurnace.class) {
            TileEntityFurnace furnace = (TileEntityFurnace) tile;
            add(result, "field", "BurnTime", 0, furnace.furnaceBurnTime, "BurnTime");
            add(result, "field", "CookTime", 0, furnace.furnaceCookTime, "CookTime");
        }
    }

    public static boolean supports(TileEntity tile) {
        return tile.getClass() == TileEntityChest.class || tile.getClass() == TileEntityFurnace.class
            || tile instanceof TileJarFillable
            || tile instanceof TileEntityEssentiaHatch
            || tile instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof MTEBasicTank;
    }

    private static void add(List<NacObservation> result, String kind, String id, int metadata, int amount, String key) {
        if (result.size() < 32 && id != null && id.length() <= 96 && key != null && key.length() <= 128)
            result.add(new NacObservation(kind, id, metadata, amount, key));
    }
}
