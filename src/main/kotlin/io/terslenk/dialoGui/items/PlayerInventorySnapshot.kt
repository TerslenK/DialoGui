package io.terslenk.dialoGui.items

import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory

/**
 * Immutable, display-only copy of a player's equipped and carried item slots.
 * Capture on the server thread when opening/rebuilding JEI; never hold a live
 * PlayerInventory inside a dialog click callback or an async resource builder.
 *
 * PlayerInventory storage indices: 0..8 = hotbar, 9..35 = main inventory.
 * Armor is deliberately top-down: helmet, chestplate, leggings, boots.
 */
data class PlayerInventorySnapshot(
    val armor: List<Slot?>,
    val offhand: List<Slot?>,
    val storage: List<Slot?>,
    val hotbar: List<Slot?>
) {
    data class Slot(val itemId: String, val amount: Int) {
        init { require(amount > 0) }
    }

    companion object {
        private fun snapshot(item: ItemStack?): Slot? {
            if (item == null || item.type.isAir || item.amount <= 0) return null
            return Slot(item.type.key.toString(), item.amount)
        }

        fun capture(inventory: PlayerInventory): PlayerInventorySnapshot = PlayerInventorySnapshot(
            armor = listOf(inventory.helmet, inventory.chestplate,
                inventory.leggings, inventory.boots).map(::snapshot),
            offhand = listOf(snapshot(inventory.itemInOffHand)),
            storage = (9..35).map { snapshot(inventory.getItem(it)) },
            hotbar = (0..8).map { snapshot(inventory.getItem(it)) }
        )

        val EMPTY = PlayerInventorySnapshot(
            List(4) { null }, listOf(null), List(27) { null }, List(9) { null }
        )

        /** Used only during resource-pack compilation to register amount-label fonts. */
        val FONT_WARMUP = PlayerInventorySnapshot(
            List(4) { Slot("minecraft:stone", 64) },
            listOf(Slot("minecraft:stone", 64)),
            List(27) { Slot("minecraft:stone", 64) },
            List(9) { Slot("minecraft:stone", 64) }
        )
    }
}
