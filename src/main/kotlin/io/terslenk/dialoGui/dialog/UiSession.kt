package io.terslenk.dialoGui.dialog

import io.terslenk.dialoGui.layout.GuiInstance
import io.terslenk.dialoGui.state.MutableState
import io.terslenk.dialoGui.state.StateProvider
import java.util.UUID

fun interface UiTask { fun cancel() }

/** Schedules on the viewer's owning thread, never inline. */
interface UiScheduler {
    fun checkThread()
    fun nextTick(task: () -> Unit, retired: () -> Unit): UiTask?
}

/**
 * Per-viewer reactive state with one queued redraw. V is normally a Paper Dialog;
 * the generic transport also allows deterministic tests without a running server.
 * Replacement sends a new dialog directly; there is no close-before-show operation.
 */
class UiSession<V>(
    val playerId: UUID,
    private val callbacks: DialogSessions,
    private val scheduler: UiScheduler,
    private val replace: (V) -> Unit,
    private val available: () -> Boolean = { true },
    private val failed: (Throwable) -> Unit = { throw it },
    private val closed: () -> Unit = {}
) : AutoCloseable {
    @Volatile private var disposed = false
    val isClosed: Boolean get() = disposed
    private var frame: DialogSession? = null
    private var render: (UiSession<V>.() -> V)? = null
    private val instances = mutableListOf<GuiInstance<*>>()
    private var pending: UiTask? = null
    private var queued = false
    private var dirty = false
    private var rendering = false
    private var batchDepth = 0
    private var revision = 0L

    internal fun checkOwner() {
        scheduler.checkThread()
        check(!disposed) { "UI session is closed" }
    }

    fun <T> state(initial: T): MutableState<T> {
        checkOwner()
        return MutableState(initial, ::checkOwner, ::invalidate)
    }

    /** Read a fresh snapshot at most once per render, on the viewer's owning thread. */
    fun <T> provider(read: () -> T): StateProvider<T> {
        checkOwner()
        var version = Long.MIN_VALUE
        var snapshot: Any? = null
        return StateProvider {
            checkOwner()
            if (version != revision) { snapshot = read(); version = revision }
            @Suppress("UNCHECKED_CAST")
            (snapshot as T)
        }
    }

    fun <S> attach(instance: GuiInstance<S>): GuiInstance<S> {
        checkOwner()
        check(render == null) { "Attach instances before starting the UI session" }
        instance.attach(this, ::checkOwner, ::invalidate)
        if (instance !in instances) instances += instance
        return instance
    }

    fun scope(localId: String): DialogCallbackScope {
        checkOwner()
        return (frame ?: error("Callback scopes are available during rendering")).component(localId)
    }

    /** The dialog renderer must use DialogAfterAction.NONE to stay open until replacement. */
    fun start(render: UiSession<V>.() -> V) {
        checkOwner()
        check(this.render == null) { "UI session already started" }
        this.render = render
        redraw()
    }

    fun batch(change: () -> Unit) {
        checkOwner()
        batchDepth++
        try { change() } finally { batchDepth--; scheduleIfNeeded() }
    }

    /** Explicit refresh also refreshes read-only data providers. No background polling. */
    fun invalidate() {
        scheduler.checkThread()
        if (disposed) return
        dirty = true
        scheduleIfNeeded()
    }

    private fun scheduleIfNeeded() {
        if (disposed || render == null || rendering || batchDepth != 0 || queued || !dirty) return
        if (frame?.accepts(playerId) == false) { close(); return }
        queued = true
        try {
            val task = scheduler.nextTick({
                queued = false; pending = null
                if (!disposed) redraw()
            }, ::close)
            if (disposed) task?.cancel() else pending = task
            if (task == null) close()
        } catch (error: Exception) {
            close(); failed(error)
        }
    }

    private fun redraw() {
        checkOwner()
        if (!available() || frame?.accepts(playerId) == false) { close(); return }
        dirty = false
        rendering = true
        revision++
        try {
            val next = callbacks.begin(playerId)
            frame = next
            instances.forEach { it.bindFrame(next) }
            val view = render!!.invoke(this)
            if (!disposed && next.accepts(playerId)) replace(view)
        } catch (error: Exception) {
            close(); failed(error)
        } finally {
            rendering = false
            scheduleIfNeeded()
        }
    }

    /** Cancels queued replacement and callbacks; intentionally does not close the client dialog. */
    override fun close() {
        if (disposed) return
        disposed = true
        pending?.cancel(); pending = null; queued = false
        frame?.close()
        instances.clear()
        render = null
        closed()
    }
}
