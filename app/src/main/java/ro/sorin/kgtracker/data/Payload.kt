package ro.sorin.kgtracker.data

import org.json.JSONObject
import java.time.LocalDate

/**
 * Builds the JSON payload injected into the hosted widget page:
 * `render(payload)`. The dashboard is passed through as the raw RPC JSON —
 * the page does all formatting, so layout changes never need an APK.
 * No credentials ever enter the payload.
 */
fun buildRenderPayload(
    dashboardJson: String?,
    selectedDate: LocalDate,
    today: LocalDate,
    darkTheme: Boolean,
    loading: Boolean,
    stale: Boolean,
    error: String?,
): String {
    val dashboard = dashboardJson
        ?.takeIf { it.isNotBlank() && it.trim() != "null" }
        ?.let { runCatching { JSONObject(it) }.getOrNull() }
    return JSONObject()
        .put("theme", if (darkTheme) "dark" else "light")
        .put("selectedDate", selectedDate.toString())
        .put("today", today.toString())
        .put("loading", loading)
        .put("stale", stale)
        .put("error", error ?: JSONObject.NULL)
        .put("dashboard", dashboard ?: JSONObject.NULL)
        .toString()
}
