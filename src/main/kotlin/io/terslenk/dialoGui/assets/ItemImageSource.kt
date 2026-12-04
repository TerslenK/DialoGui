package io.terslenk.dialoGui.assets

import java.awt.image.BufferedImage

/**
 * Optional plugin-supplied inventory previews. Return null to use the built-in pipeline.
 * Called during icon preparation, not on every GUI open. Images should contain a complete
 * 16px inventory view (at any resolution), with transparency and without extra outer padding.
 * The caller is responsible for matching its custom item state and active resource pack.
 */
fun interface ItemImageSource {
    fun image(itemId: String, itemModel: String): BufferedImage?
}
