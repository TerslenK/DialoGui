package io.terslenk.dialoGui.assets

import net.kyori.adventure.text.Component

/**
 * Supplies the icon glyph for an item id (e.g. "minecraft:diamond_sword"), or null if there is none.
 * An icon must be a Component using a bitmap font, because a dialog body can't draw item models.
 */
fun interface IconProvider {
    fun icon(id: String): Component?

    /** Cursor advance of a component returned by [icon]. */
    fun advance(icon: Component): Float = 17f

    /** Translate an already positioned glyph when its parent component moves vertically. */
    fun translate(icon: Component, pixels: Int): Component {
        require(pixels == 0) { "This icon provider does not support translated GUI instances" }
        return icon
    }
}

