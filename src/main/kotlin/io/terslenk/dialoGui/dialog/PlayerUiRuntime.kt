package io.terslenk.dialoGui.dialog

import io.papermc.paper.dialog.Dialog
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.server.PluginDisableEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

/** Plugin-owned lifecycle. Call close(playerId) when replacing the UI with an unmanaged screen. */
class PlayerUiRuntime(private val plugin: Plugin, private val callbacks: DialogSessions) : Listener {
    private val active = ConcurrentHashMap<UUID, UiSession<Dialog>>()
    private var registered = false

    fun open(player: Player, configure: (UiSession<Dialog>) -> Unit) {
        check(Bukkit.isOwnedByCurrentRegion(player)) { "Open a UI on the player's owning thread" }
        synchronized(this) {
            if (!registered) { plugin.server.pluginManager.registerEvents(this, plugin); registered = true }
        }
        close(player.uniqueId)
        lateinit var ui: UiSession<Dialog>
        ui = UiSession(player.uniqueId, callbacks, object : UiScheduler {
            override fun checkThread() {
                check(Bukkit.isOwnedByCurrentRegion(player)) { "UI state and inventory reads require the player's owning thread" }
            }
            override fun nextTick(task: () -> Unit, retired: () -> Unit): UiTask? {
                val scheduled = player.scheduler.run(plugin, { task() }, Runnable(retired)) ?: return null
                return UiTask { scheduled.cancel() }
            }
        }, replace = { player.showDialog(it) }, available = { player.isOnline && plugin.isEnabled },
            failed = { plugin.logger.log(Level.SEVERE, "Could not redraw UI for ${player.uniqueId}", it) },
            closed = { active.remove(player.uniqueId, ui) })
        active[player.uniqueId] = ui
        try { configure(ui) } catch (error: Throwable) { ui.close(); throw error }
    }

    fun refresh(player: Player): Boolean {
        val ui = active[player.uniqueId] ?: return false
        ui.invalidate()
        return !ui.isClosed
    }
    fun close(playerId: UUID) { active.remove(playerId)?.close() }
    fun clear() { active.values.toList().forEach { it.close() }; active.clear() }

    @EventHandler fun onQuit(event: PlayerQuitEvent) = close(event.player.uniqueId)
    @EventHandler fun onDisable(event: PluginDisableEvent) {
        if (event.plugin === plugin) clear()
    }
}
