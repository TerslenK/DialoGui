package io.terslenk.dialoGui

import com.google.gson.JsonParser
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.demo.ImportedJeiProjectLayout
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.Tileset
import io.terslenk.dialoGui.layout.buildScene
import io.terslenk.dialoGui.layout.WidgetFonts
import io.terslenk.dialoGui.layout.widgets
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** The same fixture is checked against drawLayers() in both editor modes. */
class ImportedEditorGeometryTest {
    private val expected = JsonParser.parseString(Files.readString(
        Path.of("tests/fixtures/inventory_jei_geometry.json")
    )).asJsonArray.associate { entry ->
        val layer = entry.asJsonObject
        layer["name"].asString to layer.getAsJsonArray("cells").map { cell ->
            cell.asJsonArray.map { it.asFloat }
        }
    }
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 18f
        override fun move(pixels: Float): Component = Component.empty()
    }
    private val tiles = object : Tileset {
        override fun getTile(n: Boolean, w: Boolean, e: Boolean, s: Boolean,
                             nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean) = Component.text("tile")
    }
    private val imported = ImportedJeiProjectLayout.load()
    private val liveRegions = linkedMapOf(
        "Inventory / Inventory Items" to imported.inventorySlots.storage,
        "Inventory / Hotbar Items" to imported.inventorySlots.hotbar,
        "Inventory / Armor Items" to imported.inventorySlots.armor,
        "Inventory / Offhand Item" to imported.inventorySlots.offhand,
        "JEI / JEI items" to imported.itemGrid
    )

    @Test
    fun everyStaticCellMatchesTheEditorsPositionAndBrushDimensions() {
        val actions = listOf("jei_prev", "jei_next", "jei_search", "jei_clear").associateWith {
            ImportedJeiProjectLayout.BrowserAction(null, false, it)
        }
        val scene = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            include(imported.create(tiles, tiles, actions))
        }.buildScene(context)
        val actual = scene.commands.groupBy { it.layerId }.mapValues { (_, commands) ->
            commands.map { listOf(it.x, it.y, it.width, it.height) }
        }
        assertEquals(expected.filterKeys { it !in liveRegions }, actual)
    }

    @Test fun inventoryAndJeiCanBePlacedIndependentlyWithoutChangingTheirSourceGeometry() {
        val actions = listOf("jei_prev", "jei_next", "jei_search", "jei_clear").associateWith {
            ImportedJeiProjectLayout.BrowserAction(null, false, it)
        }
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = io.terslenk.dialoGui.layout.GridInteractionMode.REGIONS
            include(imported.createInventory(tiles, tiles), x = 18, y = 36, instanceId = "inventory")
            include(imported.createJei(tiles, tiles, actions), x = imported.jeiOriginX + 54, y = 18, instanceId = "jei")
        }
        val commands = grid.buildScene(context).commands
        assertEquals(9, commands.filter { it.instancePath == "inventory" }.map { it.layerId }.distinct().size)
        assertEquals(2, commands.filter { it.instancePath == "jei" }.map { it.layerId }.distinct().size)
        for ((name, cells) in commands.groupBy { it.layerId }) {
            val inventory = name.startsWith("Inventory")
            val dx = if (inventory) 18 else 54
            val dy = if (inventory) 36 else 18
            val translated = expected.getValue(name).map { listOf(it[0] + dx, it[1] + dy, it[2], it[3]) }
            assertEquals(translated, cells.map { listOf(it.x, it.y, it.width, it.height) }, name)
        }
        assertEquals(2, grid.hitRegions.size)
        kotlin.test.assertTrue(grid.hitRegions.all { it.id.startsWith("jei/") })
    }

    @Test
    fun all41InventoryAnd126CatalogPositionsMatchTheEditorPlaceholders() {
        assertEquals(41, liveRegions.filterKeys { it.startsWith("Inventory") }
            .values.sumOf { it.columns * it.rows })
        assertEquals(126, imported.itemGrid.columns * imported.itemGrid.rows)
        for ((name, region) in liveRegions) {
            val actual = (0 until region.rows).flatMap { row ->
                (0 until region.columns).map { column ->
                    listOf(
                        region.x + column * 18 + (18 - region.width) / 2f,
                        region.iconY(row).toFloat(),
                        region.width.toFloat(), region.height.toFloat()
                    )
                }
            }
            assertEquals(expected.getValue(name), actual, name)
        }
    }

    @Test
    fun importedLabelsMatchEditorPixelsAndGeneratedFontAscents() {
        val fixture = JsonParser.parseString(Files.readString(
            Path.of("tests/fixtures/inventory_jei_labels.json")
        )).asJsonArray
        val fonts = WidgetFonts(8) // Ascent of the actual base tile resource.
        val click = ClickEvent.runCommand("/testgui")
        val scene = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            widgets(fonts) {
                imported.labels.forEach { label ->
                    labelAt(label.x, label.y, label.width, label.text,
                        align = label.alignment, color = label.color,
                        style = { it.clickEvent(click) })
                }
            }
        }.buildScene(context)
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use(fonts::writeResources)
        val resources = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                resources[entry.name] = zip.readAllBytes().decodeToString()
            }
        }
        assertEquals(fixture.size(), scene.commands.size)
        assertEquals(1, scene.reservedRows)
        scene.commands.zip(fixture).forEach { (command, entry) ->
            val expected = entry.asJsonObject
            val source = command.source as TextComponent
            assertEquals(expected["text"].asString, source.content())
            assertEquals(expected["x"].asFloat, command.x)
            assertEquals(expected["width"].asFloat, command.measure(source))
            assertEquals(click, source.clickEvent())
            val key = source.font()!!
            val font = JsonParser.parseString(resources.getValue(
                "assets/${key.namespace()}/font/${key.value()}.json"
            )).asJsonObject
            val bitmap = font.getAsJsonArray("providers").last().asJsonObject
            // Bitmap top relative to base tile top = tile ascent - glyph ascent.
            assertEquals(expected["y"].asInt, 8 - bitmap["ascent"].asInt)
        }
    }
}
