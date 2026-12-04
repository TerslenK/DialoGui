package io.terslenk.dialoGui.dialog

import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import org.bukkit.entity.Player
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * One active dialog per player. Share this owner across related screens, and call
 * [close] on disconnect and [clear] on plugin shutdown. Open/dispatch on the server thread.
 * Paper owns callback registration; this class only guards their lifetime and ownership.
 */
class DialogSessions(
    private val lifetime: Duration = Duration.ofMinutes(30),
    private val nanoTime: () -> Long = System::nanoTime
) {
    private val active = ConcurrentHashMap<UUID, DialogSession>()
    private val lifetimeNanos = lifetime.toNanos().also { require(it > 0) }

    fun begin(playerId: UUID): DialogSession = DialogSession(this, playerId, nanoTime()).also {
        active[playerId] = it
    }

    fun close(playerId: UUID) { active.remove(playerId) }
    fun clear() { active.clear() }

    internal fun accepts(session: DialogSession, playerId: UUID): Boolean {
        if (session.playerId != playerId || active[playerId] !== session) return false
        if (nanoTime() - session.startedAt >= lifetimeNanos) {
            active.remove(playerId, session)
            return false
        }
        return true
    }

    internal fun close(session: DialogSession) { active.remove(session.playerId, session) }
    internal fun options(): ClickCallback.Options = ClickCallback.Options.builder()
        .uses(ClickCallback.UNLIMITED_USES).lifetime(lifetime).build()
}

class DialogSession internal constructor(
    private val owner: DialogSessions,
    val playerId: UUID,
    internal val startedAt: Long
) {
    val id: UUID = UUID.randomUUID()

    /** Call once per component inclusion; repeated component IDs get distinct instance IDs. */
    fun component(componentId: String): DialogCallbackScope {
        require(componentId.isNotBlank()) { "Component ID cannot be blank" }
        return DialogCallbackScope(this, componentId, UUID.randomUUID())
    }

    fun close() = owner.close(this)
    internal fun accepts(playerId: UUID): Boolean = owner.accepts(this, playerId)
    internal fun options(): ClickCallback.Options = owner.options()
}

/** Typed action and value, with the actual sender and component instance that registered it. */
data class DialogEvent<A, V>(
    val player: Player,
    val componentId: String,
    val instanceId: UUID,
    val session: DialogSession,
    val action: A,
    val itemId: String?,
    val value: V
)

class DialogCallbackScope internal constructor(
    val session: DialogSession,
    val componentId: String,
    val instanceId: UUID
) {
    /** Glyph clicks have no native form values. */
    fun <A> click(action: A, itemId: String? = null, handler: (DialogEvent<A, Unit>) -> Unit): ClickEvent<*> =
        ClickEvent.callback(clickCallback(action, itemId, handler), session.options())

    /** Native action without a form payload (for example Back or opening a search form). */
    fun <A> action(action: A, itemId: String? = null, handler: (DialogEvent<A, Unit>) -> Unit): DialogAction =
        submit(action, itemId, { Unit }, handler)

    /**
     * Decode/validate the submitted native form only after verifying the sender/session.
     * A null decoded value rejects the submission. Values commit when Paper invokes this
     * custom action, never on keystrokes, glyph clicks, or merely reopening a screen.
     */
    fun <A, V : Any> submit(
        action: A, itemId: String? = null,
        read: (DialogResponseView) -> V?, handler: (DialogEvent<A, V>) -> Unit
    ): DialogAction = DialogAction.customClick(submitCallback(action, itemId, read, handler), session.options())

    internal fun <A> clickCallback(
        action: A, itemId: String? = null, handler: (DialogEvent<A, Unit>) -> Unit
    ): ClickCallback<Audience> = ClickCallback { audience ->
        val player = acceptedPlayer(audience) ?: return@ClickCallback
        handler(event(player, action, itemId, Unit))
    }

    internal fun <A, V : Any> submitCallback(
        action: A, itemId: String? = null,
        read: (DialogResponseView) -> V?, handler: (DialogEvent<A, V>) -> Unit
    ): DialogActionCallback = DialogActionCallback { view, audience ->
        val player = acceptedPlayer(audience) ?: return@DialogActionCallback
        val value = read(view) ?: return@DialogActionCallback
        handler(event(player, action, itemId, value))
    }

    private fun acceptedPlayer(audience: Audience): Player? =
        (audience as? Player)?.takeIf { session.accepts(it.uniqueId) }

    private fun <A, V> event(player: Player, action: A, itemId: String?, value: V) =
        DialogEvent(player, componentId, instanceId, session, action, itemId, value)
}
