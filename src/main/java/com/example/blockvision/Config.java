package com.example.blockvision;

import java.util.List;

import net.minecraftforge.common.ForgeConfigSpec;

public class Config {
    public enum Style { OUTLINE, FILLED, BOTH }

    private static final ForgeConfigSpec.Builder B = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue ENABLED = B
            .comment("Master switch.")
            .define("enabled", true);

    public static final ForgeConfigSpec.IntValue RADIUS_CHUNKS = B
            .comment("How far to scan, in chunks, around the chunk you are standing in.")
            .defineInRange("radiusChunks", 3, 1, 16);

    public static final ForgeConfigSpec.BooleanValue FULL_HEIGHT = B
            .comment("true = scan the whole height of every chunk in range (finds deep ores from the surface).",
                    "false = only scan the same number of chunks up and down as the radius.")
            .define("fullHeight", true);

    public static final ForgeConfigSpec.IntValue TRACER_COUNT = B
            .comment("Max number of tracer lines (one per nearby cluster of blocks).")
            .defineInRange("tracerCount", 15, 1, 60);

    public static final ForgeConfigSpec.IntValue SCAN_BUDGET_MS = B
            .comment("Max milliseconds per tick spent scanning chunks. Lower = smoother game, slower updates far away.",
                    "Nearby chunks refresh every 2 ticks, mid-range every 10, far chunks every 30.")
            .defineInRange("scanBudgetMs", 3, 1, 20);

    public static final ForgeConfigSpec.IntValue SCAN_INTERVAL = B
            .comment("Run a scan pass every N ticks. 1 = every tick (recommended).")
            .defineInRange("scanIntervalTicks", 1, 1, 20);

    public static final ForgeConfigSpec.IntValue MAX_OUTLINES = B
            .comment("Max highlights drawn at once. The nearest ones are kept.")
            .defineInRange("maxOutlines", 3000, 100, 20000);

    public static final ForgeConfigSpec.BooleanValue REACH_ENABLED = B
            .comment("Extended interaction reach (client-side).")
            .define("reachEnabled", true);

    public static final ForgeConfigSpec.DoubleValue REACH_DISTANCE = B
            .comment("Total reach in blocks, for blocks AND mobs. Vanilla: 4.5 blocks / 3 for mobs.",
                    "Servers only accept interactions up to about 6 blocks, so 6 is the useful maximum.")
            .defineInRange("reachDistance", 5.0, 4.0, 6.0);

    public static final ForgeConfigSpec.EnumValue<Style> STYLE = B
            .comment("OUTLINE, FILLED or BOTH.")
            .defineEnum("style", Style.OUTLINE);

    public static final ForgeConfigSpec.BooleanValue TRACERS = B
            .comment("Draw lines from your crosshair to the nearest highlighted blocks.")
            .define("tracers", false);

    public static final ForgeConfigSpec.BooleanValue LABELS = B
            .comment("Floating labels over each group of blocks, e.g. \"7x Diamond Ore (23m)\".")
            .define("labels", true);

    public static final ForgeConfigSpec.BooleanValue HIDDEN_ONLY = B
            .comment("Only highlight blocks that are fully buried (no exposed face).")
            .define("hiddenOnly", false);

    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> TARGETS = B
            .comment("Selected blocks. Normally edited via the in-game menu (default key B).",
                    "Entries are block ids like \"minecraft:chest\" (any mod) or tags like \"#forge:ores\".")
            .defineListAllowEmpty("targets",
                    List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:ancient_debris"),
                    o -> o instanceof String);

    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> COLORS = B
            .comment("Custom colors, written as \"modid:block=RRGGBB\". Edited via the menu.")
            .defineListAllowEmpty("colors", List.<String>of(), o -> o instanceof String);

    public static final ForgeConfigSpec SPEC = B.build();
}
