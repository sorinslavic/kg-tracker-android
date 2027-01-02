package ro.sorin.kgtracker.data

import org.json.JSONObject
import java.time.LocalDate

/**
 * Builds the JSON payload injected into the hosted widget page:
 * `render(payload)`.
 *
 * v2.6: [dumpJson] is the raw 45-day dump; the page computes the whole
 * dashboard from it client-side (`computeDashboard` in docs/index.html),
 * so new statistics are HTML-only. [dashboardJson] is still included —
 * computed from the dump in Kotlin, or the old per-day RPC summary on the
 * fallback path — so an older cached page and the native fallback bitmap
 * keep working unchanged. No credentials ever enter the payload.
 */
fun buildRenderPayload(
    dashboardJson: String?,
    selectedDate: LocalDate,
    today: LocalDate,
    darkTheme: Boolean,
    loading: Boolean,
    stale: Boolean,
    error: String?,
    dumpJson: String? = null,
    range: String? = null,
    istoricJson: String? = null,
): String {
    fun parse(json: String?): JSONObject? = json
        ?.takeIf { it.isNotBlank() && it.trim() != "null" }
        ?.let { runCatching { JSONObject(it) }.getOrNull() }
    return JSONObject()
        .put("theme", if (darkTheme) "dark" else "light")
        .put("selectedDate", selectedDate.toString())
        .put("today", today.toString())
        .put("loading", loading)
        .put("stale", stale)
        .put("error", error ?: JSONObject.NULL)
        .put("dashboard", parse(dashboardJson) ?: JSONObject.NULL)
        .put("dump", parse(dumpJson) ?: JSONObject.NULL)
        // v2.11: perioada tabelului ("7" / "30" / "tot") și istoricul pentru „tot”.
        .put("range", range ?: JSONObject.NULL)
        // v2.15: bitmapul umple tot widgetul, pagina își pune singură marginea de jos.
        .put("fullHeight", true)
        .put("istoric", parse(istoricJson) ?: JSONObject.NULL)
        .toString()
}
