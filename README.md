# Block Vision 2.0 (Forge 1.20.1)

Client-side mod. Outlines the blocks you pick, through terrain. Works with blocks from any mod.

Press **B** for the menu (two tabs: Blocks and Settings; V = quick on/off):
- Search every registered block (vanilla + modded) and click to select it.
- Click a block's color box to change its outline color.
- Style: Outline / Filled / Both. Optional tracers (lines from your crosshair),
  floating "7x Diamond Ore (23m)" labels over each group, "Hidden only" (skip blocks that are already visible), scan radius in chunks (+ full-height option).
- Quick buttons: All ores, All chests, Select shown (adds everything matching your search), Clear all.
- Fast: results are cached per chunk and refreshed in small time slices (near chunks every 2 ticks,
  far ones less often), and only redrawn/regrouped when something changed. Tune with `scanBudgetMs`.
- If too many blocks match, the nearest highlights are always kept.

## Extended reach (client-side)
The menu has an "Extended reach" toggle and a Reach slider (4 to 6 blocks, applies to blocks, chests, doors AND mobs).
Vanilla is 4.5 blocks / 3 for mobs. This mod is client-only: it never needs to be on the server.
Servers accept interactions up to roughly 6 blocks, so 6 is the useful maximum; servers with anti-cheat may flag it.

## Build
Needs JDK 17. Easiest: download the Forge 1.20.1 MDK from files.minecraftforge.net,
copy this project's `src/`, `build.gradle`, `settings.gradle`, `gradle.properties` over the MDK's,
then run `./gradlew build`. The jar lands in `build/libs/`.

Everything is saved to `config/blockvision-client.toml`.
Note: many multiplayer servers treat this as cheating.
