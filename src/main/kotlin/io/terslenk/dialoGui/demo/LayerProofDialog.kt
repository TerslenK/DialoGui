package io.terslenk.dialoGui.demo

import io.papermc.paper.dialog.Dialog
import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.VanillaItemIcons
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.layout.BlobTileset
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.ShadowColor

/**
 * Phase 0 test fixture, intentionally not a renderer workaround.
 *
 * Three genuine independent grid layers: tiled background, tiled slots, and item icons.
 * The icons extend into later background rows to expose row-major overlap bugs.
 * Visual correctness is NOT assumed; this dialog is meant for manual Minecraft verification.
 */
internal object LayerProofDialog {
    fun create(gui: DialoGui, icons: IconProvider): Dialog {
        val font = Key.key("dialo_gui:default")
        fun field(start: Char) = BlobTileset(
            BlobTileset.fromUnicodeBlock(start, font).tiles
                .map { it.shadowColor(ShadowColor.none()) }.toTypedArray()
        )
        val background = field('\uE000')
        val slot = field('\uE100')
        val onClick = ClickEvent.runCommand("/testgui")
        val tooltip = Component.text("Layer proof: click to open /testgui")
        fun iconAt(y: Int): Component {
            val variant = if (icons is VanillaItemIcons) icons.forShift(y) else icons
            return (variant.icon("minecraft:diamond") ?: Component.text("?"))
                .hoverEvent(tooltip).clickEvent(onClick)
        }

        return gui.buildDialog(Component.text("Layer proof / 3 independent layers")) {
            body {
                grid {
                    rowHeight = 18
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    // Layer 1: background is never flattened into an image strip.
                    layer {
                        id = "proof/background"
                        renderWidth = 18
                        renderHeight = 18
                        structure(*Array(6) { "MMMMMM" })
                        autoTile('M', background)
                    }
                    // Layer 2: slots have their own offset and tile map.
                    layer {
                        id = "proof/slots"
                        offsetX = 18
                        offsetY = 12
                        renderWidth = 18
                        renderHeight = 18
                        structure("SSSS", "SSSS", "SSSS", "SSSS")
                        autoTile('S', slot)
                    }
                    // Layer 3: icons are above the slots in logical order, but extend
                    // into the following background text row (the bug being tested).
                    layer {
                        id = "proof/items"
                        offsetX = 18
                        offsetY = 12
                        renderWidth = 16
                        renderHeight = 16
                        measureWidth = icons::advance
                        structure("DDDD", "", "EEEE")
                        // A different native bitmap-font ascent for each row avoids
                        // relying on shader-driven cursor positioning.
                        ingredient('D', iconAt(13))
                        ingredient('E', iconAt(49))
                    }
                    // Glyph-level hover/click remains live in layer-major mode.
                    // The separate full-area hit-region system is a Phase 2 task.
                }
            }
        }
    }
}
