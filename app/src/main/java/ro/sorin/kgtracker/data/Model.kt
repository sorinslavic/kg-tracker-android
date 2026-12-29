package ro.sorin.kgtracker.data

import org.json.JSONObject
import java.time.LocalDate

data class Meal(val masa: String, val logata: Boolean, val kcal: Int, val proteine: Double)
data class DayActivity(val data: LocalDate, val tipuri: List<String>)
data class TrendPoint(val data: LocalDate?, val kg: Double)

data class Dashboard(
    val azi: LocalDate,
    val kg: Double?,
    val difIeri: Double?,
    val dif30: Double?,
    val trend7Delta: Double?,
    val trend7: List<TrendPoint> = emptyList(),
    val kcal: Int,
    val tintaKcal: Int,
    val proteine: Double,
    val tintaProt: Int,
    val mese: List<Meal>,
    val somnAziMin: Int?,
    val somnMedia7Min: Int?,
    val activitati7: List<DayActivity>,
    val generatLa: String?,
)

private fun JSONObject.optDoubleOrNull(name: String): Double? =
    if (isNull(name)) null else optDouble(name).takeUnless { it.isNaN() }

/** Sleep comes from the RPC in hours (ore_somn); tolerate minutes too. */
fun sleepToMinutes(value: Double?): Int? = when {
    value == null -> null
    value > 24.0 -> value.toInt()
    else -> Math.round(value * 60).toInt()
}

fun parseDashboard(json: String): Dashboard? {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null") return null
    val o = JSONObject(trimmed)
    val trend = o.optJSONArray("trend_7")
    val trendPoints = mutableListOf<TrendPoint>()
    if (trend != null) for (i in 0 until trend.length()) {
        val pt = trend.optJSONObject(i) ?: continue
        val kg = pt.optDoubleOrNull("kg") ?: continue
        val date = runCatching { LocalDate.parse(pt.optString("data")) }.getOrNull()
        trendPoints.add(TrendPoint(date, kg))
    }
    val trendKgs = trendPoints.map { it.kg }
    val meseArr = o.optJSONArray("mese")
    val mese = mutableListOf<Meal>()
    if (meseArr != null) for (i in 0 until meseArr.length()) {
        val m = meseArr.optJSONObject(i) ?: continue
        mese.add(Meal(
            masa = m.optString("masa"),
            logata = m.optBoolean("logata"),
            kcal = m.optInt("kcal"),
            proteine = m.optDouble("proteine", 0.0),
        ))
    }
    val actArr = o.optJSONArray("activitati_7")
    val activitati = mutableListOf<DayActivity>()
    if (actArr != null) for (i in 0 until actArr.length()) {
        val d = actArr.optJSONObject(i) ?: continue
        val list = d.optJSONArray("activitati")
        val tipuri = mutableListOf<String>()
        if (list != null) for (j in 0 until list.length()) {
            list.optJSONObject(j)?.optString("tip")?.takeIf { it.isNotBlank() }?.let { tipuri.add(it) }
        }
        val date = runCatching { LocalDate.parse(d.optString("data")) }.getOrNull() ?: continue
        activitati.add(DayActivity(date, tipuri))
    }
    return Dashboard(
        azi = runCatching { LocalDate.parse(o.optString("azi")) }.getOrDefault(LocalDate.now()),
        kg = o.optDoubleOrNull("kg"),
        difIeri = o.optDoubleOrNull("dif_ieri"),
        dif30 = o.optDoubleOrNull("dif_30"),
        trend7Delta = if (trendKgs.size >= 2) trendKgs.last() - trendKgs.first() else null,
        trend7 = trendPoints,
        kcal = o.optInt("kcal"),
        tintaKcal = o.optInt("tinta_kcal", 1770).takeIf { it > 0 } ?: 1770,
        proteine = o.optDouble("proteine", 0.0),
        tintaProt = o.optInt("tinta_prot", 200).takeIf { it > 0 } ?: 200,
        mese = mese,
        somnAziMin = sleepToMinutes(o.optDoubleOrNull("somn_azi") ?: o.optDoubleOrNull("somn_azi_min")),
        somnMedia7Min = sleepToMinutes(o.optDoubleOrNull("somn_media_7") ?: o.optDoubleOrNull("somn_media7_min")),
        activitati7 = activitati,
        generatLa = o.optString("generat_la").takeIf { it.isNotBlank() },
    )
}

/** Activity category icon, deduplicated per day by the caller. */
fun activityIcon(tip: String): String {
    val t = tip.lowercase()
    return when {
        t.startsWith("sala") || t.startsWith("sală") -> "\uD83C\uDFCB\uFE0F" // gym
        t.contains("alerg") -> "\uD83C\uDFC3" // running
        t.contains("inot") || t.contains("înot") -> "\uD83C\uDFCA" // swimming
        t.contains("mers") || t.contains("plimb") -> "\uD83D\uDEB6" // walking
        else -> "\u26A1" // other
    }
}

fun deduplicatedIcons(tipuri: List<String>): List<String> =
    tipuri.map { activityIcon(it) }.distinct()

/**
 * Normalised y-fractions (0 = bottom/min, 1 = top/max) for the kg chart.
 * The range is padded and floored at 0.6 kg so tiny wiggles don't look huge.
 */
fun chartFractions(kgs: List<Double>): List<Float> {
    if (kgs.isEmpty()) return emptyList()
    if (kgs.size == 1) return listOf(0.5f)
    var lo = kgs.min(); var hi = kgs.max()
    val pad = maxOf((hi - lo) * 0.25, 0.3)
    lo -= pad; hi += pad
    if (hi - lo < 0.6) { val mid = (hi + lo) / 2; lo = mid - 0.3; hi = mid + 0.3 }
    return kgs.map { ((it - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f) }
}
