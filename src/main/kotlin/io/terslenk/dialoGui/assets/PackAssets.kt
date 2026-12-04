package io.terslenk.dialoGui.assets

import java.io.InputStream
import java.util.zip.ZipFile

/** Resource-pack precedence: the last pack overrides earlier packs and the vanilla client jar. */
internal class PackAssets(private val packs: List<ZipFile>) {
    fun isOverridden(path: String): Boolean = packs.drop(1).any { it.getEntry(path) != null }

    fun open(path: String): InputStream? {
        for (pack in packs.asReversed()) {
            val entry = pack.getEntry(path) ?: continue
            return pack.getInputStream(entry)
        }
        return null
    }

    companion object {
        fun path(id: String, folder: String, extension: String): String {
            val namespace = if (':' in id) id.substringBefore(':') else "minecraft"
            val name = id.substringAfter(':')
            return "assets/$namespace/$folder/$name.$extension"
        }
    }
}
