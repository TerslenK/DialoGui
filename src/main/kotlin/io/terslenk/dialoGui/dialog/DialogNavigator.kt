package io.terslenk.dialoGui.dialog

import io.papermc.paper.dialog.Dialog
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves dialog IDs used by DialoGui's generated DSL.
 *
 * Dialogs built by the editor are registered by ID with [register]. Other plugins may register their
 * in-memory Dialog instances under their own IDs, or install [setExternalResolver] to resolve dialog
 * keys from their own Paper registry / dialog provider. As a convenience, [open] also attempts a
 * Bukkit registry lookup reflectively when the Paper version exposes Dialog through Bukkit's registry API.
 */
object DialoGuiDialogs {
    private val dialogs = ConcurrentHashMap<String, Dialog>()

    @Volatile
    private var externalResolver: ((Key) -> Dialog?)? = null

    /** Register or replace a dialog under an external ID such as `shop:confirm`. */
    @JvmStatic
    fun register(id: String, dialog: Dialog) {
        dialogs[normalizeId(id)] = dialog
    }

    /** Register a dialog supplied by another plugin under that plugin's external ID. */
    @JvmStatic
    fun registerExternal(id: String, dialog: Dialog) = register(id, dialog)

    /** Register a collection of editor-defined or externally supplied dialog instances. */
    @JvmStatic
    fun registerAll(dialogs: Map<String, Dialog>) {
        dialogs.forEach(::register)
    }

    /** Remove an ID from the in-memory registry. */
    @JvmStatic
    fun unregister(id: String): Boolean = dialogs.remove(normalizeId(id)) != null

    /**
     * Configure how IDs not registered through [register] are resolved.
     *
     * Use this when your Paper version or plugin exposes data-pack / registry dialogs through a custom
     * registry API. Return null when the ID is unknown. Pass null to remove the custom resolver.
     */
    @JvmStatic
    fun setExternalResolver(resolver: ((Key) -> Dialog?)?) {
        externalResolver = resolver
    }

    /** Resolve an ID without opening it. In-memory dialogs take precedence over external registries. */
    @JvmStatic
    fun resolve(id: String): Dialog? {
        val normalized = normalizeId(id)
        dialogs[normalized]?.let { return it }
        val key = Key.key(normalized)
        externalResolver?.let { resolver -> runCatching { resolver(key) }.getOrNull()?.let { return it } }
        resolvePaperRegistryAccess(normalized)?.let { return it }
        return resolveBukkitRegistry(normalized)
    }

    /** Open a registered or externally resolved dialog for [player]. Returns false when the ID is unknown. */
    @JvmStatic
    fun open(player: Player, id: String): Boolean {
        val dialog = resolve(id) ?: return false
        player.showDialog(dialog)
        return true
    }

    private fun normalizeId(id: String): String {
        val trimmed = id.trim()
        require(trimmed.isNotEmpty()) { "Dialog ID cannot be blank" }
        return Key.key(trimmed).asString()
    }

    /** Try Paper's modern RegistryAccess API without a hard compile-time dependency on a version-specific key. */
    private fun resolvePaperRegistryAccess(id: String): Dialog? = runCatching {
        val key = NamespacedKey.fromString(id) ?: return null
        val registryKeyClass = Class.forName("io.papermc.paper.registry.RegistryKey")
        val dialogKey = registryKeyClass.fields.firstOrNull { it.name == "DIALOG" }?.get(null) ?: return null
        val accessClass = Class.forName("io.papermc.paper.registry.RegistryAccess")
        val access = accessClass.methods.firstOrNull { it.name == "registryAccess" && it.parameterCount == 0 }?.invoke(null) ?: return null
        val registryGetter = accessClass.methods.firstOrNull { it.name == "getRegistry" && it.parameterCount == 1 } ?: return null
        val registry = registryGetter.invoke(access, dialogKey) ?: return null
        val getter = registry.javaClass.methods.firstOrNull { method ->
            method.name == "get" && method.parameterCount == 1 && method.parameterTypes[0].isAssignableFrom(key.javaClass)
        } ?: return null
        getter.invoke(registry, key) as? Dialog
    }.getOrNull()

    /**
     * Avoids compiling against Paper versions that may or may not expose Dialog as a Bukkit Registry type.
     * A custom resolver remains available for Paper APIs that use a different registry accessor.
     */
    private fun resolveBukkitRegistry(id: String): Dialog? = runCatching {
        val key = NamespacedKey.fromString(id) ?: return null
        val registryMethod = Bukkit::class.java.methods.firstOrNull { method ->
            method.name == "getRegistry" && method.parameterCount == 1 && method.parameterTypes[0] == Class::class.java
        } ?: return null
        val registry = registryMethod.invoke(null, Dialog::class.java) ?: return null
        val getter = registry.javaClass.methods.firstOrNull { method ->
            method.name == "get" && method.parameterCount == 1 && method.parameterTypes[0].isAssignableFrom(key.javaClass)
        } ?: return null
        getter.invoke(registry, key) as? Dialog
    }.getOrNull()
}

/** Open a dialog by its namespaced ID, resolving DialoGui IDs before external Paper IDs. */
fun Player.openDialog(id: String): Boolean = DialoGuiDialogs.open(this, id)
