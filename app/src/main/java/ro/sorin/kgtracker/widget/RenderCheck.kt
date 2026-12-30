package ro.sorin.kgtracker.widget

import kotlin.math.abs

/**
 * Detects a failed offscreen-WebView render before it reaches the widget.
 *
 * Two failure shapes seen on Sorin's Samsung:
 *  - v2.0/v2.1: pure BLACK bitmap (compositor frame not produced yet),
 *    covering the placeholder.
 *  - v2.4, 30 Dec: solid BLUE bitmap after a ‹/› tap. The loading render
 *    for an uncached day captured only the page background (#3d7ccb)
 *    before the cards/text painted. Black-detection passed it (blue is
 *    not black), so an empty page was delivered over good content.
 *
 * A real dashboard — light, dark, error or loading skeleton — is full of
 * edges: card borders, text, bars, icons. A background-only capture is a
 * smooth gradient: neighbouring sampled pixels barely differ. So besides
 * the black ratio we measure the EDGE ratio on a sampled grid and reject
 * near-edgeless bitmaps. A rejected render is never delivered; the caller
 * retries with a longer settle, then keeps the previous good bitmap
 * (or the native fallback when there is none).
 */
object RenderCheck {
    /** Fraction of sampled pixels that are near-black (all channels < 24). */
    fun blackRatio(pixels: IntArray): Double {
        if (pixels.isEmpty()) return 1.0
        var black = 0
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            if (r < 24 && g < 24 && b < 24) black++
        }
        return black.toDouble() / pixels.size
    }

    /** True when the render is (almost) entirely black. */
    fun isBlack(pixels: IntArray): Boolean = blackRatio(pixels) > 0.92

    private fun channelDiff(a: Int, b: Int): Int {
        val dr = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return maxOf(dr, dg, db)
    }

    /**
     * Fraction of horizontal neighbour pairs in the sampled [grid]
     * ([cols] x rows, row-major) whose colour jumps by more than
     * [EDGE_THRESHOLD] on some channel. Background-only gradients score
     * ~0; a painted dashboard scores well above [MIN_EDGE_RATIO] because
     * card borders/text/bars cross most sample rows.
     */
    fun edgeRatio(grid: IntArray, cols: Int): Double {
        if (cols < 2 || grid.size < cols * 2) return 0.0
        var edges = 0
        var pairs = 0
        for (i in grid.indices) {
            if (i % cols == cols - 1) continue // last column: no right neighbour
            if (i + 1 >= grid.size) break
            pairs++
            if (channelDiff(grid[i], grid[i + 1]) > EDGE_THRESHOLD) edges++
        }
        return if (pairs == 0) 0.0 else edges.toDouble() / pairs
    }

    /** Colour jump (per channel) that counts as a content edge. */
    const val EDGE_THRESHOLD = 28

    /**
     * Minimum edge ratio for a bitmap to count as painted content.
     * A smooth blue gradient is ~0.000; even a sparse error/loading page
     * (centred text + dimmed cards) is an order of magnitude above this.
     */
    const val MIN_EDGE_RATIO = 0.01

    /** True when the bitmap looks like background only (no content). */
    fun isEmpty(grid: IntArray, cols: Int): Boolean =
        edgeRatio(grid, cols) < MIN_EDGE_RATIO

    /** True when the bitmap must NOT be delivered to the widget. */
    fun isUnusable(grid: IntArray, cols: Int): Boolean =
        isBlack(grid) || isEmpty(grid, cols)
}
