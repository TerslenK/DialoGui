package io.terslenk.dialoGui.viewport

import net.kyori.adventure.text.format.TextColor
import kotlin.math.floor

/** Coarse viewport grouping derived from a player's calibrated GUI-scaled width. */
enum class ViewportTier {
    COMPACT,
    STANDARD,
    WIDE,
    ULTRAWIDE
}

/**
 * One of 16 fixed GUI-scaled width presets (`280px`..`880px` in `40px` increments).
 * Each preset owns a unique marker RGB (`#D4DFE0`..`#D4DFEF`) that looks like clean
 * light-gray text without shaders and is auto-highlighted in green by `core/text.vsh`.
 */
data class ViewportPreset(
    val index: Int,
    val width: Int,
    val tier: ViewportTier
) {
    val label: String get() = "${width}px"

    /** Sentinel RGB read by `assets/minecraft/shaders/core/text.vsh` under `#ifdef IS_GUI`. */
    fun markerColor(): TextColor = TextColor.color(MARKER_RED, MARKER_GREEN, MARKER_BLUE_BASE + index)

    companion object {
        const val MIN_WIDTH = 280
        const val STEP = 40
        const val COUNT = 16
        const val MAX_WIDTH = MIN_WIDTH + (COUNT - 1) * STEP // 880

        internal const val MARKER_RED = 212
        internal const val MARKER_GREEN = 223
        internal const val MARKER_BLUE_BASE = 224 // 224..239 (#D4DFE0..#D4DFEF)

        val ALL: List<ViewportPreset> = List(COUNT) { index ->
            val width = MIN_WIDTH + index * STEP
            ViewportPreset(index, width, tierForWidth(width))
        }

        fun tierForWidth(width: Int): ViewportTier = when {
            width < 440 -> ViewportTier.COMPACT
            width < 600 -> ViewportTier.STANDARD
            width < 760 -> ViewportTier.WIDE
            else -> ViewportTier.ULTRAWIDE
        }

        /**
         * Largest preset width `<= width` (with a `0.5px` tolerance matching the GLSL
         * shader's float rounding guard), clamped to `[0, COUNT - 1]`.
         */
        fun forWidth(width: Double): ViewportPreset {
            val bucket = floor((width - MIN_WIDTH + 0.5) / STEP).toInt().coerceIn(0, COUNT - 1)
            return ALL[bucket]
        }

        fun forWidth(width: Int): ViewportPreset = forWidth(width.toDouble())
    }
}

/**
 * A player's effective Minecraft GUI-scaled viewport width (`windowWidth / guiScale`).
 * Dialogs use this to pick column counts, panel widths, and layout breakpoints dynamically.
 */
data class PlayerViewport(
    val width: Int,
    val calibrated: Boolean = true
) {
    init {
        require(width in MIN_SUPPORTED_WIDTH..MAX_SUPPORTED_WIDTH) {
            "Viewport width must be in $MIN_SUPPORTED_WIDTH..$MAX_SUPPORTED_WIDTH, got $width"
        }
    }

    val preset: ViewportPreset get() = ViewportPreset.forWidth(width)
    val tier: ViewportTier get() = ViewportPreset.tierForWidth(width)

    /** Usable horizontal space inside a dialog after reserving symmetric edge margin. */
    fun safeContentWidth(margin: Int = DEFAULT_MARGIN): Int {
        require(margin >= 0) { "Margin must be non-negative" }
        return (width - margin).coerceIn(MIN_SUPPORTED_WIDTH, MAX_SUPPORTED_WIDTH)
    }

    /** Computes how many grid columns of [cellWidth] fit after reserving [reservedWidth] + [margin]. */
    fun fitColumns(
        cellWidth: Int,
        reservedWidth: Int = 0,
        minColumns: Int = 1,
        maxColumns: Int = Int.MAX_VALUE,
        margin: Int = DEFAULT_MARGIN
    ): Int {
        require(cellWidth > 0) { "cellWidth must be positive" }
        require(reservedWidth >= 0) { "reservedWidth must be non-negative" }
        require(minColumns >= 1 && maxColumns >= minColumns) { "Invalid column bounds: $minColumns..$maxColumns" }
        val available = (width - margin - reservedWidth).coerceAtLeast(0)
        return (available / cellWidth).coerceIn(minColumns, maxColumns)
    }

    /**
     * Selects the value for the largest `minWidth <= width` breakpoint, or [fallback]
     * if [width] is smaller than every breakpoint. Supports any number of presets.
     */
    fun <T> select(vararg breakpoints: Pair<Int, T>, fallback: T): T {
        var bestWidth = Int.MIN_VALUE
        var best = fallback
        for ((minWidth, value) in breakpoints) {
            if (minWidth <= width && minWidth >= bestWidth) {
                bestWidth = minWidth
                best = value
            }
        }
        return best
    }

    companion object {
        const val MIN_SUPPORTED_WIDTH = 240
        const val MAX_SUPPORTED_WIDTH = 1024
        const val DEFAULT_WIDTH = 640
        /** Horizontal space reserved by Minecraft's `ScrollableLayout` (`ReserveStrategy.BOTH`: 10px left + 10px right). */
        const val DEFAULT_MARGIN = 20

        /** Uncalibrated fallback matching DialoGui's classic 640px (1080p @ GUI scale 3) layout. */
        val DEFAULT = PlayerViewport(DEFAULT_WIDTH, calibrated = false)
    }
}
