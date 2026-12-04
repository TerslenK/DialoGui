package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GridBuilderTest {

    private val mockContext = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String): Float {
            // For testing, just assume everything has a width of 10
            return 10f
        }

        override fun move(pixels: Float): Component {
            return Component.text("[MOVE:$pixels]")
        }
    }

    @Test
    fun testSimpleGridGeneration() {
        val builder = GridBuilder(mockContext).apply {
            defaultCharWidth = 10
            charSpacing = 0
            rowHeight = 9 // Standard 1 line height
            
            structure(
                "AB",
                "CD"
            )
            
            ingredient('A', Component.text("A"))
            ingredient('B', Component.text("B"))
            ingredient('C', Component.text("C"))
            ingredient('D', Component.text("D"))
        }

        val builtGrid = builder.build()
        val content = builtGrid.component as TextComponent
        
        // Assert width calculations
        assertEquals(20, builtGrid.width, "Width should be columns (2) * cellWidth (10)")

        // Check if the component tree looks structurally sound.
        // It should contain the ingredients and the movement nodes.
        val serialized = serializeComponent(content)
        
        // Row 1 expects: "A", 0 space move, "B", 0 space move
        // Then a newline
        // Row 2 expects: "C", 0 space move, "D", 0 space move
        assertTrue(serialized.contains("A"), "Missing ingredient A")
        assertTrue(serialized.contains("B"), "Missing ingredient B")
        assertTrue(serialized.contains("C"), "Missing ingredient C")
        assertTrue(serialized.contains("D"), "Missing ingredient D")
    }

    private fun serializeComponent(component: Component): String {
        if (component !is TextComponent) return ""
        var result = component.content()
        for (child in component.children()) {
            result += serializeComponent(child)
        }
        return result
    }

    @Test
    fun unequalLayersAndMissingRowsKeepTheSameOrigin() {
        val grid = GridBuilder(mockContext).apply {
            rowHeight = 9
            defaultCharWidth = 10
            layer("AB", "CD", "E")
            layer("X", "")
        }.build()
        assertEquals(20, grid.width)
        assertEquals("AB[MOVE:-20.0]X[MOVE:10.0]\nCD\nE[MOVE:10.0]", serializeComponent(grid.component))
    }

    @Test
    fun widthCacheRespectsLayerMetrics() {
        val grid = GridBuilder(mockContext).apply {
            rowHeight = 9
            defaultCharWidth = 10
            alignment = GridAlignment.LEFT
            layer { structure("A"); measureWidth = { 10f } }
            layer { structure("A"); measureWidth = { 6f } }
        }.build()
        assertEquals("A[MOVE:-10.0]A[MOVE:4.0]", serializeComponent(grid.component))
    }

    @Test
    fun layerRowSpacingContributesToVerticalOffset() {
        val offsets = mutableListOf<Int>()
        GridBuilder(mockContext).apply {
            rowHeight = 18
            layer {
                rowHeight = 16
                offsetY = -2
                structure("A", "A", "A")
                shiftVertically = { component, offset -> offsets += offset; component }
            }
        }.build()
        assertEquals(listOf(-2, -4, -6), offsets)
    }
}

