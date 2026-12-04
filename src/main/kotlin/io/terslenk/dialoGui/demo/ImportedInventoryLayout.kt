package io.terslenk.dialoGui.demo

import io.terslenk.dialoGui.layout.Tileset
import io.terslenk.dialoGui.layout.GridComponent
import io.terslenk.dialoGui.layout.gridComponent
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.ShadowColor

/** Generated from inventory.dialog. Edit the .dialog template, not this Kotlin file. */
internal object ImportedInventoryLayout {
    fun create(mainFieldTileset: Tileset): GridComponent = gridComponent("dialo_gui:uploaded_inventory") {
        val brushFont = Key.key("dialo_gui:editor_brushes")
        autoTile('M', mainFieldTileset)
        ingredient('R', Component.text("\uE152").font(brushFont).shadowColor(ShadowColor.none()))
        ingredient('P', Component.text("\uE150").font(brushFont).shadowColor(ShadowColor.none()))
        ingredient('I', Component.text("\uE149").font(brushFont).shadowColor(ShadowColor.none()))

        // Background
        layer {
            renderWidth = 18
            renderHeight = 18
            structure(
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM",
                "MMMMMMMMMM"
            )
        }

        // Armor Slots
        layer {
            offsetX = 8
            offsetY = 8
            renderWidth = 18
            renderHeight = 18
            structure(
                "I",
                "I",
                "I",
                "I"
            )
        }

        // Player Background
        layer {
            offsetX = 7
            offsetY = -1
            renderWidth = 52
            renderHeight = 72
            structure(
                "",
                "",
                "  P"
            )
        }

        // Offhand Slot
        layer {
            offsetX = 6
            offsetY = 8
            renderWidth = 18
            renderHeight = 18
            structure(
                "",
                "",
                "",
                "    I"
            )
        }

        // Crafting Grid
        layer {
            offsetX = 6
            renderWidth = 18
            renderHeight = 18
            structure(
                "",
                "     II",
                "     II"
            )
        }

        // Arrow
        layer {
            offsetX = 7
            offsetY = 8
            renderWidth = 18
            renderHeight = 18
            structure(
                "",
                "       R"
            )
        }

        // Crafting Output
        layer {
            offsetX = 8
            offsetY = 8
            renderWidth = 18
            renderHeight = 18
            structure(
                "",
                "        I"
            )
        }

        // Inventory
        layer {
            offsetX = 8
            offsetY = -8
            renderWidth = 18
            renderHeight = 18
            structure(
                "",
                "",
                "",
                "",
                "",
                "IIIIIIIII",
                "IIIIIIIII",
                "IIIIIIIII"
            )
        }

        // Hotbar
        layer {
            offsetX = 8
            offsetY = -6
            renderWidth = 18
            renderHeight = 18
            structure(
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "IIIIIIIII"
            )
        }

    }
}
