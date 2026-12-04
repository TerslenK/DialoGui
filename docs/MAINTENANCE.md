# Maintenance verification — 2026-11-05

This workspace is the canonical source tree for this cleanup. It has no `.git`
directory. The attached Downloads roadmap matches the project roadmap except
that the project copy includes a newer Phase 1 implementation note; that note
was retained. Earlier phase reports describe historical results.

## Changes

- Removed `tests/editor/diagnose.cjs`, an unreferenced copy of the editor test
  harness ending in a one-off label undo/redo diagnostic.
- Removed five stale Python 3.13 bytecode files and their `__pycache__` directory.
- Added `.gitignore` entries for build/compiler caches, IDE configuration,
  local Paper server data, Python caches and local tooling dependencies.
- Removed an unused editor-bundler helper and commented experimental Java-agent configuration.
- Reused search whitespace regexes in the item catalog and JEI demo. Catalog
  searches with no terms now return the existing category list; nonempty
  searches strip the Minecraft namespace once per item, rather than per term.
- Fixed an existing autotile test compilation error by explicitly constructing
  `Array<Component>`; removed a redundant float conversion in scene bounds.
- Corrected the project structure guide's outdated Kotlin package description.

Source assets, fixtures, historical documentation and the standalone editor
remain intentional project content. The standalone editor path preserves browser
recovery data. Local server worlds, plugins, configuration and logs were retained.

## Validation

| Check | Result |
|---|---|
| Standalone editor | 58 passed |
| Modular editor | 58 passed |
| Python integration suite | 27 passed |
| Standalone bundle parity | Passed |
| Embedded item catalog parity | Passed |
| Inventory/JEI asset and slot checks | Passed |
| Full JDK 25 / Paper Gradle build | Passed |
| JVM tests | 73 passed, no failures or skipped tests |
| Minecraft visual/interaction acceptance | Not run |

Node tests used `--test-isolation=none` because this environment blocks the
default test-runner subprocess. Both editor modes used the existing test suite.
Python commands used `-B` to avoid recreating bytecode caches.

The normal `clean build` could not remove the locked
`build/libs/DialoGui-1.0-SNAPSHOT.jar`. A temporary Gradle init script redirected
build output to `build/verification`, allowing compilation and tests without
interrupting the process holding that file. The verified artifact is:

`build/verification/libs/DialoGui-1.0-SNAPSHOT.jar`

To reproduce that validation while the original JAR is locked (PowerShell):

```powershell
$verificationInit = Join-Path $env:TEMP 'dialogui-cleanup-verification.gradle'
Set-Content -LiteralPath $verificationInit -Encoding ascii -Value 'allprojects { layout.buildDirectory.set(layout.projectDirectory.dir("build/verification")) }'
.\gradlew.bat --no-daemon -I $verificationInit build
```

After the original JAR is released, the usual `.\gradlew.bat clean build` can
recreate the standard output. The Paper dependency remains dynamically versioned
(`26.3.build.+`); this pass does not claim dependency pinning or in-game approval.
