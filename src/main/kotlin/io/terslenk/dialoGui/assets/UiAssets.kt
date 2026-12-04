package io.terslenk.dialoGui.assets

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.layout.NineSliceTileset
import io.terslenk.dialoGui.layout.Tileset
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.ShadowColor
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

enum class UiAssetKind { TEXTURE, SHEET, NINE_SLICE, BLOB }
enum class UiAssetState { NORMAL, HOVERED, SELECTED, DISABLED }
data class UiAssetStyle(val normal: String, val hovered: String? = null,
                        val selected: String? = null, val disabled: String? = null) {
    fun asset(state: UiAssetState): String = when (state) {
        UiAssetState.NORMAL -> normal
        UiAssetState.HOVERED -> hovered ?: normal
        UiAssetState.SELECTED -> selected ?: normal
        UiAssetState.DISABLED -> disabled ?: normal
    }
}
data class UiAssetMetrics(val width: Int, val height: Int, val ascent: Int, val advance: Float)

/**
 * Named bitmap assets, independent of editor paint tokens. Register once, build all
 * dialog variants, then [writeResources] into the resource pack. No panel compositing.
 * Each asset has its own font namespace/path and automatically allocated PUA glyphs.
 * Adding/reordering other assets therefore never changes an existing font/glyph pair.
 * Like a dialog builder, use an instance from one thread at a time.
 */
class UiAssets {
    internal data class Source(val id: String, val kind: UiAssetKind, val image: BufferedImage,
                               val columns: Int, val rows: Int, val width: Int, val height: Int,
                               val ascent: Int)
    internal data class Spec(val id: String, val width: Int, val height: Int, val shift: Int)
    internal data class Variant(val spec: Spec, val font: Key, val metrics: List<UiAssetMetrics>)
    private val sources = sortedMapOf<String, Source>()
    private val styles = sortedMapOf<String, UiAssetStyle>()
    private val variants = mutableMapOf<Spec, Variant>()
    internal val fonts = mutableMapOf<Key, Variant>()
    private val resources = sortedMapOf<String, ByteArray>()

    /** Returns true if an asset or style with [id] is registered. */
    fun hasAsset(id: String): Boolean = id in sources || id in styles

    /** Add a validated editor bundle to the plugin's registry; collisions leave it unchanged. */
    fun importBundle(path: Path): UiAssets = mergeFrom(UiAssetBundle.read(path))

    /** Add a validated editor bundle from raw ZIP bytes; collisions leave the registry unchanged. */
    fun importBytes(bytes: ByteArray, skipIdentical: Boolean = false): UiAssets =
        mergeFrom(UiAssetBundle.read(bytes), skipIdentical)

    /** Add a validated editor bundle from an [InputStream]; closes the stream. */
    fun importStream(input: InputStream, skipIdentical: Boolean = false): UiAssets =
        importBytes(input.use { it.readBytes() }, skipIdentical)

    /** Add a validated editor bundle from a classpath resource (for example `"/dialogs/shop.dialog"`). */
    fun importResource(owner: Class<*>, resourcePath: String, skipIdentical: Boolean = false): UiAssets {
        val normalized = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
        val stream = owner.getResourceAsStream(normalized)
            ?: error("Missing DialoGui resource: $normalized")
        return importStream(stream, skipIdentical)
    }

    internal fun mergeFrom(incoming: UiAssets, skipIdentical: Boolean = false): UiAssets {
        val existingIds = sources.keys + styles.keys
        val incomingIds = incoming.sources.keys + incoming.styles.keys
        if (!skipIdentical) {
            require(incomingIds.none { it in existingIds }) { "Bundle contains an already registered asset/style ID" }
        } else {
            for (id in incoming.sources.keys) {
                val existing = sources[id] ?: continue
                val next = incoming.sources.getValue(id)
                require(
                    existing.kind == next.kind && existing.columns == next.columns &&
                        existing.rows == next.rows && existing.width == next.width &&
                        existing.height == next.height && existing.ascent == next.ascent &&
                        imagesEqual(existing.image, next.image)
                ) { "Bundle contains a conflicting asset ID: $id" }
            }
            for (id in incoming.styles.keys) {
                val existing = styles[id] ?: continue
                require(existing == incoming.styles.getValue(id)) { "Bundle contains a conflicting style ID: $id" }
            }
        }
        for ((id, src) in incoming.sources) sources.putIfAbsent(id, src)
        for ((id, style) in incoming.styles) styles.putIfAbsent(id, style)
        return this
    }

    private fun imagesEqual(a: BufferedImage, b: BufferedImage): Boolean {
        if (a.width != b.width || a.height != b.height) return false
        for (y in 0 until a.height) for (x in 0 until a.width) {
            if (a.getRGB(x, y) != b.getRGB(x, y)) return false
        }
        return true
    }

    /** Strict PNG input: other formats must first be decoded and exported as actual PNG bytes. */
    fun importPng(id: String, png: ByteArray, kind: UiAssetKind = UiAssetKind.TEXTURE,
                  columns: Int = 1, rows: Int = 1, width: Int? = null, height: Int? = null,
                  ascent: Int? = null): UiAssets {
        validateId(id)
        require(id !in sources && id !in styles) { "Duplicate asset ID: $id" }
        require(columns in 1..80 && rows in 1..80 && columns * rows <= 6400)
        require(when (kind) {
            UiAssetKind.TEXTURE -> columns == 1 && rows == 1
            UiAssetKind.NINE_SLICE -> columns == 3 && rows == 3
            UiAssetKind.BLOB -> columns == 8 && rows == 6
            UiAssetKind.SHEET -> true
        }) { "Invalid atlas dimensions for $kind" }
        val image = decodePng(png)
        require(image.width % columns == 0 && image.height % rows == 0) { "Atlas cells must divide evenly" }
        val w = width ?: image.width / columns
        val h = height ?: image.height / rows
        require(w in 1..8192 && h in 1..8192) { "Rendered cells must be 1..8192 pixels" }
        val baseline = ascent ?: minOf(8, h)
        require(baseline in -4096..4096) { "Invalid ascent" }
        sources[id] = Source(id, kind, image, columns, rows, w, h, baseline)
        return this
    }

    fun style(id: String, definition: UiAssetStyle): UiAssets {
        validateId(id)
        require(id !in sources && id !in styles) { "Duplicate asset ID: $id" }
        listOfNotNull(definition.normal, definition.hovered, definition.selected, definition.disabled).forEach {
            require(source(it).kind == UiAssetKind.TEXTURE) { "Style states must reference textures" }
        }
        styles[id] = definition
        return this
    }

    fun texture(id: String): Component {
        require(source(id).kind == UiAssetKind.TEXTURE) { "$id is not a texture" }
        return sprite(id, 0)
    }

    fun styled(id: String, state: UiAssetState = UiAssetState.NORMAL): Component =
        texture((styles[id] ?: error("Unknown style: $id")).asset(state))

    /** Row-major sprite index; nine-slice is 3x3, blob follows the existing 8x6 BlobTileset order. */
    fun sprite(id: String, index: Int): Component {
        val src = source(id)
        require(index in 0 until src.columns * src.rows) { "Sprite index outside $id" }
        val variant = variant(Spec(id, src.width, src.height, 0))
        return Component.text((0xE000 + index).toChar().toString()).font(variant.font).shadowColor(ShadowColor.none())
    }

    fun tileset(id: String): Tileset = when (source(id).kind) {
        UiAssetKind.BLOB -> BlobTileset(Array(48) { sprite(id, it) })
        UiAssetKind.NINE_SLICE -> (0..8).map { sprite(id, it) }.let {
            NineSliceTileset(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8])
        }
        else -> error("$id is not a tileset")
    }

    fun metrics(id: String, index: Int = 0): UiAssetMetrics {
        val src = source(id)
        return variant(Spec(id, src.width, src.height, 0)).metrics[index]
    }

    /** Adds generated asset metrics/variants while retaining the base context's other fonts. */
    fun context(base: DialoGuiContext): DialoGuiContext = AssetFontContext(this, base)

    internal fun source(id: String): Source = sources[id] ?: error("Unknown asset: $id")

    internal fun variant(spec: Spec): Variant = variants.getOrPut(spec) {
        val src = source(spec.id)
        require(spec.width in 1..8192 && spec.height in 1..8192 && spec.shift in -4096..4096)
        // Preserve edges when changing cell size, matching the existing demo renderer.
        val sw = src.image.width / src.columns
        val sh = src.image.height / src.rows
        val ascent = src.ascent - spec.shift
        val paddedHeight = maxOf(spec.height, ascent)
        val atlasWidth = spec.width * src.columns
        val atlasHeight = paddedHeight * src.rows
        require(atlasWidth <= 8192 && atlasHeight <= 8192 && atlasWidth.toLong() * atlasHeight <= MAX_PIXELS) { "Generated atlas exceeds pixel limit" }
        val image = BufferedImage(atlasWidth, atlasHeight, BufferedImage.TYPE_INT_ARGB)
        val metrics = mutableListOf<UiAssetMetrics>()
        for (row in 0 until src.rows) for (col in 0 until src.columns) {
            var inkWidth = 0
            for (y in 0 until spec.height) for (x in 0 until spec.width) {
                val pixel = src.image.getRGB(col * sw + sample(x, sw, spec.width), row * sh + sample(y, sh, spec.height))
                image.setRGB(col * spec.width + x, row * paddedHeight + y, pixel)
                if (pixel ushr 24 != 0) inkWidth = maxOf(inkWidth, x + 1)
            }
            metrics += UiAssetMetrics(spec.width, spec.height, ascent, inkWidth + 1f)
        }
        val png = ByteArrayOutputStream().also { check(ImageIO.write(image, "png", it)) }.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(png).joinToString("") { "%02x".format(it) }
        val texture = "dialogui_assets:compiled/$digest.png"
        resources.putIfAbsent("assets/dialogui_assets/textures/compiled/$digest.png", png)
        val shift = if (spec.shift < 0) "up_${-spec.shift}" else "down_${spec.shift}"
        val font = Key.key(spec.id.substringBefore(':'), "dialogui/${spec.id.substringAfter(':')}/${spec.width}x${spec.height}/$shift")
        val chars = JsonArray().apply {
            repeat(src.rows) { row -> add(buildString {
                repeat(src.columns) { col -> append((0xE000 + row * src.columns + col).toChar()) }
            }) }
        }
        val provider = JsonObject().apply {
            addProperty("type", "bitmap"); addProperty("file", texture)
            addProperty("height", paddedHeight); addProperty("ascent", ascent); add("chars", chars)
        }
        val json = JsonObject().apply { add("providers", JsonArray().apply { add(provider) }) }
        resources["assets/${font.namespace()}/font/${font.value()}.json"] = json.toString().toByteArray()
        Variant(spec, font, metrics).also { fonts[font] = it }
    }

    /** Collect every compiled PNG/font entry plus the asset manifest. */
    fun collectResources(): Map<String, ByteArray> {
        val manifest = manifest()
        return linkedMapOf<String, ByteArray>().apply {
            putAll(resources)
            put("dialogui-assets-manifest.json", manifest.toString().toByteArray())
        }
    }

    /** All referenced PNG/font files plus a readable mapping. Build requested variants before export. */
    fun writeResources(zip: ZipOutputStream) {
        val manifest = manifest()
        for ((path, bytes) in resources) {
            zip.putNextEntry(ZipEntry(path).apply { time = 0 }); zip.write(bytes); zip.closeEntry()
        }
        zip.putNextEntry(ZipEntry("dialogui-assets-manifest.json").apply { time = 0 })
        zip.write(manifest.toString().toByteArray()); zip.closeEntry()
    }

    fun manifest(): JsonObject {
        // Export every registered asset even if it has not yet appeared on a screen.
        sources.values.forEach { variant(Spec(it.id, it.width, it.height, 0)) }
        val entries = JsonArray()
        variants.values.sortedBy { it.font.asString() }.forEach { v ->
            entries.add(JsonObject().apply {
                addProperty("id", v.spec.id); addProperty("kind", source(v.spec.id).kind.name)
                addProperty("font", v.font.asString()); addProperty("shift", v.spec.shift)
                add("sprites", JsonArray().apply { v.metrics.forEachIndexed { index, metric ->
                    add(JsonObject().apply {
                        addProperty("glyph", (0xE000 + index).toChar().toString())
                        addProperty("width", metric.width); addProperty("height", metric.height)
                        addProperty("ascent", metric.ascent); addProperty("advance", metric.advance)
                    })
                } })
            })
        }
        return JsonObject().apply {
            addProperty("version", 1); add("assets", entries)
            add("styles", JsonArray().apply { styles.forEach { (id, style) -> add(JsonObject().apply {
                addProperty("id", id)
                UiAssetState.entries.forEach { addProperty(it.name.lowercase(), style.asset(it)) }
            }) } })
        }
    }

    companion object {
        internal const val MAX_PIXELS = 16_777_216L
        internal const val MAX_FILE_BYTES = 16 * 1024 * 1024

        @JvmStatic
        fun fromBundle(path: Path): UiAssets = UiAssetBundle.read(path)

        @JvmStatic
        fun fromBytes(bytes: ByteArray): UiAssets = UiAssetBundle.read(bytes)

        @JvmStatic
        fun fromStream(input: InputStream): UiAssets = UiAssetBundle.read(input.use { it.readBytes() })

        @JvmStatic
        fun fromResource(owner: Class<*>, resourcePath: String): UiAssets {
            val normalized = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val stream = owner.getResourceAsStream(normalized)
                ?: error("Missing DialoGui resource: $normalized")
            return fromStream(stream)
        }

        internal fun validateId(id: String) {
            require(id.length <= 180 && Regex("[a-z0-9_-]+:[a-z0-9_/-]+").matches(id)
                && id.substringAfter(':').split('/').all { it.isNotEmpty() }) { "Invalid asset ID: $id" }
        }

        internal fun decodePng(bytes: ByteArray): BufferedImage {
            val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
            require(bytes.size in 8..MAX_FILE_BYTES && bytes.take(8).toByteArray().contentEquals(signature)) { "Expected PNG bytes" }
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                val readers = ImageIO.getImageReaders(input)
                require(readers.hasNext()) { "Invalid PNG" }
                val reader = readers.next()
                try {
                    reader.input = input
                    val w = reader.getWidth(0); val h = reader.getHeight(0)
                    require(w in 1..8192 && h in 1..8192 && w.toLong() * h <= MAX_PIXELS) { "PNG exceeds pixel limit" }
                    return reader.read(0)
                } finally { reader.dispose() }
            }
        }

        private fun sample(i: Int, source: Int, target: Int): Int {
            if (source == target) return i
            if (target < source) return if (i < target / 2) i else i + source - target
            val middle = source / 2; val added = target - source
            return when { i < middle -> i; i <= middle + added -> middle; else -> i - added }
        }
    }
}
