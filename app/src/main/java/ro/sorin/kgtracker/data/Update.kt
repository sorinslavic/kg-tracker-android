package ro.sorin.kgtracker.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update check against GitHub Releases.
 *
 * No token is embedded: this works unauthenticated only while the repo /
 * release assets are public. With a private repo the API answers 404 and the
 * check degrades to a small note — never a crash, never a nag.
 */
object Update {
    private const val LATEST_URL =
        "https://api.github.com/repos/sorinslavic/kg-tracker-android/releases/latest"
    private const val PREFS = "kg_update"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val THROTTLE_MS = 6L * 60 * 60 * 1000 // 6h

    data class Release(val version: String, val apkUrl: String, val apkName: String)

    sealed class CheckResult {
        data class Newer(val release: Release) : CheckResult()
        object UpToDate : CheckResult()
        /** No public release visible (private repo / none published yet). */
        object NoRelease : CheckResult()
        data class Failed(val messageRo: String) : CheckResult()
    }

    fun installedVersion(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0"

    /** True when the automatic (on-open) check is due. Manual checks ignore this. */
    fun autoCheckDue(context: Context): Boolean {
        val last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK, 0L)
        return System.currentTimeMillis() - last >= THROTTLE_MS
    }

    private fun markChecked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
    }

    /** Compare dotted numeric versions ("v1.1" vs "1.0"). >0 when [a] is newer. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.trim().trimStart('v', 'V')
            .split('.', '-', '_')
            .map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Parse a GitHub "latest release" JSON payload; null when no APK asset. */
    fun parseRelease(json: String): Release? = runCatching {
        val root = JSONObject(json)
        val tag = root.optString("tag_name").ifBlank { return null }
        val assets = root.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                return Release(tag.trimStart('v', 'V'), url, name)
            }
        }
        null
    }.getOrNull()

    /** Blocking call — run on a background dispatcher/thread. */
    fun check(context: Context): CheckResult {
        markChecked(context)
        return try {
            val conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "KG-Tracker-Android")
            }
            when (val status = conn.responseCode) {
                404 -> CheckResult.NoRelease
                in 200..299 -> {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val release = parseRelease(text) ?: return CheckResult.NoRelease
                    if (compareVersions(release.version, installedVersion(context)) > 0)
                        CheckResult.Newer(release)
                    else
                        CheckResult.UpToDate
                }
                else -> CheckResult.Failed("GitHub a răspuns HTTP $status.")
            }
        } catch (e: Exception) {
            CheckResult.Failed("Fără conexiune la GitHub (${e.javaClass.simpleName}).")
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** Settings screen where the user allows installs from this app. */
    fun installPermissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Download the release APK into cache and return an installer intent.
     * Blocking — run on a background dispatcher/thread. Throws on failure.
     */
    fun downloadAndInstallIntent(context: Context, release: Release): Intent {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, release.apkName.ifBlank { "KG-Tracker.apk" })
        val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "KG-Tracker-Android")
        }
        check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode} la descărcare" }
        conn.inputStream.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        check(out.length() > 0) { "Fișier descărcat gol" }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", out,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
