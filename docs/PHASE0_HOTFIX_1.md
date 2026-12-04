# Phase 0 Hotfix 1 — Missing embedded demo-pack textures

## Symptom

Running `/layerproof` (or `/jei`, `/testgui`) after a fresh server install fails before rendering:

```text
NoSuchFileException: .../plugins/DialoGui/demo-pack/assets/dialo_gui/textures/inventory/player_background.png
    at ...DemoFontContext.<init>(DemoFontContext.kt:96)
```

## Root cause

Gradle packages the complete `resourcepack/` source tree into the plugin JAR, but the runtime installer `DemoPackResources.install` copies only the paths enumerated in `DemoPackResources.files`. The Phase 0 manifest contained 22 entries but the source pack contained 24 files; it omitted:

- `assets/dialo_gui/textures/inventory/player_background.png`
- `assets/dialo_gui/textures/inventory/right_arrow.png`

Both are required by the bitmap providers in `assets/dialo_gui/font/inventory.json`. The previous Python tests checked manifest entries that *were* listed, not omitted source files; JVM integration checks were not run in the assistant's Java 21 environment.

## Fix

- Added both missing filenames to `DemoPackResources.files`.
- Added a Python regression check asserting the installer manifest exactly matches the contents of `resourcepack/` and another check asserting every bitmap-font texture is in the install manifest.
- Strengthened `DemoPackResourcesTest` to compare the full installer manifest against `resourcepack/` and verify copied bytes match the source assets.
- Left the existing Kotlin renderer, GUI definitions, resource textures and data providers unchanged.

## Apply

**Rebuild:** On JDK 25, run `./gradlew clean build` (PowerShell: `.\gradlew.bat clean build`), deploy `build/libs/DialoGui-1.0-SNAPSHOT.jar` to the Paper server's `plugins` directory, restart, and retry `/layerproof`.

**Immediate workaround without rebuilding:** Extract `DialoGui_DemoPack_Missing_Textures.zip` into `run/plugins/DialoGui/demo-pack/` (or your actual Paper server's `plugins/DialoGui/demo-pack/`). The ZIP paths begin at `assets/dialo_gui/textures/inventory/`. If there is no `demo-pack` directory, create it. The Java `FirstUseBuild` helper allows retrying a failed first build, so after copying the missing assets you may run `/layerproof` again without restarting; if other errors occur, consult the new log and test separately.

The temporary copy does not change the installed JAR. For a repeatable fix on clean installs, deploy the rebuilt hotfix plugin.

## Verification

- Python integration: **20/20 passed**
- JavaScript editor standalone: **58/58 passed**
- JavaScript editor modular: **58/58 passed**
- Editor source parity, item icon embeds and inventory/JEI regeneration checks: **passed**
- Full Kotlin/Paper compilation and actual Minecraft test: **not run here** (requires JDK 25 and Paper 26.3 toolchain + Minecraft client)
