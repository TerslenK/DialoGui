# JEI in-game item clipping fix

## Symptom

The first rows of live JEI items were almost invisible or cut into narrow slivers, even though item texture atlases and the inventory artwork loaded correctly. Screenshots showed a fully drawn dark JEI panel covering the upper icons.

## Root cause

`GridRenderOrder.ROW_MAJOR` assembles Minecraft's multi-line text in text-row order. The 20px JEI panel background was emitted as **13 rows** of `S` tiles, and the 16px icon layer was emitted in its own 18px rows. Background tiles from a later text row painted over icons from earlier rows. Rendering each tile on the correct line did not preserve traditional CSS-style background/foreground z-order.

## Fix

Only the non-interactive `JEI / JEI panel` layer is converted at import time into an identical pixel image with the same 48-tile BlobTileset neighbor logic and center-preserving 16→20 resize. The image is split into 54px tall sections and mapped to `dialo_gui:jei_static_panel` bitmap font glyphs. The runtime adapter draws these glyphs every three output rows, before any icon on an overlapping row. No later background strip can cover an earlier icon. Unlike a giant 260px glyph, the strips also keep font-provider glyph height under 55 pixels.

Inventory layers, JEI header/footer controls, all 112 icon positions, labels, page state, tooltips, search, callback IDs and browsing logic are unchanged. The editor's v3 JSON is still the source of truth. `python tools/import_jei_project.py your-project.json` regenerates the background asset whenever the source project changes.

The new import tool uses Pillow for bitmap composition: `python -m pip install Pillow`.

## Limitations and verification

This fixes the render-order defect evident in the screenshot. Tests check that no panel strip is drawn after an item it could cover and that the packaged font/textures match the source geometry. Source-level Kotlin compilation and JavaScript tests pass. Full Paper 26.3/Java 25 compilation and in-game verification still require the user's development server.

The white outer rectangle is a separate native-dialog/frame/layout effect, not an indication that PNG files are missing; changing it is **not** part of this patch. The blank area above the inventory is defined by the imported JSON's 4-row vertical offset.
