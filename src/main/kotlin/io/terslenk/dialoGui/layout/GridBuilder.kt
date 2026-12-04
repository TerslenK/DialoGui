package io.terslenk.dialoGui.layout

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.dialog.DialogDsl
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Material
import kotlin.math.ceil

private const val MESSAGE_PADDING = 8
private const val MAX_CONTENT_WIDTH = 1024 - MESSAGE_PADDING
private const val TEXT_LINE_HEIGHT = 9

enum class GridAlignment {
    LEFT, CENTER, RIGHT
}

enum class GridRenderOrder {
    /** Render each text row in turn. Layer order applies within that row only. */
    ROW_MAJOR,

    /** Render complete layers in order using absolute vertical shifts from one text baseline. */
    LAYER_MAJOR
}

@DialogDsl
class GridLayerBuilder(private val context: DialoGuiContext, val lang: String) {
    val rows = mutableListOf<String>()
    val ingredients = mutableMapOf<Char, Component>()
    val autoTiles = mutableMapOf<Char, Tileset>()
    private val renderSizes = mutableMapOf<Char, Pair<Int, Int>>()

    /** Override bitmap ink dimensions for one token without resizing the entire layer. */
    fun renderSize(char: Char, width: Int, height: Int) {
        require(width > 0 && height > 0) { "Bitmap dimensions must be positive" }
        renderSizes[char] = width to height
    }

    internal fun renderDimensionsAt(x: Int, y: Int): Pair<Int?, Int?> {
        val override = resolveChar(x, y)?.let(renderSizes::get)
        return override?.let { it.first to it.second } ?: (renderWidth to renderHeight)
    }

    var defaultCharWidth: Int = 18
    var rowHeight: Int? = null // Y-advance per cell inside this layer
    var charSpacing: Int = 0
    // Number retains integer assignments while also accepting fractional coordinates.
    var offsetX: Number = 0
    var offsetY: Number = 0
    var renderWidth: Int? = null
    var renderHeight: Int? = null
    var alignment: GridAlignment = GridAlignment.CENTER
    var backgroundChar: Char? = null
    /** Optional stable identity for debugging and future nested component rendering. */
    var id: String? = null
    /** Inclusion identity, independent of the source layer ID. */
    internal var instancePath: String = ""
    /** Widgets whose Y is baked into a foreign font provide their real logical bounds/translation. */
    internal var widgetBounds: GridBounds? = null
    internal var translateWidget: ((Component, Int) -> Component)? = null
    /** Visual stacking only; independent of the list/item ordering. */
    var zIndex: Int = 0
    var visible: Boolean = true

    var measureWidth: ((Component) -> Float)? = null
    var move: ((Float) -> Component)? = null
    var shiftVertically: ((Component, Int) -> Component)? = null

    fun structure(vararg r: String) {
        rows.clear()
        rows.addAll(r)
    }

    fun ingredient(char: Char, component: Component) {
        ingredients[char] = component
    }

    fun item(char: Char, material: Material) {
        if (material.isAir) return

        // Inline creation and deserialization
        val component = MiniMessage.miniMessage().deserialize(
            "<sprite:\"minecraft:items\":\"minecraft:item/${material.key.key.lowercase()}\">"
        )

        ingredient(char, component.shadowColor(ShadowColor.none()))
    }

    fun autoTile(char: Char, tileset: Tileset? = null) {
        val resolvedTileset = tileset ?: context.defaultTileset ?: error("No default tileset configured in DialoGuiContext.")
        autoTiles[char] = resolvedTileset
    }

    internal fun resolveComponent(x: Int, y: Int): Component? {
        val char = resolveChar(x, y) ?: return null
        ingredients[char]?.let { return it }
        val tileset = autoTiles[char]
        if (tileset != null) {
            fun has(dx: Int, dy: Int): Boolean = resolveChar(x + dx, y + dy) == char
            return tileset.getTile(
                has(0, -1), has(-1, 0), has(1, 0), has(0, 1),
                has(-1, -1), has(1, -1), has(-1, 1), has(1, 1)
            )
        }
        return if (char != ' ') Component.text(char.toString()) else null
    }

    private fun resolveChar(x: Int, y: Int): Char? {
        val char = rows.getOrNull(y)?.getOrNull(x) ?: return null
        if (char != ' ') return char
        return if (' ' in ingredients || ' ' in autoTiles) char else backgroundChar ?: char
    }
}

/**
 * Builds a rectangular text grid with independent layer spacing and configurable drawing order.
 */
@DialogDsl
class GridBuilder(private val context: DialoGuiContext) {

    var rowHeight: Int = 18
    /** LAYER_MAJOR requires vertical-shift support for the full height of the grid. */
    var renderOrder: GridRenderOrder = GridRenderOrder.ROW_MAJOR
    var interactionMode: GridInteractionMode = GridInteractionMode.GLYPHS
    var lang: String = "en_us"

    // Global defaults applied to newly created layers (for legacy DSL support)
    var defaultCharWidth: Int = 18
    var charSpacing: Int = 0
    var alignment: GridAlignment = GridAlignment.CENTER
    var backgroundChar: Char? = null

    var measureWidth: ((Component) -> Float)? = null
    var move: ((Float) -> Component)? = null
    var shiftVertically: ((Component, Int) -> Component)? = null

    internal val layerBuilders = mutableListOf<GridLayerBuilder>()
    private val hitboxes = mutableListOf<GridHitbox>()
    internal val hitRegions = mutableListOf<GridHitRegion>()
    internal val componentBounds = mutableListOf<GridBounds>()
    private var includedInstances = 0
    private val inclusionIds = mutableSetOf<String>()
    private var inclusionStack: List<Pair<Any, String>> = emptyList()

    /**
     * Declare a region in local GUI pixels. In REGIONS mode it owns click/hover independently
     * of glyph order. Y coverage is rounded outwards to Minecraft's 9px text-line bands.
     * Higher priority wins; later declarations win ties. IDs are scoped on inclusion.
     */
    fun hitRegion(
        id: String, x: Number, y: Number, width: Number, height: Number,
        priority: Int = 0, enabled: Boolean = true, visible: Boolean = true,
        click: ClickEvent<*>? = null, hover: HoverEvent<*>? = null
    ) {
        require(id.matches(Regex("[a-zA-Z0-9_.:-]+"))) { "Region IDs must be nonempty local identifiers" }
        require(hitRegions.none { it.id == id }) { "Duplicate hit region ID: $id" }
        hitRegions += GridHitRegion(id, x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(),
            priority, enabled, visible, click, hover)
    }

    /**
     * Makes [width] px starting at [x] clickable/hoverable on the EXTRA text lines of output row [row]
     * (ROW_MAJOR only). The first text line of a row is styled through its tiles/ingredients; this covers
     * the remaining lines so a 18px tall button is clickable over its whole height.
     * Tip: put the layer that carries the styled tiles FIRST, because hit-testing follows stream order.
     */
    fun hitbox(row: Int, x: Number, width: Number, style: (Component) -> Component) {
        hitboxes += GridHitbox(row, x.toFloat(), width.toFloat(), style)
    }

    private val legacyIngredients = mutableMapOf<Char, Component>()
    private val legacyAutoTiles = mutableMapOf<Char, Tileset>()

    fun structure(vararg rows: String) {
        val lb = getOrCreateLayer(0)
        lb.structure(*rows)
    }

    fun layer(vararg rows: String) {
        val lb = GridLayerBuilder(context, lang).apply {
            defaultCharWidth = this@GridBuilder.defaultCharWidth
            charSpacing = this@GridBuilder.charSpacing
            alignment = this@GridBuilder.alignment
            backgroundChar = this@GridBuilder.backgroundChar
        }
        lb.structure(*rows)
        layerBuilders.add(lb)
    }

    fun layer(builder: GridLayerBuilder.() -> Unit) {
        val lb = GridLayerBuilder(context, lang).apply {
            defaultCharWidth = this@GridBuilder.defaultCharWidth
            charSpacing = this@GridBuilder.charSpacing
            alignment = this@GridBuilder.alignment
            backgroundChar = this@GridBuilder.backgroundChar
        }
        lb.apply(builder)
        layerBuilders.add(lb)
    }

    /**
     * Compose a reusable grid into this grid. Component layers keep their independent
     * spacing, offsets, ingredient maps and autotiles; the supplied x/y is added to
     * their existing position. Components may themselves include other components.
     *
     * This composes visual grid content, not two Paper Dialog objects. In particular,
     * dialog titles, inputs and top-level actions must be declared on the outer dialog.
     * Hitboxes can only be composed without vertical displacement in ROW_MAJOR mode.
     */
    fun include(component: GridComponent, x: Number = 0, y: Number = 0,
                zIndex: Int = 0, instanceId: String? = null): GridPlacement {
        val dx = x.toFloat()
        val dy = y.toFloat()
        require(dx.isFinite() && dy.isFinite()) { "Component offsets must be finite" }
        require(inclusionStack.none { it.first === component.cycleKey }) {
            "Recursive GUI inclusion: ${(inclusionStack.map { it.second } + component.id).joinToString(" -> ")}" }
        require(inclusionStack.size < 64) { "GUI nesting exceeds 64 components" }
        val instance = instanceId ?: "${component.id}#${includedInstances++}"
        require(instanceId == null || instanceId.matches(Regex("[a-zA-Z0-9_.:-]+"))) { "Instance IDs must be local identifiers" }
        require(instance !in inclusionIds) { "Duplicate component instance ID: $instance" }
        val child = GridBuilder(context).apply {
            rowHeight = this@GridBuilder.rowHeight
            renderOrder = this@GridBuilder.renderOrder
            interactionMode = this@GridBuilder.interactionMode
            lang = this@GridBuilder.lang
            defaultCharWidth = this@GridBuilder.defaultCharWidth
            charSpacing = this@GridBuilder.charSpacing
            alignment = this@GridBuilder.alignment
            backgroundChar = this@GridBuilder.backgroundChar
            measureWidth = this@GridBuilder.measureWidth
            move = this@GridBuilder.move
            shiftVertically = this@GridBuilder.shiftVertically
            inclusionStack = this@GridBuilder.inclusionStack + (component.cycleKey to component.id)
        }
        component.configure(child)
        require(child.rowHeight == rowHeight && child.renderOrder == renderOrder && child.interactionMode == interactionMode) {
            "Included components must use the same row height, render order and interaction mode"
        }
        require(dy == 0f || child.hitboxes.isEmpty()) {
            "Components with hitboxes cannot be vertically displaced; compose those actions at dialog level"
        }
        require(dy == dy.toInt().toFloat() || child.layerBuilders.none { it.translateWidget != null }) {
            "Widget font translations require integer Y offsets" }
        val bounds = child.bounds().translated(dx, dy)
        // Apply the child legacy mappings within the child's own layers, avoiding
        // accidental overwrites of similarly named characters in the parent grid.
        val layerIds = mutableSetOf<Pair<String, String>>()
        for ((index, lb) in child.layerBuilders.withIndex()) {
            if (lb.id == null) lb.id = "layer:$index"
            require(layerIds.add(lb.instancePath to lb.id!!)) { "Duplicate local layer ID: ${lb.id}" }
            child.legacyIngredients.forEach { (key, value) -> lb.ingredients.putIfAbsent(key, value) }
            child.legacyAutoTiles.forEach { (key, value) -> lb.autoTiles.putIfAbsent(key, value) }
            lb.offsetX = lb.offsetX.toFloat() + dx
            lb.offsetY = lb.offsetY.toFloat() + dy
            lb.zIndex = Math.addExact(lb.zIndex, zIndex)
            lb.instancePath = if (lb.instancePath.isEmpty()) instance else "$instance/${lb.instancePath}"
            lb.widgetBounds = lb.widgetBounds?.translated(dx, dy)
            if (dy != 0f) lb.translateWidget?.let { translate ->
                lb.ingredients.replaceAll { _, glyph -> translate(glyph, dy.toInt()) }
            }
        }
        val translatedRegions = child.hitRegions.map { region -> region.copy(
            id = "$instance/${region.id}", x = region.x + dx, y = region.y + dy
        ) }
        // Commit only after all validation/translations succeed.
        layerBuilders += child.layerBuilders
        for (hitbox in child.hitboxes) hitboxes += GridHitbox(hitbox.row, hitbox.x + dx, hitbox.width, hitbox.style)
        hitRegions += translatedRegions
        componentBounds += bounds
        inclusionIds += instance
        return GridPlacement(instance, bounds)
    }

    fun include(instance: GuiInstance<*>, x: Number = 0, y: Number = 0, zIndex: Int = 0,
                instanceId: String = instance.id.toString()): GridPlacement =
        include(instance.component, x, y, zIndex, instanceId)

    /** Layout bounds, with no font/pack emission. Includes visible hit regions and baked widget extents. */
    fun bounds(): GridBounds {
        for (lb in layerBuilders) {
            legacyIngredients.forEach { (k, v) -> lb.ingredients.putIfAbsent(k, v) }
            legacyAutoTiles.forEach { (k, v) -> lb.autoTiles.putIfAbsent(k, v) }
        }
        val scene = buildScene(context)
        var result = GridBounds(scene.minX, scene.minY, scene.maxX, maxOf(scene.maxY, scene.reservedRows.toFloat() * rowHeight))
        hitRegions.filter { it.visible }.forEach {
            result = result.union(GridBounds(it.x, it.y, it.x + it.width, it.y + it.height))
        }
        return result
    }

    fun ingredient(char: Char, component: Component) {
        legacyIngredients[char] = component
    }

    fun autoTile(char: Char, tileset: Tileset? = null) {
        val resolvedTileset = tileset ?: context.defaultTileset ?: error("No default tileset configured.")
        legacyAutoTiles[char] = resolvedTileset
    }

    fun item(char: Char, material: Material) {
        if (material.isAir) return

        val component = MiniMessage.miniMessage().deserialize(
            "<sprite:\"minecraft:items\":\"minecraft:item/${material.key.key.lowercase()}\">"
        )

        ingredient(char, component.shadowColor(ShadowColor.none()))
    }

    private fun getOrCreateLayer(index: Int): GridLayerBuilder {
        while (layerBuilders.size <= index) {
            layerBuilders.add(GridLayerBuilder(context, lang).apply {
                defaultCharWidth = this@GridBuilder.defaultCharWidth
                charSpacing = this@GridBuilder.charSpacing
                alignment = this@GridBuilder.alignment
                backgroundChar = this@GridBuilder.backgroundChar
            })
        }
        return layerBuilders[index]
    }

    /** Emit the scene in stacking order, not text-row traversal order. */
    private fun buildIndependentScene(): BuiltGrid {
        require(rowHeight > 0 && rowHeight % TEXT_LINE_HEIGHT == 0) {
            "Grid row height must be a positive multiple of 9 pixels"
        }
        val visualScene = buildScene(context)
        val regions = if (interactionMode == GridInteractionMode.REGIONS) hitRegions.filter { it.visible } else emptyList()
        val scene = visualScene.copy(
            minX = minOf(visualScene.minX, regions.minOfOrNull { it.x } ?: 0f),
            minY = minOf(visualScene.minY, regions.minOfOrNull { it.y } ?: 0f),
            maxX = maxOf(visualScene.maxX, regions.maxOfOrNull { it.x + it.width } ?: 0f),
            maxY = maxOf(visualScene.maxY, regions.maxOfOrNull { it.y + it.height } ?: 0f)
        )
        if (scene.reservedRows == 0 && regions.isEmpty()) return BuiltGrid(Component.empty(), 0)
        val hitLines = compileHitRegions(regions, scene.originX, scene.originY)
        // Prepare the styled glyphs once. A resized bitmap can have an advance
        // different from its visible rectangle (typically +1 px), so bounds must
        // account for the *rendered* advance as well as the scene's ink geometry.
        val prepared = scene.sortedCommands.map { command ->
            val y = command.y + scene.originY
            require(y.isFinite() && y >= Int.MIN_VALUE && y <= Int.MAX_VALUE) {
                "Independent glyph position is outside the supported font range"
            }
            val rendered = when {
                command.renderWidth != null || command.renderHeight != null || y != y.toInt().toFloat() ->
                    context.renderTile(command.source, command.renderWidth, command.renderHeight, y)
                y != 0f -> command.shift(command.source, y.toInt())
                else -> command.source
            }
            val advance = command.measure(rendered)
            require(advance.isFinite()) { "Rendered glyph advance must be finite" }
            Triple(command, rendered, advance)
        }
        val actualAdvanceMax = prepared.maxOfOrNull { (command, _, advance) ->
            command.x + scene.originX + advance
        } ?: 0f
        val contentWidth = ceil(maxOf(scene.width.toFloat(), actualAdvanceMax)).toInt()
        require(contentWidth <= MAX_CONTENT_WIDTH) {
            "Dialog grids cannot exceed $MAX_CONTENT_WIDTH pixels in width"
        }
        val globalMove = move ?: context::move
        val line = Component.text()
        var cursor = 0f
        for ((command, rendered, advance) in prepared) {
            val targetX = command.x + scene.originX
            val delta = targetX - cursor
            if (delta != 0f) line.append(command.move(delta))
            line.append(if (interactionMode == GridInteractionMode.REGIONS) withoutGridEvents(rendered) else rendered)
            cursor = targetX + advance
        }
        if (cursor != contentWidth.toFloat()) line.append(globalMove(contentWidth - cursor))
        val hitAnchor = if (interactionMode == GridInteractionMode.REGIONS) context.interactionLineAnchor() else null
        fun hitLine(row: Int): Component {
            val output = Component.text()
            // EmptyArea (space glyph) does not enlarge Minecraft's prepared-text bounds.
            // Transparent bitmap quads at both ends keep this entire row hit-testable.
            output.append(hitAnchor!!).append(globalMove(-1f))
            var x = 0f
            for (span in hitLines.getOrNull(row).orEmpty()) {
                if (span.x != x) output.append(globalMove(span.x - x))
                output.append(globalMove(span.width)
                    .clickEvent(if (span.region.enabled) span.region.click else null)
                    .hoverEvent(span.region.hover))
                x = span.x + span.width
            }
            if (x != contentWidth.toFloat()) output.append(globalMove(contentWidth - x))
            output.append(globalMove(-1f)).append(hitAnchor)
            return output.build()
        }
        val result = Component.text()
        if (interactionMode == GridInteractionMode.REGIONS) {
            // Place event spans first; rewind before drawing the unchanged visual stream.
            result.append(hitLine(0)).append(globalMove(-contentWidth.toFloat()))
        }
        result.append(line.build())
        val reservedHeight = scene.reservedRows.toLong() * rowHeight
        val lines = maxOf(reservedHeight, scene.height.toLong())
        val textLines = (lines + TEXT_LINE_HEIGHT - 1) / TEXT_LINE_HEIGHT
        require(textLines <= Int.MAX_VALUE) { "Grid has too many text lines" }
        repeat(maxOf(0, textLines.toInt() - 1)) { row ->
            result.append(Component.newline())
            if (interactionMode == GridInteractionMode.REGIONS) result.append(hitLine(row + 1))
            else if (contentWidth != 0) result.append(globalMove(contentWidth.toFloat()))
        }
        return BuiltGrid(result.build(), contentWidth)
    }

    internal fun build(): BuiltGrid {
        require(interactionMode != GridInteractionMode.REGIONS || renderOrder == GridRenderOrder.LAYER_MAJOR) {
            "Region interactions require layer-major rendering"
        }
        // Transfer legacy ingredients to layers if they don't override them
        for (lb in layerBuilders) {
            legacyIngredients.forEach { (k, v) -> if (k !in lb.ingredients) lb.ingredients[k] = v }
            legacyAutoTiles.forEach { (k, v) -> if (k !in lb.autoTiles) lb.autoTiles[k] = v }
        }

        // The independent renderer first expands all layers into absolute draw commands.
        // The legacy ROW_MAJOR path stays byte-for-byte compatible for old dialogs.
        if (renderOrder == GridRenderOrder.LAYER_MAJOR) return buildIndependentScene()

        val globalMeasureWidth = measureWidth ?: { c -> context.measureWidth(c, lang) }
        val globalMove = move ?: { p -> context.move(p) }
        val globalShiftVertically = shiftVertically ?: { c, p -> context.shiftVertically(c, p) }
        // A layer can supply different metrics for the same component.
        val widths = layerBuilders.map { mutableMapOf<Component, Float>() }

        require(rowHeight > 0 && rowHeight % TEXT_LINE_HEIGHT == 0) { "Grid row height must be a positive multiple of 9 pixels" }

        val rowsCount = layerBuilders.maxOfOrNull { it.rows.size } ?: 0
        if (rowsCount == 0) return BuiltGrid(Component.empty(), 0)

        val builtRows = ArrayList<Component>(rowsCount)
        val rowAdvances = ArrayList<Float>(rowsCount)
        var messageWidth = 0f
        var maxLogicalWidth = 0f
        var minX = 0f

        val layerMajor = renderOrder == GridRenderOrder.LAYER_MAJOR
        val outputRowsCount = if (layerMajor) 1 else rowsCount
        for (outputY in 0 until outputRowsCount) {
            val row = Component.text()
            var cursor = 0f

            val layerRows = sequence {
                for (layerIndex in layerBuilders.indices) {
                    val indices = if (layerMajor) layerBuilders[layerIndex].rows.indices else outputY..outputY
                    for (y in indices) yield(layerIndex to y)
                }
            }
            for ((layerIndex, y) in layerRows) {
                val lb = layerBuilders[layerIndex]
                val columns = lb.rows.getOrNull(y)?.length ?: continue
                if (columns == 0) continue

                val cellWidth = lb.defaultCharWidth.toLong() + lb.charSpacing
                require(cellWidth in 1..MAX_CONTENT_WIDTH) { "Grid cell advance must be between 1 and $MAX_CONTENT_WIDTH pixels" }

                val layerMeasureFunc = lb.measureWidth ?: globalMeasureWidth
                val layerMoveFunc = lb.move ?: globalMove
                val layerShiftVerticallyFunc = lb.shiftVertically ?: globalShiftVertically
                val offsetX = lb.offsetX.toFloat()
                val offsetY = lb.offsetY.toFloat()
                require(offsetX.isFinite() && offsetY.isFinite()) { "Layer offsets must be finite" }
                require(lb.renderWidth == null || lb.renderWidth!! > 0) { "Tile width must be positive" }
                require(lb.renderHeight == null || lb.renderHeight!! > 0) { "Tile height must be positive" }
                if (cursor != 0f) row.append(layerMoveFunc(-cursor))

                // Layer-major output uses one baseline, so each row needs its full vertical position.
                val layerCellHeight = lb.rowHeight ?: rowHeight
                require(layerCellHeight > 0) { "Layer row height must be positive" }
                val baselineY = if (layerMajor) 0L else rowHeight.toLong() * y
                val yDisplacement = layerCellHeight.toLong() * y - baselineY
                val finalOffsetY = offsetY + yDisplacement + (lb.renderHeight?.let { (it - layerCellHeight) / 2f } ?: 0f)
                val integerOffsetY = finalOffsetY.toInt().takeIf { it.toDouble() == finalOffsetY.toDouble() }

                var layerAdvance = 0f
                minX = minOf(minX, offsetX)
                if (offsetX != 0f) {
                    row.append(layerMoveFunc(offsetX))
                    layerAdvance += offsetX
                }

                for (x in 0 until columns) {
                    val componentRaw = lb.resolveComponent(x, y)
                    if (componentRaw != null) {
                        val component = when {
                            lb.renderWidth != null || lb.renderHeight != null || integerOffsetY == null ->
                                context.renderTile(componentRaw, lb.renderWidth, lb.renderHeight, finalOffsetY)
                            integerOffsetY != 0 -> layerShiftVerticallyFunc(componentRaw, integerOffsetY)
                            else -> componentRaw
                        }
                        val compWidth = widths[layerIndex].getOrPut(component) { layerMeasureFunc(component) }
                        require(compWidth.isFinite()) { "Grid ingredients must have a finite width" }

                        val alignmentWidth = lb.renderWidth?.toFloat() ?: compWidth
                        val offset = when (lb.alignment) {
                            GridAlignment.LEFT -> 0f
                            GridAlignment.CENTER -> (cellWidth - alignmentWidth) / 2f
                            GridAlignment.RIGHT -> (cellWidth - alignmentWidth)
                        }

                        val targetX = offsetX + x * cellWidth + offset
                        val moveToMake = targetX - layerAdvance
                        if (moveToMake != 0f) {
                            row.append(layerMoveFunc(moveToMake))
                        }

                        row.append(component)
                        layerAdvance = targetX + compWidth

                        // Tile geometry can extend beyond its cursor advance or to the left of the origin.
                        minX = minOf(minX, targetX, layerAdvance)
                        messageWidth = maxOf(messageWidth, targetX, layerAdvance, targetX + alignmentWidth)
                    }

                    // Advance to end of cell
                    val targetCellEnd = offsetX + (x + 1) * cellWidth
                    val remaining = targetCellEnd - layerAdvance
                    if (remaining != 0f) {
                        row.append(layerMoveFunc(remaining))
                    }
                    layerAdvance = targetCellEnd
                }

                maxLogicalWidth = maxOf(maxLogicalWidth, layerAdvance)
                cursor = layerAdvance
            }

            builtRows += row.build()
            rowAdvances += cursor
        }

        val originOffset = -minX
        val contentWidth = ceil(maxOf(messageWidth, maxLogicalWidth) - minX).toInt()
        require(contentWidth <= MAX_CONTENT_WIDTH) { "Dialog grids cannot exceed $MAX_CONTENT_WIDTH pixels in width" }

        val grid = Component.text()
        for ((index, row) in builtRows.withIndex()) {
            if (index > 0) grid.append(Component.newline())
            // Translate every logical row by the same amount so negative X coordinates fit in the body.
            if (originOffset != 0f) grid.append(globalMove(originOffset))
            grid.append(row)
            // Minecraft centers each line independently. Every line must end at
            // the same X, including when the final layer has no row here.
            val padding = contentWidth - originOffset - rowAdvances[index]
            if (padding != 0f) grid.append(globalMove(padding))

            // Empty lines reserve the same body height even when all glyphs share one baseline.
            val spacerLines = (if (layerMajor) rowsCount.toLong() else 1L) * (rowHeight / TEXT_LINE_HEIGHT) - 1
            require(spacerLines <= Int.MAX_VALUE) { "Grid has too many text lines" }
            val boxes = if (layerMajor) emptyList() else hitboxes.filter { it.row == index }.sortedBy { it.x }
            repeat(spacerLines.toInt()) {
                grid.append(Component.newline())
                var cx = 0f
                for (box in boxes) {
                    val gap = originOffset + box.x - cx
                    if (gap != 0f) grid.append(globalMove(gap))
                    grid.append(box.style(globalMove(box.width)))
                    cx = originOffset + box.x + box.width
                }
                val rest = contentWidth - cx
                if (rest != 0f) grid.append(globalMove(rest))
            }
        }
        return BuiltGrid(grid.build(), contentWidth)
    }
}

internal class GridHitbox(val row: Int, val x: Float, val width: Float, val style: (Component) -> Component)

internal data class BuiltGrid(val component: Component, val width: Int) {
    val bodyWidth: Int get() = width + MESSAGE_PADDING
}
