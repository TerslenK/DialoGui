package io.terslenk.dialoGui.assets

import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Reads an editor .dialog/resource ZIP with dialogui-assets.json, without extracting files. */
internal object UiAssetBundle {
    private const val MAX_ENTRIES = 2048
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    fun read(path: Path): UiAssets = parseAssets(readZipEntries(path))

    fun read(bytes: ByteArray): UiAssets = parseAssets(readZipEntries(bytes))

    fun readIfPresent(bytes: ByteArray): UiAssets? {
        val files = readZipEntries(bytes)
        if ("dialogui-assets.json" !in files) return null
        return parseAssets(files)
    }

    internal fun readZipEntries(path: Path): Map<String, ByteArray> = ZipFile(path.toFile()).use { zip ->
        val entries = zip.entries().asSequence().toList()
        require(entries.size <= MAX_ENTRIES) { "Too many ZIP entries" }
        val names = mutableSetOf<String>()
        var total = 0L
        val files = linkedMapOf<String, ByteArray>()
        for (entry in entries) {
            val name = validateEntryName(entry.name, entry.isDirectory)
            require(names.add(name)) { "Duplicate ZIP entry: $name" }
            if (entry.isDirectory) continue
            require(entry.size in 0..UiAssets.MAX_FILE_BYTES.toLong()) { "Oversized ZIP entry: $name" }
            total += entry.size
            require(total <= MAX_TOTAL_BYTES) { "ZIP exceeds total size limit" }
            val bytes = zip.getInputStream(entry).use { it.readNBytes(UiAssets.MAX_FILE_BYTES + 1) }
            require(bytes.size == entry.size.toInt()) { "Invalid ZIP entry size: $name" }
            require(CRC32().apply { update(bytes) }.value == entry.crc) { "ZIP CRC mismatch: $name" }
            files[name] = bytes
        }
        files
    }

    internal fun readZipEntries(zipBytes: ByteArray): Map<String, ByteArray> {
        require(zipBytes.size.toLong() <= MAX_TOTAL_BYTES) { "ZIP exceeds total size limit" }
        val names = mutableSetOf<String>()
        var total = 0L
        var count = 0
        val files = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= MAX_ENTRIES) { "Too many ZIP entries" }
                val name = validateEntryName(entry.name, entry.isDirectory)
                require(names.add(name)) { "Duplicate ZIP entry: $name" }
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                val bytes = readLimitedEntry(zip, name)
                if (entry.size >= 0) {
                    require(bytes.size.toLong() == entry.size) { "Invalid ZIP entry size: $name" }
                }
                if (entry.crc >= 0) {
                    require(CRC32().apply { update(bytes) }.value == entry.crc) { "ZIP CRC mismatch: $name" }
                }
                total += bytes.size
                require(total <= MAX_TOTAL_BYTES) { "ZIP exceeds total size limit" }
                files[name] = bytes
                zip.closeEntry()
            }
        }
        return files
    }

    private fun validateEntryName(rawName: String, isDirectory: Boolean): String {
        val name = rawName.removeSuffix(if (isDirectory) "/" else "")
        require(
            name.isNotEmpty() && !name.startsWith('/') && '\\' !in name && ':' !in name &&
                name.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
                name.none { it.code < 32 }
        ) { "Unsafe ZIP path: $rawName" }
        return name
    }

    private fun readLimitedEntry(input: InputStream, name: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var readTotal = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            readTotal += n
            require(readTotal <= UiAssets.MAX_FILE_BYTES) { "Oversized ZIP entry: $name" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    internal fun parseAssets(files: Map<String, ByteArray>): UiAssets {
        val root = JsonParser.parseString(
            (files["dialogui-assets.json"] ?: error("Bundle lacks dialogui-assets.json")).toString(Charsets.UTF_8)
        ).asJsonObject
        require(root["version"].asInt == 1) { "Unsupported asset manifest version" }
        val assets = UiAssets()
        for (entry in root.getAsJsonArray("assets")) {
            val asset = entry.asJsonObject
            val id = asset["id"].asString
            val file = asset["file"].asString
            require(file.startsWith("assets/") && file.endsWith(".png")) { "Asset must reference a deployed PNG" }
            assets.importPng(
                id, files[file] ?: error("Missing PNG: $file"),
                asset["kind"]?.asString?.uppercase()?.let(UiAssetKind::valueOf) ?: UiAssetKind.TEXTURE,
                asset["columns"]?.asInt ?: 1, asset["rows"]?.asInt ?: 1,
                asset["width"]?.asInt, asset["height"]?.asInt, asset["ascent"]?.asInt
            )
        }
        root.getAsJsonArray("styles")?.forEach { entry ->
            val style = entry.asJsonObject
            assets.style(
                style["id"].asString, UiAssetStyle(
                    style["normal"].asString,
                    style["hovered"]?.asString, style["selected"]?.asString, style["disabled"]?.asString
                )
            )
        }
        return assets
    }
}
