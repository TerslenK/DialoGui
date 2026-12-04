# Composable layouts and automatic texture assets (first implementation)

For the current named asset compiler and stateful reusable components, see
[Phase 3](PHASE3_ASSETS.md), [Phase 4](PHASE4_COMPONENTS.md), and the reactive
[Phase 5 runtime](PHASE5_STATE.md). Reusable buttons, toggles and native inputs
are documented in [Phase 6](PHASE6_CONTROLS.md); contextual item sprites and caches
are documented in [Phase 7](PHASE7_SMART_ITEMS.md). The examples below
describe the earlier stateless grid and legacy font workflow.

## Reusable Kotlin grid components

`gridComponent("myplugin:inventory") { ... }` captures a grid definition. Use `include(component, x, y)` inside a `grid {}` block to add its layers. Each inclusion runs the definition in an independent builder, allowing the same component to be reused.

```kotlin
val inventory = gridComponent("myplugin:inventory") {
    layer {
        structure("MMM", "M M", "MMM")
        autoTile('M', mainFieldTileset)
    }
}

// Inside a DialoGui grid { ... } block:
include(inventory, x = 0, y = 0)
include(inventory, x = 90, y = 0)
```

This combines **grid content**, not complete Paper dialogs. Titles, input definitions and dialog-level actions stay on the outer dialog. For interactive components using `hitbox`, nonzero vertical offsets are currently rejected because the underlying `ROW_MAJOR` hitbox system cannot relocate them accurately. Components use the parent's row height and render order. Different source layers can independently use the same character tokens without accidentally inheriting one another's mappings.

## Combining screens in the browser editor

Choose **Compose…** in the top bar, enter the source screen number and X/Y offsets. The command copies the other screen's nonshared layers, layer-bound buttons and unshared labels onto the active screen. This is a **snapshot**, not a live-linked component. The source screen's title, dialog-level inputs/actions and item bodies are not merged. Shared layers are skipped to avoid double rendering. If source/target canvas dimensions differ, layers are cropped or padded to the target grid dimensions; retain a JSON backup before merging important work.

## Importing user textures

In **Assets**, click **+ Import images** and select multiple PNG/JPEG/WebP/GIF images. The browser converts them to PNG, assigns each brush a free grid token, and supplies `dialo_gui:editor_brushes` and a deterministic Private Use Area glyph. Choose the imported thumbnail to paint; texture sizes are taken from the source image.

**Export texture pack** downloads `dialo-gui-assets-overlay.zip`, containing `assets/dialo_gui/textures/editor_brushes/...` and `assets/dialo_gui/font/editor_brushes.json`. This is a resource-pack **overlay**, not a standalone valid Minecraft resource pack. Merge its `assets/` tree into your resource pack before loading it. Existing `pack.mcmeta` and the built-in DialoGui font remain necessary. The `.dialog` export also embeds these assets.

`DemoFontContext` now reads optional `assets/dialo_gui/font/editor_brushes.json` alongside `default.json` on initialization, so the imported glyphs participate in its width metrics, resizing and vertical-shift font generation. Build/load your context with the **merged resource-pack folder**; exporting an overlay alone does not install it on a server. Since the class is internal, this applies to the bundled demo/context pipeline. Custom `DialoGuiContext` implementations must similarly support imported font metrics and positioning.

### Current limitations

* Grid tokens remain one character. Stable asset IDs and sprite slicing are available; editor component linking remains future work.
* The browser imports image files and slices spritesheets. Manifest-bearing ZIP import is provided by the Kotlin asset registry.
* Importing animated GIFs retains a single static frame.
* Manual overrides of font/glyph settings still require the corresponding external resource pack.
* The editor's own resource-pack label export still needs project-wide font namespace isolation for multi-screen projects.
* The `.dialog` parser still does not reproduce every interaction/input type available in Kotlin DSL.

These changes are incremental and **not** a complete asset-system rewrite or full `Screen` to `Component` conversion.
