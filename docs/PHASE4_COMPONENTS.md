# Phase 4 — reusable GUI definitions and instances

Implemented and covered by automated tests. The user confirmed `/guiproof` on
2026-11-05. The recomposed `/jeihit` remains on the next client checklist.

## Definition versus instance

`GuiDefinition<S>` is a reusable recipe with an initial-state factory. Calling
`instantiate` creates a `GuiInstance<S>` with its own UUID, state and callback
scopes. Use immutable state values and `update { old -> new }`, or a factory that
creates fresh mutable values. Keep per-player data out of shared recipe captures.
Instances optionally bind to a Phase 2 `DialogSession`; resource previews omit it.

```kotlin
val counter = guiDefinition("example:counter", { 0 }) { instance ->
    val click = instance.scope("increment")?.click("increment") {
        instance.update { count -> count + 1 }
        // Attach to a Phase 5 UiSession for automatic replacement.
    }
    layer {
        id = "value"
        structure("X")
        ingredient('X', Component.text(instance.state.toString()))
    }
    hitRegion("increment", 0, 0, 18, 18, click = click)
}
val left = counter.instantiate(session = session)
val right = counter.instantiate(session = session)
// Inside the outer dialog's grid:
renderOrder = GridRenderOrder.LAYER_MAJOR
interactionMode = GridInteractionMode.REGIONS
include(left, instanceId = "left")
include(right, x = 126, y = 18, zIndex = 10, instanceId = "right")
```

`scope(localId)` returns the same callback scope within an instance and a different
scope for every other instance. Phase 2 still validates the sender/session. A
screen transition should replace the owning session, as the demos do, to invalidate
callbacks from the previous dialog. Standalone instances do not redraw an already
sent dialog. [Phase 5](PHASE5_STATE.md) attaches instances to a reactive session
that schedules replacement when their state changes.

Instantiate again for independent state. Reusing the same instance intentionally
shares state and callback identity. Supplying the same mutable state object to two
instances also shares that object; the library does not silently deep-copy user data.

## Composition and bounds

Both `GridComponent` and `GuiInstance` can be included recursively. Each inclusion
gets fresh builders, local ingredient maps and translated layers/regions. Explicit
instance IDs must be unique within their parent; automatically generated IDs remain
available for existing `gridComponent` code. Local layer IDs are checked for
duplicates, and missing ones receive local indexes. Draw commands retain the source
layer ID plus a separate inclusion path, keeping imported geometry traceable.

Translations accumulate through parents. The optional `zIndex` is an additive
visual offset; region priority is unchanged. This is not an isolated stacking
context or clipping/scaling operation. Recursive inclusion fails with a path such
as `example:a -> example:b -> example:a`; recursive instantiation of a definition
is also caught. A maximum depth of 64 bounds noncyclic nesting.

`include(...)` returns `GridPlacement(instancePath, bounds)`. `GridBuilder.bounds()`
reports logical bounds including the origin, reserved rows, translated components,
visible regions and widget extents. These are layout bounds, not a tight alpha mask.
Invalid inclusion does not append partially translated layers to the parent builder.

## Labels and icons

Widget label and item fonts already encode Y in their ascent. Translation now
registers a matching font variant and preserves its click/hover/style, instead of
moving only the surrounding panel and hitbox. Widget bounds also include their
actual logical position. `VanillaItemIcons` supplies `IconProvider.translate`;
custom icon providers must implement it to support nonzero vertical translations.

Widget Y translations must use integer pixels. Label ascent and icon ascent/range
limits are validated; unsupported upward shifts fail rather than exporting invalid
font JSON. Named bitmap assets continue using the Phase 3 context's normal variants.
Build all placements before writing the pack so translated fonts are included.
Legacy glyph-mode spacer hitboxes still cannot move vertically; use `REGIONS` for
translated interactive components. The existing 9px interaction-band limit remains.

## Inventory + JEI migration

The exact 17-layer uploaded JSON remains the geometry source:

* Inventory definition: 9 structural layers and 4 live player item groups, with
  current stack counts and hover text.
* JEI definition: 3 structural layers and its 112-position item grid, plus labels
  and browser actions. Query/page/results/actions live in its instance state.

The importer derives JEI's origin from its source layers (currently X=200), trims
unused leading columns and expresses the component locally. The outer grid places
Inventory at X=0 and JEI at that derived origin. Item and label positions subtract
the same origin, so their final coordinates are preserved. Counts remain at
`slotX + 4, slotY + 8`. No composite panel image or replacement source layout is used.

The browser editor's Compose command still makes a snapshot. This phase introduces
runtime definition/instance reuse; it does not change that editor command into a
live component reference.

## Verification and client acceptance

Tests cover independent state factories and scopes, repeated definitions, nested
translation, z-order versus hit priority, logical bounds, hidden layers, cycle
rejection, repeated local names, and translated label/icon fonts. Shared editor/JVM
fixtures still check the original 17 layers and 41/112 item positions; an additional
fixture moves the Inventory and JEI structural parts independently and verifies
every source cell and button region.

Install the updated JAR, restart and accept the regenerated pack:

1. `/guiproof`: two matching panels with labels and diamond icons. The right panel
   is 126px right and 18px lower. Clicking either panel or diamond should increment
   only that panel's number, with its label/icon/tooltip staying aligned.
2. `/jeihit`: check the established Inventory + JEI appearance, stack counts,
   tooltips, pagination, Search/ESC, inspection, Back and Filter.
3. `/jei` remains available to check the legacy glyph interaction mode.

The Phase 4 instance diagnostic is confirmed in-game. Phase 5 extends it with
automatic replacement and alternating gems; those changes need a fresh check.
