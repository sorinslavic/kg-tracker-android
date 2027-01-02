package ro.sorin.kgtracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ro.sorin.kgtracker.MainActivity
import ro.sorin.kgtracker.R
import ro.sorin.kgtracker.data.Api
import ro.sorin.kgtracker.data.DumpResult
import ro.sorin.kgtracker.data.FetchResult
import ro.sorin.kgtracker.data.Prefs
import ro.sorin.kgtracker.data.dashboardFromDump
import ro.sorin.kgtracker.data.parseDump
import ro.sorin.kgtracker.data.buildRenderPayload
import ro.sorin.kgtracker.data.todayBucharest
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * v2.0: the widget is a RemoteViews bitmap rendered from the hosted HTML
 * page (docs/index.html on GitHub Pages) + invisible tap zones.
 * Plain AppWidgetProvider instead of Glance: Glance cannot host a WebView,
 * and a bitmap + zones is all this design needs.
 *
 * v2.5 hardening after the solid-blue widget (30 Dec, after a ‹/› tap):
 * the loading render for an uncached day captured only the blue page
 * background, black-detection waved it through, and slice delivery —
 * full update resetting slices 1..n to GONE, then partials — could be
 * interrupted/interleaved, leaving a few blue slices stretched over the
 * whole widget (faint seam at 1/3 in Sorin's screenshot). Now:
 *  - background-only renders are detected ([RenderCheck.isEmpty]) and
 *    NEVER delivered; the previous good bitmap stays on screen;
 *  - the loading state overlays a load bar on the previous bitmap
 *    instead of rendering a data-less page;
 *  - render+deliver is serialised ([renderMutex]) so taps, the periodic
 *    worker and onUpdate can never interleave slice deliveries;
 *  - once primed, slices are replaced in place via partial updates
 *    only — an interruption leaves an old/new mix, never stretched
 *    slices; each slice is retried and reported in the diagnostic.
 */
object Refresher {
    private val fetchMutex = Mutex()
    private val renderMutex = Mutex()
    private val generation = AtomicInteger(0)
    private val loadingGeneration = AtomicInteger(0)

    private const val ISTORIC_MAX_AGE_MS = 12L * 60 * 60 * 1000

    /** Bump when widget_layout.xml slice structure changes. */
    private const val LAYOUT_VERSION = 34

    fun widgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(
            ComponentName(context, KgWidgetReceiver::class.java)
        )

    private fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private val sliceIds = intArrayOf(
        R.id.slice_0, R.id.slice_1, R.id.slice_2, R.id.slice_3, R.id.slice_4,
        R.id.slice_5, R.id.slice_6, R.id.slice_7, R.id.slice_8, R.id.slice_9,
    )

    /**
     * Render plan for a widget from its options: near real pixel size for
     * sharpness (v2.4), sliced so each Binder transaction stays small.
     * See [BitmapBudget] for the math.
     */
    fun bitmapPlan(context: Context, options: Bundle?): BitmapBudget.Plan {
        val density = context.resources.displayMetrics.density
        var wDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        var hDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        if (wDp <= 0) wDp = 360
        if (hDp <= 0) hDp = 560
        return BitmapBudget.plan((wDp * density).toInt(), (hDp * density).toInt())
    }

    /**
     * Sets a placeholder RemoteViews (no bitmap) on every widget that is
     * not slice-primed yet, synchronously. A fresh widget always adds
     * successfully, even offline / unconfigured / WebView broken; a
     * primed widget keeps its current picture instead of flashing the
     * placeholder on every system onUpdate.
     */
    fun showPlaceholder(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for (id in widgetIds(context)) {
            // Skip only if primed for the CURRENT layout version; an
            // older priming (pre-update parcel) must re-prime (v2.12).
            if (Prefs.primedSlices(context, id)?.endsWith(":$LAYOUT_VERSION") == true) continue
            runCatching {
                manager.updateAppWidget(id, buildRemoteViews(context, id).apply {
                    for (sid in sliceIds) setViewVisibility(sid, View.GONE)
                    setViewVisibility(R.id.widget_placeholder, View.VISIBLE)
                })
            }
        }
    }

    /**
     * v2.12: immediate tap feedback. Partial update showing the native
     * indeterminate ProgressBar overlay; the launcher animates it, so
     * Sorin sees the tap registered before any render/network. The
     * final (non-loading) delivery hides it again in [deliverSliced].
     */
    /** v2.13: bar + dim + big spinner together, impossible to miss. */
    private fun RemoteViews.setLoadingOverlay(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        setViewVisibility(R.id.zz_loading, v)
        setViewVisibility(R.id.zz_dim, v)
        setViewVisibility(R.id.zz_spinner, v)
    }

    fun showLoading(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for (id in widgetIds(context)) {
            runCatching {
                manager.partiallyUpdateAppWidget(id,
                    RemoteViews(context.packageName, R.layout.widget_layout).apply {
                        setLoadingOverlay(true)
                    })
            }
        }
    }

    private fun currentPayload(context: Context, loading: Boolean, error: String?): String {
        val today = todayBucharest()
        val selected = Nav.effective(Prefs.selectedDate(context), today)
        val dumpJson = Prefs.cachedDump(context)
        val dump = dumpJson?.let { parseDump(it) }
        // With a dump, the page computes everything itself; the dashboard
        // JSON is computed here too as a safety net for older cached pages
        // and the native fallback bitmap. Without a dump (RPC not created
        // yet / failed), the old per-day summary cache is used as before.
        val json = if (dump != null) dashboardFromDump(dump, selected).toString()
                   else Prefs.cachedJsonFor(context, selected)
        val err = error ?: when {
            json != null -> null
            !Prefs.isConfigured(context) -> "Deschide aplicația și introdu cheia + codul."
            loading -> null
            else -> Prefs.lastError(context)
        }
        return buildRenderPayload(
            dashboardJson = json,
            selectedDate = selected,
            today = today,
            darkTheme = isDark(context),
            loading = loading,
            stale = Prefs.isStale(context) && json != null,
            error = err,
            dumpJson = if (dump != null) dumpJson else null,
            range = ViewRange.fromKey(Prefs.viewRange(context)).key,
            istoricJson = if (ViewRange.fromKey(Prefs.viewRange(context)) == ViewRange.ALL)
                Prefs.cachedIstoric(context) else null,
        )
    }

    /** True when the selected day can render from cache with no network. */
    private fun hasCachedData(context: Context, selected: LocalDate): Boolean =
        Prefs.cachedDump(context)?.let { parseDump(it) } != null ||
            Prefs.cachedJsonFor(context, selected) != null

    // --- previous good bitmap: the widget never goes blank/blue ---
    private fun lastGoodFile(context: Context, widgetId: Int) =
        File(context.filesDir, "last_good_$widgetId.png")

    private suspend fun saveLastGood(context: Context, widgetId: Int, bitmap: Bitmap) {
        withContext(Dispatchers.IO) {
            runCatching {
                lastGoodFile(context, widgetId).outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        }
    }

    private fun loadLastGood(context: Context, widgetId: Int): Bitmap? =
        runCatching {
            val f = lastGoodFile(context, widgetId)
            if (!f.exists()) null
            else BitmapFactory.decodeFile(f.absolutePath)
                ?.let { if (it.config == Bitmap.Config.RGB_565) it
                        else it.copy(Bitmap.Config.RGB_565, false) }
        }.getOrNull()

    /** Previous picture + white load bar on top: instant tap feedback. */
    private fun withLoadBar(bitmap: Bitmap): Bitmap {
        val copy = bitmap.copy(Bitmap.Config.RGB_565, true)
        val canvas = Canvas(copy)
        val paint = Paint().apply { color = Color.WHITE }
        val barH = (copy.height * 0.006f).coerceAtLeast(6f)
        canvas.drawRect(0f, 0f, copy.width * 0.38f, barH, paint)
        return copy
    }

    /**
     * Renders every widget instance with current cache/state.
     * [source] labels the diagnostic line (nav/refresh/periodic/manual).
     * Loading renders carry a [loadingGen] token: if a newer tap has
     * superseded this one by the time the mutex frees, it is skipped
     * instead of painting stale feedback.
     */
    suspend fun renderAll(
        context: Context,
        loading: Boolean,
        error: String? = null,
        source: String = "manual",
        loadingGen: Int? = null,
    ) {
        val ids = widgetIds(context)
        if (ids.isEmpty()) return
        renderMutex.withLock {
            if (loading && loadingGen != null &&
                loadingGen < loadingGeneration.get()
            ) return
            val html = HtmlSource.local(context)
            val payload = currentPayload(context, loading, error)
            val selected = Nav.effective(Prefs.selectedDate(context), todayBucharest())
            val hasData = hasCachedData(context, selected)
            val manager = AppWidgetManager.getInstance(context)
            for (id in ids) {
                val plan = bitmapPlan(context, manager.getAppWidgetOptions(id))
                val (w, h) = plan.width to plan.height
                val dark = isDark(context)
                val previous = loadLastGood(context, id)
                    ?.takeIf { it.width == w && it.height == h }

                // Loading with nothing cached for the target day: do NOT
                // render a data-less page (that was the solid blue).
                // Keep the previous picture, load bar on top.
                if (loading && !hasData && previous != null) {
                    val report = deliverSliced(
                        context, manager, id, withLoadBar(previous), plan, loading = true)
                    Prefs.setRenderStatus(context,
                        "$source · loading peste anterior · ${report.describe()}" +
                            " · widgeturi=${ids.size} id=$id")
                    continue
                }

                val result = Renderer.render(context, html, payload, w, h, dark)
                val edgesPct = (result.edgeRatio * 100).toInt()
                val (bitmap, what) = when {
                    result.usable -> {
                        saveLastGood(context, id, result.bitmap!!)
                        result.bitmap to
                            "OK · HTML ${w}x$h · muchii=$edgesPct% · ready=${result.readyFired}"
                    }
                    previous != null ->
                        // Empty/black render rejected: previous stays.
                        (if (loading) withLoadBar(previous) else previous) to
                            "GOL respins · muchii=$edgesPct% · " +
                            "negru=${(result.blackRatio * 100).toInt()}% · păstrat anterior"
                    else ->
                        FallbackDashboard.draw(payload, w, h, dark) to
                            "REZERVĂ nativă · ${w}x$h · muchii=$edgesPct% · " +
                            "negru=${(result.blackRatio * 100).toInt()}% · ${result.error ?: ""}"
                }
                val report = deliverSliced(context, manager, id, bitmap, plan, loading = loading)
                Prefs.setRenderStatus(context,
                    "$source · range=${ViewRange.fromKey(Prefs.viewRange(context)).key} · $what · ${report.describe()}" +
                        " · widgeturi=${ids.size} id=$id")
                if (!report.complete) {
                    // Last resort: one small bitmap in slice_0 (v2.1 size),
                    // still better than stretched slices.
                    val small = Bitmap.createScaledBitmap(bitmap, 449, 756, true)
                    runCatching {
                        manager.updateAppWidget(id, buildRemoteViews(context, id).apply {
                            setLoadingOverlay(loading)
                            setViewVisibility(R.id.widget_placeholder, View.GONE)
                            setViewVisibility(R.id.slice_0, View.VISIBLE)
                            slicesExtent(1, 0)
                            for (i in sliceIds.indices) {
                                if (i > 0) setViewVisibility(sliceIds[i], View.GONE)
                                sliceMargin(i, 0)
                            }
                            setImageViewBitmap(R.id.slice_0, small)
                        })
                        Prefs.setPrimedSlices(context, id, null)
                    }
                }
            }
        }
    }

    /** Per-slice delivery outcome, for the diagnostic line. */
    data class DeliveryReport(val sent: Int, val total: Int, val failures: List<String>) {
        val complete: Boolean get() = sent == total
        fun describe(): String =
            "felii=$sent/$total" +
                if (failures.isEmpty()) " livrare=OK"
                else " livrare=EȘEC ${failures.joinToString(",")}"
    }

    /**
     * Negative top margin for slice [i] (v2.8 seam fix): slices after
     * the first overlap the previous one by [overlap] px, painting
     * duplicated boundary rows over the 1px weight-rounding gap.
     * RemoteViews.setViewLayoutMargin exists from API 31; older
     * devices keep the plain abutting slices (overlap 0 there).
     */
    private fun RemoteViews.sliceMargin(i: Int, overlap: Int) {
        if (Build.VERSION.SDK_INT >= 31) {
            setViewLayoutMargin(
                sliceIds[i], RemoteViews.MARGIN_TOP,
                if (i == 0) 0f else -overlap.toFloat(),
                TypedValue.COMPLEX_UNIT_PX,
            )
        }
    }

    /**
     * v2.15: LinearLayout nu recuperează marginile negative la împărțirea pe
     * weight, deci feliile suprapuse lăsau (n-1)*overlap px goi jos și turteau
     * imaginea. Containerul e mai înalt exact cu atât: V=(H+(n-1)*o)/n, iar
     * ultima felie se termină în H.
     */
    private fun RemoteViews.slicesExtent(n: Int, overlap: Int) {
        if (Build.VERSION.SDK_INT >= 31) {
            setViewLayoutMargin(
                R.id.widget_slices, RemoteViews.MARGIN_BOTTOM,
                -((n - 1) * overlap).toFloat(),
                TypedValue.COMPLEX_UNIT_PX,
            )
        }
    }

    /**
     * Delivers [bitmap] as horizontal slices per [plan], ONE Binder
     * transaction per slice (see [BitmapBudget]). Each slice bitmap
     * carries [BitmapBudget.OVERLAP_PX] duplicated rows at its bottom
     * and each slice view after the first a matching negative top
     * margin, so slice boundaries cannot show a seam (v2.8).
     *
     * Primed widget (a full update already landed for this slice count):
     * partial updates only, each slice replaced in place. Interruption
     * (process death, Binder refusal) leaves an old/new mix — always a
     * complete picture. Unprimed: full update first (slice 0 + tap zones
     * + visibility + margins), then partials 1..n-1, then mark primed.
     * Every slice is retried once; failures are reported, never swallowed.
     */
    private fun deliverSliced(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        bitmap: Bitmap,
        plan: BitmapBudget.Plan,
        loading: Boolean = false,
    ): DeliveryReport {
        val n = plan.slices.coerceIn(1, sliceIds.size)
        val sliceH = bitmap.height / n
        val overlap = if (Build.VERSION.SDK_INT >= 31) plan.overlapPx else 0
        fun slice(i: Int): Bitmap {
            val top = i * sliceH
            val rows = sliceH + overlap
            val avail = minOf(rows, bitmap.height - top)
            if (avail == rows) return Bitmap.createBitmap(
                bitmap, 0, top, bitmap.width, rows)
            // Last slice: pad the overlap rows by stretching the final
            // row (page background there), so every slice bitmap has
            // identical height and fitXY scaling stays uniform.
            val out = Bitmap.createBitmap(
                bitmap.width, rows, Bitmap.Config.RGB_565)
            val canvas = Canvas(out)
            canvas.drawBitmap(bitmap, Rect(0, top, bitmap.width, top + avail),
                Rect(0, 0, bitmap.width, avail), null)
            canvas.drawBitmap(bitmap,
                Rect(0, bitmap.height - 1, bitmap.width, bitmap.height),
                Rect(0, avail, bitmap.width, rows), null)
            return out
        }
        val primedKey = "$n:$LAYOUT_VERSION"
        val primed = Prefs.primedSlices(context, widgetId) == primedKey
        val failures = mutableListOf<String>()
        var sent = 0

        fun sendSlice(i: Int): Boolean {
            repeat(2) { attempt ->
                val r = runCatching {
                    val partial = RemoteViews(context.packageName, R.layout.widget_layout).apply {
                        setLoadingOverlay(loading)
                        setViewVisibility(R.id.widget_placeholder, View.GONE)
                        setViewVisibility(sliceIds[i], View.VISIBLE)
                        sliceMargin(i, overlap)
                        slicesExtent(n, overlap)
                        setImageViewBitmap(sliceIds[i], slice(i))
                    }
                    manager.partiallyUpdateAppWidget(widgetId, partial)
                }
                if (r.isSuccess) return true
                if (attempt == 1) failures +=
                    "felia$i:${r.exceptionOrNull()?.javaClass?.simpleName}"
            }
            return false
        }

        if (primed) {
            for (i in 0 until n) if (sendSlice(i)) sent++
            if (sent == n) return DeliveryReport(sent, n, failures)
            // Partial-only path is broken (launcher lost the views?):
            // fall through to a full re-prime below.
            failures.clear(); sent = 0
        }

        val full = runCatching {
            manager.updateAppWidget(widgetId, buildRemoteViews(context, widgetId).apply {
                setLoadingOverlay(loading)
                setViewVisibility(R.id.widget_placeholder, View.GONE)
                setViewVisibility(R.id.slice_0, View.VISIBLE)
                sliceMargin(0, overlap)
                slicesExtent(n, overlap)
                for (i in 1 until sliceIds.size) {
                    setViewVisibility(sliceIds[i], View.GONE)
                    // Margins for slices about to be partialled in, and
                    // reset for unused ones from an older slice count.
                    sliceMargin(i, if (i < n) overlap else 0)
                }
                setImageViewBitmap(R.id.slice_0, slice(0))
            })
        }
        if (full.isFailure) {
            failures += "full:${full.exceptionOrNull()?.javaClass?.simpleName}"
            return DeliveryReport(0, n, failures)
        }
        sent = 1
        for (i in 1 until n) if (sendSlice(i)) sent++
        if (sent == n) Prefs.setPrimedSlices(context, widgetId, primedKey)
        else Prefs.setPrimedSlices(context, widgetId, null)
        return DeliveryReport(sent, n, failures)
    }

    private fun actionIntent(context: Context, action: String, widgetId: Int): PendingIntent {
        val intent = Intent(context, KgWidgetReceiver::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        return PendingIntent.getBroadcast(
            context, widgetId * 10 + (action.hashCode() and 0x7), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildRemoteViews(context: Context, widgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        views.setOnClickPendingIntent(
            R.id.zone_prev, actionIntent(context, KgWidgetReceiver.ACTION_PREV, widgetId))
        views.setOnClickPendingIntent(
            R.id.zone_next, actionIntent(context, KgWidgetReceiver.ACTION_NEXT, widgetId))
        views.setOnClickPendingIntent(
            R.id.zone_refresh, actionIntent(context, KgWidgetReceiver.ACTION_REFRESH, widgetId))
        views.setOnClickPendingIntent(
            R.id.zone_range, actionIntent(context, KgWidgetReceiver.ACTION_RANGE, widgetId))
        val claude = Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.claudeUrl(context)))
        views.setOnClickPendingIntent(
            R.id.zone_claude,
            PendingIntent.getActivity(
                context, widgetId * 10 + 4, claude,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        val openPi = PendingIntent.getActivity(
            context, widgetId * 10 + 5, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        for (zone in intArrayOf(R.id.zone_body, R.id.zone_body_mid, R.id.zone_body_low))
            views.setOnClickPendingIntent(zone, openPi)
        // Date tap opens the calendar day picker (v2.9).
        val calendarIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_CALENDAR, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.zone_date,
            PendingIntent.getActivity(
                context, widgetId * 10 + 6, calendarIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        return views
    }

    /**
     * Fetches fresh HTML + data, updates the cache and re-renders.
     * v2.6: the 45-day dump is the primary source (one call, any day
     * renders from cache). If widget_dump is missing or fails for any
     * reason, falls back to the old per-day widget_dashboard for [date]
     * (null = today) so nothing breaks. Serialised so rapid taps queue;
     * a superseded fetch only fills the cache, newest tap renders.
     */
    suspend fun refresh(context: Context, date: LocalDate?, source: String = "periodic"): Boolean {
        val gen = generation.incrementAndGet()
        return fetchMutex.withLock {
            val effective = date ?: todayBucharest()
            val dumpResult = withContext(Dispatchers.IO) {
                HtmlSource.fetchFresh(context)
                Api.fetchDump(context)
            }
            val ok = when (dumpResult) {
                is DumpResult.Ok -> {
                    Prefs.saveDump(context, dumpResult.json)
                    refreshIstoric(context)
                    true
                }
                is DumpResult.Err -> {
                    // Fallback: old per-day summary. Its error is the one
                    // shown — it is the path that used to work.
                    when (val result = withContext(Dispatchers.IO) {
                        Api.fetch(context, date)
                    }) {
                        is FetchResult.Ok -> {
                            val stillShown = Nav.effective(
                                Prefs.selectedDate(context), todayBucharest()) == effective
                            if (stillShown) Prefs.saveCache(
                                context, result.json, result.dashboard.azi)
                            else Prefs.saveCachePerDay(
                                context, result.json, result.dashboard.azi)
                            true
                        }
                        is FetchResult.Err -> {
                            if (Prefs.cachedDump(context) == null &&
                                Prefs.cachedForDate(context) != effective) {
                                context.getSharedPreferences("kg_cache", Context.MODE_PRIVATE)
                                    .edit().remove("json").remove("json_date").apply()
                            }
                            Prefs.markStale(context, result.messageRo)
                            false
                        }
                    }
                }
            }
            if (gen == generation.get()) {
                Prefs.setLoading(context, false)
                renderAll(context, loading = false, source = source)
            }
            ok
        }
    }

    /**
     * ‹ / › tap. With a cached dump the target day renders instantly from
     * cache (no loading state, no network wait), then a background refresh
     * picks up fresh data. Without a dump: instant loading feedback, then
     * fetch the target day (old behaviour).
     */
    suspend fun navigate(context: Context, forward: Boolean) {
        val today = todayBucharest()
        val selected = Prefs.selectedDate(context)
        val (changed, target) =
            if (forward) Nav.next(selected, today) else Nav.prev(selected, today)
        if (!changed) return
        Prefs.setSelectedDate(context, target)
        if (Prefs.cachedDump(context)?.let { parseDump(it) } != null) {
            renderAll(context, loading = false, source = "nav-cache")
            refresh(context, target, source = "nav")
        } else {
            Prefs.setLoading(context, true)
            val gen = loadingGeneration.incrementAndGet()
            renderAll(context, loading = true, source = "nav", loadingGen = gen)
            refresh(context, target, source = "nav")
        }
    }

    /**
     * Calendar pick (v2.9): pin [date] (today = follow today), render
     * instantly from the dump cache, then background-refresh. Detached
     * scope: the calendar activity finishes right after the tap.
     */
    fun selectDayAsync(context: Context, date: LocalDate) {
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            selectDay(app, date)
        }
    }

    private suspend fun selectDay(context: Context, date: LocalDate) {
        val today = todayBucharest()
        Prefs.setSelectedDate(context, if (date >= today) null else date)
        if (Prefs.cachedDump(context)?.let { parseDump(it) } != null) {
            renderAll(context, loading = false, source = "calendar")
        } else {
            Prefs.setLoading(context, true)
            val gen = loadingGeneration.incrementAndGet()
            renderAll(context, loading = true, source = "calendar", loadingGen = gen)
        }
        refresh(context, date, source = "calendar")
    }

    /**
     * Istoricul se ia doar când e nevoie: în vederea „tot” la fiecare refresh,
     * altfel o dată la 12 ore, ca prima trecere pe „tot” să fie instantă.
     * Zilele recente vin oricum din dump, deci un istoric mai vechi nu greșește.
     */
    private suspend fun refreshIstoric(context: Context) {
        val all = ViewRange.fromKey(Prefs.viewRange(context)) == ViewRange.ALL
        val age = System.currentTimeMillis() - Prefs.istoricSavedAt(context)
        if (!all && Prefs.cachedIstoric(context) != null && age in 0..ISTORIC_MAX_AGE_MS) return
        withContext(Dispatchers.IO) { Api.fetchIstoric(context) }
            ?.let { Prefs.saveIstoric(context, it) }
    }

    /**
     * Tap pe comutatorul 7 | 30 | tot: redesenează imediat din cache.
     * Merge la rețea doar dacă lipsește ceva pentru vederea cerută.
     */
    suspend fun cycleRange(context: Context) {
        val next = ViewRange.fromKey(Prefs.viewRange(context)).next()
        Prefs.setViewRange(context, next.key)
        renderAll(context, loading = false, source = "range")
        val missing = Prefs.cachedDump(context) == null ||
            (next == ViewRange.ALL && Prefs.cachedIstoric(context) == null)
        if (missing) refresh(context, Prefs.selectedDate(context), source = "range")
    }

    /** ↻ tap: instant loading feedback, then fetch the shown day. */
    suspend fun manualRefresh(context: Context) {
        Prefs.setLoading(context, true)
        val gen = loadingGeneration.incrementAndGet()
        renderAll(context, loading = true, source = "refresh", loadingGen = gen)
        refresh(context, Prefs.selectedDate(context), source = "refresh")
    }

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "kg-refresh", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Periodic refresh follows today unless the user pinned a past day.
        // It also picks up new hosted HTML, so layout updates land by themselves.
        val selected = Prefs.selectedDate(applicationContext)
        val ok = Refresher.refresh(applicationContext, selected, source = "periodic")
        return if (ok) Result.success() else Result.retry()
    }
}
