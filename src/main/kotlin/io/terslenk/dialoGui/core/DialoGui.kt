package io.terslenk.dialoGui.core

import io.papermc.paper.dialog.Dialog
import io.terslenk.dialoGui.layout.Tileset
import io.terslenk.dialoGui.dialog.DialogBuilder
import net.kyori.adventure.text.Component

/**
 * The primary context and configuration for DialoGui.
 * Implementing this interface allows you to provide your own font metrics and translation logic.
 */
interface DialoGuiContext {
    /**
     * Measure a component's horizontal cursor advance in GUI pixels, including font spacing.
     * This may differ from its visible width or the tile rectangle passed to [renderTile].
     */
    fun measureWidth(component: Component, lang: String = "en_us"): Float
    
    /**
     * Function to generate a translation/movement component (e.g. using a negative space font).
     */
    fun move(pixels: Float): Component

    /**
     * Transparent bitmap glyph with a 1px advance and a 1x9px quad at the text-line top.
     * REGIONS uses it to retain client bounds on otherwise space-only interaction lines.
     * A space-provider glyph is insufficient: it contributes no rendered bounds in 26.3.
     */
    fun interactionLineAnchor(): Component =
        error("Region interactions require a transparent bitmap line anchor in the font context")
    
    /**
     * Default tileset to use if no other is specified.
     */
    val defaultTileset: Tileset? get() = null

    /**
     * Function to vertically shift a component by a specific number of pixels.
     * This usually involves mapping the text to a different Unicode character that has a modified
     * 'ascent' value in the resource pack's font.json.
     * 
     * Defaults to returning the component unmodified if vertical shifting is not supported.
     */
    fun shiftVertically(component: Component, pixels: Int): Component {
        return component
    }

    /**
     * Select a rendered variant. Width/height describe the tile rectangle, not its cursor advance.
     * Override this to support custom dimensions or offsets that cannot be represented as an [Int].
     */
    fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float): Component {
        require(width == null && height == null) { "This context does not support custom tile sizes" }
        val integerOffset = offsetY.toInt()
        require(offsetY.toDouble() == integerOffset.toDouble()) {
            "This context supports only integer vertical offsets within the Int range"
        }
        return shiftVertically(component, integerOffset)
    }
}

/**
 * Entry point for building dialogs using the DialoGui library.
 * Provide an instance of [DialoGuiContext] to configure font metrics and spacing.
 */
class DialoGui(val context: DialoGuiContext) {

    /**
     * Starts building a new dialog with this configuration context.
     * 
     * @param title The dialog title.
     * @param builder The DSL block to configure the dialog.
     * @return The built Dialog.
     */
    fun buildDialog(title: Component, builder: DialogBuilder.() -> Unit): Dialog {
        return DialogBuilder(context, title).apply(builder).build()
    }
}
