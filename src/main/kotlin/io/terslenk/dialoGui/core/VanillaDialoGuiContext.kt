package io.terslenk.dialoGui.core

import io.terslenk.dialoGui.layout.Tileset
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import kotlin.math.round
import kotlin.text.iterator

class VanillaDialoGuiContext(
    private val moveFunc: (Float) -> Component,
    override val defaultTileset: Tileset? = null
) : DialoGuiContext {

    override fun measureWidth(component: Component, lang: String): Float {
        return measureComponent(component)
    }

    override fun move(pixels: Float): Component {
        return moveFunc(pixels)
    }

    override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float): Component {
        return shiftVertically(component, round(offsetY).toInt())
    }

    private fun measureComponent(component: Component): Float {
        var width = 0f
        if (component is TextComponent) width += measureString(component.content())
        for (child in component.children()) width += measureComponent(child)
        return width
    }

    companion object {
        fun measureString(text: String): Float {
            var width = 0f
            for (char in text) {
                if (char == '\u00A7') continue
                val charWidth = getCharWidth(char)
                width += charWidth
            }
            return width
        }

        private fun getCharWidth(c: Char): Float {
            if (c == 'l' || c == '\u0060') return 3f
            return when (c) {
                '!', '.', ',', ':', ';', 'i', '|', '\'' -> 2f
                'I', 't', '"', '(', ')', '*', '<', '>', '[', ']', '{', '}' -> 4f
                'f', 'k', ' ' -> 5f
                '@', '~' -> 7f
                else -> 6f
            }
        }
    }
}
