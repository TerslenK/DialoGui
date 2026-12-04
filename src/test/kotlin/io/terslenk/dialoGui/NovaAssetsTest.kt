package io.terslenk.dialoGui

import com.sun.net.httpserver.HttpServer
import io.terslenk.dialoGui.assets.NovaAssets
import net.kyori.adventure.resource.ResourcePackInfo
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NovaAssetsTest {
    @TempDir lateinit var directory: Path

    private fun withPack(bytes: ByteArray, block: (ResourcePackInfo, AtomicInteger) -> Unit) {
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/pack.zip") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes))
            block(ResourcePackInfo.resourcePackInfo(UUID.randomUUID(),
                URI("http://127.0.0.1:${server.address.port}/pack.zip"), hash), requests)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cachesVerifiedDownloadsAndRepairsCorruptCacheFiles() {
        val bytes = "fixture resource pack".toByteArray()
        withPack(bytes) { info, requests ->
            val first = NovaAssets.download(info, directory)
            assertContentEquals(bytes, Files.readAllBytes(first))
            assertEquals(first, NovaAssets.download(info, directory))
            assertEquals(1, requests.get())
            Files.writeString(first, "corrupt")
            NovaAssets.download(info, directory)
            assertEquals(2, requests.get())
            assertContentEquals(bytes, Files.readAllBytes(first))
        }
    }

    @Test
    fun rejectsWrongHashesWithoutLeavingPartialFiles() {
        withPack("wrong pack".toByteArray()) { info, _ ->
            val wrongHash = ResourcePackInfo.resourcePackInfo(info.id(), info.uri(), "0".repeat(40))
            assertFailsWith<IllegalStateException> { NovaAssets.download(wrongHash, directory) }
            Files.list(directory).use { assertEquals(0, it.count()) }
        }
    }
}
