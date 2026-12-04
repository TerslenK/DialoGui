package io.terslenk.dialoGui

import io.papermc.paper.dialog.DialogResponseView
import io.terslenk.dialoGui.assets.*
import io.terslenk.dialoGui.controls.*
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.dialog.*
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import org.bukkit.entity.Player
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.test.*

class ControlsTest {
    private val style = ButtonStyle(UiAssetStyle("test:normal", selected = "test:selected", disabled = "test:disabled"), padding = 4)
    private val button = ButtonComponent("test:button", "Save", 100, 28, style)

    @Test fun rangeRejectsMalformedAndOffStepPayloads() {
        val range = RangeControl("volume", "Volume", -10f, 10f, 2.5f)
        for (value in listOf(null, Float.NaN, Float.POSITIVE_INFINITY, -10.01f, 10.01f, 1f)) assertNull(range.validate(value))
        assertEquals(-10f, range.validate(-10f))
        assertEquals(10f, range.validate(10f))
        assertEquals(2.5f, range.validate(2.5000002f))
        val continuous = RangeControl("v", "Value", step = null)
        assertEquals(0.123f, continuous.validate(0.123f))
    }

    @Test fun invalidRangeConfigurationsFailBeforeNativeFactoryCalls() {
        assertFailsWith<IllegalArgumentException> { RangeControl("v", "Value", 1f, 1f) }
        assertFailsWith<IllegalArgumentException> { RangeControl("v", "Value", step = 0f) }
        assertFailsWith<IllegalArgumentException> { RangeControl("v", "Value", step = Float.NaN) }
        assertFailsWith<IllegalArgumentException> { RangeControl("bad id", "Value") }
        assertFailsWith<IllegalArgumentException> { RangeControl("v", "Value", width = 1025) }
        assertFailsWith<IllegalArgumentException> { RangeControl("v", "Value").input(101f) }
    }

    @Test fun segmentedRangeIsDiscreteAndMustMatchTheNativeSteps() {
        assertEquals(listOf(0f, 25f, 50f, 75f, 100f), SegmentedRange(RangeControl("v", "Value", step = 5f)).values)
        assertFailsWith<IllegalArgumentException> { SegmentedRange(RangeControl("v", "Value", step = 6f)) }
        assertFailsWith<IllegalArgumentException> { SegmentedRange(RangeControl("v", "Value"), 1) }
    }

    @Test fun textAndOptionsRejectInvalidSubmissionsAndAllowAnExplicitClear() {
        val text = TextControl("q", "Query", maxLength = 4, valid = { '\n' !in it })
        assertEquals("", text.validate(""))
        assertEquals("test", text.validate("test"))
        assertNull(text.validate("tests")); assertNull(text.validate("a\nb")); assertNull(text.validate(null))
        val select = SelectControl("mode", "Mode", listOf(SelectOption("a", "A"), SelectOption("b", "B")))
        assertEquals("b", select.validate("b")); assertNull(select.validate("c")); assertNull(select.validate(null))
        assertFailsWith<IllegalArgumentException> { SelectControl("x", "X", listOf(SelectOption("a", "A"), SelectOption("a", "B"))) }
    }

    @Test fun disabledNativeControlsAreOmittedAndIgnoreForgedValues() {
        val response = response(emptyMap()) { error("Disabled controls must not read payloads") }
        val range = RangeControl("v", "Volume")
        val text = TextControl("q", "Query")
        val choice = SelectControl("s", "Select", listOf(SelectOption("a", "A")))
        val bool = BooleanControl("b", "Boolean")
        assertNull(range.input(50f, false)); assertNull(text.input("old", false))
        assertNull(choice.input("a", false)); assertNull(bool.input(true, false))
        assertEquals(50f, range.read(response, 50f, false)); assertEquals("old", text.read(response, "old", false))
        assertEquals("a", choice.read(response, "a", false)); assertEquals(true, bool.read(response, true, false))
    }

    @Test fun typedNativeReadsHandleMissingFieldsAndWrongTypes() {
        val range = RangeControl("v", "Volume", step = 5f)
        assertEquals(35f, range.read(response(mapOf("v" to 35f)), 0f))
        assertNull(range.read(response(mapOf("v" to "35")), 0f))
        assertNull(range.read(response(emptyMap()), 0f))
        assertNull(BooleanControl("b", "Boolean").read(response(emptyMap()), false))
        assertEquals(false, BooleanControl("b", "Boolean").read(response(mapOf("b" to false)), true))
    }

    @Test fun submissionGatePreventsApplyCancelAndDuplicateCommitRaces() {
        val id = UUID.randomUUID()
        val player = player(id)
        val owner = DialogSessions()
        val scope = owner.begin(id).component("form")
        val range = RangeControl("v", "Volume", step = 5f)
        val gate = SubmissionGate()
        val committed = mutableListOf<Float>()
        val callback = scope.submitCallback(ControlAction.VALUE_COMMIT, read = { range.read(it, 0f) }) {
            gate.run { committed += it.value }
        }
        callback.accept(response(mapOf("v" to 13f)), player) // Invalid values do not consume the gate.
        callback.accept(response(mapOf("v" to 25f)), player(UUID.randomUUID()))
        callback.accept(response(mapOf("v" to 25f)), player)
        callback.accept(response(mapOf("v" to 50f)), player)
        assertFalse(gate.run { error("Cancel cannot win after commit") })
        assertEquals(listOf(25f), committed)
        owner.begin(id)
        callback.accept(response(mapOf("v" to 75f)), player)
        assertEquals(listOf(25f), committed)
        val cancelled = SubmissionGate()
        assertTrue(cancelled.run { })
        assertFalse(cancelled.run { error("Apply after cancel") })
    }

    @Test fun inlineSearchSubmitsOnlyValidatedNativeTextForTheActiveFrame() {
        val id = UUID.randomUUID()
        val owner = DialogSessions()
        val scope = owner.begin(id).component("jei/inline-search")
        val field = TextControl("q", "Search", maxLength = 256)
        val committed = mutableListOf<String>()
        val callback = scope.submitCallback("apply", read = { field.read(it, "old") }) {
            committed += it.value
        }
        callback.accept(response(emptyMap()), player(id))
        callback.accept(response(mapOf("q" to "x".repeat(257))), player(id))
        callback.accept(response(mapOf("q" to "diamond")), player(UUID.randomUUID()))
        assertTrue(committed.isEmpty())
        callback.accept(response(mapOf("q" to "diamond")), player(id))
        callback.accept(response(mapOf("q" to "")), player(id)) // Clearing the filter is valid.
        assertEquals(listOf("diamond", ""), committed)
        owner.begin(id) // A later redraw invalidates the previous frame's callback.
        callback.accept(response(mapOf("q" to "stone")), player(id))
        assertEquals(listOf("diamond", ""), committed)
    }

    @Test fun disabledAndHiddenButtonsRecheckLatestStateBeforeDispatch() {
        val id = UUID.randomUUID()
        val owner = DialogSessions()
        val scope = owner.begin(id).component("button")
        var clicks = 0
        var state = ButtonState(onClick = { clicks++ })
        val click = scope.clickCallback(ControlAction.CLICK) { button.dispatch(state, UiClick(button.id, it)) }
        click.accept(player(id))
        state = state.copy(enabled = false)
        click.accept(player(id))
        state = state.copy(enabled = true, visible = false)
        click.accept(player(id))
        state = state.copy(visible = true)
        click.accept(player(UUID.randomUUID()))
        owner.begin(id)
        click.accept(player(id))
        assertEquals(1, clicks)
    }

    @Test fun buttonVisualStatesDoNotChangeInputBounds() {
        val normal = button.plan(ButtonState())!!
        val selected = button.plan(ButtonState(selected = true))!!
        val disabled = button.plan(ButtonState(selected = true, enabled = false))!!
        assertEquals(listOf("test:normal", "test:selected", "test:disabled"), listOf(normal, selected, disabled).map { it.visual.sprites[0].asset })
        assertEquals(normal.input.bounds, selected.input.bounds)
        assertEquals(normal.input.bounds, disabled.input.bounds)
        assertFalse(disabled.input.enabled)
        assertNull(button.plan(ButtonState(visible = false)))
        assertEquals(100f, normal.input.bounds.width)
        assertEquals(28f, normal.input.bounds.height)
    }

    @Test fun iconOnlyAndMixedButtonsHaveAccessibleFallbacksAndSeparateLayers() {
        val iconOnly = ButtonComponent("test:icon", "", 28, 28, style, "Next page", "test:icon")
        val plan = iconOnly.plan(ButtonState())!!
        assertTrue(plan.visual.labels.isEmpty())
        assertEquals(2, plan.visual.sprites.size)
        assertEquals("Next page", plan.input.tooltip)
        val mixed = ButtonComponent("test:mixed", "Next", 100, 28, style, icon = "test:icon").plan(ButtonState())!!
        assertTrue(mixed.visual.labels.single().x >= mixed.visual.sprites[1].x + mixed.visual.sprites[1].width)
        assertFailsWith<IllegalArgumentException> { ButtonComponent("test:bad", "", 28, 28, style) }
    }

    @Test fun repeatedButtonsKeepScopesAndTransformsIndependent() {
        val assets = assets()
        val context = assets.context(base)
        val definition = button.definition(assets, WidgetFonts(8))
        val callbackFrame = DialogSessions().begin(UUID.randomUUID())
        val a = definition.instantiate(session = callbackFrame)
        val b = definition.instantiate(session = callbackFrame)
        assertNotEquals(a.scope("click")!!.instanceId, b.scope("click")!!.instanceId)
        a.update { it.copy(selected = true, label = "Changed") }
        assertFalse(b.state.selected); assertNull(b.state.label)
        // Preview instances avoid native callback registration; geometry uses the real grid adapter.
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            include(definition.instantiate(a.state), x = 7, y = 18, instanceId = "left")
            include(definition.instantiate(), x = 130, y = 54, zIndex = 3, instanceId = "right")
        }
        assertEquals(listOf(7f, 130f), grid.hitRegions.map { it.x })
        assertEquals(listOf(18f, 54f), grid.hitRegions.map { it.y })
        assertEquals(2, grid.hitRegions.map { it.id }.distinct().size)
        val backgrounds = grid.buildScene(context).commands.filter { it.layerId == "sprite-0" }
        assertEquals(listOf(7f, 130f), backgrounds.map { it.x })
        assertEquals(listOf(18f, 54f), backgrounds.map { it.y })
        assertEquals(listOf(0, 3), backgrounds.map { it.zIndex })
        assertTrue(backgrounds.all { it.width == 100f && it.height == 28f })
    }

    @Test fun controlAdapterKeepsEventsOutOfDecorativeGlyphs() {
        val assets = assets()
        val context = assets.context(base)
        val click = ClickEvent.runCommand("/example")
        val grid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            renderControl(button.plan(ButtonState())!!, assets, WidgetFonts(8), click)
        }
        assertEquals(click, grid.hitRegions.single().click)
        assertTrue(grid.buildScene(context).commands.all { it.source.clickEvent() == null })
        val disabledGrid = GridBuilder(context).apply {
            renderOrder = GridRenderOrder.LAYER_MAJOR
            interactionMode = GridInteractionMode.REGIONS
            renderControl(button.plan(ButtonState(enabled = false))!!, assets, WidgetFonts(8), click)
        }
        assertNull(disabledGrid.hitRegions.single().click)
        assertFailsWith<IllegalArgumentException> { GridBuilder(context).renderControl(button.plan(ButtonState())!!, assets, WidgetFonts(8), click) }
    }

    @Test fun togglesPublishTypedValuesAndKeepCopiesIndependent() {
        val toggle = ToggleComponent("test:toggle", "Enabled", 100, style = style)
        val definition = toggle.definition(assets(), WidgetFonts(8))
        val values = mutableListOf<UiValueCommit<Boolean>>()
        val left = definition.instantiate(ToggleState(onCommit = values::add))
        val right = definition.instantiate()
        val id = UUID.randomUUID()
        val scope = DialogSessions().begin(id).component("toggle")
        val callback = scope.clickCallback(ControlAction.CLICK) { toggle.dispatch(left, it) }
        callback.accept(player(id)); callback.accept(player(id))
        assertEquals(listOf(true, false), values.map { it.event.value })
        assertTrue(values.all { it.controlId == "test:toggle" && it.event.action == ControlAction.VALUE_COMMIT })
        assertFalse(right.state.value)
        left.update { it.copy(enabled = false) }
        callback.accept(player(id))
        assertEquals(2, values.size)
    }

    @Test fun paginationHasStableBoundariesAndRejectsInvalidState() {
        assertEquals(PaginationState(), PaginationState().next().previous())
        assertFalse(PaginationState().canNext); assertFalse(PaginationState().canPrevious)
        val last = PaginationState(2, 3)
        assertEquals(last, last.next())
        assertEquals(1, last.previous().index)
        assertFailsWith<IllegalArgumentException> { PaginationState(3, 3) }
        assertFailsWith<IllegalArgumentException> { PaginationState(0, 0) }
    }

    private val base = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 6f
        override fun move(pixels: Float): Component = Component.empty()
    }
    private fun assets(): UiAssets {
        val png = ByteArrayOutputStream().also { out ->
            val image = BufferedImage(18, 18, BufferedImage.TYPE_INT_ARGB)
            for (y in 0..17) for (x in 0..17) image.setRGB(x, y, -1)
            ImageIO.write(image, "png", out)
        }.toByteArray()
        return UiAssets().apply { for (id in listOf("normal", "selected", "disabled", "icon")) importPng("test:$id", png) }
    }
    private fun player(id: UUID): Player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) { "getUniqueId" -> id; "toString" -> id.toString(); else -> error(method.name) }
    } as Player
    private fun response(values: Map<String, Any>, beforeRead: () -> Unit = {}): DialogResponseView =
        Proxy.newProxyInstance(DialogResponseView::class.java.classLoader, arrayOf(DialogResponseView::class.java)) { _, method, args ->
            beforeRead()
            val value = values[args!![0]]
            when (method.name) { "getFloat" -> value as? Float; "getText" -> value as? String; "getBoolean" -> value as? Boolean; else -> error(method.name) }
        } as DialogResponseView
}
