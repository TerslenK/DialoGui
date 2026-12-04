# Phase 3 — named assets and compiler

Implemented: PNG validation, stable IDs, automatic glyph/font allocation, metrics,
variant generation, bundle loading/export, sprite sheets, nine-slice and 48-tile
blob definitions, explicit style states, in-memory variant caching and texture
deduplication. The editor-to-Kotlin path is covered end to end. On 2026-11-05,
the user confirmed `/assetproof` and `/jeihit` work in Minecraft. Phase 3's demo
and the shared-context regression check are accepted for their tested setup.

## Editor workflow

1. Open `tools/GridEditor.html` or `editor/index.html` and import an image.
2. The texture gets an ID such as `editor:slot`. Paint tokens like `T` remain local
   grid symbols. Replacing the PNG or changing a token does not change its saved ID.
   The inspector shows the ID; set a custom ID when first creating a texture.
3. For a sheet, select its texture, enter rows/columns, then choose **Slice selected
   texture into sprites**. Each resulting thumbnail has an independent PNG and ID,
   e.g. `editor:sheet/sprite_0_1`. The original sheet remains available. Slicing
   rejects partial cells and insufficient paint tokens before adding any slices.
4. Export `.dialog`. It contains the source PNGs, `dialogui-assets.json`, generated
   `layout.kt`, and `ASSETS.md`. The texture-pack ZIP also carries the asset manifest.
5. Load the bundle in Kotlin, build with its context, and export its generated assets.

```kotlin
import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.core.DialoGui
import java.nio.file.Path

val assets = UiAssets.fromBundle(Path.of("layout.dialog"))
val guiBuilder = DialoGui(assets.context(baseContext))
// Build the exported layout.kt using guiBuilder and assets, for example:
// ingredient('T', assets.texture("editor:slot"))
// After building every screen/state:
assets.writeResources(zipOutputStream)
```

`baseContext` supplies movement, ordinary fonts and optional interaction anchors.
The wrapper supplies metrics and shifted/resized variants for named assets. Merge
label resources from the bundle too if using exported text labels. The pack's
`pack.mcmeta` and unrelated resources remain the host pack's responsibility.
Existing external font overrides remain supported and require their external pack.
Legacy editor fonts are still exported for older `.dialog` readers.

## Registering assets directly

```kotlin
import io.terslenk.dialoGui.assets.*
import java.nio.file.Files

val assets = UiAssets()
assets.importPng("inventory:slot", Files.readAllBytes(slotPng))
assets.importPng("gui:panel", Files.readAllBytes(blobPng), UiAssetKind.BLOB, 8, 6)
assets.importPng("gui:button", Files.readAllBytes(ninePng), UiAssetKind.NINE_SLICE, 3, 3)
assets.importPng("gui:icons", Files.readAllBytes(sheetPng), UiAssetKind.SHEET, 4, 2)
val slot = assets.texture("inventory:slot")
val panel = assets.tileset("gui:panel")
val icon = assets.sprite("gui:icons", 3)
```

Sheets use equal rectangular cells in row-major order. Nine-slice is a 3×3 atlas;
blob uses the existing 8×6 `BlobTileset` arrangement. No change to autotile masks.
Optional width/height specify the rendered cell size; ascent defaults to the lesser
of 8 and cell height. Size variants retain border pixels using the existing renderer's
middle-row/column repeat/drop rule. Source PNGs are never flattened into GUI panels.

Styles reference texture IDs:

```kotlin
assets.style("gui:slot_style", UiAssetStyle(
    normal = "inventory:slot", disabled = "inventory:disabled_slot"))
val disabled = assets.styled("gui:slot_style", UiAssetState.DISABLED)
```

Register state textures first. Unspecified hovered/selected/disabled states fall
back to normal. State selection is explicit during dialog construction; this does
not add a client hover-change event or automatically repaint a Paper dialog.

## Identity, metrics and export

IDs use lowercase letters, digits, underscore/hyphen and slash-separated paths,
with a required namespace. Duplicate IDs fail, including collisions with styles.
Each asset gets an isolated font path and PUA glyphs starting at U+E000. Identity
is the font/glyph pair, so registration order and unrelated imports cannot move
an existing mapping. Variants reuse glyphs within their own size/shift font.

Metrics include cell width/height, effective ascent and actual advance. Advance is
the rightmost nontransparent column plus Minecraft's extra pixel; fully transparent
cells advance one pixel. Upward shifts pad cells only when ascent requires it.
The wrapper preserves click/hover/style data and delegates other fonts to its base.

`writeResources` writes every registered asset and requested variant, all referenced
PNGs, and `dialogui-assets-manifest.json` with IDs, fonts, glyphs, metrics and styles.
Identical generated PNGs share a SHA-256 resource path; repeated variants are cached
for this registry instance. Build all required positions/sizes before exporting.
Output ordering and ZIP entry times are deterministic.

## Import boundaries

Runtime import requires real PNG bytes, decodes pixels and checks dimensions before
allocation. Browser image import normalizes supported formats through PNG encoding,
including files whose MIME type incorrectly claims they are PNG. Images/generated
atlases are limited to 8192px per side and 16 megapixels; runtime PNG files are
limited to 16 MiB. Cells divide an atlas evenly, at most 6400 glyphs per asset.
Vertical shifts are bounded to ±4096px.

ZIP import reads a manifest-bearing editor/asset pack without extraction. It rejects
absolute/traversal/backslash paths, duplicate entries, CRC/size mismatches, missing
PNG dependencies, more than 2048 entries and over 64 MiB expanded data. An entry
may not exceed 16 MiB. Unknown manifest versions fail. Generic resource packs
without `dialogui-assets.json` are not inferred; arbitrary Minecraft font-provider
import and persistent disk caching remain optional follow-up work.

## Validation

`UiAssetsTest` covers metrics, transparent margins, shifted/resized pixel placement,
events, ID/order stability, nine-slice/blob ordering, style fallback, deduplication,
PNG/path validation and missing dependencies. A real editor-exported bundle is
checked in at `tests/fixtures/named_assets.dialog`; its generated Kotlin is compiled
and executed in the JVM suite. Node tests regenerate and compare both fixtures in
standalone and modular modes, plus ID persistence and spritesheet slicing.

To intentionally regenerate those fixtures after changing export format:

```powershell
$env:DIALOGUI_UPDATE_ASSET_FIXTURE='1'
node --test --test-isolation=none --test-name-pattern='real editor PNG bundle' tests/editor/GridEditor.test.cjs
Remove-Item Env:DIALOGUI_UPDATE_ASSET_FIXTURE
```

Install the new JAR, restart, accept the rebuilt pack and run `/assetproof`. It
should show a panel with a player-background texture, nine slots and an arrow,
with all assets aligned and no missing-glyph squares. Also check `/jeihit` for
regressions through the shared context wrapper. The user confirmed both commands
work on 2026-11-05. This validates the demo in their setup; it does not establish
cross-client compatibility or manual acceptance of every editor import/style variant.
