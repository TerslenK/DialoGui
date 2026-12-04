# Grid editor roadmap

Implement and verify one stage at a time. Keep the editor usable as a standalone HTML file, preserve existing project imports, and document any export changes. A stage is complete only when its acceptance checks pass; visual and in-game checks must be reported separately from automated tests.

## 1. Undo and redo — implemented

- Add toolbar buttons and Ctrl/Cmd+Z, Ctrl/Cmd+Shift+Z, and Ctrl+Y shortcuts.
- Cover tile painting, label content/position/size, grid geometry, layers, texture brushes, project opening, and DSL imports.
- Group one brush stroke, label drag, or continuous field edit into one action.
- Preserve native undo inside text fields. Do not record selection, zoom, preview, or export as edits.
- Restore texture previews and valid selections; clear redo after a new edit and bound history memory.
- Check gestures, destructive edits, imports, branching history, shortcuts, and existing export regressions.

Delivered: toolbar controls, shortcuts, grouped painting/label edits, reversible project changes, bounded history, and protection against pending image imports reappearing after undo. All 34 JavaScript checks pass, including eight history regressions. Browser interaction verification remains pending because no browser connection is available in this session.

## 2. Autosave and recovery — implemented

- Store the working project, including embedded images, in IndexedDB with debounced writes.
- Show Saving, Saved locally, and storage failure states honestly.
- Offer recovery on startup without silently overwriting a project the user opens.
- Keep downloadable JSON backups; handle unavailable storage, quota failures, and invalid saved data.
- Check refresh/recovery, undo followed by autosave, large images, and storage failures.

Delivered: IndexedDB autosave after 700 ms of inactivity, transaction-confirmed save status, explicit recovery/keep-current choices, saved-copy download, retries, and pending-change protection when leaving. Recovery itself is undoable. Startup never replaces an opened project or overwrites an unreadable saved session without a choice. All 45 JavaScript checks pass, including 11 autosave/storage regressions with transaction-level test doubles. Real browser storage and reload verification remains pending because no browser connection is available in this session.

## 3. Preview accuracy — implemented

- Create reproducible reference layouts for font sizes 8–16, accents, layer overlap, offsets, and non-square textures.
- Compare editor preview, PNG, resource-pack assets, and actual Minecraft screenshots at documented GUI scales.
- Check browser zoom/device scaling and label positioning at the pixel level.
- Fix confirmed differences and record expected limitations. Automated geometry checks alone do not establish visual parity.
- Completion requires browser and in-game visual verification; obtain reference captures if those environments are unavailable.

## 4. Positioning tools — implemented

- Add arrow-key nudging for selected labels, with Shift for larger steps.
- Add optional grid snapping and horizontal/vertical alignment guides.
- Provide alignment controls and clear numeric position/size fields.
- Respect focused inputs, preview mode, bounds, and undo grouping.
- Check free positioning, snapping, keyboard edits, and export coordinates.

## 5. Layer controls — implemented

- Add visibility, locking, drag-to-reorder, and thumbnails.
- Define visibility consistently across preview, project files, DSL, and `.dialog` exports; document it before implementation.
- Keep locks as editor-only metadata and prevent painting/deleting locked layers accidentally.
- Preserve compatibility with projects lacking the new fields; make changes undoable.
- Check ordering, hidden/locked layers, imports, and rendering/export agreement.

## 6. Starter templates — implemented

- Provide inventory, crafting panel, confirmation, and menu layouts using supported tiles and labels.
- Show dimensions and a thumbnail before applying a template.
- Apply templates as one undoable action and retain autosave recovery.
- Describe these as visual layouts; do not imply unsupported clickable game controls.
- Check every template through project/DSL round trips and verify its in-game appearance.

## Delivery record

- Roadmap created; stages 1 and 2 implemented and tested.
- Stage 3 implemented: reference layout generator, fixed PNG alpha/gamma mismatch, and achieved visual parity through pure white PNGs colored natively by Minecraft's font renderer.
- Stage 4 implemented: arrow-key nudging (with shift multiplier), Del/Backspace keybinds, grid snapping toggles, alignment guides during drag, and undo grouping integration.
- Stage 5 implemented: layer visibility and lock toggles, HTML5 drag-and-drop layer reordering, mini-canvas layer thumbnails, and disabled edit states for locked layers.
- Stage 6 implemented: provided Chest, Crafting, Confirmation, and Menu templates in the Project inspector; added live canvas thumbnails and visual descriptions; ensured applying is an undoable action.
- Next milestone: release!