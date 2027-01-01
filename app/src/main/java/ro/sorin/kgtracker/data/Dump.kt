package ro.sorin.kgtracker.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * v2.6 dump architecture: one RPC (`widget_dump`) returns the last 45 days
 * of raw rows; all aggregation happens client-side. The hosted HTML page
 * computes the dashboard from the dump (see docs/index.html
 * `computeDashboard`); this Kotlin mirror exists so the native fallback
 * bitmap and unit tests use exactly the same logic, and so an older
 * cached HTML page still receives a ready-made `dashboard`.
 *
 * Semantics intentionally identical to the old SQL `widget_dashboard`:
 *  - kg = latest recorded weight on/before the selected day
 *  - dif_ieri / dif_30 = kg minus latest recorded weight on/before
 *    kg_date-1 / kg_date-30 (relative to the kg date, not selected day)
 *  - trend_7 = last 7 recorded weight points on/before selected day
 *  - sleep avg / last-3 = last 7 / 3 non-null sleep rows
 *  - meals: gustare_dimineata + gustare_pranz grouped as "gustari"
 *  - activitati_7 = the 7 calendar days ending on the selected day
 * Rows arrive ordered by (data, created_at); "last row wins" per day.
 */

fun parseDump(json: String): JSONObject? {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null") return null
    val o = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
    // A dump must carry the three raw arrays; anything else is not a dump
    // (e.g. an error body) and the caller falls back to widget_dashboard.
    if (o.optJSONArray("mese") == null ||
        o.optJSONArray("greutate") == null ||
        o.optJSONArray("activitati") == null
    ) return null
    return o
}

/** Răspuns valid de la `widget_istoric`: are lista `zile`. */
fun isIstoric(json: String): Boolean =
    runCatching { JSONObject(json.trim()).optJSONArray("zile") != null }.getOrDefault(false)

private fun JSONObject.doubleOrNull(name: String): Double? =
    if (isNull(name)) null else optDouble(name).takeUnless { it.isNaN() }

private fun rows(arr: JSONArray?): List<JSONObject> =
    if (arr == null) emptyList()
    else (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }

/** One calendar cell's data: kcal (null = no meals logged), activity dot. */
data class CalendarDayInfo(val kcal: Int?, val hasActivity: Boolean)

/**
 * Calendar picker data (v2.9): selectable range = last 45 days ending
 * [today] (the dump window), per-day kcal summed from raw meal rows,
 * activity days marked. Days in range without meals get kcal = null.
 */
data class CalendarData(
    val start: LocalDate,
    val end: LocalDate,
    val days: Map<LocalDate, CalendarDayInfo>,
)

fun calendarFromDump(dump: JSONObject?, today: LocalDate): CalendarData {
    val start = today.minusDays(44)
    if (dump == null) return CalendarData(start, today, emptyMap())
    val kcalByDay = mutableMapOf<LocalDate, Int>()
    for (r in rows(dump.optJSONArray("mese"))) {
        val d = runCatching { LocalDate.parse(r.optString("data")) }.getOrNull()
            ?: continue
        if (d < start || d > today) continue
        kcalByDay[d] = (kcalByDay[d] ?: 0) + r.optInt("calorii_kcal")
    }
    val actDays = mutableSetOf<LocalDate>()
    for (r in rows(dump.optJSONArray("activitati"))) {
        val d = runCatching { LocalDate.parse(r.optString("data")) }.getOrNull()
            ?: continue
        if (d in start..today) actDays += d
    }
    val days = (kcalByDay.keys + actDays).associateWith {
        CalendarDayInfo(kcalByDay[it], it in actDays)
    }
    return CalendarData(start, today, days)
}

/** Builds the old dashboard-shaped JSON for [selected] from a raw dump. */
fun dashboardFromDump(dump: JSONObject, selected: LocalDate): JSONObject {
    val sel = selected.toString()

    // --- meals of the selected day, snacks grouped ---
    val mealKeys = listOf("mic_dejun", "pranz", "gustari", "cina")
    val kcalByMeal = mutableMapOf<String, Int>()
    val protByMeal = mutableMapOf<String, Double>()
    val loggedMeals = mutableSetOf<String>()
    var kcal = 0
    var proteine = 0.0
    for (r in rows(dump.optJSONArray("mese"))) {
        if (r.optString("data") != sel) continue
        val raw = r.optString("masa")
        val key = if (raw == "gustare_dimineata" || raw == "gustare_pranz") "gustari" else raw
        val k = r.optInt("calorii_kcal")
        val p = r.optDouble("proteine_g", 0.0)
        kcal += k; proteine += p
        kcalByMeal[key] = (kcalByMeal[key] ?: 0) + k
        protByMeal[key] = (protByMeal[key] ?: 0.0) + p
        loggedMeals += key
    }
    val mese = JSONArray()
    for (key in mealKeys) {
        mese.put(JSONObject()
            .put("masa", key)
            .put("logata", key in loggedMeals)
            .put("kcal", kcalByMeal[key] ?: 0)
            .put("proteine", protByMeal[key] ?: 0.0))
    }

    // --- weight / sleep rows up to the selected day ---
    val greutate = rows(dump.optJSONArray("greutate"))
        .filter { it.optString("data") <= sel }
    val weights = greutate.filter { it.doubleOrNull("greutate_kg") != null }
    val kgRow = weights.lastOrNull()
    val kg = kgRow?.doubleOrNull("greutate_kg")
    val kgDate = kgRow?.optString("data")?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()
    }
    fun deltaVs(daysBefore: Long): Double? {
        if (kg == null || kgDate == null) return null
        val cutoff = kgDate.minusDays(daysBefore).toString()
        val ref = weights.lastOrNull { it.optString("data") <= cutoff }
            ?.doubleOrNull("greutate_kg") ?: return null
        return kg - ref
    }
    val trend = JSONArray()
    for (r in weights.takeLast(7)) {
        trend.put(JSONObject()
            .put("data", r.optString("data"))
            .put("kg", r.doubleOrNull("greutate_kg")))
    }
    val sleeps = greutate.filter { it.doubleOrNull("ore_somn") != null }
    val somnAzi = sleeps.lastOrNull { it.optString("data") == sel }
        ?.doubleOrNull("ore_somn")
    val last7Sleep = sleeps.takeLast(7).mapNotNull { it.doubleOrNull("ore_somn") }
    val somnMedia7 = if (last7Sleep.isEmpty()) null else last7Sleep.average()
    val somn3 = JSONArray()
    for (r in sleeps.takeLast(3)) {
        somn3.put(JSONObject()
            .put("data", r.optString("data"))
            .put("ore_somn", r.doubleOrNull("ore_somn")))
    }

    // --- activities: 7 calendar days ending on the selected day ---
    val actByDay = rows(dump.optJSONArray("activitati"))
        .groupBy { it.optString("data") }
    val activitati7 = JSONArray()
    for (i in 6 downTo 0) {
        val day = selected.minusDays(i.toLong())
        val list = JSONArray()
        for (r in actByDay[day.toString()].orEmpty()) {
            list.put(JSONObject().put("tip", r.optString("tip_activitate")))
        }
        activitati7.put(JSONObject().put("data", day.toString()).put("activitati", list))
    }

    return JSONObject()
        .put("azi", sel)
        .put("kcal", kcal)
        .put("tinta_kcal", dump.optInt("tinta_kcal", 1770).takeIf { it > 0 } ?: 1770)
        .put("proteine", proteine)
        .put("tinta_prot", dump.optInt("tinta_prot", 200).takeIf { it > 0 } ?: 200)
        .put("mese", mese)
        .put("kg", kg ?: JSONObject.NULL)
        .put("kg_data", kgRow?.optString("data") ?: JSONObject.NULL)
        .put("dif_ieri", deltaVs(1) ?: JSONObject.NULL)
        .put("dif_30", deltaVs(30) ?: JSONObject.NULL)
        .put("trend_7", trend)
        .put("somn_azi", somnAzi ?: JSONObject.NULL)
        .put("somn_media_7", somnMedia7 ?: JSONObject.NULL)
        .put("somn_3", somn3)
        .put("activitati_7", activitati7)
        .put("generat_la", dump.optString("generat_la").takeIf { it.isNotBlank() }
            ?: JSONObject.NULL)
}
