package com.science.gtnl.common.item.items;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.gtnllib.utils.TeleporterUtils;
import com.reavaritia.utils.item.SubtitleDisplay;
import com.science.gtnl.utils.ClientUtils;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class NetherTeleporter extends Item implements SubtitleDisplay {

    private static final int COOLDOWN_TICKS = 200;
    private static final int SEARCH_RADIUS = 25;

    public NetherTeleporter() {
        super();
        this.setMaxStackSize(1);
    }

    @Override
    public String getUnlocalizedName() {
        return "item.gtnl.nether_teleporter";
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && tag.hasKey("lastUse")) {
            long remaining = COOLDOWN_TICKS - (world.getTotalWorldTime() - tag.getLong("lastUse"));
            if (remaining > 0) {
                if (world.isRemote) showSubtitle("item.gtnl.nether_teleporter.cooldown", (remaining + 19) / 20);
                return stack;
            }
        }

        if (world.isRemote || !(player instanceof EntityPlayerMP playerMP)) return stack;
        if (player.dimension != 0 && player.dimension != -1) return stack;
        if (transferPlayer(playerMP, player.dimension == 0 ? -1 : 0)) {
            if (tag == null) {
                tag = new NBTTagCompound();
                stack.setTagCompound(tag);
            }
            tag.setLong("lastUse", world.getTotalWorldTime());
        }
        return stack;
    }

    private boolean transferPlayer(EntityPlayerMP player, int targetDim) {
        WorldServer targetWorld = player.mcServer.worldServerForDimension(targetDim);
        double scale = targetDim == -1 ? 0.125 : 8.0;
        Landing landing = findLanding(
            targetWorld,
            MathHelper.floor_double(player.posX * scale),
            MathHelper.floor_double(player.posY),
            MathHelper.floor_double(player.posZ * scale),
            targetDim == -1 ? 126 : 253);
        if (landing == null) {
            player.addChatMessage(new ChatComponentTranslation("item.gtnl.nether_teleporter.no_safe_landing"));
            return false;
        }

        player.mcServer.getConfigurationManager()
            .transferPlayerToDimension(
                player,
                targetDim,
                new TeleporterUtils(targetWorld, landing.x + 0.5, landing.y, landing.z + 0.5));
        return true;
    }

    private static Landing findLanding(World world, int x, int y, int z, int maxY) {
        int baseY = MathHelper.clamp_int(y, 1, maxY);
        int bottom = Math.max(1, baseY - SEARCH_RADIUS);
        int top = Math.min(maxY, baseY + SEARCH_RADIUS);
        for (int radius = 0; radius <= SEARCH_RADIUS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                // Interior columns only need the two outer edges of this ring.
                int step = Math.abs(dx) == radius ? 1 : 2 * radius;
                for (int dz = -radius; dz <= radius; dz += step) {
                    int feet = findLandingY(world, x + dx, z + dz, bottom, top, baseY);
                    if (feet > 0) return new Landing(x + dx, feet, z + dz);
                }
            }
        }

        int surface = world.getTopSolidOrLiquidBlock(x, z);
        if (surface < 1 || surface > maxY || surface >= bottom && surface <= top) return null;
        return findLandingY(world, x, z, surface, surface, surface) > 0 ? new Landing(x, surface, z) : null;
    }

    private static int findLandingY(World world, int x, int z, int bottom, int top, int baseY) {
        int air = 0;
        int best = 0;
        for (int floor = top + 1; floor >= bottom - 1; floor--) {
            if (world.isAirBlock(x, floor, z)) {
                air++;
                continue;
            }
            if (air >= 2 && supportsPlayer(world, x, floor, z)) {
                int feet = floor + 1;
                if (feet <= baseY) return best == 0 || baseY - feet <= best - baseY ? feet : best;
                best = feet;
            }
            air = 0;
        }
        return best;
    }

    private static boolean supportsPlayer(World world, int x, int y, int z) {
        var bounds = world.getBlock(x, y, z)
            .getCollisionBoundingBoxFromPool(world, x, y, z);
        return bounds != null && bounds.maxY == y + 1
            && bounds.minX <= x + 0.5
            && bounds.maxX >= x + 0.5
            && bounds.minZ <= z + 0.5
            && bounds.maxZ >= z + 0.5;
    }

    private record Landing(int x, int y, int z) {}

    @SideOnly(Side.CLIENT)
    public void showSubtitle(String messageKey, long cooldown) {
        ClientUtils.showSubtitleWithSuffix(messageKey, cooldown + "s");
    }
}
