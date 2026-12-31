package com.science.gtnl.config;

import com.gtnewhorizon.gtnhlib.config.Config;
import com.gtnewhorizon.gtnhlib.config.Config.Comment;
import com.gtnewhorizon.gtnhlib.config.Config.DefaultBoolean;
import com.gtnewhorizon.gtnhlib.config.Config.DefaultDouble;
import com.gtnewhorizon.gtnhlib.config.Config.DefaultInt;
import com.gtnewhorizon.gtnhlib.config.Config.LangKey;
import com.gtnewhorizon.gtnhlib.config.Config.Name;
import com.gtnewhorizon.gtnhlib.config.Config.RangeInt;
import com.gtnewhorizon.gtnhlib.config.Config.RequiresMcRestart;
import com.gtnewhorizon.gtnhlib.config.Config.Sync;
import com.science.gtnl.ScienceNotLeisure;

@Config(
    modid = ScienceNotLeisure.MODID,
    category = "machine",
    configSubDirectory = ConfigRegistry.DIRECTORY,
    filename = ConfigRegistry.MACHINE_FILE)
@Config.LangKeyPattern(pattern = ConfigRegistry.LANG_PATTERN, fullyQualified = true)
@Sync
@Comment("Machine section")
public class MachineConfig {

    @Comment("Default energy consumption per operation (in AE/t)")
    @LangKey("gtnl.gui.config.machine.beam_former_energy_consume")
    @DefaultDouble(10)
    public static double beamFormerEnergyConsume = 10;

    @Comment("Default maximum beam length (in blocks)")
    @LangKey("gtnl.gui.config.machine.beam_former_length")
    @DefaultInt(256)
    public static int beamFormerLength = 256;

    @Comment("Allow interaction with machines from their main facing (similar to GTM behavior)")
    @LangKey("gtnl.gui.config.machine.allow_main_facing_interaction")
    @DefaultBoolean(false)
    public static boolean allowMainFacingInteraction = false;

    @Comment("Set Machine Can Use Laser Hatch")
    @DefaultBoolean(false)
    public static boolean enableLaserHatch = false;

    @Comment("Enable Purification Plant Buff, add Wireless mode and max long parallels")
    @DefaultBoolean(false)
    @RequiresMcRestart
    public static boolean enablePurificationPlantBuff = false;

    @Comment("Enable Output Change Function")
    @DefaultBoolean(true)
    @RequiresMcRestart
    public static boolean enableRecipeOutputChance = true;

    @Comment("Enable Void Miner Tweak, allows you to override target dimension that Void Miner mines")
    @DefaultBoolean(true)
    public static boolean enableVoidMinerTweak = true;

    @Comment("Change Recipe Item Output, like QFT")
    @DefaultDouble(2.5)
    public static double recipeOutputChance = 2.5;

    @Name("bee_breeder")
    @LangKey("gtnl.gui.config.machine.bee_breeder")
    public static final BeeBreeder bee_breeder = new BeeBreeder();

    @Sync
    @Comment("Large Bee Breeder")
    public static class BeeBreeder {

        @Comment({ "Optional overrides for automatic bee tiers: species UID=HV, EV, IV, LuV, ZPM, UV or UHV.",
            "Leave empty to use breeding depth, parent tiers, foundation materials and GT comb processing tiers.",
            "Each three breeding generations adds one tier. Overrides also affect descendant tiers.",
            "Missing or disabled species are ignored. Duplicate UIDs use the last valid entry. Restart to apply." })
        @LangKey("gtnl.gui.config.machine.bee_breeder.species_voltage_overrides")
        @RequiresMcRestart
        public String[] speciesVoltageOverrides = {};

    }

    @Name("crop_breeder")
    @LangKey("gtnl.gui.config.machine.crop_breeder")
    public static final CropBreeder crop_breeder = new CropBreeder();

    @Sync
    @RequiresMcRestart
    @Comment("Large Crop Breeder")
    public static class CropBreeder {

        @Comment("Success percentages for breeding grades 1 to 5, independent of machine voltage.")
        @Config.DefaultIntList({ 100, 80, 60, 40, 20 })
        @Config.RangeInt(min = 0, max = 100)
        @Config.LangKey("gtnl.gui.config.machine.crop_breeder.tier_chances")
        public int[] tierChances = { 100, 80, 60, 40, 20 };

        @Comment({ "Per-crop overrides: CropsNH registry ID=percent (0-100).",
            "Invalid entries are ignored. The last valid entry wins." })
        @Config.DefaultStringList({})
        @Config.LangKey("gtnl.gui.config.machine.crop_breeder.crop_overrides")
        public String[] cropOverrides = {};

        @Comment({ "Seed improvement: chance (%) that the selected stat rises by 1 each run.",
            "Should exceed washDecreaseChance so stats trend upward." })
        @Config.DefaultInt(55)
        @Config.RangeInt(min = 0, max = 100)
        @Config.LangKey("gtnl.gui.config.machine.crop_breeder.wash_increase_chance")
        public int washIncreaseChance = 55;

        @Comment({ "Seed improvement: chance (%) that the selected stat drops by 1 each run.",
            "The remaining chance leaves it unchanged. Maxed stats never drop." })
        @Config.DefaultInt(15)
        @Config.RangeInt(min = 0, max = 100)
        @Config.LangKey("gtnl.gui.config.machine.crop_breeder.wash_decrease_chance")
        public int washDecreaseChance = 15;
    }

    public static final QuantumComputer quantum_computer = new QuantumComputer();

    @Comment("Quantum Computer")
    public static class QuantumComputer {

        @Comment("Maximum size allowed for a Quantum Computer multiblock structure")
        @RangeInt(min = 3)
        @DefaultInt(7)
        public int maxMultiblockSize = 7;

        @Comment("Maximum number of multi threader allowed in a Quantum Computer")
        @RangeInt(min = 1)
        @DefaultInt(1)
        public int maxMultiThreader = 1;

        @Comment("Maximum number of data entangler allowed in a Quantum Computer")
        @RangeInt(min = 1)
        @DefaultInt(1)
        public int maxDataEntangler = 1;

        @Comment("Log the step breakdown of every quantum crafting calculation")
        @DefaultBoolean(false)
        public boolean enableCalculationLog = false;

        @Comment("Log stage timings and counters of every quantum crafting calculation")
        @DefaultBoolean(false)
        public boolean enableCalculationPerformanceLog = false;

        @Comment("Seconds of calculation time a quantum crafting plan with missing items may spend on trying alternative patterns one by one, after which the best plan found so far is kept. 0 never tries them")
        @RangeInt(min = 0)
        @DefaultInt(5)
        public int calculationFallbackSeconds = 5;

        @Comment("Seconds of calculation time one quantum crafting calculation may take on a dedicated server before it fails, like MaxCraftingSteps of AE2. 0 disables the limit")
        @RangeInt(min = 0)
        @DefaultInt(30)
        public int calculationLimitSeconds = 30;
    }

    public static final MeteorMiner meteor_miner = new MeteorMiner();

    @Comment("Meteor Miner")
    public static class MeteorMiner {

        @Comment("Set the Meteor Miner how many every cycle break a block")
        @DefaultInt(1)
        @RequiresMcRestart
        public int meteorMinerMaxBlockPerCycle = 1;

        @Comment("Set the Meteor Miner how many every cycle break row blocks")
        @DefaultInt(1)
        @RequiresMcRestart
        public int meteorMinerMaxRowPerCycle = 1;
    }

    public static final ArtificialStar artificial_star = new ArtificialStar();

    @Comment("Artificial Star")
    public static class ArtificialStar {

        @Comment("Set the power generation of EU Every Depleted Excited Naquadah FuelRod")
        @DefaultInt(4125000)
        @RequiresMcRestart
        public int euEveryDepletedExcitedNaquadahFuelRod = 4125000;

        @Comment("Open RenderDefaultArtificialStar rendering")
        @Name("EnableDefaultRender")
        @DefaultBoolean(true)
        public boolean enableRenderDefaultArtificialStar = true;

        @Comment("Set the power generation of EU Every Enhancement Core")
        @DefaultInt(100)
        @RequiresMcRestart
        public int euEveryEnhancementCore = 100;

        @Comment("Set secondsOfArtificialStarProgressCycleTime running time")
        @DefaultDouble(6.4)
        public double secondsOfArtificialStarProgressCycleTime = 6.4;
    }

    public static final EternalWorkshop eternal_gregtech_workshop = new EternalWorkshop();

    @Comment("Eternal Workshop")
    public static class EternalWorkshop {

        @Comment("Enable Eternal GregTech Workshop Spiral Render, like DNA")
        @DefaultBoolean(false)
        public boolean spiralRender = false;
    }

    public static final PortalAlfheim portal_to_alfheim = new PortalAlfheim();

    @Comment("Portal Alfheim")
    public static class PortalAlfheim {

        @Comment("Setting this to false will reduce the Portal To Alfheim explosion to little more then a tnt blast")
        @DefaultBoolean(true)
        public boolean bigBoom = true;
    }

    public static final Projector projector = new Projector();

    @Comment("Multiblock projector")
    public static class Projector {

        @Comment("Maximum active or unsettled projector orders per player across networks.")
        @LangKey("gtnl.gui.config.machine.projector_player_orders")
        @DefaultInt(4)
        @RangeInt(min = 1, max = 32)
        public int ordersPerPlayer = 4;

        @Comment("Maximum active or unsettled projector orders per ME security network.")
        @LangKey("gtnl.gui.config.machine.projector_network_orders")
        @DefaultInt(32)
        @RangeInt(min = 1, max = 32)
        public int ordersPerNetwork = 32;

        @Comment("Maximum number of cells in a projector job, including stacked copies. Independent of the per-tick budget.")
        @LangKey("gtnl.gui.config.machine.projector_structure_limit")
        @DefaultInt(2_500_000)
        @RangeInt(min = 1, max = 4_000_000)
        @RequiresMcRestart
        public int structureBlockLimit = 2_500_000;

        @Comment("Shared projector time limit per server tick in milliseconds. Non-positive values use the available tick time.")
        @LangKey("gtnl.gui.config.machine.projector_place_budget")
        @DefaultInt(-1)
        @RangeInt(min = -1, max = 40)
        public int placeBudgetMillis = -1;

        @Comment("Maximum cells per build or replacement per tick. Non-positive values use the shared time budget only.")
        @LangKey("gtnl.gui.config.machine.projector_place_limit")
        @DefaultInt(-1)
        @RangeInt(min = -1)
        public int placeBatchLimit = -1;

        @Comment("Maximum cells per dismantle or undo per tick. Non-positive values use the shared time budget only.")
        @LangKey("gtnl.gui.config.machine.projector_dismantle_limit")
        @DefaultInt(-1)
        @RangeInt(min = -1)
        public int dismantleBatchLimit = -1;

        @Comment("Projector auto-build: whether players may build structures with the projector on this server")
        @LangKey("gtnl.gui.config.machine.projector_build_enabled")
        @DefaultBoolean(true)
        public boolean buildEnabled = true;

        @Comment("Projector auto-build: furthest a player may stand from the structure to build it (in blocks), 0 for no limit")
        @LangKey("gtnl.gui.config.machine.projector_build_range")
        @DefaultInt(64)
        @RangeInt(min = 0, max = 1024)
        public int buildRange = 64;
    }
}
