package io.terslenk.dialoGui.assets

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Base demo visuals are shipped inside the plugin JAR, not as an extra server folder. */
internal object DemoPackResources {
    private const val ROOT = "dialo_gui/demo-pack"

    val files: List<String> = listOf(
        "pack.mcmeta",
        "assets/dialo_gui/font/default.json",
        "assets/dialo_gui/font/inventory.json",
        "assets/dialo_gui/textures/main_field_tileset.png",
        "assets/dialo_gui/textures/sub_field_tileset.png",
        "assets/dialo_gui/textures/inventory/item_slot.png",
        "assets/dialo_gui/textures/inventory/player_background.png",
        "assets/dialo_gui/textures/inventory/player_preview.png",
        "assets/dialo_gui/textures/inventory/right_arrow.png",
        "assets/dialo_gui/textures/inventory/craft_arrow.png",
        // GENERATED_INVENTORY_BRUSH_ASSETS_BEGIN
        "assets/dialo_gui/font/editor_brushes.json",
        "assets/dialo_gui/textures/editor_brushes/brush_49.png",
        "assets/dialo_gui/textures/editor_brushes/brush_50.png",
        "assets/dialo_gui/textures/editor_brushes/brush_52.png"
        // GENERATED_INVENTORY_BRUSH_ASSETS_END
    )

    /** Legacy file names removed from the generated pack during migration. */
    private val obsoleteFonts = listOf("inventory_static_panel.json", "jei_static_panel.json")
    private val obsoleteTextureDirs = listOf("inventory_static", "jei_static")

    /** Prevent stale strip assets from old external packs entering the generated ZIP. */
    fun isObsoletePath(relative: String): Boolean {
        val normalized = relative.replace('\\', '/')
        return normalized == "assets/dialo_gui/font/inventory_static_panel.json" ||
            normalized == "assets/dialo_gui/font/jei_static_panel.json" ||
            normalized.startsWith("assets/dialo_gui/textures/inventory_static/") ||
            normalized.startsWith("assets/dialo_gui/textures/jei_static/")
    }

    /** Recreate the generated base pack with the exact files from the current plugin version. */
    fun install(target: Path): Path {
        val destination = target.toAbsolutePath().normalize()
        // The development server reuses this directory across builds. Remove old
        // generated strip resources so they cannot leak into the new ZIP.
        val fontDir = destination.resolve("assets/dialo_gui/font")
        obsoleteFonts.forEach { Files.deleteIfExists(fontDir.resolve(it)) }
        val texturesDir = destination.resolve("assets/dialo_gui/textures")
        obsoleteTextureDirs.forEach { name ->
            val old = texturesDir.resolve(name)
            if (Files.isDirectory(old)) {
                Files.newDirectoryStream(old).use { entries ->
                    for (entry in entries) {
                        if (Files.isRegularFile(entry) && entry.fileName.toString().matches(Regex("strip_\\d+\\.png"))) {
                            Files.delete(entry)
                        }
                    }
                }
                Files.newDirectoryStream(old).use { leftovers ->
                    if (!leftovers.iterator().hasNext()) Files.deleteIfExists(old)
                }
            }
        }
        for (relative in files) {
            val stream = DemoPackResources::class.java.classLoader.getResourceAsStream("$ROOT/$relative")
                ?: error("Plugin JAR is missing bundled demo resource: $relative. Rebuild with Gradle processResources.")
            val path = destination.resolve(relative).normalize()
            require(path.startsWith(destination)) { "Invalid demo resource path: $relative" }
            Files.createDirectories(path.parent)
            stream.use { Files.copy(it, path, StandardCopyOption.REPLACE_EXISTING) }
        }
        return destination
    }
}
