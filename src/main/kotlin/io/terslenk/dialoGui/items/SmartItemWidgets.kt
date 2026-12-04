package io.terslenk.dialoGui.items

import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridWidgets
import io.terslenk.dialoGui.layout.GridInteractionMode
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.TextColor

/** Adapter preserves the existing 18px slot geometry, row fonts and blank inventory holes. */
fun <T> GridWidgets.smartItemGrid(
    x: Int, y: Int, columns: Int, rows: Int, items: List<ResolvedItem<T>?>, icons: IconProvider,
    onClick: (ResolvedItem<T>) -> ClickEvent<*>? = { null },
    iconAtRow: ((String, Int) -> Component?)? = null
) {
    require(columns > 0 && rows > 0 && items.size <= columns.toLong() * rows)
    require(items.filterNotNull().all { it.context.parent.columns == columns && it.context.parent.rows == rows })
    require(items.withIndex().all { (index, item) -> item == null || item.context.slotIndex == index })
    require(items.filterNotNull().map { it.context.parent }.distinct().size <= 1) { "Grid items must belong to one parent instance" }
    val byId = items.filterNotNull().associateBy { it.context.id }
    require(byId.size == items.count { it != null })
    val mappedIcons = object : IconProvider {
        override fun icon(id: String): Component? = byId[id]?.let { item ->
            item.appearance.iconId?.let(icons::icon)?.color(TextColor.color(item.appearance.tint))
        }
        override fun advance(icon: Component): Float = icons.advance(icon)
        override fun translate(icon: Component, pixels: Int): Component = icons.translate(icon, pixels)
    }
    val rowIcon: ((String, Int) -> Component?)? = if (iconAtRow == null) null else { id, row ->
        byId[id]?.let { item -> item.appearance.iconId?.let { iconAtRow(it, row) }
            ?.color(TextColor.color(item.appearance.tint)) }
    }
    // Same-z grids remain a single independent layer (including empty inventory overlays).
    val levels = items.filterNotNull().map { it.context.zIndex }.distinct().sorted().ifEmpty { listOf(0) }
    for (level in levels) {
        val tokens = items.map { item -> item?.takeIf { it.context.zIndex == level }?.context?.id ?: "" }
        itemGrid(x, y, columns, rows, tokens, mappedIcons,
            onClick = { id -> byId[id]?.takeIf { it.context.enabled }?.let(onClick) },
            iconAtRow = rowIcon, zIndex = level,
            tooltip = { id -> HoverEvent.showText(byId.getValue(id).appearance.tooltip) })
    }
}

/** Optional item backplates; each is a PNG/atlas glyph, never a flattened screen image. */
fun <T> GridBuilder.smartItemBackgrounds(x: Int, y: Int, items: List<ResolvedItem<T>?>, assets: UiAssets,
                                        cellSize: Int = 18, onClick: (ResolvedItem<T>) -> ClickEvent<*>? = { null }) {
    require(cellSize > 0)
    items.filterNotNull().forEach { item ->
        val background = item.appearance.background ?: return@forEach
        tile(Tile(item.context.id, background, zIndex = item.context.zIndex),
            x + item.context.column * cellSize, y + item.context.row * cellSize,
            cellSize, cellSize, assets, item.context.neighborMask, item.appearance.tint)
        if (item.appearance.iconId == null) {
            require(interactionMode == GridInteractionMode.REGIONS) { "Sprite-only items require region interaction" }
            hitRegion("smart-${hitRegions.size}", x + item.context.column * cellSize, y + item.context.row * cellSize,
                cellSize, cellSize, enabled = item.context.enabled,
                click = if (item.context.enabled) onClick(item) else null,
                hover = HoverEvent.showText(item.appearance.tooltip))
        }
    }
}

/** Decorative tiles have no session, callback scope or tooltip region. */
fun GridBuilder.tile(tile: Tile, x: Int, y: Int, width: Int, height: Int, assets: UiAssets,
                     neighborMask: Int = 0, tint: Int = 0xffffff) {
    require(width > 0 && height > 0)
    if (!tile.visible) return
    layer {
        id = "tile:${tile.id}"
        offsetX = x; offsetY = y
        defaultCharWidth = width; rowHeight = height
        renderWidth = width; renderHeight = height
        zIndex = tile.zIndex
        structure("T")
        ingredient('T', tile.sprite.resolve(assets, neighborMask).color(TextColor.color(tint)))
    }
}
