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
 * 7 slices of 960x(232+6 overlap) = ~457 KB each.
 * Worst case render cap 1080x1920: 4.15 MB -> 9 slices of
 * 1080x(214+6) = ~475 KB each. Both safely under the ~1 MB Binder
 * buffer even with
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
    const val SLICE_MAX_BYTES = 480_000L

    /**
     * v2.8 seam fix: each slice bitmap carries this many extra rows
     * duplicated from the next slice's territory, and each slice view
     * after the first gets a negative top margin of the same size
     * (RemoteViews.setViewLayoutMargin, API 31+). Equal layout weights
     * round slice view heights to whole pixels, so abutting slices can
     * leave a 1px gap / resampling edge at the boundary — the visible
     * seam line in Sorin's screenshots (blue in v2.6, dark in v2.7;
     * painting the gap the page colour was not enough). With overlap
     * the next slice paints over the boundary rows with identical
     * content, so no gap can show. Geometry: view height
     * V=(H+(n-1)*o)/n, slice i top at i*(V-o); the boundary row lands
     * within o^2/(n*(S+o)) px (<0.1px) of where the previous slice
     * puts it, and the last slice bottom lands exactly on H.
     */
    const val OVERLAP_PX = 6

    data class Plan(val width: Int, val height: Int, val slices: Int) {
        /** Equal slice height; [height] is adjusted to a multiple of it. */
        val sliceHeight: Int get() = height / slices

        /** Duplicated rows appended to every slice bitmap (0 if single). */
        val overlapPx: Int get() = if (slices > 1) OVERLAP_PX else 0

        /** Rows actually sent per slice, overlap included. */
        val sliceBitmapHeight: Int get() = sliceHeight + overlapPx
        val sliceBytes: Long get() = width.toLong() * sliceBitmapHeight * 2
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
        // Slice count must keep each slice (overlap rows included) in
        // the per-transaction byte budget.
        var slices = ceil(w.toLong() * h * 2 / SLICE_MAX_BYTES.toDouble())
            .toInt().coerceIn(1, MAX_SLICES)
        while (slices < MAX_SLICES &&
            w.toLong() * (ceil(h.toDouble() / slices).toInt() +
                if (slices > 1) OVERLAP_PX else 0) * 2 > SLICE_MAX_BYTES
        ) slices++
        val sliceHeight = ceil(h.toDouble() / slices).toInt()
        return Plan(w, sliceHeight * slices, slices)
    }
}
