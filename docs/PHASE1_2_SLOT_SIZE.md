# Phase 1.2 — Native 18×18 slot backgrounds

> Historical change: the +1px compensation below preserved an earlier runtime
> position, but did not match the editor. It is superseded by
> [editor/runtime alignment](EDITOR_RUNTIME_PARITY.md), which retains native brush
> sizes and uses the unmodified editor offsets.

## Purpose
Fix the visual size of *inventory slot background textures* without changing the current slot coordinates or the size of live item icons.

## Cause
The uploaded editor project defines its `I` slot brush as an **18×18 PNG**, but the six imported static inventory slot layers have `renderW = renderH = 16`. The Phase 1.1 runtime used the layer's generic render dimensions for brushes that were not larger than the 18-pixel grid cell, so the 18-pixel slot texture was resampled to 16 pixels.

## Changes
- `ImportedJeiProjectLayout.kt`: render the `I` slot brush at its intrinsic 18×18 size in precisely the six slot-background layers (armor, offhand, crafting grid, crafting output, storage, hotbar).
- Add the 1px X/Y position compensation for these layers, preserving the prior **visible top-left pixel** after the size changes from 16 to 18: previously `offset + (18 - 16)/2`, now `offset + 1 + (18 - 18)/2`.
- Leave the uploaded editable JSON unchanged, preserving all layer metadata.
- Leave dynamic player item images and JEI catalog icons 16×16. Leave `A` placeholders nonrendering; empty inventory slots remain empty.
- Keep independent rendering, original PNG artwork, and image shadow suppression unchanged. No slices or shaders are introduced.

## Checks
- Python integration tests: 27/27 passed.
- Editor tests: 58/58 passed.
- Editor bundle consistency: passed.
- Added geometry regression in `GridSceneTest.kt` for 18×18 slot art without moving the visible top-left or 16×16 icons. Kotlin/JDK 25 full tests could not be run in this environment.

## In-game acceptance
1. Build with JDK 25: `gradlew.bat clean build runServer`.
2. Run `/jei` and compare to your prior screenshot: every inventory slot background should be two pixels wider and two pixels taller; the upper-left pixels should remain fixed.
3. Confirm live hotbar items remain visually aligned and empty slots show no barrier icon.
4. Confirm JEI's 112 catalog icons, pagination and search are unchanged.
