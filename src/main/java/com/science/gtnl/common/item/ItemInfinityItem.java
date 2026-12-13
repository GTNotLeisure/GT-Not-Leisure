package com.science.gtnl.common.item;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Facing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fluids.BlockFluidBase;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidContainerItem;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.eventbus.Phase;
import com.science.gtnl.loader.ItemLoader;
import com.science.gtnl.utils.enums.GTNLItemList;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.registry.GameRegistry;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import vazkii.botania.common.Botania;

@EventBusSubscriber(phase = Phase.PRE)
public class ItemInfinityItem extends Item implements IFluidContainerItem {

    private final String displayNameKey;
    public Block block;
    public Fluid fluid;
    public boolean isBlockItem;
    private static final int MAX_JOBS_PER_WORLD = 8;
    private static final int BLOCK_CHECKS_PER_TICK = 1024;
    private static final Map<World, Queue<FluidClearJob>> CLEAR_JOBS = new IdentityHashMap<>();

    public ItemInfinityItem(String name, Block block, Fluid fluid, GTNLItemList itemList) {
        this(name, block, fluid, true, itemList);
    }

    public ItemInfinityItem(String registrationName, String displayNameKey, Block block, Fluid fluid,
        GTNLItemList itemList) {
        this(registrationName, displayNameKey, block, fluid, true, itemList);
    }

    public ItemInfinityItem(String name, Block block, boolean isBlockItem, GTNLItemList itemList) {
        this(name, block, null, isBlockItem, itemList);
    }

    public ItemInfinityItem(String name, Block block, GTNLItemList itemList) {
        this(name, block, null, true, itemList);
    }

    public ItemInfinityItem(String registrationName, String displayNameKey, Block block, GTNLItemList itemList) {
        this(registrationName, displayNameKey, block, null, true, itemList);
    }

    public ItemInfinityItem(String name, Fluid fluid, boolean isBlockItem, GTNLItemList itemList) {
        this(name, null, fluid, isBlockItem, itemList);
    }

    public ItemInfinityItem(String name, Fluid fluid, GTNLItemList itemList) {
        this(name, null, fluid, true, itemList);
    }

    public ItemInfinityItem(String name, Block block, Fluid fluid, boolean isBlockItem, GTNLItemList itemList) {
        this(name, name, block, fluid, isBlockItem, itemList);
    }

    public ItemInfinityItem(String registrationName, String displayNameKey, Block block, Fluid fluid,
        boolean isBlockItem, GTNLItemList itemList) {
        this.isBlockItem = isBlockItem;
        this.block = block;
        this.fluid = fluid;
        this.displayNameKey = displayNameKey;
        this.setUnlocalizedName(displayNameKey);
        this.setTextureName(RESOURCE_ROOT_ID + ":" + registrationName);
        this.setCreativeTab(GTNLCreativeTabs.GTNotLeisureItem);
        this.setMaxStackSize(1);
        GameRegistry.registerItem(this, registrationName);
        itemList.set(new ItemStack(this));
    }

    @Override
    public String getUnlocalizedName() {
        return "item." + displayNameKey;
    }

    @Override
    public FluidStack getFluid(ItemStack aStack) {
        if (fluid != null) return new FluidStack(fluid, Integer.MAX_VALUE);
        return null;
    }

    @Override
    public int getCapacity(ItemStack container) {
        return fluid == null ? 0 : Integer.MAX_VALUE;
    }

    @Override
    public int fill(ItemStack container, FluidStack resource, boolean doFill) {
        if (fluid == null || resource == null || resource.amount <= 0 || resource.getFluid() == null) return 0;
        return fluid.equals(resource.getFluid()) ? resource.amount : 0;
    }

    @Override
    public FluidStack drain(ItemStack container, int maxDrain, boolean doDrain) {
        if (fluid != null && maxDrain > 0) return new FluidStack(fluid, maxDrain);
        return null;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        if (world.isRemote || !isBlockItem) return false;

        x += Facing.offsetsXForSide[side];
        y += Facing.offsetsYForSide[side];
        z += Facing.offsetsZForSide[side];

        Material material = world.getBlock(x, y, z)
            .getMaterial();
        Material blockMaterial = this.block.getMaterial();
        boolean flag = !material.isSolid();
        Block block = world.getBlock(x, y, z);
        if (!world.isAirBlock(x, y, z) && !flag) {
            return false;
        } else {
            if (flag && !material.isLiquid() && block != this.block) {
                world.func_147480_a(x, y, z, true);
            }
            if (blockMaterial.isLiquid() || this.block.canPlaceBlockAt(world, x, y, z)) {
                world.setBlock(x, y, z, this.block, 0, 3);
                world.playSoundEffect(
                    x + 0.5,
                    y + 0.5,
                    z + 0.5,
                    this.block.stepSound.getStepResourcePath(),
                    (this.block.stepSound.getVolume() + 1.0F) / 2.0F,
                    this.block.stepSound.getPitch() * 0.8F);
                return true;
            }
        }
        return false;
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote || stack.getItem() != ItemLoader.superstrongSponge) {
            return stack;
        }
        MovingObjectPosition mop = this.getMovingObjectPositionFromPlayer(world, player, true);
        if (mop == null || mop.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return stack;

        int x = mop.blockX;
        int y = mop.blockY;
        int z = mop.blockZ;

        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, mop.sideHit, stack)) return stack;

        Block targetBlock = world.getBlock(x, y, z);
        if (!(targetBlock instanceof BlockFluidBase || targetBlock instanceof BlockLiquid)) return stack;

        if (player.isSneaking()) {
            clearConnectedFluid(player, stack, mop, targetBlock, 327_670);
        } else if (removeFluid(player, targetBlock, x, y, z)) {
            playSound(world, x, y, z, targetBlock);
        }

        return stack;
    }

    public void playSound(World world, int x, int y, int z, Block block) {
        world.playSoundEffect(
            x + 0.5,
            y + 0.5,
            z + 0.5,
            block.stepSound.getStepResourcePath(),
            (block.stepSound.getVolume() + 1.0F) / 2.0F,
            block.stepSound.getPitch() * 0.8F);
    }

    private static boolean removeFluid(EntityPlayer player, Block fluid, int x, int y, int z) {
        World world = player.worldObj;
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(
            x,
            y,
            z,
            world,
            fluid,
            world.getBlockMetadata(x, y, z),
            player);
        return !MinecraftForge.EVENT_BUS.post(event) && world.getBlock(x, y, z) == fluid
            && world.setBlockToAir(x, y, z);
    }

    public void clearConnectedFluid(EntityPlayer player, ItemStack stack, MovingObjectPosition hit, Block fluidBlock,
        int limit) {
        World world = player.worldObj;
        if (world.isRemote || limit <= 0) return;
        Queue<FluidClearJob> jobs = CLEAR_JOBS.computeIfAbsent(world, ignored -> new ArrayDeque<>());
        if (jobs.size() >= MAX_JOBS_PER_WORLD) return;
        long origin = FluidClearJob.pack(hit.blockX, hit.blockY, hit.blockZ);
        for (FluidClearJob job : jobs) {
            if (job.fluid == fluidBlock && job.owner.equals(player.getUniqueID()) && job.visited.contains(origin))
                return;
        }
        jobs.add(new FluidClearJob(player, stack, hit.sideHit, fluidBlock, origin, limit));
        playSound(world, hit.blockX, hit.blockY, hit.blockZ, fluidBlock);
    }

    private static class FluidClearJob {

        private final UUID owner;
        private final ItemStack tool;
        private final int hitSide;
        private final Block fluid;
        private final LongArrayFIFOQueue frontier = new LongArrayFIFOQueue();
        private final LongSet visited = new LongOpenHashSet();
        private int remaining;

        private FluidClearJob(EntityPlayer player, ItemStack stack, int side, Block fluid, long origin, int limit) {
            owner = player.getUniqueID();
            tool = stack.copy();
            hitSide = side;
            this.fluid = fluid;
            remaining = limit;
            enqueue(origin);
        }

        private static long pack(int x, int y, int z) {
            return ((long) x << 38) | ((z & 0x3FFFFFFL) << 12) | (y & 0xFFFL);
        }

        private void enqueue(long position) {
            if (visited.add(position)) frontier.enqueue(position);
        }

        private boolean advance(World world) {
            EntityPlayer player = world.func_152378_a(owner);
            if (player == null || player.isDead || player.worldObj != world) return true;
            for (int checks = 0; checks < BLOCK_CHECKS_PER_TICK && remaining > 0 && !frontier.isEmpty(); checks++) {
                long position = frontier.dequeueLong();
                int x = (int) (position >> 38);
                int y = (int) (position & 0xFFF);
                int z = (int) (position << 26 >> 38);
                if (!world.blockExists(x, y, z) || world.getBlock(x, y, z) != fluid) continue;
                if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, hitSide, tool)) continue;
                if (!removeFluid(player, fluid, x, y, z)) continue;
                remaining--;
                for (int side = 0; side < 6; side++) {
                    enqueue(
                        pack(
                            x + Facing.offsetsXForSide[side],
                            y + Facing.offsetsYForSide[side],
                            z + Facing.offsetsZForSide[side]));
                }
            }
            return remaining == 0 || frontier.isEmpty();
        }
    }

    @SubscribeEvent
    public static void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event.world.isRemote || event.phase != TickEvent.Phase.END) return;
        Queue<FluidClearJob> jobs = CLEAR_JOBS.get(event.world);
        if (jobs == null) return;
        if (jobs.element()
            .advance(event.world)) jobs.remove();
        if (jobs.isEmpty()) CLEAR_JOBS.remove(event.world);
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        if (!event.world.isRemote) CLEAR_JOBS.remove(event.world);
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        EntityPlayer player = event.getPlayer();
        if (player == null || player.worldObj.isRemote) return;

        ItemStack held = player.getHeldItem();
        if (held != null && held.getItem() == ItemLoader.superstrongSponge
            && (event.block instanceof BlockFluidBase || event.block instanceof BlockLiquid)) return;
        if (held != null && held.getItem() instanceof ItemInfinityItem) {
            event.setCanceled(true);
        }
    }

    public static final ObjectOpenHashSet<UUID> PLAYERS_WITH_REACH = new ObjectOpenHashSet<>();

    @SubscribeEvent
    public static void onPlayerTick(LivingEvent.LivingUpdateEvent event) {
        if (!(event.entityLiving instanceof EntityPlayer player)) return;

        ItemStack held = player.getHeldItem();
        boolean holdingInfinity = held != null && held.getItem() instanceof ItemInfinityItem;
        UUID uuid = player.getUniqueID();

        if (holdingInfinity) {
            if (PLAYERS_WITH_REACH.add(uuid)) {
                Botania.proxy.setExtraReach(player, 2F);
            }
        } else {
            if (PLAYERS_WITH_REACH.remove(uuid)) {
                Botania.proxy.setExtraReach(player, -2F);
            }
        }
    }

}
