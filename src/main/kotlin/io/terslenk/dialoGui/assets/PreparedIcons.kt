package io.terslenk.dialoGui.assets

import com.google.gson.JsonParser
import com.google.gson.JsonObject
import java.awt.image.BufferedImage

/** A prepared image identified by its real font/glyph mapping, not a guessed texture filename. */
data class PreparedIcon(val font: String, val codePoint: Int)

internal class PreparedIcons(private val assets: PackAssets) {
    private val textures = mutableMapOf<String, BufferedImage?>()
    private val fonts = mutableMapOf<String, JsonObject?>()

    fun image(icon: PreparedIcon): BufferedImage? = find(icon.font, icon.codePoint, mutableSetOf())

    private fun find(font: String, codePoint: Int, visited: MutableSet<String>): BufferedImage? {
        if (visited.size >= 16 || !visited.add(font)) return null
        val json = fonts.getOrPut(font) {
            assets.open(PackAssets.path(font, "font", "json"))?.use {
                JsonParser.parseReader(it.reader()).asJsonObject
            }
        } ?: return null
        for (entry in json.getAsJsonArray("providers") ?: return null) {
            val provider = entry.asJsonObject
            when (provider.get("type")?.asString?.removePrefix("minecraft:")) {
                "reference" -> provider.get("id")?.asString?.let {
                    find(it, codePoint, visited)?.let { image -> return image }
                }
                "bitmap" -> {
                    val rows = provider.getAsJsonArray("chars")?.map { it.asString.codePoints().toArray() }
                        ?: continue
                    val row = rows.indexOfFirst { codePoint in it }
                    if (row < 0) continue
                    val columns = rows.firstOrNull()?.size ?: continue
                    if (columns == 0 || rows.any { it.size != columns }) return null
                    val file = provider.get("file")?.asString ?: continue
                    val path = PackAssets.path(file.removeSuffix(".png"), "textures", "png")
                    val texture = textures.getOrPut(path) { assets.open(path)?.use(::readMinecraftTexture) } ?: return null
                    if (texture.width % columns != 0 || texture.height % rows.size != 0) return null
                    val width = texture.width / columns
                    val height = texture.height / rows.size
                    if (width == 0 || height == 0) return null
                    return texture.getSubimage(rows[row].indexOf(codePoint) * width, row * height, width, height)
                }
            }
        }
        return null
    }
}
