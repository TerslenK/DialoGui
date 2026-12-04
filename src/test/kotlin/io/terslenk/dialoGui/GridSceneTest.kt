package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.buildScene
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Geometry-level contracts for the independent renderer; Minecraft still owns final pixel rendering. */
class GridSceneTest {
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 17f
        override fun move(pixels: Float): Component = Component.text("MOVE($pixels)")
        override fun shiftVertically(component: Component, pixels: Int): Component = component
    }

    @Test
    fun layerMajorGeometryMatchesTheWebEditorsCentering() {
        val grid = GridBuilder(context).apply {
            rowHeight = 18
            renderOrder = GridRenderOrder.LAYER_MAJOR
            layer {
                id = "inventory/items"
                offsetX = 8
                offsetY = 154
                defaultCharWidth = 18
                rowHeight = 18
                renderWidth = 16
                renderHeight = 16
                structure("AA", "AA")
            }
        }
        val scene = grid.buildScene(context)
        assertEquals(4, scene.commands.size)
        assertEquals(listOf(9f, 27f, 9f, 27f), scene.commands.map { it.x })
        assertEquals(listOf(155f, 155f, 173f, 173f), scene.commands.map { it.y })
        assertEquals(0f, scene.minX) // The dialog coordinate origin is included in bounds
        assertEquals(189f, scene.maxY)
        assertTrue(scene.sortedCommands.all { it.layerId == "inventory/items" })
    }

    @Test
    fun stackingOrderIsIndependentOfDeclarationAndCellOrder() {
        val grid = GridBuilder(context).apply {
            rowHeight = 18
            layer {
                id = "front"
                zIndex = 10
                renderWidth = 16
                renderHeight = 16
                structure("F", "F")
            }
            layer {
                id = "back"
                zIndex = -10
                renderWidth = 18
                renderHeight = 18
                structure("BB", "BB")
            }
        }
        val scene = grid.buildScene(context)
        assertEquals("back", scene.sortedCommands.first().layerId)
        assertEquals("front", scene.sortedCommands.last().layerId)
        assertEquals(listOf(0, 0, 1, 1, 0, 1), scene.sortedCommands.map { it.cellY })
    }

    @Test
    fun actualVisibleExtentsIncludeTranslatedNegativeTiles() {
        val grid = GridBuilder(context).apply {
            rowHeight = 18
            layer {
                id = "translated"
                offsetX = -20
                offsetY = -10
                defaultCharWidth = 18
                renderWidth = 16
                renderHeight = 16
                alignment = GridAlignment.LEFT
                structure("A", "A")
            }
        }
        val scene = grid.buildScene(context)
        assertEquals(-20f, scene.minX)
        assertEquals(-9f, scene.minY)
        assertEquals(20f, scene.originX)
        assertEquals(9f, scene.originY)
        assertEquals(20, scene.width)
        assertEquals(34, scene.height)
        assertEquals(2, scene.commands.size)
    }

    @Test
    fun oversizedBrushDoesNotResizeEveryOtherGlyphInItsLayer() {
        val grid = GridBuilder(context).apply {
            rowHeight = 18
            renderOrder = GridRenderOrder.LAYER_MAJOR
            layer {
                id = "inventory/player-background"
                defaultCharWidth = 18
                rowHeight = 18
                offsetX = 7
                offsetY = -1
                renderWidth = 16
                renderHeight = 16
                renderSize('P', 52, 72)
                structure("  P", " I ")
            }
        }
        val scene = grid.buildScene(context)
        val preview = scene.commands.single { (it.source as TextComponent).content() == "P" }
        assertEquals(26f, preview.x) // 7 + 2*18 - (52-18)/2
        assertEquals(-28f, preview.y) // -1 - (72-18)/2
        assertEquals(52f, preview.width)
        assertEquals(72f, preview.height)
        assertEquals(52, preview.renderWidth)
        val slot = scene.commands.single { it !== preview }
        assertEquals(16f, slot.width)
        assertEquals(16f, slot.height)
        assertEquals(16, slot.renderWidth)
    }

    @Test
    fun nativeSlotBackgroundAndLiveItemsShareTheEditorCellOrigin() {
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            layer {
                id = "inventory/slot-background"
                defaultCharWidth = 18
                rowHeight = 18
                // The editor paints the 18px brush at the cell origin and
                // centers the 16px item with a one-pixel inset.
                offsetX = 8
                offsetY = 8
                renderWidth = 16
                renderHeight = 16
                renderSize('I', 18, 18)
                structure("II", "II")
            }
            layer {
                id = "inventory/live-items"
                defaultCharWidth = 18
                rowHeight = 18
                offsetX = 8
                offsetY = 8
                renderWidth = 16
                renderHeight = 16
                structure("AA")
            }
        }
        val commands = grid.buildScene(context).commands
        val slots = commands.filter { it.layerId == "inventory/slot-background" }
        assertEquals(4, slots.size)
        assertEquals(listOf(8f, 26f, 8f, 26f), slots.map { it.x })
        assertEquals(listOf(8f, 8f, 26f, 26f), slots.map { it.y })
        assertTrue(slots.all { it.width == 18f && it.height == 18f })
        val items = commands.filter { it.layerId == "inventory/live-items" }
        assertEquals(2, items.size)
        assertEquals(listOf(9f, 27f), items.map { it.x })
        assertTrue(items.all { it.width == 16f && it.height == 16f })
    }

    @Test
    fun invisibleLayerProducesNoDrawCommands() {
        val grid = GridBuilder(context).apply {
            layer { id = "hidden"; visible = false; structure("AAA") }
            layer { id = "visible"; structure("B") }
        }
        assertEquals(listOf("visible"), grid.buildScene(context).commands.map { it.layerId })
    }
}
