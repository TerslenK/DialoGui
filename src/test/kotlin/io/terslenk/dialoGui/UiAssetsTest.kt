package io.terslenk.dialoGui

import com.google.gson.JsonParser
import io.terslenk.dialoGui.assets.*
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.TextDecoration
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

class UiAssetsTest {
    private val base = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String): Float =
            (component as? TextComponent)?.content()?.length?.times(6f) ?: 0f
        override fun move(pixels: Float) = Component.empty()
    }

    @Test fun importedProjectsShareOnePackRegistryAndRejectCollisionsAtomically() {
        val assets=UiAssets().importPng("test:existing",png(4,6))
        val bundle=Path.of("tests/fixtures/component_inventory_linked.dialog")
        assets.importBundle(bundle)
        assets.texture("test:existing");assets.texture("editor:legacy/52")
        val before=assets.manifest()
        assertFailsWith<IllegalArgumentException>{assets.importBundle(bundle)}
        assertEquals(before,assets.manifest())
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use{assets.writeResources(it)}
        val names=mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use{zip->
            while(true){val entry=zip.nextEntry?:break;names+=entry.name;zip.closeEntry()}
        }
        assertEquals(names.size,names.distinct().size)
        assertEquals(1,names.count{it=="dialogui-assets-manifest.json"})
    }

    @Test fun idsAndGlyphsStayStableAcrossRegistrationOrderAndUnrelatedAssets() {
        val png = png(4, 6)
        val a = UiAssets().importPng("inventory:slot", png).importPng("inventory:arrow", png)
        val b = UiAssets().importPng("inventory:arrow", png).importPng("inventory:slot", png)
        assertEquals(a.texture("inventory:slot"), b.texture("inventory:slot"))
        assertNotEquals(a.texture("inventory:slot").font(), a.texture("inventory:arrow").font())
        assertEquals(a.manifest(), b.manifest())
        assertFailsWith<IllegalArgumentException> { a.importPng("inventory:slot", png) }
        for (id in listOf("../slot", "a:../slot", "a:/slot", "a:x//y", "A:slot", "a:x\\y")) {
            assertFailsWith<IllegalArgumentException> { a.importPng(id, png) }
        }
    }

    @Test fun transparentMarginsAndEmptyCellsHaveMinecraftAdvances() {
        val a = UiAssets().importPng("test:strip", png(12, 6) { x, _ -> if (x in 4..6) -1 else 0 },
            UiAssetKind.SHEET, columns = 3)
        assertEquals(listOf(1f, 4f, 1f), (0..2).map { a.metrics("test:strip", it).advance })
        val c = a.sprite("test:strip", 1)
        val ctx = a.context(base)
        assertEquals(4f, ctx.measureWidth(c))
        assertEquals(5f, ctx.measureWidth(c.decorate(TextDecoration.BOLD)))
        assertEquals(10f, ctx.measureWidth(Component.text("a").append(c)))
        assertEquals(4f, ctx.measureWidth(Component.empty().font(c.font()).append(Component.text("\uE001"))))
    }

    @Test fun resizeAndNegativeShiftPreservePixelsMetricsAndEvents() {
        val a = UiAssets().importPng("test:slot", png(4, 6))
        val ctx = a.context(base)
        val original = a.texture("test:slot").clickEvent(ClickEvent.runCommand("/test"))
        val resized = ctx.renderTile(original, 8, 10, -12f)
        assertEquals(9f, ctx.measureWidth(resized))
        assertEquals(original.clickEvent(), resized.clickEvent())
        val files = output(a)
        val font = resized.font()!!
        val provider = JsonParser.parseString(files.getValue("assets/${font.namespace()}/font/${font.value()}.json").decodeToString())
            .asJsonObject.getAsJsonArray("providers")[0].asJsonObject
        assertEquals(18, provider["ascent"].asInt) // native min(8,6) + 12 up
        assertEquals(18, provider["height"].asInt)
        val texture = provider["file"].asString.split(':')
        val image = ImageIO.read(ByteArrayInputStream(files.getValue("assets/${texture[0]}/textures/${texture[1]}")))
        assertEquals(8, image.width)
        assertEquals(-1, image.getRGB(7, 9))
        assertEquals(0, image.getRGB(7, 10))
    }

    @Test fun nineSliceAndBlobUseExistingAutotileOrdering() {
        val a = UiAssets().importPng("gui:nine", png(6, 6), UiAssetKind.NINE_SLICE, 3, 3)
            .importPng("gui:blob", png(16, 12), UiAssetKind.BLOB, 8, 6)
        assertEquals(a.sprite("gui:nine", 0), a.tileset("gui:nine").getTile(false,false,true,true,false,false,false,false))
        assertEquals(a.sprite("gui:nine", 4), a.tileset("gui:nine").getTile(true,true,true,true,true,true,true,true))
        assertEquals(a.sprite("gui:blob", 14), a.tileset("gui:blob").getTile(true,true,true,true,true,true,true,true))
        assertFailsWith<IllegalArgumentException> { a.importPng("gui:bad", png(7,6), UiAssetKind.NINE_SLICE, 3, 3) }
        assertFailsWith<IllegalStateException> { a.tileset("missing:tile") }
    }

    @Test fun styleStatesResolveNamedTexturesAndUseNormalFallback() {
        val a = UiAssets().importPng("gui:normal", png(2, 2)).importPng("gui:disabled", png(2, 2))
            .style("gui:button", UiAssetStyle("gui:normal", disabled = "gui:disabled"))
        assertEquals(a.texture("gui:normal"), a.styled("gui:button", UiAssetState.HOVERED))
        assertEquals(a.texture("gui:disabled"), a.styled("gui:button", UiAssetState.DISABLED))
        assertFailsWith<IllegalStateException> { a.style("gui:invalid", UiAssetStyle("gui:missing")) }
    }

    @Test fun packContainsEveryProviderTextureAndDeduplicatesIdenticalPixels() {
        val a = UiAssets().importPng("a:slot", png(2, 2)).importPng("b:slot", png(2, 2))
        val first = output(a)
        assertEquals(1, first.keys.count { it.endsWith(".png") })
        assertEquals(2, first.keys.count { "/font/" in it })
        assertTrue("dialogui-assets-manifest.json" in first)
        val second = output(a)
        assertEquals(first.keys, second.keys)
        first.forEach { (path, bytes) -> assertContentEquals(bytes, second.getValue(path)) }
        first.filterKeys { "/font/" in it }.values.forEach { bytes ->
            val providers = JsonParser.parseString(bytes.decodeToString()).asJsonObject.getAsJsonArray("providers")
            providers.forEach { p ->
                val (namespace, file) = p.asJsonObject["file"].asString.split(':')
                assertTrue("assets/$namespace/textures/$file" in first)
            }
        }
    }

    @Test fun pngValidationRejectsDisguisedFormatsAndBadDimensions() {
        assertFailsWith<IllegalArgumentException> { UiAssets().importPng("a:bad", "not png".toByteArray()) }
        assertFails { UiAssets().importPng("a:bad", byteArrayOf(-119,80,78,71,13,10,26,10)) }
        assertFailsWith<IllegalArgumentException> { UiAssets().importPng("a:bad", png(2,2), width = 0) }
    }

    @Test fun editorManifestBuildsANamedGridAndRejectsMissingFilesAndTraversal() {
        val manifest = """{"version":1,"assets":[{"id":"editor:slot","kind":"texture","file":"assets/editor/textures/ui/slot.png","width":4,"height":6}]}"""
        val png = png(4, 6)
        val path = Files.createTempFile("dialogui-assets", ".dialog")
        try {
            Files.write(path, zip(mapOf("dialogui-assets.json" to manifest.toByteArray(), "assets/editor/textures/ui/slot.png" to png)))
            val assets = UiAssets.fromBundle(path)
            val context = assets.context(base)
            // Same API emitted by the web editor; compiles and renders without manual fonts.
            val grid = GridBuilder(context).apply {
                renderOrder = GridRenderOrder.LAYER_MAJOR
                layer { structure("T"); ingredient('T', assets.texture("editor:slot")) }
            }.build()
            assertTrue(grid.width > 0)
            assertEquals(5f, context.measureWidth(assets.texture("editor:slot")))
            Files.write(path, zip(mapOf("dialogui-assets.json" to manifest.toByteArray())))
            assertFailsWith<IllegalStateException> { UiAssets.fromBundle(path) }
            Files.write(path, zip(mapOf("../outside.png" to png)))
            assertFailsWith<IllegalArgumentException> { UiAssets.fromBundle(path) }
        } finally { Files.deleteIfExists(path) }
    }

    @Test fun actualEditorExportLoadsAndItsGeneratedKotlinBuildsWithoutManualFonts() {
        val assets = UiAssets.fromBundle(Path.of("tests/fixtures/named_assets.dialog"))
        val context = assets.context(base)
        val grid = generatedNamedAssetFixture(assets, context)
        assertTrue(grid.width >= 18)
        assertEquals(18, assets.metrics("editor:slot").width)
        assertTrue(output(assets).keys.any { it.endsWith(".png") })
    }

    private fun png(w: Int, h: Int, color: (Int, Int) -> Int = { _, _ -> -1 }): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) image.setRGB(x, y, color(x, y))
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
    private fun zip(files: Map<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> files.forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
        } }
    }.toByteArray()
    private fun output(assets: UiAssets): Map<String, ByteArray> {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use(assets::writeResources)
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) { val entry = zip.nextEntry ?: break; result[entry.name] = zip.readAllBytes() }
        }
        return result
    }
}
