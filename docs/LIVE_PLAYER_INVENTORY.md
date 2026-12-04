# Live player inventory in `/jei`

`JeiDemoDialog` now displays a **read-only snapshot** of the opening player's own
inventory alongside the existing live JEI browser. The custom inventory artwork,
slot positions and JEI panel are derived from
`src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json`, rather
than rebuilding the layout by hand.

## Slot mapping

| Editor layer | Current starting GUI position | PlayerInventory source |
| --- | --- | --- |
| Inventory / Armor Slots | (8, 80), 1 x 4 | helmet, chestplate, leggings, boots (top-down) |
| Inventory / Offhand Slot | (78, 134), 1 x 1 | `itemInOffHand` |
| Inventory / Inventory | (8, 154), 9 x 3 | `getItem(9)` through `getItem(35)` |
| Inventory / Hotbar | (8, 210), 9 x 1 | `getItem(0)` through `getItem(8)` |

Each slot's material ID and stack count are captured from `PlayerInventory` on
the server thread when the player runs `/jei` or navigates/searches. Item icons
come from the JEI's existing `VanillaItemIcons` resource-pack atlas; missing or
empty slots are blank. Occupied slots show a material/quantity hover tooltip,
and stacks with more than one item display a count.

**This is not a native Bukkit inventory container.** The visual slot overlays
do not move items, provide drag-and-drop or expose click-based item operations.
An already-open dialog is a snapshot; reopening, paging, or searching takes a
fresh snapshot. The icons represent the item's **default type/model**; unique
per-stack custom models, enchant glints, item components and custom names are
not yet rendered precisely as the player's client would render them.

## Render order

The Kotlin `ROW_MAJOR` renderer interleaves text output by row. Printing
background panel glyphs on later rows can overwrite icons painted earlier.
To prevent this, `tools/import_jei_project.py` now bakes the nine inventory
artwork layers and JEI's static background into vertically positioned PNG
strips, all emitted on the first output text row. Visible positions and
original editable JSON data remain unchanged. The actual item icons remain
live and are drawn on subsequent rows.

The icon atlas is not duplicated for different row offsets; `VanillaItemIcons`
registers additional bitmap font definitions with shifted ascents for armor,
offhand, storage and hotbar. A resource-pack warmup also registers fonts used
for quantity labels before the ZIP is written.

## Updating the layout

From the project directory:

```sh
python tools/import_jei_project.py examples/editor/inventory_jei_live_source.json
python tools/test_jei_player_inventory.py
node --test tests/editor/GridEditor.test.cjs
```

The importer refreshes the JSON resource, static PNG strips, font definitions
and the bundled-resource manifest. If the layout's slot coordinates change,
they will be read from the new JSON without changing Kotlin's hardcoded X/Y
positions. The supported slot shapes are 1x4 armor, 1x1 offhand, 9x3 storage,
and 9x1 hotbar.

Build/deploy with Java 25 and Paper 26.3, then replace the plugin JAR, restart
the server and allow Minecraft to load the newly served resource pack. A full
server/in-game test was not available in the build environment used for this
change; local tests check editor and imported assets plus isolated Kotlin syntax.
