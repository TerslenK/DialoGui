# DialoGui 2.0 — Phase 1 independent-layer renderer

**Status: full JDK 25 / Paper build and 73 JVM tests passed. User screenshots show correct basic layering in `/jei` and `/layerproof`, and the user confirms both demos' interactions work. Full inventory mapping and cross-client acceptance remain pending; see [the baseline evidence](PHASE0_BASELINE.md).**

## What changed

- Added `layout/GridScene.kt`: `GridDrawCommand` and `GridScene` hold individual, independently positioned bitmap-font glyphs, stable layer IDs, coordinates, visible dimensions, list order, and `zIndex` before any Minecraft `Component` stream is emitted.
- `GridBuilder` now compiles `LAYER_MAJOR` from that scene instead of interleaving layer rows and rendering immediately. Each glyph remains a separate component and is emitted in `(zIndex, layerIndex, row, column)` order. No layer is composited into a PNG, stitched strip, or screenshot.
- Scene bounds include negative X/Y offsets, rendered tile extents, and component cursor advances. The body reserves enough text lines for tall / displaced artwork. Text-row major rendering remains available for legacy dialogs.
- Corrected the bitmap-font layer-major vertical centering equation to match the browser preview: `offsetY + row * cellH + (cellH - renderH) / 2`. The old independent experiment used the inverse sign, displacing 16px items within 18px cells by 2px.
- Corrected the per-row JEI and inventory icon font shifts in the independent branch. These still come from the `VanillaItemIcons` atlas; no shader-based icon positioning was introduced.
- The imported template supplies layer IDs and uses the **exact uploaded `jei + inventory.json`** (SHA-256 `df4a349bbb3dcc101966ee7f25da01ed6c3bb5244229dc1f97e00777ef2349f9`). The four `A` overlay layers are mapped to actual player inventory item types and counts, and 112 JEI catalog entries remain clickable.
- `/layerproof` now exercises actual layer-major rendering with three independent layers and two different vertically shifted, clickable icon rows.
- Phase 1.1 removed the static-strip `/jei` fallback and all corresponding panel fonts/textures. Empty inventory slots remain blank; all image glyphs now suppress Minecraft text shadows. See [PHASE1_1_CLEANUP.md](PHASE1_1_CLEANUP.md).

## Explicit limitations

- **A source-level or mock compilation cannot prove client-side glyph Z-order.** Minecraft's real font renderer and Dialog API must be tested. The browser preview is not a substitute.
- Hit regions covering transparent parts of tiles are still tied to the legacy row-major strategy. Glyph-level clicks and hover remain attached to individual item icons and controls. The independent hitbox engine is Phase 2.
- Live inventory is **read-only** and reflects item types and stack counts at each dialog open/refresh; custom item NBT/data component graphics, durability and continuous client-side updates are not implemented here.
- No CoreUi-style sliders, cursor tracking, shader dependencies, or white-dialog-box patch were added. Buttons/sliders belong to later roadmap phases.
- Some older tests and documentation mention 13 visual layers from an interim composition. The **current canonical JSON has 17 layers**: 13 inventory (including four overlays) and four JEI.

## Validation performed in this environment

- `python -m pytest -q tests`: **26 passed**, with 80 supplementary subtests.
- `npm test`: **58/58 passed**.
- `python tools/build_editor.py --check`: editor bundle matches modular sources.
- The initial candidate's JVM tests were not run with real Paper dependencies at the time. The current baseline now passes the full JDK 25/Paper build, including all six `GridSceneTest` geometry/ordering tests; see [the baseline guide](PHASE0_BASELINE.md).
- Kotlin 1.9 / Java 21 compilation of `GridBuilder.kt`, `GridScene.kt`, `GridComponent.kt` against minimal local **syntax-only stub contracts**, plus a basic scene-geometry smoke check: passed. This **does not** establish full Kotlin 2.4 / JDK 25 / Paper compilation.
- Exact user-uploaded JSON bytes equal the canonical runtime resource and the editor sample.

## Verify on Windows / Paper 26.3

1. Build in a JDK 25 environment: `./gradlew.bat clean build` (or `./gradlew clean build` on Unix). Fix any API/compiler errors before claiming success.
2. Replace the existing plugin JAR under the Paper server's `plugins` directory. Restart the server; allow its generated demo resource pack to be installed.
3. Run `/layerproof`. Check that **both rows of four diamond icons** appear fully above the later background rows and that hover/click on each opens `/testgui`.
4. Equip four armor pieces and an offhand item; put distinctive stacks in storage and hotbar. Run `/jei` and inspect all **41 viewer-specific slots**, stack counts, and four independent overlay positions.
5. Compare `/jei` with the uploaded JSON/editor preview. Check the JEI header at Y=0, catalog at X=206/Y=24, background through Y=280, search footer at Y=280, and 112 visible item positions. Verify visual ordering around header, footer, and player sprite.
6. Click multiple JEI items (including the last row) and verify inspection / Back / Filter. Exercise previous/next and search/clear, and confirm each player's state is isolated.
7. Repeat with different GUI scales on vanilla, then test on a representative Iris client. No custom shader is required.
8. Compare directly against the original preview without enabling any legacy strip renderer; it has been removed. Include screenshots and the server log if anything differs.

**Phase 1 exit condition:** full JDK 25 build succeeds, vanilla client renders all 17 source layers in the correct order without baked strips, all 41 live items and 112 JEI items align with the uploaded source, and click/hover remain functional. This has **not yet been established** in this environment.
