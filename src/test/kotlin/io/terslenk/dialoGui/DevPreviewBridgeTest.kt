package io.terslenk.dialoGui

import com.google.gson.JsonParser
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.demo.DevPreviewBridge
import io.terslenk.dialoGui.dialog.DialogParser
import net.kyori.adventure.text.Component
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DevPreviewBridgeTest {
    @TempDir
    lateinit var tempDir: Path

    private fun sampleBundle(dialogJson: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("dialog.json"))
            zos.write(dialogJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }.toByteArray()

    @Test
    fun bridgeHandlesHealthCorsPreviewUploadAndRejectsInvalidOrOversizedPayloads() {
        val received = AtomicReference<Path?>()
        val bridge = DevPreviewBridge(
            port = 0,
            stagingDir = tempDir.resolve("staging"),
            maxBodyBytes = 4096,
            onlinePlayers = { 2 }
        ) { file ->
            received.set(file.toPath())
            DevPreviewBridge.PreviewResponse(ok = true, screen = "Shop", players = 2, assetsUpdated = false)
        }
        bridge.start()
        try {
            val client = HttpClient.newHttpClient()
            val baseUrl = "http://127.0.0.1:${bridge.actualPort}"

            // 1. Health endpoint with file:// Origin ("null") succeeds with CORS header.
            val health = client.send(
                HttpRequest.newBuilder(URI("$baseUrl/health"))
                    .header("Origin", "null")
                    .GET().build(),
                HttpResponse.BodyHandlers.ofString()
            )
            assertEquals(200, health.statusCode())
            assertEquals("null", health.headers().firstValue("Access-Control-Allow-Origin").orElse(null))
            val healthJson = JsonParser.parseString(health.body()).asJsonObject
            assertTrue(healthJson["ok"].asBoolean)
            assertEquals(2, healthJson["players"].asInt)

            // 2. Untrusted remote Origin is rejected with 403.
            val evil = client.send(
                HttpRequest.newBuilder(URI("$baseUrl/health"))
                    .header("Origin", "https://evil.example")
                    .GET().build(),
                HttpResponse.BodyHandlers.ofString()
            )
            assertEquals(403, evil.statusCode())

            // 3. Valid .dialog bundle POST invokes callback and returns JSON summary.
            val bundleBytes = sampleBundle("""{"gridWidth":4,"gridHeight":3,"globalRowHeight":18,"layers":[]}""")
            val upload = client.send(
                HttpRequest.newBuilder(URI("$baseUrl/preview"))
                    .header("Origin", "http://localhost:5173")
                    .header("Content-Type", "application/zip")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(bundleBytes))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            )
            assertEquals(200, upload.statusCode())
            assertEquals("http://localhost:5173", upload.headers().firstValue("Access-Control-Allow-Origin").orElse(null))
            val uploadJson = JsonParser.parseString(upload.body()).asJsonObject
            assertTrue(uploadJson["ok"].asBoolean)
            assertEquals("Shop", uploadJson["screen"].asString)
            assertEquals(2, uploadJson["players"].asInt)
            assertNotNull(received.get())
            assertTrue(Files.isRegularFile(received.get()!!))

            // 4. Non-ZIP / invalid bundle rejected with 400.
            val badZip = client.send(
                HttpRequest.newBuilder(URI("$baseUrl/preview"))
                    .POST(HttpRequest.BodyPublishers.ofString("not a zip"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            )
            assertEquals(400, badZip.statusCode())

            // 5. Payload exceeding maxBodyBytes rejected with 413.
            val tooBig = client.send(
                HttpRequest.newBuilder(URI("$baseUrl/preview"))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(ByteArray(5000)))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            )
            assertEquals(413, tooBig.statusCode())
        } finally {
            bridge.stop()
        }
        assertFalse(bridge.isRunning)
    }

    @Test
    fun dialogParserKeepsSmallerLayerTilesBeyondBaseGridCount() {
        // Base grid is 4x3 @ 18px (72x54 px), while compact 9x9 overlay layer spans 8x6 cells.
        val rows = MutableList(6) { MutableList(8) { " " } }
        rows[5][7] = "S" // far bottom-right cell outside base 4x3 count!
        val gridJson = rows.joinToString(",", "[", "]") { row ->
            row.joinToString(",", "[", "]") { "\"$it\"" }
        }
        val dialogJson = """
            {
              "gridWidth": 4,
              "gridHeight": 3,
              "globalRowHeight": 18,
              "layers": [
                {
                  "name": "Compact Overlay",
                  "offsetX": 0,
                  "offsetY": 0,
                  "cellW": 9,
                  "cellH": 9,
                  "renderW": 9,
                  "renderH": 9,
                  "grid": $gridJson
                }
              ]
            }
        """.trimIndent()
        val bundlePath = tempDir.resolve("compact.dialog")
        Files.write(bundlePath, sampleBundle(dialogJson))

        val context = object : DialoGuiContext {
            override fun measureWidth(component: Component, lang: String) = 9f
            override fun move(pixels: Float) = Component.empty()
            override fun renderTile(component: Component, width: Int?, height: Int?, offsetY: Float) = component
        }
        val built = DialogParser.parseToGrid(context, bundlePath.toFile())
        // Tile at col=7, cellW=9 -> offsetX=63 + 9 = 72px width (must not be clipped by base gridWidth=4).
        assertTrue(built.width >= 72, "Expected compact overlay tile at x=63..72px to be included, got width=${built.width}")
    }
}
