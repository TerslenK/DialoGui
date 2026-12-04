# DialoGui project structure

This repository has **two independently editable parts**: the Kotlin library and the visual web editor.
The editor uses shared-state JavaScript; Kotlin sources use subsystem packages as described below.

```text
DialoGui/
├── editor/
│   ├── index.html                 # Maintainable, multi-file editor entry
│   ├── styles/editor.css          # Editor styles
│   └── js/
│       ├── core/                  # History, persistence, paint/brush helpers
│       ├── model/                 # Dialog model, screen composition, interactions
│       ├── render/                # Canvas and dialog preview
│       ├── ui/                    # Workspace, forms, labels, widgets
│       ├── export/                # Kotlin generation
│       └── generated/             # Minecraft bitmap font and icon catalog
├── src/
│   ├── main/kotlin/io/terslenk/dialoGui/
│   │   ├── core/                  # Main context and font interfaces
│   │   ├── layout/                # GridBuilder, widgets, reusable grid components
│   │   ├── dialog/                # Builders, navigation, import/parser
│   │   ├── assets/                # Item icons, pack/textures, font/assets generators
│   │   └── demo/                  # Demo plugin, JEI UI
│   ├── main/java/                # Paper plugin loader
│   ├── main/resources/           # Plugin descriptor, bundled item assets
│   └── test/kotlin/              # Kotlin/JUnit tests (retained Gradle conventions)
├── tools/
│   ├── GridEditor.html           # GENERATED self-contained editor (legacy path)
│   ├── build_editor.py           # Bundle split editor sources to one HTML
│   ├── embed_item_icons.py       # Refresh generated item data
│   ├── extract_minecraft_font.py # Refresh bitmap font data
│   └── native-icons/            # Minecraft native icon maintainer utilities
├── tests/editor/                # Node.js editor tests
├── examples/editor/             # Example projects and layouts
├── docs/                        # Guides, roadmap, architecture, changelog
├── resourcepack/                # Baseline Minecraft resource pack
├── build.gradle.kts
└── settings.gradle.kts
```

## Edit the web editor

1. Edit `editor/index.html`, `editor/styles/editor.css`, or the related files under `editor/js/`.
2. You can open `editor/index.html` directly in a browser for development (or serve the repository using a local HTTP server).
3. Rebuild the standalone version: `python tools/build_editor.py`.
4. Verify the rebuild and run checks:

```sh
python tools/build_editor.py --check
python tools/embed_item_icons.py --check
node --test tests/editor/GridEditor.test.cjs
DIALOGUI_EDITOR_SOURCE=modular node --test tests/editor/GridEditor.test.cjs
```

On Windows PowerShell, use `$env:DIALOGUI_EDITOR_SOURCE='modular'; node --test tests/editor/GridEditor.test.cjs; Remove-Item Env:DIALOGUI_EDITOR_SOURCE` for the modular test run.

**Important:** `tools/GridEditor.html` is generated from `editor/`. Do **not** maintain the source by editing that generated file. Its path was deliberately preserved because the editor's recovery data is keyed to the browser URL/path; moving existing users to `editor/index.html` may not expose the same IndexedDB session.

### JavaScript organization constraint

The original editor was one classic browser script with shared top-level `let`, `const`, and functions. Its files have been separated at safe top-level boundaries, then loaded as **ordered classic scripts** in `editor/index.html`. This preserves the behavior and variable visibility of the original app, including on `file://` URLs. **Do not** convert an individual file to `type=module`, add an independent IIFE, or reorder `<script>` tags without a more deliberate state/module refactor and testing. The order in `index.html` is authoritative.

Generated icon data is large and intentionally isolated at `editor/js/generated/native-item-icons.js`. Regenerate it with `python tools/embed_item_icons.py` (then rerun the builder). Font glyph data lives in `editor/js/generated/minecraft-font.js` and can be regenerated with `python tools/extract_minecraft_font.py path/to/client.jar` (then rerun the builder).

## Edit the Kotlin library

Kotlin source files use subsystem packages under `io.terslenk.dialoGui`: `core`, `layout`, `dialog`, `assets`, `controls`, `items`, `editor`, and `demo`. Imports must use the corresponding package. Kotlin/Gradle finds `.kt` sources recursively under `src/main/kotlin`.

The Paper demo remains in the `demo` folder; `src/main/resources/paper-plugin.yml` and the Java plugin loader keep their original Gradle source-set conventions.

The Gradle build specifies **Java 25** and has a checked-in Gradle 9.8.2 wrapper.
Run `bash ./gradlew clean build` (or `.\gradlew.bat clean build` on Windows) with a network connection to resolve Paper's development bundle. Re-run the full build on this toolchain whenever dependencies change.

The current pinned bundle is `26.3.build.241-stable`; a clean JDK 25 build and
the JVM suite passes (see phase notes for the current count). Run `python -B tools/verify_editor.py` (or `npm run verify`)
for both editor modes and asset/integration checks. See the
[baseline guide](PHASE0_BASELINE.md) for CI and pending Minecraft checks.

## Release checklist

- Refresh generated icon/font source data only through maintainer tools.
- Run the single-file and split-script editor test suites.
- Rebuild and verify the bundled standalone editor.
- Run the Kotlin tests against Java 25 and Paper 26.3.
- Test Minecraft resource-pack imports, generated Kotlin dialogs, and multi-screen composition in a real Paper server.

See [maintenance verification](MAINTENANCE.md) for current test results and cleanup details.

## Linked component editor

`editor/js/model/component-studio.js` owns the validated linked component/state
model. `editor/js/ui/component-studio.js` adds its workspace and export/import.
`src/main/kotlin/io/terslenk/dialoGui/editor/` loads and renders those bundles.
The generated bootstrap and `.dialog` fixtures under `tests/fixtures/` are
verified by both editor and Kotlin tests. See [Phase 8](PHASE8_EDITOR.md).

The editor runtime is an adapter over the shared framework: `EditorInstances`
allocates `GuiInstance`s, `ButtonComponent` supplies control plans, `SmartItems`
handles item appearances, and `UiSession` handles lifecycle/replacement. Inventory
snapshots belong to `items/`, not `demo/`. `UiAssets.importBundle` merges validated
sources into one pack registry. `/editorproof inventory` loads the canonical linked
bundle checked against `examples/editor/inventory_jei_components.json` by tests.
