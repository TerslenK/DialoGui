package io.terslenk.dialoGui

import io.papermc.paper.dialog.Dialog
import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.assets.DialoGuiPack
import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.ResourcePackFontContext
import io.terslenk.dialoGui.dialog.DialoGuiDialogs
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.editor.BundleActionEvent
import io.terslenk.dialoGui.editor.DialoGuiBundle
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.GridRenderOrder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.*

class DialoGuiBundleTest {

    private val dummyPlugin: Plugin = Proxy.newProxyInstance(
        Plugin::class.java.classLoader,
        arrayOf(Plugin::class.java)
    ) { _, method, _ -> error("Unexpected plugin access: ${method.name}") } as Plugin

    private fun zipEntriesOf(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name).apply { time = 0 })
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun readZipNames(path: Path): List<String> = ZipFile(path.toFile()).use { zip ->
        zip.entries().asSequence().map { it.name }.toList()
    }

    @Test
    fun bundledFontContextAndDialoGuiPackWriteCompleteResourcePackZip() {
        val fontContext = ResourcePackFontContext.bundled()
        assertEquals(8, fontContext.tileAscent)

        val pack = DialoGuiPack.create()
        val built = GridBuilder(pack.context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            layer {
                structure("MM", "SS")
                autoTile('M', pack.mainFieldTileset)
                autoTile('S', pack.subFieldTileset)
            }
            hitRegion("btn", 0, 0, 36, 18, click = ClickEvent.runCommand("/spawn"))
        }.build()
        assertTrue(built.bodyWidth > 0)

        val tmpZip = Files.createTempFile("dialogui-pack-test-", ".zip")
        try {
            val sha1 = pack.writeZip(tmpZip, description = "Unit Test Pack")
            assertEquals(20, sha1.size)
            val names = readZipNames(tmpZip)
            assertEquals(names.size, names.distinct().size, "ZIP must not contain duplicate entries")
            assertTrue("pack.mcmeta" in names)
            assertTrue("assets/dialo_gui/font/default.json" in names)
            assertTrue("assets/dialo_gui/font/space.json" in names)
            assertTrue("assets/dialo_gui/font/interaction_anchor.json" in names)
            assertTrue("assets/dialo_gui/textures/main_field_tileset.png" in names)
            assertTrue("assets/dialo_gui/textures/sub_field_tileset.png" in names)
        } finally {
            Files.deleteIfExists(tmpZip)
        }
    }

    @Test
    fun bundleLoadsLegacyNamedAssetFixtureAndWarmsPackResources() {
        val pack = DialoGuiPack.create()
        val bundle = DialoGuiBundle.load(File("tests/fixtures/named_assets.dialog"), pack)
        assertFalse(bundle.isLinkedProject)
        assertEquals(listOf("main"), bundle.screenIds)
        assertTrue(pack.assets.hasAsset("editor:slot"))

        bundle.prepareResources()
        val tmpZip = Files.createTempFile("dialogui-named-", ".zip")
        try {
            pack.writeZip(tmpZip)
            val names = readZipNames(tmpZip)
            assertTrue(names.any { it.startsWith("assets/dialogui_assets/textures/compiled/") && it.endsWith(".png") })
            assertTrue(names.any { it.startsWith("assets/editor/font/dialogui/slot/") && it.endsWith(".json") })
        } finally {
            Files.deleteIfExists(tmpZip)
        }
    }

    @Test
    fun multiScreenBundleParsesScreensCallbacksHitRegionsAndNamespacesLabelsWithoutCollision() {
        val pngBytes = Files.readAllBytes(Path.of("resourcepack/assets/dialo_gui/textures/inventory/item_slot.png"))

        fun makeLabeledBundle(title: String, labelText: String, callbackKey: String): ByteArray {
            val screensJson = """
                {
                  "version": 1,
                  "active": 0,
                  "customBrushes": [],
                  "screens": [
                    {
                      "id": "s1",
                      "name": "$title",
                      "externalId": "example:${title.lowercase()}",
                      "labelFont": "editor_labels_s1",
                      "data": {
                        "version": 2,
                        "gridWidth": 4,
                        "gridHeight": 2,
                        "globalRowHeight": 18,
                        "layers": [
                          {
                            "name": "Panel",
                            "visible": true,
                            "cellW": 18,
                            "cellH": 18,
                            "renderW": 18,
                            "renderH": 18,
                            "offsetX": 0,
                            "offsetY": 0,
                            "grid": [
                              ["M","M","M","M"],
                              ["M","S","S","M"]
                            ],
                            "buttons": [
                              {
                                "name": "Action",
                                "x": 1,
                                "y": 1,
                                "w": 2,
                                "h": 1,
                                "state": "normal",
                                "hover": { "mode": "custom", "name": "Run action", "nameColor": "#ffffff", "lore": [], "showId": false },
                                "action": { "type": "callback", "key": "$callbackKey" }
                              }
                            ]
                          }
                        ],
                        "labels": [
                          { "text": "$labelText", "x": 6, "y": 4, "size": 8, "w": 32, "h": 8, "advance": 33, "color": "#ffffff" }
                        ],
                        "itemDefs": [],
                        "itemBodies": [],
                        "dialog": {
                          "title": { "text": "$title", "useColor": false, "color": "#ffffff", "bold": true, "italic": false, "underlined": false },
                          "externalTitle": { "enabled": false, "text": "" },
                          "type": "notice",
                          "notice": { "custom": false },
                          "inputs": [],
                          "canCloseWithEscape": true,
                          "pause": false,
                          "afterAction": "NONE"
                        }
                      }
                    },
                    {
                      "id": "s2",
                      "name": "Confirm",
                      "externalId": "example:${title.lowercase()}_confirm",
                      "labelFont": "editor_labels_s2",
                      "data": {
                        "version": 2,
                        "gridWidth": 2,
                        "gridHeight": 1,
                        "globalRowHeight": 18,
                        "layers": [
                          { "name": "Base", "visible": true, "cellW": 18, "cellH": 18, "renderW": 18, "renderH": 18, "offsetX": 0, "offsetY": 0, "grid": [["M","M"]], "buttons": [] }
                        ],
                        "labels": [],
                        "itemDefs": [],
                        "itemBodies": []
                      }
                    }
                  ]
                }
            """.trimIndent()
            val labelFontJson = """
                {
                  "providers": [
                    { "type": "bitmap", "file": "dialo_gui:editor_labels_s1/0.png", "height": 8, "ascent": 4, "chars": ["\uE000"] }
                  ]
                }
            """.trimIndent()
            return zipEntriesOf(
                mapOf(
                    "screens.json" to screensJson.toByteArray(Charsets.UTF_8),
                    "assets/dialo_gui/font/editor_labels_s1.json" to labelFontJson.toByteArray(Charsets.UTF_8),
                    "assets/dialo_gui/textures/editor_labels_s1/0.png" to pngBytes
                )
            )
        }

        val pack = DialoGuiPack.create()
        val shopBytes = makeLabeledBundle("Shop", "Buy", "buy_item")
        val warpBytes = makeLabeledBundle("Warps", "Go", "warp_home")

        val shop = DialoGuiBundle.fromBytes(shopBytes, pack).prepareResources()
        val warps = DialoGuiBundle.fromBytes(warpBytes, pack).prepareResources()

        assertEquals(listOf("s1", "s2"), shop.screenIds)
        assertEquals("example:shop", shop.externalIds["s1"])
        assertEquals(setOf("buy_item"), shop.callbackKeys)
        assertEquals(setOf("warp_home"), warps.callbackKeys)

        val grid = shop.previewGrid("s1")
        assertEquals(GridRenderOrder.LAYER_MAJOR, grid.renderOrder)
        assertEquals(GridInteractionMode.REGIONS, grid.interactionMode)
        assertEquals(1, grid.hitRegions.size)
        val region = grid.hitRegions.single()
        assertEquals(18f, region.x)
        assertEquals(18f, region.y)
        assertEquals(36f, region.width)
        assertEquals(18f, region.height)
        assertNotNull(region.click)
        assertNotNull(region.hover)

        val tmpZip = Files.createTempFile("dialogui-multi-bundle-", ".zip")
        try {
            pack.writeZip(tmpZip)
            val names = readZipNames(tmpZip)
            val labelFonts = names.filter { it.startsWith("assets/dialo_gui/font/bundle_") && it.endsWith("editor_labels_s1.json") }
            val labelPngs = names.filter { it.startsWith("assets/dialo_gui/textures/bundle_") && it.endsWith("/0.png") }
            assertEquals(2, labelFonts.size, "Both bundles must keep distinct namespaced label fonts without collision")
            assertEquals(2, labelPngs.size, "Both bundles must keep distinct namespaced label PNGs without collision")
        } finally {
            Files.deleteIfExists(tmpZip)
        }
    }

    @Test
    fun bundleLoadsLinkedComponentStudioFixtureThroughUnifiedApi() {
        val pack = DialoGuiPack.create()
        val icons = object : IconProvider {
            override fun icon(id: String) = Component.text(id)
            override fun translate(icon: Component, pixels: Int) = icon
        }
        val bundle = DialoGuiBundle.load(
            file = File("tests/fixtures/component_project.dialog"),
            pack = pack,
            plugin = dummyPlugin,
            icons = icons,
            catalog = List(20) { "minecraft:item_$it" }
        )
        assertTrue(bundle.isLinkedProject)
        assertNotNull(bundle.linkedRuntime)
        assertEquals("s1", bundle.initialScreen)
        val grid = bundle.previewGrid()
        assertTrue(grid.hitRegions.isNotEmpty())
    }

    // ---- Compile verification matching exact Web Editor 'binding' and 'class' export output ----

    private class SampleGeneratedBinding private constructor(val bundle: DialoGuiBundle) {
        enum class Screen(val screenId: String, val externalId: String) {
            MAIN("main", "dialo_gui:screen_1")
        }

        class Handlers(private val bundle: DialoGuiBundle) {
            fun onAction(key: String, handler: (BundleActionEvent) -> Unit) { bundle.onAction(key, handler) }
            fun onAnyAction(handler: (BundleActionEvent) -> Unit) { bundle.onAnyAction(handler) }
        }

        fun prepareResources(): SampleGeneratedBinding {
            bundle.prepareResources()
            return this
        }

        fun registerAll(): SampleGeneratedBinding {
            bundle.registerAll()
            return this
        }

        fun buildDialog(screen: Screen = Screen.MAIN): Dialog = bundle.buildDialog(screen.screenId)
        fun open(player: Player, screen: Screen = Screen.MAIN): Boolean = bundle.open(player, screen.screenId)
        fun refresh(player: Player) = bundle.refresh(player)
        fun close(player: Player) = bundle.close(player)

        companion object {
            fun fromFile(
                bundlePath: Path,
                pack: DialoGuiPack,
                plugin: Plugin? = null,
                icons: IconProvider = IconProvider { null },
                catalog: List<String> = emptyList(),
                runtime: PlayerUiRuntime? = null,
                configure: Handlers.() -> Unit = {}
            ): SampleGeneratedBinding {
                val bundle = DialoGuiBundle.load(bundlePath, pack, plugin, icons, catalog, runtime)
                Handlers(bundle).apply(configure)
                return SampleGeneratedBinding(bundle)
            }
        }
    }

    private class SampleStandaloneClass(
        private val pack: DialoGuiPack,
        private val icons: IconProvider = IconProvider { null },
        private val onAction: (key: String, player: Player, response: DialogResponseView?) -> Unit = { _, _, _ -> }
    ) {
        fun register(): Dialog = buildDialog().also { DialoGuiDialogs.register(DIALOG_ID, it) }
        fun open(player: Player) { player.showDialog(buildDialog()) }

        fun buildDialog(): Dialog = pack.gui.buildDialog(Component.text("Warp Menu")) {
            type = DialogType.notice()
            canCloseWithEscape = true
            pause = false
            afterAction = DialogAfterAction.CLOSE

            body {
                grid {
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = GridInteractionMode.REGIONS
                    rowHeight = 18

                    layer {
                        renderWidth = 18
                        renderHeight = 18
                        structure("MM")
                    }

                    autoTile('M', pack.mainFieldTileset)
                    hitRegion(
                        "btn-spawn-0", 0, 0, 36, 18,
                        priority = 50,
                        enabled = true,
                        click = editorClick("warp_spawn"),
                        hover = HoverEvent.showText(Component.text("Teleport to Spawn"))
                    )
                }
            }
        }

        private val actionOptions = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES)
            .lifetime(Duration.ofMinutes(30))
            .build()

        private fun handleAction(key: String, player: Player, view: DialogResponseView?, sourceDialogId: String? = null) {
            onAction(key, player, view)
        }

        private fun editorClick(key: String): ClickEvent<*> = ClickEvent.callback({ audience ->
            (audience as? Player)?.let { handleAction(key, it, null) }
        }, actionOptions)

        companion object {
            const val DIALOG_ID = "dialo_gui:screen_1"
        }
    }

    @Test
    fun generatedBindingAndStandaloneClassPatternsCompileAndWarmResources() {
        val pack = DialoGuiPack.create()
        val binding = SampleGeneratedBinding.fromFile(Path.of("tests/fixtures/named_assets.dialog"), pack) {
            onAnyAction { _ -> }
        }.prepareResources()
        assertEquals(listOf("main"), binding.bundle.screenIds)

        val standalone = SampleStandaloneClass(pack)
        assertNotNull(standalone)
    }
}
