package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureEvent.StructureElementVisitedEvent;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.packet.ProjectorHiddenResultPacket;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

@EventBusSubscriber
public class ProjectorCapture {

    public static final int MAX_HIDDEN = 1 << 16;

    public record Result(LongOpenHashSet blocks, boolean formed) {}

    private final World world;
    private final LongSet known;
    private final LongOpenHashSet confirmed;
    private final LongArrayList positions = new LongArrayList();
    private final List<IStructureElement<Object>> elements = new ArrayList<>();

    private ProjectorCapture(World world, LongSet known, int expected) {
        this.world = world;
        this.known = known;
        confirmed = new LongOpenHashSet(expected);
    }

    // Testing elements again is slow, so known positions are trusted; pass only ones already checked.
    public static Result of(World world, int x, int y, int z, LongSet known) {
        return of(world, x, y, z, known, known.size());
    }

    public static Result of(World world, int x, int y, int z, LongSet known, int expected) {
        MTEMultiBlockBase machine = machineAt(world, x, y, z);
        if (machine == null) return new Result(new LongOpenHashSet(), false);
        ProjectorCapture capture = new ProjectorCapture(world, known, Math.min(known.size(), expected));
        capture.check(machine);
        LongOpenHashSet blocks = capture.confirmed;
        blocks.ensureCapacity(blocks.size() + capture.positions.size() + 1);
        blocks.add(CoordinatePacker.pack(x, y, z));
        boolean checkedAgain = false;
        for (int i = 0; i < capture.positions.size(); i++) {
            long position = capture.positions.getLong(i);
            if (blocks.contains(position)) continue;
            int px = CoordinatePacker.unpackX(position), py = CoordinatePacker.unpackY(position),
                pz = CoordinatePacker.unpackZ(position);
            if (py < 0 || py > 255 || !world.blockExists(px, py, pz)) continue;
            Block block = world.getBlock(px, py, pz);
            // Fluids are replaceable too, but a structure that asks for them does hold them.
            if (block.isAir(world, px, py, pz) || block.isReplaceable(world, px, py, pz)
                && StructurePlaceLayers.of(block) != StructurePlaceLayers.FLUID) continue;
            // The machine's check also visits one spot past a variable-length structure, so test each element again.
            checkedAgain = true;
            if (passes(capture.elements.get(i), machine, world, px, py, pz)) blocks.add(position);
        }
        if (!checkedAgain) return new Result(blocks, machine.mMachine);
        // Testing elements again registered hatches a second time; a clean check sets the machine right.
        try {
            machine.checkStructure(true, machine.getBaseMetaTileEntity());
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.debug("Projector capture of {} failed to reset", machine, e);
        }
        return new Result(blocks, machine.mMachine);
    }

    public static void answer(EntityPlayerMP player, int x, int y, int z) {
        if (!(player.worldObj instanceof WorldServer world) || !world.blockExists(x, y, z)
            || !world.getPlayerManager()
                .isPlayerWatchingChunk(player, x >> 4, z >> 4)
            || !ProjectorServer.HIDDEN.pass(player.getUniqueID())) return;
        long[] positions = hidden(world, x, y, z).toLongArray();
        if (positions.length > MAX_HIDDEN) positions = Arrays.copyOf(positions, MAX_HIDDEN);
        if (positions.length > 0)
            ScienceNotLeisure.network.sendTo(new ProjectorHiddenResultPacket(x, y, z, positions), player);
    }

    // Where a formed machine wants nothing, or the block that draws its animation, instead of what was built there.
    public static LongOpenHashSet hidden(World world, int x, int y, int z) {
        LongOpenHashSet hidden = new LongOpenHashSet();
        MTEMultiBlockBase machine = machineAt(world, x, y, z);
        if (machine == null || !machine.mMachine) return hidden;
        ProjectorCapture capture = new ProjectorCapture(world, LongSets.EMPTY_SET, 0);
        capture.check(machine);
        for (int i = 0; machine.mMachine && i < capture.positions.size(); i++) {
            long position = capture.positions.getLong(i);
            int px = CoordinatePacker.unpackX(position), py = CoordinatePacker.unpackY(position),
                pz = CoordinatePacker.unpackZ(position);
            if (py >= 0 && py <= 255
                && world.blockExists(px, py, pz)
                && (world.isAirBlock(px, py, pz)
                    || ProjectorBlocks.isUnbreakable(world, world.getBlock(px, py, pz), px, py, pz))
                && passes(capture.elements.get(i), machine, world, px, py, pz)) hidden.add(position);
        }
        return hidden;
    }

    private static MTEMultiBlockBase machineAt(World world, int x, int y, int z) {
        return world.blockExists(x, y, z) && !StructureLibAPI.isInstrumentEnabled()
            && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity base
            && base.getMetaTileEntity() instanceof MTEMultiBlockBase machine ? machine : null;
    }

    private void check(MTEMultiBlockBase machine) {
        StructureLibAPI.enableInstrument(this);
        try {
            machine.checkStructure(true, machine.getBaseMetaTileEntity());
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.debug("Projector capture of {} failed to finish", machine, e);
        } finally {
            StructureLibAPI.disableInstrument();
        }
    }

    private static boolean passes(IStructureElement<Object> element, Object machine, World world, int x, int y, int z) {
        try {
            return element.check(machine, world, x, y, z);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.debug("Projector capture could not check {} {} {}", x, y, z, e);
            return false;
        }
    }

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public static void visited(StructureElementVisitedEvent event) {
        if (!(event.getInstrumentIdentifier() instanceof ProjectorCapture capture) || event.getWorld() != capture.world)
            return;
        long position = CoordinatePacker.pack(event.getX(), event.getY(), event.getZ());
        // Most cells already matched during the site scan. Retain elements only for extra pieces.
        if (capture.known.contains(position)) {
            capture.confirmed.add(position);
            return;
        }
        capture.positions.add(position);
        capture.elements.add((IStructureElement<Object>) event.getElement());
    }
}
