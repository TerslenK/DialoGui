package io.terslenk.dialoGui

import com.google.gson.JsonParser
import io.terslenk.dialoGui.assets.DemoPackResources
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class DemoPackResourcesTest {
    @Test
    fun bundledBasePackInstallsWithoutCheckoutNextToServer() {
        val target = Files.createTempDirectory("dialogui-demo-pack-")
        try {
            DemoPackResources.install(target)
            assertEquals(DemoPackResources.files.size, DemoPackResources.files.toSet().size,
                "Duplicate demo resource manifest entries")
            val checkedIn = Files.walk(java.nio.file.Path.of("resourcepack")).use { entries ->
                entries.filter { Files.isRegularFile(it) }
                    .map { java.nio.file.Path.of("resourcepack").relativize(it).toString().replace('\\', '/') }
                    .toList().toSet()
            }
            assertEquals(checkedIn, DemoPackResources.files.toSet(),
                "Every file in resourcepack/ must be bundled by the demo installer")
            for (relative in DemoPackResources.files) {
                assertTrue(Files.isRegularFile(target.resolve(relative)), "Missing $relative")
                assertTrue(Files.size(target.resolve(relative)) > 0, "Empty resource $relative")
                assertContentEquals(Files.readAllBytes(java.nio.file.Path.of("resourcepack").resolve(relative)),
                    Files.readAllBytes(target.resolve(relative)), "Bundled resource differs: $relative")
            }
            val font = JsonParser.parseString(Files.readString(target.resolve("assets/dialo_gui/font/inventory.json")))
                .asJsonObject.getAsJsonArray("providers")
            val chars = font.map { it.asJsonObject.getAsJsonArray("chars")[0].asString }
            assertEquals(listOf("\uE200", "\uE201", "\uE202"), chars)
            for (provider in font) {
                val entry = provider.asJsonObject
                val image = ImageIO.read(target.resolve("assets/dialo_gui/textures/" +
                    entry["file"].asString.substringAfter(':')).toFile())
                assertTrue(image.width > 0 && image.height > 0)
            }
            val assetRoot = target.resolve("assets")
            Files.walk(assetRoot).use { files ->
                files.filter { it.toString().endsWith(".json") && it.parent.fileName.toString() == "font" }
                    .forEach { path ->
                        val providers = JsonParser.parseString(Files.readString(path))
                            .asJsonObject.getAsJsonArray("providers")
                        for (provider in providers) {
                            val file = provider.asJsonObject.get("file")?.asString ?: continue
                            val namespace = file.substringBefore(':')
                            val texture = file.substringAfter(':')
                            val imageFile = assetRoot.resolve(namespace).resolve("textures").resolve(texture)
                            assertTrue(Files.isRegularFile(imageFile), "Missing bitmap font texture $file from $path")
                            assertTrue(ImageIO.read(imageFile.toFile()) != null, "Invalid bitmap font texture $file")
                        }
                    }
            }
            // Reinstall must repair replaced or truncated base files.
            val testAsset = target.resolve("assets/dialo_gui/textures/inventory/item_slot.png")
            Files.write(testAsset, byteArrayOf(1, 2, 3))
            DemoPackResources.install(target)
            assertTrue(ImageIO.read(testAsset.toFile()).width == 18)
        } finally {
            Files.walk(target).use { paths -> paths.sorted(java.util.Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }
}
