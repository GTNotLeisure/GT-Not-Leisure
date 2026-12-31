package com.science.gtnl.common.projector;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.Test;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.science.gtnl.common.structureanimation.StructureAnimationStyle;

public class ProjectorPlanTest {

    private static ProjectorPlan loaded(ProjectorPlan plan) {
        ProjectorPlan loaded = new ProjectorPlan();
        loaded.readFromNBT(plan.writeToNBT());
        return loaded;
    }

    @Test
    void saveAndLoad() {
        ProjectorPlan plan = new ProjectorPlan();
        plan.machine = 21010;
        plan.master = 5;
        plan.hatchTier = 7;
        plan.setChannel("coil", 9);
        plan.setHatch(ProjectorPlan.pack(-88, 0, 176), 1234);
        plan.setHatch(ProjectorPlan.pack(12, -120, -3), 1234);
        plan.chooseCell(ProjectorPlan.pack(1, 2, 3), "minecraft:glass@0");
        plan.facing = ExtendedFacing.VALUES[17];
        plan.state = ProjectorPlan.State.LOCKED;
        plan.dimension = -1;
        plan.x = -30_000_000;
        plan.y = 200;
        plan.z = 29_999_999;
        plan.buildStyle = StructureAnimationStyle.SINGULARITY;
        plan.setStack(1, -4, 2);
        ProjectorPlan loaded = loaded(plan);
        assertEquals(plan.writeToNBT(), loaded.writeToNBT(), "a loaded plan saves the same again");
        assertEquals(plan.settings(), loaded.settings(), "the machine's settings survive");
        assertEquals(1234, loaded.hatchAt(ProjectorPlan.pack(-88, 0, 176)), "far hatches keep their spot");
        assertEquals(1234, loaded.hatchAt(ProjectorPlan.pack(12, -120, -3)), "hatches below the controller too");
        assertArrayEquals(
            plan.stackOffsets(new int[] { 0, 0, 0, 4, 4, 4 }),
            loaded.stackOffsets(new int[] { 0, 0, 0, 4, 4, 4 }));
    }

    @Test
    void hatchLimit() {
        ProjectorPlan plan = new ProjectorPlan();
        int stored = 0;
        for (int i = 0; i < ProjectorPlan.MAX_HATCHES + 10; i++)
            if (plan.setHatch(ProjectorPlan.pack(i % 200, i / 200, 0), 1)) stored++;
        assertEquals(ProjectorPlan.MAX_HATCHES, stored, "hatches past the limit are refused");
        assertTrue(plan.setHatch(ProjectorPlan.pack(0, 0, 0), 2), "a hatch already picked can still change");
        assertFalse(plan.setHatch(ProjectorPlan.pack(5000, 0, 0), 1), "a spot no structure reaches is refused");
        assertEquals(plan.settings(), loaded(plan).settings(), "a full plan loads whole");
    }

    @Test
    void brokenData() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Machine", -5);
        tag.setInteger("Master", 9999);
        tag.setString("State", "NOWHERE");
        tag.setInteger("Y", 9999);
        tag.setIntArray("StackCount", new int[] { 1 });
        ProjectorPlan plan = new ProjectorPlan();
        plan.readFromNBT(tag);
        assertFalse(plan.hasMachine());
        assertEquals(ProjectorPlan.MAX_MASTER, plan.master);
        assertEquals(ProjectorPlan.State.IDLE, plan.state);
        assertTrue(plan.y <= 255 && plan.copies() >= 1);
    }
}
