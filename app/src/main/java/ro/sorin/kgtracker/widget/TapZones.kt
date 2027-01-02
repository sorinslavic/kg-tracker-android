package ro.sorin.kgtracker.widget

/**
 * Invisible tap zones over the rendered HTML bitmap, as fractions of the
 * widget size. v2.13: native hitboxes are deliberately MUCH larger than the
 * visual buttons (Sorin struggled to hit them) — header columns match the
 * HTML grid 40% / 15% / 15% / 15% / 15% (date, prev, next, refresh, claude)
 * but the native header row extends to 14.5% of widget height, well below
 * the visual header (~9.5%), into the top kcal area. The range toggle
 * hitbox is x [0, .45), y [33%, 50%) around the visual pill (centre ~43%).
 * Weights in widget_layout.xml sum to 1000: 145 + 185 + 170 + 500.
 */
object TapZones {
    const val HEADER_FRACTION = 145f / 1000f

    // Column boundaries (x fractions).
    const val DATE_END = 0.40f
    const val PREV_END = 0.55f
    const val NEXT_END = 0.70f
    const val REFRESH_END = 0.85f
    // Claude: [0.85, 1.0]

    // Comutatorul 7d/30d/tot: hitbox generos în jurul pill-ului vizual.
    const val RANGE_TOP = 330f / 1000f
    const val RANGE_BOTTOM = 500f / 1000f
    const val RANGE_END = 0.45f

    enum class Zone { PREV, DATE, NEXT, REFRESH, CLAUDE, RANGE, BODY }

    /** Which zone a tap at ([xFraction], [yFraction]) falls into. */
    fun zoneAt(xFraction: Float, yFraction: Float): Zone {
        if (yFraction >= HEADER_FRACTION) {
            val inRange = yFraction >= RANGE_TOP && yFraction < RANGE_BOTTOM && xFraction < RANGE_END
            return if (inRange) Zone.RANGE else Zone.BODY
        }
        return when {
            // Date area opens the calendar day picker (v2.9).
            xFraction < DATE_END -> Zone.DATE
            xFraction < PREV_END -> Zone.PREV
            xFraction < NEXT_END -> Zone.NEXT
            xFraction < REFRESH_END -> Zone.REFRESH
            else -> Zone.CLAUDE
        }
    }
}
