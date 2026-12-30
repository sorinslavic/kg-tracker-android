package ro.sorin.kgtracker.widget

import kotlin.math.ceil

/**
 * Render size + slicing plan for the widget bitmap (v2.4, sharpness).
 *
 * History: v2.1 capped the single bitmap at 340k px RGB_565 (~680 KB)
 * because a RemoteViews update is marshalled through Binder (~1 MB
 * transaction buffer). That fixed "Couldn't add widget" but 449x756
 * stretched over Sorin's tall ~1080px-wide widget looked foggy.
 *
 * v2.4 renders at (near) the widget's real pixel size and cuts the
 * bitmap into horizontal slices. CRITICAL: slices only help if each
 * slice travels in its OWN Binder transaction — putting all slices in
 * one RemoteViews would parcel the same total bytes at once. So slice 0
 * rides the full updateAppWidget and every following slice is sent via
 * partiallyUpdateAppWidget, one transaction per slice, each slice
 * <= [SLICE_MAX_BYTES] raw RGB_565.
 *
 * Math for Sorin's widget (~960x1620 px): 960*1620*2 = 3.11 MB total,
 * ceil(3.11 MB / 450 KB) = 7 slices of 960x232 = ~445 KB each.
 * Worst case render cap 1080x1920: 4.15 MB -> 10 slices of 1080x192
 * = ~415 KB each. Both safely under the ~1 MB Binder buffer even with
 * RemoteViews/PendingIntent overhead and other traffic in flight.
 */
object BitmapBudget {
    /** Render caps: sharp on any phone, bounded memory in the WebView. */
    const val MAX_WIDTH = 1080
    const val MAX_HEIGHT = 1920
    const val MIN_DIM = 120

    /** ImageViews available in widget_layout.xml (slice_0..slice_9). */
    const val MAX_SLICES = 10

    /** Raw RGB_565 bytes per slice / per Binder transaction. */
    const val SLICE_MAX_BYTES = 450_000L

    data class Plan(val width: Int, val height: Int, val slices: Int) {
        /** Equal slice height; [height] is adjusted to a multiple of it. */
        val sliceHeight: Int get() = height / slices
        val sliceBytes: Long get() = width.toLong() * sliceHeight * 2
        val totalBytes: Long get() = width.toLong() * height * 2
    }

    /**
     * Full plan for a widget of (widthPx, heightPx): cap to render limits
     * preserving aspect, choose slice count from the byte budget, adjust
     * height up to an exact multiple of the slice count so every slice
     * (and every layout weight) is identical. Pure, unit-tested.
     */
    fun plan(widthPx: Int, heightPx: Int): Plan {
        var w = widthPx.coerceAtLeast(MIN_DIM)
        var h = heightPx.coerceAtLeast(MIN_DIM)
        if (w > MAX_WIDTH) {
            h = (h.toLong() * MAX_WIDTH / w).toInt().coerceAtLeast(MIN_DIM)
            w = MAX_WIDTH
        }
        if (h > MAX_HEIGHT) {
            w = (w.toLong() * MAX_HEIGHT / h).toInt().coerceAtLeast(MIN_DIM)
            h = MAX_HEIGHT
        }
        val totalBytes = w.toLong() * h * 2
        val slices = ceil(totalBytes.toDouble() / SLICE_MAX_BYTES)
            .toInt().coerceIn(1, MAX_SLICES)
        val sliceHeight = ceil(h.toDouble() / slices).toInt()
        return Plan(w, sliceHeight * slices, slices)
    }
}
