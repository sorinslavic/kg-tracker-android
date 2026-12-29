package ro.sorin.kgtracker.data

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val BUCHAREST: ZoneId = ZoneId.of("Europe/Bucharest")
private val ro = Locale("ro", "RO")

fun todayBucharest(): LocalDate = LocalDate.now(BUCHAREST)

/** 1246 -> "1.246" */
fun fmtInt(n: Int): String = String.format(ro, "%,d", n).replace(',', '.')

/** 99.8 -> "99,8" (one decimal, trailing ,0 dropped) */
fun fmtKg(kg: Double): String {
    val s = String.format(Locale.US, "%.2f", kg).trimEnd('0').trimEnd('.')
    return s.replace('.', ',')
}

/** +0,45 / −2,3 / 0,0 with a real minus sign. */
fun fmtDelta(d: Double): String {
    val s = fmtKg(kotlin.math.abs(d))
    return when {
        d > 0.004 -> "+$s"
        d < -0.004 -> "\u2212$s"
        else -> "0,0"
    }
}

fun fmtSleep(minutes: Int?): String {
    if (minutes == null) return "—"
    return "${minutes / 60}h %02dm".format(minutes % 60)
}

/** Sleep rounded to nearest half hour: "9h" / "8.5h" (Sorin, 29 Dec). */
fun fmtSleepHalf(minutes: Int?): String {
    if (minutes == null) return "—"
    val half = kotlin.math.round(minutes / 30.0).toInt() // units of 30 min
    return if (half % 2 == 0) "${half / 2}h" else "${half / 2}.5h"
}

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", ro)
fun fmtDay(date: LocalDate): String =
    date.format(dayFmt).replaceFirstChar { it.uppercase(ro) }.trimEnd('.')

private val weekdayFmt = DateTimeFormatter.ofPattern("EEE", ro)
fun fmtWeekday(date: LocalDate): String =
    date.format(weekdayFmt).replaceFirstChar { it.uppercase(ro) }.trimEnd('.')

/** generat_la ISO -> "17:33:05" in Europe/Bucharest; null if unparsable. */
fun fmtGeneratLa(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        OffsetDateTime.parse(iso).atZoneSameInstant(BUCHAREST)
            .format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    }.getOrNull()
}
