# Inventory + JEI editor/runtime alignment

The user's `jei + inventory.json` supplied on 2026-11-05 is byte-for-byte identical
to the bundled runtime resource and `examples/editor/inventory_jei_live_source.json`.
SHA-256: `df4a349bbb3dcc101966ee7f25da01ed6c3bb5244229dc1f97e00777ef2349f9`.
The differences were introduced by the runtime adapter, not a stale export.

## Corrections

- Removed the extra +1px X/Y offset from all six inventory slot-background layers.
  The editor centers the native 18×18 slot brush in the 18×18 cell, so its top-left
  is the original cell origin. Live 16×16 items remain inset by one pixel.
- Use every custom brush's configured dimensions, matching editor `textureSize()`.
  The crafting arrow is now 18×18 instead of 16×16. The 52×72 player background
  retains its existing size and position.
- Use the same absolute icon-row centering for player slots and the JEI catalog.
  The first JEI icon's top is Y=25, not Y=23.
- Place imported labels at the editor's saved Y coordinate and floor centered
  horizontal positions to whole GUI pixels. The previous button-centering path
  put text two pixels lower and could introduce half-pixel X offsets.

All 17 source layers and original JSON bytes remain intact. The four inventory
placeholder layers still resolve to the viewing player's 41 real inventory slots
at dialog open/refresh. Empty slots stay blank; item types and stack amounts are
displayed. JEI stays a searchable, paginated catalog. This change does not add
custom item-model/NBT rendering or a player-model preview.

## Regression evidence

`tests/fixtures/inventory_jei_geometry.json` records every occupied cell's X/Y and
visible dimensions from the editor's actual `drawLayers()` output.
`inventory_jei_labels.json` records text placement and advances from `labelLayout()`.
Both standalone and modular editor suites validate these fixtures.

`ImportedEditorGeometryTest` checks runtime static draw commands, all 41 inventory
and 112 catalog positions, and the five labels against those same fixtures. Label
checks also inspect the emitted bitmap-font ascents and preserved click events.
The full JVM build and editor/asset suites pass after the correction.

The IDE debugger endpoint was unavailable (`xdebug_get_debugger_status` returned
tool not found), so evidence comes from executable tests rather than a live server
debugging session. Earlier in-game screenshots establish basic rendering and
interaction, not exact editor parity; the corrected build needs a fresh comparison.

## Use the corrected build

The verified JAR is `build/verification/libs/DialoGui-1.0-SNAPSHOT.jar` because the
standard build JAR is locked by another process. Install the corrected JAR in the
test server, restart, and accept the regenerated resource pack. Check `/jei`
against the editor preview, including populated armor, offhand, storage and hotbar.
Do not substitute the older locked `build/libs` JAR.
