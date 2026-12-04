package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.Tileset
import io.terslenk.dialoGui.layout.WidgetFonts
import io.terslenk.dialoGui.layout.iconShift
import io.terslenk.dialoGui.layout.widgets
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GridWidgetsTest {
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 20f
        override fun move(pixels: Float) = Component.text("[move:$pixels]")
        override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float) = component
    }
    private fun tiles(text: String) = object : Tileset {
        override fun getTile(n: Boolean, w: Boolean, e: Boolean, s: Boolean,
                             nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean) = Component.text(text)
    }
    private fun nodes(component: Component): List<Component> =
        listOf(component) + component.children().flatMap(::nodes)

    @Test
    fun controlsPrecedeBackgroundsAndShareEventsWithFooterHitboxes() {
        val click = ClickEvent.openUrl("https://example.com")
        val grid = GridBuilder(context).apply {
            widgets(WidgetFonts(18)) {
                panel(0, 280, 2, 1, tiles("background"))
                button(0, 280, 2, tiles("button"), "Search", "Search", click)
            }
        }
        assertEquals("button", (grid.layerBuilders.first().resolveComponent(0, 16) as TextComponent).content())
        val all = nodes(grid.build().component)
        assertEquals(5, all.count { it.clickEvent() == click }) // two tiles, label, two extra lines
        val lines = all.filterIsInstance<TextComponent>().sumOf { it.content().count { char -> char == '\n' } }
        assertEquals(33, lines) // 17 rows, each reserving two text lines
    }

    @Test
    fun displacedPanelsReserveTheirFullHeight() {
        val result = GridBuilder(context).apply {
            widgets(WidgetFonts(18)) { panel(0, 280, 2, 1, tiles("background")) }
        }.build()
        val lines = nodes(result.component).filterIsInstance<TextComponent>()
            .sumOf { it.content().count { char -> char == '\n' } }
        assertEquals(33, lines)
    }

    @Test
    fun disabledButtonsRemoveClicksAndDimTheirLabels() {
        val result = GridBuilder(context).apply {
            widgets(WidgetFonts(18)) {
                button(0, 0, 2, tiles("button"), "<", "Previous page",
                    ClickEvent.openUrl("https://example.com"), enabled = false)
            }
        }.build()
        val all = nodes(result.component)
        assertFalse(all.any { it.clickEvent() != null })
        assertEquals(0x666666, all.filterIsInstance<TextComponent>().single { it.content() == "<" }.color()?.value())
    }

    @Test
    fun layerMajorUsesRowSpecificIconsAndKeepsClickEvents() {
        val click = ClickEvent.openUrl("https://example.com/item")
        val seen = mutableListOf<Pair<String, Int>>()
        val provider = IconProvider { Component.text(it) }
        val rendered = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            widgets(WidgetFonts(18)) {
                itemGrid(8, 24, 1, 2, listOf("first", "second"), provider,
                    onClick = { click },
                    iconAtRow = { id, row ->
                        seen += id to row
                        Component.text("icon-$row")
                    }) { HoverEvent.showText(Component.text(it)) }
            }
        }.build()
        assertEquals(listOf("first" to 0, "second" to 1), seen)
        val all = nodes(rendered.component)
        assertEquals(2, all.count { it.clickEvent() == click })
        assertEquals(2, all.count { it.hoverEvent() != null })
        assertTrue(all.filterIsInstance<TextComponent>().any { it.content() == "icon-1" })
    }

    @Test
    fun iconsAreResolvedOnceAndMissingIconsHaveNoTooltipHitbox() {
        val requests = mutableListOf<String>()
        val provider = IconProvider { id ->
            requests += id
            if (id == "missing") null else Component.text("icon")
        }
        val result = GridBuilder(context).apply {
            widgets(WidgetFonts(18)) {
                itemGrid(8, 24, 2, 1, listOf("present", "missing"), provider) {
                    HoverEvent.showText(Component.text(it))
                }
            }
        }.build()
        assertEquals(listOf("present", "missing"), requests)
        assertEquals(2, nodes(result.component).count { it.hoverEvent() != null })
        assertTrue(nodes(result.component).filterIsInstance<TextComponent>().any { it.content() == "icon" })
        assertEquals(5, iconShift(24))
    }
}
