package io.terslenk.dialoGui.controls

import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.assets.UiAssetStyle
import io.terslenk.dialoGui.assets.UiAssetState
import io.terslenk.dialoGui.dialog.DialogEvent
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.TextColor

enum class ControlAction { CLICK, VALUE_COMMIT, SELECT, CONFIRM, CANCEL }
data class UiClick(val controlId: String, val event: DialogEvent<ControlAction, Unit>)
data class UiValueCommit<T>(val controlId: String, val event: DialogEvent<ControlAction, T>)

interface UiControl {
    val id: String
    val bounds: GridBounds
}

/** Logical texture IDs. Hover/focus are not observable server-side and have no synthetic state. */
data class ButtonStyle(val sprites: UiAssetStyle, val normalTint: Int = 0xffffff,
                       val selectedTint: Int = 0x8bdf9b, val disabledTint: Int = 0x666666,
                       val textColor: Int = 0xffffff, val padding: Int = 5)
data class ButtonState(val label: String? = null, val enabled: Boolean = true,
                       val selected: Boolean = false, val visible: Boolean = true,
                       val onClick: (UiClick) -> Unit = {})
data class ControlSprite(val asset: String, val x: Int, val y: Int, val width: Int, val height: Int, val tint: Int)
data class ControlLabel(val text: String, val x: Int, val y: Int, val width: Int, val color: Int)
data class ControlVisualPlan(val sprites: List<ControlSprite>, val labels: List<ControlLabel>)
data class ControlHitPlan(val bounds: GridBounds, val enabled: Boolean, val tooltip: String)
data class ButtonPlan(val visual: ControlVisualPlan, val input: ControlHitPlan)

/** A reusable button recipe; each instantiate() has its own state and scoped callbacks. */
class ButtonComponent(override val id: String, val label: String, val width: Int, val height: Int = 24,
                      val style: ButtonStyle, val tooltip: String = label, val icon: String? = null,
                      val iconSize: Int = 14) : UiControl {
    override val bounds = GridBounds(0f, 0f, width.toFloat(), height.toFloat())
    init {
        require(id.matches(Regex("[a-z0-9_.-]+:[a-z0-9/._-]+")))
        require(width in 12..512 && height in 16..128 && style.padding >= 0)
        require(width > style.padding * 2 && height >= style.padding * 2 + 8)
        require(label.isNotBlank() || tooltip.isNotBlank()) { "Graphical buttons need an accessible tooltip" }
        if (icon != null) require(iconSize > 0 && iconSize <= height - 2 * style.padding &&
            iconSize <= width - 2 * style.padding)
    }

    fun plan(state: ButtonState): ButtonPlan? {
        if (!state.visible) return null
        val visualState = when { !state.enabled -> UiAssetState.DISABLED; state.selected -> UiAssetState.SELECTED; else -> UiAssetState.NORMAL }
        val tint = when (visualState) { UiAssetState.DISABLED -> style.disabledTint; UiAssetState.SELECTED -> style.selectedTint; else -> style.normalTint }
        val text = state.label ?: label
        val sprites = mutableListOf(ControlSprite(style.sprites.asset(visualState), 0, 0, width, height, tint))
        if (icon != null) sprites += ControlSprite(icon, if (text.isEmpty()) (width - iconSize) / 2 else style.padding,
            (height - iconSize) / 2, iconSize, iconSize, if (state.enabled) 0xffffff else style.disabledTint)
        val textX = style.padding + if (icon != null && text.isNotEmpty()) iconSize + style.padding else 0
        val textWidth = width - textX - style.padding
        require(text.isEmpty() || textWidth > 0) { "Button label has no remaining width" }
        val labels = if (text.isEmpty()) emptyList() else listOf(ControlLabel(text, textX, (height - 8) / 2,
            textWidth, if (state.enabled) style.textColor else 0x999999))
        return ButtonPlan(ControlVisualPlan(sprites, labels), ControlHitPlan(bounds, state.enabled, tooltip.ifBlank { text }))
    }

    fun definition(assets: UiAssets, fonts: WidgetFonts,
                   sprite: (String) -> Component = assets::texture): GuiDefinition<ButtonState> =
        guiDefinition(id, { ButtonState() }) { instance ->
            val state = instance.state
            val plan = plan(state)
            if (plan != null) {
                val click = if (state.enabled) instance.scope("click")?.click(ControlAction.CLICK) {
                    dispatch(instance.state, UiClick(id, it))
                } else null
                renderControl(plan, assets, fonts, click, sprite)
            }
        }

    /** Check current state again, including changes made before the next batched redraw. */
    internal fun dispatch(state: ButtonState, event: UiClick) {
        if (state.enabled && state.visible) state.onClick(event)
    }
}

/** Grid adapter keeps decorative PNG/text layers separate from rectangular interaction. */
fun GridBuilder.renderControl(plan: ButtonPlan, assets: UiAssets, fonts: WidgetFonts, click: ClickEvent<*>?,
                              resolveSprite: (String) -> Component = assets::texture) {
    require(renderOrder == GridRenderOrder.LAYER_MAJOR && interactionMode == GridInteractionMode.REGIONS)
    plan.visual.sprites.forEachIndexed { index, sprite ->
        layer {
            id = "sprite-$index"
            offsetX = sprite.x; offsetY = sprite.y
            defaultCharWidth = sprite.width; rowHeight = sprite.height
            renderWidth = sprite.width; renderHeight = sprite.height
            structure("S")
            ingredient('S', resolveSprite(sprite.asset).color(TextColor.color(sprite.tint)))
        }
    }
    widgets(fonts) {
        plan.visual.labels.forEach { label ->
            labelAt(label.x, label.y, label.width, label.text, GridAlignment.CENTER, TextColor.color(label.color))
        }
    }
    val box = plan.input.bounds
    hitRegion("control", box.minX, box.minY, box.width, box.height, enabled = plan.input.enabled,
        click = if (plan.input.enabled) click else null,
        hover = HoverEvent.showText(Component.text(plan.input.tooltip)))
}

data class ToggleState(val value: Boolean = false, val enabled: Boolean = true, val visible: Boolean = true,
                       val onCommit: (UiValueCommit<Boolean>) -> Unit = {})

/** A state-bound PNG toggle built from the same visual/input plan as a button. */
class ToggleComponent(override val id: String, val label: String, width: Int, height: Int = 28,
                      style: ButtonStyle) : UiControl {
    private val button = ButtonComponent(id, label, width, height, style, "Toggle $label")
    override val bounds: GridBounds get() = button.bounds
    fun definition(assets: UiAssets, fonts: WidgetFonts): GuiDefinition<ToggleState> =
        guiDefinition(id, { ToggleState() }) { instance ->
            val state = instance.state
            val plan = button.plan(ButtonState(label = "$label: ${if (state.value) "on" else "off"}",
                enabled = state.enabled, selected = state.value, visible = state.visible))
            if (plan != null) {
                val click = if (state.enabled) instance.scope("toggle")?.click(ControlAction.CLICK) { event ->
                    dispatch(instance, event)
                } else null
                renderControl(plan, assets, fonts, click)
            }
        }

    internal fun dispatch(instance: GuiInstance<ToggleState>, event: DialogEvent<ControlAction, Unit>) {
        val latest = instance.state
        if (!latest.enabled || !latest.visible) return
        val value = !latest.value
        instance.update { it.copy(value = value) }
        latest.onCommit(UiValueCommit(id, DialogEvent(event.player, event.componentId, event.instanceId,
            event.session, ControlAction.VALUE_COMMIT, null, value)))
    }
}

/** Pure state for pagination groups; render its actions using ButtonComponent. */
data class PaginationState(val index: Int = 0, val pages: Int = 1) {
    init { require(pages > 0 && index in 0 until pages) }
    val canPrevious: Boolean get() = index > 0
    val canNext: Boolean get() = index < pages - 1
    fun previous() = copy(index = maxOf(0, index - 1))
    fun next() = copy(index = minOf(pages - 1, index + 1))
}

/** Optional PNG click-to-set steps; deliberately not a draggable slider. */
class SegmentedRange(val range: RangeControl, val segments: Int = 5) {
    val values: List<Float>
    init {
        require(segments in 2..32)
        values = (0 until segments).map { index ->
            val value = range.min + (range.max.toDouble() - range.min) * index / (segments - 1)
            requireNotNull(range.validate(value.toFloat())) { "Segments must align with range steps" }
        }
    }
}
