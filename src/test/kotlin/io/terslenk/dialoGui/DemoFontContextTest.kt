package io.terslenk.dialoGui

import com.google.gson.JsonParser
import io.terslenk.dialoGui.assets.DemoFontContext
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DemoFontContextTest {
    private val context = DemoFontContext(Path.of("resourcepack"))

    private fun resources(): Map<String, ByteArray> {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use(context::writeResources)
        return buildMap {
            ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    put(entry.name, zip.readAllBytes())
                }
            }
        }
    }

    @Test
    fun interactionAnchorIsAnInvisibleBitmapWithFullTextLineBounds() {
        val anchor = context.interactionLineAnchor()
        assertEquals(anchor, context.interactionLineAnchor())
        assertEquals(1f, context.measureWidth(anchor))
        val files = resources()
        val key = anchor.font()!!
        val provider = JsonParser.parseString(files.getValue(
            "assets/${key.namespace()}/font/${key.value()}.json").decodeToString())
            .asJsonObject.getAsJsonArray("providers").single().asJsonObject
        assertEquals("bitmap", provider["type"].asString)
        assertEquals(9, provider["height"].asInt)
        assertEquals(7, provider["ascent"].asInt)
        val image = ImageIO.read(ByteArrayInputStream(files.getValue("assets/dialo_gui/textures/interaction_anchor.png")))
        assertEquals(1, image.width)
        assertEquals(9, image.height)
        assertTrue((0 until 9).all { image.getRGB(0, it) ushr 24 == 0 })
        // Minecraft's bitmap width scan is zero for transparent pixels: advance = 0 + 1.
        assertEquals("\uE000", provider.getAsJsonArray("chars").single().asString)
    }

    @Test
    fun movementsMatchTheActualPackIncludingHalfPixelsAndRewinds() {
        val json = JsonParser.parseString(resources().getValue("assets/dialo_gui/font/space.json").decodeToString()).asJsonObject
        val advances = json.getAsJsonArray("providers")[0].asJsonObject.getAsJsonObject("advances")
        for (pixels in listOf(-1016f, -288f, -17f, -0.5f, 0f, 0.5f, 4f, 18f, 1016f)) {
            val movement = context.move(pixels) as TextComponent
            assertEquals(Key.key("dialo_gui:space"), movement.font())
            assertEquals(pixels, movement.content().sumOf { advances[it.toString()].asDouble }.toFloat())
            assertEquals(pixels, context.measureWidth(movement))
        }
        assertFailsWith<IllegalArgumentException> { context.move(0.25f) }
    }

    @Test
    fun bitmapMetricsIncludeSpacingAndDistinctTileSizes() {
        // The center tiles fill their entire 16-pixel source cells.
        assertEquals(19f, context.measureWidth(Component.text("\uE00E")))
        assertEquals(17f, context.measureWidth(Component.text("\uE10E")))
    }

    @Test
    fun shiftedTexturesPreserveTheOriginalGrayscaleAndAlphaSamples() {
        context.shiftVertically(Component.text("A").font(Key.key("dialo_gui:default")), 0); val files = resources()
        for (name in listOf("main_field_tileset.png", "sub_field_tileset.png")) {
            val source = ImageIO.read(Path.of("resourcepack/assets/dialo_gui/textures/$name").toFile())
            val generated = ImageIO.read(ByteArrayInputStream(files.getValue("assets/dialo_gui/textures/generated/$name")))
            assertEquals(1, source.colorModel.numColorComponents)
            val cellHeight = source.height / 6
            for (y in 0 until source.height) for (x in 0 until source.width) {
                val gray = source.raster.getSample(x, y, 0)
                val alpha = source.raster.getSample(x, y, 1)
                val expected = (alpha shl 24) or (gray shl 16) or (gray shl 8) or gray
                val targetY = y
                assertEquals(expected, generated.getRGB(x, targetY), "$name ($x, $y)")
            }
        }
    }

    @Test
    fun upwardOffsetsUseValidAscentAndPreserveVisibleTileSize() {
        val offsets = listOf(-64, -24, -4, 3, 64, 156, 288)
        val shiftedComponents = offsets.associateWith { offset ->
            context.shiftVertically(Component.text("\uE10E").font(Key.key("dialo_gui:default")), offset)
        }
        context.shiftVertically(Component.text("A").font(Key.key("dialo_gui:default")), 0); val files = resources()
        for (offset in offsets) {
            val shifted = shiftedComponents.getValue(offset)
            val fontPath = "assets/dialo_gui/font/${shifted.font()!!.value()}.json"
            val providers = JsonParser.parseString(files.getValue(fontPath).decodeToString()).asJsonObject.getAsJsonArray("providers")
            for ((index, entry) in providers.withIndex()) {
                val provider = entry.asJsonObject
                val height = provider["height"].asInt
                val ascent = provider["ascent"].asInt
                assertEquals(8 - offset, ascent)
                assertTrue(ascent <= height)
                val texture = provider["file"].asString.substringAfter(':')
                val image = ImageIO.read(ByteArrayInputStream(files.getValue("assets/dialo_gui/textures/$texture")))
                // The original two atlas providers are 6 rows of 16px grayscale tiles.
                // Other providers are the single-glyph inventory images (18x18/52x72).
                if (index < 2) {
                    val scale = height.toFloat() / (image.height / 6)
                    assertEquals(if (index == 0) 18f else 16f, 16 * scale)
                    // Only offsets needing extra padding should have transparent rows.
                    if (image.height / 6 > 16) {
                        assertEquals(0, image.getRGB(0, image.height / 6 - 1) ushr 24)
                    }
                } else {
                    assertEquals(1, provider.getAsJsonArray("chars").size())
                    assertTrue(image.width > 0 && image.height > 0)
                }
            }
            assertEquals(17f, context.measureWidth(shifted))
        }
    }

    @Test
    fun pageButtonGlyphsHaveTwentyPixelBoundsWithoutTransparentHitAreaBelow() {
        // Generate an upward-shifted font first to catch padded-atlas cache collisions.
        context.renderTile(Component.text("\uE00E"), 20, 20, -64f)
        val button = context.renderTile(Component.text("\uE00E"), 20, 20, 1f)
        val files = resources()
        val font = JsonParser.parseString(files.getValue("assets/dialo_gui/font/${button.font()!!.value()}.json")
            .decodeToString()).asJsonObject
        for (entry in font.getAsJsonArray("providers")) {
            val provider = entry.asJsonObject
            assertEquals(20, provider["height"].asInt)
            assertEquals(7, provider["ascent"].asInt)
            val image = ImageIO.read(ByteArrayInputStream(files.getValue(
                "assets/dialo_gui/textures/${provider["file"].asString.substringAfter(':')}")))
            assertEquals(20, image.height / provider.getAsJsonArray("chars").size())
            assertEquals(21f, context.measureWidth(button))
        }
    }
}
