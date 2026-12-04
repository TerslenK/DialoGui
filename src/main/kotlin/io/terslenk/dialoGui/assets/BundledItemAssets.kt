package io.terslenk.dialoGui.assets

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import javax.imageio.ImageIO

/** Versioned release assets. No network, client classes, graphics context, or child process. */
object BundledItemAssets {
    private fun root(version: String): String {
        require(version.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid Minecraft version" }
        return "/io/terslenk/dialoGui/item-assets/$version/"
    }

    fun supports(version: String): Boolean =
        BundledItemAssets::class.java.getResource(root(version) + "catalog.json") != null

    /** Materialize the compact model/texture archive for the JVM fallback renderer. */
    fun modelAssets(version: String, cacheDirectory: Path): Path {
        val prefix = root(version)
        val metadata = metadata(version)
        val expected = metadata["modelAssetsSha256"].asString
        Files.createDirectories(cacheDirectory)
        val target = cacheDirectory.resolve("vanilla-$version-$expected.zip")
        fun hash(path: Path): String = Files.newInputStream(path).use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = ByteArray(8192)
            while (true) {
                val size = input.read(bytes)
                if (size < 0) break
                digest.update(bytes, 0, size)
            }
            HexFormat.of().formatHex(digest.digest())
        }
        if (Files.isRegularFile(target) && hash(target) == expected) return target
        val temporary = Files.createTempFile(cacheDirectory, "vanilla-$version-", ".tmp")
        try {
            val stream = requireNotNull(BundledItemAssets::class.java.getResourceAsStream(prefix + "models.zip")) {
                "Missing bundled model assets for Minecraft $version"
            }
            stream.use { Files.copy(it, temporary, StandardCopyOption.REPLACE_EXISTING) }
            check(hash(temporary) == expected) { "Bundled model assets failed integrity check" }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return target
    }

    internal fun metadata(version: String): JsonObject {
        val stream = requireNotNull(BundledItemAssets::class.java.getResourceAsStream(root(version) + "catalog.json")) {
            "No bundled item assets for Minecraft $version; supply explicit assets with VanillaItemIcons instead"
        }
        return stream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }.also {
            require(it["minecraftVersion"].asString == version) { "Bundled icon version mismatch" }
        }
    }

    internal fun images(version: String): ItemImageSource {
        val catalog = metadata(version)
        val cell = catalog["cellSize"].asInt
        val entries = catalog.getAsJsonObject("icons")
        val atlases = mutableMapOf<String, BufferedImage>()
        return ItemImageSource { id, model ->
            val entry = entries.getAsJsonObject(id)
            if (entry == null || entry["model"].asString != model) null else {
                val file = entry["atlas"].asString
                val atlas = atlases.getOrPut(file) {
                    require(file.matches(Regex("atlas_[0-9]+\\.png"))) { "Invalid bundled atlas name" }
                    requireNotNull(BundledItemAssets::class.java.getResourceAsStream(root(version) + file)).use {
                        requireNotNull(ImageIO.read(it)) { "Unreadable bundled icon atlas" }
                    }
                }
                atlas.getSubimage(entry["x"].asInt, entry["y"].asInt, cell, cell)
            }
        }
    }
}
