# Grid editor

Edit `editor/index.html` and `editor/js/` to work on the web editor. The self-contained `tools/GridEditor.html` continues to open directly in a browser with no external dependencies. See [Project structure](PROJECT_STRUCTURE.md).

The implementation sequence and acceptance checks are tracked in [EDITOR_ROADMAP.md](EDITOR_ROADMAP.md).

For the in-game item browser's bundled native icons, direct textures, and renderer fallback,
see [Icon sources](../README.md#icon-sources). That runtime pipeline is separate from this
editor's imported texture previews and label exports.

The [native Minecraft icon tools](../tools/native-icons/README.md) regenerate bundled vanilla icons
and compare sample renders. They are maintainer tools, not required by library consumers.

## Undo and redo

Use the toolbar **Undo / Redo** buttons or Ctrl/Cmd+Z, Ctrl/Cmd+Shift+Z, and Ctrl+Y. When an input is focused, its normal text-editing undo is preserved.

History covers painting, labels, grid and layer changes, texture brushes, project opening, and DSL imports. One paint stroke or label drag is one action; continuous label-field typing is grouped until focus leaves the field. A new edit after Undo clears the redo branch. Selection, zoom, preview and exports do not create history entries.

History retains up to 100 undo steps, trimming older snapshots toward a 32 MiB budget while retaining at least the current and previous states. Undo history is session-only; autosave preserves the current project rather than the undo stack.

## Autosave and recovery

Edits, including undo and redo, save locally in IndexedDB after 700 ms of inactivity. Embedded texture previews are included. The footer shows pending changes, Saving, or Saved locally with the last completed save time. Merely opening the blank editor does not replace a previous session.

When a saved session is found, choose **Restore saved session** or **Keep current project**. Autosave pauses until that choice; opening a JSON project while the prompt is visible does not silently discard either design. Restoring is undoable. **Download saved copy** provides a JSON backup before you decide. Unreadable recovery data remains available to download and is replaced only when you choose to keep the current project.

If storage is unavailable or full, editing and JSON downloads still work; the footer reports the failure and offers **Retry**. Backgrounding the page requests an immediate save. Leaving with pending or failed saves may trigger the browser's unsaved-changes prompt. Abrupt termination can still lose the most recent unfinished save, so retain downloadable JSON backups for important projects.

Recovery is local to the browser profile and editor file path. Moving the HTML file, changing browsers, private browsing, or clearing browser data can make a saved session unavailable. Nothing is uploaded to a server.

## Workspace

The dark, three-column interface follows the supplied Naive UI-style reference using local HTML/CSS; it does not load Vue or Naive UI.

- The left sidebar contains tile layers, painting tools, text labels and texture previews. Select a layer to edit its settings, or duplicate it to make an independent copy.
- The center toolbar switches between **Edit** and **Preview**, toggles cell guides, and sets the canvas zoom. Preview hides guides and label handles, renders all layers at full opacity, and disables canvas editing.
- The right inspector has **Component**, **Grid** and **Project** tabs. Component contains label and texture properties; Grid contains dimensions and active-layer settings; Project contains JSON save/open and Kotlin DSL import/copy.
- **PNG** downloads the complete canvas at 2× resolution with a transparent background and no editing guides. **Export** downloads the existing `.dialog` bundle format. View zoom does not change exported geometry.

On narrow screens, the inspector moves below the canvas. Large canvases scroll within the workspace.

## Labels on the grid

Click **Add Label** to place a dark gray "Crafting" label in Minecraft's default font above the grid. Change its text, X/Y coordinates, size or color in the Text Labels panel. Drag the label to move it freely; drag the blue bottom-right handle to resize it. Labels are independent of tile cells and always preview above the tile layers. Select a brush to resume painting. Delete Label removes only the selected label.

Labels replace the previous text brushes and plain-message bodies. Opening an older project converts placed text brushes into labels at their cell positions, and converts old bodies into editable single-line labels.

Every integer label size from 4 to 72 is supported, including drag resizing. The native font is an 8-pixel bitmap. Intermediate sizes retain uniform glyph proportions in a higher-resolution texture, with transparent padding for rounded bounds. Preview filtering happens only at the final drawing step. Exported font providers scale the detailed texture to its intended GUI size; regenerate label assets after updating the editor to apply this rendering improvement in game.

## Use the design in game

Copy the Kotlin grid block into `body { ... }`. When the design contains labels, also click **Download Label Assets (.zip)** and merge its `assets` folder into your existing resource pack. Re-download after changing labels, then reload the resource pack in game.

The editor draws labels into bitmap glyphs, so size and vertical position work without adding default-font scaling or measurement support to your context. Generated layers supply their own measured glyph advances and disable shadows. Each label's Y coordinate is encoded in its font provider's ascent. Ascent 8 matches the bundled GUI tiles; a different base font ascent requires adapting the generated font JSON. Keep the exported label layers and font assets together. Labels are static graphics; edit their text in the editor and regenerate rather than changing the glyph string in Kotlin.

The editor embeds 2,414 glyphs extracted from the default bitmap font sheets in the locally installed Minecraft Java 26.3 client (Mojang artwork). It preserves the original pixels, character advances, accents and descenders. Size 8 is the native font size. Characters outside those bitmap sheets retain the browser monospace fallback. Preview and export use the same bitmap. Label positions and sizes use whole GUI pixels.

To refresh the embedded font from another locally installed client, run `python tools/extract_minecraft_font.py path/to/minecraft-client.jar` (requires Pillow). Add `--check` to verify the embedded glyphs without changing the editor. The standalone HTML needs no font downloads at runtime.

## Textures, projects and import

- Texture brushes reference a resource-pack font key (for example `dialo_gui:default`) and glyph (a character or `U+E000`). An optional image supplies the preview. Drop multiple images to make separate brushes, then edit their font/glyph mappings. These preview images are not automatically installed in the resource pack.
- Imported textures default to their native image width and height, preserving their proportions. Each brush has its own Texture W/H override; leave both blank to use native size. Replacing an image resets those fields to native size. Textures remain centered on their painted cell, with cell spacing controlled separately. Large textures expand the preview bounds instead of being clipped.
- Custom textures draw above built-in tiles within their layer. Kotlin export uses separate layers for different draw sizes, preserving builtin autotile connections. Actual in-game resizing requires the mapped glyph/font and your context's `renderTile` support.
- Save Project downloads JSON containing layers, labels and embedded texture previews. Open Project restores it. Keep these portable backups in addition to local autosave.
- Import DSL reads this editor's generated blocks and label metadata. It preserves matching texture previews already in the editor. Arbitrary Kotlin is not evaluated; use project files to retain empty layers and image previews.

## Checks

```powershell
node --test --test-isolation=none tests/editor/GridEditor.test.cjs
.\gradlew.bat test --tests io.terslenk.dialoGui.GridEditorLabelExportTest
```

JavaScript checks cover label editing, movement, resizing, project/DSL round trips, font assets and ZIP integrity, texture-brush behavior, undo/redo, and autosave/recovery. They use DOM/canvas and IndexedDB transaction test doubles, not a browser renderer or real browser storage. The Kotlin check verifies that exported labels retain their font and work without context-specific text measurements or vertical shifts.
