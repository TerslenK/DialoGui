# Phase 2 — independent interaction compiler

Status: compiler and demo integration implemented; the user confirmed the corrected
hitboxes work in their Minecraft setup on 2026-11-05. Cross-client testing remains open.
Typed callbacks and native input routing are implemented. The user also confirmed
pagination, search, item inspection, Back and Filter work in-game. Phase 2 is
accepted for the tested setup; simultaneous two-player testing remains unconfirmed.

## API and behavior

```kotlin
grid {
    renderOrder = GridRenderOrder.LAYER_MAJOR
    interactionMode = GridInteractionMode.REGIONS
    hitRegion("inspect", x = 18, y = 18, width = 72, height = 36,
        priority = 10,
        click = ClickEvent.runCommand("/jei"),
        hover = HoverEvent.showText(Component.text("Inspect items")))
    // Define visual layers separately. Their zIndex does not set event priority.
}
```

- `GLYPHS` remains the default, retaining existing glyph events and row-major hitboxes.
- `REGIONS` requires layer-major rendering and clears click/hover recursively from
  visual components. Declare regions for all intended actions in that mode.
- Higher priority wins an overlap; later declaration wins ties. The compiler splits
  horizontal intervals into nonoverlapping spans before creating text components.
- Disabled regions retain hover and block underlying click actions. Hidden regions
  are omitted entirely, including from bounds.
- Region coordinates translate through nested `include` calls. Each inclusion
  prefixes IDs with its component ID and local inclusion ordinal, so repeated
  component instances do not share region identities. Reordering includes can
  change those IDs; they are not durable session identifiers.
- Existing Adventure/Paper click events are retained directly. There is no new
  global string-dispatch callback registry.
- Widgets register button/item regions in region mode. Empty item slots have no
  region; each present item keeps its own tooltip and click event.
- The imported Inventory + JEI adapter registers its actual saved button bounds.
  Layout geometry, live inventory mapping and the adjusted stack counts are preserved.

## Minecraft text limitations

Regions compile to styled space-font advances on **9px text-line bands**, followed
by the visual stream. The first line rewinds before drawing, so event spans do not
shift the artwork. Every output line has the same final advance.

Logical Y bounds expand outwards to all intersecting text lines. A region from
Y=24 to Y=42 covers bands starting at 18, 27 and 36. Adjacent regions can therefore
compete for a boundary band; the normal priority/tie rule resolves it. This is not
pixel-exact rectangular hit-testing. Test edges carefully before promoting the mode
to a default, particularly for JEI's non-aligned rows and transparent icon margins.
Client handling of styled spaces and negative advances is still an acceptance gate.

### Correction after the first client test

The user reported that only a shallow strip at the top of the left panel was
interactive. Inspection of the official 26.3 client (SHA-1
`e877b6a07acd633fb3bb475002175cec036e7b87`) identified a missing client bound:
`Font.PreparedTextBuilder.addEmptyGlyph` records space-glyph `EmptyArea` objects
without calling `markSize`. `ActiveTextCollector.findElementUnderCursor` first
rejects text whose prepared bounds are null/outside the pointer. Thus the first
line had bounds from its visible artwork, while later space-only rows did not.

Each interaction line now includes fully transparent 1×9 bitmap anchors at both
horizontal ends, with their 1px advances compensated. Unlike space glyphs,
bitmap glyph quads contribute prepared bounds. These anchors carry no events,
paint no visible pixels, and keep the existing line width and region ownership.
Custom font contexts opting into REGIONS must implement `interactionLineAnchor()`;
the demo context generates its font/PNG automatically. Glyph mode is unaffected.

The IDE debugger endpoint was unavailable; diagnosis used the official client
bytecode and the user's reproduction, followed by JVM/resource regression tests.
After installing the corrected build, the user reported “it all works now”. This
confirms the reported shallow/missing hitbox problem is resolved in their setup;
it does not establish behavior across other client versions or mod configurations.

## In-game test

Install `build/verification/libs/DialoGui-1.0-SNAPSHOT.jar`, restart the server and
accept the refreshed pack. Existing `/jei` remains the comparison implementation.

1. Run `/hitproof`. There are two matching panels; the second is translated right
   and down. On either panel, the outer light area should show “Base” and open
   `/testgui`. The dark inset should show “Priority 10” and open `/jei`. The small
   light center should show “Disabled” and perform no click action.
2. Probe both sides of every boundary, including the translated second panel.
   The disabled center must never fall through to either action below it.
3. Run `/jeihit`. Compare visuals with `/jei`; test first/last icons on each row,
   hover in transparent margins, pagination, search and clearing. Verify the
   disabled previous-page/clear controls do not activate an underlying action.
4. Verify populated player slots show the correct hover, remain read-only, and
   keep the same item/count positions. Record any tooltip that belongs to a
   neighboring slot, especially at a 9px band boundary.

## Automated validation and remaining work

`GridInteractionsTest` covers overlap priority, tie order, disabled/invisible
regions, fractional/negative bounds, nested repeated instances, invalid inputs,
region-only grid dimensions, recursive removal of legacy glyph events, per-item
actions, and independence from visual z-order. The existing renderer, editor
parity and asset suites also pass.

`DialogSessionTest` additionally covers repeated component instances, wrong-player
and non-player rejection, stale callbacks, transitions during dispatch, isolated
player search values, malformed submissions, expiry, disconnect and shutdown.

## Typed callback sessions

`DialogSessions` owns one active screen per player. Both `/jei` and `/jeihit` share
the same owner. Opening another browser page, search form or item detail screen
replaces that player's session, so old callbacks stop dispatching immediately.
Demo commands also invalidate the previous session. Disconnect and shutdown clear
sessions; callbacks expire after 30 minutes. Paper still registers its own callback
IDs. This layer adds sender/session validation without parsing command strings.

```kotlin
enum class ItemAction { INSPECT, SEARCH }
val session = sessions.begin(player.uniqueId)
val item = session.component("inventory/item")
val inspect = item.click(ItemAction.INSPECT, itemId = "minecraft:stone") { event ->
    // event.player, componentId, instanceId, session, action, itemId, value: Unit
    event.player.sendMessage(Component.text(event.itemId!!))
}
val search = session.component("search").submit(ItemAction.SEARCH,
    read = { view -> view.getText("q")?.takeIf { it.length <= 256 } }) { event ->
    // event.value is String; dispatch occurs only for this session's player.
    openResults(event.player, event.value)
}
```

Call `component(...)` once for each component inclusion and bind its actions in
that scope. Repeating the same logical ID produces distinct UUID instance IDs.
These are callback identities; the region compiler's translated inclusion paths
still identify geometry. Reusing the same already-bound ClickEvent deliberately
shares its handler; `include` does not clone arbitrary external callbacks.

Use this API on the server thread and share the `DialogSessions` owner across
screens that should invalidate each other. Other plugin screens must explicitly
close or replace a session; there is no general client-close notification here.
`JeiDemoDialog.build()` is a resource/layout preview with no player callbacks;
`open(player)` binds a playable dialog. Pack preparation registers no callbacks.

## Native input commit timing

Glyph clicks carry `Unit`; they never read native form values. `submit` registers
a Paper `DialogActionCallback` and decodes its `DialogResponseView` only after
checking the sender and session. A null decoder result rejects a submission.
JEI accepts an explicit empty query, rejects missing/oversized text, and limits
the native field to 256 characters. Each accepted submission opens a new browser
session at page zero with a fresh inventory snapshot.

The commit point is invocation of the native custom action: pressing Search, or
the search notice's cancel/ESC action. The local 26.3 server implementation of
`NoticeDialog.onCancel()` returns its button's action, confirming that both paths
use the same handler. Paper 26.3 build 241's `DialogActionCallback` provides the
response view at action invocation; it does not expose per-keystroke updates.
Typing, glyph clicks and reopening alone do not submit a form. No dragging or
change-stream events are simulated.

For acceptance, use `/jeihit`: search via Search and ESC, clear the query, page,
inspect an item, return and filter. Repeat in `/jei`, switch between the commands,
and with two players search for different items simultaneously. The searches and
live inventories must remain independent. The user confirmed the browser interaction
flow works in a live Minecraft client, including Back and Filter after inspection.
Player isolation has automated coverage; simultaneous two-player and cross-client
acceptance have not been explicitly reported.

Stack-count labels also move 4px left in this revision (`slotX + 4`, `slotY + 8`),
preserving the previously accepted vertical position.
