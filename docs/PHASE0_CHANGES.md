# Phase 0 change log

- Retained the cleaned, asset-restored project; did not remove original editor sources, `.dialog` templates, generated atlas resources, existing Kotlin tests, or the temporary static JEI/inventory backgrounds.
- Repaired `DemoPackResources` installer manifest path from `textures/inventory/slot.png` to `textures/inventory/item_slot.png`. Updated the resource install unit test so its repair assertion checks the real path.
- Expanded resource install unit tests to scan every bitmap font texture after extraction, and added Python checks for every manifest resource, bitmap font reference, checked-in dialog archive integrity, and basic path safety.
- Updated stale JEI strip regression tests to check the current row-zero emission and per-strip ascent, with an explicit note that they are not evidence of proper independent layering.
- Added `DialogParserExtractionTest` for safe asset extraction and both POSIX and Windows separator traversal payloads.
- Added `/layerproof`, a minimal three-independent-layer Paper dialog fixture with clickable/hoverable live icons, and an in-game test procedure.
- Updated CI to Java 25 and run modular/standalone Node editor tests, Python integration/asset checks, and the full Gradle build. Updated build instructions to use the committed wrapper, and made the Linux wrapper executable.

**Verification limits:** Local environment has Java 21 and no installed Gradle distribution or JDK 25; neither Paper 26.3 dependency resolution, actual Kotlin compilation, nor Minecraft client rendering was verified locally. CI will provide the real JVM verification when executed. The Paper dev bundle is still dynamically versioned as `26.3.build.+`, pending a verified exact version and lock.
