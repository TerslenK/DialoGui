package io.terslenk.dialoGui.state

/** Values are read on the owning UI thread. Prefer immutable snapshots. */
fun interface StateProvider<T> {
    fun read(): T
}

fun <T, R> StateProvider<T>.map(transform: (T) -> R): StateProvider<R> = StateProvider { transform(read()) }

class MutableState<T> internal constructor(
    initial: T, private val checkOwner: () -> Unit, private val changed: () -> Unit
) : StateProvider<T> {
    private var current = initial
    override fun read(): T { checkOwner(); return current }
    fun set(value: T) {
        checkOwner()
        if (current == value) return
        current = value
        changed()
    }
    fun update(transform: (T) -> T) = set(transform(read()))
}

data class ItemPage<T>(val index: Int, val pages: Int, val total: Int, val items: List<T>)

/** One per viewer/component. Filtering is reused until the query changes; paging is cheap. */
class PagedDataSource<T>(items: List<T>, private val filter: (List<T>, String) -> List<T>) {
    private val source = items.toList()
    private var lastQuery: String? = null
    private var filtered: List<T> = emptyList()
    fun page(query: String, index: Int, pageSize: Int): ItemPage<T> {
        require(pageSize > 0)
        if (lastQuery != query) {
            filtered = filter(source, query).toList()
            lastQuery = query
        }
        val pages = if (filtered.isEmpty()) 1 else (filtered.size - 1) / pageSize + 1
        val current = index.coerceIn(0, pages - 1)
        val start = current * pageSize
        val end = start + minOf(pageSize, filtered.size - start)
        return ItemPage(current, pages, filtered.size, filtered.subList(start, end).toList())
    }
}
