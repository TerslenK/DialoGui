package io.terslenk.dialoGui.assets

import net.kyori.adventure.key.Key
import net.kyori.adventure.resource.ResourcePackInfo
import org.bukkit.plugin.Plugin
import org.bukkit.inventory.ItemType
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat

/** Optional Nova 0.25+ bridge. Called on demand; no startup hooks or Nova classes in our API. */
internal object NovaAssets {
    /** Uses Nova's own visibility metadata, including addon items and internal menu sprites. */
    fun visibleItems(nova: Plugin, items: List<ItemType>): List<ItemType> = try {
        val extensions = nova.javaClass.classLoader.loadClass("xyz.xenondevs.nova.world.item.NovaItemKt")
        val isHidden = extensions.getMethod("isHidden", ItemType::class.java)
        items.filterNot { isHidden.invoke(null, it) as Boolean }
    } catch (e: ReflectiveOperationException) {
        throw IllegalStateException("Could not read Nova item visibility; refusing to expose internal items.", e)
    }

    fun packInfo(nova: Plugin): ResourcePackInfo {
        check(nova.isEnabled) { "Nova is not enabled yet. Try /jei again once it has loaded." }
        val loader = nova.javaClass.classLoader
        try {
            val init = loader.loadClass("xyz.xenondevs.nova.initialize.Initializer")
            check(init.getMethod("isDone").invoke(init.getField("INSTANCE").get(null)) == true) {
                "Nova is still preparing its assets. Try /jei again once it has loaded."
            }
            val manager = loader.loadClass("xyz.xenondevs.nova.resources.upload.AutoUploadManager")
            val instance = manager.getField("INSTANCE").get(null)
            return manager.getMethod("getPackInfo", Key::class.java)
                .invoke(instance, Key.key("nova:core")) as? ResourcePackInfo
                ?: error("Nova has no hosted core pack. Enable Nova resource-pack hosting, then retry /jei.")
        } catch (e: ReflectiveOperationException) {
            throw IllegalStateException("Nova ${nova.pluginMeta.version} is incompatible with the Nova 0.25+ asset bridge.", e)
        }
    }

    /** Run off the server thread. Cache by the exact pack hash and reject incomplete downloads. */
    fun download(info: ResourcePackInfo, directory: Path): Path {
        Files.createDirectories(directory)
        val hash = info.hash().lowercase()
        require(hash.matches(Regex("[0-9a-f]{40}"))) { "Invalid Nova pack hash" }
        val target = directory.resolve("nova-$hash.zip")
        fun matches(path: Path): Boolean {
            if (!Files.isRegularFile(path)) return false
            val digest = MessageDigest.getInstance("SHA-1")
            Files.newInputStream(path).use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return HexFormat.of().formatHex(digest.digest()) == hash
        }
        if (matches(target)) return target
        val temporary = Files.createTempFile(directory, "nova-", ".download")
        try {
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20)).build().use { http ->
                    val response = http.send(HttpRequest.newBuilder(info.uri()).timeout(Duration.ofMinutes(2)).build(),
                        HttpResponse.BodyHandlers.ofFile(temporary))
                    check(response.statusCode() == 200) { "Nova pack download returned HTTP ${response.statusCode()}" }
                }
            check(matches(temporary)) { "Nova pack download did not match its advertised hash" }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            return target
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}
