# Block Vision 2.0 (Forge 1.20.1)

Client-side mod. Outlines the blocks you pick, through terrain. Works with blocks from any mod.

Press **B** for the menu (V = quick on/off):
- Search every registered block (vanilla + modded) and click to select it.
- Click a block's color box to change its outline color.
- Style: Outline / Filled / Both. Optional tracers (lines from your crosshair), an info HUD
  (what was found + distance), "Hidden only" (skip blocks that are already visible), scan radius slider.
- Quick buttons: All ores, All chests, Select shown (adds everything matching your search), Clear all.
- Rescans every tick; the nearest highlights are always kept if there are too many.

## Build
Needs JDK 17. Easiest: download the Forge 1.20.1 MDK from files.minecraftforge.net,
copy this project's `src/`, `build.gradle`, `settings.gradle`, `gradle.properties` over the MDK's,
then run `./gradlew build`. The jar lands in `build/libs/`.

Settings are saved to `config/blockvision-client.toml`.
Note: many multiplayer servers treat this as cheating.
