package io.terslenk.dialoGui

import io.terslenk.dialoGui.dialog.DialogParser
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ZIP path traversal checks for the .dialog asset importer. */
class DialogParserExtractionTest {
    @TempDir lateinit var temp: Path

    private fun zip(name: String, entries: Map<String, ByteArray>): Path = temp.resolve(name).also { file ->
        ZipOutputStream(Files.newOutputStream(file)).use { stream ->
            for ((path, content) in entries) {
                stream.putNextEntry(ZipEntry(path))
                stream.write(content)
                stream.closeEntry()
            }
        }
    }

    @Test
    fun `valid nested resources are extracted`() {
        val data = byteArrayOf(3, 2, 1)
        val bundle = zip("valid.dialog", mapOf("assets/example/textures/icon.png" to data))
        val target = temp.resolve("target")
        DialogParser.extractAssets(bundle.toFile(), target.toFile())
        assertContentEquals(data, Files.readAllBytes(target.resolve("assets/example/textures/icon.png")))
    }

    @Test
    fun `traversal within assets directory is rejected`() {
        val target = temp.resolve("target")
        val bundle = zip("unsafe.dialog", mapOf("assets/../../outside.txt" to byteArrayOf(0)))
        assertFailsWith<IllegalArgumentException> {
            DialogParser.extractAssets(bundle.toFile(), target.toFile())
        }
        assertFalse(Files.exists(temp.resolve("outside.txt")))
    }

    @Test
    fun `traversal with Windows separators is rejected`() {
        val target = temp.resolve("target")
        val bundle = zip("unsafe-win.dialog", mapOf("assets/..\\..\\outside.txt" to byteArrayOf(0)))
        assertFailsWith<IllegalArgumentException> {
            DialogParser.extractAssets(bundle.toFile(), target.toFile())
        }
        assertFalse(Files.exists(temp.resolve("outside.txt")))
    }
}
