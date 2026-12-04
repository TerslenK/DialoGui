package io.terslenk.dialoGui.layout

import io.terslenk.dialoGui.core.DialoGuiContext
import net.kyori.adventure.text.Component
import kotlin.math.ceil

/**
 * A layout-only intermediate representation. A glyph is still an individual bitmap-font
 * component: it is never rasterized together with another layer or a background panel.
 *
 * Logical order (layerIndex) and stacking order (zIndex) are deliberately separate.
 * This representation is internal until the scene/component API is finalized.
 */
internal data class GridDrawCommand(
    val layerId: String,
    val instancePath: String,
    val layerIndex: Int,
    val zIndex: Int,
    val cellX: Int,
    val cellY: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val renderWidth: Int?,
    val renderHeight: Int?,
    val source: Component,
    val measure: (Component) -> Float,
    val move: (Float) -> Component,
    val shift: (Component, Int) -> Component
)

internal data class GridScene(
    val commands: List<GridDrawCommand>,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val reservedRows: Int
) {
    val sortedCommands: List<GridDrawCommand> get() = commands.sortedWith(
        compareBy<GridDrawCommand> { it.zIndex }.thenBy { it.layerIndex }
            .thenBy { it.cellY }.thenBy { it.cellX }
    )

    /** Includes the origin, so layers with negative offsets remain visible. */
    val originX: Float get() = -minOf(0f, minX)
    val originY: Float get() = -minOf(0f, minY)
    val width: Int get() = boundedCeil(maxX + originX)
    val height: Int get() = boundedCeil(maxY + originY)

    private fun boundedCeil(value: Float): Int {
        require(value.isFinite() && value >= 0f && value < Int.MAX_VALUE.toFloat()) {
            "Grid extent is outside the supported coordinate range"
        }
        return ceil(value).toInt()
    }
}

/**
 * Expand all visible layers to absolute draw commands before emitting any Minecraft text.
 * A bitmap provider's measured advance is distinct from the intended visible rectangle.
 */
internal fun GridBuilder.buildScene(context: DialoGuiContext): GridScene {
    val commands = mutableListOf<GridDrawCommand>()
    val globalMeasure = measureWidth ?: { c: Component -> context.measureWidth(c, lang) }
    val globalMove = move ?: context::move
    val globalShift = shiftVertically ?: context::shiftVertically
    var minX = 0f
    var minY = 0f
    var maxX = 0f
    var maxY = 0f
    var reservedRows = 0
    componentBounds.forEach {
        minX = minOf(minX, it.minX); minY = minOf(minY, it.minY)
        maxX = maxOf(maxX, it.maxX); maxY = maxOf(maxY, it.maxY)
    }

    layerBuilders.forEachIndexed { index, layer ->
        if (!layer.visible) return@forEachIndexed
        layer.widgetBounds?.let {
            minX = minOf(minX, it.minX); minY = minOf(minY, it.minY)
            maxX = maxOf(maxX, it.maxX); maxY = maxOf(maxY, it.maxY)
        }
        val cellAdvance = layer.defaultCharWidth.toLong() + layer.charSpacing
        require(cellAdvance in 1..1016) { "Grid cell advance must be between 1 and 1016 pixels" }
        val cellHeight = layer.rowHeight ?: rowHeight
        require(cellHeight > 0) { "Layer row height must be positive" }
        require(layer.renderWidth == null || layer.renderWidth!! > 0) { "Tile width must be positive" }
        require(layer.renderHeight == null || layer.renderHeight!! > 0) { "Tile height must be positive" }
        val offsetX = layer.offsetX.toFloat()
        val offsetY = layer.offsetY.toFloat()
        require(offsetX.isFinite() && offsetY.isFinite()) { "Layer offsets must be finite" }
        val layerMeasure = layer.measureWidth ?: globalMeasure
        val layerMove = layer.move ?: globalMove
        val layerShift = layer.shiftVertically ?: globalShift
        reservedRows = maxOf(reservedRows, layer.rows.size)
        layer.rows.forEachIndexed { y, row ->
            if (row.isNotEmpty()) {
                minX = minOf(minX, offsetX)
                maxX = maxOf(maxX, offsetX + row.length * cellAdvance)
            }
            for (x in row.indices) {
                val source = layer.resolveComponent(x, y) ?: continue
                val advance = layerMeasure(source)
                require(advance.isFinite()) { "Grid ingredients must have finite width" }
                val (glyphWidth, glyphHeight) = layer.renderDimensionsAt(x, y)
                val inkWidth = glyphWidth?.toFloat() ?: advance
                val inkHeight = (glyphHeight ?: cellHeight).toFloat()
                val alignOffset = when (layer.alignment) {
                    GridAlignment.LEFT -> 0f
                    GridAlignment.CENTER -> (cellAdvance - inkWidth) / 2f
                    GridAlignment.RIGHT -> cellAdvance - inkWidth
                }
                val drawX = offsetX + x * cellAdvance + alignOffset
                // Match the browser editor's actual centering formula. Earlier layer-major
                // output used (renderHeight - cellHeight)/2, reversing this offset.
                val drawY = offsetY + y.toLong() * cellHeight + (cellHeight - inkHeight) / 2f
                require(drawX.isFinite() && drawY.isFinite()) { "Grid coordinates must be finite" }
                minX = minOf(minX, drawX)
                maxX = maxOf(maxX, drawX + maxOf(inkWidth, advance))
                minY = minOf(minY, drawY)
                maxY = maxOf(maxY, drawY + inkHeight)
                commands += GridDrawCommand(
                    layer.id ?: "layer:$index", layer.instancePath, index, layer.zIndex, x, y,
                    drawX, drawY, inkWidth, inkHeight, glyphWidth, glyphHeight,
                    source, layerMeasure, layerMove, layerShift
                )
            }
        }
    }
    return GridScene(commands, minX, minY, maxX, maxY, reservedRows)
}
