package io.terslenk.dialoGui.demo

import io.papermc.paper.registry.data.dialog.DialogBase
import io.terslenk.dialoGui.assets.*
import io.terslenk.dialoGui.controls.ButtonComponent
import io.terslenk.dialoGui.controls.ButtonState
import io.terslenk.dialoGui.controls.ButtonStyle
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.items.*
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player

internal class SmartProofDialog(private val gui: DialoGui, private val assets: UiAssets,
                                private val fonts: WidgetFonts, private val icons: VanillaItemIcons,
                                private val runtime: PlayerUiRuntime) {
    private data class Chip(val id: String, val item: String)
    private data class State(val order: List<Chip>, val selected: String? = null,
                             val disabled: Set<String> = emptySet(), val gap: Boolean = false)
    private fun initial() = State(listOf("diamond", "emerald", "gold_ingot", "iron_ingot", "lapis_lazuli", "redstone")
        .mapIndexed { i, item -> Chip(('A' + i).toString(), "minecraft:$item") })
    private fun model() = SmartItems<Chip>("smart/row", 6, 1) { context ->
        val position = when (context.index) { 0 -> "left"; context.parent.itemCount - 1 -> "right"; else -> "middle" }
        val tint = when {
            !context.enabled -> 0x777777
            context.selected -> 0x83e59a
            context.index == 0 -> 0x8cbfff
            context.index == context.parent.itemCount - 1 -> 0xffd36e
            else -> 0xffffff
        }
        ItemAppearance(context.data.item,
            if (context.selected) ItemSprite.Texture("inventory:slot") else ItemSprite.Connected("gui:panel"), tint,
            Component.text("${context.id}: $position\nIndex ${context.index}, slot ${context.slotIndex}, row ${context.row}, column ${context.column}\nNeighbors: ${context.neighborMask}, selected=${context.selected}, enabled=${context.enabled}"))
    }
    private val row = guiDefinition("dialo_gui:smart_row", ::initial) { instance ->
        val state = instance.state
        val model = instance.remember("items", ::model)
        val items = model.resolve(state.order.mapIndexed { index, chip ->
            if (state.gap && index == 2) null else GuiItem(chip.id, chip,
                selected = state.selected == chip.id, enabled = chip.id !in state.disabled,
                onClick = { event -> instance.update { it.copy(selected = event.context.id) } })
        })
        smartItemBackgrounds(84, 18, items, assets)
        // A lightweight decoration shares the element contract but has no callback allocation.
        tile(Tile("arrow", ItemSprite.Texture("inventory:arrow")), 210, 18, 18, 18, assets)
        widgets(fonts) {
            smartItemGrid(84, 18, 6, 1, items, icons,
                onClick = { item -> model.click(item.context.id, instance.scope("item-${item.context.id}")) },
                iconAtRow = { id, _ -> icons.forShift(19).icon(id) })
            items.filterNotNull().forEach { item ->
                labelAt(84 + item.context.column * 18, 4, 18, item.context.id, GridAlignment.CENTER)
            }
            labelAt(0, 44, 276, "Selected: ${state.selected ?: "none"} | Sprite evaluations: ${model.evaluations}", GridAlignment.CENTER)
        }
    }
    private val style = ButtonStyle(UiAssetStyle("controls:button/normal", selected = "controls:button/selected",
        disabled = "controls:button/disabled"), padding = 4)
    private fun button(id: String, label: String) = ButtonComponent("smart:$id", label, 132, 28, style).definition(assets, fonts)
    private val buttons = listOf(button("rotate", "Rotate right"), button("reverse", "Reverse"),
        button("move", "Selected left"), button("disable", "Disable / enable"),
        button("gap", "Toggle gap"), button("reset", "Reset"))

    fun open(player: Player) = runtime.open(player) { ui ->
        val instance = ui.attach(row.instantiate())
        val controls = buttons.mapIndexed { index, definition -> ui.attach(definition.instantiate(ButtonState(onClick = {
            instance.update { state -> when (index) {
                0 -> state.copy(order = state.order.takeLast(1) + state.order.dropLast(1))
                1 -> state.copy(order = state.order.reversed())
                2 -> {
                    val at = state.order.indexOfFirst { it.id == state.selected }
                    if (at <= 0) state else state.copy(order = state.order.toMutableList().apply {
                        val before = this[at - 1]; this[at - 1] = this[at]; this[at] = before
                    }.toList())
                }
                3 -> state.selected?.let { id -> state.copy(disabled =
                    if (id in state.disabled) state.disabled - id else state.disabled + id) } ?: state
                4 -> state.copy(gap = !state.gap)
                else -> initial()
            } }
        }))) }
        ui.start { build(instance, controls) }
    }

    fun prepareResources() {
        val preview = row.instantiate()
        val controls = buttons.map { it.instantiate() }
        build(preview, controls)
        // All positions may use either selected or connected sprites; pre-register every variant.
        for (chip in initial().order) {
            preview.update { it.copy(selected = chip.id) }
            build(preview, controls)
        }
        preview.update { it.copy(selected = null, gap = true) }
        build(preview, controls)
    }

    private fun build(instance: GuiInstance<State>, controls: List<GuiInstance<ButtonState>>) =
        gui.buildDialog(Component.text("Smart item proof")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            body {
                plainMessage(Component.text("Select an item, then reorder it.\nLeft is blue, right is gold, selection is green."), 290)
                grid {
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = GridInteractionMode.REGIONS
                    include(instance, instanceId = "row")
                    controls.forEachIndexed { i, control -> include(control,
                        x = (i % 2) * 144, y = 72 + (i / 2) * 36, instanceId = "control-$i") }
                }
                plainMessage(Component.text("Hover for item context. Disabled items cannot be selected.\nA gap breaks connected borders. /uirefresh should reuse cached sprites."), 290)
            }
        }
}
