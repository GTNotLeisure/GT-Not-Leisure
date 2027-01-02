package com.science.gtnl.common.wireless;

public class WirelessCardActions {

    public static final int TOGGLE_AUTO = 2;
    public static final int REFRESH = 3;
    public static final int CYCLE_VISUALISATION = 9;
    public static final int TOGGLE_PAUSE = 10;
    public static final int HIGHLIGHT = 40;
    public static final int TELEPORT = 50;
    public static final int TOGGLE_GROUPING = 61;
    public static final int SET_VISUALISATION = 62;
    public static final int RENAME_GROUP = 63;
    public static final int RENAME_DEVICE = 64;
    public static final int RENAME_CLUSTER = 65;
    public static final int TOGGLE_MACHINE_PAUSE = 66;
    public static final int OPEN_DEVICE = 80;

    private WirelessCardActions() {}

    public static boolean needsTarget(int action) {
        return action == TOGGLE_PAUSE || action == HIGHLIGHT || action == TELEPORT || action == RENAME_CLUSTER;
    }
}
