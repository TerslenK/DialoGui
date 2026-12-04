# Phase 8 - linked components in the editor

Phase 7 was confirmed working by the user. Phase 8 integration is implemented and awaits
browser visual review and Minecraft acceptance. The computer-use connection was
unavailable in this session; automated checks do not establish visual acceptance.

## Try the supplied example

1. Open `tools/GridEditor.html`, then load `examples/editor/component_studio.json`.
2. Click **Components**. The two Counter instances share a definition and have
   independent preview state. Double-click either counter to increment it.
3. Change the toggle; move the native slider below the canvas and press Apply.
   Use the catalog query and Previous/Next controls to preview filtering/pages.
4. Install `build/verification/libs/DialoGui-1.0-SNAPSHOT.jar`, restart the test
   server, accept the updated resource pack, and run `/editorproof`.
5. Check independent counters, toggle, catalog pagination and Edit inputs.
   Apply should commit values; Cancel should preserve the previous values.
   Dialog replacement uses the existing session runtime without close/reopen.

`/editorproof` runs the checked-in export fixture through `EditorProjectRuntime`.
It is a settings/component demonstration, not an inventory game or item grant UI.

## Shared runtime integration

Editor screen recipes now compile to `GuiDefinition<Map<String, Any>>`. Every
placement is a distinct `GuiInstance` attached to the existing `UiSession` before
rendering. Navigation roots are attached too, so callbacks, ownership checks,
batched redraw and disposal use the same lifecycle as Kotlin-authored GUIs.
Buttons and toggles use the shared `ButtonComponent` plan/renderer, with state
bound to their owning screen instance. Smart-item caches belong to
`GuiInstance.remember`. Inventory and the original JEI demo now both use the
public `items.PlayerInventorySnapshot` provider.

`UiAssets.importBundle(path)` adds a validated bundle to a plugin's existing
registry. Duplicate IDs fail before changes are applied. Prepare every view, then
write that registry once: one manifest and deduplicated textures for all views.
Pass the plugin's shared `PlayerUiRuntime` as the optional final argument to
`EditorProjectRuntime.load`. `refresh(player)` and `close(player)` expose that
runtime's lifecycle. A custom `onAction` handler receives a state snapshot and
`setValue(key, value)` to update the owning instance with type/ownership checks.

## Compose a project

Use the original screen/layer editor for source artwork. **Make reusable** adds
that screen to the Structure library. In another screen's Components workspace,
click or drag its library entry onto the canvas. Sources can nest other reusable
screens; cycles and missing definitions are rejected. Editing a source updates
its linked placements. Each placement has its own state. Source screen deletion
is blocked while placements or navigation actions refer to it.

Use the control palette for buttons, toggles, native sliders, text/select inputs
and item grids. The inspector edits coordinates, z-order, visibility, enabled
state, named texture IDs, bindings and actions. Original asset import, slicing
and thumbnail tools remain available in the layer editor. Component bounds do
not scale or clip the source artwork. Hover the canvas for local/global
coordinates and instance paths; enable debugging for bounds and z-order.

State defaults belong to a source screen. Actions include increment, toggle,
clear, navigation, search, pagination and declared plugin callbacks. Custom
callback IDs must have handlers registered in `project.onAction` before opening.
Hover configuration provides tooltips: Minecraft does not send hover callbacks
to the plugin, so hovered preview mode does not imply a dynamic hover skin.

Native text/select/range fields are shown separately below the preview and use
an Edit inputs form in game. They do not occupy arbitrary bitmap coordinates.
Slider values must fit the configured range and step. Apply validates and commits
all fields; Cancel discards the draft. Native widgets retain Minecraft styling.

## Inventory + JEI

Open `examples/editor/inventory_jei_components.json` for the ready-made linked
project, or load `inventory_jei_live_source.json` and choose **Compose Inventory +
JEI**. The root places Inventory at (0,0) and JEI at (200,0). Inventory has its own
13-layer source, JEI has its own 4-layer source. The original grid cells and
artwork remain editable; a compensating local X translation preserves every
original global position. Undo restores the unsplit project.

Bindings cover 4 armor, 1 offhand, 27 storage, 9 hotbar and 112 catalog positions.
The older **Bind Inventory + JEI slots** action remains available for flat
projects. The editor marks inventory slots as live placeholders because it
cannot read a player's inventory. In game they use actual item/count snapshots.
Inventory stays read-only; catalog items support inspection and filtering.

Run **`/editorproof inventory`** to load the exact linked `.dialog` fixture through
the public runtime loader, sharing the plugin's assets, fonts and session runtime.
Compare it with `/jeihit`; test page, search, clear, item inspection and `/uirefresh`.
This command needs fresh client acceptance; it does not replace the confirmed
`/jei` implementation. Footer controls provide the native input/pagination route.

Item rules support selected/disabled assets, first/middle/last assets, alternating
order tint and connected built-in panel tiles. For connected borders, leave the
base asset empty and choose neighbors. Custom texture IDs are static sprites;
a custom arbitrary tileset/provider function still requires Kotlin. Selected/order states now multiply image RGB by the runtime tint and preserve
alpha. Debug outlines are independent of the visual state.
Inventory counts retain the previously approved offset (x + 4, y + 8).

## Export and integration

Use **Export** inside Components to download `component-project.dialog`. It has:

- `editor-project.json`: editable screens, all source layers and linked definitions.
- `ui-project.json`: validated runtime graph and independent expanded draw layers.
- Named asset manifest and PNG files.
- `layout.kt`: generated bootstrap calling the library runtime.

Open that `.dialog` in the editor to continue editing. Externally compressed
project entries must first be extracted as `editor-project.json`. The original
layer editor's legacy export remains a separate format; `DialogParser` does not
load the linked component graph.

Load assets with `UiAssets.fromBundle`, construct an asset-aware `DialoGui`, and
call `EditorProjectRuntime.load` as shown in the generated bootstrap. Register
custom callbacks before `open`. Call `prepareResources` before writing the base
fonts, `WidgetFonts`, item icon fonts and named assets to the resource pack.
Only open the view after the client accepts that pack. The bundled plugin demo
shows this ordering and shares its session lifecycle with the existing demos.
Application-specific actions and pack hosting remain plugin integration work.

Export rejects unsupported legacy inputs/item bodies, interactive or non-8px
labels, unbound item brushes and unsupported legacy actions instead of dropping
them. Migrate these to component controls. Plain single-line 8px source labels
and known JEI button routes are supported. Broader export unification belongs to
Phase 9.

## Verification

Verified on 2026-11-05: **161 JVM tests**, **76 editor tests in each mode** and
**27 Python integration tests** pass. Run `python -B tools/verify_editor.py` and
the JDK 25 Gradle build. Shared fixtures
check linked offsets, independent preview state, graph validation, undo/redo,
round-trip bundles, native-control declarations, generated Kotlin compilation,
all 153 inventory/catalog positions and the 52x72 player background. Client
rendering, resource-pack acceptance and actual click/form behavior require the
manual checks above.

## Remaining work

Phase 8 is not marked fully accepted. Live browser/Minecraft visual comparison
remains open. A reusable theme/style editor and arbitrary custom tileset/provider
configuration are not yet exposed in this workspace. Phase 9 will unify the two
export/import routes and broaden migration support; existing legacy export
limitations above remain explicit. No vanilla/Iris compatibility matrix is claimed.
