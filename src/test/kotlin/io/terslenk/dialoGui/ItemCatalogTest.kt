package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.ItemCatalog
import io.terslenk.dialoGui.assets.ItemCategory
import net.kyori.adventure.text.Component
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ItemCatalogTest {
    private val catalog = ItemCatalog(
        listOf(
            "minecraft:apple", "minecraft:stone", "minecraft:oak_planks", "minecraft:stick",
            "minecraft:barrier", "minecraft:air"
        ),
        listOf(
            ItemCategory(
                "building", Component.text("Building"),
                listOf("minecraft:oak_planks", "minecraft:stone", "minecraft:oak_planks", "minecraft:missing")
            ),
            ItemCategory("natural", Component.text("Natural"), listOf("minecraft:stone", "minecraft:stick")),
            ItemCategory("food", Component.text("Food"), listOf("minecraft:apple")),
            ItemCategory("empty", Component.text("Empty"), emptyList())
        )
    )

    @Test
    fun allItemsFollowCategoryOrderWithoutDuplicates() {
        assertEquals(listOf("minecraft:oak_planks", "minecraft:stone", "minecraft:stick",
            "minecraft:apple", "minecraft:barrier"), catalog.search(""))
        assertEquals(listOf("all", "building", "natural", "food", "other"), catalog.categories.map { it.id })
    }

    @Test
    fun sharedItemsRemainInEachCategoryAndUnlistedItemsRemainAccessible() {
        assertEquals(listOf("minecraft:oak_planks", "minecraft:stone"), catalog.category("building").items)
        assertEquals(listOf("minecraft:stone", "minecraft:stick"), catalog.category("natural").items)
        assertEquals(listOf("minecraft:barrier"), catalog.category("other").items)
    }

    @Test
    fun searchKeepsNativeOrderAndRespectsSelectedCategory() {
        assertEquals(listOf("minecraft:stone", "minecraft:stick"), catalog.search("ST", "natural"))
        assertEquals(listOf("minecraft:oak_planks"), catalog.search("  OAK   pl ", "building"))
        assertEquals(emptyList(), catalog.search("apple", "building"))
        assertEquals(catalog.category("all"), catalog.category("unknown"))
    }

    @Test
    fun emptyRegistryStillHasAllCategoryWithoutAnEmptyOtherCategory() {
        val empty = ItemCatalog(listOf("minecraft:air"), emptyList())
        assertEquals(listOf("all"), empty.categories.map { it.id })
        assertFalse(empty.search("").isNotEmpty())
    }

    @Test
    fun registryIterationDoesNotChangeCreativeOrderOrScatterUnlistedAddonItems() {
        val ids = listOf("machines:zinc", "minecraft:barrier", "nova:wrench", "minecraft:oak_log",
            "machines:copper", "minecraft:oak_planks", "minecraft:birch_log")
        val tabs = listOf(
            ItemCategory(
                "building", Component.text("Building"),
                listOf("minecraft:oak_log", "minecraft:oak_planks", "minecraft:birch_log")
            )
        )
        val expected = listOf("minecraft:oak_log", "minecraft:oak_planks", "minecraft:birch_log",
            "minecraft:barrier", "machines:copper", "machines:zinc", "nova:wrench")
        assertEquals(expected, ItemCatalog(ids, tabs).search(""))
        assertEquals(expected, ItemCatalog(ids.reversed(), tabs).search(""))
    }
}
