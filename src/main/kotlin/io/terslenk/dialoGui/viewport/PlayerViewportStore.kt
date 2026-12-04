package io.terslenk.dialoGui.viewport

import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Backing persistence for [PlayerViewportStore]. Defaults to Bukkit's PersistentDataContainer. */
interface ViewportStorage {
    fun read(player: Player): Int?
    fun write(player: Player, width: Int)
    fun delete(player: Player)
}

/**
 * Stores each player's calibrated GUI-scaled viewport width in their Bukkit
 * `PersistentDataContainer` (persisting across rejoins and server restarts) with
 * an in-memory cache for fast lookups during dynamic dialog construction.
 */
class PlayerViewportStore private constructor(
    private val storage: ViewportStorage,
    val defaultWidth: Int = PlayerViewport.DEFAULT_WIDTH
) {
    private val cache = ConcurrentHashMap<UUID, Int>()

    init {
        require(defaultWidth in PlayerViewport.MIN_SUPPORTED_WIDTH..PlayerViewport.MAX_SUPPORTED_WIDTH) {
            "Default viewport width out of range: $defaultWidth"
        }
    }

    constructor(plugin: Plugin, defaultWidth: Int = PlayerViewport.DEFAULT_WIDTH) : this(
        storage = PdcViewportStorage(NamespacedKey(plugin, KEY_NAME)),
        defaultWidth = defaultWidth
    )

    internal constructor(storage: ViewportStorage, defaultWidth: Int = PlayerViewport.DEFAULT_WIDTH, internalMarker: Unit = Unit) :
        this(storage, defaultWidth)

    fun get(player: Player): PlayerViewport {
        val cached = cache[player.uniqueId]
        if (cached != null) return PlayerViewport(cached, calibrated = true)
        val stored = storage.read(player)?.coerceIn(
            PlayerViewport.MIN_SUPPORTED_WIDTH, PlayerViewport.MAX_SUPPORTED_WIDTH
        )
        return if (stored != null) {
            cache[player.uniqueId] = stored
            PlayerViewport(stored, calibrated = true)
        } else {
            PlayerViewport(defaultWidth, calibrated = false)
        }
    }

    fun set(player: Player, width: Int): PlayerViewport {
        val clamped = width.coerceIn(PlayerViewport.MIN_SUPPORTED_WIDTH, PlayerViewport.MAX_SUPPORTED_WIDTH)
        storage.write(player, clamped)
        cache[player.uniqueId] = clamped
        return PlayerViewport(clamped, calibrated = true)
    }

    fun clear(player: Player): PlayerViewport {
        storage.delete(player)
        cache.remove(player.uniqueId)
        return PlayerViewport(defaultWidth, calibrated = false)
    }

    fun isCalibrated(player: Player): Boolean = get(player).calibrated

    fun getCached(playerId: UUID): PlayerViewport {
        val cached = cache[playerId]
        return if (cached != null) PlayerViewport(cached, calibrated = true)
        else PlayerViewport(defaultWidth, calibrated = false)
    }

    /** Drops only the in-memory cache entry (e.g. on quit); persistent data remains on the player. */
    fun evict(playerId: UUID) {
        cache.remove(playerId)
    }

    private class PdcViewportStorage(private val key: NamespacedKey) : ViewportStorage {
        override fun read(player: Player): Int? =
            player.persistentDataContainer.get(key, PersistentDataType.INTEGER)

        override fun write(player: Player, width: Int) {
            player.persistentDataContainer.set(key, PersistentDataType.INTEGER, width)
        }

        override fun delete(player: Player) {
            player.persistentDataContainer.remove(key)
        }
    }

    companion object {
        const val KEY_NAME = "viewport_width"

        /** Creates an in-memory store without a Bukkit [Plugin], intended for tests. */
        fun inMemory(defaultWidth: Int = PlayerViewport.DEFAULT_WIDTH): PlayerViewportStore {
            val map = ConcurrentHashMap<UUID, Int>()
            return PlayerViewportStore(
                storage = object : ViewportStorage {
                    override fun read(player: Player): Int? = map[player.uniqueId]
                    override fun write(player: Player, width: Int) { map[player.uniqueId] = width }
                    override fun delete(player: Player) { map.remove(player.uniqueId) }
                },
                defaultWidth = defaultWidth,
                internalMarker = Unit
            )
        }
    }
}
