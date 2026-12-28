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
        cache(context).edit()
            .putString("json", json)
            .putString("json_date", forDate.toString())
            .putBoolean("stale", false)
            .remove("error")
            .apply()
    }

    fun markStale(context: Context, error: String) {
        cache(context).edit().putBoolean("stale", true).putString("error", error).apply()
    }
}
