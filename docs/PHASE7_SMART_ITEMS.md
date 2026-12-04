# Phase 7 — context-aware items

Implemented with automated coverage. The user confirmed Phase 7 working on
2026-11-05, including `/smartproof`, before proceeding to Phase 8.

## Identity and context

`GuiItem<T>` is an immutable item snapshot with a stable ID, data, selected,
enabled and visible flags, visual z-order, an optional connection group and an
optional typed `UiItemClick<T>` handler. Keep its ID stable when moving it.
`SmartItems<T>` resolves a sparse list of these snapshots into `ResolvedItem<T>`
values. One model belongs to one GUI instance; no cache is shared across players.

Each sprite provider receives `ItemContext<T>`:

| Field | Meaning |
|---|---|
| `id` | Stable item identity, independent of its position |
| `index` | Zero-based ordering among visible items |
| `slotIndex` | Physical position in the sparse input list |
| `row`, `column` | Physical coordinates, derived from `slotIndex` |
| `zIndex` | Visual stacking; never used as an item ordering index |
| `neighborMask` | Connected neighbors using the existing blob convention |
| `selected`, `enabled` | Current item state |
| `parent` | Logical ID, unique instance UUID, columns, rows and visible item count |
| `data` | Immutable application data, such as an item ID and stack amount |

Null and invisible entries leave holes. Duplicate IDs are rejected, including
hidden entries. Parent dimensions are fixed for a model; create a new model when
changing the grid shape. Inventory examples retain their original physical slot
positions rather than compacting away empty slots.

## Sprite providers and caching

```kotlin
// Inside a GuiDefinition renderer. remember retains derived data per instance.
val model = instance.remember("items") {
    SmartItems<String>("example:row", columns = 6, rows = 1) { context ->
        ItemAppearance(
            iconId = context.data,
            background = if (context.selected)
                ItemSprite.Texture("inventory:slot")
            else ItemSprite.Connected("gui:panel"),
            tint = when {
                !context.enabled -> 0x777777
                context.selected -> 0x83e59a
                context.index == 0 -> 0x8cbfff
                context.index == context.parent.itemCount - 1 -> 0xffd36e
                else -> 0xffffff
            },
            tooltip = Component.text("${context.id}: position ${context.index}")
        )
    }
}
val resolved = model.resolve(items) // List<GuiItem<String>?>
smartItemBackgrounds(0, 18, resolved, assets)
widgets(fonts) {
    smartItemGrid(0, 18, 6, 1, resolved, icons,
        onClick = { item -> model.click(item.context.id, instance.scope("item-${item.context.slotIndex}")) },
        iconAtRow = { id, row -> vanillaIcons.forShift(19 + row * 18).icon(id) })
}
```

An appearance can reference a named texture, an atlas sprite index, a connected
tileset, an item icon, a tint and a tooltip. IDs remain logical asset names; the
existing asset compiler supplies glyphs/fonts. Prepare all positions and visual
variants before exporting the resource pack.

Sprite providers must be pure functions of immutable context data. Results are
cached by stable ID and full context equality. Unchanged redraws reuse them;
selection, data, order or neighbor-mask changes recompute affected entries.
Changes to the parent item count also invalidate every context that exposes that
count. Callback closures are refreshed independently and do not invalidate sprite
results. Removed/hidden items are evicted. Invalid input and failed providers do
not publish a partial new layout.

`GuiInstance.remember(key) { ... }` owns derived caches across frames. Use one type
per key. Mutable viewer state still belongs in instance/session state; `remember`
does not itself invalidate a dialog. For an external resource dependency, call
`model.invalidate()` followed by `ui.invalidate()`; prefer representing changing
provider inputs directly in immutable `data`.

The runtime still batches and replaces whole Paper dialogs. Incremental work here
means provider evaluation, not partial network packets or client-side pixel patches.
The model's `evaluations` counter counts provider calls and is shown by `/smartproof`.

## Neighbors and lightweight tiles

`TileNeighbors` is shared with `BlobTileset`; its mask uses N=1, W=2, E=4, S=8,
NW=16, NE=32, SW=64, SE=128. Diagonals connect only when their two adjacent sides
also connect. Neighbors never wrap across row boundaries. Visible items with the
same non-null connection group connect; disabled items still occupy their cells.
Set the group to null to disconnect an item without hiding it.

`ItemSprite.Connected` calls the existing tileset lookup; no second autotile table
or image compositing path is introduced. Atlas and texture providers remain
available when selection/order should choose entirely different artwork.

`Tile` and `GuiItem` share `UiElement` identity, visibility and z-order. A decorative
`GridBuilder.tile(...)` emits only a sprite layer: it owns no callback, tooltip
region or player session. Existing `autoTile` grids remain available for large
decorative structures. Rich items register input only where needed. PNG-only
items get rectangular actions/tooltips through `smartItemBackgrounds(...,
onClick = ...)`; icon items use `smartItemGrid` for those events.

## Interaction and existing layout compatibility

`model.click(id, scope)` dispatches using the current resolved entry and its stable
ID. The event contains the typed context plus the validated sender/session.
Disabled, hidden or removed entries do not dispatch. The existing `DialogSessions`
guard rejects stale frames and other players. Apply changed snapshots with
`resolve` before expecting a model to observe them; the demo does this during the
scheduled frame replacement. Model methods run on the UI owning thread.

`smartItemGrid` adapts the existing `itemGrid` renderer. Cells remain 18px, icons
16px, and imported row-specific fonts keep their original offsets. Entries with
the same z-order form one overlay layer; different z-orders form separate layers
without changing physical slot positions. Parent transforms and callback scopes
continue through normal GUI inclusion. The native 9px hit-band limitation remains.

JEI now remembers a catalog model per instance. Each of its 112 visible positions
has separate context, tooltip and inspection action. Inventory remembers four
models for armor, offhand, storage and hotbar. Their 41 positions use the viewer's
actual immutable snapshots, with no inventory mutation or item-grant callback.
Empty positions remain blank. Count text remains at `slotX + 4, slotY + 8`.
The original 17-layer JSON and all static geometry remain unchanged.

## Client checklist

Verification passed 152 JVM tests, 65 Node tests in each editor mode (130 total),
27 Python integration tests, and asset/bundle/slot consistency checks. The JAR is
`build/verification/libs/DialoGui-1.0-SNAPSHOT.jar`.

Install the new JAR, restart and accept the regenerated pack:

1. `/smartproof`: hover the A–F items to inspect stable ID, logical index, physical
   slot and neighbor mask. The left edge is blue, right edge gold, selection green.
2. Select an item, then Rotate right, Reverse or Selected left. Its selection
   should follow its identity; edge styling and tooltip coordinates should follow
   its new position.
3. Disable / enable the selected item. Disabled items turn gray and cannot be
   selected by clicking. Reset restores all defaults, including disabled items.
4. Toggle gap. Slot 2 becomes empty, later slots stay in place, and connected
   borders stop at the gap. Toggle again to restore it.
5. Note the sprite-evaluation count, then `/uirefresh`. It should not increase for
   unchanged data. Selecting a different item recomputes only the affected states;
   reordering or changing item count can require more evaluations.
6. `/jeihit`: recheck search, paging, item inspection/Back and the actual inventory
   icons, amounts and tooltips. `/jei` retains its legacy interaction path.
7. With two players, verify that selections, order, cache counts and inventories
   remain independent.

Automated coverage includes all 256 neighbor inputs, sparse ordering and geometry,
cache reuse/invalidation/eviction, stable callbacks, per-instance caches, disabled
and sprite-only items, decorative tiles, and all 112/41 imported positions. Client
pixel appearance is still verified by the checks above.
