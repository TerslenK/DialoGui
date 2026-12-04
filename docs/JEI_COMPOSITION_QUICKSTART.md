# JEI demo: editable layout import (current version)

The uploaded v3 editor project is now **the live `/jei` dialog's visual source of truth**.
Its source is stored in two places (identical bytes):

- `examples/editor/inventory_jei_live_source.json` — editable in the web editor.
- `examples/editor/inventory_jei_current.dialog` — matching static `.dialog` bundle for visual inspection (its click actions are **not** interpreted by the current `.dialog` runtime parser).
- `src/main/resources/dialo_gui/demo-layout/inventory_jei_project.json` — embedded in the plugin JAR.

## Re-import an edited combined project

1. In DialoGui's web editor, open the JSON, make changes, and save a new editable JSON project.
2. From the project root run:

   `python tools/import_jei_project.py "your-edited-project.json"`

3. Build the Kotlin plugin in IntelliJ / Gradle with Java 25 and Paper 26.3 dependencies.
4. Restart the Paper server and run `/jei`. Allow the server resource pack; its SHA-1 changes when assets do.

The importer validates the screen, layers, 112-slot item region, and four JEI callbacks; bundles custom PNGs and font JSON into the plugin pack, and updates the asset manifest. It does **not** require converting the JSON into handwritten Kotlin layers.

`JeiDemoDialog` loads the 13-layer combined design at runtime: 12 background/slot/control layers render literally, while the JEI icon layer is filled from the server's live item catalog. The original buttons `jei_prev`, `jei_next`, `jei_search`, `jei_clear` are wired into the existing Kotlin search/page callbacks. Label positions come from the JSON; page count and placeholder text are dynamic. Inventory slots remain decorative as in the previous JEI demo, not a functional Bukkit inventory container.

## Testing and limits

- `node --test tests/editor/GridEditor.test.cjs`
- `python -m unittest discover -s tests/integration -v`
- Full Kotlin compilation/runtime validation must happen with Java 25/Paper 26.3; an isolated Kotlin source compilation check against API stubs is not a Paper integration test.

The old `tools/import_inventory_dialog.py` / `ImportedInventoryLayout.kt` are kept for legacy inventory-only projects. **Use `import_jei_project.py` for this combined demo**, or you'll update the wrong component. The `.dialog` ZIP parser doesn't execute the saved JEI callbacks; the runtime adapter is the supported interactive path.

For remote players, configure `-Ddialogui.packUrl=https://your-host/resourcepack.zip` and publicly host the generated pack. The built-in `localhost` URL only works when the client and server share a machine.
