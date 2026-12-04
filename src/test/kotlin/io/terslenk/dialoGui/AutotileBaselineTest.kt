package io.terslenk.dialoGui

import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.layout.NineSliceTileset
import net.kyori.adventure.text.Component
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Phase 0: lock the existing tileset semantics before the renderer changes. */
class AutotileBaselineTest {
    @Test
    fun `blob tile map keeps isolated and fully connected indices`() {
        val cells = Array<Component>(48) { Component.text("cell-$it") }
        val blob = BlobTileset(cells)
        assertEquals(cells[42], blob.getTile(false, false, false, false, false, false, false, false))
        assertEquals(cells[14], blob.getTile(true, true, true, true, true, true, true, true))
        // Diagonals only count when both corresponding cardinal neighbors exist.
        assertEquals(cells[42], blob.getTile(false, false, false, false, true, true, true, true))
        assertFailsWith<IllegalArgumentException> { BlobTileset(Array(47) { Component.text("short-$it") }) }
    }

    @Test
    fun `nine slice retains corners edges and center`() {
        val cells = Array(9) { Component.text("slice-$it") }
        val nine = NineSliceTileset(
            cells[0], cells[1], cells[2],
            cells[3], cells[4], cells[5],
            cells[6], cells[7], cells[8]
        )
        assertEquals(cells[0], nine.getTile(false, false, false, false, false, false, false, false))
        assertEquals(cells[1], nine.getTile(false, true, true, true, false, false, false, false))
        assertEquals(cells[4], nine.getTile(true, true, true, true, true, true, true, true))
        assertEquals(cells[8], nine.getTile(true, true, false, false, false, false, false, false))
    }
}
