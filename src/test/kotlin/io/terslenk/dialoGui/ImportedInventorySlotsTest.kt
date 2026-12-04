package io.terslenk.dialoGui

import io.terslenk.dialoGui.demo.ImportedJeiProjectLayout
import io.terslenk.dialoGui.items.PlayerInventorySnapshot
import kotlin.test.Test
import kotlin.test.assertEquals

/** Protect the imported player's real slot mapping from future editor changes. */
class ImportedInventorySlotsTest {
    @Test
    fun sourceInventoryRegionsMatchTheUploadedEditorLayout() {
        val slots = ImportedJeiProjectLayout.load().inventorySlots
        assertEquals(ImportedJeiProjectLayout.ItemGrid(8, 80, 1, 4, 16, 16), slots.armor)
        assertEquals(ImportedJeiProjectLayout.ItemGrid(78, 134, 1, 1, 16, 16), slots.offhand)
        assertEquals(ImportedJeiProjectLayout.ItemGrid(8, 154, 9, 3, 16, 16), slots.storage)
        assertEquals(ImportedJeiProjectLayout.ItemGrid(8, 210, 9, 1, 16, 16), slots.hotbar)
        assertEquals(126, ImportedJeiProjectLayout.load().itemGrid.columns *
            ImportedJeiProjectLayout.load().itemGrid.rows)
    }

    @Test
    fun emptyPreviewDoesNotInventItemsAndWarmupCoversAllSlotGroups() {
        val empty = PlayerInventorySnapshot.EMPTY
        assertEquals(4, empty.armor.size)
        assertEquals(1, empty.offhand.size)
        assertEquals(27, empty.storage.size)
        assertEquals(9, empty.hotbar.size)
        assertEquals(0, (empty.armor + empty.offhand + empty.storage + empty.hotbar).count { it != null })

        val warmup = PlayerInventorySnapshot.FONT_WARMUP
        assertEquals(41, (warmup.armor + warmup.offhand + warmup.storage + warmup.hotbar).count { it?.amount == 64 })
    }
}
