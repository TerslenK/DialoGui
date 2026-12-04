# DialoGui 2.0 — Development Roadmap (Revised)

**Updated:** 2026-11-05  
**Focus:** Independent bitmap-font layers · Reusable GUIs · CoreUi-inspired buttons and sliders · Smart items · Reactive state · Compatible asset pipeline · Web editor  
**Status:** Implementation plus acceptance tracking. Snippets explicitly labelled proposed remain sketches; implemented APIs are linked in the phase notes.

## Current status after integration review

The core remains aligned with this roadmap. Phases 1-7 have automated coverage
and user-reported checks in the current client setup. Those reports do not prove
a client/mod compatibility matrix, instrumented slider timing, or every populated
inventory-slot combination. Older baseline counts below are historical snapshots.

| Area | Current state |
|---|---|
| Shared component/state/control APIs | Editor exports now use `GuiDefinition`, `GuiInstance`, `ButtonComponent`, `SmartItems` and `UiSession` |
| Inventory + JEI composition | Canonical editor export has two linked sources (13 + 4 layers); global draw and hit geometry matches the flat import in JVM tests |
| Assets and lifecycle | Editor bundles merge into one `UiAssets` registry and share the plugin's `PlayerUiRuntime`; inventory snapshots live in the library |
| Preview semantics | Selected/order tint, named query/page bindings and shared button dimensions align with runtime; screenshot comparison remains open |
| Phase 8 | Integration implemented; browser/client acceptance and broader style/tileset authoring remain open |
| Phase 9 | Unified legacy/linked export, migration and full end-to-end compatibility checks remain open |

The next client checks are `/editorproof` and `/editorproof inventory` against the
editor examples. See [the integration workflow](docs/PHASE8_EDITOR.md). Do not
interpret passing automated tests or completed implementation boxes as new client
acceptance.

## 1. Project Vision

Make DialoGui a **composable Minecraft Paper Dialog API UI framework** with reusable components, responsive controls and live item data. Borrow the **developer ergonomics** of CoreUi (declarative controls, polished buttons, sliders, per-session state) and the **nested GUI/item concepts** of InvUI, without converting DialoGui into an inventory GUI or adopting a shader-dependent renderer.

### Canonical integration fixture: `jei + inventory.json`

The latest user-provided editor export, not an older screenshot or 13-layer intermediary, is the source of truth for the Inventory + JEI geometry:

- **17 original editable layers total:** 13 Inventory layers (9 structural/decorative layers plus 4 live item-overlay layers) and 4 JEI layers.
- **Inventory:** 41 viewer-specific slots = 4 armor + 1 offhand + 27 main storage + 9 hotbar. The four `A`-marker layers are **positions for live item content**, not barrier textures or baked artwork.
- **JEI:** 112 catalog items per page (8 columns × 14 rows) with per-item hover and click, searchable/paged results, and per-player state.
- **One dialog:** The Inventory GUI and JEI GUI must be reusable, nestable components; all 17 layers stay individually editable and composed at runtime.
- **Player inventory remains read-only by default.** JEI clicks inspect/filter items; they must not silently grant, remove or rearrange ItemStacks.
- **Reference appearance:** Match the user's actual editor data and last working in-game screenshot without pre-rendered GUI panels, slicing screenshots, or full-panel strip textures.

### Compatibility and rendering policy

1. **Vanilla resource-pack bitmap fonts and PNGs are the default renderer.** Preserve original textures and autotiles as independent assets; resolve glyph metrics, spacing and z-order in Kotlin.
2. **No shader dependency in the core.** Iris/Oculus and other modded clients are compatibility targets, not assumed to behave identically. Test representative client configurations.
3. **Shader experiments are optional, isolated and non-blocking.** A tiny shader or transparent-dialog-background experiment may be explored later, but the complete UI must remain usable if it is disabled. Do not claim the white dialog box can be removed safely without testing the specific Minecraft version.
4. **No fake dragging.** Use a native Paper/Minecraft numeric range input for a genuinely draggable slider where supported. A bitmap-font segmented slider is click-to-set unless an independently verified continuous pointer-input mechanism exists.
5. **Keep backwards compatibility** with `GridBuilder`, `GridWidgets`, existing `.dialog` imports and current demos through adapters while the new component APIs mature.

### Target architecture

```text
Editable project: 17 source layers + asset IDs + component definitions
                           │
                           ▼
                   Component / layout tree
               (x/y transforms, bounds, order)
                           │
              ┌────────────┼──────────────┐
              ▼            ▼              ▼
        Draw commands  Interaction plan  Input controls
       glyphs/textures  hits/callbacks    native range/text
              │            │              │
              └────────────┼──────────────┘
                           ▼
              Paper Dialog API compiler
                           │
                           ▼
                Per-player UiSession
              state + inventories + JEI
                           │
                           ▼
             Vanilla or modded MC client
```

**Separate concepts:** `index` is an item's ordering, `x/y` are positions, `zIndex` controls visual stacking, and interaction priority determines overlapping click behavior. None is a substitute for another.

## 2. Development Phases at a Glance

| Phase | Focus | Complexity | Prerequisites |
|---|---|---|---|
| 0 | Stable, reproducible baseline | Small | First |
| 1 | Independent glyph/layer renderer | Large | Phase 0 |
| 2 | Independent interaction and hitbox compilation | Large | Phase 1 interfaces |
| 3 | Asset registry, font compiler, style assets | Medium | Phase 0; coordinate with 1–2 |
| 4 | Nested GUI/component definitions | Large | Phases 1–3 contracts |
| 5 | Per-player sessions, state, data providers | Large | Phase 4 contracts |
| 6 | **Declarative controls: buttons, native draggable sliders, toggles, styles** | Large | Phases 2–5 |
| 7 | Context-aware smart items | Large | Phases 4–6 |
| 8 | Web editor support for components and controls | Large | Stable core APIs |
| 9 | Unified export and end-to-end tests | Medium | Phases 3–8 |
| 10 | Documentation, migration, stable release | Medium | Phase 9 |

These are dependency milestones, **not delivery dates**. The first technical effort should remain rendering correctness, rather than endlessly rewriting the JEI demo.

---

## Phase 0 — Establish a Reliable Baseline

**Goal:** Preserve a known-working runtime and make the repository reproducibly buildable and testable before changing the renderer.

**Historical automated baseline (2026-11-05):** A clean JDK 25 build against pinned Paper `26.3.build.241-stable` passed, including **73 JVM tests**. The standalone and modular editors each pass **58 tests**, and **27 Python integration tests** pass. Bundle/catalog parity and Inventory/JEI asset/slot checks pass through `python -B tools/verify_editor.py`. The clean build used isolated `build/verification` output because the standard plugin JAR is locked. CI is configured but has not run remotely. See [the baseline guide](docs/PHASE0_BASELINE.md).

**User-provided client evidence (2026-11-05):** `/jei` shows the full catalog and populated hotbar without obvious clipping. The `/layerproof` screenshot shows both rows of four diamonds fully visible over the inset panel. The user confirms both demos' interactions work in the current setup, including the requested `/layerproof` hover/click check. Evidence is recorded in [the baseline guide](docs/PHASE0_BASELINE.md). Exact runtime versions/mod configuration and all 41 populated inventory mappings remain unverified. These observations do not establish acceptance across clients.

### Tasks

- [ ] Select one canonical project tree from the reorganized source; archive experimental JEI-specific workarounds.
- [x] Run the existing JavaScript editor suite (**58 tests passing in each editor mode**).
- [x] Compile the **full** Kotlin library using the configured Java 25/Paper dependencies, not only isolated API stubs.
- [x] Ensure test tasks work in a documented local development setup; CI workflow added, remote run pending.
- [x] Add focused baseline tests for `GridBuilder`, `GridWidgets`, autotiling, component composition, asset compilation, and imports.
- [ ] Preserve a known-working copy of existing JEI behavior before renderer changes.
- [x] Create a minimal Paper plugin/demo for actual client-side rendering checks (`/layerproof`).
- [x] Document a repeatable in-game screenshot and interaction test process (execution pending).
- [x] Verify the existing asset ZIP extraction path-safety regression test.
- [x] Ensure every PNG referenced by the demo-pack resource manifest is shipped (including `player_background.png`, `right_arrow.png`, and `item_slot.png`); automated installer tests cover an empty target directory. Real server deployment remains part of client acceptance.
- [x] Pin/verify Paper 26.3 development dependencies and run full compilation with JDK 25.
- [ ] Record the default `/jei` screenshot, `/layerproof` click/hover behavior, and known-working fallback in a reproducible test log.

**Exit criteria:** Existing source builds reproducibly; tests have known results; the renderer can be tested inside Minecraft. A successful `/layerproof` demo is useful evidence, but does not by itself establish a reproducible clean build or correct z-order for all 17 layers.

---

## Phase 1 — Independent Layer Rendering

**Implementation status (2026-11-05):** Independent layer rendering, source
geometry, font positioning and bitmap hitbox fixes have automated coverage and
user-reported acceptance in the current setup. The experimental composite-strip
backend is removed. New editor-export composition still needs its own client
comparison; cross-client rendering remains unverified. See `docs/PHASE1_RENDERER.md`
for the historical implementation record.

**Goal:** Fix visual overlap and clipping in the renderer itself, without pre-baking GUI backgrounds.

**Editor parity correction (2026-11-05):** The user clarified that working demos
still differed from the editor design. The supplied JSON is identical to the
bundled source. Runtime slot offsets, arrow sizing, JEI icon centering and label
positioning have been corrected and checked against shared editor/JVM fixtures.
See [alignment details](docs/EDITOR_RUNTIME_PARITY.md). The user subsequently accepted the alignment changes and requested the final
count offset (x + 4, y + 8). This acceptance applies to the existing browser,
not automatically to the new editor-export path.

### 1.1 Shared coordinate model

A reusable component has local coordinates. Its parent supplies a translation into dialog coordinates. Layers preserve their own:

- Grid and autotile structure.
- Cell dimensions and rendered dimensions.
- X/Y offsets and visibility.
- Logical order and `zIndex`.
- Texture and font references.

Proposed internal type:

```kotlin
data class LayerTransform(
    val x: Float,
    val y: Float,
    val width: Int,
    val height: Int,
    val zIndex: Int
)
```

Start with **translation-only** nested transforms. Defer scaling and clipping until their font and input implications are understood.

### 1.2 Draw-command intermediate representation

Build a position-aware representation *before* producing Minecraft text components.

Candidate commands:

- `DrawGlyph`
- `DrawAutotile`
- `DrawTexture`
- `DrawText`
- `DrawItemIcon`
- `HitRegion` (kept in a separate interaction collection; never mixed into visual z-order)

Each visual command carries a layer/component identity, coordinates, intrinsic dimensions, asset reference, and stacking order. This keeps grid traversal separate from Minecraft font emission.

### 1.3 Rendering order

Existing modes have different behavior:

- **`ROW_MAJOR`:** Interleaves layers row by row. Later background rows can visually cover an item rendered in an earlier row.
- **`LAYER_MAJOR`:** Processes complete layers in order. Closer to the intended compositional model, but current widget/hitbox paths assume `ROW_MAJOR`.

Preserve `ROW_MAJOR` for backward compatibility. Implement a properly supported, layer-aware path instead of merely flipping the setting.

**Technical warning:** The order of Kotlin `Component` construction may not fully determine Minecraft client glyph overlap. Verify font positioning, text-line baselines and render order in Minecraft before treating the approach as complete. Never substitute pre-composited panel screenshots as a workaround.

### 1.4 Bounds and font metrics

- [x] Calculate dialog-body bounds from the true extents of all translated layers.
- [x] Handle negative offsets, tall glyphs, nonuniform cells, and text baseline differences.
- [x] Preserve `BlobTileset` and existing autotile algorithms.
- [ ] Avoid generating redundant font variants for every vertical position if a shared variant is safe.
- [x] Test image/glyph alignment against the browser editor preview.

### 1.5 Canonical 17-layer layout and transition

- [x] Load the exact 17-layer `jei + inventory.json` as source geometry; preserve each layer's cells, offsets, textures and order.
- [x] Treat all four Inventory `A` overlays as dynamic icon placements tied to the actual 41 viewer-specific Bukkit slots.
- [x] Place 112 JEI entries at the **actual imported positions**, not a hardcoded origin `(0, 0)`.
- [x] Retire the static-panel-strip backend; the accepted browser uses independent layers/assets.
- [x] Retire the temporary `dialogui.independentLayers` comparison switch with the composite backend (see Phase 1.1 cleanup notes).
- [ ] Compare vanilla and an Iris-equipped client without assuming their rendering is identical.

### Renderer proof-of-concept

Create a minimal dialog with three independent visual layers: background, slots, icons. Render an overlapping icon on an upper and lower row and verify neither is covered by a later background row.

**Exit criteria:** The 3-layer diagnostic passes and the full 17-layer imported layout renders in Minecraft with the intended order, correct 41 live item positions, correct 112 JEI positions, and **no pre-rendered composite strips**.

---

## Phase 2 — Independent Interaction / Hitbox Engine

**Implementation update (2026-11-05):** Opt-in `GridInteractionMode.REGIONS`
compiles independent regions to text-line spans with explicit priorities, disabled
blocking and nested instance identities. `/hitproof` and `/jeihit` exercise the new
path while `/jei` remains available for comparison. See [Phase 2 notes](docs/PHASE2_INTERACTIONS.md)
for the 9px Y-band limitation and validation scope.

**Goal:** Make visual stacking independent of click and hover behavior.

The legacy path retains its original behavior. The implemented region compiler resolves local geometry into global hit regions independently of visual order.

Proposed internal type:

```kotlin
data class HitRegion(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val priority: Int,
    val callbackId: String?,
    val tooltip: Component?
)
```

### Tasks

- [x] Generate hit regions independently of visual draw commands.
- [x] Translate regions through parent GUI transforms.
- [x] Support click handlers, hover tooltips, disabled states and per-item callbacks (user confirmed working in their client setup).
- [x] Define explicit priority for overlapping hit regions (higher priority, then later declaration).
- [x] Scope callback IDs to component instances so repeated GUIs do not collide (explicit `DialogSession.component` scopes; Paper callback registration retained).
- [x] Verify hover/click behavior for overlapping components in the Minecraft client (user confirmed working after the transparent row-bounds anchor fix, 2026-11-05; cross-client testing remains open).
- [x] Preserve current Paper dialog callback conventions where possible (existing click events retained directly).
- [x] Define typed callback/event context (player, component ID, action, session, optional item/value) rather than string parsing inside root dialogs.
- [x] Route native dialog input results separately from clickable glyph events; do not simulate cursor dragging using discrete glyph clicks.
- [x] Specify whether an input event commits on dialog submit, control interaction, or reopen, based on actual Paper 26.3 behavior (native custom-action invocation; search notice cancel uses the same action).

**Session update (2026-11-05):** Both JEI modes now share per-player sessions with
typed actions, distinct component instance IDs, stale/wrong-player rejection and
separate native form decoding. Quit/shutdown clear sessions. Automated callback
tests pass. The user confirmed pagination, search, item inspection, Back and Filter
work in-game. Phase 2 is accepted for the tested setup. Simultaneous two-player
and cross-client testing remain unconfirmed; player isolation has automated coverage.

**Constraint:** Paper dialogs are not HTML canvases and do not provide arbitrary DOM-like click rectangles. Logical regions must compile into supported clickable text components. Their overlap and event priority must be confirmed experimentally.

**Exit criteria:** Layer order does not affect button or JEI click/hover behavior; event IDs remain unique across nested instances and native input values can be routed to per-player state.

---

## Phase 3 — Universal Asset Registry and Compiler

**Implementation update (2026-11-05):** `UiAssets` now provides named PNGs,
spritesheets, nine-slice/blob tilesets and explicit style references. The editor
persists stable IDs, exports a bundle manifest and generates named Kotlin calls.
Runtime compilation handles fonts, metrics, shifted/resized variants and safe ZIP
export. The real editor bundle and generated Kotlin have automated integration
coverage. The user confirmed `/assetproof` and `/jeihit` work in-game on 2026-11-05,
accepting the named-asset demo and shared-context regression check in their setup. See
[Phase 3 notes](docs/PHASE3_ASSETS.md) for limits and optional follow-ups.

**Goal:** Users import textures and refer to them by stable logical IDs. Unicode glyphs, resource-pack paths and font variants become internal implementation details.

### Stable asset references

Proposed API:

```kotlin
assets.texture("inventory:slot")
assets.texture("inventory:player_background")
assets.tileset("gui:panel")
```

The editor should stop treating brush characters like `I` and `P` as durable asset identities. Such characters may remain temporary internal grid tokens during migration.

### Priority matrix

| Priority | Capability |
|---|---|
| P0 | PNG import and validation |
| P0 | Stable asset IDs and collision checks |
| P0 | Automatic Unicode glyph allocation |
| P0 | Font JSON generation |
| P0 | Correct glyph width, advance, ascent and height measurements |
| P0 | Safe resource-pack path creation and export |
| P1 | Nine-slice sprite definitions for independently drawn button/panel pieces |
| P1 | 48-tile blob autotiles |
| P1 | Spritesheet import and visual slicing |
| P2 | Resource-pack ZIP import |
| P2 | Deduplication and caching |
| P1 | Component style asset IDs (normal/hovered/selected/disabled) |
| P2 | Optional client-safe background-only experiment (not required) |

### Compiler responsibilities

1. Normalize texture files to an actual supported format; do not rename JPEG bytes to `.png`.
2. Record immutable or stable logical IDs.
3. Generate unique font providers/glyphs without conflicting with other screens or components.
4. Produce predictable resource-pack paths and a manifest mapping asset IDs to glyphs.
5. Register metrics/variants with the Kotlin rendering context.
6. Validate imported ZIPs against path traversal and malformed data.
7. Reuse existing assets across screens and GUI components where appropriate.
8. Validate all referenced PNG files are actually deployed, not merely declared in generated font JSON.
9. Compile component styles using normal glyph resources; do not require custom core shaders.

**Non-negotiable:** Individual textures and glyph variants are fine. Flattened GUI screenshots and baked full-panel strips are not.

**Exit criteria:** A user imports a PNG into the web editor and uses it in generated Kotlin without manually editing a font JSON file.

---

## Phase 4 — Nested and Reusable GUIs

**Implementation update (2026-11-05):** `GuiDefinition`/`GuiInstance` separate
reusable recipes from instance state and session callback scopes. Nested includes
now track local identities, bounds, additive z-order and cycles. Inventory and JEI
are composed separately from the exact uploaded layout; label/icon fonts translate
with their parents. The user confirmed `/guiproof` on 2026-11-05. Automated validation
is in place; the user subsequently reported the recomposed browser working.
The new editor-export example requires separate acceptance.
See [Phase 4 notes](docs/PHASE4_COMPONENTS.md).

**Goal:** Compose GUIs inside GUIs, inspired by InvUI's nested layout model, while preserving layer independence.

### Proposed hierarchy

```text
Dialog
├── InventoryGui (instance)
│   ├── Background layer
│   ├── Armor slots layer
│   ├── Player background layer
│   ├── Offhand layer
│   ├── Crafting layers
│   ├── Main inventory layer
│   ├── Hotbar layer
│   └── 4 live item overlay layers (content slots, hotbar, armor, offhand)
└── JeiGui (instance)
    ├── Header layer
    ├── Panel layer
    ├── Search layer
    └── Items layer
```

Implemented definition/instance API (see the Phase 4 notes for a full example):

```kotlin
val inventoryGui = guiDefinition("example:inventory", { Unit }) { instance ->
    layer { id = "background"; /* ... */ }
    layer { id = "slots"; /* ... */ }
    layer { id = "items"; /* ... */ }
}

val jeiGui = guiDefinition("example:jei", { Unit }) { instance ->
    layer { id = "background"; /* ... */ }
    // Item widgets use instance state and session-scoped actions.
}

// Inside the outer dialog's grid:
include(inventoryGui.instantiate(session = session), x = 0, y = 0)
include(jeiGui.instantiate(session = session), x = 200, y = 0)
```

### Features

- [x] Nested GUI definitions and reusable instances.
- [x] Parent-relative transforms.
- [x] Configurable visual layer order.
- [x] Automatic component bounds calculation.
- [x] Local element IDs and collision-safe callback scoping.
- [x] Multiple independent instances of the same GUI definition.
- [x] Cycle detection for recursive component references.
- [x] Separate immutable component *definitions* from mutable per-session *instances*.

**Exit criteria:** Import all **17 layers** (9 Inventory structural + 4 Inventory content overlays + 4 JEI layers) as two reusable components and compose them without changing their internal geometry or flattening them.

---

## Phase 5 — Reactive State and Data Providers

**Implementation update (2026-11-05):** Per-viewer `UiSession`/`PlayerUiRuntime`,
state providers, batched direct replacement, component-owned JEI state and explicit
inventory refresh are implemented. `/guiproof` now changes both labels and gems;
`/uirefresh` refreshes the tracked view. Automated coverage is in place and the
user reported all checks working on 2026-11-05. See [Phase 5 notes](docs/PHASE5_STATE.md).

**Goal:** Support live, per-player GUI state without global mutable state or hardcoded demo callbacks.

### `UiSession` lifecycle and state contracts

- One immutable component definition may have many mutable, isolated per-player instances.
- State writes produce invalidation events; a scheduler batches eligible redraws/reopens rather than forcing every control to rebuild dialogs directly.
- Define thread ownership for Bukkit inventory reads and native dialog callback dispatch on the selected Paper/Folia platform.
- Treat `onChange` as a logical value-change callback; do not promise continuous server events until verified for the selected native input.

### State and data features

- [x] Immutable GUI definition, independent runtime instance per dialog session.
- [x] Read-only and mutable state providers.
- [x] State-bound sprites and labels.
- [x] Page/search state belonging to the JEI component.
- [x] Explicit invalidation/refresh API.
- [x] Batched updates to avoid needless full recomputation.
- [x] Owner-thread checks and entity scheduling for the pinned Paper deployment; whole-plugin Folia support is not certified.
- [x] Viewer-specific inventory/item providers.

Implemented state ownership (inside `runtime.open(player) { ui -> ... }`):

```kotlin
val browser = ui.attach(jeiDefinition.instantiate())
ui.batch {
    browser.update { it.copy(query = "diamond", page = 0) }
}
// ui.start { ... } renders the attached instance in a replacement dialog.
// A later explicit refresh also refreshes inventory providers:
ui.invalidate()
```

### Player inventory provider

| Visual region | Bukkit source |
|---|---|
| Armor | Helmet, chestplate, leggings, boots |
| Offhand | Offhand ItemStack |
| Main storage | Slots 9–35 |
| Hotbar | Slots 0–8 |

Start with a **read-only view** to avoid inventory mutations and duplication risks. Keep the display up to date on refresh or relevant events, following platform thread requirements.

**Limitation:** State changes rebuild the dialog and call `showDialog` directly,
with `DialogAfterAction.NONE` keeping the old view open until replacement.
This is not an in-place sprite patch. Providers refresh on rendering or explicit
invalidation; there is no background polling or generic client-dismiss tracking.

**Exit criteria:** Two players have independent JEI page/search and control values, with their own 41-slot inventory snapshots and no cross-session leaks.

---

## Phase 6 — Declarative Controls, Buttons and Draggable Sliders (CoreUi-Inspired)

**Implementation update (2026-11-05):** Reusable button/toggle definitions,
separate visual/input plans, validated native range/text/boolean/select controls,
submission deduplication, and `/controlsproof` are implemented. JEI uses the shared
text/pagination helpers. Native inputs use a separate form with a bitmap summary
so glyph clicks cannot discard drafts. Live dragging, keyboard, input layout and
commit timing were on the client checklist; the user reported all controls working
on 2026-11-05. See [Phase 6 notes](docs/PHASE6_CONTROLS.md).

**Goal:** Provide polished, reusable controls comparable in developer experience to CoreUi while retaining a **vanilla bitmap-font backend**. CoreUi's exact slider pointer-handling internals have **not** been established here; do not copy unverified implementation assumptions.

### 6.1 Common control contracts

Introduce a minimal `UiComponent` / `UiControl` contract:

- Immutable ID, local bounds, parent transform, `zIndex` and visibility.
- Typed, instance-scoped events (`UiClick`, `UiValueCommit`, `UiSelect`, etc.).
- Style references and state (`enabled`, `selected`, optional `focused`/`hovered` where observable).
- A visual plan (PNG glyphs, autotile pieces, text) **separate from** a native-input / hitbox plan.
- Explicit lifecycle: definition → session instance → initial render → input → state update → targeted redraw or dialog reopen.
- Existing `GridBuilder`/`GridWidgets` remain supported via adapters until deprecated deliberately.

### 6.2 Buttons

- [x] Add `ButtonComponent` with an ID, label/icon, tooltip, disabled flag and typed click callback.
- [x] Draw buttons using individual PNGs, 9-slice pieces or connected sprites; never flattened full-screen backgrounds.
- [x] Support styles `normal`, `disabled`, `selected`; hovered visuals remain unsupported because no observable hover transition is wired.
- [x] Support icon-only, text-only and icon+label buttons; keep logical clickable bounds aligned to drawn bounds (native 9px interaction bands still apply).
- [x] Add stable handling for two independent copies of the same button component.
- [x] Provide accessible fallback labels/tooltips for purely graphical controls.

### 6.3 Sliders: separate the look from the input mechanism

**Default: native draggable number range.** A native Minecraft/Paper dialog `number_range` input offers mouse dragging and keyboard-compatible behavior without custom shaders. We must verify **how Paper 26.3 exposes input values and whether updates arrive during interaction or only upon form submission**.

| Slider mode | Actual mouse drag | Appearance | Implementation policy |
|---|---|---|---|
| `NATIVE_RANGE` | Yes, via native input | Native/limited styling | **Default supported route**; validate callbacks |
| `SEGMENTED_GLYPH` | No continuous drag; click-to-set only | Fully PNG-customizable | Explicit alternative, honestly labeled |
| `CUSTOM_POINTER` | Unknown until proven | Fully customizable | Research-only; no core dependency |

- [x] Prototype a native slider in an isolated `/controlsproof` dialog alongside a standard button and toggle.
- [x] Provide drag/keyboard/display/commit-state checks on Paper 26.3; user reported all controls working. No instrumented client trace is claimed.
- [x] Check native slider layout alongside a bitmap summary in the separate form; user reported the diagnostic working.
- [x] Label the bitmap segmented range click-to-set, not draggable.
- [x] Provide optional `min`, `max`, `step`, initial value, bound session state, formatted label, disabled status and callback validation.
- [x] Prevent duplicate callbacks and race conditions when replacing dialogs after a value commit.

### 6.4 Other controls

- [x] Toggle / checkbox with bound state and PNG variants; native Boolean control is also available.
- [x] Text input / search field with clear action, validation and scoped state for JEI.
- [x] Select using the native cycling option button, without pretending arbitrary floating popovers exist.
- [x] Button groups, pagination state/actions and confirmation dialogs composed from primitives.

### 6.5 Shared styles

Implemented `ButtonStyle` uses **logical asset IDs**, not hardcoded glyph chars or
manual font JSON. Constructor APIs and examples are documented in the Phase 6
notes. The following convenience DSL remains a design sketch:

```kotlin
// Proposed DSL only; not implemented.
styles {
    button("primary") {
        normalSprite = "gui:button/normal"
        selectedSprite = "gui:button/selected"
        disabledSprite = "gui:button/disabled"
        padding = 4
    }
    slider("volume") {
        inputMode = SliderInputMode.NATIVE_RANGE
        // Native slider visuals are controlled by Minecraft.
    }
}

gui("settings") {
    button("save") {
        position(20, 40)
        size(100, 20)
        text = "Save"
        style = "primary"
        onClick { event -> event.session.saveSettings() }
    }
    slider("volume") {
        position(20, 70)
        range(0.0, 100.0, step = 5.0)
        inputMode = SliderInputMode.NATIVE_RANGE
        bind { session -> session.state.volume }
        onValueCommit { event, value -> event.session.state.volume = value }
    }
}
```

**API boundary:** The DSL must not promise that custom PNG slider tracks can replace the visual of a native draggable input without tested support. Treat decorative surroundings separately from the true input control.

### 6.6 Acceptance criteria

- [x] Two styled buttons and a toggle render using independent PNG-based layers, with unique event IDs per instance.
- [x] Native slider and submitted session values passed user-reported client acceptance; no custom shaders are used.
- [x] Per-player state isolation has automated coverage; user reported the client checklist working.
- [x] A segmented glyph slider supports click-to-set and is explicitly labeled non-draggable.
- [x] Disabled actions and existing JEI routing have automated coverage and user-reported acceptance.
- [x] Controls use the standard generated resource pack, with no shader dependency.

**Exit criteria:** A compact `/controlsproof` settings dialog demonstrates functional native dragging, button/toggle callbacks, styled bitmap elements and per-session state, with known native-input styling limitations documented.

---

## Phase 7 — Context-Aware Smart Items

**Implementation update (2026-11-05):** `GuiItem`, `Tile`, `ItemContext`,
`SmartItems`, named sprite references and per-instance caching are implemented.
`/smartproof` demonstrates reordering, stable selection, disabled items and gaps.
JEI's 112 positions and the 41 inventory positions now use the shared context
adapter without changing imported geometry. Automated verification is in place;
The user confirmed Phase 7 working on 2026-11-05. See [Phase 7 notes](docs/PHASE7_SMART_ITEMS.md).

**Goal:** Give each item a function-driven visual appearance and behavior based on its place within a parent GUI.

This is the central InvUI-inspired idea discussed: an item can inspect its **sort position/order**, neighbors, state and parent component, then choose an appropriate sprite.

### 7.1 Item context

Implemented context fields (the full API is generic in the application's data):

```kotlin
data class ItemContext<T>(
    val id: String,
    val index: Int,
    val slotIndex: Int,
    val row: Int,
    val column: Int,
    val zIndex: Int,
    val neighborMask: Int,
    val selected: Boolean,
    val enabled: Boolean,
    val parent: ItemParent,
    val data: T
)
```

`parent` exposes its logical ID, unique instance ID, dimensions and visible item
count. Data is an immutable viewer snapshot; typed click events carry the validated
player/session. `index` is visible ordering, `slotIndex` preserves inventory holes,
and `zIndex` is visual priority.

### 7.2 Position-aware sprite providers

Implemented provider API:

```kotlin
val items = SmartItems<String>("example:row", columns = 6, rows = 1) { ctx ->
    ItemAppearance(iconId = ctx.data, background = ItemSprite.Texture(when {
        ctx.selected -> "slot:selected"
        ctx.index == 0 -> "slot:left"
        ctx.index == ctx.parent.itemCount - 1 -> "slot:right"
        else -> "slot:middle"
    }))
}
// Resolve immutable GuiItem snapshots, then draw with the smartItemGrid adapter.
```

Examples:

- A row picks **left**, **middle**, or **right** sprites automatically.
- A selected item chooses a highlighted sprite.
- A connected panel tile derives its border/corner glyph from adjacent items.
- Reordering items recalculates their visuals without modifying layer artwork.

### 7.3 Neighbor-aware rendering

Use a neighbor bitmask for connected textures and tile variants. Reuse DialoGui's existing blob-autotile algorithms instead of reinventing those rules.

### 7.4 Lightweight tiles vs interactive items

Use one common renderable-element contract with at least two practical categories:

| Type | Purpose |
|---|---|
| `Tile` | Lightweight decorative element for backgrounds/autotiles |
| `GuiItem` | Rich state-aware element with sprite provider, tooltip, click handler and item data |

Avoid the overhead of turning every decorative background cell into a full interactive object.

### 7.5 Efficient invalidation

Implemented per-instance caches re-evaluate changed contexts and evict removed
items. Context changes include order, selection, neighbors, data and parent item
count. Unchanged redraws reuse provider results. Paper still receives batched full
dialog replacements; no client-side partial update is claimed.

**Exit criteria:** A reorderable row automatically updates sprite variants; all 112 JEI entries can expose individual tooltips/actions and the 41 inventory overlays display the actual viewer's items instead of placeholder `A` sprites.

---

## Phase 8 — Web Editor Integration

**Goal:** Make the Kotlin framework's new concepts accessible visually, with no hand-written font JSON or layout DSL required for common tasks.

**Integration update (2026-11-05):** Editor source screens now compile to shared
`GuiDefinition`/`GuiInstance` objects; controls use `ButtonComponent`, item caches
use instance ownership, and callbacks/redraw use `UiSession`. The canonical
Inventory + JEI project has separate 13-layer and 4-layer linked sources, with
unchanged global geometry. `/editorproof inventory` loads that actual bundle,
merges assets into the shared registry and uses the existing session runtime.
Preview tint and renamed pagination/search bindings follow runtime behavior.
Automated integration checks pass; browser/Minecraft acceptance remains pending.
See [Phase 8 usage and limitations](docs/PHASE8_EDITOR.md).

### Editor model

```text
Project
├── Screens / Dialogs
├── Reusable GUIs / Components
│   ├── Layers
│   ├── Items + behaviors
│   └── Controls: buttons, native sliders, toggles, text inputs
├── Assets
│   ├── Textures
│   ├── Spritesheets
│   └── Tilesets
├── Styles / Themes
└── Data / State bindings
```

### Tasks

- [x] Add reusable GUIs to the Structure sidebar.
- [x] Support component nesting, drag-to-place, and linked instances.
- [x] Keep each original layer individually editable.
- [x] Replace manual texture brush glyphs with asset IDs and a visual asset inspector.
- [x] Offer selected/edge/order presets and built-in neighborhood tiling; arbitrary provider functions remain Kotlin-only.
- [x] Expose click actions and hover tooltip configuration for smart items (Minecraft does not send a server hover callback).
- [x] Preview selected, disabled and active states; hovered mode explains tooltip-only behavior.
- [x] Display component-local and dialog-global coordinates.
- [x] Provide pagination/search preview controls.
- [x] Add a layer-order/hitbox debugging overlay.
- [x] Test shared layout fixtures between browser preview and Kotlin runtime.
- [x] Add a control palette with button, toggle, input and slider components and property inspectors.
- [x] Preview native slider **limitations** rather than drawing an unachievable custom draggable slider.
- [x] Import/export all 17 source layers intact and show live `A` overlays as data-bound slots, not permanent brush textures.
- [x] Provide state and event binding editors with validation of callback destinations.
- [x] Compile editor controls/state through shared framework APIs instead of a second implementation.
- [x] Supply a real two-component Inventory + JEI editor/export fixture and compare full draw/hit geometry.
- [x] Merge exported assets into the plugin registry with collision rejection and one resource-pack manifest.
- [ ] Expose reusable named themes/styles and custom tileset-provider configuration visually.
- [ ] Complete browser visual review and client acceptance of `/editorproof` and `/editorproof inventory`.
- [ ] Compare exported nested layouts/screenshots with the preview (including selected/disabled states).

**Exit criteria:** Users can compose Inventory + JEI and a settings dialog with buttons, native-range sliders and toggles, configure bindings, and export without hand-writing layout DSL or font JSON.

---

## Phase 9 — Unified Export and End-to-End Testing

**Goal:** Ensure the web editor, `.dialog` bundle, generated Kotlin and resource pack agree on one project model.

### Export pipeline

```text
Editable DialoGui project
        │
        ▼
Project validator + compiler
        │
        ├── Kotlin DSL / runtime definitions
        ├── Resource-pack textures + fonts
        └── Asset + component manifest
```

### Validation requirements

- [ ] Missing textures or mismatched image format.
- [ ] Duplicate or invalid asset IDs and glyph assignments.
- [ ] Unsupported behaviors in `.dialog` imports.
- [ ] Missing callback routes or invalid navigation targets.
- [ ] Invalid dimensions and out-of-bounds hit regions.
- [ ] Cyclic nested GUI references.
- [ ] Asset paths escaping the intended extraction directory.
- [ ] Duplicate screen/component IDs.
- [ ] Kotlin code generation escaping and valid Material identifiers.
- [ ] Invalid slider ranges, step sizes and unsupported input/style combinations.
- [ ] Unknown control styles or missing state/callback routes.
- [ ] Explicit compatibility warnings if optional visual features depend on shaders or client-only behavior.

### End-to-end checks

1. Create a representative project in the web editor.
2. Export to `.dialog`, Kotlin and resource-pack outputs.
3. Import the `.dialog` through the supported runtime path and check parity limits.
4. Compile generated Kotlin against the **real library**, not only stubs.
5. Launch it on the target Paper server and test actual Minecraft visuals and interactions.
6. Compare screenshots against the editor preview.
7. Repeat for nested GUIs, smart sprites, **17 source layers**, 41 live inventory slots and 112 JEI item positions.
8. Exercise button, toggle and native draggable-slider controls in `/controlsproof`; record update/commit timing, not just final visual appearance.
9. Test on vanilla client and at least one compatible modded configuration (e.g., Iris); record actual versions and results instead of assuming universal support.

**Exit criteria:** An exported project compiles, loads its assets, and behaves as intended in Minecraft; unsupported features are explicitly reported rather than silently omitted.

---

## Phase 10 — Documentation, Migration and Stable Release

### Tasks

- [ ] Publish a reference guide for public Kotlin APIs.
- [ ] Document component nesting, transforms, item context and sprite-provider callbacks.
- [ ] Provide examples: inventory GUI, paged item browser, nested GUI, connected-tile sprites.
- [ ] Migrate older JSON and `.dialog` versions without losing original texture/layer mappings.
- [ ] Document verified Paper versions and Java toolchain.
- [ ] Document limitations of client-side glyph rendering and interaction overlap.
- [ ] Provide a changelog and regression-test workflow.
- [ ] Explain native `number_range` dragging vs click-to-set custom bitmap sliders; document verified callback lifecycle.
- [ ] Describe shader-free default behavior, optional experiments and tested client/mod configurations.
- [ ] Publish migration adapters for `GridBuilder` and `GridWidgets` with explicit deprecation windows.
- [ ] Mark deprecated experimental screenshot-strip demos as unsupported rather than leaving them in the recommended path.

**Exit criteria:** Developers can build and export real interfaces from documented APIs and stable project formats.

---

## 3. Key Milestones and Acceptance Tests

Checked core milestones below combine automated evidence and the user's reports
for the existing demos. They do not certify the new editor bundle or untested
clients; those checks remain open under Phases 8-9.

### M0 — Baseline proof

- [ ] Java 25 + actual Paper dependencies compile a fresh checkout reproducibly.
- [x] `/layerproof` opened with working hover and click → `/testgui` (user-reported in-game observation).
- [x] Previous fallback `/jei` rendered visually (user-reported); this **does not verify** independent rendering.
- [ ] Clean demo-pack installation contains every required PNG and valid manifest references.

### M1 — Renderer proof

- [x] Three independent overlapping layers render in the correct visual order in Minecraft.
- [x] Original 17-layer `jei + inventory.json` layout remains editable and renders without screenshot strips.
- [x] Live icons stay visible over backgrounds across upper/lower text rows.
- [x] No required custom shader or client mod.

### M2 — Reusable GUI and interaction proof

- [x] Multiple GUI instances retain their own local coordinates, layers, state and callback scope.
- [x] Overlapping hitboxes resolve according to explicit priority, independent of visual z-order.
- [x] Buttons and JEI item actions work across nested components.

### M3 — CoreUi-inspired controls proof

- [x] Styled PNG-based button displays label/icon, tooltip and disabled/selected states.
- [x] Native `number_range` slider genuinely drags with the mouse and delivers the committed value correctly.
- [ ] Native slider commit/update semantics are measured on the target Paper 26.3 setup.
- [x] Toggle, search input and button callbacks update only the viewer's session.
- [x] A bitmap-font segmented slider is clearly designated click-to-set, not continuous drag.

### M4 — Smart-item proof

- [x] Items can query index, row, column, neighbors and selected state.
- [x] Reordering automatically changes edge/middle/neighbor sprite variants.
- [x] Clickable items dispatch behavior through their own component rather than hardcoded root-dialog special cases.

### M5 — Inventory + JEI integration proof

- [x] **All 17 original layers** stay independent and editable, including the four `A` position overlays.
- [ ] **All 41 actual player inventory slots** show accurate types/stack counts; empty slots are empty.
- [x] JEI shows **112 correct catalog items per page** at imported coordinates.
- [x] Search, pagination, clear, tooltip and item click/inspection/filter flows work.
- [x] Inventory inspection is read-only unless a separate explicitly validated mutation API is introduced.
- [x] Appearance matches the source layout, not a baked screenshot.

### M6 — Client compatibility proof

- [ ] Entire core UI works on an unmodded client with standard resource-pack loading.
- [ ] Run the same controls/layer tests with a modded Iris-based client; record actual versions and differences.
- [x] No shader feature is required for buttons, native sliders, inventory overlays or JEI.
- [ ] Any optional white-dialog-background suppression has a documented disable path and failure behavior.

---

## 4. Non-Negotiable Design Rules

1. **Never flatten GUI layers** into screenshots, baked panel backgrounds, or strips. Preserve original sprite/tile/source-layer identities.
2. **Shader-free default.** Core rendering and interactions must not depend on custom shader modifications. Optional experiments are isolated.
3. **Vanilla first; test modded clients.** Iris/Oculus compatibility is a test target, not a guarantee without evidence.
4. **Do not fake drag interactions.** Native `number_range` provides the initial true draggable slider; bitmap segments only click-to-set until a real pointer mechanism is demonstrated.
5. **Separate index, coordinates, z-order and hit priority.** They encode different behavior.
6. **Immutable definitions; per-player mutable sessions.** Never share inventory snapshots, JEI page state or slider values across viewers.
7. **Stable asset and style IDs.** Unicode assignments, glyph providers and resource-pack paths are compiler internals.
8. **Events belong to components.** Root dialogs should not hardcode JEI item or settings-control behavior.
9. **No silent inventory mutation.** Viewer inventory is read-only in the base implementation; no surprise item grants or duplication paths.
10. **Browser preview must match runtime semantics.** Mocked drags, animation and hover styling require an explicit unsupported-feature warning if Minecraft cannot perform them.
11. **Keep legacy APIs usable during migration.** `GridBuilder`/`GridWidgets` evolve via adapters, not abrupt deletion.
12. **Verify in Minecraft.** Unit tests and isolated Kotlin compilation cannot prove client glyph overlap, native-input timing or hitbox behavior.

---

## 5. Recommended Execution Order

```text
Phase 0: Verify clean baseline (Java 25/Paper, asset install, /layerproof)
   ↓
Phase 1: Correct 17-layer bitmap-font renderer
   ↓
Phase 2: Independent interactions / hitboxes ─┐
   ↓                                         │
Phase 3: Asset/style registry and compiler ──┤
   ↓                                         │
Phase 4: Nested components                   │
   ↓                                         │
Phase 5: Per-player state and providers      │
   ↓                                         │
Phase 6: Buttons, native draggable sliders, toggles, controls
   ↓
Phase 7: Smart items and reactive sprite selection
   ↓
Phase 8: Web editor support for components and controls
   ↓
Phase 9: Export, gameplay and client-compatibility tests
   ↓
Phase 10: Documentation, migration, stable release
```

**Next implementation target:** Stabilize the experimental independent layer renderer against the real 17-layer export, while preserving the tested fallback. Add `/controlsproof` **after** the interaction/state contract is ready; use it to confirm genuine native slider dragging and button callbacks rather than guessing CoreUi's internal mechanism.

**Ultimate milestone:** Compose a fully independent 17-layer Inventory + JEI dialog with real per-player items, interactive 112-item browsing, reusable styled buttons/toggles/sliders, per-session state and shader-free rendering on a standard Minecraft client.

---

## 6. Reference Material and Confidence Notes

- **Authoritative design input:** `jei + inventory.json` supplied by the user (17 layers, 4 `A` overlay layers and JEI item positions).
- **Prior working sample:** `DialoGui_2.0_Phase_0_Hotfix_1.zip` and `DialoGui_2.0_Interactive_17_Layer_Experiment.zip` from prior development turns. Phase 1 is **experimental**, not confirmed client-correct.
- **CoreUi:** <https://github.com/CrebsTheCoder/CoreUi> — architectural inspiration for reusable controls and state; exact implementation details need source verification before reuse.
- **GameUI:** <https://builtbybit.com/resources/gameui-zero-delay-cursor-guis-and-hud.120765/> — feature/UX inspiration only; closed-source internals and cursor model are not verified here.
- **Native slider:** Minecraft/Paper's dialog numeric-range input provides the proposed true-drag route, but exact callback timing and custom styling restrictions must be verified against the deployed Paper version.
- **Shader-free policy:** user's preferred compatibility constraint. Removing the default white dialog background without shader changes remains a research item, **not** an implemented capability.
