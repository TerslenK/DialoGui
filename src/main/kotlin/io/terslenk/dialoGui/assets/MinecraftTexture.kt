package io.terslenk.dialoGui.assets

import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.io.InputStream
import javax.imageio.ImageIO

/** Minecraft uses PNG samples directly; ImageIO's grayscale-to-sRGB conversion brightens them. */
internal fun readMinecraftTexture(input: InputStream): BufferedImage? {
    val source = ImageIO.read(input) ?: return null
    if (source.colorModel.colorSpace.type != ColorSpace.TYPE_GRAY) return source
    val raster = source.raster
    fun channel(x: Int, y: Int, band: Int): Int =
        raster.getSample(x, y, band) * 255 / ((1 shl raster.sampleModel.getSampleSize(band)) - 1)
    return BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB).also { output ->
        for (y in 0 until source.height) for (x in 0 until source.width) {
            val gray = channel(x, y, 0)
            val alpha = if (source.colorModel.hasAlpha()) channel(x, y, 1) else 255
            output.setRGB(x, y, (alpha shl 24) or (gray shl 16) or (gray shl 8) or gray)
        }
    }
}
