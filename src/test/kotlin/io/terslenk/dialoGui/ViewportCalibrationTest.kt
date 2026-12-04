package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.demo.ImportedJeiProjectLayout
import io.terslenk.dialoGui.demo.JeiDemoDialog
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.WidgetFonts
import io.terslenk.dialoGui.layout.buildScene
import io.terslenk.dialoGui.viewport.PlayerViewport
import io.terslenk.dialoGui.viewport.PlayerViewportStore
import io.terslenk.dialoGui.viewport.ViewportCalibration
import io.terslenk.dialoGui.viewport.ViewportPreset
import io.terslenk.dialoGui.viewport.ViewportTier
import org.bukkit.entity.Player
import net.kyori.adventure.text.Component
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.util.UUID
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ViewportCalibrationTest {

    private fun fakePlayer(id: UUID = UUID.randomUUID()): Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "getUniqueId" -> id
                "equals" -> args?.firstOrNull() === this
                "hashCode" -> id.hashCode()
                "toString" -> "FakePlayer($id)"
                else -> error("Unexpected Player method in test: ${method.name}")
            }
        } as Player

    @Test
    fun allSixteenPresetsHaveUniqueWidthsAndMarkerColors() {
        assertEquals(16, ViewportPreset.ALL.size)
        assertEquals(280, ViewportPreset.ALL.first().width)
        assertEquals(880, ViewportPreset.ALL.last().width)
        assertEquals(16, ViewportPreset.ALL.map { it.width }.toSet().size)
        assertEquals(16, ViewportPreset.ALL.map { it.markerColor().value() }.toSet().size)

        ViewportPreset.ALL.forEachIndexed { index, preset ->
            assertEquals(index, preset.index)
            assertEquals(280 + index * 40, preset.width)
            val rgb = preset.markerColor()
            assertEquals(212, rgb.red())
            assertEquals(223, rgb.green())
            assertEquals(224 + index, rgb.blue())
        }
    }

    @Test
    fun presetLookupMatchesRealMinecraftResolutionsAndFloatPrecision() {
        // 854x480 @ GUI scale 3 = 284.6px
        assertEquals(280, ViewportPreset.forWidth(284.6).width)
        // 1280x720 @ GUI scale 4 = 320px
        assertEquals(320, ViewportPreset.forWidth(320).width)
        // 1280x720 @ GUI scale 3 = 426.6px
        assertEquals(400, ViewportPreset.forWidth(426.6).width)
        // 1920x1080 @ GUI scale 4 (Auto) = 480px
        assertEquals(480, ViewportPreset.forWidth(480).width)
        // 1920x1080 @ GUI scale 3 = 640px
        assertEquals(640, ViewportPreset.forWidth(640).width)
        // 2560x1440 @ GUI scale 3 = 853.3px
        assertEquals(840, ViewportPreset.forWidth(853.3).width)
        // 1920x1080 @ GUI scale 2 = 960px (clamped to max preset 880px)
        assertEquals(880, ViewportPreset.forWidth(960).width)
        // Floating-point inverse projection guard (2.0 / (2.0 / 600.0) = 599.99999)
        assertEquals(600, ViewportPreset.forWidth(599.99).width)
        assertEquals(560, ViewportPreset.forWidth(599.0).width)
        // Below minimum clamps cleanly to 280px
        assertEquals(280, ViewportPreset.forWidth(240).width)
    }

    @Test
    fun viewportHelpersComputeColumnsAndMultiBreakpointPresets() {
        val vp480 = PlayerViewport(480)
        assertEquals(ViewportTier.STANDARD, vp480.tier)
        assertEquals(460, vp480.safeContentWidth())
        assertEquals(14, vp480.fitColumns(cellWidth = 20, reservedWidth = 180, minColumns = 4, maxColumns = 20))

        val picked = vp480.select(
            280 to "p0", 320 to "p1", 360 to "p2", 400 to "p3",
            440 to "p4", 480 to "p5", 520 to "p6", 560 to "p7",
            600 to "p8", 640 to "p9", 680 to "p10", 720 to "p11",
            760 to "p12", 800 to "p13", 840 to "p14", 880 to "p15",
            fallback = "tiny"
        )
        assertEquals("p5", picked)
        assertEquals("tiny", PlayerViewport(240).select(280 to "p0", fallback = "tiny"))
    }

    @Test
    fun viewportStorePersistsAcrossCacheEvictionAndSupportsReset() {
        val store = PlayerViewportStore.inMemory(defaultWidth = 640)
        val alice = fakePlayer()

        val initial = store.get(alice)
        assertEquals(640, initial.width)
        assertFalse(initial.calibrated)
        assertFalse(store.isCalibrated(alice))

        val saved = store.set(alice, 480)
        assertEquals(480, saved.width)
        assertTrue(saved.calibrated)
        assertEquals(480, store.getCached(alice.uniqueId).width)

        // Evicting cache (simulating disconnect) leaves persistent storage intact.
        store.evict(alice.uniqueId)
        assertFalse(store.getCached(alice.uniqueId).calibrated)
        val reloaded = store.get(alice)
        assertEquals(480, reloaded.width)
        assertTrue(reloaded.calibrated)

        // Out-of-range values clamp safely.
        assertEquals(PlayerViewport.MIN_SUPPORTED_WIDTH, store.set(alice, 100).width)
        assertEquals(PlayerViewport.MAX_SUPPORTED_WIDTH, store.set(alice, 4000).width)

        val reset = store.clear(alice)
        assertEquals(640, reset.width)
        assertFalse(reset.calibrated)
        assertFalse(store.isCalibrated(alice))
    }

    @Test
    fun shaderWriterEmitsValidMinecraft263CoreTextVertexShader() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { ViewportCalibration.writeResources(it) }

        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }

        assertEquals(setOf(ViewportCalibration.TEXT_VERTEX_SHADER_PATH), entries.keys)
        val shader = entries.getValue(ViewportCalibration.TEXT_VERTEX_SHADER_PATH)
        assertTrue(shader.startsWith("#version 330"))
        assertTrue("#extension GL_ARB_separate_shader_objects : require" in shader)
        assertTrue("#include <minecraft:projection.glsl>" in shader)
        assertTrue("#include <minecraft:dynamictransforms.glsl>" in shader)
        assertTrue("#ifdef IS_GUI" in shader)
        assertTrue("layout(location = 0) in vec3 Position;" in shader)
        assertTrue("layout(location = 2) out vec4 vertexColor;" in shader)
        assertTrue("dialoGuiRgb.r == 212 && dialoGuiRgb.g == 223 && dialoGuiRgb.b >= 224 && dialoGuiRgb.b <= 239" in shader)
        assertTrue("280.0 + 0.5) / 40.0" in shader)
        assertFalse("#moj_import" in shader, "26.3 ShaderC requires #include instead of #moj_import")
    }

    @Test
    fun jeiLayoutPlanFitsEveryPresetWithoutOverflowAndPreserves640Default() {
        var previousSideBySideCols = 0
        for (preset in ViewportPreset.ALL) {
            val plan = JeiDemoDialog.JeiLayoutPlan.forViewport(PlayerViewport(preset.width))
            assertTrue(
                plan.totalWidth + JeiDemoDialog.JeiLayoutPlan.DIALOG_CHROME_WIDTH <= preset.width,
                "JEI plan for ${preset.width}px overflows dialog chrome: totalWidth=${plan.totalWidth}"
            )
            if (preset.width < 320) {
                assertTrue(plan.tabbed, "Expected tabbed compact mode at ${preset.width}px")
            } else {
                assertFalse(plan.tabbed, "Expected side-by-side mode at ${preset.width}px")
                assertTrue(
                    plan.jeiColumns >= previousSideBySideCols,
                    "JEI columns should not shrink as viewport grows (${preset.width}px: ${plan.jeiColumns} < $previousSideBySideCols)"
                )
                previousSideBySideCols = plan.jeiColumns
            }
        }

        // 640px default fits cleanly inside ScrollableLayout + MESSAGE_PADDING without clipping
        val classic = JeiDemoDialog.JeiLayoutPlan.forViewport(PlayerViewport.DEFAULT)
        assertFalse(classic.tabbed)
        assertEquals(9, classic.jeiColumns)
        assertEquals(212, classic.leftSpacer)
        assertEquals(32, classic.gap)
        assertEquals(604, classic.totalWidth)

        // Ultrawide expands JEI columns up to 15 while keeping inventory centered
        val ultrawide = JeiDemoDialog.JeiLayoutPlan.forViewport(PlayerViewport(880))
        assertEquals(15, ultrawide.jeiColumns)
        assertEquals(332, ultrawide.leftSpacer)
        assertEquals(844, ultrawide.totalWidth)
    }

    @Test
    fun dynamicJeiPanelBuildsExactGeometryAndHitRegionsAcrossColumnCounts() {
        val context = object : DialoGuiContext {
            override fun measureWidth(component: Component, lang: String) = 20f
            override fun move(pixels: Float): Component = Component.empty()
        }
        val jei = JeiDemoDialog(
            gui = DialoGui(context),
            fonts = WidgetFonts(8),
            sourceItems = listOf("minecraft:stone", "minecraft:diamond"),
            interactions = GridInteractionMode.REGIONS
        )
        val actions = mapOf(
            "jei_prev" to ImportedJeiProjectLayout.BrowserAction(null, false, "Previous page"),
            "jei_next" to ImportedJeiProjectLayout.BrowserAction(null, true, "Next page")
        )
        for (cols in listOf(5, 7, 10, 15)) {
            val grid = GridBuilder(context).apply {
                rowHeight = JeiDemoDialog.ROW_HEIGHT
                renderOrder = GridRenderOrder.LAYER_MAJOR
                interactionMode = GridInteractionMode.REGIONS
                include(jei.dynamicJeiStructure(cols, actions), instanceId = "jei")
            }
            val scene = grid.buildScene(context)
            val header = scene.commands.filter { it.layerId == "JEI / JEI header" }
            val panel = scene.commands.filter { it.layerId == "JEI / JEI panel" }
            assertEquals(cols, header.size, "Header cell count for $cols columns")
            assertEquals(cols * 13, panel.size, "Body cell count for $cols columns")
            assertEquals(cols * 20f, header.maxOf { it.x + it.width }, "Header width for $cols columns")
            assertEquals(2, grid.hitRegions.size, "Expected prev/next hit regions for $cols columns")
        }
    }
}
