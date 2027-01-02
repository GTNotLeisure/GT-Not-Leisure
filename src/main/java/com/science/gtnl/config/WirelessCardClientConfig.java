package com.science.gtnl.config;

import com.gtnewhorizon.gtnhlib.config.Config;
import com.science.gtnl.ScienceNotLeisure;

@Config(
    modid = ScienceNotLeisure.MODID,
    category = "me_routing_terminal",
    configSubDirectory = ConfigRegistry.DIRECTORY,
    filename = ConfigRegistry.CLIENT_FILE)
@Config.ExcludeFromAutoGui
@Config.Comment("Screen options of the ME routing terminal. Change them on the settings page of its screen.")
public class WirelessCardClientConfig {

    @Config.Ignore
    public static final int MAX_COLUMNS = 4;

    public enum Layout {
        STACKED,
        SPLIT
    }

    public enum Order {
        TROUBLE,
        COUNT,
        NAME
    }

    public enum Height {
        AUTO,
        SMALL,
        MEDIUM,
        LARGE
    }

    @Config.Comment("STACKED opens the details below the pressed line, SPLIT opens them in a pane on the right.")
    @Config.DefaultEnum("STACKED")
    public static Layout layout = Layout.STACKED;

    @Config.Comment("Kinds of machines listed side by side.")
    @Config.DefaultInt(2)
    @Config.RangeInt(min = 1, max = MAX_COLUMNS)
    public static int columns = 2;

    @Config.Comment("Shows coordinates in the lists.")
    @Config.DefaultBoolean(true)
    public static boolean showCoordinates = true;

    @Config.Comment("Shows the recently opened devices above the list.")
    @Config.DefaultBoolean(true)
    public static boolean showRecent = true;

    @Config.Comment("Order of the listed kinds.")
    @Config.DefaultEnum("TROUBLE")
    public static Order order = Order.TROUBLE;

    @Config.Comment("Height of the window.")
    @Config.DefaultEnum("AUTO")
    public static Height height = Height.AUTO;

    @Config.Comment("How long highlighted blocks stay marked, in seconds.")
    @Config.DefaultInt(5)
    @Config.RangeInt(min = 1, max = 60)
    public static int highlightSeconds = 5;

    public static void save() {
        ConfigRegistry.save(WirelessCardClientConfig.class);
    }
}
