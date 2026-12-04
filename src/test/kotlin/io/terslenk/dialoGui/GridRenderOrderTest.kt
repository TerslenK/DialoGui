package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridRenderOrder
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GridRenderOrderTest {
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) =
            if ((component as TextComponent).content() == "M") 19f else 17f

        override fun move(pixels: Float) = Component.text("[MOVE:$pixels]")
        override fun shiftVertically(component: Component, pixels: Int) =
            component.font(Key.key("test", "shift/$pixels"))
    }

    private data class Glyph(val char: Char, val x: Float, val y: Float) {
        val size get() = if (char == 'M') 18 else 16
        fun contains(px: Float, py: Float) = px >= x && px < x + size && py >= y && py < y + size
    }

    private data class Drawing(val glyphs: List<Glyph>, val lineWidths: List<Float>)

    private fun draw(component: Component): Drawing {
        var x = 0f
        var baseline = 0f
        val glyphs = mutableListOf<Glyph>()
        val widths = mutableListOf<Float>()
        fun visit(node: Component, inheritedFont: Key?) {
            val font = node.font() ?: inheritedFont
            if (node is TextComponent) {
                for (match in Regex("\\[MOVE:([^]]+)]|\\n|.").findAll(node.content())) {
                    when {
                        match.groups[1] != null -> x += match.groupValues[1].toFloat()
                        match.value == "\n" -> { widths += x; x = 0f; baseline += 9f }
                        else -> {
                            val offset = font?.value()?.substringAfter("shift/")?.toFloat() ?: 0f
                            val glyph = Glyph(match.value.single(), x, baseline + offset)
                            glyphs += glyph
                            x += glyph.size + 1
                        }
                    }
                }
            }
            node.children().forEach { visit(it, font) }
        }
        visit(component, null)
        widths += x
        return Drawing(glyphs, widths)
    }

    private fun grid(order: GridRenderOrder) = GridBuilder(context).apply {
        rowHeight = 18
        renderOrder = order
        layer("MMMMMMMMM", "MMMMMMMMM", "MMMMMMMMM")
        layer {
            offsetX = 14
            offsetY = 12
            defaultCharWidth = 16
            rowHeight = 16
            structure("         ", "      ss ")
        }
    }.build()

    @Test
    fun theLastPairRemainsAboveTheFollowingBackgroundRow() {
        val built = grid(GridRenderOrder.LAYER_MAJOR)
        val drawing = draw(built.component)
        val squares = drawing.glyphs.filter { it.char == 's' }
        assertEquals(2, squares.size)
        assertEquals(listOf(28f, 28f), squares.map { it.y })
        for (square in squares) {
            // The lower half crosses the next background row at Y = 36.
            assertEquals('s', drawing.glyphs.last { it.contains(square.x + 8, 40f) }.char)
        }
        assertTrue(drawing.glyphs.indexOfLast { it.char == 'M' } < drawing.glyphs.indexOfFirst { it.char == 's' })
    }

    @Test
    fun layerOrderPreservesPositionsAndReservedTextDimensions() {
        val rowMajor = grid(GridRenderOrder.ROW_MAJOR)
        val layerMajor = grid(GridRenderOrder.LAYER_MAJOR)
        val rowDrawing = draw(rowMajor.component)
        val layerDrawing = draw(layerMajor.component)
        assertEquals(rowMajor.width, layerMajor.width)
        assertEquals(rowDrawing.glyphs.toSet(), layerDrawing.glyphs.toSet())
        assertEquals(List(6) { layerMajor.width.toFloat() }, layerDrawing.lineWidths)
    }
}
