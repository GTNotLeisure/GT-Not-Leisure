package com.science.gtnl.config;

import com.gtnewhorizon.gtnhlib.config.Config;
import com.science.gtnl.ScienceNotLeisure;

@Config(
    modid = ScienceNotLeisure.MODID,
    category = "nac_chat",
    configSubDirectory = ConfigRegistry.DIRECTORY,
    filename = "nac_chat")
@Config.LangKeyPattern(pattern = ConfigRegistry.LANG_PATTERN, fullyQualified = true)
public class NacChatConfig {

    @Config.Sync
    @Config.DefaultBoolean(false)
    @Config.Comment("Enable NAC chat using the server's player and observation access lists in nac-providers.json.")
    public static boolean enabled;

    @Config.Reloadable("runtime")
    @Config.DefaultBoolean(false)
    @Config.LangKey("gtnl.gui.config.nac_chat.default_nearby")
    public static boolean defaultNearby;

    @Config.Reloadable("runtime")
    @Config.DefaultBoolean(false)
    @Config.LangKey("gtnl.gui.config.nac_chat.default_thinking")
    public static boolean defaultThinking;

    @Config.Reloadable("runtime")
    @Config.DefaultInt(2)
    @Config.RangeInt(min = 0, max = 100)
    public static int retries = 2;

    @Config.Reloadable("runtime")
    @Config.DefaultInt(3)
    @Config.RangeInt(min = 1, max = 60)
    @Config.LangKey("gtnl.gui.config.nac_chat.retry_seconds")
    public static int retrySeconds = 5;

    @Config.Reloadable("runtime")
    @Config.DefaultInt(512)
    @Config.RangeInt(min = 0, max = 65536)
    public static int radius = 512;

    @Config.Reloadable("runtime")
    @Config.DefaultInt(512)
    @Config.RangeInt(min = 0, max = 32767)
    @Config.LangKey("gtnl.gui.config.nac_chat.display_nbt_bytes")
    public static int displayNbtBytes = 512;
}
