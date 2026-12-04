package io.terslenk.dialoGui.assets

import io.terslenk.dialoGui.core.DialoGuiContext
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.TextDecoration
import kotlin.math.roundToInt

internal class AssetFontContext(private val assets: UiAssets, private val base: DialoGuiContext) : DialoGuiContext {
    override val defaultTileset get() = base.defaultTileset
    override fun move(pixels: Float) = base.move(pixels)
    override fun interactionLineAnchor() = base.interactionLineAnchor()
    override fun measureWidth(component: Component, lang: String): Float = measure(component, null, false, lang)

    private fun measure(node: Component, inherited: Key?, bold: Boolean, lang: String): Float {
        val font = node.font() ?: inherited
        val isBold = when (node.decoration(TextDecoration.BOLD)) {
            TextDecoration.State.TRUE -> true
            TextDecoration.State.FALSE -> false
            else -> bold
        }
        val variant = assets.fonts[font]
        val own = if (variant != null && node is TextComponent) node.content().sumOf { char ->
            val index = char.code - 0xE000
            require(index in variant.metrics.indices) { "Unknown glyph in asset font $font" }
            (variant.metrics[index].advance + if (isBold) 1f else 0f).toDouble()
        }.toFloat() else base.measureWidth(node.children(emptyList()).font(font), lang)
        return own + node.children().sumOf { measure(it, font, isBold, lang).toDouble() }.toFloat()
    }

    override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float): Component {
        require(offsetY.isFinite() && offsetY in -4096f..4096f)
        return restyle(component, width, height, offsetY.roundToInt(), null)
    }
    override fun shiftVertically(component: Component, pixels: Int): Component = restyle(component, null, null, pixels, null)

    private fun restyle(node: Component, width: Int?, height: Int?, shift: Int, inherited: Key?): Component {
        val font = node.font() ?: inherited
        val variant = assets.fonts[font]
        val leaf = node.children(emptyList()).font(font)
        val styled = if (variant != null) {
            leaf.font(assets.variant(variant.spec.copy(width = width ?: variant.spec.width,
                height = height ?: variant.spec.height, shift = Math.addExact(variant.spec.shift, shift))).font)
        } else if (width == null && height == null) base.shiftVertically(leaf, shift)
        else base.renderTile(leaf, width, height, shift.toFloat())
        return styled.children(node.children().map { restyle(it, width, height, shift, font) })
    }
}
