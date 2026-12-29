package ro.sorin.kgtracker.widget

import java.time.LocalDate

/**
 * Pure day-navigation logic (unit-tested).
 * `selected == null` means "follow today". A navigation result is
 * (changed, newSelected); newSelected == null means back to following today.
 */
object Nav {
    fun prev(selected: LocalDate?, today: LocalDate): Pair<Boolean, LocalDate?> =
        true to (selected ?: today).minusDays(1)

    fun next(selected: LocalDate?, today: LocalDate): Pair<Boolean, LocalDate?> {
        if (selected == null) return false to null // already today, › disabled
        val target = selected.plusDays(1)
        return if (target >= today) true to null else true to target
    }

    /** Effective day being shown. */
    fun effective(selected: LocalDate?, today: LocalDate): LocalDate = selected ?: today
}
