# Phase 1.1 — independent artwork, blank slots, no image shadows

**Based on the Phase 1 source project and the uploaded `jei + inventory.json`.**

## Changes

- `/jei` always uses `GridRenderOrder.LAYER_MAJOR`; the old system-property fallback was removed.
- Deleted `inventory_static_panel.json`, `jei_static_panel.json`, and all eight `strip_*.png` textures (three inventory, five JEI). Removed the Python strip generators and the corresponding installer entries.
- `DemoPackResources.install()` cleans previously deployed strip assets from `plugins/DialoGui/demo-pack`. The ZIP assembly also omits the obsolete files if an external pack directory contains them.
- `A` cells remain **metadata only**, identifying the four live inventory overlay regions. An empty `ItemStack` produces an empty string: **no barrier or placeholder sprite**. Occupied slots show their actual icons and stacks, read-only.
- `GridLayerBuilder.renderSize(char, width, height)` and `GridScene` now support per-token image bounds. Large custom PNG brushes render at their intrinsic dimensions; the `P` background uses **52×72** rather than the layer's 16×16 tile size. Other 16px slots keep the layer size.
- Disable Minecraft text shadows on image glyphs for editor brushes, blob tilesets, sprite items, legacy inventory artwork and generated item icons. Ordinary text label styling is not forcibly changed.
- Importing the editor JSON regenerates only editable brush textures/fonts; it **does not flatten** any visual layers. The original 17 layer JSON remains unmodified.

## Verification performed

- Python integration suite: **26/26 passed** including no-slice and empty-slot checks.
- Standalone JS editor suite: **58/58 passed**; editor bundle consistency check passed.
- `tools/test_jei_player_inventory.py` asset/slot mapping smoke check passed.
- Isolated Kotlin 1.9 syntax+geometry smoke checks for the changed core renderer, using local stubs (not a substitute for Kotlin 2.4, JDK 25, or Paper 26.3).

## Still required in Minecraft

1. Build `./gradlew.bat clean build runServer` using **JDK 25**, and check for compilation/runtime issues.
2. Run `/jei` with an **empty inventory**: gray item slots should be blank, with no red barrier markers. The large black player-preview background should occupy the same region as the supplied design.
3. Put distinctive items in the hotbar, storage, armor and offhand, reopen `/jei`, and check icon positioning, counts and hover/click functionality.
4. Verify PNG borders and icons have **no duplicate dark drop-shadow silhouettes**, including GUI scales 2, 3 and 4.
5. Test JEI page navigation, search, clear, and clicking an item to inspect/filter; compare against the screenshot reference.
6. Inspect `plugins/DialoGui/resourcepack.zip`: no `inventory_static/`, `jei_static/`, or `*_static_panel.json` entries should exist.

The core rendering remains shader-free. Minecraft client appearance and JDK 25/Paper compilation have not been independently verified in this environment.
