# Phase 6 — declarative controls

Implemented and covered by automated verification. The user reported all Phase 6
checks working on 2026-11-05 on their client. Phase 5 was also confirmed working.

## Buttons and toggles

`ButtonComponent` describes an immutable ID, local bounds, label, optional logical
icon ID, tooltip and `ButtonStyle`. It creates a `GuiDefinition<ButtonState>`;
instantiate and attach it to the Phase 5 runtime for each independent control.
State controls the label override, enabled/selected/visible flags and typed click
handler. A hidden control emits neither visuals nor an input region. A disabled
control emits a disabled style and no click action; dispatch also checks current
state to reject clicks queued before a disable/redraw.

```kotlin
val style = ButtonStyle(UiAssetStyle(
    normal = "mygui:button/normal",
    selected = "mygui:button/selected",
    disabled = "mygui:button/disabled"
))
val button = ButtonComponent("mygui:save", "Save", 120, 28, style,
    tooltip = "Save settings", icon = "mygui:save/icon")
val definition = button.definition(assets, fonts)

runtime.open(player) { ui ->
    val save = ui.attach(definition.instantiate(ButtonState(onClick = { click ->
        // click.event contains the actual player and instance/session identity.
        saveSettings(click.event.player)
    })))
    ui.start {
        gui.buildDialog(Component.text("Settings")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            body {
                grid {
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = GridInteractionMode.REGIONS
                    include(save, x = 20, y = 36, zIndex = 2, instanceId = "save")
                }
            }
        }
    }
}
```

Parent placement and z-order use Phase 4's `include`; two instances retain
different callback scopes even when they share the same component definition.
`UiControl.bounds` describes the local rectangle. `ButtonComponent.plan` separates
the independent sprite/text layers from the input rectangle. The `renderControl`
adapter uses existing `GridBuilder`/`GridWidgets`; the old APIs remain supported.
Decorative glyphs carry no click events. The existing interaction compiler still
rounds Y coverage to Minecraft's 9px text bands; logical bounds match the artwork.

Text-only, icon-only and icon+label buttons share this path. Icon-only definitions
must supply an accessible tooltip. Normal, selected and disabled styles reference
logical texture IDs and may apply tints. `/controlsproof` reuses the existing slot
PNG with selected/disabled tints; it creates no flattened screen image. Prepare
all used style/placement variants before writing the pack, as with other assets.
No server-side hover/focus state or animated hover skin is simulated.

`ToggleComponent.definition(assets, fonts)` returns `GuiDefinition<ToggleState>`.
The toggle updates its Boolean state on click and emits `UiValueCommit<Boolean>`
with the scoped sender. Its PNG state and on/off text follow that value. Attach
instances to the runtime to batch the update with other state changes. Button
groups use independent instances; `PaginationState` supplies validated boundaries
and previous/next steps (also used by JEI).

## Native form controls

`RangeControl`, `TextControl`, `BooleanControl` and `SelectControl` expose
`input(currentValue, enabled)` and `read(response, currentValue, enabled)`.
Use `DialogBuilder.input` for their native plans. Inputs follow Minecraft's
vertical form layout; they do not accept arbitrary grid X/Y coordinates.

```kotlin
val volume = RangeControl("volume", "Volume", min = 0f, max = 100f,
    step = 5f, labelFormat = "%s: %s%%")
// Inside the dialog builder:
input(requireNotNull(volume.input(committedVolume)))
// In a scoped native submission decoder:
val nextVolume = volume.read(response, committedVolume) ?: return@submit null
```

The native number range is the supported route for real dragging; its appearance
is controlled by Minecraft. The server reads the submitted value through
`DialogResponseView.getFloat`. No continuous drag-change callback is registered.
These contracts were checked against the pinned API source and
[Paper's dialog documentation](https://docs.papermc.io/paper/dev/dialogs/).
The user subsequently reported the native input checks working in-game.

Ranges reject NaN/infinity, missing values, values outside bounds and off-step
payloads, allowing only float rounding tolerance. A null step allows continuous
numeric values. Text supports a length cap and custom validator; an explicit
empty value is a valid clear when the validator allows it. Selection validates
against the allowed IDs and uses Minecraft's cycling option button, not a floating
dropdown. Boolean reads distinguish missing input from false.

The native API has no disabled-input flag. Disabled definitions omit the native
widget and ignore its submitted payload, preserving the committed value. Show a
read-only summary for that value. Do not render a live input and merely style it
gray as a substitute for disabling it.

The demo binds all values to per-player session state. A valid Apply decodes every
field before changing any state, then batches the entire commit and transition.
`SubmissionGate` is shared by Apply, Clear-and-apply and Cancel in one frame;
only the first valid action wins, including duplicate delivery before the next
scheduled replacement. Session guards reject stale/foreign-player callbacks.
Apply emits a chat receipt and increments a visible commit counter. Reset uses
the native confirmation dialog with the same one-action gate.

Bitmap clicks cannot retrieve unsent native form values. `/controlsproof`
therefore opens its editable form as a separate view, with a static bitmap
summary above it. It has no interactive bitmap controls that would redraw and
discard a draft. Apply commits; Cancel/ESC discards. JEI search retains its
existing Search/ESC commit behavior and now uses `TextControl` validation.

## Optional segmented range

`SegmentedRange` supplies a finite set of step-aligned values. The demo composes
those values into a button group with the selected value highlighted. It is
**click-to-set only**, explicitly labeled “not draggable”. It shares committed
volume state with the native form. No custom pointer backend or shader dependency
is introduced.

## Verification and client checklist

The verification build passed 137 JVM tests. Editor verification passed 65 Node
tests in each editor mode (130 total), 27 Python integration tests, and the
bundle/asset/slot consistency checks. The deliverable is
`build/verification/libs/DialoGui-1.0-SNAPSHOT.jar`.

Tests cover range/step and input validation, disabled payloads, one-action
submission gates, stale/foreign sender rejection, live disabled/hidden guards,
typed toggle events, repeated instances, icon accessibility, separate visual and
input plans, translated rectangle alignment, z-order, and pagination boundaries.
Existing JEI/editor geometry and asset regression checks also run.

Install the verification JAR, restart, accept the resource pack and use
`/controlsproof`:

1. Click both counter buttons. Only the clicked counter should change. Toggle
   Muted; its label and tint should change. The disabled button must do nothing.
2. Click volume steps. The selected step and summary should follow, without
   claiming drag support for that row.
3. Open **Native inputs**. Drag the slider and try keyboard adjustment after
   focusing it. Check the native displayed value. Change the checkbox, name and
   mode, then **Apply**. The overview should show all committed values and one
   new commit; the chat should have one receipt. Dragging alone should not send
   server commit receipts. Verify the bitmap summary stays aligned above inputs.
4. Change values again, then Cancel/ESC. The previous committed values should
   remain. Try **Clear name + apply**, then Reset/Keep settings and Reset/Reset.
5. Check two players have independent settings/counters. Recheck `/jeihit`
   search, clear, pagination and inspection after its shared-helper migration.

The user reported these checks working. The runtime still sends direct dialog replacements with
`DialogAfterAction.NONE`; it never closes the dialog before replacement.
