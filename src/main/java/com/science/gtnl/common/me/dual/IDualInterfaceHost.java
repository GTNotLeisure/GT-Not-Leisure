package com.science.gtnl.common.me.dual;

import com.glodblock.github.inventory.IDualHost;

import com.science.gtnl.common.me.ISuperInterfaceHost;
import com.science.gtnl.utils.enums.GuiType;

public interface IDualInterfaceHost extends ISuperInterfaceHost, IDualHost {

    @Override
    default GuiType getInterfaceGui() {
        return GuiType.SuperDualInterfaceGUI;
    }
}
