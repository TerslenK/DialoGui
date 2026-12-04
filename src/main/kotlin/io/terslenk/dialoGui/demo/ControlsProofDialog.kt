package io.terslenk.dialoGui.demo

import io.papermc.paper.dialog.Dialog
import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.assets.*
import io.terslenk.dialoGui.controls.*
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import java.nio.file.Files
import java.nio.file.Path

/** Independent bitmap controls and an explicit native form, without losing drafts to glyph clicks. */
internal class ControlsProofDialog(private val gui: DialoGui, private val assets: UiAssets,
                                   private val fonts: WidgetFonts, private val runtime: PlayerUiRuntime) {
    companion object {
        fun register(assets: UiAssets, pack: Path) {
            // Reuse the existing individual slot PNG; state tinting needs no new artwork/shaders.
            val png = Files.readAllBytes(pack.resolve("assets/dialo_gui/textures/inventory/item_slot.png"))
            for (state in listOf("normal", "selected", "disabled")) assets.importPng("controls:button/$state", png)
        }
    }

    private data class Settings(val volume: Float = 50f, val muted: Boolean = false,
                                val name: String = "Player", val mode: String = "normal", val commits: Int = 0)
    private enum class Screen { BUTTONS, FORM, RESET }
    private val volume = RangeControl("volume", "Volume", step = 5f, labelFormat = "%s: %s%%")
    private val mute = BooleanControl("muted", "Muted")
    private val name = TextControl("name", "Name", maxLength = 32, valid = { it.none(Char::isISOControl) })
    private val mode = SelectControl("mode", "Mode", listOf(
        SelectOption("quiet", "Quiet"), SelectOption("normal", "Normal"), SelectOption("loud", "Loud")))
    private val steps = SegmentedRange(volume)
    private val style = ButtonStyle(UiAssetStyle("controls:button/normal", selected = "controls:button/selected",
        disabled = "controls:button/disabled"), padding = 4)
    private fun button(id: String, text: String, width: Int = 132, tooltip: String = text, icon: String? = null) =
        ButtonComponent("controls:$id", text, width, 28, style, tooltip, icon).definition(assets, fonts)
    private val counter = button("counter", "Clicks: 0", tooltip = "Increment only this button")
    private val toggle = ToggleComponent("controls:toggle", "Muted", 132, style = style).definition(assets, fonts)
    private val disabled = button("disabled", "Disabled", tooltip = "This control cannot run an action")
    private val form = button("form", "Native inputs", tooltip = "Open draggable slider, checkbox, text and option inputs", icon = "inventory:arrow")
    private val reset = button("reset", "Reset settings")
    private val segment = button("segment", "", width = 48, tooltip = "Click to set volume; this row is not draggable")
    private val banner = button("banner", "Committed values", width = 280)

    private data class Controls(val left: GuiInstance<ButtonState>, val right: GuiInstance<ButtonState>,
                                val toggle: GuiInstance<ToggleState>, val disabled: GuiInstance<ButtonState>,
                                val form: GuiInstance<ButtonState>, val reset: GuiInstance<ButtonState>,
                                val segments: List<GuiInstance<ButtonState>>)

    fun prepareResources() {
        val preview = Controls(counter.instantiate(), counter.instantiate(), toggle.instantiate(ToggleState(value = true)),
            disabled.instantiate(ButtonState(enabled = false)), form.instantiate(), reset.instantiate(),
            steps.values.map { segment.instantiate(ButtonState(label = "${it.toInt()}", selected = it == 50f)) })
        overview(Settings(), preview)
        nativeForm(Settings(), null, null, null)
        // Warm selected/normal/disabled fonts at every position used by controls.
        preview.toggle.update { it.copy(value = false) }
        preview.segments.forEach { it.update { state -> state.copy(selected = !state.selected) } }
        overview(Settings(), preview)
    }

    fun open(player: Player) = runtime.open(player) { ui ->
        val settings = ui.state(Settings())
        val screen = ui.state(Screen.BUTTONS)
        fun counterInstance(): GuiInstance<ButtonState> {
            val count = ui.state(0)
            lateinit var instance: GuiInstance<ButtonState>
            instance = ui.attach(counter.instantiate(ButtonState(onClick = {
                ui.batch { count.update { it + 1 }; instance.update { it.copy(label = "Clicks: ${count.read()}") } }
            })))
            return instance
        }
        lateinit var controls: Controls
        fun sync(value: Settings) = ui.batch {
            settings.set(value)
            controls.toggle.update { it.copy(value = value.muted) }
            controls.segments.forEachIndexed { index, instance -> instance.update { it.copy(selected = steps.values[index] == value.volume) } }
        }
        controls = Controls(counterInstance(), counterInstance(),
            ui.attach(toggle.instantiate(ToggleState(onCommit = { sync(settings.read().copy(muted = it.event.value)) }))),
            ui.attach(disabled.instantiate(ButtonState(enabled = false, onClick = { error("Disabled button dispatched") }))),
            ui.attach(form.instantiate(ButtonState(onClick = { screen.set(Screen.FORM) }))),
            ui.attach(reset.instantiate(ButtonState(onClick = { screen.set(Screen.RESET) }))),
            steps.values.map { value -> ui.attach(segment.instantiate(ButtonState(label = "${value.toInt()}",
                selected = value == settings.read().volume, onClick = { sync(settings.read().copy(volume = value)) }))) })

        ui.start {
            val current = settings.read()
            when (screen.read()) {
                Screen.BUTTONS -> overview(current, controls)
                Screen.FORM -> {
                    val scope = ui.scope("controls/form")
                    val gate = SubmissionGate()
                    fun apply(clearName: Boolean): DialogAction = scope.submit(ControlAction.VALUE_COMMIT,
                        read = { response -> readSettings(response, current) }) { event ->
                        gate.run {
                            val commit = UiValueCommit("controls:settings", event)
                            ui.batch {
                                sync(commit.event.value.copy(name = if (clearName) "" else commit.event.value.name,
                                    commits = current.commits + 1))
                                screen.set(Screen.BUTTONS)
                            }
                            event.player.sendMessage(Component.text("Controls commit ${current.commits + 1}: volume=${event.value.volume}, muted=${event.value.muted}"))
                        }
                    }
                    val cancel = scope.action(ControlAction.CANCEL) { gate.run { screen.set(Screen.BUTTONS) } }
                    nativeForm(current, apply(false), apply(true), cancel)
                }
                Screen.RESET -> {
                    val scope = ui.scope("controls/reset")
                    val gate = SubmissionGate()
                    confirmation(
                        scope.action(ControlAction.CONFIRM) { gate.run { ui.batch { sync(Settings()); screen.set(Screen.BUTTONS) } } },
                        scope.action(ControlAction.CANCEL) { gate.run { screen.set(Screen.BUTTONS) } })
                }
            }
        }
    }

    private fun readSettings(response: DialogResponseView, current: Settings): Settings? {
        val v = volume.read(response, current.volume) ?: return null
        val m = mute.read(response, current.muted) ?: return null
        val n = name.read(response, current.name) ?: return null
        val choice = mode.read(response, current.mode) ?: return null
        return Settings(v, m, n, choice, current.commits)
    }

    private fun overview(state: Settings, controls: Controls): Dialog = gui.buildDialog(Component.text("Controls proof")) {
        afterAction = DialogBase.DialogAfterAction.NONE
        body {
            plainMessage(Component.text("Independent buttons, toggle and click-to-set steps."), 290)
            grid {
                renderOrder = GridRenderOrder.LAYER_MAJOR
                interactionMode = GridInteractionMode.REGIONS
                include(controls.left, instanceId = "left")
                include(controls.right, x = 144, instanceId = "right")
                include(controls.toggle, y = 36, instanceId = "toggle")
                include(controls.disabled, x = 144, y = 36, instanceId = "disabled")
                include(controls.form, y = 72, instanceId = "form")
                include(controls.reset, x = 144, y = 72, instanceId = "reset")
                widgets(fonts) { labelAt(0, 112, 276, "Click-to-set volume (not draggable)", GridAlignment.CENTER) }
                controls.segments.forEachIndexed { i, instance -> include(instance, x = i * 57, y = 132, instanceId = "step-$i") }
            }
            plainMessage(Component.text("Volume: ${state.volume.toInt()} | Muted: ${state.muted}\nName: ${state.name.ifEmpty { "(empty)" }} | Mode: ${state.mode}\nNative commits: ${state.commits}"), 290)
        }
    }

    private fun nativeForm(state: Settings, apply: DialogAction?, clear: DialogAction?, cancel: DialogAction?): Dialog =
        gui.buildDialog(Component.text("Native controls")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            type = DialogType.multiAction(listOf(
                ActionButton.create(Component.text("Apply"), null, 90, apply),
                ActionButton.create(Component.text("Clear name + apply"), null, 130, clear)
            ), ActionButton.create(Component.text("Cancel"), null, 90, cancel), 2)
            body {
                grid {
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = GridInteractionMode.REGIONS
                    include(banner.instantiate(ButtonState(label = "Committed volume: ${state.volume.toInt()}", enabled = false)), instanceId = "summary")
                }
                plainMessage(Component.text("Drag or use the keyboard, then Apply.\nChanges stay local until submitted.\nCommitted forms: ${state.commits}"), 300)
            }
            input(requireNotNull(volume.input(state.volume)))
            input(requireNotNull(mute.input(state.muted)))
            input(requireNotNull(name.input(state.name)))
            input(requireNotNull(mode.input(state.mode)))
        }

    private fun confirmation(yes: DialogAction, no: DialogAction): Dialog = gui.buildDialog(Component.text("Reset settings?")) {
        afterAction = DialogBase.DialogAfterAction.NONE
        type = DialogType.confirmation(ActionButton.create(Component.text("Reset"), null, 120, yes),
            ActionButton.create(Component.text("Keep settings"), null, 120, no))
        body { plainMessage(Component.text("Restore volume, mute, name and mode defaults? Button counters are kept."), 300) }
    }
}
