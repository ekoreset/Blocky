package com.example.blockvision;

import java.util.List;

import net.minecraftforge.common.ForgeConfigSpec;

public class Config {
    public enum Style { OUTLINE, FILLED, BOTH }

    private static final ForgeConfigSpec.Builder B = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue ENABLED = B
            .comment("Master switch.")
            .define("enabled", true);

    public static final ForgeConfigSpec.IntValue RADIUS = B
            .comment("How far (in blocks) around you to scan.")
            .defineInRange("radius", 24, 4, 64);

    public static final ForgeConfigSpec.IntValue SCAN_INTERVAL = B
            .comment("Ticks between scans. 1 = rescan every tick (constant updates).")
            .defineInRange("scanIntervalTicks", 1, 1, 20);

    public static final ForgeConfigSpec.IntValue MAX_OUTLINES = B
            .comment("Max highlights drawn at once. The nearest ones are kept.")
            .defineInRange("maxOutlines", 3000, 100, 20000);

    public static final ForgeConfigSpec.EnumValue<Style> STYLE = B
            .comment("OUTLINE, FILLED or BOTH.")
            .defineEnum("style", Style.OUTLINE);

    public static final ForgeConfigSpec.BooleanValue TRACERS = B
            .comment("Draw lines from your crosshair to the nearest highlighted blocks.")
            .define("tracers", false);

    public static final ForgeConfigSpec.BooleanValue HUD = B
            .comment("Show a small on-screen list of what was found and how far away.")
            .define("infoHud", true);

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
