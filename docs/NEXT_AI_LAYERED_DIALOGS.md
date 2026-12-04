# Handoff prompt: simultaneous layered interfaces

Copy the following prompt into the next AI session, or ask it to read this file
inside the supplied project archive. This is a new task specification, not an
implemented feature or a claim about Minecraft client capabilities.

---

You are continuing development of DialoGui, a Kotlin framework for Minecraft
Paper dialogs rendered with independent bitmap-font layers, PNG assets, native
inputs and scoped interactions. Read `roadmap.md`, `docs/PROJECT_STRUCTURE.md`
and `docs/PHASE8_EDITOR.md`, then inspect the actual implementation before editing.

## User's next objective

Improve the layering system so **one player can have two different layered
interfaces visible and usable at the same time**, and improve the web editor to
author, preview and export that arrangement. Each interface must retain its own
layers, position, state and actions. This must be more than alternating between
screens or showing different screens to different players.

First establish what the pinned Minecraft/Paper client actually supports:

- Can two native Paper dialogs coexist visibly and interactively for one player?
- If not, can one native host dialog compose two independently managed logical
  interfaces while satisfying the visible/interactive requirement?

Inspect local Paper API/source and the current runtime, use official documentation
where needed, and validate uncertain behavior with a minimal client experiment.
`PlayerUiRuntime.open` currently closes the old server-side session before opening
the new one. This is a library limitation, not proof of the client's capabilities.
Removing that close call alone is not a solution: confirm what `showDialog` does
and how callback ownership behaves.

Explain the feasible architecture early. A shared host is an acceptable proposed
shader-free implementation of two coexisting logical interfaces, but label it
honestly; do not claim it creates two native client windows. If the exact native
window requirement needs client mods or is unsupported, state that limitation and
ask about the requirement before introducing a different rendering platform.

## Existing implementation to preserve

- JDK 25, Kotlin 2.4.20, pinned Paper `26.3.build.241-stable`.
- Shared `GuiDefinition`/`GuiInstance`, `ButtonComponent`, `SmartItems`,
  `UiSession` and `PlayerUiRuntime` underpin editor exports and Kotlin GUIs.
- `EditorInstances` currently allocates and attaches all source/placement
  instances before `UiSession.start`; dynamic open/close must account for this
  lifecycle restriction deliberately, without weakening ownership checks.
- `UiAssets.importBundle` merges validated assets into one registry; write that
  registry once to avoid duplicate resource-pack entries/manifests.
- `items.PlayerInventorySnapshot` is shared and read-only.
- `examples/editor/inventory_jei_components.json` contains a root with linked
  Inventory and JEI sources: 13 + 4 editable layers, 41 live inventory positions
  and 112 catalog positions. Their root placements are (0,0) and (200,0).
- `/editorproof` demonstrates settings; `/editorproof inventory` loads the exact
  linked export fixture. `/jei` and `/jeihit` remain established regression paths.
- Native range/text/select controls use a separate Apply/Cancel form. Do not
  silently lose drafts when opening, updating or closing another interface.
- Whole dialogs are replaced directly to redraw; do not close the client screen
  first, because that caused flashing. Provider caching is not partial network
  rendering.

The last verified baseline was **161 JVM tests, 76 editor tests in each mode,
and 27 Python integration tests**. This does not establish browser screenshot
parity or client acceptance of the latest editor-export path. Broader theme
authoring, unified legacy/linked export and cross-client checks remain open.

## Runtime requirements

Design an explicit shared host/workspace or equivalent supported composition
model. Define open, close, update and ordering semantics before implementing them.

1. Open A, then B, with both visible. Opening B must preserve A's state.
2. Support independent placement and deterministic stacking. Separate a panel's
   stack order from its internal layer z-order and item ordering.
3. Define interaction precedence and occlusion consistently with visuals. The
   upper interface should receive overlapping actions; document whether empty
   or transparent areas block or pass clicks. No accidental click-through.
4. Scope callbacks by player, interface instance and control. Closing one
   interface must invalidate its actions without breaking the surviving one.
5. Retain independent state for two instances of the same definition as well as
   two different definitions. Keep state isolated between players.
6. Define what closes the host versus one interface, how the last interface
   closes, and how Escape, quit, disconnect and plugin shutdown are handled.
   Do not promise client-dismiss events without verifying they are observable.
7. Specify focus/input ownership and native form transitions, including draft
   preservation, Apply and Cancel. Native inputs are not arbitrary canvas widgets.
8. Preserve lifecycle checks, batched replacement, resource preparation and
   refresh behavior. Reuse the existing components and controls; avoid a second
   renderer, state engine or parallel editor-only framework.

Start with two interfaces and a coherent model. Do not add unrelated desktop
window features, animations or a generic OS-like window manager.

## Web editor requirements

Extend the current modular editor and Components workspace:

- Clearly distinguish source screens, reusable definitions, placed instances and
  the workspace containing simultaneously visible interfaces.
- Let users place two existing definitions, select either, edit position and
  order, and independently show/hide it for preview. Preserve all source layers.
- Provide a useful hierarchy and inspector, local/global coordinates and
  debugging overlays for active hit regions, stacking and occlusion.
- Preview open/close and state isolation using runtime-equivalent semantics.
  Editor drag-to-position does not imply in-game draggable windows.
- Expose new supported open/close/target bindings with validation. Define focus
  and native-input limitations visibly rather than simulating unsupported behavior.
- Persist and round-trip workspace/instance data, support undo/redo, and provide
  a documented migration/default for existing single-screen projects.
- Ensure generated Kotlin, `.dialog` data and resource preparation agree. Keep
  current legacy imports usable and reject unsupported behavior explicitly.

Edit `editor/` sources. It uses ordered classic scripts, including shared globals;
do not casually convert individual files to modules. Regenerate
`tools/GridEditor.html` with `python -B tools/build_editor.py`.

## Constraints and acceptance

No flattened panel screenshots/strips, mandatory shaders or invented pointer
events. Preserve translation-only composition unless scaling/clipping is justified
and tested. Keep the approved inventory count offset: x + 4, y + 8. Do not mutate
inventory or grant items. Do not assume Iris/Folia/client compatibility from a
unit test or a generic user report.

Add meaningful tests for simultaneous instances, open/close lifecycle, overlapping
hits, independent redraw/state, stale callbacks, player isolation, native form
handling, transformed bounds, import/export and editor history. Add a shared
two-interface fixture tested by browser logic and Kotlin, compile generated Kotlin
against the real library, and provide one focused in-game diagnostic.

Run the full JVM build and `python -B tools/verify_editor.py`. On this Windows
machine the normal build output may be locked by the running server. Use a Gradle
init script with:

```groovy
allprojects { layout.buildDirectory.set(layout.projectDirectory.dir("build/verification")) }
```

Then run `gradlew.bat --no-daemon -I <that-script> build`. Do not depend on an old
temporary file existing on another computer. Install Python test requirements
from `tests/requirements.txt` if needed. Node tests can use
`node --test --test-isolation=none tests/editor/GridEditor.test.cjs` in environments
that block test subprocesses; the verification script covers both editor modes.

Deliver the implementation, refreshed standalone editor, compatible example,
tests, build artifact and exact client check steps. Update the roadmap with an
explicit insertion/dependency for this feature rather than marking unrelated
Phase 9 work complete. Separate automated verification from actual browser and
Minecraft observations. If client access is unavailable, finish the code/tests
and report that acceptance limitation honestly.

---

## Files to supply

Prefer the complete source handoff ZIP, not only the roadmap or generated HTML.
It contains the following project-relative paths:

- `roadmap.md`, `README.md`, `docs/` (including this prompt).
- `src/main/` and `src/test/` in full, including resources and plugin registration.
- `editor/` in full, including generated font/catalog data needed by the preview.
- `tests/`, `examples/`, `resourcepack/`, and `tools/`.
- `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradlew`,
  `gradlew.bat`, `gradle/wrapper/`, `package.json`, `.gitignore`, `.github/`.

Priority reading inside `src/main/kotlin/io/terslenk/dialoGui/`:

1. `dialog/PlayerUiRuntime.kt`, `dialog/UiSession.kt`, `dialog/DialogSession.kt`.
2. `layout/GuiDefinition.kt`, `layout/GridComponent.kt`, `layout/GridBuilder.kt`,
   `layout/GridScene.kt`, `layout/GridInteractions.kt`, `layout/GridWidgets.kt`.
3. `editor/EditorProjectPlan.kt`, `editor/EditorInstances.kt`,
   `editor/EditorProjectRuntime.kt`, `editor/EditorCatalog.kt`.
4. `controls/ButtonComponent.kt`, `controls/NativeControls.kt`, `assets/UiAssets.kt`,
   `demo/DialoGuiTestPlugin.kt`, `demo/JeiDemoDialog.kt`.

Priority editor files: `editor/index.html`, `editor/styles/editor.css`,
`editor/js/model/component-studio.js`, `editor/js/ui/component-studio.js`,
`editor/js/model/screens.js`, `editor/js/core/state-history.js`,
`editor/js/ui/workspace.js`, `editor/js/render/dialog-preview.js`,
`editor/js/ui/labels-import-export.js`, `editor/js/export/kotlin.js`.

Priority tests: `UiSessionTest.kt`, `DialogSessionTest.kt`, `GuiDefinitionTest.kt`,
`GridComponentTest.kt`, `GridSceneTest.kt`, `GridInteractionsTest.kt`,
`EditorProjectTest.kt`, `UiAssetsTest.kt`, `tests/editor/GridEditor.test.cjs`
and the linked component fixtures under `tests/fixtures/`.

Exclude server instances/worlds, caches, IDE settings and old build outputs:
`run/`, `build/`, `.gradle/`, `.kotlin/`, `.idea/`, credentials and logs. The handoff
archive intentionally contains source rather than the current compiled JAR.
