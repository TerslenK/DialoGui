# Phase 5 — per-player state and data providers

Implemented on the pinned Paper build. The user reported all Phase 5 checks
working on 2026-11-05. Automated checks cover the runtime. The user had also
confirmed Phase 4's `/guiproof` before these changes.

## State and replacement

`PlayerUiRuntime` owns one `UiSession<Dialog>` per viewer. A session attaches
independent `GuiInstance` objects, owns their callbacks, and schedules redraws
when their state changes. Definitions remain reusable recipes. Keep mutable
viewer data out of definition captures and create fresh instances for each player.

```kotlin
val runtime = PlayerUiRuntime(plugin, DialogSessions())
val counter = guiDefinition("example:counter", { 0 }) { instance ->
    val click = instance.scope("increment")?.click("increment") {
        instance.update { it + 1 }
    }
    layer {
        id = "value"
        structure("X")
        ingredient('X', Component.text(instance.state.toString()))
    }
    hitRegion("increment", 0, 0, 18, 18, click = click)
}

runtime.open(player) { ui ->
    val instance = ui.attach(counter.instantiate())
    ui.start {
        gui.buildDialog(Component.text("Counter")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            body {
                grid {
                    interactionMode = GridInteractionMode.REGIONS
                    include(instance, instanceId = "counter")
                }
            }
        }
    }
}
```

Create and attach instances before `start`. Use immutable state values and return
a changed value from `update`; equal values suppress invalidation. Mutating an
object in place cannot reliably signal a change. `ui.state(initial)` supplies the
same semantics through a `MutableState` with `read`, `set`, and `update`.

Changes coalesce into one replacement on the next player scheduler tick.
`ui.batch { ... }` also defers scheduling until the outermost batch finishes.
The renderer reads the latest state. A change during rendering queues a following
frame. This batches rendering; it does not roll back state if a batch throws.

Replacement calls `player.showDialog(newDialog)` directly. It never closes the
client dialog first. Reactive dialogs must set `DialogAfterAction.NONE`, including
native search and inspection forms, so a click does not close the old view before
the replacement arrives. `/guiproof` previously used the default CLOSE setting.
This is still a full dialog rebuild, not a client-side patch of individual pixels.

Each replacement gets fresh callback scopes; previous-frame actions become inert.
Instances retain their state across frames. Closing the runtime session cancels
queued work and callbacks without sending a client close operation.

## Read-only data and explicit refresh

`ui.provider { readSnapshot() }` reads lazily, at most once per render revision.
Repeated reads in that frame use the same snapshot, including a null value.
`StateProvider.map` derives values from a provider. Bind a definition's state to
read-only data before attaching it:

```kotlin
val inventory = ui.provider { PlayerInventorySnapshot.capture(player.inventory) }
val inventoryGui = ui.attach(inventoryDefinition.instantiate().bind(inventory))
// Include inventoryGui in the renderer. Calling update on it is rejected.
```

`ui.invalidate()` or `runtime.refresh(player)` queues a new frame and refreshes
providers when next read. Inventory uses the viewer's own 41-slot snapshot and
does not modify Bukkit items. It refreshes whenever the browser is rendered;
there is no background inventory polling.

JEI keeps page/query in its component instance while navigating browser, search,
and inspection views. `PagedDataSource` caches filtered results until the query
changes, clamps page indexes and copies only the selected page. Each browser
instance owns its cache. The main JEI dialog includes a native search text field;
**Apply Search** submits and validates its contents, then resets to page 1. A
pack-rendered button above the grid still opens the dedicated search dialog.
Search is not live-updated per keystroke, and glyph/button clicks within the
body do not receive native input values.

## Thread ownership and lifecycle

Open, read and update on the player's owning thread. The adapter checks
`Bukkit.isOwnedByCurrentRegion(player)` and queues replacements through
`player.scheduler.run`. Off-thread producers must marshal results to that
scheduler before publishing UI state. Provider reads occur during rendering on
that same owning thread. `UiScheduler` can be substituted for deterministic tests.

Quit, plugin disable, scheduler retirement and render failure dispose sessions.
Opening another managed view disposes the previous one. Call `runtime.close(id)`
before an unmanaged screen; the demo does this for its other commands. A newer
session in the shared `DialogSessions` also prevents an older queued redraw.
Callback expiry is checked before replacement.

This adapter uses entity scheduling, but the complete demo plugin has not been
certified for Folia and is not declared Folia-supported. Its startup/asset pipeline
still uses the existing Paper scheduling model.

The pinned API does not supply a generic dialog-dismiss event used by this
runtime. Closing the browser with ESC therefore does not immediately clear its
tracked state. There is no polling to reopen a dismissed view. The explicit
`/uirefresh` command can reopen the last tracked view until it expires or another
view replaces it. Refreshing an open search form restores its last committed
query; unsubmitted input is client-owned.

## Verification and in-game checks

The isolated verification build passed 123 JVM tests. Editor verification passed
65 Node tests in each of the standalone and modular modes, 27 Python integration
tests, and the bundle/asset/slot consistency checks.

Runtime tests cover coalescing, nested batches, equal writes, read-only and nullable
snapshots, instance ownership, independent viewers, callback renewal, retirement,
render errors, thread guards, cancellation, changes during rendering and paging.
Existing geometry/editor checks retain the original layout and count positions.

Install the new JAR, restart and accept the generated resource pack:

1. `/guiproof`: click both panels repeatedly. Only the clicked panel's number
   should increase and its gem should alternate diamond/emerald. Check that
   replacements no longer flash the game screen.
2. `/jeihit`: paginate, search with Search/ESC, inspect an item and use Back or
   Filter. Back should preserve page/query; clear/search/filter should reset page.
3. Close JEI, change inventory stacks, then run `/uirefresh`. It should reopen
   the tracked browser at its saved page/query with the new items and amounts.
4. With two players, use different queries/pages, inventories and counter values.
   Changing one player's UI must not change the other's.

The user reported all checks working. This is client-reported acceptance, not an
automated claim about native rendering or a full Folia certification.
