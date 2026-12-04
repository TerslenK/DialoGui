package io.terslenk.dialoGui.editor

import io.terslenk.dialoGui.dialog.UiSession
import io.terslenk.dialoGui.layout.*

/** Compiles source screens into shared definitions and attaches each placement before rendering. */
internal class EditorInstances<V>(
    private val plan: EditorProjectPlan,
    session: UiSession<V>?,
    render: (GridBuilder, String, String) -> Unit
) {
    val paths = linkedMapOf<String, String>()
    private val instances = linkedMapOf<String, GuiInstance<Map<String, Any>>>()
    private val instancePaths = mutableMapOf<java.util.UUID, String>()
    private val definitions = plan.screens.keys.mapIndexed { index, sid ->
        sid to guiDefinition("editor:screen_$index", { plan.defaults(sid) }) { instance ->
            render(this, sid, instancePaths.getValue(instance.id))
        }
    }.toMap()

    init {
        fun allocate(sid: String, path: String) {
            val instance = definitions.getValue(sid).instantiate()
            instances[path] = session?.attach(instance) ?: instance
            instancePaths[instance.id] = path
            paths[path] = sid
            plan.nodes(sid).filter { it.s("kind") == "component" }.forEach {
                allocate(plan.components.getValue(it.s("component")), "$path/${it.s("id")}")
            }
        }
        // Navigation roots also need their instances attached before UiSession.start.
        plan.screens.keys.forEach { allocate(it, it) }
    }

    fun instance(path: String) = instances.getValue(path)
    fun state(path: String) = instance(path).state
    fun change(path: String, key: String, value: Any) {
        instance(path).update { current ->
            val old = current.getValue(key)
            require(old is Number && value is Number || old is String && value is String || old is Boolean && value is Boolean) {
                "State type changed for $path/$key"
            }
            require(value !is Number || value.toDouble().isFinite())
            current + (key to value)
        }
    }
}
