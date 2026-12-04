package io.terslenk.dialoGui.demo

import com.google.gson.JsonParser
import io.terslenk.dialoGui.layout.Tileset
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridComponent
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.gridComponent
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import kotlin.collections.iterator

/**
 * An imported DialoGui editor project, not a manually recreated inventory or JEI mockup.
 * The bundled editor JSON remains the source of truth for all static grid geometry.
 * JEI item icons, labels and callback states are provided live by [JeiDemoDialog].
 */
internal class ImportedJeiProjectLayout private constructor(
    private val layers: List<TemplateLayer>,
    val labels: List<TemplateLabel>,
    val itemGrid: ItemGrid,
    val inventorySlots: InventorySlots,
    private val brushes: Map<Char, Brush>,
    val title: String
) {
    data class BrowserAction(val click: ClickEvent<*>?, val enabled: Boolean, val tooltip: String)
    private data class Brush(val glyph: Char, val width: Int, val height: Int)
    data class TemplateLabel(val text: String, val x: Int, val y: Int, val width: Int, val height: Int,
                             val alignment: GridAlignment, val color: TextColor, val actionKey: String?)
    data class ItemGrid(val x: Int, val y: Int, val columns: Int, val rows: Int, val width: Int, val height: Int) {
        /** Absolute bitmap top, matching the editor's centering inside an 18px cell. */
        fun iconY(row: Int): Int {
            require(row in 0 until rows)
            return y + row * 18 + (18 - height) / 2
        }
    }
    /** Real player inventory regions, derived from the original texture-cell positions. */
    data class InventorySlots(val armor: ItemGrid, val offhand: ItemGrid,
                              val storage: ItemGrid, val hotbar: ItemGrid)

    private data class TemplateButton(val key: String, val label: String, val x: Int, val y: Int,
                                      val columns: Int, val rows: Int)
    private data class TemplateLayer(val name: String, val rows: List<String>, val cellW: Int, val cellH: Int,
                                     val renderW: Int, val renderH: Int, val offsetX: Int, val offsetY: Int,
                                     val buttons: List<TemplateButton>)

    private val buttons: List<Pair<TemplateLayer, TemplateButton>> =
        layers.flatMap { layer -> layer.buttons.map { layer to it } }

    /** The imported JEI component's parent-relative origin in the accepted combined layout. */
    val jeiOriginX: Int = layers.filter { it.name.startsWith("JEI / ") }.minOf { source ->
        val first = source.rows.mapNotNull { row -> row.indexOfFirst { it != ' ' }.takeIf { it >= 0 } }.minOrNull() ?: 0
        source.offsetX + first * source.cellW
    }

    fun create(mainField: Tileset, subField: Tileset, actions: Map<String, BrowserAction>): GridComponent =
        gridComponent("dialo_gui:imported_inventory_jei") {
            include(createInventory(mainField, subField))
            include(createJei(mainField, subField, actions), x = jeiOriginX)
            layer { structure(*Array(17) { "" }) }
        }

    fun createInventory(mainField: Tileset, subField: Tileset): GridComponent =
        createPart("inventory", 0, layers.filter { it.name.startsWith("Inventory / ") }, mainField, subField, emptyMap())

    fun createJei(mainField: Tileset, subField: Tileset, actions: Map<String, BrowserAction>,
                  includeLegacySearch: Boolean = true): GridComponent =
        createPart("jei", jeiOriginX, layers.filter {
            it.name.startsWith("JEI / ") && (includeLegacySearch || it.name != "JEI / JEI search")
        }, mainField, subField, actions)

    /** Hide only the retired editor search labels. Other editor labels stay unchanged. */
    fun browserLabels(includeLegacySearch: Boolean = true): List<TemplateLabel> {
        if (includeLegacySearch) return labels
        val searchLayer = layers.firstOrNull { it.name == "JEI / JEI search" }
        return labels.filterNot { label ->
            if (label.actionKey == "jei_search" || label.actionKey == "jei_clear") return@filterNot true

            // A label can survive even after its editor button has been deleted.
            // Check whether the label center lies on a painted tile of the old search layer.
            if (searchLayer != null) {
                val localX = label.x + label.width / 2 - searchLayer.offsetX
                val localY = label.y + label.height / 2 - searchLayer.offsetY
                if (localX >= 0 && localY >= 0) {
                    val row = searchLayer.rows.getOrNull(localY / searchLayer.cellH)
                    if (row?.getOrNull(localX / searchLayer.cellW)?.let { it != ' ' } == true)
                        return@filterNot true
                }
            }

            // Covers newer editor exports where the entire old search layer was removed
            // but its two standalone labels remained in the editor's label list.
            label.y >= itemGrid.y + itemGrid.rows * 18 &&
                (label.text.equals("Search...", ignoreCase = true) ||
                 label.text.equals("x", ignoreCase = true))
        }
    }

    private fun createPart(name: String, originX: Int, sources: List<TemplateLayer>,
                           mainField: Tileset, subField: Tileset, actions: Map<String, BrowserAction>): GridComponent =
        gridComponent("dialo_gui:imported_$name") {
            // Every visual layer is drawn from its original PNG/tileset, never
            // from a precomposited inventory/JEI panel or a screenshot strip.
            val brushFont = Key.key("dialo_gui:editor_brushes")
            for (source in sources) {
                val controls = source.buttons.mapIndexed { i, btn ->
                    require(btn.key in actions) { "Unsupported JEI button key in editor project: ${btn.key}" }
                    val token = (0xF000 + i).toChar() // private per-layer paint token
                    Triple(btn, token, actions.getValue(btn.key))
                }
                val painted = source.rows.map(String::toCharArray).toMutableList()
                val originalForToken = mutableMapOf<Char, Char>()
                for ((btn, token, _) in controls) {
                    require(btn.x >= 0 && btn.y >= 0 && btn.columns > 0 && btn.rows > 0)
                    for (y in btn.y until btn.y + btn.rows) for (x in btn.x until btn.x + btn.columns) {
                        val old = painted.getOrNull(y)?.getOrNull(x)
                            ?: error("Button ${btn.key} is outside layer ${source.name}")
                        require(old == 'M' || old == 'S') { "Button ${btn.key} must cover a field tile (found $old)" }
                        val previous = originalForToken.putIfAbsent(token, old)
                        require(previous == null || previous == old) { "Button ${btn.key} spans incompatible tile families" }
                        painted[y][x] = token
                    }
                }

                val left = painted.mapNotNull { row -> row.indexOfFirst { it != ' ' }.takeIf { it >= 0 } }.minOrNull() ?: 0
                val rowStrings = painted.map { String(it).drop(left).trimEnd(' ') }
                    .dropLastWhile { it.isEmpty() }
                if (rowStrings.isEmpty()) continue

                layer {
                    id = source.name
                    defaultCharWidth = source.cellW
                    rowHeight = source.cellH
                    renderWidth = source.renderW
                    renderHeight = source.renderH
                    offsetX = source.offsetX + left * source.cellW - originX
                    offsetY = source.offsetY
                    structure(*rowStrings.toTypedArray())
                    if (rowStrings.any { 'M' in it }) autoTile('M', mainField)
                    if (rowStrings.any { 'S' in it }) autoTile('S', subField)
                    for ((char, brush) in brushes) {
                        if (rowStrings.any { char in it }) {
                            ingredient(char, Component.text(brush.glyph.toString())
                                .font(brushFont).shadowColor(ShadowColor.none()))
                            // Match editor textureSize()/drawLayers(): every custom
                            // brush uses its configured size, centered in the cell.
                            // This includes 18px slots/arrows and the 52x72 preview.
                            renderSize(char, brush.width, brush.height)
                        }
                    }
                    for ((btn, token, state) in controls) {
                        val base = if (originalForToken[token] == 'M') mainField else subField
                        autoTile(token, ClickableTileset(base, state, btn.label))
                    }
                }
                for ((btn, _, state) in controls) {
                    val top = source.offsetY + btn.y * source.cellH
                    val bottom = top + btn.rows * source.cellH
                    val x = source.offsetX + btn.x * source.cellW - originX
                    val width = btn.columns * source.cellW
                    if (interactionMode == GridInteractionMode.REGIONS) {
                        hitRegion(btn.key, x, top, width, bottom - top,
                            enabled = state.enabled, click = state.click,
                            hover = net.kyori.adventure.text.event.HoverEvent.showText(Component.text(btn.label)))
                        continue
                    }
                    // Hover/click coverage on the extra text lines that overlap the
                    // actual tile rectangle, including a footer at y=280.
                    for (row in maxOf(0, top / 18 - 1)..(bottom / 18 + 1)) {
                        if (row * 18 + 9 < bottom && row * 18 + 18 > top) {
                            hitbox(row, x, width) { c -> style(c, state, btn.label) }
                        }
                    }
                }
            }
        }

    fun labelAction(label: TemplateLabel, actions: Map<String, BrowserAction>): BrowserAction? =
        label.actionKey?.let(actions::get)

    private class ClickableTileset(
        private val base: Tileset, private val state: BrowserAction, private val tooltip: String
    ) : Tileset {
        override fun getTile(n: Boolean, w: Boolean, e: Boolean, s: Boolean,
                             nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean): Component =
            style(base.getTile(n, w, e, s, nw, ne, sw, se), state, tooltip)
    }

    companion object {
        private const val PROJECT_RESOURCE = "dialo_gui/demo-layout/inventory_jei_project.json"
        // "A" tokens are *positions*, not sprites. They must never be painted as
        // static artwork or emitted into a bitmap font.
        private val LIVE_INVENTORY_LAYERS = setOf(
            "Inventory / Inventory Items", "Inventory / Hotbar Items",
            "Inventory / Armor Items", "Inventory / Offhand Item"
        )
        private fun style(c: Component, state: BrowserAction, tooltip: String): Component =
            c.clickEvent(if (state.enabled) state.click else null).hoverEvent(Component.text(tooltip))

        fun load(): ImportedJeiProjectLayout {
            val stream = ImportedJeiProjectLayout::class.java.classLoader.getResourceAsStream(PROJECT_RESOURCE)
                ?: error("Missing bundled JEI editor layout: $PROJECT_RESOURCE")
            val root = stream.bufferedReader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
            require(root["version"].asInt == 3) { "Expected a DialoGui v3 editor project" }
            val screens = root.getAsJsonArray("screens")
            require(screens.size() == 1) { "JEI runtime expects exactly one combined editor screen" }
            val screen = screens[0].asJsonObject
            val data = screen.getAsJsonObject("data") ?: error("Missing editor screen data")
            val brushMap = linkedMapOf<Char, Brush>()
            for (brush in root.getAsJsonArray("customBrushes")) {
                val b = brush.asJsonObject
                val char = b["char"].asString.single()
                val glyph = b["assignedUnicode"].asString.single()
                val width = b["width"].asInt
                val height = b["height"].asInt
                require(width in 1..512 && height in 1..512) { "Invalid imported brush dimensions" }
                require(char != 'M' && char != 'S' && char != ' ') { "Reserved grid brush token: $char" }
                require(brushMap.put(char, Brush(glyph, width, height)) == null) { "Duplicate grid brush token: $char" }
            }
            val layerList = mutableListOf<TemplateLayer>()
            val liveInventoryLayers = linkedMapOf<String, TemplateLayer>()
            var itemLayer: TemplateLayer? = null
            for (element in data.getAsJsonArray("layers")) {
                val l = element.asJsonObject
                if (l.has("visible") && !l["visible"].asBoolean) continue
                val name = l["name"].asString
                val parsed = TemplateLayer(
                    name,
                    l.getAsJsonArray("grid").map { row -> row.asJsonArray.joinToString("") { it.asString } },
                    l["cellW"].asInt, l["cellH"].asInt,
                    l["renderW"].asInt, l["renderH"].asInt,
                    l["offsetX"].asInt, l["offsetY"].asInt,
                    l.getAsJsonArray("buttons")?.map { el ->
                        val b = el.asJsonObject
                        TemplateButton((b.getAsJsonObject("action") ?: error("Button lacks an action"))["key"].asString,
                            b["name"].asString, b["x"].asInt, b["y"].asInt,
                            b["w"].asInt, b["h"].asInt)
                    } ?: emptyList()
                )
                require(parsed.cellW > 0 && parsed.cellH > 0 && parsed.renderW > 0 && parsed.renderH > 0)
                require(parsed.rows.size <= 128 && parsed.rows.all { it.length <= 128 })
                when (name) {
                    "JEI / JEI items" -> {
                        require(itemLayer == null) { "Duplicate JEI item layer" }
                        itemLayer = parsed
                    }
                    in LIVE_INVENTORY_LAYERS -> {
                        require(liveInventoryLayers.put(name, parsed) == null) { "Duplicate live item layer: $name" }
                    }
                    else -> layerList.add(parsed)
                }
            }
            val item = itemLayer ?: error("Missing JEI / JEI items layer")
            val occupied = item.rows.flatMapIndexed { y, row -> row.mapIndexedNotNull { x, c ->
                if (c == ' ') null else x to y
            } }
            require(occupied.isNotEmpty()) { "JEI item layer has no icons" }
            val firstColumn = occupied.minOf { it.first }
            val firstRow = occupied.minOf { it.second }
            val cols = occupied.maxOf { it.first } - firstColumn + 1
            val rows = occupied.maxOf { it.second } - firstRow + 1
            require(occupied.toSet() == (0 until rows).flatMap { dy ->
                (0 until cols).map { dx -> (firstColumn + dx) to (firstRow + dy) }
            }.toSet()) { "JEI item cells must form a contiguous rectangle" }
            require(item.cellW == 18 && item.cellH == 18 && item.renderW == 16 && item.renderH == 16) {
                "The live icon provider currently requires 18px slots and 16px icons"
            }
            // "I" is the visual item-slot brush from the editor. Reuse the exact
            // imported position of each existing slot instead of inventing a layout.
            fun region(name: String, expectedColumns: Int, expectedRows: Int): ItemGrid {
                val source = layerList.singleOrNull { it.name == name }
                    ?: error("Missing player inventory layer: $name")
                require(source.cellW == 18 && source.cellH == 18) {
                    "$name must use 18px inventory slots"
                }
                val occupied = source.rows.flatMapIndexed { y, row -> row.mapIndexedNotNull { x, c ->
                    if (c == 'I') x to y else null
                } }
                require(occupied.size == expectedColumns * expectedRows) {
                    "$name must contain ${expectedColumns * expectedRows} 'I' slots, found ${occupied.size}"
                }
                val left = occupied.minOf { it.first }
                val top = occupied.minOf { it.second }
                require(occupied.toSet() == (0 until expectedRows).flatMap { dy ->
                    (0 until expectedColumns).map { dx -> (left + dx) to (top + dy) }
                }.toSet()) { "$name must contain a rectangular slot region" }
                return ItemGrid(source.offsetX + left * source.cellW,
                    source.offsetY + top * source.cellH,
                    expectedColumns, expectedRows, 16, 16)
            }
            // Preserve the four item-overlay layers from the uploaded editor file.
            // Every placeholder must sit precisely on its corresponding slot.
            // The slot background and live icon remain different runtime elements.
            require(liveInventoryLayers.keys == LIVE_INVENTORY_LAYERS) {
                "Missing live inventory item overlays: ${LIVE_INVENTORY_LAYERS - liveInventoryLayers.keys}"
            }
            fun liveRegion(name: String, slotsName: String, columns: Int, rows: Int): ItemGrid {
                val source = liveInventoryLayers.getValue(name)
                require(source.cellW == 18 && source.cellH == 18 &&
                    source.renderW == 16 && source.renderH == 16) {
                    "$name must contain 18px cells with 16px live item icons"
                }
                val occupied = source.rows.flatMapIndexed { y, row ->
                    row.mapIndexedNotNull { x, token ->
                        when (token) {
                            'A' -> x to y
                            ' ' -> null
                            else -> error("Unexpected token '$token' in $name; only A placeholders are valid")
                        }
                    }
                }
                require(occupied.size == columns * rows) { "$name has ${occupied.size} items, expected ${columns * rows}" }
                val x0 = occupied.minOf { it.first }
                val y0 = occupied.minOf { it.second }
                require(occupied.toSet() == (0 until rows).flatMap { dy ->
                    (0 until columns).map { dx -> (x0 + dx) to (y0 + dy) }
                }.toSet()) { "$name must have a rectangular placeholder region" }
                val itemRegion = ItemGrid(source.offsetX + x0 * source.cellW,
                    source.offsetY + y0 * source.cellH, columns, rows, source.renderW, source.renderH)
                val slotRegion = region(slotsName, columns, rows)
                require(itemRegion.x == slotRegion.x && itemRegion.y == slotRegion.y) {
                    "Live items in $name do not align with their slots in $slotsName"
                }
                return itemRegion
            }
            val inventorySlots = InventorySlots(
                armor = liveRegion("Inventory / Armor Items", "Inventory / Armor Slots", 1, 4),
                offhand = liveRegion("Inventory / Offhand Item", "Inventory / Offhand Slot", 1, 1),
                storage = liveRegion("Inventory / Inventory Items", "Inventory / Inventory", 9, 3),
                hotbar = liveRegion("Inventory / Hotbar Items", "Inventory / Hotbar", 9, 1)
            )
            val labelData = data.getAsJsonArray("labels")
            val labels = labelData.map { element ->
                val l = element.asJsonObject
                val x = l["x"].asInt
                val y = l["y"].asInt
                val w = l["maxW"].asInt
                val h = l["h"].asInt
                val callback = layerList.flatMap { layer -> layer.buttons.map { layer to it } }.firstOrNull { (layer, b) ->
                    val bx = layer.offsetX + b.x * layer.cellW
                    val by = layer.offsetY + b.y * layer.cellH
                    val centerX = x + w / 2
                    val centerY = y + h / 2
                    centerX >= bx && centerX < bx + b.columns * layer.cellW &&
                        centerY >= by && centerY < by + b.rows * layer.cellH
                }?.second?.key
                val align = when (l["align"].asString.lowercase()) {
                    "left" -> GridAlignment.LEFT
                    "right" -> GridAlignment.RIGHT
                    else -> GridAlignment.CENTER
                }
                val color = TextColor.fromHexString(l["color"].asString) ?: TextColor.color(0xffffff)
                TemplateLabel(l["text"].asString, x, y, w, h, align, color, callback)
            }
            val title = data.getAsJsonObject("dialog")?.getAsJsonObject("title")?.get("text")?.asString
                ?: "Inventory + JEI"
            return ImportedJeiProjectLayout(layerList, labels,
                ItemGrid(item.offsetX + firstColumn * item.cellW,
                    item.offsetY + firstRow * item.cellH,
                    cols, rows, item.renderW, item.renderH),
                inventorySlots, brushMap, title)
        }
    }
}
