package io.terslenk.dialoGui.demo

import io.terslenk.dialoGui.assets.VanillaItemIcons
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.papermc.paper.registry.data.dialog.DialogBase
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import org.bukkit.entity.Player

/** Two instances of one definition, nested decoration, translated labels/icons and separate callbacks. */
internal class GuiProofDialog(private val gui: DialoGui, private val fonts: WidgetFonts,
                               private val icons: VanillaItemIcons, private val runtime: PlayerUiRuntime) {
    private enum class Action { INCREMENT }
    private data class State(val label: String = "Preview", val count: Int = 0)
    private val frame = gridComponent("dialo_gui:counter_frame") {
        layer {
            id = "background"
            renderWidth = 18; renderHeight = 18
            structure("MMMMMM", "MMMMMM", "MMMMMM", "MMMMMM")
            autoTile('M', BlobTileset.fromUnicodeBlock('\uE000', Key.key("dialo_gui:default")))
        }
    }
    private val counter = guiDefinition("dialo_gui:counter", { State() }) { instance ->
        include(frame, instanceId = "frame")
        val state = instance.state
        val click = instance.scope("increment")?.click(Action.INCREMENT) {
            instance.update { it.copy(count = it.count + 1) }
        }
        hitRegion("increment", 0, 0, 108, 72, click = click,
            hover = HoverEvent.showText(Component.text("Increment ${state.label}")))
        widgets(fonts) {
            labelAt(8, 8, 92, "${state.label}: ${state.count}")
            val item = if (state.count % 2 == 0) "minecraft:diamond" else "minecraft:emerald"
            itemGrid(36, 36, 1, 1, listOf(item), icons,
                onClick = { click }, iconAtRow = { id, _ -> icons.forShift(37).icon(id) },
                tooltip = { HoverEvent.showText(Component.text("Increment ${state.label}")) })
        }
    }

    fun prepareResources() { build(counter.instantiate(State("Left")), counter.instantiate(State("Right", 1))) }
    fun open(player: Player, left: Int = 0, right: Int = 0) {
        runtime.open(player) { ui ->
            val a = ui.attach(counter.instantiate(State("Left", left)))
            val b = ui.attach(counter.instantiate(State("Right", right)))
            ui.start { build(a, b) }
        }
    }
    private fun build(left: GuiInstance<State>, right: GuiInstance<State>) =
        gui.buildDialog(Component.text("Reusable GUI instances")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            body {
                plainMessage(Component.text("Click either panel. Only its number and gem should change."), 300)
                grid {
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = GridInteractionMode.REGIONS
                    include(left, instanceId = "left")
                    include(right, x = 126, y = 18, instanceId = "right")
                }
            }
        }
}
