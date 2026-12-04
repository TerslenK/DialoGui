package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.BundledItemAssets
import io.terslenk.dialoGui.assets.ItemImageSource
import io.terslenk.dialoGui.assets.ItemModelRenderer
import io.terslenk.dialoGui.assets.VanillaItemIcons
import io.terslenk.dialoGui.assets.readMinecraftTexture
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class BundledItemAssetsTest {
    @TempDir lateinit var directory: Path

    private fun pack(path: String, content: ByteArray): Path = directory.resolve("override.zip").also { file ->
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry(path)); zip.write(content); zip.closeEntry()
        }
    }

    private fun png(image: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()

    @Test
    fun everyCatalogEntryHasAVisibleNativeIconAndTheWholeCatalogUsesTheBundledPath() {
        val catalog = BundledItemAssets.metadata("26.3")
        val source = BundledItemAssets.images("26.3")
        val entries = catalog.getAsJsonObject("icons").entrySet()
        assertEquals(1657, entries.size)
        assertEquals(0, catalog.getAsJsonArray("missing").size())
        val models = entries.associate { (id, value) -> id to value.asJsonObject["model"].asString }
        for ((id, model) in models) {
            val image = assertNotNull(source.image(id, model), id)
            assertEquals(64, image.width)
            assertEquals(64, image.height)
            assertTrue((0 until image.height).any { y -> (0 until image.width).any { x -> image.getRGB(x, y) ushr 24 != 0 } }, id)
        }
        val icons = VanillaItemIcons.bundled("26.3", directory, models.keys, 8, 5, itemModels = models)
        assertEquals(1657, icons.nativeCount)
        assertEquals(0, icons.renderedCount)
        assertEquals(0, icons.textureCount)
        assertTrue(icons.failureReport.isEmpty(), icons.failureReport.take(5).toString())
        assertNotNull(icons.icon("minecraft:chest"))
        Files.list(directory).use { files -> assertEquals(1, files.count()) } // Only compact bundled data, no client/runtime.
    }

    @Test
    fun bundlesAreVersionedAndCorruptExtractedAssetsAreRepaired() {
        assertTrue(BundledItemAssets.supports("26.3"))
        assertFalse(BundledItemAssets.supports("unknown-version"))
        assertFailsWith<IllegalArgumentException> { BundledItemAssets.modelAssets("unknown-version", directory) }
        val assets = BundledItemAssets.modelAssets("26.3", directory)
        Files.writeString(assets, "corrupt")
        assertEquals(assets, BundledItemAssets.modelAssets("26.3", directory))
        ZipFile(assets.toFile()).use { assertNotNull(it.getEntry("assets/minecraft/items/stone.json")) }
        assertNull(BundledItemAssets.images("26.3").image("minecraft:stone", "minecraft:diamond"))
    }

    @Test
    fun overridingATextureSkipsItsNativeIconButKeepsUnchangedVanillaIcons() {
        val red = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        for (y in 0..15) for (x in 0..15) red.setRGB(x, y, 0xffff0000.toInt())
        val override = pack("assets/minecraft/textures/block/stone.png", png(red))
        val icons = VanillaItemIcons.bundled("26.3", directory.resolve("cache"),
            listOf("minecraft:stone", "minecraft:oak_door"), 8, 5, resourcePacks = listOf(override.toFile()))
        assertEquals(1, icons.nativeCount)
        assertEquals(1, icons.renderedCount)
        assertEquals(2, icons.iconCount)
    }

    @Test
    fun specialTextureOverridesDoNotReuseStockNativeSnapshots() {
        val override = pack("assets/minecraft/textures/entity/chest/normal.png", png(BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)))
        val icons = VanillaItemIcons.bundled("26.3", directory.resolve("cache"), listOf("minecraft:chest"),
            8, 5, resourcePacks = listOf(override.toFile()))
        assertEquals(0, icons.nativeCount)
        assertEquals(1, icons.iconCount) // Existing fallback, not a misleading unchanged chest.
    }

    @Test
    fun suppliedImagesTakePriorityAndFailuresFallBackToNativeIcons() {
        val supplied = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB).apply { setRGB(8, 8, -1) }
        val icons = VanillaItemIcons.bundled("26.3", directory, listOf("minecraft:stone", "minecraft:chest"), 8, 5,
            imageSource = ItemImageSource { id, _ -> if (id.endsWith("stone")) supplied else error("preview unavailable") })
        assertEquals(1, icons.suppliedCount)
        assertEquals(1, icons.nativeCount)
        assertTrue(icons.failureReport.single().contains("preview unavailable"))
    }

    @Test
    fun customModelOverrideSkipsTheOriginalNativeItemImage() {
        val icons = VanillaItemIcons.bundled("26.3", directory, listOf("minecraft:stone"), 8, 5,
            itemModels = mapOf("minecraft:stone" to "minecraft:diamond"))
        assertEquals(0, icons.nativeCount)
        assertEquals(1, icons.textureCount)
    }

    @Test
    fun softwareDoorsFollowTheInventorySpriteAndGrayscaleSamplesAreNotBrightened() {
        ZipFile(BundledItemAssets.modelAssets("26.3", directory).toFile()).use { assets ->
            val renderer = ItemModelRenderer(assets, 1, 1)
            val sprite = assertNotNull(renderer.flatIcon("minecraft:oak_door"))
            val rendered = assertNotNull(renderer.render("minecraft:oak_door"))
            assertContentEquals(sprite.getRGB(0, 0, 16, 16, null, 0, 16), rendered.getRGB(0, 0, 16, 16, null, 0, 16))
        }
        val gray = BufferedImage(16, 16, BufferedImage.TYPE_BYTE_GRAY)
        for (y in 0..15) for (x in 0..15) gray.raster.setSample(x, y, 0, 128)
        val image = assertNotNull(readMinecraftTexture(png(gray).inputStream()))
        assertEquals(0xff808080.toInt(), image.getRGB(8, 8))
    }
}
