package io.terslenk.dialoGui.assets

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.core.VanillaDialoGuiContext
import io.terslenk.dialoGui.layout.BlobTileset
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.ShadowColor
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Public [DialoGuiContext] backed by resource-pack bitmap fonts, with automatic generation of:
 *
 * - Negative/positive space movements (`dialo_gui:space`) at half-pixel resolution
 * - Transparent bitmap line anchors (`dialo_gui:interaction_anchor`) required by `GridInteractionMode.REGIONS`
 * - Vertical shift and pixel-exact 9-slice-style tile resize variants
 *
 * Use [ResourcePackFontContext.bundled] for zero-config access to the built-in DialoGui field tilesets,
 * or pass a custom resource-pack directory via `ResourcePackFontContext(packDir)`.
 *
 * Fonts are generated lazily while dialogs are built, so build all dialog states BEFORE calling
 * [writeResources].
 */
open class ResourcePackFontContext private constructor(
    private val openResource: (String) -> InputStream?,
    private val baseFilesToInclude: Map<String, ByteArray>,
    fontFiles: List<String>
) : DialoGuiContext {

    constructor(resourcePack: Path) : this(
        openResource = { relative ->
            val root = resourcePack.normalize()
            val resolved = resourcePack.resolve(relative).normalize()
            require(resolved.startsWith(root)) { "Invalid resource path: $relative" }
            if (Files.isRegularFile(resolved)) Files.newInputStream(resolved) else null
        },
        baseFilesToInclude = emptyMap(),
        fontFiles = DEFAULT_FONT_FILES
    )

    private class SourceProvider(
        val json: JsonObject,
        val namespace: String,
        val texturePath: String,
        val rows: List<String>,
        val pixels: IntArray,
        val atlasWidth: Int,
        val atlasHeight: Int
    ) {
        val columns = rows.first().length
        val cellWidth = atlasWidth / columns
        val cellHeight = atlasHeight / rows.size
        val displayHeight = json["height"].asInt
        val ascent = json["ascent"].asInt
    }

    private data class CellSize(val width: Int?, val height: Int?)
    private data class FontSpec(val size: CellSize?, val shift: Int)
    private class Variant(val providers: JsonArray, val advances: Map<Char, Float>)

    private val sources = mutableListOf<SourceProvider>()
    private val advances = mutableMapOf<Char, Float>()
    private val extraFontAdvances = mutableMapOf<String, Map<Char, Float>>()
    private val generatedResources = linkedMapOf<String, ByteArray>()
    private val variants = mutableMapOf<FontSpec, Variant>()
    private val fontSpecs = mutableMapOf<String, FontSpec>()

    /** Built-in main panel blob tileset (`\uE000` in `dialo_gui:default`, shadow disabled). */
    val mainFieldTileset: BlobTileset by lazy { createDefaultTileset('\uE000') }

    /** Built-in inset/sub panel blob tileset (`\uE100` in `dialo_gui:default`, shadow disabled). */
    val subFieldTileset: BlobTileset by lazy { createDefaultTileset('\uE100') }

    /** Base tile ascent for the main field tileset (typically `8`). */
    val tileAscent: Int by lazy { ascentOf('\uE000') }

    init {
        for (relativeFont in fontFiles) {
            val fontStream = openResource(relativeFont)
            if (fontStream == null) {
                require(!relativeFont.endsWith("default.json")) { "Missing base DialoGui font ($relativeFont)" }
                continue
            }
            val fontText = fontStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val font = JsonParser.parseString(fontText).asJsonObject
            for (entry in font.getAsJsonArray("providers")) {
                val json = entry.asJsonObject
                require(json["type"].asString == "bitmap") { "DialoGui fonts must contain bitmap providers only" }
                val file = json["file"].asString
                val namespace = file.substringBefore(':', "minecraft")
                val path = file.substringAfter(':')
                val textureResource = "assets/$namespace/textures/$path"
                val image = openResource(textureResource)?.use(::readMinecraftTexture)
                    ?: error("Could not read texture $file")
                val rows = json.getAsJsonArray("chars").map { it.asString }
                sources += SourceProvider(
                    json, namespace, path, rows,
                    image.getRGB(0, 0, image.width, image.height, null, 0, image.width),
                    image.width, image.height
                )
            }
        }
        fontSpecs["dialo_gui:editor_brushes"] = FontSpec(null, 0)

        for (p in sources) {
            collectAdvances(
                p.rows, p.pixels, p.atlasWidth, p.cellWidth, p.cellHeight,
                p.displayHeight.toFloat() / p.cellHeight, advances
            )
        }

        val spaces = JsonObject()
        for (bit in 0..11) {
            val width = (1 shl bit) / 2f
            spaces.addProperty((POSITIVE_SPACE + bit).toChar().toString(), width)
            spaces.addProperty((NEGATIVE_SPACE + bit).toChar().toString(), -width)
            advances[(POSITIVE_SPACE + bit).toChar()] = width
            advances[(NEGATIVE_SPACE + bit).toChar()] = -width
        }
        addFont("space", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "space")
                add("advances", spaces)
            })
        })
    }

    /** Register custom font metrics (for example bundled editor label fonts). */
    fun registerFontMetrics(font: Key, glyphAdvances: Map<Char, Float>) {
        extraFontAdvances[font.asString()] = glyphAdvances.toMap()
    }

    override fun measureWidth(component: Component, lang: String): Float = measure(component, null)

    override fun interactionLineAnchor(): Component {
        val path = "assets/dialo_gui/textures/interaction_anchor.png"
        if (path !in generatedResources) {
            val image = BufferedImage(1, 9, BufferedImage.TYPE_INT_ARGB)
            generatedResources[path] = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
            addFont("interaction_anchor", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("type", "bitmap")
                    addProperty("file", "dialo_gui:interaction_anchor.png")
                    addProperty("height", 9)
                    addProperty("ascent", 7)
                    add("chars", JsonArray().apply { add("\uE000") })
                })
            })
        }
        return Component.text("\uE000").font(Key.key("dialo_gui:interaction_anchor"))
            .shadowColor(ShadowColor.none())
    }

    override fun move(pixels: Float): Component {
        require(pixels.isFinite() && abs(pixels) <= 2047.5f && pixels * 2 == (pixels * 2).roundToInt().toFloat()) {
            "Font movements must be half-pixel multiples within +/-2047.5 pixels"
        }
        val units = (abs(pixels) * 2).roundToInt()
        val start = if (pixels < 0) NEGATIVE_SPACE else POSITIVE_SPACE
        val text = buildString {
            for (bit in 11 downTo 0) if (units and (1 shl bit) != 0) append((start + bit).toChar())
        }
        return Component.text(text).font(Key.key("dialo_gui:space"))
    }

    override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float): Component {
        require(width == null || width > 0) { "Tile width must be positive" }
        require(height == null || height > 0) { "Tile height must be positive" }
        require(offsetY.isFinite()) { "Tile offset must be finite" }
        return restyle(component, width, height, round(offsetY).toInt(), null)
    }

    override fun shiftVertically(component: Component, pixels: Int): Component =
        restyle(component, null, null, pixels, null)

    /** Snapshot of every base + generated resource-pack file owned by this context. */
    fun collectResources(): Map<String, ByteArray> = linkedMapOf<String, ByteArray>().apply {
        putAll(baseFilesToInclude)
        putAll(generatedResources)
    }

    /** Write all base (when bundled) and generated font/texture resources into [zip]. */
    fun writeResources(zip: ZipOutputStream) {
        for ((path, bytes) in collectResources()) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(bytes)
            zip.closeEntry()
        }
    }

    fun ascentOf(char: Char): Int =
        (sources.firstOrNull { p -> p.rows.any { char in it } }
            ?: error("No provider for U+${char.code.toString(16)}")).ascent

    private fun createDefaultTileset(start: Char): BlobTileset = BlobTileset(
        BlobTileset.fromUnicodeBlock(start, Key.key(NATIVE_FONT)).tiles
            .map { it.shadowColor(ShadowColor.none()) }
            .toTypedArray()
    )

    private fun measure(node: Component, inherited: Key?): Float {
        val font = node.font() ?: inherited
        val fontId = font?.asString()
        val table = when {
            fontId == "dialo_gui:interaction_anchor" -> mapOf('\uE000' to 1f)
            fontId != null && fontId in extraFontAdvances -> extraFontAdvances.getValue(fontId)
            fontId != null && fontId in fontSpecs -> variant(fontSpecs.getValue(fontId)).advances
            else -> null
        }
        val own = if (node is TextComponent) {
            if (fontId != null && fontId !in fontSpecs && fontId != NATIVE_FONT && fontId != "dialo_gui:space" && table == null) {
                VanillaDialoGuiContext.measureString(node.content())
            } else {
                node.content().sumOf { char ->
                    (table?.get(char) ?: advances[char]
                    ?: if (fontId == null && char.code in 0x20..0x7E) VanillaDialoGuiContext.measureString(char.toString())
                    else error("No font metric for U+${char.code.toString(16)}")).toDouble()
                }.toFloat()
            }
        } else 0f
        return own + node.children().sumOf { measure(it, font).toDouble() }.toFloat()
    }

    private fun specOf(font: Key?): FontSpec? = when {
        font == null || font.asString() == NATIVE_FONT -> FontSpec(null, 0)
        else -> fontSpecs[font.asString()]
    }

    private fun restyle(node: Component, width: Int?, height: Int?, shift: Int, inherited: Key?): Component {
        val font = node.font() ?: inherited
        val children = node.children().map { restyle(it, width, height, shift, font) }
        val spec = specOf(font)
        val result = if (spec == null) node else {
            val size = if (width == null && height == null) spec.size
            else normalize(CellSize(width ?: spec.size?.width, height ?: spec.size?.height))
            node.font(ensureFont(FontSpec(size, spec.shift + shift)))
        }
        return result.children(children)
    }

    private fun normalize(size: CellSize): CellSize? {
        val identical = sources.all { p ->
            p.displayHeight == p.cellHeight &&
                (size.width == null || size.width == p.cellWidth) &&
                (size.height == null || size.height == p.cellHeight)
        }
        return if (identical) null else size
    }

    private fun fontName(spec: FontSpec): String {
        val sizePart = spec.size?.let { "size_${it.width ?: "auto"}x${it.height ?: "auto"}/" } ?: ""
        return "${sizePart}shift/${shiftName(spec.shift)}"
    }

    private fun shiftName(offset: Int) = if (offset < 0) "up_${-offset}" else "down_$offset"

    private fun ensureFont(spec: FontSpec): Key {
        require(spec.shift >= MIN_SHIFT) { "Vertical offsets must be at least $MIN_SHIFT" }
        val name = fontName(spec)
        val key = Key.key("dialo_gui", name)
        if (key.asString() !in fontSpecs) {
            val providers = variant(spec).providers.deepCopy()
            for (entry in providers) {
                val provider = entry.asJsonObject
                val ascent = provider["ascent"].asInt - spec.shift
                require(ascent <= provider["height"].asInt) { "Vertical shift ${spec.shift} is out of range for font $name" }
                provider.addProperty("ascent", ascent)
            }
            addFont(name, providers)
            fontSpecs[key.asString()] = spec
        }
        return key
    }

    private fun variant(spec: FontSpec): Variant = variants.getOrPut(spec) { buildVariant(spec) }

    private fun buildVariant(spec: FontSpec): Variant {
        val size = spec.size
        val providers = JsonArray()
        val variantAdvances = mutableMapOf<Char, Float>()
        for (p in sources) {
            val cellWidth = if (size == null) p.cellWidth else size.width ?: p.cellWidth
            val cellHeight = if (size == null) p.cellHeight else size.height ?: p.cellHeight
            val pixels = if (cellWidth == p.cellWidth && cellHeight == p.cellHeight) p.pixels
            else resizeAtlas(p, cellWidth, cellHeight)
            val atlasWidth = p.columns * cellWidth
            val displayHeight = if (size == null) p.displayHeight else cellHeight
            collectAdvances(
                p.rows, pixels, atlasWidth, cellWidth, cellHeight,
                displayHeight.toFloat() / cellHeight, variantAdvances
            )

            val pad = maxOf(1, ceil((p.ascent - spec.shift).toDouble() / displayHeight).toInt())
            val padded = BufferedImage(atlasWidth, p.rows.size * cellHeight * pad, BufferedImage.TYPE_INT_ARGB)
            for (y in p.rows.indices) {
                padded.setRGB(0, y * cellHeight * pad, atlasWidth, cellHeight, pixels, y * cellHeight * atlasWidth, atlasWidth)
            }
            val paddingPath = if (pad == 1) "" else "pad_$pad/"
            val textureName = if (size == null) "generated/$paddingPath${p.texturePath}"
            else "generated/size_${cellWidth}x${cellHeight}/$paddingPath${p.texturePath}"
            generatedResources.getOrPut("assets/${p.namespace}/textures/$textureName") {
                ByteArrayOutputStream().also { ImageIO.write(padded, "png", it) }.toByteArray()
            }
            providers.add(p.json.deepCopy().apply {
                addProperty("file", "${p.namespace}:$textureName")
                addProperty("height", displayHeight * pad)
            })
        }
        return Variant(providers, variantAdvances)
    }

    private fun resizeAtlas(p: SourceProvider, targetWidth: Int, targetHeight: Int): IntArray {
        val outWidth = p.columns * targetWidth
        val out = IntArray(outWidth * p.rows.size * targetHeight)
        val mapX = IntArray(targetWidth) { sourceIndex(it, p.cellWidth, targetWidth) }
        val mapY = IntArray(targetHeight) { sourceIndex(it, p.cellHeight, targetHeight) }
        for (cy in p.rows.indices) for (cx in 0 until p.columns) {
            for (y in 0 until targetHeight) for (x in 0 until targetWidth) {
                out[(cy * targetHeight + y) * outWidth + cx * targetWidth + x] =
                    p.pixels[(cy * p.cellHeight + mapY[y]) * p.atlasWidth + cx * p.cellWidth + mapX[x]]
            }
        }
        return out
    }

    private fun sourceIndex(i: Int, cell: Int, target: Int): Int {
        if (target == cell) return i
        if (target < cell) {
            val dropped = cell - target
            return if (i < target / 2) i else i + dropped
        }
        val added = target - cell
        val middle = cell / 2
        return when {
            i < middle -> i
            i <= middle + added -> middle
            else -> i - added
        }
    }

    private fun collectAdvances(
        rows: List<String>, pixels: IntArray, atlasWidth: Int,
        cellWidth: Int, cellHeight: Int, scale: Float, into: MutableMap<Char, Float>
    ) {
        for ((y, row) in rows.withIndex()) {
            for ((x, char) in row.withIndex()) {
                var inkWidth = 0
                for (px in 0 until cellWidth) {
                    val column = x * cellWidth + px
                    if ((0 until cellHeight).any { py -> pixels[(y * cellHeight + py) * atlasWidth + column] ushr 24 != 0 }) {
                        inkWidth = px + 1
                    }
                }
                into[char] = (inkWidth * scale).roundToInt() + 1f
            }
        }
    }

    private fun addFont(name: String, providers: JsonArray) {
        generatedResources["assets/dialo_gui/font/$name.json"] = JsonObject().apply {
            add("providers", providers)
        }.toString().toByteArray(Charsets.UTF_8)
    }

    companion object {
        private const val NATIVE_FONT = "dialo_gui:default"
        private const val POSITIVE_SPACE = 0xF000
        private const val NEGATIVE_SPACE = 0xF020
        private const val MIN_SHIFT = -64
        private const val BUNDLED_ROOT = "dialo_gui/demo-pack"

        private val DEFAULT_FONT_FILES = listOf(
            "assets/dialo_gui/font/default.json",
            "assets/dialo_gui/font/inventory.json",
            "assets/dialo_gui/font/editor_brushes.json"
        )

        private val BUNDLED_BASE_FILES = listOf(
            "assets/dialo_gui/font/default.json",
            "assets/dialo_gui/textures/main_field_tileset.png",
            "assets/dialo_gui/textures/sub_field_tileset.png"
        )

        /**
         * Creates a zero-config font context using DialoGui's bundled main/sub field tilesets,
         * negative-space font, and region interaction anchor.
         */
        @JvmStatic
        fun bundled(): ResourcePackFontContext {
            val loader = ResourcePackFontContext::class.java.classLoader
            val baseFiles = linkedMapOf<String, ByteArray>()
            for (relative in BUNDLED_BASE_FILES) {
                val stream = loader.getResourceAsStream("$BUNDLED_ROOT/$relative")
                    ?: error("Missing bundled DialoGui resource: $relative")
                baseFiles[relative] = stream.use { it.readBytes() }
            }
            return ResourcePackFontContext(
                openResource = { relative -> baseFiles[relative]?.let(::ByteArrayInputStream) },
                baseFilesToInclude = baseFiles,
                fontFiles = listOf("assets/dialo_gui/font/default.json")
            )
        }
    }
}
