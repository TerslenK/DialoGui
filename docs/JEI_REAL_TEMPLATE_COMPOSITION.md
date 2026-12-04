# Inventory + JEI: source-faithful runtime composition

The live `JeiDemoDialog` now imports the uploaded **combined editable JSON**, rather than calling `widgets.panel()` to approximate either half. The source has 13 layers: 9 inventory layers, 3 static JEI header/panel/search layers, and 1 dynamic JEI item-cell layer. It includes 112 preview item definitions, 5 labels and 4 button action regions. The inventory's current four-row downward placement is preserved.

`ImportedJeiProjectLayout.kt` reads the embedded v3 project, constructs a `GridComponent` with per-layer cell sizes, visual offsets, tileset mappings and the user's original brush glyphs, and reanchors vertically shifted rows for reliable Paper interaction hit areas. The same layer geometry is retained. The item-cell layer is replaced at runtime with an `IconProvider`-populated `itemGrid` so live search/pagination still works.

The four saved callbacks (`jei_prev`, `jei_next`, `jei_search`, `jei_clear`) are hooked to `JeiDemoDialog`'s existing reopen/search logic. Dynamic labels show the actual page number, query and disabled states, using the source's coordinates. As before, hovering an item uses its display name and ID, and the separate search dialog is available as a fallback button.

Custom `I`, `P`, and `R` brushes retain the uploaded PNG bytes and assigned Unicode glyphs, placed under the `dialo_gui:editor_brushes` font. `DemoPackResources` bundles these assets into the JAR; the generated resource-pack ZIP still includes the standard tileset and item-icon resources.

To replace the design later, run:

```sh
python tools/import_jei_project.py "path/to/dialogui-project.json"
```

This replaces the embedded layout resource and regenerates the brush assets. **Do not run the legacy inventory-only importer** for this dialog. See `JEI_COMPOSITION_QUICKSTART.md`.

**Limitations:** Runtime appearance must be tested in Minecraft. The template's preview item definitions are not frozen into the browser; the original dynamic JEI item list and controls remain active. Inventory slots are decorative, not real item containers. Complete Kotlin/Paper compilation was not available in the test environment.
