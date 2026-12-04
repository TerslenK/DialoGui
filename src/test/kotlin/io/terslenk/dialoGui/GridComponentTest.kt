package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.gridComponent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GridComponentTest {
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String): Float = 10f
        override fun move(pixels: Float): Component = Component.text("[move:$pixels]")
        override fun shiftVertically(component: Component, pixels: Int): Component =
            Component.text("[y:$pixels]").append(component)
    }

    private fun allText(c: Component): String = (if (c is TextComponent) c.content() else "") +
        c.children().joinToString("") { allText(it) }

    @Test fun `component layers can be included twice at different positions`() {
        val chip = gridComponent("test:chip") {
            layer {
                defaultCharWidth = 10; alignment = GridAlignment.LEFT
                structure("A"); ingredient('A', Component.text("CHIP"))
            }
        }
        val grid = GridBuilder(context).apply {
            rowHeight = 9
            include(chip, 0, 0)
            include(chip, 30, 0)
        }.build()
        assertTrue(allText(grid.component).contains("CHIP"))
        assertEquals(40, grid.width)
    }

    @Test fun `included legacy ingredients remain isolated`() {
        val a = gridComponent("test:a") { layer("X"); ingredient('X', Component.text("ONE")) }
        val b = gridComponent("test:b") { layer("X"); ingredient('X', Component.text("TWO")) }
        val text = allText(GridBuilder(context).apply { rowHeight = 9; include(a); include(b) }.build().component)
        assertTrue(text.contains("ONE")); assertTrue(text.contains("TWO"))
    }

    @Test fun `invalid component names rejected`() {
        assertFailsWith<IllegalArgumentException> { gridComponent("unsafe name") {} }
    }
}
