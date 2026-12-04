package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.dialog.DialogSessions
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import java.util.UUID
import kotlin.test.*

class GuiDefinitionTest {
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 18f
        override fun move(pixels: Float) = Component.empty()
    }

    @Test fun instancesOwnTheirStateAndTheirLocalCallbackScopes() {
        val definition = guiDefinition("test:list", { mutableListOf(1) }) { instance ->
            layer { id = "value"; structure("X"); ingredient('X', Component.text(instance.state.toString())) }
        }
        val session = DialogSessions().begin(UUID.randomUUID())
        val a = definition.instantiate(session = session)
        val b = definition.instantiate(session = session)
        a.update { it.apply { add(2) } }
        assertEquals(listOf(1, 2), a.state)
        assertEquals(listOf(1), b.state)
        assertSame(a.scope("click"), a.scope("click"))
        assertNotEquals(a.scope("click")!!.instanceId, b.scope("click")!!.instanceId)
        assertNull(definition.instantiate().scope("preview"))
        val grid = GridBuilder(context).apply { include(a); include(b, x = 36) }
        assertEquals(2, grid.layerBuilders.map { it.instancePath }.distinct().size)
        assertEquals(listOf("value", "value"), grid.buildScene(context).commands.map { it.layerId })
    }

    @Test fun nestedTransformsZOrderBoundsAndHitPrioritiesStayIndependent() {
        val leaf = gridComponent("test:leaf") {
            layer { id = "tile"; offsetX = -4; offsetY = 2; zIndex = 2; structure("X") }
            hitRegion("click", 30, 0, 12, 9, priority = 9, click = ClickEvent.runCommand("/left"))
        }
        val group = gridComponent("test:group") { include(leaf, 10, 20, zIndex = 5, instanceId = "leaf") }
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            include(group, 100, 50, zIndex = 100, instanceId = "one")
            include(group, 200, 50, instanceId = "two")
        }
        val commands = grid.buildScene(context).commands
        assertEquals(listOf(106f, 206f), commands.map { it.x })
        assertEquals(listOf(72f, 72f), commands.map { it.y })
        assertEquals(listOf("one/leaf", "two/leaf"), commands.map { it.instancePath })
        assertEquals(listOf(107, 7), commands.map { it.zIndex })
        assertEquals("two/leaf", grid.buildScene(context).sortedCommands.first().instancePath)
        assertEquals(listOf(9, 9), grid.hitRegions.map { it.priority })
        assertEquals(listOf(140f, 240f), grid.hitRegions.map { it.x })
        assertEquals(252f, grid.bounds().maxX)
        assertEquals(90f, grid.bounds().maxY)
    }

    @Test fun cyclesFailWithAReadablePathAndWithoutPartiallyAddingLayers() {
        lateinit var a: GridComponent
        lateinit var b: GridComponent
        a = gridComponent("test:a") { layer("A"); include(b) }
        b = gridComponent("test:b") { include(a) }
        val grid = GridBuilder(context)
        val error = assertFailsWith<IllegalArgumentException> { grid.include(a) }
        assertTrue(error.message!!.contains("test:a -> test:b -> test:a"))
        assertTrue(grid.layerBuilders.isEmpty())
        lateinit var recursive: GuiDefinition<Int>
        recursive = guiDefinition("test:recursive", { 0 }) { include(recursive.instantiate()) }
        assertFailsWith<IllegalArgumentException> { grid.include(recursive.instantiate()) }
    }

    @Test fun duplicateLocalInstanceNamesFailButRepeatedDefinitionsAreAllowed() {
        val component = gridComponent("test:tile") { layer("X") }
        val grid = GridBuilder(context)
        grid.include(component, instanceId = "left")
        assertFailsWith<IllegalArgumentException> { grid.include(component, instanceId = "left") }
        grid.include(component, instanceId = "right")
        assertEquals(2, grid.layerBuilders.size)
    }

    @Test fun boundsIncludeReservedRowsAndHiddenLayersDoNotContribute() {
        val component = gridComponent("test:space") {
            layer { structure("", "", "") }
            layer { offsetX = 500; visible = false; structure("X") }
        }
        val grid = GridBuilder(context)
        val placement = grid.include(component, 12, 18)
        assertEquals(GridBounds(12f,18f,12f,72f), placement.bounds)
        assertEquals(72f, grid.bounds().height)
    }

    @Test fun nestedLabelsTranslateTheirFontAndBoundsWithoutDroppingEvents() {
        val fonts = WidgetFonts(8)
        val click = ClickEvent.runCommand("/label")
        val label = gridComponent("test:label") {
            widgets(fonts) { labelAt(3, 8, 40, "Hi", style = { it.clickEvent(click) }) }
        }
        fun build(y: Int) = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            include(gridComponent("test:parent") { include(label, y = 9) }, y = y)
        }
        val original = build(0)
        val translated = build(18)
        val before = original.layerBuilders.single().ingredients.getValue('T')
        val after = translated.layerBuilders.single().ingredients.getValue('T')
        assertEquals("ui/shift_16", before.font()!!.value())
        assertEquals("ui/shift_34", after.font()!!.value())
        assertEquals(click, after.clickEvent())
        assertEquals(45f, translated.bounds().maxY)
        assertFailsWith<IllegalArgumentException> {
            GridBuilder(context).apply { renderOrder = GridRenderOrder.LAYER_MAJOR; include(label, y = 0.5) }
        }
    }
}
