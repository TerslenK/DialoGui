# DialoGui 2.0 — Phase 0 Verification Report

> Historical archive report. For current build commands and results, see
> [the baseline guide](docs/PHASE0_BASELINE.md) and [the roadmap](roadmap.md).

**Based on:** `DialoGui_2.0_Cleaned_Assets_Restored.zip`

## Confirmed in this environment

| Check | Result |
|---|---|
| Web editor (standalone) | **58/58 PASS** (`npm test`) |
| Web editor (modular) | **58/58 PASS** (`DIALOGUI_EDITOR_SOURCE=modular npm test`) |
| Python integration tests | **18/18 PASS** (`python -m unittest discover -s tests/integration`) |
| Standalone editor source parity | PASS (`tools/build_editor.py --check`) |
| Embedded icon catalog parity | PASS (`tools/embed_item_icons.py --check`) |
| Inventory and JEI asset regeneration / slots | PASS (`tools/test_jei_player_inventory.py`) |
| Editor panel-layout smoke checks | PASS at 1440, 900, 700, and 420 px |
| Python source compilation | PASS (`python -m compileall -q tools tests`) |
| Full Gradle Kotlin / Paper build | **NOT RUN: Java 25 + Gradle/Paper dev bundle unavailable** |
| Real Minecraft rendering + hover/click test | **NOT RUN: requires local Paper client/server** |

## Changes since the restored archive

- **8 existing files changed**, **8 new files**, **0 removed files**. No original asset or source was deleted.
- **Critical fix:** DemoPackResources installer `inventory/slot.png` -> `inventory/item_slot.png`.
- JVM + Python test improvements: resource manifest, font references, archive integrity, extraction path traversal, autotiling, current static-panel placement, three-layer diagnostic fixture.
- JDK 25 CI + editor/integration tests, executable `gradlew`, documentation and manual screenshot/click checklist.
- New `/layerproof` creates three independently defined source layers. This is a diagnostic fixture, **not** a proof of correct client glyph compositing.

## Remaining Phase 0 exit gates

1. Run `./gradlew --no-daemon clean build` on a machine with Java 25 and dependencies resolved; address any Kotlin compiler/API errors.
2. Confirm a specific Paper 26.3 development-bundle version and pin it. Currently `26.3.build.+` is dynamic.
3. Execute `/layerproof`, `/testgui`, and `/jei` inside Minecraft and preserve screenshot/click evidence using [docs/PHASE0_BASELINE.md](docs/PHASE0_BASELINE.md).
4. Once the baseline is confirmed, proceed to Phase 1. Do not treat the static panel fallback as an acceptable final layer renderer.

## Changed existing files

- `.github/workflows/build.yml`
- `.gitignore`
- `README.md`
- `docs/PROJECT_STRUCTURE.md`
- `src/main/kotlin/io/terslenk/dialoGui/assets/DemoPackResources.kt`
- `src/main/kotlin/io/terslenk/dialoGui/demo/DialoGuiTestPlugin.kt`
- `src/test/kotlin/io/terslenk/dialoGui/DemoPackResourcesTest.kt`
- `tests/integration/test_jei_panel_z_order.py`

## New files

- `docs/PHASE0_BASELINE.md`
- `docs/PHASE0_CHANGES.md`
- `src/main/kotlin/io/terslenk/dialoGui/demo/LayerProofDialog.kt`
- `src/test/kotlin/io/terslenk/dialoGui/AutotileBaselineTest.kt`
- `src/test/kotlin/io/terslenk/dialoGui/DialogParserExtractionTest.kt`
- `tests/integration/test_layerproof_fixture.py`
- `tests/integration/test_resourcepack_integrity.py`
- `tests/requirements.txt`
