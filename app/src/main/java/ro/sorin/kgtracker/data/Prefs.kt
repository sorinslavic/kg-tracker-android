package ro.sorin.kgtracker.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.time.LocalDate

/**
 * Credentials live only on-device, in EncryptedSharedPreferences.
 * The widget cache (last dashboard JSON + selected day) is plain prefs.
 */
object Prefs {
    private const val SECURE = "kg_secure"
    private const val CACHE = "kg_cache"

    private fun secure(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context, SECURE, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private fun cache(context: Context): SharedPreferences =
        context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)

    fun publishableKey(context: Context): String =
        secure(context).getString("publishable_key", "") ?: ""

    fun rpcCode(context: Context): String =
        secure(context).getString("rpc_code", "") ?: ""

    fun claudeUrl(context: Context): String =
        secure(context).getString("claude_url", "")?.takeIf { it.isNotBlank() }
            ?: "https://claude.ai"

    fun saveCredentials(context: Context, key: String, code: String, claudeUrl: String) {
        secure(context).edit()
            .putString("publishable_key", key.trim())
            .putString("rpc_code", code.trim())
            .putString("claude_url", claudeUrl.trim())
            .apply()
    }

    fun isConfigured(context: Context): Boolean =
        publishableKey(context).isNotBlank() && rpcCode(context).isNotBlank()

    // --- widget state / cache ---
    fun selectedDate(context: Context): LocalDate? =
        cache(context).getString("selected_date", null)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun setSelectedDate(context: Context, date: LocalDate?) {
        cache(context).edit().apply {
            if (date == null) remove("selected_date")
            else putString("selected_date", date.toString())
        }.apply()
    }

    fun cachedJson(context: Context): String? = cache(context).getString("json", null)
    fun cachedForDate(context: Context): LocalDate? =
        cache(context).getString("json_date", null)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    fun isStale(context: Context): Boolean = cache(context).getBoolean("stale", false)
    fun lastError(context: Context): String? = cache(context).getString("error", null)

    fun saveCache(context: Context, json: String, forDate: LocalDate) {
        val edit = cache(context).edit()
            .putString("json", json)
            .putString("json_date", forDate.toString())
            .putString("json_$forDate", json) // per-day cache: instant nav back
            .putBoolean("stale", false)
            .remove("error")
        // Prune per-day entries older than 21 days.
        val cutoff = forDate.minusDays(21)
        cache(context).all.keys.filter { it.startsWith("json_20") }.forEach { k ->
            val d = runCatching { LocalDate.parse(k.removePrefix("json_")) }.getOrNull()
            if (d != null && d < cutoff) edit.remove(k)
        }
        edit.apply()
    }

    fun saveCachePerDay(context: Context, json: String, forDate: LocalDate) {
        cache(context).edit().putString("json_$forDate", json).apply()
    }

    /** Cached dashboard JSON for exactly [date], or null. */
    fun cachedJsonFor(context: Context, date: LocalDate): String? =
        cache(context).getString("json_$date", null)
            ?: if (cachedForDate(context) == date) cachedJson(context) else null

    // --- v2.6 dump cache: last 45-day raw dump, navigation is instant ---
    fun cachedDump(context: Context): String? = cache(context).getString("dump", null)

    fun saveDump(context: Context, json: String) {
        cache(context).edit()
            .putString("dump", json)
            .putBoolean("stale", false)
            .remove("error")
            .apply()
    }

    // --- v2.11: perioada tabelului (7 / 30 / tot) și istoricul pentru „tot” ---
    fun viewRange(context: Context): String? = cache(context).getString("view_range", null)
    fun setViewRange(context: Context, key: String) {
        cache(context).edit().putString("view_range", key).apply()
    }

    fun cachedIstoric(context: Context): String? = cache(context).getString("istoric", null)
    fun istoricSavedAt(context: Context): Long = cache(context).getLong("istoric_at", 0L)
    fun saveIstoric(context: Context, json: String) {
        cache(context).edit()
            .putString("istoric", json)
            .putLong("istoric_at", System.currentTimeMillis())
            .apply()
    }

    // --- loading flag (set the instant a nav/refresh tap lands) ---
    fun setLoading(context: Context, loading: Boolean) {
        cache(context).edit()
            .putBoolean("loading", loading)
            .putLong("loading_at", System.currentTimeMillis())
            .apply()
    }

    /** True while a fetch triggered by a tap is in flight (max 30 s). */
    fun isLoading(context: Context): Boolean {
        val c = cache(context)
        if (!c.getBoolean("loading", false)) return false
        return System.currentTimeMillis() - c.getLong("loading_at", 0L) < 30_000L
    }

    fun markStale(context: Context, error: String) {
        cache(context).edit().putBoolean("stale", true).putString("error", error).apply()
    }

    // --- slice delivery priming (v2.5) ---
    // After one full update + partials, the launcher holds all slice
    // ImageViews, so later deliveries can be partials-only (replace each
    // slice in place; an interruption leaves an old/new mix, never a
    // stretched single slice). Value: "<slices>:<layoutVersion>".
    fun primedSlices(context: Context, widgetId: Int): String? =
        cache(context).getString("primed_$widgetId", null)

    fun setPrimedSlices(context: Context, widgetId: Int, value: String?) {
        cache(context).edit().apply {
            if (value == null) remove("primed_$widgetId")
            else putString("primed_$widgetId", value)
        }.apply()
    }

    // --- last widget render status, shown in the app so failures are visible ---
    fun setRenderStatus(context: Context, status: String) {
        cache(context).edit()
            .putString("render_status", status)
            .putLong("render_status_at", System.currentTimeMillis())
            .apply()
    }

    fun renderStatus(context: Context): String? {
        val c = cache(context)
        val s = c.getString("render_status", null) ?: return null
        val at = c.getLong("render_status_at", 0L)
        if (at == 0L) return s
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
            .format(java.util.Date(at))
        return "$time · $s"
    }
}
