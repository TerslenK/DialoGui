package io.terslenk.dialoGui.dialog

import com.google.gson.Gson
import com.google.gson.JsonObject
import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.layout.BuiltGrid
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import java.io.File
import java.io.InputStreamReader
import java.lang.StringBuilder
import java.util.zip.ZipFile
import kotlin.collections.iterator
import kotlin.math.ceil

/**
 * Utility for reading .dialog ZIP files exported by the Grid Editor.
 */
object DialogParser {

    private val GSON = Gson()

    /**
     * Extracts all `assets/` files from a .dialog ZIP to the target directory.
     * Use this to automatically merge the required resource pack files.
     */
    fun extractAssets(dialogZipFile: File, targetDir: File) {
        val root = targetDir.toPath().toAbsolutePath().normalize()
        ZipFile(dialogZipFile).use { zip ->
            for (entry in zip.entries()) {
                if (entry.name.startsWith("assets/") && !entry.isDirectory) {
                    val destination = root.resolve(entry.name.replace('\\', '/')).normalize()
                    require(destination.startsWith(root.resolve("assets"))) {
                        "Unsafe resource-pack entry: ${entry.name}"
                    }
                    val outFile = destination.toFile()
                    outFile.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        outFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }
    }

    /**
     * Parses the `dialog.json` from a .dialog ZIP file and configures a GridBuilder.
     */
    internal fun parseToGrid(context: DialoGuiContext, dialogZipFile: File): BuiltGrid {
        val json = ZipFile(dialogZipFile).use { zip ->
            val entry = zip.getEntry("dialog.json") ?: throw IllegalArgumentException("No dialog.json found in ${dialogZipFile.name}")
            zip.getInputStream(entry).use { input ->
                GSON.fromJson(InputStreamReader(input, Charsets.UTF_8), JsonObject::class.java)
            }
        }

        val builder = GridBuilder(context)
        
        if (json.has("globalRowHeight")) {
            builder.rowHeight = json.get("globalRowHeight").asInt
        }
        
        val gridWidth = json.get("gridWidth").asInt
        val gridHeight = json.get("gridHeight").asInt

        // Map custom brushes
        val customBrushSet = mutableSetOf<Char>()
        if (json.has("customBrushes")) {
            val brushes = json.getAsJsonArray("customBrushes")
            for (brushElement in brushes) {
                val brush = brushElement.asJsonObject
                val charStr = brush.get("char").asString
                if (charStr.isEmpty()) continue
                val c = charStr[0]
                customBrushSet.add(c)
                
                // The editor assigns a specific unicode character for the texture brush.
                val assignedUnicode = brush.get("assignedUnicode")?.asString
                if (assignedUnicode != null) {
                    builder.ingredient(c, Component.text(assignedUnicode)
                        .font(Key.key("dialo_gui:editor_brushes"))
                        .color(TextColor.color(0xffffff)))
                }
            }
        }

        // Standard editor tiles are blob autotiles, not ordinary 'M'/'S' text.
        // Match the built-in glyph blocks in the shipped resource pack.
        val baseFont = Key.key("dialo_gui:default")
        builder.autoTile('M', BlobTileset.fromUnicodeBlock('\uE000', baseFont))
        builder.autoTile('S', BlobTileset.fromUnicodeBlock('\uE100', baseFont))
        builder.ingredient('m', BlobTileset.fromUnicodeBlock('\uE000', baseFont).getTile(false, false, false, false, false, false, false, false))
        builder.ingredient('s', BlobTileset.fromUnicodeBlock('\uE100', baseFont).getTile(false, false, false, false, false, false, false, false))

        // Build standard layers
        if (json.has("layers") || json.has("renderLayers")) {
            // New exports include the same per-size texture runs used by the preview/DSL.
            val layers = json.getAsJsonArray(if (json.has("renderLayers")) "renderLayers" else "layers")
            for (layerElement in layers) {
                val layerJson = layerElement.asJsonObject
                
                // Determine bounding box of non-empty cells
                val rawGrid = layerJson.getAsJsonArray("grid")
                val layerHeight = maxOf(gridHeight, rawGrid.size())
                var layerWidth = gridWidth
                for (y in 0 until rawGrid.size()) {
                    layerWidth = maxOf(layerWidth, rawGrid.get(y).asJsonArray.size())
                }
                var minX = layerWidth
                var minY = layerHeight
                
                // Check if layer is completely empty
                var hasContent = false
                
                for (y in 0 until rawGrid.size()) {
                    val row = rawGrid.get(y).asJsonArray
                    for (x in 0 until row.size()) {
                        val cell = row.get(x).asString
                        if (cell != " " && cell.isNotEmpty()) {
                            hasContent = true
                            if (x < minX) minX = x
                            if (y < minY) minY = y
                        }
                    }
                }
                
                if (!hasContent) continue

                val cellW = layerJson.get("cellW").asInt
                val cellH = layerJson.get("cellH").asInt
                
                val expOffsetX = layerJson.get("offsetX").asFloat + (minX * cellW)
                val expOffsetY = layerJson.get("offsetY").asFloat + (minY * cellH)
                
                builder.layer {
                    if (expOffsetX != 0f) offsetX = expOffsetX
                    if (expOffsetY != 0f) offsetY = expOffsetY
                    if (cellW != 18) defaultCharWidth = cellW
                    if (cellH != builder.rowHeight) rowHeight = cellH
                    if (layerJson.has("renderW")) renderWidth = layerJson.get("renderW").asInt
                    if (layerJson.has("renderH")) renderHeight = layerJson.get("renderH").asInt
                    
                    val rowsList = mutableListOf<String>()
                    for (y in minY until rawGrid.size()) {
                        val rowArray = rawGrid.get(y).asJsonArray
                        val sb = StringBuilder()
                        for (x in minX until rowArray.size()) {
                            sb.append(rowArray.get(x).asString)
                        }
                        rowsList.add(sb.toString().trimEnd())
                    }
                    
                    // Remove trailing empty rows
                    while (rowsList.isNotEmpty() && rowsList.last().isEmpty()) {
                        rowsList.removeAt(rowsList.size - 1)
                    }
                    
                    structure(*rowsList.toTypedArray())
                }
            }
        }

        // Build labels (they become pseudo-layers)
        if (json.has("labels")) {
            val labels = json.getAsJsonArray("labels")
            for (i in 0 until labels.size()) {
                val label = labels.get(i).asJsonObject
                val lx = label.get("x").asInt
                val text = label.get("text").asString
                // Keep the old width fallback for bundles exported before measured metrics.
                val width = if (label.has("w")) label.get("w").asInt else (text.length * 6).coerceAtLeast(1)
                val height = label.get("h")?.asInt ?: label.get("size")?.asInt ?: 8
                val y = label.get("y")?.asInt ?: 0
                val advance = label.get("advance")?.asFloat
                val rowCount = ceil((y + height).toDouble() / builder.rowHeight).toInt().coerceAtLeast(1)
                
                builder.layer {
                    offsetX = lx
                    alignment = GridAlignment.LEFT
                    defaultCharWidth = width
                    structure("L", *Array(rowCount - 1) { "" })
                    if (advance != null) measureWidth = { advance }
                    
                    val unicodeChar = (0xe000 + i).toChar().toString()
                    ingredient('L', Component.text(unicodeChar)
                        .font(Key.key("dialo_gui:editor_labels"))
                        .color(TextColor.color(0xffffff))
                        .style { it.shadowColor(ShadowColor.none()) }
                    )
                }
            }
        }

        return builder.build()
    }
}
