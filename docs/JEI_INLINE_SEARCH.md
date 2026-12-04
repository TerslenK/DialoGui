# JEI dialog: top button, visual body, inline text input

The `/jei` demo uses the existing independent, live Kotlin renderer and the same
editor JSON / resource pack. This change is limited to the **outer Paper dialog**
created by `JeiDemoDialog.build(...)` and its search callbacks.

## Screen order

1. **Top:** a clickable bitmap-font button, `Search items...`, built with
   `GridWidgets.button(...)` using the existing `mainField` tileset. Clicking it
   preserves the previous behavior: open the dedicated search editor.
2. **Middle:** the unchanged inventory + JEI visual grid (live items, armor,
   quantities, pagination, and independent layers).
3. **Below the body:** a native `DialogInput.text(...)` field with key `q`,
   initialized to the current filter.
4. **Bottom:** the native multi-action `Apply Search` button. It receives a
   `DialogResponseView`, validates `q` with `TextControl`, and replaces the JEI
   view with the filtered first page.

**Minecraft limitation:** Vanilla clients render dialog elements as body →
inputs → actions. A native `ActionButton` cannot be moved to the top using the
Paper dialog type or DSL. `DialogType.multiAction` requires one or more action
buttons; the bottom submit button is intentionally retained. The top control is
an independently rendered *clickable* button, not a native `ActionButton`.

## Client checks

- `/jei`: top button should appear above both panels and open the dedicated
  search editor; the native text input should appear under the combined body.
- Type `diamond` in the **bottom native input**, press **Apply Search**: page
  resets to 1 and results filter to matching item IDs.
- Clear the native input and Apply: all items return.
- Switch pages, inspect an item and return: active filter is retained.
- `/jeihit`: confirm the top button works with region interactions too.
- Confirm inventory slots/amounts and JEI item glyphs are unchanged.

The browser is server-driven: it does **not** update on each character typed.
Input submitted via the native footer is intentionally separate from clicks
on glyphs and the top custom button (which do not receive the native input
payload). Full visual and input behavior needs an in-game Paper 26.3 client
check; source-level and isolated tests cannot verify the client's positioning.
