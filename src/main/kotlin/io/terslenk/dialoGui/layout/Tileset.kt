package io.terslenk.dialoGui.layout

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.ShadowColor

/**
 * Represents a set of tiles used to automatically decorate dynamic structures in a Dialog Grid.
 */
interface Tileset {
    fun getTile(
        n: Boolean, w: Boolean, e: Boolean, s: Boolean,
        nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean
    ): Component
}

/** Canonical blob-neighbor bits; diagonals connect only when both adjacent sides connect. */
object TileNeighbors {
    const val N = 1; const val W = 2; const val E = 4; const val S = 8
    const val NW = 16; const val NE = 32; const val SW = 64; const val SE = 128
    fun mask(n: Boolean, w: Boolean, e: Boolean, s: Boolean,
             nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean): Int {
        var mask = (if (n) N else 0) or (if (w) W else 0) or (if (e) E else 0) or (if (s) S else 0)
        if (n && w && nw) mask = mask or NW
        if (n && e && ne) mask = mask or NE
        if (s && w && sw) mask = mask or SW
        if (s && e && se) mask = mask or SE
        return mask
    }
}

fun Tileset.getTile(mask: Int): Component {
    require(mask in 0..255)
    return getTile(mask and TileNeighbors.N != 0, mask and TileNeighbors.W != 0,
        mask and TileNeighbors.E != 0, mask and TileNeighbors.S != 0,
        mask and TileNeighbors.NW != 0, mask and TileNeighbors.NE != 0,
        mask and TileNeighbors.SW != 0, mask and TileNeighbors.SE != 0)
}

class NineSliceTileset(
    val topLeft: Component,
    val top: Component,
    val topRight: Component,
    val left: Component,
    val inner: Component,
    val right: Component,
    val bottomLeft: Component,
    val bottom: Component,
    val bottomRight: Component
) : Tileset {
    override fun getTile(
        n: Boolean, w: Boolean, e: Boolean, s: Boolean,
        nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean
    ): Component {
        if (!n && !w) return topLeft
        if (!n && !e) return topRight
        if (!s && !w) return bottomLeft
        if (!s && !e) return bottomRight
        if (!n) return top
        if (!s) return bottom
        if (!w) return left
        if (!e) return right
        return inner
    }
}

class BlobTileset(
    val tiles: Array<Component>
) : Tileset {

    init {
        require(tiles.size == 48) { "BlobTileset requires exactly 48 components (8x6 grid)" }
    }

    override fun getTile(
        n: Boolean, w: Boolean, e: Boolean, s: Boolean,
        nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean
    ): Component {
        val mask = TileNeighbors.mask(n, w, e, s, nw, ne, sw, se)

        val coordinate = MASK_TO_COORD[mask] ?: Pair(2, 5)
        val index = coordinate.second * 8 + coordinate.first

        return tiles[index]
    }

    companion object {
        fun fromUnicodeBlock(startChar: Char, fontKey: Key? = null): BlobTileset {
            val components = Array<Component>(48) { index ->
                val char = (startChar.code + index).toChar()
                if (fontKey != null) {
                    Component.text(char.toString()).font(fontKey).shadowColor(ShadowColor.none())
                } else {
                    Component.text(char.toString())
                }
            }
            return BlobTileset(components)
        }

        private val MASK_TO_COORD = mapOf(
            13 to Pair(1, 0), 11 to Pair(2, 0), 12 to Pair(3, 0), 10 to Pair(4, 0),
            140 to Pair(5, 0), 206 to Pair(6, 0), 74 to Pair(7, 0),
            14 to Pair(0, 1), 78 to Pair(1, 1), 142 to Pair(2, 1), 5 to Pair(3, 1),
            3 to Pair(4, 1), 173 to Pair(5, 1), 255 to Pair(6, 1), 91 to Pair(7, 1),
            7 to Pair(0, 2), 23 to Pair(1, 2), 39 to Pair(2, 2), 143 to Pair(3, 2),
            79 to Pair(4, 2), 37 to Pair(5, 2), 55 to Pair(6, 2), 19 to Pair(7, 2),
            8 to Pair(0, 3), 45 to Pair(1, 3), 27 to Pair(2, 3), 47 to Pair(3, 3),
            31 to Pair(4, 3), 127 to Pair(5, 3), 63 to Pair(6, 3), 191 to Pair(7, 3),
            1 to Pair(0, 4), 141 to Pair(1, 4), 75 to Pair(2, 4), 159 to Pair(3, 4),
            111 to Pair(4, 4), 95 to Pair(5, 4), 15 to Pair(6, 4), 175 to Pair(7, 4),
            9 to Pair(0, 5), 6 to Pair(1, 5), 0 to Pair(2, 5), 4 to Pair(3, 5),
            2 to Pair(4, 5), 223 to Pair(5, 5), 207 to Pair(6, 5), 239 to Pair(7, 5)
        )
    }
}
