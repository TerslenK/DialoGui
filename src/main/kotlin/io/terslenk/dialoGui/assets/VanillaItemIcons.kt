package io.terslenk.dialoGui.assets

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * Item icons as glyphs of a generated bitmap font.
 *
 * Prefer supplied images, then bundled native snapshots for unchanged vanilla item models.
 * Explicitly mapped prepared glyphs and exact flat textures precede [ItemModelRenderer],
 * which resolves active resource packs above vanilla assets. Images are normalized and
 * packed into atlas PNGs by [writeResources]. Use [bundled] for the default offline setup.
 *
 * Items the renderer can't draw (builtin/entity models like chests or heads) fall back to a flat vanilla
 * texture guess, then to [fallbackSprite]; those flat icons reference vanilla textures in place.
 *
 * Construct BEFORE the resource pack zip is written, then call [writeResources].
 *
 * @param renderResolution pixels per GUI pixel. 4 stays crisp up to GUI scale 4; 2 halves the pack size.
 *   For 4K / GUI scale 5+ use 6 or 8 (bigger pack).
 * @param renderAntialias supersampling factor for smooth silhouette edges (1 = off, 2 is a good default).
 */
class VanillaItemIcons(
    clientJar: File,
    itemIds: Collection<String>,
    private val baseAscent: Int,
    private val shift: Int,
    private val fallbackSprite: String = "item/barrier",
    renderResolution: Int = 4,
    renderAntialias: Int = 2,
    resourcePacks: List<File> = emptyList(),
    itemModels: Map<String, String> = emptyMap(),
    preparedIcons: Map<String, PreparedIcon> = emptyMap(),
    minecraftVersion: String? = null,
    imageSource: ItemImageSource? = null,
    includeItems: Set<String>? = null
) : IconProvider {

    private class Glyph(val char: Char, val advance: Float)

    val fontKey: Key = Key.key("dialo_gui", "icons/shift_$shift")

    /** How many of the given items got an icon (fallback icons included). */
    val iconCount: Int get() = byItem.size

    private val providers = JsonArray()
    private val additionalShifts = linkedSetOf<Int>()
    private val bySprite = HashMap<String, Glyph?>()
    private val byItem = HashMap<String, Glyph>()
    private val advances = HashMap<Char, Float>()
    private var nextChar = 0xE000

    // Rendered icons waiting to be packed, and the atlas PNGs produced from them.
    private val renderedIcons = mutableListOf<Pair<Char, BufferedImage>>()
    private val atlases = mutableListOf<Pair<String, ByteArray>>()
    private val atlasPrefix = "icons/models_shift_$shift"
    private val failures = mutableListOf<String>()

    /** Items rasterized from models, excluding prepared PNGs and directly reused textures. */
    var renderedCount: Int = 0
        private set
    var preparedCount: Int = 0
        private set
    var textureCount: Int = 0
        private set
    var nativeCount: Int = 0
        private set
    var suppliedCount: Int = 0
        private set
    /** True when this instance was restored directly from a persistent disk cache. */
    var fromCache: Boolean = false
        private set
    private val iconSize = 16 * renderResolution

    /** Diagnostics for invalid prepared images and items the model renderer could not draw. */
    val failureReport: List<String> get() = failures

    /** Number of generated atlas PNGs. */
    val atlasCount: Int get() = atlases.size

    private constructor(
        baseAscent: Int,
        shift: Int,
        fallbackSprite: String,
        cachedProviders: JsonArray,
        cachedByItem: Map<String, Glyph>,
        cachedAdvances: Map<Char, Float>,
        cachedAtlases: List<Pair<String, ByteArray>>,
        cachedFailures: List<String>,
        stats: IntArray
    ) : this(
        clientJar = File(""),
        itemIds = emptyList(),
        baseAscent = baseAscent,
        shift = shift,
        fallbackSprite = fallbackSprite,
        includeItems = emptySet()
    ) {
        providers.addAll(cachedProviders)
        byItem.putAll(cachedByItem)
        advances.putAll(cachedAdvances)
        atlases.addAll(cachedAtlases)
        failures.addAll(cachedFailures)
        renderedCount = stats[0]
        preparedCount = stats[1]
        textureCount = stats[2]
        nativeCount = stats[3]
        suppliedCount = stats[4]
        fromCache = true
    }

    init {
        val effectiveItemIds = if (includeItems != null) itemIds.filter { it in includeItems } else itemIds
        if (effectiveItemIds.isNotEmpty() || clientJar.path.isNotEmpty()) {
        val ascent = baseAscent - shift
        ZipFile(clientJar).use { zip ->
            val packs = ArrayList<ZipFile>()
            try {
                resourcePacks.filter { it.isFile }.forEach { packs += ZipFile(it) }
                val renderer = ItemModelRenderer(zip, renderResolution, renderAntialias, packs)
                val prepared = PreparedIcons(PackAssets(listOf(zip) + packs))
                val nativeImages = minecraftVersion?.let(BundledItemAssets::images)
                // Special renderers and atlas/shader changes can affect assets outside model JSON.
                // Conservatively fall back if a pack changes those global inputs.
                val globalOverrides = packs.any { pack -> pack.entries().asSequence().any { entry ->
                    entry.name.startsWith("assets/minecraft/atlases/") ||
                        entry.name.startsWith("assets/minecraft/shaders/") ||
                        entry.name.startsWith("assets/minecraft/textures/entity/") ||
                        entry.name.startsWith("assets/minecraft/textures/colormap/")
                } }

                fun glyph(sprite: String): Glyph? {
                    if (bySprite.containsKey(sprite)) return bySprite[sprite]
                    return load(zip, sprite, ascent).also { bySprite[sprite] = it }
                }

                val fallback = glyph(fallbackSprite)
                for (id in effectiveItemIds) {
                    val name = id.substringAfter(':')
                    val model = itemModels[id] ?: id
                    val supplied = try {
                        imageSource?.image(id, model)?.let(::addImage)?.also { suppliedCount++ }
                    } catch (e: Exception) {
                        failures += "$id: supplied image unavailable (${e.message}); using built-in icons"
                        null
                    }
                    val native = if (supplied == null && nativeImages != null && !globalOverrides &&
                        !renderer.hasPackOverrides(model)) {
                        nativeImages.image(id, model)?.let(::addImage)?.also { nativeCount++ }
                    } else null
                    val reference = preparedIcons[id]
                    val preview = if (supplied == null && native == null && reference != null && model == id) try {
                        if (!id.startsWith("minecraft:") || !renderer.hasPackOverrides(model)) {
                            prepared.image(reference)?.let(::addImage)?.also { preparedCount++ }
                        } else null
                    } catch (e: Exception) {
                        failures += "$id: prepared icon unavailable (${e.message}); trying item model"
                        null
                    } else null
                    val flat = if (supplied == null && native == null && preview == null) runCatching { renderer.flatIcon(model)?.let(::addImage) }
                        .getOrNull()?.also { textureCount++ } else null
                    val found = supplied ?: native ?: preview ?: flat ?: rendered(renderer, model)
                        ?: (if (id.startsWith("minecraft:")) (itemSprites(name) + blockSprites(name)).firstNotNullOfOrNull { glyph(it) } else null)
                        ?: fallback
                        ?: continue
                    byItem[id] = found
                }
            } finally {
                packs.asReversed().forEach { it.close() }
            }
        }
        packAtlases(ascent)
        }
    }

    override fun icon(id: String): Component? = byItem[id]?.let {
        Component.text(it.char.toString())
            .font(fontKey)
            .color(TextColor.color(0xffffff))
            .shadowColor(ShadowColor.none())
    }

    override fun advance(icon: Component): Float =
        (icon as? TextComponent)?.content()?.firstOrNull()?.let { advances[it] } ?: 17f

    /**
     * Render the same icon atlas at another vertical offset, without rendering models again.
     * Register shifts while building dialog resources, BEFORE [writeResources] is called.
     * Every alias has exactly the same glyphs/advances; only bitmap ascent changes.
     */
    fun forShift(targetShift: Int): IconProvider {
        require(targetShift in -1024..1024) { "Item icon shift is out of range: $targetShift" }
        require(providers.all { baseAscent - targetShift <= it.asJsonObject["height"].asInt }) {
            "Item icon translation would exceed the bitmap font ascent"
        }
        if (targetShift == shift) return this
        additionalShifts += targetShift
        val shiftedKey = Key.key("dialo_gui", "icons/shift_$targetShift")
        return object : IconProvider {
            override fun icon(id: String): Component? = byItem[id]?.let {
                Component.text(it.char.toString()).font(shiftedKey)
                    .color(TextColor.color(0xffffff)).shadowColor(ShadowColor.none())
            }
            override fun advance(icon: Component): Float = this@VanillaItemIcons.advance(icon)
            override fun translate(icon: Component, pixels: Int): Component = this@VanillaItemIcons.translate(icon, pixels)
        }
    }

    override fun translate(icon: Component, pixels: Int): Component {
        val key = icon.font()
        val oldShift = when {
            key == fontKey -> shift
            key?.namespace() == "dialo_gui" && key.value().startsWith("icons/shift_") -> key.value().removePrefix("icons/shift_").toInt()
            else -> error("Not an icon font owned by this provider: $key")
        }
        val target = Math.addExact(oldShift, pixels)
        forShift(target) // Register the font before pack export.
        return icon.font(if (target == shift) fontKey else Key.key("dialo_gui", "icons/shift_$target"))
    }

    fun writeResources(zip: ZipOutputStream) {
        zip.putNextEntry(ZipEntry("assets/${fontKey.namespace()}/font/${fontKey.value()}.json"))
        zip.write(JsonObject().apply { add("providers", providers) }.toString().toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        // Alternate vertical positions reuse the same atlas PNGs and glyph codepoints.
        // This is necessary for an inventory with armor (y % 18 = 8), storage
        // (y % 18 = 10), hotbar (y % 18 = 12), and JEI (y % 18 = 6).
        for (extraShift in additionalShifts) {
            val font = Key.key("dialo_gui", "icons/shift_$extraShift")
            val shiftedProviders = providers.deepCopy().asJsonArray
            shiftedProviders.forEach { it.asJsonObject.addProperty("ascent", baseAscent - extraShift) }
            zip.putNextEntry(ZipEntry("assets/${font.namespace()}/font/${font.value()}.json"))
            zip.write(JsonObject().apply { add("providers", shiftedProviders) }.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        for ((path, bytes) in atlases) {
            zip.putNextEntry(ZipEntry("assets/dialo_gui/textures/$path"))
            zip.write(bytes)
            zip.closeEntry()
        }
    }

    // ------------------------------------------------------------------------------------
    // Rendered icons

    private fun rendered(renderer: ItemModelRenderer, name: String): Glyph? {
        val image = try {
            renderer.render(name)
        } catch (e: Exception) {
            failures += "$name: ${e.javaClass.simpleName}: ${e.message}"
            return null
        }
        if (image == null) {
            failures += "$name: ${renderer.lastFailure ?: "unknown"}"
            return null
        }
        return addImage(image)?.also { renderedCount++ }
    }

    /** Atlas cells share a square size; retain the source aspect ratio and transparent padding. */
    private fun addImage(source: BufferedImage): Glyph? {
        // Keep native square multiples of 16px (e.g. 16x16 flat sprites from Tessera) without upscaling;
        // Minecraft bitmap fonts always draw glyphs at height=16 GUI px regardless of texture resolution.
        val keepNative = source.width == source.height && source.width in 16..iconSize && source.width % 16 == 0
        val image = if (keepNative) source else {
            val scale = minOf(iconSize.toDouble() / source.width, iconSize.toDouble() / source.height)
            val width = maxOf(1, (source.width * scale).roundToInt())
            val height = maxOf(1, (source.height * scale).roundToInt())
            BufferedImage(iconSize, iconSize, BufferedImage.TYPE_INT_ARGB).also { target ->
                val graphics = target.createGraphics()
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        if (scale >= 1) RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR else RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                    graphics.drawImage(source, (iconSize - width) / 2, (iconSize - height) / 2, width, height, null)
                } finally {
                    graphics.dispose()
                }
            }
        }

        var ink = 0 // rightmost opaque column + 1, in image pixels
        for (x in 0 until image.width) {
            for (y in 0 until image.height) {
                if (image.getRGB(x, y) ushr 24 != 0) {
                    ink = x + 1
                    break
                }
            }
        }
        if (ink == 0) return null

        val char = (nextChar++).toChar()
        renderedIcons += char to image
        // Vanilla advance = ink width in GUI px + 1 (the glyph is drawn 16 GUI px tall, whatever its pixel size).
        val advance = (ink * 16f / image.height).roundToInt() + 1f
        return Glyph(char, advance).also { advances[char] = it.advance }
    }

    /** Packs rendered icons into size-bucketed atlases of up to 16 x 16 icons and registers each as a bitmap provider. */
    private fun packAtlases(ascent: Int) {
        if (renderedIcons.isEmpty()) return
        val columns = 16
        var atlasIndex = 0

        for ((cell, bucket) in renderedIcons.groupBy { it.second.width }) {
            for (chunk in bucket.chunked(columns * columns)) {
                val rows = (chunk.size + columns - 1) / columns
                val atlas = BufferedImage(columns * cell, rows * cell, BufferedImage.TYPE_INT_ARGB)
                chunk.forEachIndexed { i, (_, img) ->
                    val pixels = img.getRGB(0, 0, cell, cell, null, 0, cell)
                    atlas.setRGB((i % columns) * cell, (i / columns) * cell, cell, cell, pixels, 0, cell)
                }

                val path = "${atlasPrefix}_${atlasIndex++}.png"
                atlases += path to ByteArrayOutputStream().also { ImageIO.write(atlas, "png", it) }.toByteArray()

                val chars = JsonArray()
                for (r in 0 until rows) {
                    chars.add(buildString {
                        for (c in 0 until columns) append(chunk.getOrNull(r * columns + c)?.first ?: '\u0000')
                    })
                }
                providers.add(JsonObject().apply {
                    addProperty("type", "bitmap")
                    addProperty("file", "dialo_gui:$path")
                    addProperty("ascent", ascent)
                    addProperty("height", 16)
                    add("chars", chars)
                })
            }
        }
    }

    // ------------------------------------------------------------------------------------
    // Flat vanilla textures (fallback)

    private fun load(zip: ZipFile, sprite: String, ascent: Int): Glyph? {
        val entry = zip.getEntry("assets/minecraft/textures/$sprite.png") ?: return null
        val image = zip.getInputStream(entry).use { ImageIO.read(it) } ?: return null
        if (image.width != 16 || image.height != 16) return null // animated strips / non-vanilla sizes

        var ink = 0
        for (x in 0 until 16) {
            for (y in 0 until 16) {
                if (image.getRGB(x, y) ushr 24 != 0) {
                    ink = x + 1
                    break
                }
            }
        }
        if (ink == 0) return null

        val char = (nextChar++).toChar()
        providers.add(JsonObject().apply {
            addProperty("type", "bitmap")
            addProperty("file", "minecraft:$sprite.png")
            addProperty("ascent", ascent)
            addProperty("height", 16)
            add("chars", JsonArray().apply { add(char.toString()) })
        })
        val glyph = Glyph(char, ink + 1f)
        advances[char] = glyph.advance
        return glyph
    }

    // Exact names only. The old "stairs -> planks" guesses reused unrelated textures (e.g. bamboo_stairs showed
    // the bamboo stick item), which is what made so many icons look duplicated.
    private fun itemSprites(name: String): List<String> = listOf("item/$name")

    private fun blockSprites(name: String): List<String> =
        listOf("block/$name", "block/${name}_front", "block/${name}_side", "block/${name}_top")

    companion object {
        private const val CACHE_FORMAT_VERSION = 1

        /**
         * Computes a deterministic SHA-256 key for disk caching baked icon atlases.
         * Changes to Minecraft version, renderer, requested items, item models, shifts, or any
         * extra resource pack (zip or directory) automatically invalidate the cached entry.
         */
        fun computeCacheKey(
            minecraftVersion: String?,
            baseAssets: File?,
            itemIds: Collection<String>,
            baseAscent: Int,
            shift: Int,
            fallbackSprite: String = "item/barrier",
            renderResolution: Int = 4,
            renderAntialias: Int = 2,
            resourcePacks: List<File> = emptyList(),
            itemModels: Map<String, String> = emptyMap(),
            rendererTag: String = "builtin",
            includeItems: Set<String>? = null
        ): String {
            val md = MessageDigest.getInstance("SHA-256")
            fun update(s: String) {
                md.update(s.toByteArray(Charsets.UTF_8))
                md.update(0)
            }
            update("v=$CACHE_FORMAT_VERSION")
            update("mc=${minecraftVersion ?: ""}")
            if (baseAssets != null && baseAssets.exists()) {
                update("base=${baseAssets.name}:${baseAssets.length()}:${baseAssets.lastModified()}")
            }
            update("renderer=$rendererTag")
            update("metrics=$baseAscent:$shift:$fallbackSprite:$renderResolution:$renderAntialias")
            val effectiveIds = if (includeItems != null) itemIds.filter { it in includeItems } else itemIds
            update("count=${effectiveIds.size}")
            for (id in effectiveIds) {
                update("$id=${itemModels[id] ?: id}")
            }
            for (pack in resourcePacks) {
                update("pack=${pack.absoluteFile.normalize().path}")
                if (pack.isFile) {
                    update("f:${pack.length()}:${pack.lastModified()}")
                } else if (pack.isDirectory) {
                    val root = pack.toPath()
                    Files.walk(root).use { stream ->
                        stream.filter { Files.isRegularFile(it) }
                            .sorted()
                            .forEach { file ->
                                update("d:${root.relativize(file)}:${Files.size(file)}:${Files.getLastModifiedTime(file).toMillis()}")
                            }
                    }
                }
            }
            return HexFormat.of().formatHex(md.digest()).take(24)
        }

        /**
         * Loads a previously baked [VanillaItemIcons] from [cacheDirectory] for [cacheKey], or
         * invokes [build] and atomically saves the baked atlases + glyph table for fast restarts.
         */
        fun cached(
            cacheDirectory: Path,
            cacheKey: String,
            build: () -> VanillaItemIcons
        ): VanillaItemIcons {
            require(cacheKey.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid icon cache key: $cacheKey" }
            Files.createDirectories(cacheDirectory)
            val target = cacheDirectory.resolve("icons-$cacheKey.zip")
            if (Files.isRegularFile(target)) {
                runCatching { readCacheZip(target) }.getOrNull()?.let { return it }
                runCatching { Files.deleteIfExists(target) }
            }
            val built = build()
            runCatching { writeCacheZip(target, built) }
            return built
        }

        private fun writeCacheZip(target: Path, icons: VanillaItemIcons) {
            val manifest = JsonObject().apply {
                addProperty("version", CACHE_FORMAT_VERSION)
                addProperty("baseAscent", icons.baseAscent)
                addProperty("shift", icons.shift)
                addProperty("fallbackSprite", icons.fallbackSprite)
                add("providers", icons.providers)
                add("byItem", JsonObject().apply {
                    for ((id, glyph) in icons.byItem) {
                        add(id, JsonObject().apply {
                            addProperty("char", glyph.char.code)
                            addProperty("advance", glyph.advance)
                        })
                    }
                })
                add("atlases", JsonArray().apply { icons.atlases.forEach { add(it.first) } })
                add("failures", JsonArray().apply { icons.failures.forEach { add(it) } })
                add("stats", JsonArray().apply {
                    add(icons.renderedCount)
                    add(icons.preparedCount)
                    add(icons.textureCount)
                    add(icons.nativeCount)
                    add(icons.suppliedCount)
                })
            }
            val tmp = Files.createTempFile(target.parent, "icons-cache-", ".tmp")
            try {
                ZipOutputStream(Files.newOutputStream(tmp)).use { zos ->
                    zos.putNextEntry(ZipEntry("manifest.json"))
                    zos.write(manifest.toString().toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                    for ((path, bytes) in icons.atlases) {
                        zos.putNextEntry(ZipEntry("atlases/$path"))
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                }
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(tmp)
            }
        }

        private fun readCacheZip(file: Path): VanillaItemIcons = ZipFile(file.toFile()).use { zip ->
            val entry = requireNotNull(zip.getEntry("manifest.json")) { "Missing manifest.json" }
            val root = zip.getInputStream(entry).bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
            require(root["version"].asInt == CACHE_FORMAT_VERSION) { "Unsupported cache format" }
            val baseAscent = root["baseAscent"].asInt
            val shift = root["shift"].asInt
            val fallbackSprite = root["fallbackSprite"].asString
            val providers = root.getAsJsonArray("providers")
            val byItem = HashMap<String, Glyph>()
            val advances = HashMap<Char, Float>()
            for ((id, raw) in root.getAsJsonObject("byItem").entrySet()) {
                val obj = raw.asJsonObject
                val ch = obj["char"].asInt.toChar()
                val adv = obj["advance"].asFloat
                byItem[id] = Glyph(ch, adv)
                advances[ch] = adv
            }
            val atlases = root.getAsJsonArray("atlases").map { elem ->
                val path = elem.asString
                val atlasEntry = requireNotNull(zip.getEntry("atlases/$path")) { "Missing cached atlas: $path" }
                path to zip.getInputStream(atlasEntry).use { it.readAllBytes() }
            }
            val failures = root.getAsJsonArray("failures").map { it.asString }
            val statsArr = root.getAsJsonArray("stats")
            val stats = IntArray(5) { i -> statsArr[i].asInt }
            VanillaItemIcons(baseAscent, shift, fallbackSprite, providers, byItem, advances, atlases, failures, stats)
        }

        /**
         * Default library path: native vanilla snapshots plus an in-process custom model renderer.
         * No downloads or external programs. Only [cacheDirectory] is written, with bundled model data.
         * Images represent default item states; [imageSource] can supply state-specific/custom previews.
         */
        fun bundled(
            minecraftVersion: String,
            cacheDirectory: Path,
            itemIds: Collection<String>,
            baseAscent: Int,
            shift: Int,
            resourcePacks: List<File> = emptyList(),
            itemModels: Map<String, String> = emptyMap(),
            imageSource: ItemImageSource? = null,
            renderResolution: Int = 4,
            renderAntialias: Int = 2,
            includeItems: Set<String>? = null,
            diskCache: Path? = null,
            rendererTag: String = if (imageSource != null) "custom" else "builtin"
        ): VanillaItemIcons {
            val baseAssets = BundledItemAssets.modelAssets(minecraftVersion, cacheDirectory).toFile()
            val build = {
                VanillaItemIcons(
                    baseAssets, itemIds, baseAscent, shift,
                    renderResolution = renderResolution, renderAntialias = renderAntialias,
                    resourcePacks = resourcePacks, itemModels = itemModels,
                    minecraftVersion = minecraftVersion, imageSource = imageSource,
                    includeItems = includeItems
                )
            }
            if (diskCache == null) return build()
            val key = computeCacheKey(
                minecraftVersion, baseAssets, itemIds, baseAscent, shift,
                renderResolution = renderResolution, renderAntialias = renderAntialias,
                resourcePacks = resourcePacks, itemModels = itemModels,
                rendererTag = rendererTag, includeItems = includeItems
            )
            return cached(diskCache, key, build)
        }

        /**
         * Renders item icons via [TesseraItemRenderer] (with native resolution for 2D items and
         * custom [resourcePacks] overlays) and optionally caches baked atlases on disk in [diskCache].
         * On a disk cache hit, Tessera is never invoked.
         */
        fun bundledWithTessera(
            minecraftVersion: String,
            cacheDirectory: Path,
            itemIds: Collection<String>,
            baseAscent: Int,
            shift: Int,
            resourcePacks: List<File> = emptyList(),
            itemModels: Map<String, String> = emptyMap(),
            size: Int = 64,
            nativeResolution: Boolean = true,
            includeItems: Set<String>? = null,
            diskCache: Path? = null
        ): VanillaItemIcons {
            val baseAssets = BundledItemAssets.modelAssets(minecraftVersion, cacheDirectory).toFile()
            val effectiveIds = if (includeItems != null) itemIds.filter { it in includeItems } else itemIds
            val renderResolution = maxOf(1, size / 16)
            val build = {
                val tessera = TesseraItemRenderer.renderBatch(
                    baseAssets = baseAssets,
                    itemIds = effectiveIds,
                    itemModels = itemModels,
                    resourcePacks = resourcePacks,
                    size = size,
                    nativeResolution = nativeResolution
                )
                VanillaItemIcons(
                    baseAssets, effectiveIds, baseAscent, shift,
                    renderResolution = renderResolution,
                    resourcePacks = resourcePacks, itemModels = itemModels,
                    minecraftVersion = minecraftVersion, imageSource = tessera
                )
            }
            if (diskCache == null) return build()
            val key = computeCacheKey(
                minecraftVersion, baseAssets, effectiveIds, baseAscent, shift,
                renderResolution = renderResolution,
                resourcePacks = resourcePacks, itemModels = itemModels,
                rendererTag = "tessera:$size:native=$nativeResolution"
            )
            return cached(diskCache, key, build)
        }
    }
}
