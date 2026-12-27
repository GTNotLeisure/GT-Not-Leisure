package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorUnformedPacket;
import com.science.gtnl.mixins.late.gregtech.AccessorMTEMultiBlockBase;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.structure.error.PositionedStructureError;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import gregtech.common.tileentities.machines.multi.MTEIndustrialMacerator;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;

// A finished machine checks its structure some ticks later. Its owner then hears what it still asks for.
public class ProjectorFormation {

    private static final int CHECK_TICKS = 10;
    private static final List<ProjectorFormation> WAITING = new ArrayList<>();

    private final UUID owner;
    private final int dimension;
    private final ProjectorPlan.Settings settings;
    private final int[] controllers;
    private final Set<StructureError> errors = new LinkedHashSet<>();
    private int ticks, unformed;

    private ProjectorFormation(UUID owner, int dimension, ProjectorSite site) {
        this.owner = owner;
        this.dimension = dimension;
        settings = site.structure.settings;
        controllers = new int[site.offsets.length];
        for (int i = 0; i < controllers.length; i += 3) {
            controllers[i] = site.originX + site.offsets[i];
            controllers[i + 1] = site.originY + site.offsets[i + 1];
            controllers[i + 2] = site.originZ + site.offsets[i + 2];
        }
        // The controllers take turns, one in each tick.
        ticks = site.copies() + CHECK_TICKS;
    }

    public static void watch(UUID owner, int dimension, ProjectorSite site) {
        WAITING.add(new ProjectorFormation(owner, dimension, site));
    }

    public static void tick() {
        for (int i = WAITING.size() - 1; i >= 0; i--) {
            if (--WAITING.get(i).ticks <= 0) WAITING.remove(i)
                .report();
        }
    }

    public static void clear() {
        WAITING.clear();
    }

    private void report() {
        World world = DimensionManager.getWorld(dimension);
        EntityPlayerMP player = ProjectorServer.playerOf(owner);
        if (world == null || player == null) return;
        for (int i = 0; i < controllers.length; i += 3) {
            int x = controllers[i], y = controllers[i + 1], z = controllers[i + 2];
            if (world.blockExists(x, y, z)) inspect(world, x, y, z);
        }
        if (unformed > 0) ScienceNotLeisure.network
            .sendTo(new ProjectorUnformedPacket(settings.machine(), unformed, new ArrayList<>(errors)), player);
    }

    private void inspect(World world, int x, int y, int z) {
        Block block = world.getBlock(x, y, z);
        if (ProjectorContainers.needsWand(settings.machine(), block, world.getBlockMetadata(x, y, z))) {
            unformed++;
            errors.add(
                StructureErrors.of(ProjectorServer.LANG + "wand", TranslatableText.itemName(new ItemStack(block))));
            return;
        }
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity base)
            || base.getMetaTileID() != settings.machine()
            || !(base.getMetaTileEntity() instanceof MTEMultiBlockBase machine)
            || machine.mMachine) return;
        unformed++;
        List<StructureError> found = ((AccessorMTEMultiBlockBase) machine).gtnl$structureErrors();
        if (found.isEmpty()) errors.add(StructureErrorRegistry.UNKNOWN_STRUCTURE_ERROR);
        for (StructureError error : found) errors.add(explain(machine, error));
    }

    // Until it has its chip, this machine asks for the blocks of its first tier.
    private StructureError explain(MTEMultiBlockBase machine, StructureError error) {
        if (!(machine instanceof MTEIndustrialMacerator) || settings.master() < 2
            || !(error instanceof PositionedStructureError)) return error;
        return StructureErrors.of(
            ProjectorServer.LANG + "upgrade",
            TranslatableText.itemName(GregtechItemList.Maceration_Upgrade_Chip.get(1)));
    }
}
