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

    /** Best locally available copy, no network. Never null in practice. */
    fun local(context: Context): String {
        runCatching {
            val f = cacheFile(context)
            if (f.exists()) {
                val html = f.readText()
                if (looksValid(html)) return html
            }
        }
        return runCatching {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrDefault(FALLBACK)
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
