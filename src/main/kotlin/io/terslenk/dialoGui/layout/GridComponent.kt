package io.terslenk.dialoGui.layout

/**
 * A reusable, lazy grid layout. Each inclusion creates new independent layers,
 * so the same component can be used more than once without sharing mutable state.
 * This is a *grid component*, not a complete Paper Dialog.
 */
class GridComponent internal constructor(
    val id: String,
    private val content: GridBuilder.() -> Unit,
    internal val cycleKey: Any = Any()
) {
    internal fun configure(target: GridBuilder) = target.content()
}

/** Logical component extents, including the local origin and reserved layout space. */
data class GridBounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    init { require(listOf(minX, minY, maxX, maxY).all { it.isFinite() } && maxX >= minX && maxY >= minY) }
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
    fun translated(x: Float, y: Float) = GridBounds(minX + x, minY + y, maxX + x, maxY + y)
    fun union(other: GridBounds) = GridBounds(minOf(minX, other.minX), minOf(minY, other.minY),
        maxOf(maxX, other.maxX), maxOf(maxY, other.maxY))
}

data class GridPlacement(val instancePath: String, val bounds: GridBounds)

/** Describe a reusable collection of grid layers, sprites and hitboxes. */
fun gridComponent(id: String, content: GridBuilder.() -> Unit): GridComponent {
    require(id.matches(Regex("[a-z0-9_.-]+:[a-z0-9/._-]+"))) {
        "Component IDs must be namespaced (e.g. myplugin:inventory)"
    }
    return GridComponent(id, content)
}
