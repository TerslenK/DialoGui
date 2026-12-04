package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GridGeometryTest {
    private class RecordingContext(val glyphWidth: Float = 10f) : DialoGuiContext {
        val tileOffsets = mutableListOf<Float>()
        val integerOffsets = mutableListOf<Int>()

        override fun measureWidth(component: Component, lang: String) = glyphWidth
        override fun move(pixels: Float) = Component.text("[MOVE:$pixels]")
        override fun shiftVertically(component: Component, pixels: Int): Component {
            integerOffsets += pixels
            return component
        }

        override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float): Component {
            tileOffsets += offsetY
            return component
        }
    }

    private data class Glyph(val char: Char, val x: Float, val line: Int)
    private data class Layout(val glyphs: List<Glyph>, val lineWidths: List<Float>)

    // Interpret the emitted stream independently of the builder's cell calculations.
    private fun layout(component: Component, glyphWidth: Float): Layout {
        fun flatten(node: Component): String =
            (if (node is TextComponent) node.content() else "") + node.children().joinToString("") { flatten(it) }

        val glyphs = mutableListOf<Glyph>()
        val widths = mutableListOf<Float>()
        var x = 0f
        var line = 0
        for (match in Regex("\\[MOVE:([^]]+)]|\\n|.").findAll(flatten(component))) {
            when {
                match.groups[1] != null -> x += match.groupValues[1].toFloat()
                match.value == "\n" -> {
                    widths += x
                    x = 0f
                    line++
                }
                else -> {
                    glyphs += Glyph(match.value.single(), x, line)
                    x += glyphWidth
                }
            }
        }
        widths += x
        return Layout(glyphs, widths)
    }

    @Test
    fun negativeOffsetsShareAnOriginAndFitInsideTheBody() {
        val context = RecordingContext()
        val grid = GridBuilder(context).apply {
            rowHeight = 9
            defaultCharWidth = 10
            layer { offsetX = -20; structure("A", "A") }
            layer("B")
        }.build()

        assertEquals(30, grid.width)
        assertEquals(38, grid.bodyWidth)
        assertEquals(
            Layout(listOf(Glyph('A', 0f, 0), Glyph('B', 20f, 0), Glyph('A', 0f, 1)), listOf(30f, 30f)),
            layout(grid.component, context.glyphWidth)
        )
    }

    @Test
    fun oversizedGlyphsFitForEveryAlignment() {
        for (alignment in GridAlignment.entries) {
            val context = RecordingContext(30f)
            val grid = GridBuilder(context).apply {
                rowHeight = 9
                defaultCharWidth = 10
                this.alignment = alignment
                structure("A")
            }.build()

            assertEquals(30, grid.width, alignment.name)
            assertEquals(Layout(listOf(Glyph('A', 0f, 0)), listOf(30f)), layout(grid.component, 30f), alignment.name)
        }
    }

    @Test
    fun renderedTileWidthIsReservedEvenWhenItsAdvanceIsSmaller() {
        val context = RecordingContext(4f)
        val grid = GridBuilder(context).apply {
            rowHeight = 9
            defaultCharWidth = 10
            layer { alignment = GridAlignment.LEFT; renderWidth = 30; structure("A") }
        }.build()

        assertEquals(30, grid.width)
        assertEquals(Layout(listOf(Glyph('A', 0f, 0)), listOf(30f)), layout(grid.component, 4f))
    }

    @Test
    fun fullHorizontalSpanIsSubjectToTheDialogWidthLimit() {
        assertFailsWith<IllegalArgumentException> {
            GridBuilder(RecordingContext()).apply {
                rowHeight = 9
                defaultCharWidth = 10
                layer { offsetX = -1010; structure("A") }
                layer("B")
            }.build()
        }
        assertFailsWith<IllegalArgumentException> {
            GridBuilder(RecordingContext(4f)).apply {
                rowHeight = 9
                layer { alignment = GridAlignment.LEFT; renderWidth = 1020; structure("A") }
            }.build()
        }
    }

    @Test
    fun independentSpacingAndFractionalOffsetsPreservePositionsAndLineWidths() {
        val context = RecordingContext(3f)
        val grid = GridBuilder(context).apply {
            rowHeight = 18
            layer { defaultCharWidth = 8; charSpacing = 2; offsetX = 0.5f; structure("AB", "C") }
            layer { defaultCharWidth = 6; offsetX = 2; alignment = GridAlignment.RIGHT; structure("D") }
        }.build()

        assertEquals(21, grid.width)
        assertEquals(
            Layout(
                listOf(Glyph('A', 4f, 0), Glyph('B', 14f, 0), Glyph('D', 5f, 0), Glyph('C', 4f, 2)),
                listOf(21f, 21f, 21f, 21f)
            ),
            layout(grid.component, 3f)
        )
    }

    @Test
    fun fractionalVerticalCenteringAndLayerRowHeightReachTheTileRenderer() {
        val context = RecordingContext()
        GridBuilder(context).apply {
            rowHeight = 18
            layer { rowHeight = 16; renderHeight = 11; offsetY = 0.25f; structure("A", "A", "A") }
        }.build()

        assertEquals(listOf(-2.25f, -4.25f, -6.25f), context.tileOffsets)
        assertEquals(emptyList(), context.integerOffsets)
    }

    @Test
    fun fractionalVerticalOffsetWithoutSizeOverridesReachesTheTileRenderer() {
        val context = RecordingContext()
        GridBuilder(context).apply {
            rowHeight = 9
            layer { offsetY = -0.5f; structure("A") }
        }.build()
        assertEquals(listOf(-0.5f), context.tileOffsets)
    }

    @Test
    fun largeLayerRowHeightsDoNotWrapToNegativeDisplacements() {
        val context = RecordingContext()
        GridBuilder(context).apply {
            rowHeight = 9
            layer { rowHeight = 1_500_000_000; renderWidth = 10; structure("A", "A", "A") }
        }.build()
        assertEquals(listOf(0f, 1_499_999_991f, 2_999_999_982f), context.tileOffsets)
    }

    @Test
    fun verticalOffsetsOutsideIntRangeAreNotClamped() {
        val context = RecordingContext()
        GridBuilder(context).apply {
            rowHeight = 9
            layer { offsetY = 2_147_483_648f; structure("A") }
        }.build()
        assertEquals(listOf(2_147_483_648f), context.tileOffsets)
        assertEquals(emptyList(), context.integerOffsets)
    }

    @Test
    fun defaultTileRendererRejectsOffsetsOutsideIntRange() {
        val context = object : DialoGuiContext {
            override fun measureWidth(component: Component, lang: String) = 10f
            override fun move(pixels: Float) = Component.empty()
        }
        assertFailsWith<IllegalArgumentException> {
            context.renderTile(Component.text("A"), null, null, 2_147_483_648f)
        }
    }
}
