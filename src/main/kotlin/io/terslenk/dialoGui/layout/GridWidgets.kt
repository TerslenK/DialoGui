package io.terslenk.dialoGui.layout

import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.core.UiFont
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.TextColor
import java.util.zip.ZipOutputStream
import kotlin.math.floor
import kotlin.math.ceil

/** Collects label fonts while screens are built. Write these resources after preparing every layout. */
class WidgetFonts(private val tileAscent: Int) {
    private val fonts = linkedMapOf<Int, UiFont>()

    internal fun centered(tileShift: Int, height: Int): UiFont {
        val shift = UiFont.centeredShift(tileAscent, tileShift, height)
        return fonts.getOrPut(shift) { UiFont(shift) }
    }

    internal fun atTop(y: Int): UiFont {
        val shift = y + 7 - tileAscent
        return fonts.getOrPut(shift) { UiFont(shift) }
    }

    internal fun translate(component: Component, pixels: Int): Component {
        val key = component.font() ?: error("Widget label lacks a font")
        require(key.namespace() == "dialo_gui" && key.value().startsWith("ui/shift_"))
        val shift = Math.addExact(key.value().removePrefix("ui/shift_").toInt(), pixels)
        require(shift >= -1) { "Label translation would exceed the native font ascent" }
        val font = fonts.getOrPut(shift) { UiFont(shift) }
        return component.font(font.key)
    }

    fun writeResources(zip: ZipOutputStream) = fonts.values.forEach { it.writeResources(zip) }
}

/**
 * Pixel-positioned widgets for 18px grids. The layer-major path uses absolute
 * vertical font positioning. GLYPHS mode retains glyph events and row-major
 * spacer hitboxes; REGIONS mode registers separate button/item rectangles.
 */
fun GridBuilder.widgets(fonts: WidgetFonts, block: GridWidgets.() -> Unit) {
    require(rowHeight == 18) { "Widgets require an 18px grid" }
    GridWidgets(this, fonts).apply(block).emit()
}

/** Font shift needed for a pre-baked icon whose top is [y] in an 18px grid. */
fun iconShift(y: Int, size: Int = 16): Int = y % 18 + (size - 18) / 2

class GridWidgets internal constructor(val grid: GridBuilder, private val fonts: WidgetFonts) {
    private val controls = mutableListOf<() -> Unit>()
    private val backgrounds = mutableListOf<() -> Unit>()
    private val foregrounds = mutableListOf<() -> Unit>()

    fun panel(x: Int, y: Int, columns: Int, rows: Int, tiles: Tileset, tileSize: Int = 20) {
        require(y >= 0 && columns > 0 && rows > 0 && tileSize > 0)
        backgrounds += {
            grid.layer {
                offsetX = x
                offsetY = y
                defaultCharWidth = tileSize
                rowHeight = tileSize
                renderWidth = tileSize
                renderHeight = tileSize
                structure(*Array(rows) { "J".repeat(columns) })
                autoTile('J', tiles)
            }
            // A displaced background still needs enough text rows to reserve its visible height.
            grid.layer { structure(*Array((y + rows * tileSize + 17) / 18) { "" }) }
        }
    }

    /** One shared click event is applied to every tile, label, and extra hitbox line. */
    fun button(
        x: Int, y: Int, columns: Int, tiles: Tileset, text: String, tooltip: String,
        click: ClickEvent<*>?, enabled: Boolean = true, tileSize: Int = 20,
        align: GridAlignment = GridAlignment.CENTER, padding: Int = 0,
        color: TextColor = TextColor.color(0xffffff)
    ) {
        require(y >= 0 && columns > 0 && tileSize == 20) { "Buttons currently use 20px tiles" }
        val width = columns * tileSize
        val row = (y + 17) / 18
        val style: (Component) -> Component = { component ->
            val styled = component.clickEvent(if (enabled) click else null)
                .hoverEvent(Component.text(tooltip))
            if (enabled) styled else styled.color(TextColor.color(0x666666))
        }
        controls += {
            grid.layer {
                offsetX = x
                offsetY = y - row * 18
                defaultCharWidth = tileSize
                renderWidth = tileSize
                renderHeight = tileSize
                structure(*Array(row) { "" }, "B".repeat(columns))
                autoTile('B', StyledTileset(tiles, style))
            }
            // Cover the extra text lines on either side of a tile shifted off its baseline.
            if (grid.interactionMode == GridInteractionMode.REGIONS) {
                grid.hitRegion("button-${grid.hitRegions.size}", x, y, width, tileSize,
                    enabled = enabled, click = click, hover = HoverEvent.showText(Component.text(tooltip)))
            } else for (hitRow in y / 18..row) grid.hitbox(hitRow, x, width, style)
        }
        label(x, y, width, text, tileSize, align, padding, color, style)
    }

    fun label(
        x: Int, y: Int, width: Int, text: String, height: Int = 20,
        align: GridAlignment = GridAlignment.CENTER, padding: Int = 0,
        color: TextColor = TextColor.color(0xffffff),
        style: (Component) -> Component = { it },
        shadow: Boolean = false
    ) {
        require(y >= 0 && width > 0 && height > 0 && padding >= 0 && padding * 2 < width)
        val row = if (grid.renderOrder == GridRenderOrder.LAYER_MAJOR) 0 else (y + 17) / 18
        val font = fonts.centered(y - row * 18 + (height - 18) / 2, height)
        val fitted = font.fit(text, (width - padding * 2).toFloat())
        foregrounds += {
            grid.layer {
                offsetX = x + padding
                defaultCharWidth = width - padding * 2
                alignment = align
                measureWidth = font::advance
                widgetBounds = GridBounds(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
                translateWidget = fonts::translate
                structure(*Array(row) { "" }, "T")
                val base = if (shadow) Component.text(fitted).font(font.key).color(color)
                    else font.text(fitted, color)
                ingredient('T', style(base))
            }
        }
    }

    /** Place an 8px label at its editor coordinates, without button-centering adjustments. */
    fun labelAt(
        x: Int, y: Int, width: Int, text: String,
        align: GridAlignment = GridAlignment.LEFT,
        color: TextColor = TextColor.color(0xffffff),
        style: (Component) -> Component = { it }
    ) {
        require(grid.renderOrder == GridRenderOrder.LAYER_MAJOR) { "Absolute labels require layer-major rendering" }
        require(y >= 0 && width > 0)
        val font = fonts.atTop(y)
        val fitted = font.fit(text, width.toFloat())
        val advance = font.width(fitted)
        // The browser floors centered text offsets to whole GUI pixels.
        val inset = when (align) {
            GridAlignment.LEFT -> 0f
            GridAlignment.CENTER -> floor((width - advance) / 2f)
            GridAlignment.RIGHT -> width - advance
        }
        foregrounds += {
            grid.layer {
                offsetX = x + inset
                defaultCharWidth = maxOf(1, ceil(advance).toInt())
                alignment = GridAlignment.LEFT
                measureWidth = font::advance
                widgetBounds = GridBounds(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + 8).toFloat())
                translateWidget = fonts::translate
                // Y is baked into the font; blank rows reserve its actual body height.
                structure("T", *Array((y + 7) / 18) { "" })
                ingredient('T', style(font.text(fitted, color)))
            }
        }
    }

    /** Resolve each icon once and use the same component for drawing and tooltip coverage. */
    fun itemGrid(
        x: Int, y: Int, columns: Int, rows: Int, ids: List<String>, icons: IconProvider,
        onClick: (String) -> ClickEvent<*>? = { null },
        iconAtRow: ((String, Int) -> Component?)? = null,
        zIndex: Int = 0, tooltip: (String) -> HoverEvent<*>
    ) {
        require(y >= 0 && columns > 0 && rows > 0 && columns.toLong() * rows <= 0x1800)
        require(ids.size <= columns * rows)
        val firstRow = if (grid.renderOrder == GridRenderOrder.LAYER_MAJOR) 0 else y / 18
        val glyphs = ids.mapIndexed { index, id ->
            val icon = if (iconAtRow == null) icons.icon(id) else iconAtRow(id, index / columns)
            icon?.hoverEvent(tooltip(id))?.clickEvent(onClick(id))
        }
        foregrounds += {
            grid.layer {
                this.zIndex = zIndex
                offsetX = x
                // For layer-major rendering, row-specific icon fonts already encode
                // absolute Y. Never double-apply that offset in the grid layer.
                offsetY = if (grid.renderOrder == GridRenderOrder.LAYER_MAJOR) 0 else y - firstRow * 18
                defaultCharWidth = 18
                renderWidth = 16
                renderHeight = 16
                measureWidth = icons::advance
                widgetBounds = GridBounds(x.toFloat(), y.toFloat(), (x + columns * 18).toFloat(), (y + rows * 18).toFloat())
                translateWidget = icons::translate
                structure(*Array(firstRow) { "" }, *Array(rows) { r ->
                    buildString {
                        repeat(columns) { c ->
                            val index = r * columns + c
                            append(if (glyphs.getOrNull(index) == null) ' ' else '\uE000' + index)
                        }
                    }
                })
                glyphs.forEachIndexed { index, glyph -> if (glyph != null) ingredient('\uE000' + index, glyph) }
            }
            glyphs.forEachIndexed { index, glyph ->
                if (glyph != null) {
                    if (grid.interactionMode == GridInteractionMode.REGIONS) {
                        grid.hitRegion("item-${grid.hitRegions.size}",
                            x + index % columns * 18, y + index / columns * 18, 18, 18,
                            click = glyph.clickEvent(), hover = glyph.hoverEvent())
                    } else grid.hitbox(firstRow + index / columns, x + index % columns * 18, 18) {
                        it.hoverEvent(glyph.hoverEvent()).clickEvent(glyph.clickEvent())
                    }
                }
            }
        }
    }

    internal fun emit() {
        controls.forEach { it() }
        backgrounds.forEach { it() }
        foregrounds.forEach { it() }
    }
}

private class StyledTileset(private val base: Tileset, private val style: (Component) -> Component) : Tileset {
    override fun getTile(n: Boolean, w: Boolean, e: Boolean, s: Boolean,
                         nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean): Component =
        style(base.getTile(n, w, e, s, nw, ne, sw, se))
}
