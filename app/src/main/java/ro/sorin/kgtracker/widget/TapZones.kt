package ro.sorin.kgtracker.widget

/**
 * Invisible tap zones over the rendered HTML bitmap, as fractions of the
 * widget size. MUST stay in sync with the header grid in docs/index.html:
 * columns 14% / 47% / 13% / 13% / 13%, header row = 0.42fr of
 * (0.42 + 1 + 3 + 1 + 1)fr total.
 */
object TapZones {
    const val HEADER_FRACTION = 0.42f / 6.42f

    // Column boundaries (x fractions).
    const val PREV_END = 0.14f
    const val NEXT_START = 0.61f
    const val NEXT_END = 0.74f
    const val REFRESH_END = 0.87f
    // Claude: [0.87, 1.0]

    enum class Zone { PREV, NEXT, REFRESH, CLAUDE, BODY }

    /** Which zone a tap at ([xFraction], [yFraction]) falls into. */
    fun zoneAt(xFraction: Float, yFraction: Float): Zone {
        if (yFraction >= HEADER_FRACTION) return Zone.BODY
        return when {
            xFraction < PREV_END -> Zone.PREV
            xFraction < NEXT_START -> Zone.BODY
            xFraction < NEXT_END -> Zone.NEXT
            xFraction < REFRESH_END -> Zone.REFRESH
            else -> Zone.CLAUDE
        }
    }
}
