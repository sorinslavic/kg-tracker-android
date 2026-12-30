package ro.sorin.kgtracker.widget

/**
 * Detects a failed offscreen-WebView render: a bitmap that came out
 * (almost) entirely black. On Sorin's Samsung the v2.0/v2.1 widget was
 * pure black even though the placeholder and page were fine — the
 * WebView draw produced a black frame and it covered the placeholder.
 * A black bitmap must NEVER be sent to the launcher; the caller retries
 * with a longer settle, then falls back to a native-drawn dashboard.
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

    /** True when the render is unusable and must not reach the widget. */
    fun isBlack(pixels: IntArray): Boolean = blackRatio(pixels) > 0.92
}
