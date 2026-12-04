package io.terslenk.dialoGui.assets

import com.google.gson.JsonObject
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.layout.WidgetFonts
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Turnkey resource-pack and rendering context container for plugins using DialoGui.
 *
 * Combines a [ResourcePackFontContext], named [UiAssets], [WidgetFonts], and any embedded bundle
 * label fonts into a single [DialoGui] instance and one-call resource-pack ZIP writer:
 *
 * ```kotlin
 * val pack = DialoGuiPack.create()
 * val shop = ShopDialog.load(plugin, pack) {
 *     onBuy { event -> /* ... */ }
 * }
 * pack.writeZip(dataFolder.toPath().resolve("resourcepack.zip"))
 * ```
 */
class DialoGuiPack private constructor(
    val fontContext: ResourcePackFontContext,
    val assets: UiAssets = UiAssets(),
    val fonts: WidgetFonts = WidgetFonts(fontContext.tileAscent)
) {
    /** Asset-aware [DialoGuiContext] combining [assets] and [fontContext]. */
    val context: DialoGuiContext = assets.context(fontContext)

    /** Primary [DialoGui] builder configured with [context]. */
    val gui: DialoGui = DialoGui(context)

    /** Built-in main panel blob tileset (`M` in the web editor). */
    val mainFieldTileset: BlobTileset get() = fontContext.mainFieldTileset

    /** Built-in sub/inset panel blob tileset (`S` in the web editor). */
    val subFieldTileset: BlobTileset get() = fontContext.subFieldTileset

    private val extraResources = linkedMapOf<String, ByteArray>()

    /** Register additional resource-pack entries (such as bundle label fonts/PNGs). */
    fun includeExtraResources(entries: Map<String, ByteArray>): DialoGuiPack {
        for ((rawPath, bytes) in entries) {
            val path = rawPath.replace('\\', '/').removePrefix("/")
            require(
                path.isNotEmpty() &&
                    path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }
            ) { "Unsafe resource-pack path: $rawPath" }
            extraResources[path] = bytes
        }
        return this
    }

    /** Snapshot of extra resource-pack entries registered via [includeExtraResources]. */
    fun collectExtraResources(): Map<String, ByteArray> = extraResources.toMap()

    /** Snapshot of bundle-specific overlay entries (extra resources, named assets, and widget fonts). */
    fun collectOverlayResources(): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        out.putAll(extraResources)
        out.putAll(assets.collectResources())
        val captured = ByteArrayOutputStream()
        ZipOutputStream(captured).use { tmp -> fonts.writeResources(tmp) }
        ZipInputStream(captured.toByteArray().inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (!entry.isDirectory) {
                    out.putIfAbsent(entry.name, input.readBytes())
                }
                input.closeEntry()
            }
        }
        return out
    }

    /** Import named textures/styles from an editor `.dialog` bundle file into [assets]. */
    fun importBundle(path: Path, skipIdentical: Boolean = true): DialoGuiPack {
        val bytes = Files.readAllBytes(path)
        UiAssetBundle.readIfPresent(bytes)?.let { assets.mergeFrom(it, skipIdentical) }
        return this
    }

    /** Import named textures/styles from an editor `.dialog` bundle [InputStream] into [assets]. */
    fun importStream(input: InputStream, skipIdentical: Boolean = true): DialoGuiPack {
        val bytes = input.use { it.readBytes() }
        UiAssetBundle.readIfPresent(bytes)?.let { assets.mergeFrom(it, skipIdentical) }
        return this
    }

    /** Import named textures/styles from a classpath `.dialog` resource into [assets]. */
    fun importResource(owner: Class<*>, resourcePath: String, skipIdentical: Boolean = true): DialoGuiPack {
        val normalized = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
        val stream = owner.getResourceAsStream(normalized)
            ?: error("Missing DialoGui resource: $normalized")
        return importStream(stream, skipIdentical)
    }

    /**
     * Write all font, tile, named-asset, widget-font, extra bundle, and optional item-icon
     * resources into [zip], skipping duplicate paths cleanly.
     *
     * Call this AFTER building/preparing every dialog state.
     */
    fun writeResources(zip: ZipOutputStream, icons: VanillaItemIcons? = null) {
        val written = mutableSetOf<String>()
        fun emit(path: String, bytes: ByteArray) {
            if (written.add(path)) {
                zip.putNextEntry(ZipEntry(path).apply { time = 0 })
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        for ((path, bytes) in fontContext.collectResources()) emit(path, bytes)
        for ((path, bytes) in extraResources) emit(path, bytes)
        for ((path, bytes) in assets.collectResources()) emit(path, bytes)

        // Capture WidgetFonts and optional VanillaItemIcons into deduplicated entries.
        val captured = ByteArrayOutputStream()
        ZipOutputStream(captured).use { tmp ->
            fonts.writeResources(tmp)
            icons?.writeResources(tmp)
        }
        ZipInputStream(captured.toByteArray().inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (!entry.isDirectory) {
                    emit(entry.name, input.readBytes())
                }
                input.closeEntry()
            }
        }
    }

    /**
     * Writes a complete, ready-to-serve Minecraft resource pack ZIP (including `pack.mcmeta`) to
     * [target] and returns its SHA-1 hash bytes.
     */
    fun writeZip(
        target: Path,
        packFormat: Int = DEFAULT_PACK_FORMAT,
        description: String = "DialoGui Resource Pack",
        icons: VanillaItemIcons? = null
    ): ByteArray {
        target.parent?.let { Files.createDirectories(it) }
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            val mcmeta = JsonObject().apply {
                add("pack", JsonObject().apply {
                    addProperty("pack_format", packFormat)
                    addProperty("description", description)
                })
            }.toString().toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry("pack.mcmeta").apply { time = 0 })
            zip.write(mcmeta)
            zip.closeEntry()
            writeResources(zip, icons)
        }
        val payload = bytes.toByteArray()
        Files.write(target, payload)
        return MessageDigest.getInstance("SHA-1").digest(payload)
    }

    companion object {
        const val DEFAULT_PACK_FORMAT = 15

        /** Zero-config pack using DialoGui's bundled tilesets, negative-space font, and line anchors. */
        @JvmStatic
        fun create(): DialoGuiPack = DialoGuiPack(ResourcePackFontContext.bundled())

        /** Pack backed by a custom resource-pack directory on disk. */
        @JvmStatic
        fun fromDirectory(packDirectory: Path): DialoGuiPack =
            DialoGuiPack(ResourcePackFontContext(packDirectory))

        /** Pack wrapping an existing [ResourcePackFontContext]. */
        @JvmStatic
        fun fromContext(fontContext: ResourcePackFontContext): DialoGuiPack =
            DialoGuiPack(fontContext)
    }
}
