package com.science.gtnl.common.machine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.item.ItemStack;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

public class MachineRegistry {

    private static final List<IMetaTileEntity> machines = new ArrayList<>();

    private MachineRegistry() {}

    public static ItemStack register(IMetaTileEntity machine) {
        ItemStack stack = machine.getStackForm(1L);
        machines.add(machine);
        return stack;
    }

    public static List<IMetaTileEntity> getMachines() {
        return Collections.unmodifiableList(machines);
    }
}
