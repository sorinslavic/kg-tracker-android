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
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Renders the hosted HTML page to a Bitmap with an offscreen WebView.
 *
 * Reliability pattern: a single WebView owned on the main thread, renders
 * serialised through a mutex, exact measure/layout at the widget's pixel
 * size, data injected via evaluateJavascript("render(payload)"), and the
 * page signals completion through the KG.ready() JS bridge. A timeout
 * draws whatever is there rather than leaving the widget blank.
 */
object Renderer {
    private val mutex = Mutex()
    private var webView: WebView? = null
    private var pending: CompletableDeferred<Unit>? = null
    private val main = Handler(Looper.getMainLooper())

    private class Bridge {
        @JavascriptInterface
        fun ready() {
            // Small settle delay so emoji/fonts paint before we snapshot.
            main.postDelayed({ pending?.complete(Unit) }, 60)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtain(context: Context): WebView {
        webView?.let { return it }
        val wv = WebView(context.applicationContext).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.loadWithOverviewMode = false
            settings.useWideViewPort = false
            settings.textZoom = 100
            setInitialScale(100)
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            addJavascriptInterface(Bridge(), "KG")
        }
        webView = wv
        return wv
    }

    /**
     * Renders [html] with [payloadJson] at [widthPx]x[heightPx].
     * Returns null only if the WebView itself fails.
     */
    suspend fun render(
        context: Context,
        html: String,
        payloadJson: String,
        widthPx: Int,
        heightPx: Int,
    ): Bitmap? = mutex.withLock {
        withContext(Dispatchers.Main) {
            runCatching {
                val wv = obtain(context)
                val done = CompletableDeferred<Unit>()
                pending = done
                val safePayload = payloadJson.replace("</", "<\\/")
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript("render($safePayload)", null)
                    }
                }
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
                )
                wv.layout(0, 0, widthPx, heightPx)
                wv.loadDataWithBaseURL(HtmlSource.PAGE_URL, html, "text/html", "utf-8", null)
                withTimeoutOrNull(4_000) { done.await() }
                // Final layout pass in case content changed intrinsic size.
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
                )
                wv.layout(0, 0, widthPx, heightPx)
                // RGB_565: page is opaque, halves the Binder parcel vs ARGB_8888.
                val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.RGB_565)
                wv.draw(Canvas(bitmap))
                pending = null
                bitmap
            }.getOrNull()
        }
    }
}
