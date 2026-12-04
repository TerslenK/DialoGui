package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.BundledItemAssets
import io.terslenk.dialoGui.assets.TesseraItemRenderer
import io.terslenk.dialoGui.assets.VanillaItemIcons
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesseraItemRendererTest {
    @TempDir
    lateinit var directory: Path

    private fun png(color: Int): ByteArray = ByteArrayOutputStream().also { bytes ->
        val image = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        for (y in 0..15) for (x in 0..15) image.setRGB(x, y, color)
        ImageIO.write(image, "png", bytes)
    }.toByteArray()

    private fun zip(name: String, entries: Map<String, ByteArray>): Path = directory.resolve(name).also { file ->
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            entries.forEach { (path, data) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }

    private fun packSize(icons: VanillaItemIcons): Int {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use(icons::writeResources)
        return out.size()
    }

    @Test
    fun tesseraRendersCustomPacksWithDialoGuiPrecedenceAndReportsMissingModels() {
        val base = zip("base.zip", mapOf(
            "assets/minecraft/models/item/generated.json" to """{"parent":"builtin/generated"}""".toByteArray(),
            "assets/minecraft/items/shell.json" to """{"model":{"type":"minecraft:model","model":"minecraft:item/shell"}}""".toByteArray(),
            "assets/minecraft/models/item/shell.json" to """{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/shell"}}""".toByteArray(),
            "assets/minecraft/textures/item/shell.png" to png(0xff0000ff.toInt())
        ))
        val override = zip("override.zip", mapOf(
            "assets/minecraft/textures/item/shell.png" to png(0xff00ff00.toInt()),
            "assets/machines/items/gear.json" to """{"model":{"type":"minecraft:model","model":"machines:item/gear"}}""".toByteArray(),
            "assets/machines/models/item/gear.json" to """{"parent":"minecraft:item/generated","textures":{"layer0":"machines:item/gear"}}""".toByteArray(),
            "assets/machines/textures/item/gear.png" to png(0xffff0000.toInt())
        ))

        val tessera = TesseraItemRenderer.renderBatch(
            baseAssets = base.toFile(),
            itemIds = listOf("minecraft:shell", "machines:engine", "machines:missing"),
            itemModels = mapOf("machines:engine" to "machines:gear"),
            resourcePacks = listOf(override.toFile()),
            size = 64,
            nativeResolution = true
        )

        val shell = assertNotNull(tessera.image("minecraft:shell", "minecraft:shell"))
        assertEquals(16, shell.width)
        assertEquals(16, shell.height)
        assertEquals(0xff00ff00.toInt(), shell.getRGB(8, 8))

        val gear = assertNotNull(tessera.image("machines:engine", "machines:gear"))
        assertEquals(16, gear.width)
        assertEquals(16, gear.height)
        assertEquals(0xffff0000.toInt(), gear.getRGB(8, 8))

        assertNull(tessera.image("machines:missing", "machines:missing"))
        assertEquals(2, tessera.renderedCount)
        assertEquals(1, tessera.failures.size)
    }

    @Test
    fun tesseraRendersBundledCatalogAndNativeResolutionShrinksIconPack() {
        val catalog = BundledItemAssets.metadata("26.3")
        val entries = catalog.getAsJsonObject("icons").entrySet()
        val models = entries.associate { (id, value) -> id to value.asJsonObject["model"].asString }
        val baseAssets = BundledItemAssets.modelAssets("26.3", directory.resolve("cache")).toFile()

        val tessera = TesseraItemRenderer.renderBatch(
            baseAssets = baseAssets,
            itemIds = models.keys,
            itemModels = models,
            size = 64,
            nativeResolution = true
        )

        assertEquals(models.size, tessera.renderedCount)
        assertEquals(0, tessera.emptyCount)
        assertTrue(tessera.failures.isEmpty(), tessera.failures.take(5).toString())

        // 2D flat items stay at native 16x16; 3D blocks and tile entities render at 64x64.
        val sword = assertNotNull(tessera.image("minecraft:diamond_sword", "minecraft:diamond_sword"))
        assertEquals(16, sword.width)
        assertEquals(16, sword.height)
        for (item in listOf("minecraft:stone", "minecraft:chest", "minecraft:red_bed", "minecraft:shield")) {
            val rendered = assertNotNull(tessera.image(item, item), item)
            assertEquals(64, rendered.width, item)
            assertEquals(64, rendered.height, item)
        }

        val baselineIcons = VanillaItemIcons.bundled(
            "26.3", directory.resolve("cache-base"), models.keys, 8, 5, itemModels = models
        )
        val tesseraIcons = VanillaItemIcons.bundled(
            "26.3", directory.resolve("cache-tessera"), models.keys, 8, 5, itemModels = models,
            imageSource = tessera
        )

        assertEquals(models.size, tesseraIcons.iconCount)
        assertEquals(models.size, tesseraIcons.suppliedCount)
        assertEquals(0, tesseraIcons.nativeCount)
        assertEquals(
            baselineIcons.advance(assertNotNull(baselineIcons.icon("minecraft:diamond_sword"))),
            tesseraIcons.advance(assertNotNull(tesseraIcons.icon("minecraft:diamond_sword")))
        )
        assertTrue(
            packSize(tesseraIcons) < packSize(baselineIcons),
            "Expected native-resolution Tessera atlases (${packSize(tesseraIcons)} B) to be smaller than 64x64 baseline (${packSize(baselineIcons)} B)"
        )
    }

    @Test
    fun diskCacheReusesBakedAtlasesSupportsShiftsAndInvalidatesOnPackChange() {
        val subset = setOf("minecraft:diamond_sword", "minecraft:stone", "minecraft:chest")
        val modelCache = directory.resolve("models")
        val diskCache = directory.resolve("icon-cache")

        // Extra directory overlay pack overrides diamond_sword texture.
        val overlayDir = directory.resolve("extra-pack")
        val swordTex = overlayDir.resolve("assets/minecraft/textures/item/diamond_sword.png")
        Files.createDirectories(swordTex.parent)
        Files.write(swordTex, png(0xff11cc22.toInt()))

        val first = VanillaItemIcons.bundledWithTessera(
            minecraftVersion = "26.3",
            cacheDirectory = modelCache,
            itemIds = listOf("minecraft:diamond_sword", "minecraft:stone", "minecraft:chest", "minecraft:apple"),
            baseAscent = 8,
            shift = 5,
            resourcePacks = listOf(overlayDir.toFile()),
            includeItems = subset,
            diskCache = diskCache
        )
        assertFalse(first.fromCache)
        assertEquals(3, first.iconCount)
        assertNull(first.icon("minecraft:apple")) // excluded by includeItems allow-list
        assertTrue(first.atlasCount >= 2) // 16x16 bucket (diamond_sword) + 64x64 bucket (stone, chest)

        // Second load with identical inputs hits disk cache without invoking Tessera.
        val second = VanillaItemIcons.bundledWithTessera(
            minecraftVersion = "26.3",
            cacheDirectory = modelCache,
            itemIds = listOf("minecraft:diamond_sword", "minecraft:stone", "minecraft:chest", "minecraft:apple"),
            baseAscent = 8,
            shift = 5,
            resourcePacks = listOf(overlayDir.toFile()),
            includeItems = subset,
            diskCache = diskCache
        )
        assertTrue(second.fromCache)
        assertEquals(first.iconCount, second.iconCount)
        assertEquals(first.atlasCount, second.atlasCount)
        assertEquals(first.icon("minecraft:diamond_sword"), second.icon("minecraft:diamond_sword"))
        assertEquals(
            first.advance(assertNotNull(first.icon("minecraft:stone"))),
            second.advance(assertNotNull(second.icon("minecraft:stone")))
        )
        // Shifted font aliases continue to work on cache-restored instances.
        val shifted = second.forShift(12).icon("minecraft:chest")
        assertNotNull(shifted)
        assertEquals("icons/shift_12", shifted.font()!!.value())
        assertTrue(packSize(second) > 0)

        // Updating the directory overlay pack invalidates the cache key automatically.
        Files.write(swordTex, png(0xffff00aa.toInt()) + byteArrayOf(0)) // also change size so key changes even within same ms
        val third = VanillaItemIcons.bundledWithTessera(
            minecraftVersion = "26.3",
            cacheDirectory = modelCache,
            itemIds = listOf("minecraft:diamond_sword", "minecraft:stone", "minecraft:chest", "minecraft:apple"),
            baseAscent = 8,
            shift = 5,
            resourcePacks = listOf(overlayDir.toFile()),
            includeItems = subset,
            diskCache = diskCache
        )
        assertFalse(third.fromCache)
        assertEquals(3, third.iconCount)
    }
}
