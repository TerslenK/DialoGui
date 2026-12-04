package io.terslenk.dialoGui.controls

import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput
import net.kyori.adventure.text.Component
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.round

internal fun inputId(id: String) { require(id.matches(Regex("[a-zA-Z0-9_.-]+"))) { "Input IDs must be local identifiers" } }

/** Client-side native dragging; the server receives a value on form submission. */
class RangeControl(val id: String, val label: String, val min: Float = 0f, val max: Float = 100f,
                   val step: Float? = 1f, val width: Int = 300, val labelFormat: String = "%s: %s") {
    init {
        inputId(id)
        require(min.isFinite() && max.isFinite() && min < max && (max - min).isFinite())
        require(step == null || step.isFinite() && step > 0 && step <= max - min)
        require(width in 1..1024 && label.isNotBlank())
    }

    /** Reject non-finite, out-of-range or off-step payloads; tolerate float round-off only. */
    fun validate(value: Float?): Float? {
        if (value == null || !value.isFinite() || value < min || value > max) return null
        val increment = step ?: return value
        val steps = round((value.toDouble() - min) / increment)
        val snapped = (min.toDouble() + steps * increment).coerceIn(min.toDouble(), max.toDouble()).toFloat()
        val tolerance = maxOf(Math.ulp(value) * 4, increment * 0.00001f)
        return snapped.takeIf { abs(it - value) <= tolerance }
    }

    /** Paper has no disabled range flag: omit it and render a read-only summary instead. */
    fun input(value: Float, enabled: Boolean = true): DialogInput? {
        require(validate(value) != null) { "Invalid initial range value" }
        return if (enabled) DialogInput.numberRange(id, Component.text(label), min, max)
            .initial(value).step(step).width(width).labelFormat(labelFormat).build() else null
    }
    fun read(response: DialogResponseView, current: Float, enabled: Boolean = true): Float? =
        if (enabled) validate(response.getFloat(id)) else current
}

class TextControl(val id: String, val label: String, val maxLength: Int = 256,
                  val width: Int = 300, private val valid: (String) -> Boolean = { true }) {
    init { inputId(id); require(maxLength in 1..32767 && width in 1..1024 && label.isNotBlank()) }
    fun validate(value: String?): String? = value?.takeIf { it.length <= maxLength && valid(it) }
    fun input(value: String, enabled: Boolean = true): DialogInput? {
        require(validate(value) != null) { "Invalid initial text" }
        return if (enabled) DialogInput.text(id, Component.text(label)).initial(value)
            .maxLength(maxLength).width(width).build() else null
    }
    fun read(response: DialogResponseView, current: String, enabled: Boolean = true): String? =
        if (enabled) validate(response.getText(id)) else current
}

data class SelectOption(val id: String, val label: String)

/** Native cycling option button, not a floating dropdown. */
class SelectControl(val id: String, val label: String, options: List<SelectOption>, val width: Int = 300) {
    val options = options.toList()
    init {
        inputId(id)
        require(label.isNotBlank() && width in 1..1024 && this.options.isNotEmpty())
        require(this.options.all { it.id.isNotBlank() && it.label.isNotBlank() })
        require(this.options.map { it.id }.distinct().size == this.options.size)
    }
    fun validate(value: String?): String? = value?.takeIf { v -> options.any { it.id == v } }
    fun input(value: String, enabled: Boolean = true): DialogInput? {
        require(validate(value) != null) { "Unknown selected option" }
        return if (enabled) DialogInput.singleOption(id, Component.text(label), options.map {
            SingleOptionDialogInput.OptionEntry.create(it.id, Component.text(it.label), it.id == value)
        }).width(width).build() else null
    }
    fun read(response: DialogResponseView, current: String, enabled: Boolean = true): String? =
        if (enabled) validate(response.getText(id)) else current
}

class BooleanControl(val id: String, val label: String) {
    init { inputId(id); require(label.isNotBlank()) }
    fun input(value: Boolean, enabled: Boolean = true): DialogInput? =
        if (enabled) DialogInput.bool(id, Component.text(label)).initial(value).build() else null
    fun read(response: DialogResponseView, current: Boolean, enabled: Boolean = true): Boolean? =
        if (enabled) response.getBoolean(id) else current
}

/** Share across a frame's Apply/Cancel actions; consume only after payload validation. */
class SubmissionGate {
    private val consumed = AtomicBoolean()
    fun run(action: () -> Unit): Boolean {
        if (!consumed.compareAndSet(false, true)) return false
        action()
        return true
    }
}
