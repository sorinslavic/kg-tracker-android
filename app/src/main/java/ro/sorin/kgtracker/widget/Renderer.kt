package ro.sorin.kgtracker.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Outcome of one render attempt, surfaced in the app settings screen. */
data class RenderResult(
    val bitmap: Bitmap?,
    val readyFired: Boolean,
    val blackRatio: Double,
    val error: String?,
    /** Content-edge ratio; ~0 means background-only capture (solid blue). */
    val edgeRatio: Double = 0.0,
) {
    val usable: Boolean
        get() = bitmap != null && blackRatio <= 0.92 &&
            edgeRatio >= RenderCheck.MIN_EDGE_RATIO
}

/**
 * Renders the hosted HTML page to a Bitmap with an offscreen WebView.
 *
 * v2.2 hardening after the widget showed pure black on Sorin's Samsung:
 * the page body is opaque, but an unattached WebView can draw a black
 * frame if the compositor hasn't produced one yet. So: opaque theme
 * background filled into the bitmap BEFORE draw, longer settle after
 * KG.ready, pixel sampling to detect a black frame, and one retry with
 * an even longer settle.
 *
 * v2.5: same story in blue. The loading render for an uncached day
 * captured only the page background before cards/text painted, and
 * black-detection waved it through. Sampling now also measures content
 * edges ([RenderCheck.edgeRatio]); a background-only bitmap is retried,
 * then rejected — the caller keeps the previous good bitmap instead of
 * covering it with solid colour.
 */
object Renderer {
    private val mutex = Mutex()
    private var webView: WebView? = null
    private var pending: CompletableDeferred<Unit>? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var lastWebError: String? = null

    private class Bridge {
        @JavascriptInterface
        fun ready() {
            main.postDelayed({ pending?.complete(Unit) }, 60)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtain(context: Context): WebView {
        webView?.let { return it }
        val wv = WebView(context.applicationContext).apply {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.loadWithOverviewMode = false
            settings.useWideViewPort = false
            settings.textZoom = 100
            setInitialScale(100)
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            visibility = View.VISIBLE
            addJavascriptInterface(Bridge(), "KG")
        }
        webView = wv
        return wv
    }

    /** Sampled pixel grid (row-major) + its column count, for RenderCheck. */
    private fun sampleGrid(bitmap: Bitmap): Pair<IntArray, Int> {
        val cols = 48
        val rows = 48
        val out = IntArray(cols * rows)
        for (r in 0 until rows) {
            val y = ((r + 0.5) * bitmap.height / rows).toInt()
                .coerceIn(0, bitmap.height - 1)
            for (c in 0 until cols) {
                val x = ((c + 0.5) * bitmap.width / cols).toInt()
                    .coerceIn(0, bitmap.width - 1)
                out[r * cols + c] = bitmap.getPixel(x, y)
            }
        }
        return out to cols
    }

    suspend fun render(
        context: Context,
        html: String,
        payloadJson: String,
        widthPx: Int,
        heightPx: Int,
        darkTheme: Boolean,
    ): RenderResult = mutex.withLock {
        withContext(Dispatchers.Main) {
            var result = attempt(context, html, payloadJson, widthPx, heightPx, darkTheme, settleMs = 350)
            if (!result.usable) {
                // One retry: fresh load, much longer settle for the compositor.
                result = attempt(context, html, payloadJson, widthPx, heightPx, darkTheme, settleMs = 1_200)
            }
            result
        }
    }

    private suspend fun attempt(
        context: Context,
        html: String,
        payloadJson: String,
        widthPx: Int,
        heightPx: Int,
        darkTheme: Boolean,
        settleMs: Long,
    ): RenderResult {
        lastWebError = null
        return runCatching {
            val wv = obtain(context)
            // Match page bg: Grafit dark #121212 / Zapada light #edf2f9 (docs/index.html --bg).
            val bg = if (darkTheme) Color.rgb(0x12, 0x12, 0x12) else Color.rgb(0xed, 0xf2, 0xf9)
            wv.setBackgroundColor(bg)
            wv.onResume()
            wv.resumeTimers()
            val done = CompletableDeferred<Unit>()
            pending = done
            val safePayload = payloadJson.replace("</", "<\\/")
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript("render($safePayload)", null)
                }
                override fun onReceivedError(
                    view: WebView, request: WebResourceRequest?, error: WebResourceError?,
                ) {
                    lastWebError = "WebView: ${error?.description}"
                }
            }
            wv.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
            )
            wv.layout(0, 0, widthPx, heightPx)
            wv.loadDataWithBaseURL(HtmlSource.PAGE_URL, html, "text/html", "utf-8", null)
            val ready = withTimeoutOrNull(4_000) { done.await() } != null
            delay(settleMs)
            wv.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
            )
            wv.layout(0, 0, widthPx, heightPx)
            wv.invalidate()
            delay(80)
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.drawColor(bg) // never black, even if the page didn't paint
            wv.draw(canvas)
            pending = null
            val (grid, cols) = sampleGrid(bitmap)
            RenderResult(
                bitmap, ready, RenderCheck.blackRatio(grid), lastWebError,
                edgeRatio = RenderCheck.edgeRatio(grid, cols),
            )
        }.getOrElse { e ->
            pending = null
            RenderResult(null, false, 1.0, "Renderer: ${e.message}")
        }
    }
}
