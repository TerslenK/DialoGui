package io.terslenk.dialoGui.viewport

import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.DialogCallbackScope
import io.terslenk.dialoGui.dialog.DialogSessions
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.entity.Player
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Resource-pack shader helper for Minecraft 26.3+ viewport calibration.
 *
 * Writes `assets/minecraft/shaders/core/text.vsh`, which leaves all normal text untouched
 * and highlights the matching calibration preset marker (`#D4DFE0`..`#D4DFEF`) in bright
 * green on vanilla/Sodium clients using the GUI orthographic projection matrix (`ProjMat`).
 * Clients running Iris/OptiFine shader packs bypass core shaders and can use the built-in
 * single-bar visual fit tester in [ViewportCalibrationDialog].
 */
object ViewportCalibration {
    const val TEXT_VERTEX_SHADER_PATH = "assets/minecraft/shaders/core/text.vsh"

    fun textVertexShaderSource(): String = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require

        #if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
        #include <minecraft:fog.glsl>
        #include <minecraft:sample_lightmap.glsl>
        #endif

        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>

        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec4 Color;
        layout(location = 2) in vec2 UV0;
        #if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
        layout(location = 3) in ivec2 UV2;
        #endif

        #if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
        uniform sampler2D Sampler2;
        layout(location = 0) out float sphericalVertexDistance;
        layout(location = 1) out float cylindricalVertexDistance;
        #endif

        layout(location = 2) out vec4 vertexColor;
        layout(location = 3) out vec2 texCoord0;

        void main() {
            gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

        #if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
            sphericalVertexDistance = fog_spherical_distance(Position);
            cylindricalVertexDistance = fog_cylindrical_distance(Position);
            vertexColor = Color * sample_lightmap(Sampler2, UV2);
        #else
            vertexColor = Color;
        #ifdef IS_GUI
            ivec3 dialoGuiRgb = ivec3(round(Color.rgb * 255.0));
            if (dialoGuiRgb.r == ${ViewportPreset.MARKER_RED} && dialoGuiRgb.g == ${ViewportPreset.MARKER_GREEN} && dialoGuiRgb.b >= ${ViewportPreset.MARKER_BLUE_BASE} && dialoGuiRgb.b <= ${ViewportPreset.MARKER_BLUE_BASE + ViewportPreset.COUNT - 1}) {
                int dialoGuiBucket = dialoGuiRgb.b - ${ViewportPreset.MARKER_BLUE_BASE};
                float dialoGuiWidth = 2.0 / max(ProjMat[0][0], 0.0001);
                int dialoGuiMatched = clamp(int(floor((dialoGuiWidth - ${ViewportPreset.MIN_WIDTH}.0 + 0.5) / ${ViewportPreset.STEP}.0)), 0, ${ViewportPreset.COUNT - 1});
                if (dialoGuiBucket == dialoGuiMatched) {
                    vertexColor = vec4(0.333333, 1.0, 0.333333, Color.a);
                } else {
                    vertexColor = vec4(0.55, 0.58, 0.62, Color.a);
                }
            }
        #endif
        #endif
            texCoord0 = UV0;
        }
    """.trimIndent() + "\n"

    fun writeResources(zip: ZipOutputStream) {
        zip.putNextEntry(ZipEntry(TEXT_VERTEX_SHADER_PATH).apply { time = 0 })
        zip.write(textVertexShaderSource().toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}

/**
 * One-click hybrid calibration dialog:
 * - Default view: compact, dead-center 4x4 grid (`254px` wide) of all 16 presets (`280px`..`880px`),
 *   fitting without scrolling on every viewport. On vanilla/Sodium clients, the exact matching
 *   preset glows bright green automatically via `core/text.vsh`.
 * - Shader-pack fallback ("Visual Fit Test"): tests one width bar at a time with `-40px` / `+40px`
 *   controls so Iris/OptiFine users can verify the widest bar that stays centered without clipping.
 */
class ViewportCalibrationDialog(
    private val gui: DialoGui,
    private val store: PlayerViewportStore,
    private val sessions: DialogSessions
) {
    private enum class Action { SELECT, RESET, OPEN_FIT_TEST, BACK_TO_GRID, STEP_DOWN, STEP_UP }

    fun open(player: Player, onComplete: ((Player, PlayerViewport) -> Unit)? = null) {
        showGrid(player, onComplete)
    }

    private fun showGrid(player: Player, onComplete: ((Player, PlayerViewport) -> Unit)?) {
        val current = store.get(player)
        val session = sessions.begin(player.uniqueId)
        val scope = session.component("dialo_gui/viewport_calibration")
        val after = if (onComplete != null) DialogBase.DialogAfterAction.NONE else DialogBase.DialogAfterAction.CLOSE
        val dialog = build(
            current = current,
            scope = scope,
            afterAction = after,
            onSelect = { target, preset ->
                val updated = store.set(target, preset.width)
                session.close()
                target.sendMessage(
                    Component.text("Dialog width calibrated to ${updated.width}px (${updated.tier.name.lowercase()}).", NamedTextColor.GREEN)
                )
                onComplete?.invoke(target, updated)
            },
            onReset = { target ->
                val reset = store.clear(target)
                session.close()
                target.sendMessage(
                    Component.text("Dialog width reset to default (${reset.width}px).", NamedTextColor.YELLOW)
                )
                if (onComplete != null) onComplete(target, reset) else showGrid(target, null)
            },
            onOpenFitTest = { target ->
                showFitTest(target, current.preset.index, onComplete)
            }
        )
        player.showDialog(dialog)
    }

    private fun showFitTest(player: Player, presetIndex: Int, onComplete: ((Player, PlayerViewport) -> Unit)?) {
        val index = presetIndex.coerceIn(0, ViewportPreset.COUNT - 1)
        val candidate = ViewportPreset.ALL[index]
        val session = sessions.begin(player.uniqueId)
        val scope = session.component("dialo_gui/viewport_fit_test")
        val dialog = buildFitTest(
            candidate = candidate,
            scope = scope,
            onSave = { target, preset ->
                val updated = store.set(target, preset.width)
                session.close()
                target.sendMessage(
                    Component.text("Dialog width calibrated to ${updated.width}px (${updated.tier.name.lowercase()}).", NamedTextColor.GREEN)
                )
                if (onComplete != null) onComplete(target, updated) else target.closeDialog()
            },
            onStep = { target, delta ->
                showFitTest(target, (index + delta).coerceIn(0, ViewportPreset.COUNT - 1), onComplete)
            },
            onBack = { target ->
                showGrid(target, onComplete)
            }
        )
        player.showDialog(dialog)
    }

    /** Builds the compact 4x4 calibration grid [Dialog] for rendering or offline inspection/testing. */
    fun build(
        current: PlayerViewport = PlayerViewport.DEFAULT,
        scope: DialogCallbackScope? = null,
        afterAction: DialogBase.DialogAfterAction = DialogBase.DialogAfterAction.CLOSE,
        onSelect: ((Player, ViewportPreset) -> Unit)? = null,
        onReset: ((Player) -> Unit)? = null,
        onOpenFitTest: ((Player) -> Unit)? = null
    ): Dialog {
        val buttons = ViewportPreset.ALL.map { preset ->
            val isCurrent = current.calibrated && current.preset.index == preset.index
            val text = if (isCurrent) "[${preset.label}]" else preset.label
            val label = Component.text(text)
                .color(preset.markerColor())
                .shadowColor(ShadowColor.none())
            val tooltip = Component.text(
                "Set dialog width to ${preset.width}px (${preset.tier.name.lowercase()})." +
                    if (isCurrent) " Currently selected." else "",
                NamedTextColor.GRAY
            )
            val action = if (scope != null && onSelect != null) {
                scope.action(Action.SELECT, preset.width.toString()) { event ->
                    onSelect(event.player, preset)
                }
            } else null
            ActionButton.create(label, tooltip, GRID_BUTTON_WIDTH, action)
        }

        val status = if (current.calibrated) {
            Component.text("Current: ${current.width}px (${current.tier.name.lowercase()})", NamedTextColor.AQUA)
        } else {
            Component.text("Current: ${current.width}px (default)", NamedTextColor.GRAY)
        }

        val fitTestLink = Component.text("[Visual Fit Test]", NamedTextColor.GOLD, TextDecoration.UNDERLINED)
            .hoverEvent(HoverEvent.showText(Component.text("Using shader packs? Test width bars manually without shaders.", NamedTextColor.GRAY)))
            .let { comp ->
                if (scope != null && onOpenFitTest != null) {
                    comp.clickEvent(scope.click(Action.OPEN_FIT_TEST) { onOpenFitTest(it.player) })
                } else comp
            }

        val resetLink = Component.text("[Reset (${store.defaultWidth}px)]", NamedTextColor.RED, TextDecoration.UNDERLINED)
            .hoverEvent(HoverEvent.showText(Component.text("Reset dialog width to default (${store.defaultWidth}px).", NamedTextColor.GRAY)))
            .let { comp ->
                if (scope != null && onReset != null) {
                    comp.clickEvent(scope.click(Action.RESET) { onReset(it.player) })
                } else comp
            }

        return gui.buildDialog(Component.text("Dialog Screen Calibration")) {
            this.afterAction = afterAction
            type = DialogType.multiAction(buttons, null, GRID_COLUMNS)
            body {
                plainMessage(
                    Component.text("Click the ", NamedTextColor.WHITE)
                        .append(Component.text("GREEN", NamedTextColor.GREEN))
                        .append(Component.text(" size below (auto-detected).", NamedTextColor.WHITE)),
                    GRID_TOTAL_WIDTH
                )
                plainMessage(status, GRID_TOTAL_WIDTH)
                plainMessage(
                    Component.empty().append(fitTestLink).append(Component.text("   ")).append(resetLink),
                    GRID_TOTAL_WIDTH
                )
            }
        }
    }

    /** Builds the shader-pack fallback single-bar visual fit tester for [candidate]. */
    fun buildFitTest(
        candidate: ViewportPreset,
        scope: DialogCallbackScope? = null,
        onSave: ((Player, ViewportPreset) -> Unit)? = null,
        onStep: ((Player, Int) -> Unit)? = null,
        onBack: ((Player) -> Unit)? = null
    ): Dialog {
        val barLabel = Component.text("◀  ${candidate.label} — Click to Save  ▶")
            .color(candidate.markerColor())
            .shadowColor(ShadowColor.none())
        val saveAction = if (scope != null && onSave != null) {
            scope.action(Action.SELECT, candidate.width.toString()) { onSave(it.player, candidate) }
        } else null
        // Account for Minecraft's ScrollableLayout reserve (20px = 10px left + 10px right)
        // so a 640px preset fits edge-to-edge on a 640px viewport without clipping.
        val testBar = ActionButton.create(
            barLabel,
            Component.text("Save ${candidate.label} as your dialog width.", NamedTextColor.GRAY),
            (candidate.width - PlayerViewport.DEFAULT_MARGIN).coerceAtLeast(100),
            saveAction
        )

        val smallerLink = if (candidate.index > 0) {
            Component.text("[ -40px ]", NamedTextColor.YELLOW, TextDecoration.UNDERLINED)
                .hoverEvent(HoverEvent.showText(Component.text("Try ${candidate.width - ViewportPreset.STEP}px", NamedTextColor.GRAY)))
                .let { comp ->
                    if (scope != null && onStep != null) comp.clickEvent(scope.click(Action.STEP_DOWN) { onStep(it.player, -1) }) else comp
                }
        } else {
            Component.text("[ -40px ]", NamedTextColor.DARK_GRAY)
        }

        val largerLink = if (candidate.index < ViewportPreset.COUNT - 1) {
            Component.text("[ +40px ]", NamedTextColor.GREEN, TextDecoration.UNDERLINED)
                .hoverEvent(HoverEvent.showText(Component.text("Try ${candidate.width + ViewportPreset.STEP}px", NamedTextColor.GRAY)))
                .let { comp ->
                    if (scope != null && onStep != null) comp.clickEvent(scope.click(Action.STEP_UP) { onStep(it.player, 1) }) else comp
                }
        } else {
            Component.text("[ +40px ]", NamedTextColor.DARK_GRAY)
        }

        val backLink = Component.text("[ Back ]", NamedTextColor.GRAY, TextDecoration.UNDERLINED)
            .let { comp ->
                if (scope != null && onBack != null) comp.clickEvent(scope.click(Action.BACK_TO_GRID) { onBack(it.player) }) else comp
            }

        return gui.buildDialog(Component.text("Visual Fit Test (${candidate.label})")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            type = DialogType.multiAction(listOf(testBar), null, 1)
            body {
                plainMessage(
                    Component.text(
                        "Increase +40px until the bar shifts right or clips off-screen, then step back -40px and click the bar to save.",
                        NamedTextColor.GRAY
                    ),
                    GRID_TOTAL_WIDTH
                )
                plainMessage(
                    Component.empty()
                        .append(smallerLink)
                        .append(Component.text("   "))
                        .append(largerLink)
                        .append(Component.text("   "))
                        .append(backLink),
                    GRID_TOTAL_WIDTH
                )
            }
        }
    }

    companion object {
        const val GRID_COLUMNS = 4
        const val GRID_BUTTON_WIDTH = 62
        const val GRID_TOTAL_WIDTH = GRID_COLUMNS * GRID_BUTTON_WIDTH + (GRID_COLUMNS - 1) * 2 // 254px
    }
}
