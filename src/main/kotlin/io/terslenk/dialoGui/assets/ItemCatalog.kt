package io.terslenk.dialoGui.assets

import net.kyori.adventure.text.Component

data class ItemCategory(val id: String, val title: Component, val items: List<String>)

/** Preserves native tab/item order, including items shared by multiple tabs. */
class ItemCatalog(availableItems: List<String>, creativeCategories: List<ItemCategory>) {
    val categories: List<ItemCategory>

    init {
        val available = availableItems.toSet() - "minecraft:air"
        val groups = creativeCategories.map { category ->
            category.copy(items = category.items.filter { it in available }.distinct())
        }.filter { it.items.isNotEmpty() }
        val grouped = groups.flatMap { it.items }.distinct()
        val groupedIds = grouped.toSet()
        val remaining = availableItems.filter { it in available && it !in groupedIds }.distinct()
            .sortedWith(compareBy<String> { it.substringBefore(':') != "minecraft" }
                .thenBy { it.substringBefore(':') }.thenBy { it.substringAfter(':') })
        categories = listOf(ItemCategory(ALL, Component.text("All items"), grouped + remaining)) + groups +
            if (remaining.isEmpty()) emptyList() else listOf(ItemCategory("other", Component.text("Other"), remaining))
    }

    fun category(id: String): ItemCategory = categories.firstOrNull { it.id == id } ?: categories.first()

    fun search(query: String, categoryId: String = ALL): List<String> {
        val items = category(categoryId).items
        val terms = query.lowercase().trim().split(SEARCH_WHITESPACE).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return items
        return items.filter { id ->
            val name = id.removePrefix("minecraft:")
            terms.all { it in name }
        }
    }

    companion object {
        private val SEARCH_WHITESPACE = Regex("\\s+")
        const val ALL = "all"
    }
}
