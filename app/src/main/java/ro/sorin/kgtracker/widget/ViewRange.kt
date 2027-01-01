package ro.sorin.kgtracker.widget

/** Perioada arătată în tabel. [key] ajunge în payload ca `range` (docs/index.html). */
enum class ViewRange(val key: String) {
    WEEK("7"), MONTH("30"), ALL("tot");

    /** Un tap trece la următoarea: 7 -> 30 -> tot -> 7. */
    fun next(): ViewRange = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromKey(key: String?): ViewRange = entries.firstOrNull { it.key == key } ?: WEEK
    }
}
