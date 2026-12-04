package io.terslenk.dialoGui.demo

import com.google.gson.JsonObject
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/**
 * Opt-in loopback-only HTTP bridge (`127.0.0.1`) that receives `.dialog` bundles pushed
 * from the DialoGui web editor and triggers live in-game hot-reload previews.
 *
 * Security invariants:
 * - Binds strictly to the IPv4 loopback address (`127.0.0.1`), never `0.0.0.0`.
 * - Only accepts requests with no `Origin` header, `Origin: null` (local `file://` editor),
 *   or an `http://localhost` / `http://127.0.0.1` origin.
 * - Enforces a hard request payload cap ([maxBodyBytes], default 16 MiB).
 */
class DevPreviewBridge(
    private val port: Int = DEFAULT_PORT,
    private val stagingDir: Path,
    private val maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
    private val onlinePlayers: () -> Int = { 0 },
    private val onPreviewBundle: (File) -> PreviewResponse
) {
    data class PreviewResponse(
        val ok: Boolean,
        val screen: String = "",
        val players: Int = 0,
        val assetsUpdated: Boolean = false,
        val error: String? = null
    )

    private var server: HttpServer? = null
    private var executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "DialoGui-dev-bridge").apply { isDaemon = true }
    }

    val isRunning: Boolean get() = server != null
    val actualPort: Int get() = server?.address?.port ?: port

    @Synchronized
    fun start() {
        if (server != null) return
        Files.createDirectories(stagingDir)
        if (executor.isShutdown) {
            executor = Executors.newSingleThreadExecutor { task ->
                Thread(task, "DialoGui-dev-bridge").apply { isDaemon = true }
            }
        }
        val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0)
        http.executor = executor
        http.createContext("/health", ::handleHealth)
        http.createContext("/preview", ::handlePreview)
        http.start()
        server = http
    }

    @Synchronized
    fun stop() {
        server?.stop(0)
        server = null
        executor.shutdownNow()
    }

    private fun handleHealth(exchange: HttpExchange) {
        exchange.use {
            if (!applyCorsOrReject(exchange)) return
            if (exchange.requestMethod.equals("OPTIONS", ignoreCase = true)) {
                exchange.sendResponseHeaders(204, -1)
                return
            }
            if (!exchange.requestMethod.equals("GET", ignoreCase = true)) {
                sendJson(exchange, 405, JsonObject().apply { addProperty("ok", false); addProperty("error", "Method not allowed") })
                return
            }
            sendJson(exchange, 200, JsonObject().apply {
                addProperty("ok", true)
                addProperty("service", "dialo-gui-dev-bridge")
                addProperty("port", actualPort)
                addProperty("players", onlinePlayers())
            })
        }
    }

    private fun handlePreview(exchange: HttpExchange) {
        exchange.use {
            if (!applyCorsOrReject(exchange)) return
            if (exchange.requestMethod.equals("OPTIONS", ignoreCase = true)) {
                exchange.sendResponseHeaders(204, -1)
                return
            }
            if (!exchange.requestMethod.equals("POST", ignoreCase = true)) {
                sendJson(exchange, 405, JsonObject().apply { addProperty("ok", false); addProperty("error", "Method not allowed") })
                return
            }
            val declaredLength = exchange.requestHeaders.getFirst("Content-Length")?.toLongOrNull()
            if (declaredLength != null && declaredLength > maxBodyBytes) {
                sendJson(exchange, 413, JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "Bundle exceeds ${maxBodyBytes / (1024 * 1024)} MiB limit")
                })
                return
            }
            val payload = readLimited(exchange, maxBodyBytes)
            if (payload == null) {
                sendJson(exchange, 413, JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "Bundle exceeds ${maxBodyBytes / (1024 * 1024)} MiB limit")
                })
                return
            }
            if (payload.isEmpty()) {
                sendJson(exchange, 400, JsonObject().apply { addProperty("ok", false); addProperty("error", "Empty request body") })
                return
            }

            Files.createDirectories(stagingDir)
            val bundlePath = stagingDir.resolve("live-preview.dialog")
            val tmpPath = Files.createTempFile(stagingDir, "live-preview-", ".tmp")
            try {
                Files.write(tmpPath, payload)
                val valid = runCatching {
                    ZipFile(tmpPath.toFile()).use { zip ->
                        zip.getEntry("dialog.json") != null || zip.getEntry("ui-project.json") != null
                    }
                }.getOrDefault(false)
                if (!valid) {
                    sendJson(exchange, 400, JsonObject().apply {
                        addProperty("ok", false)
                        addProperty("error", "Invalid .dialog bundle (missing dialog.json or ui-project.json)")
                    })
                    return
                }
                Files.move(tmpPath, bundlePath, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(tmpPath)
            }

            val result = try {
                onPreviewBundle(bundlePath.toFile())
            } catch (e: Exception) {
                PreviewResponse(ok = false, error = e.message ?: e.javaClass.simpleName)
            }

            val status = if (result.ok) 200 else 400
            sendJson(exchange, status, JsonObject().apply {
                addProperty("ok", result.ok)
                if (result.screen.isNotEmpty()) addProperty("screen", result.screen)
                addProperty("players", result.players)
                addProperty("assetsUpdated", result.assetsUpdated)
                if (result.error != null) addProperty("error", result.error)
            })
        }
    }

    private fun applyCorsOrReject(exchange: HttpExchange): Boolean {
        val origin = exchange.requestHeaders.getFirst("Origin")
        if (origin != null && !isAllowedOrigin(origin)) {
            sendJson(exchange, 403, JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "Origin not permitted for local dev bridge")
            })
            return false
        }
        val headers = exchange.responseHeaders
        if (origin != null) {
            headers.set("Access-Control-Allow-Origin", origin)
            headers.set("Vary", "Origin")
        }
        headers.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        headers.set("Access-Control-Allow-Headers", "Content-Type")
        headers.set("Access-Control-Max-Age", "600")
        return true
    }

    private fun readLimited(exchange: HttpExchange, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        exchange.requestBody.use { input ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > limit) return null
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    private fun sendJson(exchange: HttpExchange, status: Int, body: JsonObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    companion object {
        const val DEFAULT_PORT = 41937
        const val DEFAULT_MAX_BODY_BYTES = 16 * 1024 * 1024

        internal fun isAllowedOrigin(origin: String): Boolean {
            if (origin == "null") return true
            val uri = runCatching { URI(origin) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            return host == "localhost" || host == "127.0.0.1" || host == "[::1]" || host == "::1"
        }
    }
}
