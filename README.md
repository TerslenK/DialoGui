# DialoGui

A Kotlin DSL, runtime, and visual web editor for building **layered, resource-pack-backed Paper dialogs** — complete with pixel-positioned widgets, region hitboxes, reactive per-player sessions, and 1,657 bundled vanilla Minecraft item icons.

- **Targets:** Paper `26.3` · Java `25` · Kotlin `2.4+`
- **Visual Editor:** [Open hosted editor](https://terslenk.github.io/DialoGui/) *(or open `tools/GridEditor.html` locally — no install required)*

---

## Highlights

- **Browser-based Visual Editor (`editor/` & `tools/GridEditor.html`)** — Design multi-screen dialogs, paint textured layers, import PNG brushes, wire dialog inputs and conditional routes, compose reusable components, and preview interactively in the browser.
- **One-step Editor → Kotlin Code workflow** — Export a unified `.dialog` bundle plus a typed Kotlin binding (`Bundle + Kotlin binding`), or generate a self-contained `Standalone Kotlin class` with zero runtime asset files.
- **Turnkey Resource Pack Container (`DialoGuiPack`)** — Bundled default panel tilesets and fonts work out of the box with `DialoGuiPack.create()`, automatically merging custom PNG brushes, named assets, widget fonts, and collision-safe bundle label fonts into one overlay ZIP.
- **Layered Grid DSL (`LAYER_MAJOR` + `REGIONS`)** — Independent paint-order layers with pixel-accurate interactive hit regions, reusable `panel` / `button` / `label` / `itemGrid` widgets, and composable `gridComponent` templates.
- **Live Server Preview (`/devbridge`)** — Push editor changes straight from the browser into a running Paper server and see them in-game immediately.
- **1,657 Bundled Vanilla Item Icons** — Native Minecraft 26.3 inventory snapshots built into the library, plus software rendering for custom resource-pack models and optional Nova `0.25+` integration.

---

## Visual Editor

You can launch the editor directly from GitHub Pages (once Pages is enabled on your repository) or open the self-contained offline bundle at [`tools/GridEditor.html`](tools/GridEditor.html):

1. **Design** your screens, layers, labels, interactive regions, and Paper dialog inputs/actions.
2. **Preview** clicks and conditional input routes directly in the editor — or start `/devbridge` on a local Paper server and click **Send to Server** for live in-game testing.
3. **Export** using either mode in the **Export Kotlin** panel:
   - **Bundle + Kotlin binding (Recommended):** Download the unified `.dialog` bundle into `src/main/resources/...` and download the generated `.kt` binding class. Re-exporting the `.dialog` file updates the visuals without rewriting your handler logic.
   - **Standalone Kotlin class:** Generates a self-contained Kotlin class for pure-code dialogs without bundling a `.dialog` resource.

---

## Installation

Publish locally (`./gradlew publishToMavenLocal`) or add your Maven / JitPack repository, then depend on DialoGui:

```kotlin
repositories {
    mavenCentral()
    mavenLocal()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.xenondevs.xyz/releases")
}

dependencies {
    // Full JAR (also runnable directly as the Paper demo plugin):
    implementation("io.terslenk.dialoGui:DialoGui:1.0-SNAPSHOT")

    // Or use the "library" classifier when shading into your own plugin
    // (excludes paper-plugin.yml, plugin loader, and demo commands):
    // implementation("io.terslenk.dialoGui:DialoGui:1.0-SNAPSHOT:library")
}
```

---

## Quick Start

### 1. Editor Bundle + Generated Kotlin Binding (Recommended)

Place your exported `.dialog` file in `src/main/resources/dialogs/shop_menu.dialog` and copy the generated `ShopMenuDialog.kt` into your plugin:

```kotlin
import io.terslenk.dialoGui.assets.DialoGuiPack
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin

class MyPlugin : JavaPlugin() {
    lateinit var pack: DialoGuiPack
    lateinit var shopMenu: ShopMenuDialog

    override fun onEnable() {
        // Uses DialoGui's bundled tilesets and fonts out of the box
        pack = DialoGuiPack.create()

        // Generated binding loads /dialogs/shop_menu.dialog, registers all screens,
        // merges custom PNG brushes/labels into `pack`, and exposes typed callbacks
        shopMenu = ShopMenuDialog.load(pack) {
            onBuyItem { event ->
                event.player.sendMessage("Purchased!")
                event.openScreen("confirmation")
            }
        }

        // Write the complete resource pack ZIP after loading all bundles/dialogs
        pack.writeZip(dataFolder.toPath().resolve("resourcepack.zip"))
    }

    fun openShop(player: Player) {
        shopMenu.open(player)
    }
}
```

You can also load any `.dialog` bundle dynamically without generating a binding class via [`DialoGuiBundle`](src/main/kotlin/io/terslenk/dialoGui/editor/DialoGuiBundle.kt):

```kotlin
val bundle = DialoGuiBundle.fromResource(MyPlugin::class.java, "/dialogs/shop_menu.dialog", pack)
    .onAction("buy_item") { event -> event.player.sendMessage("Clicked ${event.key}!") }
    .prepareResources()

pack.writeZip(dataFolder.toPath().resolve("resourcepack.zip"))
bundle.open(player)
```

### 2. Pure Kotlin Grid DSL

Build layered, pixel-positioned dialogs directly in Kotlin:

```kotlin
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction
import io.terslenk.dialoGui.assets.DialoGuiPack
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.hitRegion
import io.terslenk.dialoGui.layout.widgets
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent

val pack = DialoGuiPack.create()

val clickContinue = ClickEvent.callback(
    ClickCallback.widen({ player ->
        player.sendMessage(Component.text("Continued!"))
    }, org.bukkit.entity.Player::class.java)
)

val welcomeDialog = pack.gui.dialog("Welcome") {
    afterAction = DialogAfterAction.NONE

    grid {
        rowHeight = 18
        renderOrder = GridRenderOrder.LAYER_MAJOR
        interactionMode = GridInteractionMode.REGIONS

        widgets(pack.fonts) {
            panel(x = 0, y = 0, columns = 8, rows = 4, tiles = pack.mainFieldTileset)
            label(x = 0, y = 14, width = 144, text = "Choose an option")
            button(
                x = 36, y = 44, columns = 4,
                tiles = pack.subFieldTileset,
                text = "Continue",
                tooltip = "Proceed to the next screen",
                click = clickContinue
            )
        }
    }
}

// Build dialogs before writing the pack so generated tile variants and fonts are included:
pack.writeZip(dataFolder.toPath().resolve("resourcepack.zip"))
```

### 3. Dialog Navigation Across Screens

Register dialogs under stable namespaced IDs with [`DialoGuiDialogs`](src/main/kotlin/io/terslenk/dialoGui/dialog/DialogNavigator.kt):

```kotlin
import io.terslenk.dialoGui.dialog.DialoGuiDialogs
import io.terslenk.dialoGui.dialog.openDialog

DialoGuiDialogs.register("myplugin:shop_home", shopDialog)
player.openDialog("myplugin:shop_home")

// Optional fallback for dialogs owned by external registries/plugins:
DialoGuiDialogs.setExternalResolver { key -> yourDialogLookup(key.asString()) }
```

---

## Live Server Preview (`/devbridge`)

Iterate on layouts in the browser without rebuilding or restarting your plugin:

1. Start a Paper server with DialoGui installed and run `/devbridge` in-game to start the local bridge.
2. Open the visual editor (`editor/index.html`, `tools/GridEditor.html`, or GitHub Pages) and click **Send to Server**.
3. The server receives the unified `.dialog` bundle, rebuilds and pushes the updated resource pack, and opens the dialog directly on your client.

---

## Item Icons & Resource Packs

### Icon sources

`VanillaItemIcons.bundled(...)` ships **1,657 native vanilla inventory icons for Minecraft 26.3** plus the model/texture metadata needed for custom pack rendering (~7.7 MB bundled inside the library — no client JAR download or Python tooling required at runtime):

1. **Supplied images** via an optional `ItemImageSource` take highest priority.
2. **Bundled native snapshots** cover unchanged vanilla default item states (including special items such as chests and shields). Pack overrides to definitions, models, textures, atlases, shaders, or colormaps automatically fall back to rendering.
3. **Direct textures & software rendering** resolve custom items from active resource packs (including optional **Nova `0.25+`** hosted `nova:core` packs when installed).

```kotlin
val icons = VanillaItemIcons.bundled(
    minecraftVersion = "26.3",
    cacheDirectory = dataFolder.toPath().resolve("asset-cache"),
    itemIds = itemIds,
    baseAscent = pack.fontContext.tileAscent,
    shift = iconShift(itemGridY),
    resourcePacks = activePacks,      // highest priority last
    itemModels = defaultItemModels    // Map<item ID, ITEM_MODEL ID>
)
// Build off the server thread, then write everything into one ZIP:
pack.writeZip(dataFolder.toPath().resolve("resourcepack.zip"), icons = icons)
```

---

## Trying the Demo Plugin

Build the project with JDK 25 (the checked-in wrapper pins Gradle `9.8.2`):

```bash
./gradlew clean build
```

Drop `build/libs/DialoGui-1.0-SNAPSHOT.jar` into a Paper `26.3` server's `plugins/` folder (or run `./gradlew runServer`), then try the built-in demos in-game:

| Command | Demonstrates |
|---|---|
| `/jei [query]` | Full Inventory + JEI item browser with live player inventory snapshot, search, and paging |
| `/testgui` | Basic layered grid and widget demonstration |
| `/editorproof [inventory]` | Loading unified `.dialog` / linked Component Studio bundles via `EditorProjectRuntime` |
| `/devbridge` | Live browser editor → Paper server preview bridge |
| `/guiproof` / `/uirefresh` | Per-player reactive `UiSession` state and batched dialog replacement |
| `/controlsproof` | Reusable textured PNG buttons/toggles and validated native Paper dialog inputs |
| `/smartproof` | Context-aware smart item sprites and connected borders |
| `/hitproof` / `/jeihit` | Region-based hitboxes (`GridInteractionMode.REGIONS`) |
| `/assetproof` | Named `UiAssets` textures and blob tilesets |

> **Resource pack hosting note:** On first open, the demo extracts its bundled pack into `plugins/DialoGui/demo-pack`, compiles the generated ZIP, and serves it on `http://localhost:8080`. For remote clients, pass `-Ddialogui.packUrl=https://your-host/resourcepack.zip`. To override the baseline pack source directory, pass `-Ddialogui.packDirectory=/absolute/path/to/resourcepack`.

---

## Development & Verification

```bash
# Run JVM tests and publish to local Maven repository
./gradlew test publishToMavenLocal

# Rebuild the standalone single-file editor from modular sources in editor/
python tools/build_editor.py

# Verify standalone + modular editor tests and bundle/icon parity
node --test tests/editor/GridEditor.test.cjs
DIALOGUI_EDITOR_SOURCE=modular node --test tests/editor/GridEditor.test.cjs
python -B tools/build_editor.py --check
python -B tools/embed_item_icons.py --check

# Full verification script (requires Node 24+, Python 3.12+, pip install -r tests/requirements.txt)
npm run verify
```

---

## Documentation

- [Project Structure & Architecture](docs/PROJECT_STRUCTURE.md)
- [Visual Editor Guide](docs/EDITOR.md)
- [Layout Architecture](docs/LayoutArchitecture.md)
- [Composition & Custom Assets](docs/COMPOSITION_AND_ASSETS.md)
- [State, Controls & Smart Items](docs/PHASE5_STATE.md) · [Controls](docs/PHASE6_CONTROLS.md) · [Smart Items](docs/PHASE7_SMART_ITEMS.md) · [Component Studio](docs/PHASE8_EDITOR.md)
- [Native Icon Maintainer Tools](tools/native-icons/README.md)

## License

Licensed under the [MIT License](LICENSE).
