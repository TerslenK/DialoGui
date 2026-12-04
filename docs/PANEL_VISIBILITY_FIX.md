# Panel visibility bug fix

Problem: Clicking **Hide tools** made the central editor workspace disappear.

Root cause: The CSS left-collapsed layout retained a zero-width first grid track even though its sidebar child had `display: none`. CSS grid auto-placement put `.workspace` into the first (hidden) track. The equivalent right-collapsed layout had the same risk. The mobile layout also pinned `.inspector` to grid column 2 when the left sidebar was hidden.

Fix:
- Remove the hidden grid tracks entirely from `grid-template-columns` when either or both panels are collapsed.
- Allow the inspector to follow the workspace in the same single column on narrow screens when the tools panel is hidden.
- Add a Node regression test for the toggles and CSS contract.
- Add an optional real Chromium smoke test for all four visibility configurations at 1440px, 900px, 700px, and 420px widths.

Validation:
- `npm test` (58/58)
- `DIALOGUI_EDITOR_SOURCE=modular node --test tests/editor/GridEditor.test.cjs` (58/58)
- `python tools/build_editor.py --check` (standalone equals modular sources)
- `python tests/editor/panel_layout_smoke.py` (all tested viewports and visibility combinations pass, using headless Chromium)

No Kotlin library APIs or project JSON schemas were modified.
