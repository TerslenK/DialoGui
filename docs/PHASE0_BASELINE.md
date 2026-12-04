# Phase 0 — reproducible baseline and renderer verification fixture

This guide describes the current build baseline. The runtime already contains the
Phase 1 independent-layer renderer and the canonical 17-layer Inventory + JEI
layout. The earlier static-panel fallback was removed before this baseline pass.
Automated tests do not establish Minecraft rendering or interaction correctness.

## Requirements

- JDK **25** on `JAVA_HOME` and `PATH`; verify with `java -version`.
- The Gradle **9.8.2** wrapper (`gradlew` / `gradlew.bat`). First invocation needs internet access for Gradle and the pinned Paper `26.3.build.241-stable` development bundle. Update that version deliberately and rerun the full build.
- Node.js **24+**, Python **3.12+** (CI: 3.12), plus `python -m pip install -r tests/requirements.txt` for Pillow.
- A local Paper server compatible with the built Java 25 / Paper 26.3 plugin, Minecraft client at 1920x1080, and GUI scale 3 for screenshots.

## Commands

Linux/macOS:

```sh
python -m pip install -r tests/requirements.txt
python -B tools/verify_editor.py
bash ./gradlew --no-daemon clean build
```

Windows PowerShell:

```powershell
py -m pip install -r tests/requirements.txt
py -B tools/verify_editor.py
.\gradlew.bat --no-daemon clean build
```

The `build` task must compile **the full Kotlin source against Paper**, not only an API stub. `tests/integration/test_resourcepack_integrity.py` validates every resource-pack manifest path, all bitmap-font texture references, and imported `.dialog` ZIP structure. `DialogParserExtractionTest` adds malicious ZIP-entry regression cases to the JVM suite.

`npm run verify` is an alias for the Python verifier when `python` is on PATH.
The verifier uses the running Python interpreter, runs both editor modes in
separate Node processes, stops on the first failure, and checks generated assets
without rewriting them. Its paths are resolved relative to the project, so it can
also be invoked by absolute path from another working directory.

[The CI workflow](../.github/workflows/build.yml) runs the editor/asset checks on
Windows and Linux and a clean JDK 25 build on Linux. JVM reports and the successful
plugin JAR are uploaded as artifacts. This workspace has no Git repository or
remote yet; the workflow will run when the project is pushed to GitHub.

The optional `tests/editor/panel_layout_smoke.py` browser test is separate from
these checks: it requires Playwright and a Linux Chromium at `/usr/bin/chromium`.
The editor tests above run in Node and do not replace browser or Minecraft checks.

If the standard plugin JAR is locked by a running process, use the isolated
`build/verification` procedure in [maintenance verification](MAINTENANCE.md).

## Local Minecraft baseline procedure

1. Run the Kotlin build with JDK 25. Install `build/libs/DialoGui-1.0-SNAPSHOT.jar` into your Paper test server's `plugins/` directory and restart it.
2. Start Minecraft on the same computer as the server. The test plugin's default resource pack uses `http://localhost:8080/resourcepack.zip`. For remote players, use a reachable URL via `-Ddialogui.packUrl=...`.
3. Execute `/layerproof`. This first builds the demo pack and prompts the player to accept it. The new fixture uses **three separate source layers**: a six-row background, shifted slot tiles, and diamond icons with independently defined X/Y offsets. It does not bake screenshot backgrounds.
4. At 1920x1080 and GUI scale 3, take an F2 screenshot. Record game/Paper versions and whether both diamond rows remain fully visible when they cross into later background rows. Verify this on vanilla and Iris-equipped clients separately.
5. Hover the first and last diamonds; check the tooltip. Click an icon and verify `/testgui` opens. Probe the lower/transparent areas separately and record their behavior: full rectangular hitboxes are not yet supported by the independent renderer.
6. Close and open `/testgui` and `/jei`. Record screenshots of the top rows, JEI search/footer, tooltip, and hotbar/offhand. Run `/jei diamond`, switch pages, and clear search.
7. Keep the before/after screenshot set in your local test evidence (`screenshots/phase0/`, ignored if created). Never replace these tests with baked panel previews; they are designed to reveal renderer limitations.

### Record results

| Check                                    | Result                                         | Screenshot / note                                                                                                                                            |
|------------------------------------------|------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `/layerproof`: all 3 layers visible      | **User screenshot reviewed, 2026-11-05**       | Local evidence: `screenshots/phase0/layerproof-2026-11-05.png`; background, inset panel and icons visible                                                    |
| `/layerproof`: overlapping icons visible | **Visual check passed in supplied screenshot** | Both rows of four diamonds are fully visible above the panel; no obvious row occlusion                                                                       |
| `/layerproof`: icon hover and click      | **User reports working, 2026-11-05**           | User confirmed both demos work after the specific hover/click check; not independently exercised by the agent                                                |
| `/testgui`: existing preview             | **Not verified locally**                       |                                                                                                                                                              |
| `/jei`: static appearance                | **User screenshot reviewed, 2026-11-05**       | Local evidence: `screenshots/phase0/jei-2026-11-05.png`; inventory slots, hotbar icons/counts and 8×14 JEI grid visible without obvious background occlusion |
| `/jei`: search, pages, hover/click       | **User reports working, 2026-11-05**           | User confirmed JEI works in response to the requested control checks; not independently exercised by the agent                                               |
| `/jei`: all 41 live slot mappings        | **Partial evidence**                           | Hotbar shown; populated armor, storage and offhand still need checking                                                                                       |
| Full Kotlin / Paper build                | **Passed on JDK 25; 73 JVM tests passed**      | See maintenance and roadmap verification notes                                                                                                               |

The supplied `/jei` image shows page `1/15`, search/clear controls, populated hotbar
slots and blank armor/storage/offhand slots. The black player-preview rectangle
matches the bundled `player_background.png`; it is a static background, not a
rendered player model. No obvious clipping of catalog icons is visible in this
image. The exact running plugin build, client version, GUI scale and mod setup
were not supplied, so this is visual evidence rather than acceptance of a
specific JAR. The subsequent `/layerproof` screenshot shows both diamond rows
unoccluded, and the user confirms both JEI and `/layerproof` interactions work
in the current setup. Full populated inventory mapping and separate vanilla/Iris
runs remain unverified.

**Remaining acceptance gate:** No working fallback archive or complete in-game
test set is recorded. Keep those roadmap items open. Do not declare Phase 0/1
client acceptance complete from automated tests or this screenshot alone.
