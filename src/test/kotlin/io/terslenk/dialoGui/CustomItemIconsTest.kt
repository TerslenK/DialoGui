package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.ItemModelRenderer
import io.terslenk.dialoGui.assets.PackAssets
import io.terslenk.dialoGui.assets.PreparedIcon
import io.terslenk.dialoGui.assets.PreparedIcons
import io.terslenk.dialoGui.assets.VanillaItemIcons
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomItemIconsTest {
    @TempDir lateinit var directory: Path

    @Test fun translatedComponentIconsRegisterShiftedFontsAndPreserveActions() {
        val icons = VanillaItemIcons(vanilla().toFile(), listOf("minecraft:shell"), 16, 5, renderResolution = 1)
        val click = net.kyori.adventure.text.event.ClickEvent.runCommand("/inspect")
        val original = icons.forShift(37).icon("minecraft:shell")!!.clickEvent(click)
        val translated = icons.translate(original, 18)
        assertEquals("icons/shift_55", translated.font()!!.value())
        assertEquals(click, translated.clickEvent())
        assertEquals(icons.advance(original), icons.advance(translated))
        kotlin.test.assertFailsWith<IllegalArgumentException> { icons.translate(original, -100) }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use(icons::writeResources)
        var found = false
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "assets/dialo_gui/font/icons/shift_55.json") {
                    val font = com.google.gson.JsonParser.parseString(zip.readAllBytes().decodeToString()).asJsonObject
                    assertEquals(-39, font.getAsJsonArray("providers")[0].asJsonObject["ascent"].asInt)
                    found = true
                }
            }
        }
        assertTrue(found)
    }

    private fun png(color: Int): ByteArray = ByteArrayOutputStream().also { bytes ->
        val image = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        for (y in 0..15) for (x in 0..15) image.setRGB(x, y, color)
        ImageIO.write(image, "png", bytes)
    }.toByteArray()

    private fun zip(name: String, entries: Map<String, ByteArray>): Path = directory.resolve(name).also { file ->
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            entries.forEach { (path, data) ->
                zip.putNextEntry(ZipEntry(path)); zip.write(data); zip.closeEntry()
            }
        }
    }

    private fun vanilla() = zip("vanilla.zip", mapOf(
        "assets/minecraft/models/item/generated.json" to """{"parent":"builtin/generated"}""".toByteArray(),
        "assets/minecraft/items/shell.json" to """{"model":{"type":"minecraft:model","model":"minecraft:item/shell"}}""".toByteArray(),
        "assets/minecraft/models/item/shell.json" to """{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/shell"}}""".toByteArray(),
        "assets/minecraft/textures/item/shell.png" to png(0xff0000ff.toInt())
    ))

    private fun custom() = zip("nova.zip", mapOf(
        "assets/machines/items/shell.json" to """{"model":{"type":"minecraft:model","model":"machines:item/shell"}}""".toByteArray(),
        "assets/machines/models/item/shell.json" to """{"parent":"minecraft:item/generated","textures":{"layer0":"machines:item/shell"}}""".toByteArray(),
        "assets/machines/textures/item/shell.png" to png(0xffff0000.toInt())
    ))

    private fun previewPack(extra: Map<String, ByteArray> = emptyMap()) = zip("preview.zip", mapOf(
        "assets/nova/font/previews.json" to """{"providers":[{"type":"bitmap","file":"nova:waila/shell.png","height":24,"ascent":-4,"chars":["\uE001"]}]}""".toByteArray(),
        "assets/nova/textures/waila/shell.png" to png(0xffff0000.toInt())
    ) + extra)

    private fun atlas(icons: VanillaItemIcons): BufferedImage {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { icons.writeResources(it) }
        ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: error("No atlas generated")
                if (entry.name.endsWith(".png")) return ImageIO.read(ByteArrayInputStream(zip.readBytes()))
            }
        }
    }

    @Test
    fun preparedImagesArePackedWithoutModelRendering() {
        val icons = VanillaItemIcons(
            vanilla().toFile(), listOf("minecraft:shell"), 16, 5,
            renderResolution = 1, resourcePacks = listOf(previewPack().toFile()),
            preparedIcons = mapOf("minecraft:shell" to PreparedIcon("nova:previews", 0xE001))
        )
        assertEquals(1, icons.preparedCount)
        assertEquals(0, icons.textureCount)
        assertEquals(0, icons.renderedCount)
        assertEquals(0xffff0000.toInt(), atlas(icons).getRGB(8, 8))
    }

    @Test
    fun overriddenVanillaTexturesTakePrecedenceOverStockPreviews() {
        val pack = previewPack(mapOf("assets/minecraft/textures/item/shell.png" to png(0xff00ff00.toInt())))
        val icons = VanillaItemIcons(
            vanilla().toFile(), listOf("minecraft:shell"), 16, 5,
            renderResolution = 1, resourcePacks = listOf(pack.toFile()),
            preparedIcons = mapOf("minecraft:shell" to PreparedIcon("nova:previews", 0xE001))
        )
        assertEquals(0, icons.preparedCount)
        assertEquals(1, icons.textureCount)
        assertEquals(0xff00ff00.toInt(), atlas(icons).getRGB(8, 8))
    }

    @Test
    fun malformedOrMissingPreviewFallsBackToTheItemTexture() {
        val pack = previewPack(mapOf("assets/nova/textures/waila/shell.png" to "not an image".toByteArray()))
        for (point in listOf(0xE001, 0xE002)) {
            val icons = VanillaItemIcons(
                vanilla().toFile(), listOf("minecraft:shell"), 16, 5,
                renderResolution = 1, resourcePacks = listOf(pack.toFile()),
                preparedIcons = mapOf("minecraft:shell" to PreparedIcon("nova:previews", point))
            )
            assertEquals(0, icons.preparedCount)
            assertEquals(1, icons.textureCount)
            assertEquals(0xff0000ff.toInt(), atlas(icons).getRGB(8, 8))
        }
    }

    @Test
    fun explicitItemModelSkipsTheBlockPreview() {
        val icons = VanillaItemIcons(
            vanilla().toFile(), listOf("machines:engine"), 16, 5,
            renderResolution = 1, resourcePacks = listOf(custom().toFile(), previewPack().toFile()),
            itemModels = mapOf("machines:engine" to "machines:shell"),
            preparedIcons = mapOf("machines:engine" to PreparedIcon("nova:previews", 0xE001))
        )
        assertEquals(0, icons.preparedCount)
        assertEquals(1, icons.textureCount)
    }

    @Test
    fun bitmapFontExtractionUsesUnicodeCellsAndFollowsReferencesSafely() {
        val pack = zip("font.zip", mapOf(
            "assets/nova/font/ref.json" to """{"providers":[{"type":"reference","id":"nova:ref"},{"type":"reference","id":"nova:sheet"}]}""".toByteArray(),
            "assets/nova/font/sheet.json" to """{"providers":[{"type":"bitmap","file":"nova:sheet.png","chars":["\uD83D\uDE00\uE001"]}]}""".toByteArray(),
            "assets/nova/textures/sheet.png" to ByteArrayOutputStream().also { bytes ->
                val image = BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB)
                for (y in 0..15) for (x in 0..31) image.setRGB(x, y,
                    if (x < 16) 0xffff0000.toInt() else 0xff00ff00.toInt())
                ImageIO.write(image, "png", bytes)
            }.toByteArray()
        ))
        ZipFile(pack.toFile()).use {
            val prepared = PreparedIcons(PackAssets(listOf(it)))
            assertEquals(0xff00ff00.toInt(), assertNotNull(prepared.image(PreparedIcon("nova:ref", 0xE001))).getRGB(8, 8))
            assertEquals(0xffff0000.toInt(), assertNotNull(prepared.image(PreparedIcon("nova:ref", 0x1F600))).getRGB(8, 8))
            assertNull(prepared.image(PreparedIcon("nova:ref", 123)))
        }
    }

    @Test
    fun tintedItemsRemainOnTheRendererPath() {
        val pack = zip("tint.zip", mapOf("assets/minecraft/items/shell.json" to
            """{"model":{"type":"minecraft:model","model":"minecraft:item/shell","tints":[{"type":"minecraft:constant","value":16711680}]}}""".toByteArray()))
        val icons = VanillaItemIcons(
            vanilla().toFile(), listOf("minecraft:shell"), 16, 5,
            renderResolution = 1, resourcePacks = listOf(pack.toFile())
        )
        assertEquals(0, icons.textureCount)
        assertEquals(1, icons.renderedCount)
    }

    @Test
    fun rectangularPreparedImagesKeepTheirAspectRatioInTheAtlas() {
        val rectangle = ByteArrayOutputStream().also { bytes ->
            val image = BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB)
            for (y in 0..31) for (x in 0..63) image.setRGB(x, y, 0xffff0000.toInt())
            ImageIO.write(image, "png", bytes)
        }.toByteArray()
        val pack = previewPack(mapOf("assets/nova/textures/waila/shell.png" to rectangle))
        val icons = VanillaItemIcons(
            vanilla().toFile(), listOf("minecraft:shell"), 16, 5,
            renderResolution = 1, resourcePacks = listOf(pack.toFile()),
            preparedIcons = mapOf("minecraft:shell" to PreparedIcon("nova:previews", 0xE001))
        )
        val image = atlas(icons)
        assertEquals(0, image.getRGB(8, 0) ushr 24)
        assertEquals(0xffff0000.toInt(), image.getRGB(8, 8))
        assertEquals(0, image.getRGB(8, 15) ushr 24)
    }

    @Test
    fun testCustomNamespacesResolveModelsAndTexturesWithoutCollidingWithVanilla() {
        ZipFile(vanilla().toFile()).use { base -> ZipFile(custom().toFile()).use { pack ->
            val renderer = ItemModelRenderer(base, 1, 1, listOf(pack))
            assertEquals(0xffff0000.toInt(), assertNotNull(renderer.render("machines:shell")).getRGB(8, 8))
            assertEquals(0xff0000ff.toInt(), assertNotNull(renderer.render("minecraft:shell")).getRGB(8, 8))
            assertNull(renderer.render("unknown:shell"))
        } }
    }

    @Test
    fun testLastPackOverridesEarlierTextures() {
        val override = zip("override.zip", mapOf("assets/minecraft/textures/item/shell.png" to png(0xff00ff00.toInt())))
        ZipFile(vanilla().toFile()).use { base -> ZipFile(override.toFile()).use { pack ->
            assertEquals(0xff00ff00.toInt(), assertNotNull(
                ItemModelRenderer(base, 1, 1, listOf(pack))
                .render("minecraft:shell")).getRGB(8, 8))
        } }
    }

    @Test
    fun testIconAtlasUsesItemModelComponentAndKeepsDistinctItemIdentities() {
        val icons = VanillaItemIcons(
            vanilla().toFile(), listOf("minecraft:shell", "machines:engine"), 16, 5,
            renderResolution = 1, renderAntialias = 1, resourcePacks = listOf(custom().toFile()),
            itemModels = mapOf("machines:engine" to "machines:shell")
        )
        assertEquals(0, icons.renderedCount)
        assertEquals(2, icons.textureCount)
        assertEquals(2, icons.iconCount)
        assertNotEquals(assertNotNull(icons.icon("minecraft:shell")), assertNotNull(icons.icon("machines:engine")))
    }
}
