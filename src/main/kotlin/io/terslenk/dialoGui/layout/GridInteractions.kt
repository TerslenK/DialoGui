package io.terslenk.dialoGui.layout

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import kotlin.math.ceil

enum class GridInteractionMode {
    /** Existing glyph events and row-major spacer hitboxes. */
    GLYPHS,
    /** Explicit regions compiled to text-line spans. Requires LAYER_MAJOR. */
    REGIONS
}

/** Logical bounds are independent of visual z-order. Disabled regions block clicks below them. */
internal data class GridHitRegion(
    val id: String, val x: Float, val y: Float, val width: Float, val height: Float,
    val priority: Int, val enabled: Boolean, val visible: Boolean,
    val click: ClickEvent<*>?, val hover: HoverEvent<*>?
) {
    init {
        require(listOf(x, y, width, height).all { it.isFinite() }) { "Hit region coordinates must be finite" }
        require(width > 0 && height > 0) { "Hit region dimensions must be positive" }
        require(x + width <= 4096 && y + height <= 4096 && x >= -4096 && y >= -4096) {
            "Hit region bounds must be within +/-4096 pixels"
        }
    }
}

internal data class GridHitSpan(val x: Float, val width: Float, val region: GridHitRegion)

/**
 * Resolve overlaps before emitting text. Higher priority wins; later declarations break ties.
 * Y coverage expands to intersecting 9px text lines, since text events have no arbitrary Y bounds.
 * Disabled regions remain in the plan (including their tooltip); invisible regions do not.
 */
internal fun compileHitRegions(regions: List<GridHitRegion>, originX: Float, originY: Float): List<List<GridHitSpan>> {
    val visible = regions.filter { it.visible }
    val lines = ceil((visible.maxOfOrNull { it.y + originY + it.height } ?: 0f) / 9f).toInt()
    require(lines in 0..1024) { "Interaction plan exceeds 1024 text lines" }
    return List(lines) { row ->
        val active = visible.filter { it.y + originY < (row + 1) * 9 && it.y + originY + it.height > row * 9 }
        val edges = active.flatMap { listOf(it.x + originX, it.x + originX + it.width) }.distinct().sorted()
        buildList {
            for ((left, right) in edges.zipWithNext()) {
                val winner = active.withIndex().filter { (_, region) ->
                    region.x + originX <= left && region.x + originX + region.width >= right
                }.maxWithOrNull(compareBy<IndexedValue<GridHitRegion>> { it.value.priority }.thenBy { it.index })?.value
                    ?: continue
                val previous = lastOrNull()
                if (previous != null && previous.region === winner && previous.x + previous.width == left) {
                    removeAt(lastIndex)
                    add(previous.copy(width = right - previous.x))
                } else add(GridHitSpan(left, right - left, winner))
            }
        }
    }
}

internal fun withoutGridEvents(component: Component): Component = component
    .clickEvent(null).hoverEvent(null)
    .children(component.children().map(::withoutGridEvents))
