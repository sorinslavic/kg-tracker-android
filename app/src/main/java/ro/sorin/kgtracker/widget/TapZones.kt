package ro.sorin.kgtracker.widget

/**
 * Invisible tap zones over the rendered HTML bitmap, as fractions of the
 * widget size. MUST stay in sync with the header grid in docs/index.html:
 * columns 48% / 13% / 13% / 13% / 13% (date, prev, next, refresh, claude), header row = 0.42fr of
 * (0.42 + 1 + 3 + 1 + 1)fr total.
 */
object TapZones {
    const val HEADER_FRACTION = 0.42f / 6.42f

    // Column boundaries (x fractions).
    const val DATE_END = 0.48f
    const val PREV_END = 0.61f
    const val NEXT_END = 0.74f
    const val REFRESH_END = 0.87f
    // Claude: [0.87, 1.0]

    enum class Zone { PREV, DATE, NEXT, REFRESH, CLAUDE, BODY }

    /** Which zone a tap at ([xFraction], [yFraction]) falls into. */
    fun zoneAt(xFraction: Float, yFraction: Float): Zone {
        if (yFraction >= HEADER_FRACTION) return Zone.BODY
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
