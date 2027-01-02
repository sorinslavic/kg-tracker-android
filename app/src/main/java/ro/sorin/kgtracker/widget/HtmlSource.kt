package ro.sorin.kgtracker.widget

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The widget layout lives in docs/index.html, served by GitHub Pages.
 * Fetch order: fresh download (cache-busted) -> last good copy on device
 * -> copy bundled in the APK assets (same file, via sourceSets).
 * Editing + pushing the HTML updates the widget with no APK reinstall.
 */
object HtmlSource {
    const val PAGE_URL = "https://sorinslavic.github.io/kg-tracker-android/"
    private const val CACHE_FILE = "widget.html"
    private const val ASSET_NAME = "index.html"

    /** A page is only accepted if it still exposes the render() contract. */
    fun looksValid(html: String): Boolean =
        html.contains("function render(") && html.contains("KG.ready")

    private fun cacheFile(context: Context) = File(context.filesDir, CACHE_FILE)

    /** KG_HTML_VERSION marker in docs/index.html; 0 when absent (old page). */
    fun htmlVersion(html: String): Int =
        Regex("KG_HTML_VERSION=(\\d+)").find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun clearCache(context: Context) {
        runCatching { cacheFile(context).delete() }
    }

    /**
     * Best locally available copy, no network. Never null in practice.
     * v2.14: a stale cached page must NOT override a newer bundled page
     * (after an APK update the cache could predate features like the
     * 7d/30d/tot range, so taps cycled state the page ignored).
     * Newer KG_HTML_VERSION wins; ties go to the cached (Pages) copy.
     */
    fun local(context: Context): String {
        val cached = runCatching {
            val f = cacheFile(context)
            if (f.exists()) f.readText().takeIf { looksValid(it) } else null
        }.getOrNull()
        val bundled = runCatching {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrNull()
        return when {
            cached != null && bundled != null ->
                if (htmlVersion(bundled) > htmlVersion(cached)) bundled else cached
            else -> cached ?: bundled ?: FALLBACK
        }
    }

    /**
     * Downloads the hosted page (blocking — background thread only).
     * On success stores it as the last-good copy. Returns the HTML to use:
     * the fresh one, or [local] when the download fails/is invalid.
     */
    fun fetchFresh(context: Context): String {
        val fresh = runCatching {
            val url = URL(PAGE_URL + "?v=" + System.currentTimeMillis())
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
        if (fresh != null && looksValid(fresh)) {
            // Pages may lag a push: never cache/serve a page older than bundled.
            val bundled = runCatching {
                context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            }.getOrNull()
            if (bundled != null && htmlVersion(bundled) > htmlVersion(fresh)) return bundled
            runCatching { cacheFile(context).writeText(fresh) }
            return fresh
        }
        return local(context)
    }

    private const val FALLBACK =
        "<!DOCTYPE html><html><body style='font-family:sans-serif'>" +
            "<script>function render(p){document.body.textContent=" +
            "(p&&p.error)||'KG Tracker';if(window.KG)KG.ready();}</script></body></html>"
}
