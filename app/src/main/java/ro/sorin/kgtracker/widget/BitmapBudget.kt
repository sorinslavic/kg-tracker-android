package ro.sorin.kgtracker.widget

import kotlin.math.sqrt

/**
 * Size budget for the widget bitmap.
 *
 * A RemoteViews update is marshalled through Binder, whose transaction
 * buffer is ~1 MB shared by everything in flight. v2.0 rendered up to
 * 1080x1600 ARGB_8888 (~6.9 MB raw), so the launcher rejected the update
 * and Samsung showed "Couldn't add widget." over a black box.
 *
 * Budget: at most [MAX_PIXELS] pixels in RGB_565 (2 bytes/px, the page is
 * fully opaque so alpha is useless) = ~680 KB worst case, safely under
 * the limit. The HTML page scales with vmin, so rendering smaller and
 * letting the ImageView stretch (fitXY) keeps the layout identical;
 * text stays readable because widget fonts are large.
 */
object BitmapBudget {
    const val MAX_PIXELS = 340_000
    const val MAX_WIDTH = 640
    const val MAX_HEIGHT = 1000
    const val MIN_DIM = 120

    /** Caps (w,h) preserving aspect ratio. Pure, unit-tested. */
    fun capSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
        var w = widthPx.coerceAtLeast(MIN_DIM)
        var h = heightPx.coerceAtLeast(MIN_DIM)
        if (w > MAX_WIDTH) {
            h = (h.toLong() * MAX_WIDTH / w).toInt()
            w = MAX_WIDTH
        }
        if (h > MAX_HEIGHT) {
            w = (w.toLong() * MAX_HEIGHT / h).toInt()
            h = MAX_HEIGHT
        }
        val pixels = w.toLong() * h
        if (pixels > MAX_PIXELS) {
            val scale = sqrt(MAX_PIXELS.toDouble() / pixels)
            w = (w * scale).toInt()
            h = (h * scale).toInt()
        }
        return w.coerceAtLeast(MIN_DIM) to h.coerceAtLeast(MIN_DIM)
    }

    /** Raw byte size of a capped RGB_565 bitmap. */
    fun byteSize(widthPx: Int, heightPx: Int): Long {
        val (w, h) = capSize(widthPx, heightPx)
        return w.toLong() * h * 2
    }
}
