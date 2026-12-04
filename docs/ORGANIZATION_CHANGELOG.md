# Organization-only refactor

- Extracted web editor HTML, stylesheet, and JavaScript into `editor/`.
- Isolated bundled Minecraft font and icon data into dedicated generated script files.
- Added a reproducible bundler which reconstructs the original single-file HTML byte-for-byte from modular source.
- Preserved `tools/GridEditor.html` for existing browser paths and autosave recovery.
- Categorized Kotlin sources under core, layout, dialog, assets, and demo directories **without changing Kotlin package declarations**.
- Moved editor tests under `tests/editor/`, project examples under `examples/editor/`, and editor docs under `docs/`.
- Updated icon embedding/font extraction tools to write to modular source locations.
- Added source/project structure documentation, package.json for editor commands, and `.gitignore`.
- No features were added or removed; the six baseline Node test failures are not fixed by this organizational change.
