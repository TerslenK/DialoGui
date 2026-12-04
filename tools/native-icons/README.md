# Native Minecraft icon tools

This tool runs the **Minecraft 26.3 client renderer** in an isolated, hidden window,
exports real GUI item renders as transparent PNGs, and exits. It does not use the
DialoGui software renderer to produce those native images.

The library ships the exported vanilla catalog and uses a Java software renderer for
custom models. These tools run only when a maintainer regenerates or compares assets;
library consumers and players do not need them.

## Regenerate bundled vanilla icons

```powershell
python tools/native-icons/probe.py --jdk C:/path/to/jdk --catalog
python tools/native-icons/package_catalog.py
.\gradlew.bat test build
```

`--catalog` exports all 1,657 non-air default item stacks for 26.3 in batches of 32,
without a custom resource pack. Output is in `build/native-icons/catalog`. The packager
checks completeness, source hashes and atlas bounds, then writes the catalog, PNG atlases
and a compact models/textures ZIP to `src/main/resources/io/terslenk/dialoGui/item-assets/26.3`.
These generated resources are checked in. Normal Gradle builds do not invoke this tool.
The bundle contains images/JSON, not Minecraft client classes or rendering libraries.

## Run on Windows x64

Requires Python 3.11+, JDK 25 or newer, and a working graphics driver/desktop session.
From the repository root:

```powershell
python tools/native-icons/probe.py --jdk C:/path/to/jdk
```

To load a locally generated Nova pack and compare with the current software renderer:

```powershell
.\gradlew.bat classes
python tools/native-icons/probe.py --jdk C:/path/to/jdk --nova-pack run/plugins/Nova/resource_pack/.self_host/622c1e77-d5a8-3a95-91a9-97011bb06546.zip --compare
```

Use the actual Nova pack path from your server. Comparison currently expects
`nova:unknown_item_filter` and the test server's cached Kotlin standard library.
`--nova-model namespace:path` can select another model for a native-only probe.
`--prepare-only` downloads/prepares dependencies and compiles without launching Minecraft.
`--minecraft C:/path/to/.minecraft` selects a read-only cache of existing libraries/assets.

All generated files and caches live in `build/native-icons`:

- `output/*.png`: individual native icons with transparent padding.
- `output/native-sheet.png`: all native samples in one row.
- `output/comparison.png`: native renders above the current software renderer, when `--compare` is used.
- `output/result.json`: successful native export metadata.
- `output/validation.txt`: alpha/ink checks and software renderer results, when compared.
- `output/failure.txt`: export error, if any.
- `client.log`: isolated client startup/render log.

The launcher never reads account/token files, joins a server, creates a world, or
changes the regular Minecraft installation. It uses the placeholder user `IconProbe`
without authentication. Offline authentication/Realms errors and missing audio
warnings can appear in the log; they are not rendering failures.

## What is actually tested

The samples are stone, chest, shield, red bed, oak door, and a potion with a custom
color. With a Nova pack, a paper carrier with a Nova `ITEM_MODEL` is also rendered.
The default Nova sample is its intentional unknown-item-filter question-mark icon.

This demonstrates model/texture loading from Nova's pack. It does **not** demonstrate
registration of Nova's custom item types, their full default components, addon machines,
world-dependent models, or player-dependent rendering. A production worker would need
a server-exported item/component manifest and representative addon tests.

The comparison shows the software renderer before its fallback icons. The potion
comparison deliberately exposes that the software renderer does not accept the
custom potion component; it is not a comparison of identical input state.

## Implementation and download size

The launcher reuses the existing matching client JAR when available, verifies official
artifact hashes, and caches platform libraries and assets in the build directory.
For the tested 26.3 version, the selected visual/startup assets total about **17.5 MB**.
The client JAR and platform rendering libraries are additional dependencies. Audio
and unused translations (about 468 MB in the full asset index) are omitted. This tool
does not download Nova's 436 MB GitHub archive.

A small Java agent hooks the isolated client's frame loop and hides its SDL window.
After assets load, vanilla default components are initialized using Minecraft's own
registry initializers. A custom screen submits the samples through
`GuiGraphicsExtractor.item`; Minecraft performs model resolution, special-item
rendering, lighting, and compositing. GPU readback preserves alpha, unlike Minecraft's
normal screenshot function, which forces opacity. Each export must contain both ink
and transparent pixels. The launcher prevents concurrent probes and has a timeout.

The implementation is pinned to **26.3** client internals and currently Windows x64.
Hidden-window rendering still needs a graphics context; it is not proven on a headless
Linux server. Images are static snapshots and do not follow individual players' packs
or changing item state. A production version should cache by game version, pack hash,
item components, and render settings, and run outside the Paper server process.
