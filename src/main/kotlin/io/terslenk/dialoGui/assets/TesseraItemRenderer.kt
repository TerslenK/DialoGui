package io.terslenk.dialoGui.assets

import xyz.xenondevs.tessera.DirectoryPack
import xyz.xenondevs.tessera.RenderRequest
import xyz.xenondevs.tessera.RenderResult
import xyz.xenondevs.tessera.ResourcePack
import xyz.xenondevs.tessera.TesseraRenderer
import xyz.xenondevs.tessera.ZipPack
import java.awt.image.BufferedImage
import java.io.File

/**
 * Batch item icon renderer backed by Tessera (Rust headless Minecraft renderer via Java 25 FFM).
 *
 * Resource pack precedence follows DialoGui's convention: [baseAssets] is the lowest-priority
 * vanilla pack, and later entries in [resourcePacks] override earlier ones.
 */
class TesseraItemRenderer private constructor(
    private val imagesByModel: Map<String, BufferedImage>,
    val renderedCount: Int,
    val emptyCount: Int,
    val failures: List<String>,
    val elapsedMillis: Long
) : ItemImageSource {

    override fun image(itemId: String, itemModel: String): BufferedImage? = imagesByModel[itemModel]

    companion object {
        /**
         * Renders all distinct [itemModels] for [itemIds] in a single Tessera batch.
         *
         * @param baseAssets vanilla assets archive or directory (lowest priority)
         * @param itemIds item IDs to render
         * @param itemModels optional map from item ID to item definition ID (`minecraft:item_model`)
         * @param resourcePacks extra packs ordered lowest-to-highest priority (last wins)
         * @param size target pixel size for 3D / scaled items (e.g. 64 for 4x GUI scale)
         * @param nativeResolution keep 2D flat items at their native texture size (e.g. 16x16)
         */
        fun renderBatch(
            baseAssets: File,
            itemIds: Collection<String>,
            itemModels: Map<String, String> = emptyMap(),
            resourcePacks: List<File> = emptyList(),
            size: Int = 64,
            nativeResolution: Boolean = true
        ): TesseraItemRenderer {
            require(size > 0) { "Tessera render size must be positive: $size" }
            val startNanos = System.nanoTime()
            val distinctModels = itemIds.asSequence()
                .map { id -> itemModels[id] ?: id }
                .distinct()
                .toList()
            if (distinctModels.isEmpty()) {
                return TesseraItemRenderer(emptyMap(), 0, 0, emptyList(), 0L)
            }

            // Tessera treats earlier packs in the list as higher priority; DialoGui treats later packs as higher priority.
            val orderedPackFiles = resourcePacks.asReversed() + baseAssets
            val packs = ArrayList<ResourcePack>(orderedPackFiles.size)
            var ownedByRenderer = false
            try {
                for (file in orderedPackFiles) {
                    packs += if (file.isDirectory) DirectoryPack(file) else ZipPack(file, null)
                }
                val requests = distinctModels.map { modelId ->
                    val req = RenderRequest.item(modelId, size)
                        .format(RenderRequest.Format.RGBA)
                        .framing(RenderRequest.Framing.GUI)
                    if (nativeResolution) req.nativeResolution() else req
                }
                val results = TesseraRenderer(packs).use { renderer ->
                    ownedByRenderer = true
                    renderer.render(requests)
                }

                val images = LinkedHashMap<String, BufferedImage>(distinctModels.size)
                val failures = mutableListOf<String>()
                var emptyCount = 0

                for (i in distinctModels.indices) {
                    val modelId = distinctModels[i]
                    when (val result = results[i]) {
                        is RenderResult.Pixels -> {
                            val image = pixelsToImage(result)
                            if (image != null) {
                                images[modelId] = image
                            } else {
                                failures += "$modelId: invalid RGBA buffer (${result.width()}x${result.height()})"
                            }
                        }
                        is RenderResult.Png -> {
                            val image = result.png().inputStream().use(javax.imageio.ImageIO::read)
                            if (image != null) images[modelId] = image
                            else failures += "$modelId: unreadable PNG output"
                        }
                        is RenderResult.Empty -> {
                            emptyCount++
                        }
                        is RenderResult.Failure -> {
                            failures += "$modelId: [${result.kind()}] ${result.error()}"
                        }
                    }
                }

                val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                return TesseraItemRenderer(images, images.size, emptyCount, failures, elapsedMs)
            } catch (t: Throwable) {
                if (!ownedByRenderer) {
                    packs.forEach { pack -> runCatching { pack.close() } }
                }
                throw t
            }
        }

        private fun pixelsToImage(pixels: RenderResult.Pixels): BufferedImage? {
            val width = pixels.width()
            val height = pixels.height()
            val rgba = pixels.rgba()
            val pixelCount = width * height
            if (width <= 0 || height <= 0 || rgba.size < pixelCount * 4) return null
            val argb = IntArray(pixelCount)
            var src = 0
            for (i in 0 until pixelCount) {
                val r = rgba[src++].toInt() and 0xFF
                val g = rgba[src++].toInt() and 0xFF
                val b = rgba[src++].toInt() and 0xFF
                val a = rgba[src++].toInt() and 0xFF
                argb[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            return BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).apply {
                setRGB(0, 0, width, height, argb, 0, width)
            }
        }
    }
}
