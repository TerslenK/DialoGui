package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import kotlin.test.*

class GridInteractionsTest {
    private val click = ClickEvent.runCommand("/testgui")
    private val hover = HoverEvent.showText(Component.text("hint"))
    private val context = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 18f
        override fun move(pixels: Float) = Component.text("move:$pixels")
        override fun interactionLineAnchor() = Component.text("anchor")
        override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float) = component
    }
    private fun region(id: String, x: Float, width: Float, priority: Int = 0,
                       enabled: Boolean = true, visible: Boolean = true) =
        GridHitRegion(id, x, 0f, width, 18f, priority, enabled, visible, click, hover)
    private fun nodes(c: Component): List<Component> = listOf(c) + c.children().flatMap(::nodes)

    @Test fun prioritySplitsOverlapsBeforeEmissionAndLaterDeclarationBreaksTies() {
        val plan = compileHitRegions(listOf(region("base", 0f, 90f),
            region("high", 18f, 54f, 5), region("tie", 36f, 18f, 5)), 0f, 0f)
        assertEquals(2, plan.size)
        assertEquals(listOf("base", "high", "tie", "high", "base"), plan[0].map { it.region.id })
        assertEquals(listOf(0f, 18f, 36f, 54f, 72f), plan[0].map { it.x })
        assertTrue(plan.flatten().all { it.width == 18f })
    }

    @Test fun disabledRegionsBlockUnderlyingClicksAndInvisibleRegionsDoNotParticipate() {
        val plan = compileHitRegions(listOf(region("base", 0f, 54f),
            region("disabled", 18f, 18f, 1, enabled = false),
            region("hidden", 0f, 54f, 100, visible = false)), 0f, 0f)
        assertEquals(listOf("base", "disabled", "base"), plan[0].map { it.region.id })
        assertFalse(plan[0][1].region.enabled)
        assertEquals(hover, plan[0][1].region.hover)
    }

    @Test fun fractionalOffsetsUseExplicitOutwardTextBandCoverage() {
        val region = region("partial", -2.5f, 10f).copy(y = -4f, height = 10f)
        val plan = compileHitRegions(listOf(region), 2.5f, 4f)
        assertEquals(2, plan.size) // [0,10) expands to two 9px lines.
        assertEquals(listOf(0f, 0f), plan.map { it.single().x })
        assertEquals(listOf(10f, 10f), plan.map { it.single().width })
    }

    @Test fun nestedRepeatedInstancesHaveDistinctIdsAndTranslatedBounds() {
        val leaf = gridComponent("test:leaf") { hitRegion("action", 1, 2, 18, 18, click = click) }
        val group = gridComponent("test:group") { include(leaf, 3, 4); include(leaf, 30, 40) }
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            include(group, 10, 20); include(group, 100, 200)
        }
        assertEquals(4, grid.hitRegions.map { it.id }.distinct().size)
        assertEquals(listOf(14f to 26f, 41f to 62f, 104f to 206f, 131f to 242f),
            grid.hitRegions.map { it.x to it.y })
        assertTrue(grid.hitRegions.all { it.click == click })
        assertTrue(grid.hitRegions.first().id.contains("test:group#0/test:leaf#0/action"))
    }

    @Test fun invalidBoundsAndDuplicateLocalIdsFailEarly() {
        val grid = GridBuilder(context)
        assertFailsWith<IllegalArgumentException> { grid.hitRegion("bad", 0, Float.NaN, 1, 1) }
        assertFailsWith<IllegalArgumentException> { grid.hitRegion("bad", 0, 0, 0, 1) }
        grid.hitRegion("same", 0, 0, 1, 1)
        assertFailsWith<IllegalArgumentException> { grid.hitRegion("same", 1, 1, 1, 1) }
        grid.interactionMode = GridInteractionMode.REGIONS
        assertFailsWith<IllegalArgumentException> { grid.build() }
    }

    @Test fun regionOnlyGridReservesDimensionsAndDisabledSpansNeverEmitClicks() {
        val built = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            hitRegion("disabled", -9, -9, 36, 27, enabled = false, click = click, hover = hover)
        }.build()
        assertEquals(36, built.width)
        val all = nodes(built.component)
        assertFalse(all.any { it.clickEvent() != null })
        assertEquals(3, all.count { it.hoverEvent() == hover })
        // Every row, including those with no artwork, has both bitmap bounds anchors.
        assertEquals(6, all.filterIsInstance<TextComponent>().count { it.content() == "anchor" })
        assertEquals(2, all.filterIsInstance<TextComponent>().sumOf { it.content().count { c -> c == '\n' } })
    }

    @Test fun visualGlyphEventsAreRemovedRecursivelyOnlyInRegionMode() {
        fun build(mode: GridInteractionMode) = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = mode
            layer {
                renderWidth = 18; renderHeight = 18
                structure("A")
                ingredient('A', Component.text("visual").append(Component.text("child").clickEvent(click).hoverEvent(hover)))
            }
            hitRegion("region", 0, 0, 18, 18, click = ClickEvent.runCommand("/jei"), hover = hover)
        }.build()
        val legacy = nodes(build(GridInteractionMode.GLYPHS).component)
        assertTrue(legacy.any { it.clickEvent() == click })
        val separate = nodes(build(GridInteractionMode.REGIONS).component)
        assertFalse(separate.any { it.clickEvent() == click })
        assertEquals(2, separate.count { it.clickEvent() == ClickEvent.runCommand("/jei") })
        assertTrue(separate.filterIsInstance<TextComponent>().any { it.content() == "child" })
    }

    @Test fun itemRegionsCoverPresentSlotsAndCarryPerItemActions() {
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            widgets(WidgetFonts(8)) {
                itemGrid(8, 24, 2, 2, listOf("stone", "missing", "apple"),
                    IconProvider { if (it == "missing") null else Component.text(it) },
                    onClick = { ClickEvent.runCommand("/inspect $it") }) {
                    HoverEvent.showText(Component.text(it))
                }
            }
        }
        assertEquals(listOf(8f to 24f, 8f to 42f), grid.hitRegions.map { it.x to it.y })
        assertEquals(listOf(ClickEvent.runCommand("/inspect stone"), ClickEvent.runCommand("/inspect apple")),
            grid.hitRegions.map { it.click })
    }

    @Test fun visualZOrderCannotChangeTheResolvedInteractionOwner() {
        fun plan(front: Int) = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            layer { zIndex = front; structure("AAAA") }
            layer { zIndex = -front; structure("BBBB") }
            hitRegion("first", 0, 0, 72, 18, priority = 10, click = click)
            hitRegion("last", 0, 0, 72, 18, priority = 1)
        }.let { compileHitRegions(it.hitRegions, 0f, 0f) }
        assertEquals(plan(10), plan(-10))
        assertTrue(plan(10).all { it.single().region.id == "first" })
    }
}
