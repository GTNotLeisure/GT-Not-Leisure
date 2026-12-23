package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.gtnewhorizon.structurelib.StructureEvent.StructureElementVisitedEvent;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.structureanimation.StructurePlaceLayers;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

@EventBusSubscriber
public class ProjectorCapture {

    public record Result(LongOpenHashSet blocks, boolean formed) {}

    private final World world;
    private final LongArrayList positions = new LongArrayList();
    private final List<IStructureElement<Object>> elements = new ArrayList<>();

    private ProjectorCapture(World world) {
        this.world = world;
    }

    // Testing elements again is slow, so known positions are trusted; pass only ones already checked.
    public static Result of(World world, int x, int y, int z, LongSet known) {
        LongOpenHashSet blocks = new LongOpenHashSet();
        Result nothing = new Result(blocks, false);
        if (!world.blockExists(x, y, z) || StructureLibAPI.isInstrumentEnabled()) return nothing;
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity base)
            || !(base.getMetaTileEntity() instanceof MTEMultiBlockBase machine)) return nothing;
        ProjectorCapture capture = new ProjectorCapture(world);
        StructureLibAPI.enableInstrument(capture);
        try {
            machine.checkStructure(true, base);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.debug("Projector capture of {} failed to finish", machine, e);
        } finally {
            StructureLibAPI.disableInstrument();
        }
        blocks.add(CoordinatePacker.pack(x, y, z));
        blocks.ensureCapacity(capture.positions.size() + 1);
        boolean checkedAgain = false;
        for (int i = 0; i < capture.positions.size(); i++) {
            long position = capture.positions.getLong(i);
            if (blocks.contains(position)) continue;
            if (known.contains(position)) {
                blocks.add(position);
                continue;
            }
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
            machine.checkStructure(true, base);
        } catch (RuntimeException e) {
            ScienceNotLeisure.LOG.debug("Projector capture of {} failed to reset", machine, e);
        }
        return new Result(blocks, machine.mMachine);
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
        capture.positions.add(CoordinatePacker.pack(event.getX(), event.getY(), event.getZ()));
        capture.elements.add((IStructureElement<Object>) event.getElement());
    }
}
