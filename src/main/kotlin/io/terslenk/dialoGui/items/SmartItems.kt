package io.terslenk.dialoGui.items

import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.dialog.DialogCallbackScope
import io.terslenk.dialoGui.dialog.DialogEvent
import io.terslenk.dialoGui.layout.TileNeighbors
import io.terslenk.dialoGui.layout.getTile
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import java.util.UUID

/** Shared lightweight identity/visibility contract; tiles do not allocate callbacks. */
sealed interface UiElement {
    val id: String
    val visible: Boolean
    val zIndex: Int
}

sealed interface ItemSprite {
    data class Texture(val assetId: String) : ItemSprite
    data class Atlas(val assetId: String, val index: Int) : ItemSprite
    data class Connected(val assetId: String) : ItemSprite
}

fun ItemSprite.resolve(assets: UiAssets, neighborMask: Int = 0): Component = when (this) {
    is ItemSprite.Texture -> assets.texture(assetId)
    is ItemSprite.Atlas -> assets.sprite(assetId, index)
    is ItemSprite.Connected -> assets.tileset(assetId).getTile(neighborMask)
}

data class Tile(override val id: String, val sprite: ItemSprite, override val visible: Boolean = true,
                override val zIndex: Int = 0) : UiElement {
    init { require(id.isNotBlank()) }
}

data class ItemParent(val id: String, val instanceId: UUID, val columns: Int, val rows: Int, val itemCount: Int)

/** index counts visible items; slotIndex/row/column retain holes in a sparse inventory. */
data class ItemContext<T>(val id: String, val index: Int, val slotIndex: Int, val row: Int, val column: Int,
                          val zIndex: Int, val neighborMask: Int, val selected: Boolean, val enabled: Boolean,
                          val parent: ItemParent, val data: T) {
    val parentId: String get() = parent.id
}

data class ItemAppearance(val iconId: String? = null, val background: ItemSprite? = null,
                          val tint: Int = 0xffffff, val tooltip: Component = Component.empty())
enum class ItemAction { ACTIVATE }
data class UiItemClick<T>(val context: ItemContext<T>, val event: DialogEvent<ItemAction, Unit>)

data class GuiItem<T>(override val id: String, val data: T, val selected: Boolean = false,
                      val enabled: Boolean = true, override val visible: Boolean = true,
                      override val zIndex: Int = 0, val connectionGroup: String? = "items",
                      val onClick: ((UiItemClick<T>) -> Unit)? = null) : UiElement {
    init { require(id.isNotBlank()) }
}

data class ResolvedItem<T>(val context: ItemContext<T>, val appearance: ItemAppearance)

/**
 * One model/cache per GUI instance. Providers must depend only on immutable context data.
 * Resolve on the UI owner thread. Re-rendering still replaces a whole Paper dialog; only
 * provider evaluation is incremental. Entries removed from the layout are evicted.
 */
class SmartItems<T>(val parentId: String, val columns: Int, val rows: Int,
                    private val sprite: (ItemContext<T>) -> ItemAppearance) {
    val instanceId: UUID = UUID.randomUUID()
    private var cached = emptyMap<String, ResolvedItem<T>>()
    private var current = emptyMap<String, GuiItem<T>>()
    var evaluations: Int = 0
        private set
    init { require(parentId.isNotBlank() && columns > 0 && rows > 0 && columns.toLong() * rows <= 0x1800) }

    fun resolve(slots: List<GuiItem<T>?>): List<ResolvedItem<T>?> {
        require(slots.size <= columns * rows)
        val entries = slots.filterNotNull()
        require(entries.map { it.id }.distinct().size == entries.size) { "Duplicate stable item ID" }
        val visible = slots.map { it?.takeIf { item -> item.visible } }
        val parent = ItemParent(parentId, instanceId, columns, rows, visible.count { it != null })
        val next = linkedMapOf<String, ResolvedItem<T>>()
        var index = 0
        val result = visible.mapIndexed { slot, item ->
            if (item == null) null else {
                val row = slot / columns; val column = slot % columns
                fun neighbor(dx: Int, dy: Int): Boolean {
                    val x = column + dx; val y = row + dy
                    if (x !in 0 until columns || y !in 0 until rows || item.connectionGroup == null) return false
                    val other = visible.getOrNull(y * columns + x) ?: return false
                    return other.connectionGroup == item.connectionGroup
                }
                val mask = TileNeighbors.mask(neighbor(0, -1), neighbor(-1, 0), neighbor(1, 0), neighbor(0, 1),
                    neighbor(-1, -1), neighbor(1, -1), neighbor(-1, 1), neighbor(1, 1))
                val context = ItemContext(item.id, index++, slot, row, column, item.zIndex, mask,
                    item.selected, item.enabled, parent, item.data)
                val resolved = cached[item.id]?.takeIf { it.context == context }
                    ?: ResolvedItem(context, sprite(context)).also { evaluations++ }
                next[item.id] = resolved
                resolved
            }
        }
        // Publish atomically after all providers succeed; a failed render cannot leave half a frame.
        cached = next
        current = entries.associateBy { it.id }
        return result
    }

    fun click(id: String, scope: DialogCallbackScope?): ClickEvent<*>? {
        val item = current[id] ?: return null
        if (!item.visible || !item.enabled || item.onClick == null || id !in cached) return null
        return scope?.click(ItemAction.ACTIVATE, id) { dispatch(id, it) }
    }

    internal fun dispatch(id: String, event: DialogEvent<ItemAction, Unit>) {
        val item = current[id] ?: return
        val resolved = cached[id] ?: return
        if (item.visible && item.enabled) item.onClick?.invoke(UiItemClick(resolved.context, event))
    }

    /** Call when a provider's external resource dependency changes; prefer passing it as data. */
    fun invalidate() { cached = emptyMap() }
}
