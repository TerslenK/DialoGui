package io.terslenk.dialoGui.editor

import com.google.gson.JsonObject
import io.terslenk.dialoGui.controls.PaginationState

internal data class EditorItemPage(val items: List<String>, val pagination: PaginationState)

/** One query/page calculation for icons, source labels and every pagination action. */
internal fun editorItemPage(node: JsonObject, state: Map<String, Any>, catalog: List<String>): EditorItemPage {
    val source = if (node.s("source") == "catalog") catalog else node.strings("items")
    val terms = state[node.s("queryBind")]?.toString().orEmpty().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val filtered = if (node.s("source") == "catalog") source.filter { id -> terms.all { it in id.lowercase() } } else source
    val size = node.n("columns") * node.n("rows")
    val pages = maxOf(1, (filtered.size + size - 1) / size)
    val index = ((state[node.s("pageBind")] as? Number)?.toInt() ?: 0).coerceIn(0, pages - 1)
    return EditorItemPage(filtered.drop(index * size).take(size), PaginationState(index, pages))
}
