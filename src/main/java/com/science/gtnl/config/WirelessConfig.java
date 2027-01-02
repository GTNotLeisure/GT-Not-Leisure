package com.science.gtnl.config;

import com.gtnewhorizon.gtnhlib.config.Config;
import com.gtnewhorizon.gtnhlib.config.Config.Comment;
import com.gtnewhorizon.gtnhlib.config.Config.DefaultInt;
import com.gtnewhorizon.gtnhlib.config.Config.LangKey;
import com.gtnewhorizon.gtnhlib.config.Config.RangeInt;
import com.science.gtnl.ScienceNotLeisure;

@Config(
    modid = ScienceNotLeisure.MODID,
    category = "wireless",
    configSubDirectory = ConfigRegistry.DIRECTORY,
    filename = ConfigRegistry.GENERAL_FILE)
@Config.LangKeyPattern(pattern = ConfigRegistry.LANG_PATTERN, fullyQualified = true)
@Comment("ME Routing Terminal")
public class WirelessConfig {

    @Comment("Uplink limit per frequency. Lowering it only stops new uplinks.")
    @LangKey("gtnl.gui.config.wireless.maxentrancesperfrequency")
    @DefaultInt(4096)
    @RangeInt(min = 1)
    public static int maxEntrancesPerFrequency = 4096;
}
