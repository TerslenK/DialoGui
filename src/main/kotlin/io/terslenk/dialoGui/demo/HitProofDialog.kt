package io.terslenk.dialoGui.demo

import io.papermc.paper.dialog.Dialog
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.gridComponent
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent

/** Repeatable client probe: identical visual panels with overlapping, independently ordered actions. */
internal object HitProofDialog {
    fun create(gui: DialoGui): Dialog {
        val tiles = BlobTileset.fromUnicodeBlock('\uE000', Key.key("dialo_gui:default"))
        val inset = BlobTileset.fromUnicodeBlock('\uE100', Key.key("dialo_gui:default"))
        val panel = gridComponent("dialo_gui:hitproof") {
            layer {
                renderWidth = 18; renderHeight = 18
                structure("MMMMMM", "MMMMMM", "MMMMMM", "MMMMMM")
                autoTile('M', tiles)
            }
            layer {
                offsetX = 18; offsetY = 18
                renderWidth = 18; renderHeight = 18
                structure("SSSS", "SSSS")
                autoTile('S', inset)
            }
            layer {
                offsetX = 36; offsetY = 27
                renderWidth = 18; renderHeight = 18
                structure("MM")
                autoTile('M', tiles)
            }
            hitRegion("base", 0, 0, 108, 72,
                click = ClickEvent.runCommand("/testgui"),
                hover = HoverEvent.showText(Component.text("Base: opens /testgui")))
            hitRegion("priority", 18, 18, 72, 36, priority = 10,
                click = ClickEvent.runCommand("/jei"),
                hover = HoverEvent.showText(Component.text("Priority 10: opens /jei")))
            hitRegion("disabled", 36, 27, 36, 18, priority = 20, enabled = false,
                click = ClickEvent.runCommand("/testgui"),
                hover = HoverEvent.showText(Component.text("Disabled: no action, blocks regions below")))
        }
        return gui.buildDialog(Component.text("Hit proof / independent regions")) {
            body {
                plainMessage(Component.text("Two panels: outer = testgui; middle = JEI; center = disabled."), 300)
                grid {
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = GridInteractionMode.REGIONS
                    include(panel)
                    include(panel, x = 126, y = 18)
                }
            }
        }
    }
}
