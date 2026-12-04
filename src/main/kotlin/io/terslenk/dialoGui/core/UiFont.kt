package io.terslenk.dialoGui.core

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

/**
 * Vanilla text (ASCII) in a generated font that points at `minecraft:font/ascii.png`, with a vertical shift
 * baked into the ascent. The normal vanilla font can't be shifted by the grid, so labels that must sit
 * centered on a tile (<, >, page number, search text) use this font instead.
 *
 * Construct BEFORE the resource pack zip is written, then call [writeResources].
 */
class UiFont(val shift: Int) {

    val key: Key = Key.key("dialo_gui", "ui/shift_$shift")

    fun text(s: String, color: TextColor = WHITE): Component =
        Component.text(s).font(key).color(color).shadowColor(ShadowColor.none())

    fun width(s: String): Float = s.sumOf { charAdvance(it).toDouble() }.toFloat()

    fun advance(c: Component): Float = (c as? TextComponent)?.content()?.let(::width) ?: 0f

    /** Cuts [s] from the end until it fits [maxWidth]. */
    fun fit(s: String, maxWidth: Float): String {
        var t = s
        while (t.isNotEmpty() && width(t) > maxWidth) t = t.dropLast(1)
        return t
    }

    fun writeResources(zip: ZipOutputStream) {
        val rows = JsonArray()
        for (r in 0 until 16) {
            rows.add(buildString {
                for (c in 0 until 16) {
                    val code = r * 16 + c
                    append(if (code in 0x21..0x7E) code.toChar() else '\u0000')
                }
            })
        }
        val providers = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "space")
                add("advances", JsonObject().apply { addProperty(" ", 4) })
            })
            add(JsonObject().apply {
                addProperty("type", "bitmap")
                addProperty("file", "minecraft:font/ascii.png")
                addProperty("ascent", 7 - shift)
                addProperty("height", 8)
                add("chars", rows)
            })
        }
        zip.putNextEntry(ZipEntry("assets/${key.namespace()}/font/${key.value()}.json"))
        zip.write(JsonObject().apply { add("providers", providers) }.toString().toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    companion object {
        private val WHITE = TextColor.color(0xffffff)

        /**
         * Shift that vertically centers capital letters (7px tall, top row at the line top) on a tile.
         * @param tileAscent unshifted ascent of the tile font (DemoFontContext.ascentOf)
         * @param tileShift  vertical shift the grid applies to the tile layer
         */
        fun centeredShift(tileAscent: Int, tileShift: Int, tileHeight: Int): Int {
            val tileCenter = (7 - tileAscent) + tileShift + tileHeight / 2f
            return (tileCenter - 3.5f).roundToInt()
        }

        /** Vanilla advance = ink width + 1; space is 4. */
        private fun charAdvance(c: Char): Float = when (c) {
            ' ' -> 4f
            '!', '.', ',', ':', ';', 'i', '|', '\'' -> 2f
            'l', '`' -> 3f
            'I', 't', '"', '(', ')', '*', '[', ']', '{', '}' -> 4f
            'f', 'k', '<', '>' -> 5f
            '@', '~' -> 7f
            else -> 6f
        }
    }
}
