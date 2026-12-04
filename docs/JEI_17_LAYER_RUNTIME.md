# Experimental Phase 1 — uploaded 17-layer Inventory + JEI runtime

## Source of truth

`src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json` and `examples/editor/inventory_jei_live_source.json` are identical copies of the uploaded `jei + inventory.json`. The project contains 17 distinct source layers:

- 9 inventory graphic layers (panel, slot frames, arrow, player background, etc.)
- 4 inventory item placeholder layers (`A` means a **live item position**, not an icon)
- 3 JEI visual layers (header, panel, search/footer)
- 1 JEI catalog item layer (8 columns × 14 rows)

The editor's 112 catalog sample items and the extra `A` sample definition remain in the source file for editability. They are *not* the runtime contents of the player inventory. The runtime keeps those graphic layers distinct from the 41 live item positions. It validates the absolute pixel geometry before building the dialog.

## Inventory mapping

| Layer | Bukkit source | Slots | First absolute XY |
|---|---|---:|---|
| Armor Items | Helmet, chestplate, leggings, boots | 4 | (8,80) |
| Offhand Item | `itemInOffHand` | 1 | (78,134) |
| Inventory Items | `PlayerInventory.getItem(9..35)` | 27 | (8,154) |
| Hotbar Items | `PlayerInventory.getItem(0..8)` | 9 | (8,210) |

`PlayerInventorySnapshot.capture(player.inventory)` is called on `/jei` open and on navigation, search/filter and return actions. This is a **read-only** live snapshot of each player's item **types and stack counts**; it neither copies items into a Bukkit inventory nor mutates their actual inventory. It does not yet reproduce per-instance custom item model data, dye colors, durability bars, enchantment glints, display names, or lore as item graphics.

## JEI interactions

- The previous/next buttons, page indicator, text-search action and clear-search action remain tied to the uploaded editor positions.
- The catalog contains up to 112 current-registry items per page.
- Search filters item registry IDs (not yet translated or localized names).
- Hover shows the item name/ID.
- **Clicking a JEI catalog icon** opens an item-inspection dialog with the registry ID and buttons for **Back to JEI** (same query/page) and **Filter to this item** (search that item).
- Inventory item icons show read-only hover details and stack amounts. They are not movable, draggable, or editable through the dialog.
- Recipe trees, uses, shift-click transfer, creative-item grants, and continuous in-place refresh are not implemented. A Paper Dialog is not a native inventory container.

## Experimental independent-layer renderer

**Enabled by default** in this experimental ZIP. Instead of referring to `inventory_static_panel` and `jei_static_panel`, `ImportedJeiProjectLayout.create(..., independentLayers = true)` emits original per-layer textures and autotile commands. The Kotlin grid uses `GridRenderOrder.LAYER_MAJOR` so background layers are emitted before live icons regardless of their source row. JEI and inventory icon fonts use row-specific absolute Y shifts, including shifts beyond 128px. Text labels use absolute font positioning too.

The existing row-major static-strip fallback remains available for comparison. To select it, pass this **JVM argument to the Paper server process**:

```
-Ddialogui.independentLayers=false
```

This is a *server JVM argument*, **not** a Gradle command-line option. Place it in your Paper run configuration's VM options / JVM args and restart the server. Omitting it selects the experimental independent mode.

**Important:** The static-strip PNGs remain in the resource-pack source for the fallback, but the independent path does not reference them. The experiment does **not** claim that all 17 source layers are editable through runtime Kotlin APIs yet, only that their original geometry is retained and rendered without precomposing backgrounds on the independent path. Fully generalized nested GUI/component APIs remain later phases.

## Test locally

1. Build against JDK 25 and the same Paper development bundle used in Phase 0: `./gradlew clean build` (`.\gradlew.bat clean build` on Windows).
2. Replace the plugin JAR, restart the Paper server, accept the regenerated resource pack, and run `/jei`.
3. Compare the inventory panel and JEI panel against the supplied editor screenshot: alignment, overlapping tiles, z-order, glyph bounds, label positions, and resource-pack download time.
4. Fill 9 hotbar slots, several inventory slots, armor and offhand with different items and stack amounts. Reopen `/jei` and verify the correct item in each location and no barrier placeholders.
5. Hover JEI items; click a catalog icon, use **Back to JEI**, **Filter to this item**, page navigation, search and clear-search.
6. Change an inventory slot while the dialog is closed; reopen to check it refreshes. Compare behavior for two different players.
7. If background layers cover icons, callbacks do not register, text is displaced or loading fails, retry with the JVM fallback flag above and capture logs/screenshots for both paths.

## Verification performed in this environment

- Python integration suite: **26/26 passing**.
- Browser editor standalone: **58/58 passing**.
- Browser editor modular: **58/58 passing**.
- Editor bundle consistency, resource-pack manifest, PNG/font references, and placeholder/slot coordinates: passing.
- Kotlin/JVM source includes a new layer-major icon callback unit test, **not run** here.
- **Not verified:** complete Kotlin compile with JDK 25/Paper 26.3 and actual Minecraft client drawing/click behavior. The current environment provides JDK 21 only.

Treat the layer-major result as an experimental renderer candidate until those final checks pass.
