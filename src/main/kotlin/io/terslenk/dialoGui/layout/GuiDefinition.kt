package io.terslenk.dialoGui.layout

import io.terslenk.dialoGui.dialog.DialogCallbackScope
import io.terslenk.dialoGui.dialog.DialogSession
import io.terslenk.dialoGui.state.StateProvider
import java.util.UUID

/** Reusable recipe. Keep per-player data in instances, not mutable captures in [render]. */
class GuiDefinition<S> internal constructor(
    val id: String,
    private val initialState: () -> S,
    private val render: GridBuilder.(GuiInstance<S>) -> Unit
) {
    /** The factory runs independently for every instance; prefer immutable state values. */
    fun instantiate(state: S = initialState(), session: DialogSession? = null): GuiInstance<S> =
        GuiInstance(this, state, session)

    internal fun component(instance: GuiInstance<S>) = GridComponent(id, { render(instance) }, this)
}

/** Session-owned state and callbacks. Attached UiSessions batch state changes into redraws. */
class GuiInstance<S> internal constructor(
    val definition: GuiDefinition<S>, initialState: S, session: DialogSession?
) {
    val id: UUID = UUID.randomUUID()
    var session: DialogSession? = session
        private set
    private var currentState = initialState
    private var readOnly: StateProvider<S>? = null
    private var checkOwner: () -> Unit = {}
    private var invalidated: () -> Unit = {}
    private var owner: Any? = null
    val state: S get() {
        checkOwner()
        val provider = readOnly
        return if (provider != null) provider.read() else currentState
    }
    private val scopes = mutableMapOf<String, DialogCallbackScope>()
    private val locals = mutableMapOf<String, Any>()
    internal val component = definition.component(this)

    /** Instance-owned derived data/cache, retained across frames. Reuse a key with one type only. */
    fun <T : Any> remember(key: String, create: () -> T): T {
        checkOwner()
        require(key.matches(Regex("[a-zA-Z0-9_.:-]+")))
        @Suppress("UNCHECKED_CAST")
        return locals.getOrPut(key, create) as T
    }

    fun update(change: (S) -> S) {
        checkOwner()
        check(readOnly == null) { "Cannot update a read-only GUI provider" }
        val next = change(currentState)
        if (next == currentState) return
        currentState = next
        invalidated()
    }

    fun bind(provider: StateProvider<S>): GuiInstance<S> {
        check(owner == null) { "Bind providers before attaching the instance" }
        readOnly = provider
        return this
    }

    internal fun attach(owner: Any, check: () -> Unit, invalidate: () -> Unit) {
        require(this.owner == null || this.owner === owner) { "GUI instance already belongs to another UI session" }
        this.owner = owner; checkOwner = check; invalidated = invalidate
    }

    internal fun bindFrame(frame: DialogSession) { session = frame; scopes.clear() }

    /** Stable within this instance, distinct from every other instance, even with the same definition. */
    fun scope(localId: String): DialogCallbackScope? {
        checkOwner()
        require(localId.matches(Regex("[a-zA-Z0-9_.:-]+"))) { "Callback IDs must be local identifiers" }
        val owner = session ?: return null // Resource preparation has no player callbacks.
        return scopes.getOrPut(localId) { owner.component("${definition.id}/$id/$localId") }
    }
}

fun <S> guiDefinition(id: String, initialState: () -> S, render: GridBuilder.(GuiInstance<S>) -> Unit): GuiDefinition<S> {
    require(id.matches(Regex("[a-z0-9_.-]+:[a-z0-9/._-]+"))) { "GUI IDs must be namespaced" }
    return GuiDefinition(id, initialState, render)
}
