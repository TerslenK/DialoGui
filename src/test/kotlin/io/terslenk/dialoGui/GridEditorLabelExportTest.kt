package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.dialog.DialogParser
import io.terslenk.dialoGui.layout.BuiltGrid
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GridEditorLabelExportTest {
    private fun parseBundle(context: DialoGuiContext, json: String): BuiltGrid {
        val file = Files.createTempFile("dialogui-preview-", ".dialog").toFile()
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("dialog.json"))
                zip.write(json.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            return DialogParser.parseToGrid(context, file)
        } finally {
            file.delete()
        }
    }

    @Test
    fun bundleLabelsUseExportedMetricsAndReserveTheirFullVerticalExtent() {
        val context = object : DialoGuiContext {
            override fun measureWidth(component: Component, lang: String): Float =
                error("Measured bundle labels must not use approximate context widths")
            override fun move(pixels: Float) = Component.text("[MOVE:$pixels]")
            override fun shiftVertically(component: Component, pixels: Int): Component =
                error("The label's font ascent already encodes its vertical position")
        }
        val built = parseBundle(context, """
            {"gridWidth":9,"gridHeight":6,"globalRowHeight":18,"layers":[],"customBrushes":[],
             "labels":[{"text":"Crafting","x":12,"y":72,"size":10,"w":52,"h":10,"advance":50}]}
        """.trimIndent())
        fun flatten(node: Component): String =
            (if (node is TextComponent) node.content() else "") + node.children().joinToString("") { flatten(it) }
        assertEquals(64, built.width)
        assertEquals(9, flatten(built.component).count { it == '\n' })
        assertTrue(flatten(built.component).contains("[MOVE:12.0]"))
    }

    @Test
    fun bundleTextureRunsPreserveTheirDimensionsAndFractionalOffsets() {
        val rendered = mutableListOf<Triple<Int?, Int?, Float>>()
        val moves = mutableListOf<Float>()
        val context = object : DialoGuiContext {
            override fun measureWidth(component: Component, lang: String) = 48f
            override fun move(pixels: Float): Component { moves += pixels; return Component.empty() }
            override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float): Component {
                rendered += Triple(width, height, offsetY)
                return component
            }
        }
        parseBundle(context, """
            {"gridWidth":1,"gridHeight":1,"globalRowHeight":18,"layers":[],"labels":[],
             "customBrushes":[{"char":"T","assignedUnicode":"\ue100"}],
             "renderLayers":[{"offsetX":-0.5,"offsetY":0.5,"cellW":18,"cellH":18,
               "renderW":48,"renderH":20,"grid":[["T"]]}]}
        """.trimIndent())
        assertEquals(listOf(Triple<Int?, Int?, Float>(48, 20, 1.5f)), rendered)
        assertTrue(-0.5f in moves)
    }

    @Test
    fun exportedLabelUsesItsOwnMetricsAndPreservesItsFontWithoutContextResizing() {
        val context = object : DialoGuiContext {
            override fun measureWidth(component: Component, lang: String): Float =
                error("Generated labels must supply their own bitmap advance")
            override fun move(pixels: Float) = Component.text("[MOVE:$pixels]")
            override fun shiftVertically(component: Component, pixels: Int): Component =
                error("Label Y is already encoded in its bitmap ascent")
        }
        // Same shape as the editor export. The matching bitmap has an advance
        // of 41px, and its provider supplies the label's size and vertical offset.
        val built = GridBuilder(context).apply {
            rowHeight = 18
            layer {
                offsetX = 12
                alignment = GridAlignment.LEFT
                defaultCharWidth = 42
                structure("L", "", "")
                measureWidth = { 41f }
                ingredient('L', Component.text("\ue000")
                    .font(Key.key("dialo_gui:editor_labels"))
                    .color(TextColor.color(0xffffff))
                    .style { it.shadowColor(ShadowColor.none()) })
            }
        }.build()
        val nodes = mutableListOf<TextComponent>()
        fun visit(node: Component) {
            if (node is TextComponent) nodes += node
            node.children().forEach(::visit)
        }
        visit(built.component)
        val glyph = nodes.single { it.content() == "\ue000" }
        assertEquals(Key.key("dialo_gui:editor_labels"), glyph.font())
        assertEquals(ShadowColor.none(), glyph.shadowColor())
        assertEquals(54, built.width)
        assertEquals(5, nodes.sumOf { node -> node.content().count { it == '\n' } })
        assertTrue(nodes.any { it.content() == "[MOVE:12.0]" })
    }
}
