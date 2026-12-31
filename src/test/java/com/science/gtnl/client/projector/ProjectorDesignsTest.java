package com.science.gtnl.client.projector;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;
import com.science.gtnl.common.projector.ProjectorPlan;

import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

public class ProjectorDesignsTest {

    private static final int MACHINE = 21010, OTHER = 21011;

    @TempDir
    private Path directory;

    // Two machines need two classes, as a machine is found again by its class.
    private static void install(int machine) {
        GregTechAPI.METATILEENTITIES[machine] = (IMetaTileEntity) Proxy.newProxyInstance(
            IMetaTileEntity.class.getClassLoader(),
            new Class<?>[] { IMetaTileEntity.class, IConstructable.class,
                machine == MACHINE ? Runnable.class : Cloneable.class },
            (proxy, method, arguments) -> null);
    }

    @BeforeEach
    void installMachines() {
        install(MACHINE);
        install(OTHER);
    }

    @AfterEach
    void removeMachines() {
        GregTechAPI.METATILEENTITIES[MACHINE] = GregTechAPI.METATILEENTITIES[OTHER] = null;
    }

    // Reads the file again, like a new start of the game.
    private ProjectorDesigns designs() {
        return new ProjectorDesigns(
            directory.resolve("new/designs.dat")
                .toFile());
    }

    private static ProjectorPlan plan(int machine, int tier) {
        ProjectorPlan plan = new ProjectorPlan();
        plan.machine = machine;
        plan.hatchTier = tier;
        plan.setChannel("coil", 9);
        plan.setHatch(ProjectorPlan.pack(-88, 0, 176), MACHINE);
        plan.chooseCell(ProjectorPlan.pack(1, 2, 3), "minecraft:glass@0");
        return plan;
    }

    @Test
    void keepsBuilt() {
        ProjectorPlan plan = plan(MACHINE, 7);
        plan.setStack(0, 4, 2);
        plan.x = 1234;
        designs().built(plan);
        ProjectorPlan known = designs().find(MACHINE);
        assertEquals(plan.settings(), known.settings(), "tiers, hatches and blocks survive a restart");
        assertFalse(known.isStacked(), "the number of copies belongs to one job");
        assertEquals(0, known.x, "so does the place");
        assertNull(designs().find(OTHER), "other machines have no design");
    }

    @Test
    void editsStayInMemory() {
        ProjectorDesigns designs = designs();
        designs.built(plan(MACHINE, 7));
        designs.edited(plan(MACHINE, 3));
        assertEquals(3, designs.find(MACHINE).hatchTier, "the last edit comes back first");
        assertEquals(7, designs().find(MACHINE).hatchTier, "an edit alone never replaces what was built");
        ProjectorPlan pending = plan(MACHINE, 5);
        ProjectorPlan plain = new ProjectorPlan();
        plain.machine = MACHINE;
        designs.edited(plain);
        designs.built(pending);
        assertEquals(
            plain.settings(),
            designs.find(MACHINE)
                .settings(),
            "a late build keeps the newer draft");
        assertEquals(
            pending.settings(),
            designs().find(MACHINE)
                .settings(),
            "the completed build survives a restart");

        designs.edited(plan(MACHINE, 4));
        designs.built(plan(MACHINE, 4));
        designs.built(plan(MACHINE, 6));
        assertEquals(6, designs.find(MACHINE).hatchTier, "a matching build clears the draft");
    }

    @Test
    void forgets() {
        ProjectorDesigns designs = designs();
        designs.built(plan(MACHINE, 7));
        designs.built(plan(OTHER, 7));
        designs.remove(MACHINE);
        ProjectorPlan plain = new ProjectorPlan();
        plain.machine = OTHER;
        designs.built(plain);
        assertNull(designs().find(MACHINE), "a cleared design is gone after a restart too");
        assertNull(designs().find(OTHER), "building with the defaults leaves nothing to restore");
    }

    @Test
    void missingMod() {
        designs().built(plan(MACHINE, 7));
        GregTechAPI.METATILEENTITIES[MACHINE] = null;
        designs().built(plan(OTHER, 7));
        install(MACHINE);
        assertEquals(7, designs().find(MACHINE).hatchTier, "the design waits for its mod to come back");
    }

    @Test
    void brokenFile() throws IOException {
        designs().built(plan(MACHINE, 7));
        Path file = directory.resolve("new/designs.dat");
        byte[] damaged = { 1, 2, 3 };
        Files.write(file, damaged);
        ProjectorDesigns designs = designs();
        assertNull(designs.find(MACHINE), "a broken file is ignored");
        designs.built(plan(MACHINE, 4));
        assertEquals(4, designs.find(MACHINE).hatchTier, "new builds remain available in memory");
        assertArrayEquals(damaged, Files.readAllBytes(file), "a failed load protects the original file");
    }
}
